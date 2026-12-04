package com.example.nyangauto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean

class ScreenMonitorService : Service() {
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val recognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }
    private val processing = AtomicBoolean(false)
    private var lastActionAt = 0L
    private var lastActionLabel = ""
    private var stoppedForSafety = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("화면 인식 준비 중"))
        worker = HandlerThread("NyangOCR").also { it.start() }
        workerHandler = Handler(worker!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (data == null || resultCode == 0) {
            stopWithMessage("화면 캡처 권한 정보가 없습니다.")
            return START_NOT_STICKY
        }
        try {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mgr.getMediaProjection(resultCode, data)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopWithMessage("화면 캡처가 종료되었습니다.")
                }
            }, workerHandler)
            startCapture()
        } catch (t: Throwable) {
            Log.e(TAG, "Projection start failed", t)
            stopWithMessage("화면 인식 시작 실패: ${t.message}")
        }
        return START_NOT_STICKY
    }

    private fun startCapture() {
        val dm = resources.displayMetrics
        val width = dm.widthPixels
        val height = dm.heightPixels
        val density = dm.densityDpi
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader?.setOnImageAvailableListener({ source ->
            val image = try { source.acquireLatestImage() } catch (_: Exception) { null }
            if (image != null) processImage(image)
        }, workerHandler)
        virtualDisplay = projection?.createVirtualDisplay(
            "NyangNyangScreen",
            width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface, null, workerHandler
        )
        updateNotification("화면 인식 중 · 자동 터치 대기")
        Log.i(TAG, "Capture started ${width}x${height}")
    }

    private fun processImage(image: Image) {
        if (!processing.compareAndSet(false, true)) {
            image.close()
            return
        }
        try {
            val bitmap = imageToBitmap(image)
            image.close()
            val input = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(input)
                .addOnSuccessListener { text ->
                    try {
                        inspectScreen(text, bitmap.width, bitmap.height)
                    } finally {
                        bitmap.recycle()
                        processing.set(false)
                    }
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "OCR failed", e)
                    bitmap.recycle()
                    processing.set(false)
                }
        } catch (t: Throwable) {
            try { image.close() } catch (_: Exception) {}
            Log.e(TAG, "Frame processing failed", t)
            processing.set(false)
        }
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val paddedWidth = rowStride / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private fun inspectScreen(ocr: Text, width: Int, height: Int) {
        if (stoppedForSafety) return
        val full = ocr.text
        val compact = full.replace("\\s".toRegex(), "")
        Log.d(TAG, "OCR: ${full.take(240)}")

        if ((compact.contains("식량") && (compact.contains("부족") || compact.contains("없습니다"))) ||
            compact.contains("재화가부족")) {
            stoppedForSafety = true
            updateNotification("식량/재화 부족 감지 · 안전 정지")
            return
        }

        // 임무 성공 결과: 성공 문구와 확인 문구가 함께 있을 때만 하단 확인 버튼 터치
        if (compact.contains("임무성공") && compact.contains("확인")) {
            act("임무 성공 확인", 0.50f, 0.94f)
            return
        }

        // 레벨업 선택 화면: '다시 뽑기'가 보일 때만 스킬 카드 선택 로직 실행
        if (compact.contains("다시뽑기")) {
            val choice = findSkillChoice(ocr, width, height)
            if (choice != null) {
                act("스킬 선택: ${choice.first}", choice.second, 0.46f)
            } else {
                updateNotification("스킬 선택지 인식 실패 · 사용자 확인 필요")
            }
            return
        }

        // 보스 처치 후 룰렛: 알려진 룰렛 스킬명과 확인 버튼이 같이 있을 때만 확인
        if (compact.contains("확인") &&
            (compact.contains("헤비얼음창") || compact.contains("인법피해량") || compact.contains("Wave"))) {
            act("보스 룰렛 확인", 0.50f, 0.94f)
            return
        }

        // 임무 진입 화면의 주황색 버튼. 텍스트를 확인한 경우에만 고정 좌표 터치.
        if (compact.contains("관문으로진입")) {
            act("관문으로 진입", 0.745f, 0.945f)
            return
        }

        // 메인 홈: 스토리/시련/임무가 함께 있을 때만 임무 메뉴 진입
        if (compact.contains("스토리") && compact.contains("시련") && compact.contains("임무")) {
            act("메인 화면 임무 메뉴", 0.76f, 0.87f)
            return
        }
    }

    private fun findSkillChoice(ocr: Text, width: Int, height: Int): Pair<String, Float>? {
        data class Candidate(val label: String, val x: Float, val score: Int)
        val candidates = mutableListOf<Candidate>()
        for (block in ocr.textBlocks) {
            for (line in block.lines) {
                val raw = line.text
                val normalized = raw.replace("\\s".toRegex(), "")
                val box = line.boundingBox ?: continue
                val x = (box.centerX().toFloat() / width).coerceIn(0.08f, 0.92f)
                val score = when {
                    normalized.contains("추가시전") || normalized.contains("교차번개") -> 100
                    normalized.contains("얼음결정파열") -> 90
                    normalized.contains("헤비얼음창") -> 88
                    normalized.contains("극한의얼음창") -> 86
                    normalized.contains("얼음창") -> 82
                    normalized.contains("빙결") -> 78
                    else -> 0
                }
                if (score > 0) candidates += Candidate(raw, x, score)
            }
        }
        val best = candidates.maxByOrNull { it.score } ?: return null
        return best.label to best.x
    }

    private fun act(label: String, x: Float, y: Float) {
        val now = System.currentTimeMillis()
        if (now - lastActionAt < 2600L) return
        if (label == lastActionLabel && now - lastActionAt < 5000L) return
        val service = GameAccessibilityService.instance
        if (service == null) {
            updateNotification("접근성 권한을 켜야 자동 터치할 수 있습니다.")
            return
        }
        val accepted = service.tapNormalized(x, y, label)
        if (accepted) {
            lastActionAt = now
            lastActionLabel = label
            updateNotification("동작: $label")
        } else {
            updateNotification("터치 요청 실패 · 접근성 설정 확인")
        }
    }

    private fun stopWithMessage(message: String) {
        updateNotification(message)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "냥냥시노비 자동화", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("냥냥시노비 자동 임무")
            .setContentText(message)
            .setOngoing(true)
            .build()

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onDestroy() {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { recognizer.close() } catch (_: Exception) {}
        worker?.quitSafely()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        private const val TAG = "NyangAutoMonitor"
        private const val CHANNEL_ID = "nyang_auto_channel"
        private const val NOTIFICATION_ID = 7301
    }
}

package com.example.nyangauto

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat

class MainActivity : Activity() {
    private lateinit var status: TextView
    private val captureRequest = 4107

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 28)
            setBackgroundColor(0xFF17182B.toInt())
        }
        val title = TextView(this).apply {
            text = "🐱 냥냥시노비 자동 임무"
            textSize = 24f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Galaxy S23+ · 화면 인식 자동화"
            textSize = 14f
            setTextColor(0xFFBFC5E8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 24)
        }
        status = TextView(this).apply {
            text = "상태: 대기 중\\n\\n설정된 스킬 우선순위\\n1. 추가 시전 +1\\n2. 얼음창 / 빙결 계열\\n3. 기타 스킬은 자동 선택하지 않음\\n\\n반복: 무제한\\n식량 부족 또는 알 수 없는 화면: 자동 정지"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(18, 18, 18, 18)
            setBackgroundColor(0xFF292B46.toInt())
        }
        val accessibility = makeButton("1) 접근성 권한 설정") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val capture = makeButton("2) 화면 인식 권한 허용 및 시작") {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(mgr.createScreenCaptureIntent(), captureRequest)
        }
        val stop = makeButton("자동화 중지") {
            stopService(Intent(this, ScreenMonitorService::class.java))
            status.text = "상태: 중지 요청됨"
        }
        val note = TextView(this).apply {
            text = "\\n사용 방법\\n• 냥냥시노비를 먼저 실행하세요.\\n• 접근성 설정에서 '냥냥시노비 자동 터치'를 켜세요.\\n• 화면 인식 권한을 허용하세요.\\n• 자동화는 명확히 인식한 화면에서만 동작합니다.\\n• 처음에는 반드시 직접 지켜보며 테스트하세요.\\n\\n주의: 이 프로젝트는 초기 프로토타입입니다. 게임 업데이트, 화면 배율, 팝업에 따라 인식이 실패할 수 있습니다. 게임 운영정책에 따른 사용 책임은 사용자에게 있습니다."
            textSize = 13f
            setTextColor(0xFFBFC5E8.toInt())
            setPadding(4, 18, 4, 4)
        }

        outer.addView(title)
        outer.addView(subtitle)
        outer.addView(status, LinearLayout.LayoutParams(-1, 0, 1f))
        outer.addView(accessibility)
        outer.addView(capture)
        outer.addView(stop)
        outer.addView(note)
        setContentView(ScrollView(this).apply { addView(outer) })
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = 12
            }
        }

    @Deprecated("Deprecated in Android API; kept for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            val intent = Intent(this, ScreenMonitorService::class.java).apply {
                putExtra(ScreenMonitorService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenMonitorService.EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(this, intent)
            status.text = "상태: 화면 인식 시작 요청됨\\n접근성 권한이 켜져 있고 게임 화면이 보이는지 확인하세요."
        } else if (requestCode == captureRequest) {
            status.text = "상태: 화면 인식 권한이 허용되지 않았습니다."
        }
    }
}

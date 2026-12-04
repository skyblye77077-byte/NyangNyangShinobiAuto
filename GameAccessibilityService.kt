package com.example.nyangauto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log
import android.view.accessibility.AccessibilityEvent

class GameAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onServiceConnected() {
        instance = this
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun tapNormalized(xRatio: Float, yRatio: Float, reason: String): Boolean {
        val dm = resources.displayMetrics
        val x = (dm.widthPixels * xRatio).coerceIn(1f, dm.widthPixels - 1f)
        val y = (dm.heightPixels * yRatio).coerceIn(1f, dm.heightPixels - 1f)
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 90))
            .build()
        Log.i(TAG, "Tap $reason at $x,$y")
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        private const val TAG = "NyangAutoTouch"
        @Volatile var instance: GameAccessibilityService? = null
            private set
    }
}

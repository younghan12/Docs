package com.youn.txtviewer.scroll

import android.os.Handler
import android.os.Looper

class ScrollEngine(
    private val onStepScroll: (deltaY: Int) -> Unit,
    private val onStayTick: (() -> Unit)? = null
) {
    private val handler = Handler(Looper.getMainLooper())

    var speedPxPerSec: Float = 260f
    var staySeconds: Float = 1.5f
    var resumeDelayMs: Long = 1200L
    var isAutoEnabled: Boolean = false
        private set

    private var isPausedForStay = false
    private var isPausedByUser = false
    private var lastTickMs = 0L

    private val loopRunnable = object : Runnable {
        override fun run() {
            if (!isAutoEnabled) return
            val now = System.currentTimeMillis()
            if (isPausedByUser || isPausedForStay) {
                handler.postDelayed(this, 100L)
                return
            }
            val dtSec = ((now - lastTickMs).coerceIn(1L, 100L)) / 1000f
            lastTickMs = now
            val step = (speedPxPerSec * dtSec).toInt().coerceAtLeast(1)
            onStepScroll(step)
            handler.postDelayed(this, 16L)
        }
    }

    private val stayResumeRunnable = Runnable {
        isPausedForStay = false
        lastTickMs = System.currentTimeMillis()
    }

    private val userResumeRunnable = Runnable {
        isPausedByUser = false
        lastTickMs = System.currentTimeMillis()
    }

    fun startAuto() {
        isAutoEnabled = true
        isPausedForStay = false
        isPausedByUser = false
        lastTickMs = System.currentTimeMillis()
        handler.removeCallbacks(loopRunnable)
        handler.post(loopRunnable)
    }

    fun stopAuto() {
        isAutoEnabled = false
        handler.removeCallbacks(loopRunnable)
        handler.removeCallbacks(stayResumeRunnable)
        handler.removeCallbacks(userResumeRunnable)
    }

    fun triggerStay() {
        if (!isAutoEnabled || staySeconds <= 0f) return
        isPausedForStay = true
        onStayTick?.invoke()
        handler.removeCallbacks(stayResumeRunnable)
        handler.postDelayed(stayResumeRunnable, (staySeconds * 1000f).toLong())
    }

    fun onUserTouch() {
        if (!isAutoEnabled) return
        isPausedByUser = true
        handler.removeCallbacks(userResumeRunnable)
        handler.postDelayed(userResumeRunnable, resumeDelayMs)
    }

    fun applyFling(velocityY: Float, targetScroll: (Int) -> Unit) {
        val impulse = (-velocityY * 0.22f).toInt()
        if (impulse != 0) {
            targetScroll(impulse)
        }
    }
}

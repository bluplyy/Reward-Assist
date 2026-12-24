package com.rewardautomator.reward_automator

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque
import kotlin.random.Random

/**
 * Serializes AccessibilityService gestures because Android only allows one active
 * gesture globally at a time (crucial when automating split-screen panes).
 */
class GestureDispatcher(private val service: AccessibilityService) {
    private data class QueuedGesture(
        val description: GestureDescription,
        val onDone: (Boolean) -> Unit,
    )

    private val handler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<QueuedGesture>()
    private var isDispatching = false
    private var timeoutRunnable: Runnable? = null

    fun clear() {
        handler.post {
            queue.clear()
            timeoutRunnable?.let { handler.removeCallbacks(it) }
            timeoutRunnable = null
            isDispatching = false
        }
    }

    fun enqueueTap(x: Float, y: Float, jitterPx: Int = 6, onDone: (Boolean) -> Unit = {}) {
        val jx = if (jitterPx > 0) Random.nextInt(-jitterPx, jitterPx + 1) else 0
        val jy = if (jitterPx > 0) Random.nextInt(-jitterPx, jitterPx + 1) else 0
        val targetX = (x + jx).coerceAtLeast(1f)
        val targetY = (y + jy).coerceAtLeast(1f)
        val duration = Random.nextLong(55L, 115L)

        val path = Path().apply {
            moveTo(targetX, targetY)
            lineTo(targetX + 0.5f, targetY + 0.5f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        enqueue(gesture, onDone)
    }

    fun enqueueSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 340L,
        jitterPx: Int = 10,
        onDone: (Boolean) -> Unit = {},
    ) {
        val sx = (startX + if (jitterPx > 0) Random.nextInt(-jitterPx, jitterPx + 1) else 0).coerceAtLeast(1f)
        val sy = (startY + if (jitterPx > 0) Random.nextInt(-jitterPx, jitterPx + 1) else 0).coerceAtLeast(1f)
        val ex = (endX + if (jitterPx > 0) Random.nextInt(-jitterPx, jitterPx + 1) else 0).coerceAtLeast(1f)
        val ey = (endY + if (jitterPx > 0) Random.nextInt(-jitterPx, jitterPx + 1) else 0).coerceAtLeast(1f)
        val dur = (durationMs + Random.nextLong(-40L, 65L)).coerceAtLeast(180L)

        val path = Path().apply {
            moveTo(sx, sy)
            // Slight curve so swipe feels natural
            val midX = (sx + ex) / 2f + Random.nextInt(-8, 9)
            val midY = (sy + ey) / 2f
            quadTo(midX, midY, ex, ey)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        enqueue(gesture, onDone)
    }

    private fun enqueue(gesture: GestureDescription, onDone: (Boolean) -> Unit) {
        handler.post {
            if (queue.size >= 8) {
                onDone(false)
                return@post
            }
            queue.addLast(QueuedGesture(gesture, onDone))
            pumpNext()
        }
    }

    private fun pumpNext() {
        if (isDispatching) return
        val next = queue.pollFirst() ?: return
        isDispatching = true

        val finish: (Boolean) -> Unit = finish@{ ok ->
            timeoutRunnable?.let { handler.removeCallbacks(it) }
            timeoutRunnable = null
            if (!isDispatching) return@finish
            isDispatching = false
            next.onDone(ok)
            // Small gap between consecutive gestures across split-screen panes
            handler.postDelayed({ pumpNext() }, 180L)
        }

        val watchdog = Runnable { finish(false) }
        timeoutRunnable = watchdog
        handler.postDelayed(watchdog, 2000L)

        val accepted = try {
            service.dispatchGesture(
                next.description,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        finish(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        finish(false)
                    }
                },
                handler,
            )
        } catch (_: Throwable) {
            false
        }

        if (!accepted) {
            finish(false)
        }
    }
}

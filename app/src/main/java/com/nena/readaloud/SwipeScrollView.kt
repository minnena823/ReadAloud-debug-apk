package com.nena.readaloud

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.ScrollView
import kotlin.math.abs

class SwipeScrollView(ctx: Context, attrs: AttributeSet?) : ScrollView(ctx, attrs) {
    var onSwipe: ((Int) -> Unit)? = null
    var blocked: () -> Boolean = { false }

    /** 手指正按在屏幕上 */
    var held = false
        private set
    private var x0 = 0f
    private var y0 = 0f
    private var t0 = 0L
    private var multi = false

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> held = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> held = false
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x
                y0 = e.y
                t0 = e.eventTime
                multi = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> multi = true
            MotionEvent.ACTION_UP -> {
                val dx = e.x - x0
                val dy = e.y - y0
                val d = resources.displayMetrics.density
                if (!multi && !blocked() && e.eventTime - t0 < 900 && abs(dx) > 70 * d && abs(dx) > 1.8f * abs(dy)) {
                    onSwipe?.invoke(if (dx < 0) 1 else -1)
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }
}

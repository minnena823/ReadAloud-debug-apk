package com.nena.readaloud

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView

class Overlay(private val svc: SpeakService) {
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var info: TextView? = null
    private var play: ImageButton? = null
    val shown: Boolean get() = root != null

    @Suppress("DEPRECATION")
    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    fun show() {
        if (root != null) return
        val ctx: Context = svc
        fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(8), dp(6), dp(8), dp(6))
        val bg = GradientDrawable()
        bg.setColor(0xDD202020.toInt())
        bg.cornerRadius = dp(16).toFloat()
        box.background = bg

        val tv = TextView(ctx)
        tv.setTextColor(Color.WHITE)
        tv.textSize = 12f
        tv.maxLines = 2
        tv.maxWidth = dp(240)
        box.addView(tv)

        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL

        fun btn(res: Int, onClick: () -> Unit): ImageButton {
            val b = ImageButton(ctx)
            b.setImageResource(res)
            b.setBackgroundColor(Color.TRANSPARENT)
            b.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            b.setOnClickListener { onClick() }
            return b
        }

        row.addView(btn(android.R.drawable.ic_media_previous) { svc.gotoChapter(svc.chapter - 1) })
        row.addView(btn(android.R.drawable.ic_media_rew) { svc.stepPara(-1) })
        val pb = btn(android.R.drawable.ic_media_play) { svc.toggle() }
        row.addView(pb)
        row.addView(btn(android.R.drawable.ic_media_ff) { svc.stepPara(1) })
        row.addView(btn(android.R.drawable.ic_media_next) { svc.gotoChapter(svc.chapter + 1) })
        val close = TextView(ctx)
        close.text = "✕"
        close.setTextColor(Color.WHITE)
        close.textSize = 18f
        close.setPadding(dp(10), 0, dp(6), 0)
        close.setOnClickListener { svc.setOverlay(false) }
        row.addView(close)
        box.addView(row)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dp(16)
        lp.y = dp(160)

        var sx = 0f
        var sy = 0f
        var ox = 0
        var oy = 0
        val drag = View.OnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX
                    sy = e.rawY
                    ox = lp.x
                    oy = lp.y
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = ox + (e.rawX - sx).toInt()
                    lp.y = oy + (e.rawY - sy).toInt()
                    try {
                        wm.updateViewLayout(box, lp)
                    } catch (e2: Exception) {
                    }
                }
            }
            true
        }
        box.setOnTouchListener(drag)
        tv.setOnTouchListener(drag)

        try {
            wm.addView(box, lp)
            root = box
            info = tv
            play = pb
        } catch (e: Exception) {
            root = null
        }
    }

    fun refresh() {
        val t = info ?: return
        val c = svc.content
        val ch = if (c != null && svc.chapter < c.count) c.titles[svc.chapter] else ""
        val p = svc.paras.getOrNull(svc.para) ?: ""
        t.text = ch + "\n" + p.take(30)
        play?.setImageResource(if (svc.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
    }

    fun hide() {
        val r = root ?: return
        try {
            wm.removeView(r)
        } catch (e: Exception) {
        }
        root = null
        info = null
        play = null
    }
}

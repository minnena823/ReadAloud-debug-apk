package com.nena.readaloud

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class Overlay(private val svc: SpeakService) {
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var ball: ImageView? = null
    private var ballLp: WindowManager.LayoutParams? = null
    private var menu: FrameLayout? = null
    private var playView: ImageView? = null
    private val rates = floatArrayOf(1.0f, 1.2f, 1.5f, 1.8f, 2.0f, 0.8f)
    val shown: Boolean get() = ball != null

    private fun dp(v: Int): Int = (v * svc.resources.displayMetrics.density + 0.5f).toInt()

    @Suppress("DEPRECATION")
    private fun type(): Int =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    private fun circle(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    private fun ring(playing: Boolean): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(Color.WHITE)
        g.setStroke(dp(if (playing) 3 else 1), if (playing) 0xFF1F7A6D.toInt() else 0x33000000)
        return g
    }

    fun show() {
        if (ball != null) return
        val size = dp(50)
        val iv = ImageView(svc)
        iv.setImageResource(R.drawable.ic_ball)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.setPadding(dp(3), dp(3), dp(3), dp(3))
        iv.background = ring(false)
        iv.elevation = dp(4).toFloat()
        iv.alpha = 0.95f
        val sw = svc.resources.displayMetrics.widthPixels
        val lp = WindowManager.LayoutParams(
            size, size, type(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = sw - size
        lp.y = svc.resources.displayMetrics.heightPixels / 3

        var sx = 0f
        var sy = 0f
        var ox = 0
        var oy = 0
        var moved = false
        iv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX
                    sy = e.rawY
                    ox = lp.x
                    oy = lp.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (hypot(e.rawX - sx, e.rawY - sy) > dp(8)) moved = true
                    if (moved) {
                        lp.x = ox + (e.rawX - sx).toInt()
                        lp.y = oy + (e.rawY - sy).toInt()
                        try {
                            wm.updateViewLayout(iv, lp)
                        } catch (x: Exception) {
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openMenu() else snap(iv, lp, size)
                }
            }
            true
        }
        try {
            wm.addView(iv, lp)
            ball = iv
            ballLp = lp
            refresh()
        } catch (e: Exception) {
            ball = null
            ballLp = null
        }
    }

    private fun snap(v: View, lp: WindowManager.LayoutParams, size: Int) {
        val dm = svc.resources.displayMetrics
        val target = if (lp.x + size / 2 < dm.widthPixels / 2) 0 else dm.widthPixels - size
        lp.y = lp.y.coerceIn(0, dm.heightPixels - size)
        val a = ValueAnimator.ofInt(lp.x, target)
        a.duration = 180
        a.addUpdateListener {
            lp.x = it.animatedValue as Int
            try {
                wm.updateViewLayout(v, lp)
            } catch (x: Exception) {
            }
        }
        a.start()
    }

    private fun entry(
        res: Int, text: String?, label: String, bg: Int, fg: Int, click: (View) -> Unit
    ): Pair<LinearLayout, View> {
        val size = dp(62)
        val col = LinearLayout(svc)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        val circleView: View
        if (text != null) {
            val t = TextView(svc)
            t.text = text
            t.gravity = Gravity.CENTER
            t.textSize = 15f
            t.setTextColor(fg)
            circleView = t
        } else {
            val iv = ImageView(svc)
            iv.setImageResource(res)
            iv.setColorFilter(fg)
            iv.setPadding(dp(18), dp(18), dp(18), dp(18))
            circleView = iv
        }
        circleView.background = circle(bg)
        circleView.setOnClickListener { click(circleView) }
        col.addView(circleView, LinearLayout.LayoutParams(size, size))
        val lb = TextView(svc)
        lb.text = label
        lb.textSize = 12f
        lb.setTextColor(Color.WHITE)
        lb.gravity = Gravity.CENTER
        lb.setPadding(0, dp(6), 0, 0)
        col.addView(lb)
        return Pair(col, circleView)
    }

    private fun openMenu() {
        if (menu != null) return
        val b = ball ?: return
        val lp0 = ballLp ?: return
        val dm = svc.resources.displayMetrics
        val root = FrameLayout(svc)
        root.setBackgroundColor(0xB3000000.toInt())
        root.setOnClickListener { closeMenu() }

        val cx = lp0.x + b.width / 2
        val cy = lp0.y + b.height / 2
        val onRight = cx > dm.widthPixels / 2
        val accent = 0xFF1F7A6D.toInt()
        val items = ArrayList<LinearLayout>()

        val play = entry(
            if (svc.playing) R.drawable.ic_pause else R.drawable.ic_play, null, "播放", accent, Color.WHITE
        ) {
            if (svc.book == null) {
                Toast.makeText(svc, "先在 app 里打开一本书", Toast.LENGTH_SHORT).show()
                closeMenu()
                svc.openReader()
            } else {
                svc.toggle()
            }
        }
        playView = play.second as? ImageView
        items.add(play.first)
        val speed = entry(0, String.format("%.1fx", Prefs.rate), "语速", Color.WHITE, 0xFF222222.toInt()) { v ->
            var idx = rates.indexOfFirst { Math.abs(it - Prefs.rate) < 0.05f }
            idx = (idx + 1) % rates.size
            Prefs.rate = rates[idx]
            (v as TextView).text = String.format("%.1fx", Prefs.rate)
            svc.applyParams()
        }
        items.add(speed.first)
        items.add(entry(R.drawable.ic_shelf, null, "回到阅读", Color.WHITE, 0xFF222222.toInt()) {
            closeMenu()
            svc.openReader()
        }.first)
        items.add(entry(R.drawable.ic_close, null, "关闭悬浮窗", Color.WHITE, 0xFF222222.toInt()) {
            Prefs.overlay = false
            svc.setOverlay(false)
        }.first)

        val n = items.size
        val w = dp(84)
        val h = dp(96)
        val radius = dp(150).toFloat()
        val span: Double = 140.0
        val dirX = if (onRight) -1.0 else 1.0
        for ((i, v) in items.withIndex()) {
            val ang = Math.toRadians(-span / 2.0 + span * i.toDouble() / (n - 1).toDouble())
            val fx = (cx + dirX * radius * cos(ang) + dirX * dp(10)).toFloat()
            val fy = (cy + radius * sin(ang)).toFloat()
            val px = (fx - w / 2f).toInt().coerceIn(dp(8), dm.widthPixels - w - dp(8))
            val py = (fy - h / 2f).toInt().coerceIn(dp(40), dm.heightPixels - h - dp(40))
            val lp = FrameLayout.LayoutParams(w, h)
            lp.leftMargin = px
            lp.topMargin = py
            v.layoutParams = lp
            root.addView(v)
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        try {
            wm.addView(root, lp)
            menu = root
            b.visibility = View.INVISIBLE
        } catch (e: Exception) {
            menu = null
        }
    }

    private fun closeMenu() {
        val m = menu ?: return
        try {
            wm.removeView(m)
        } catch (e: Exception) {
        }
        menu = null
        playView = null
        ball?.visibility = View.VISIBLE
    }

    fun refresh() {
        ball?.background = ring(svc.playing)
        playView?.setImageResource(if (svc.playing) R.drawable.ic_pause else R.drawable.ic_play)
    }

    fun hide() {
        closeMenu()
        val r = ball ?: return
        try {
            wm.removeView(r)
        } catch (e: Exception) {
        }
        ball = null
        ballLp = null
    }
}

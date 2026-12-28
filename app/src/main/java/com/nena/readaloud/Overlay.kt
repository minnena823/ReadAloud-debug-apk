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
import android.widget.TextView
import android.widget.Toast
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class Overlay(private val svc: SpeakService) {
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var ball: TextView? = null
    private var ballLp: WindowManager.LayoutParams? = null
    private var menu: FrameLayout? = null
    private var playView: TextView? = null
    private var favView: TextView? = null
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

    fun show() {
        if (ball != null) return
        val size = dp(46)
        val tv = TextView(svc)
        tv.gravity = Gravity.CENTER
        tv.setTextColor(Color.WHITE)
        tv.textSize = 16f
        tv.background = circle(0xDD1E88E5.toInt())
        tv.alpha = 0.9f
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
        tv.setOnTouchListener { _, e ->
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
                            wm.updateViewLayout(tv, lp)
                        } catch (x: Exception) {
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openMenu() else snap(tv, lp, size)
                }
            }
            true
        }
        try {
            wm.addView(tv, lp)
            ball = tv
            ballLp = lp
            refresh()
        } catch (e: Exception) {
            ball = null
            ballLp = null
        }
    }

    private fun snap(tv: View, lp: WindowManager.LayoutParams, size: Int) {
        val dm = svc.resources.displayMetrics
        val target = if (lp.x + size / 2 < dm.widthPixels / 2) 0 else dm.widthPixels - size
        lp.y = lp.y.coerceIn(0, dm.heightPixels - size)
        val a = ValueAnimator.ofInt(lp.x, target)
        a.duration = 180
        a.addUpdateListener {
            lp.x = it.animatedValue as Int
            try {
                wm.updateViewLayout(tv, lp)
            } catch (x: Exception) {
            }
        }
        a.start()
    }

    private fun item(label: String, bg: Int, fg: Int, size: Int, click: () -> Unit): TextView {
        val t = TextView(svc)
        t.text = label
        t.gravity = Gravity.CENTER
        t.textSize = if (label.length > 2) 13f else 20f
        t.setTextColor(fg)
        t.background = circle(bg)
        t.setOnClickListener { click() }
        t.layoutParams = FrameLayout.LayoutParams(size, size)
        return t
    }

    private fun openMenu() {
        if (menu != null) return
        val b = ball ?: return
        val lp0 = ballLp ?: return
        val dm = svc.resources.displayMetrics
        val big = dp(52)
        val root = FrameLayout(svc)
        root.setBackgroundColor(0xAA000000.toInt())
        root.setOnClickListener { closeMenu() }

        val cx = lp0.x + b.width / 2
        val cy = lp0.y + b.height / 2 + dp(12)
        val onRight = cx > dm.widthPixels / 2

        val actions = ArrayList<TextView>()
        val playT = item(if (svc.playing) "⏸" else "▶", 0xFFE53935.toInt(), Color.WHITE, big) {
            if (svc.book == null) {
                Toast.makeText(svc, "先在 app 里打开一本书", Toast.LENGTH_SHORT).show()
                svc.openReader()
                closeMenu()
            } else {
                svc.toggle()
            }
        }
        playView = playT
        actions.add(playT)
        actions.add(item("⏮", Color.WHITE, 0xFF222222.toInt(), big) { svc.stepSent(-1) })
        actions.add(item("⏭", Color.WHITE, 0xFF222222.toInt(), big) { svc.stepSent(1) })
        val fav = item(if (svc.book?.favorite == true) "♥" else "♡", Color.WHITE, 0xFFE53935.toInt(), big) {
            val f = svc.toggleFavorite()
            favView?.text = if (f) "♥" else "♡"
        }
        favView = fav
        actions.add(fav)
        val speed = item(String.format("%.1fx", Prefs.rate), Color.WHITE, 0xFF222222.toInt(), big) {}
        speed.setOnClickListener {
            var idx = rates.indexOfFirst { Math.abs(it - Prefs.rate) < 0.05f }
            idx = (idx + 1) % rates.size
            Prefs.rate = rates[idx]
            speed.text = String.format("%.1fx", Prefs.rate)
            svc.applyParams()
        }
        actions.add(speed)
        actions.add(item("📖", Color.WHITE, 0xFF222222.toInt(), big) {
            closeMenu()
            svc.openReader()
        })
        actions.add(item("关", Color.WHITE, 0xFF222222.toInt(), big) {
            Prefs.overlay = false
            svc.setOverlay(false)
        })

        val n = actions.size
        val radius = dp(120).toFloat()
        for ((i, v) in actions.withIndex()) {
            val deg = 110.0 + (140.0 * i / (n - 1))
            val rad = Math.toRadians(deg)
            val dx = (cos(rad) * radius).toFloat() * (if (onRight) 1f else -1f)
            val dy = (-sin(rad) * radius).toFloat()
            val px = (cx + dx - big / 2).toInt().coerceIn(0, dm.widthPixels - big)
            val py = (cy + dy - big / 2).toInt().coerceIn(0, dm.heightPixels - big)
            val lp = v.layoutParams as FrameLayout.LayoutParams
            lp.leftMargin = px
            lp.topMargin = py
            root.addView(v, lp)
        }
        val center = item("收", 0xFF1E88E5.toInt(), Color.WHITE, dp(46)) { closeMenu() }
        val clp = center.layoutParams as FrameLayout.LayoutParams
        clp.leftMargin = (lp0.x).coerceIn(0, dm.widthPixels - dp(46))
        clp.topMargin = (lp0.y + dp(12)).coerceIn(0, dm.heightPixels - dp(46))
        root.addView(center, clp)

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
        favView = null
        ball?.visibility = View.VISIBLE
    }

    fun refresh() {
        ball?.text = if (svc.playing) "⏸" else "听"
        playView?.text = if (svc.playing) "⏸" else "▶"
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

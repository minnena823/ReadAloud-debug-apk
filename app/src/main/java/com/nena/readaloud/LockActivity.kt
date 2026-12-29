package com.nena.readaloud

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class LockActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private lateinit var play: ImageView
    private lateinit var fav: ImageView
    private var rx: BroadcastReceiver? = null
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 600)
        }
    }

    private fun btn(res: Int, size: Int, click: () -> Unit): ImageView {
        val v = ImageView(this)
        v.setImageResource(res)
        v.setColorFilter(Color.WHITE)
        v.setPadding(dp(14), dp(14), dp(14), dp(14))
        v.setOnClickListener { click() }
        v.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).also {
            it.leftMargin = dp(8)
            it.rightMargin = dp(8)
        }
        return v
    }

    private fun dp(x: Int): Int = (x * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.setBackgroundColor(0xFF111111.toInt())
        col.setPadding(dp(24), dp(24), dp(24), dp(24))
        title = TextView(this)
        title.setTextColor(Color.WHITE)
        title.textSize = 22f
        title.gravity = Gravity.CENTER
        sub = TextView(this)
        sub.setTextColor(0xFFAAAAAA.toInt())
        sub.textSize = 14f
        sub.gravity = Gravity.CENTER
        sub.setPadding(0, dp(8), 0, dp(40))
        col.addView(title)
        col.addView(sub)
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER
        row.addView(btn(android.R.drawable.ic_media_previous, 64) { SpeakService.instance?.stepSent(-1) })
        play = btn(android.R.drawable.ic_media_pause, 80) { SpeakService.instance?.toggle() }
        row.addView(play)
        row.addView(btn(android.R.drawable.ic_media_next, 64) { SpeakService.instance?.stepSent(1) })
        fav = btn(R.drawable.ic_heart, 56) {
            SpeakService.instance?.toggleFavorite()
            refresh()
        }
        row.addView(fav)
        col.addView(row)
        val hint = TextView(this)
        hint.text = "解锁手机后自动关闭"
        hint.setTextColor(0xFF666666.toInt())
        hint.textSize = 12f
        hint.gravity = Gravity.CENTER
        hint.setPadding(0, dp(48), 0, 0)
        col.addView(hint)
        setContentView(col)
        rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                finish()
            }
        }
        try {
            registerReceiver(rx, IntentFilter(Intent.ACTION_USER_PRESENT))
        } catch (e: Throwable) {
        }
    }

    private fun refresh() {
        val s = SpeakService.instance
        if (s == null) {
            finish()
            return
        }
        title.text = s.book?.title ?: "朗读"
        sub.text = s.book?.author ?: ""
        play.setImageResource(if (s.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        fav.setImageResource(if (s.book?.favorite == true) R.drawable.ic_heart_fill else R.drawable.ic_heart)
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        try {
            rx?.let { unregisterReceiver(it) }
        } catch (e: Throwable) {
        }
        super.onDestroy()
    }
}

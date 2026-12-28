package com.nena.readaloud

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class StatsActivity : AppCompatActivity() {
    private lateinit var box: LinearLayout

    private fun tv(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.setTypeface(null, android.graphics.Typeface.BOLD)
        return v
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)
        val bar = tv("←  我的", 18f, 0xFFFFFFFF.toInt())
        bar.setBackgroundColor(0xFF1E88E5.toInt())
        bar.setPadding(dp(16), dp(16), dp(16), dp(16))
        bar.setOnClickListener { finish() }
        root.addView(bar)
        val sv = ScrollView(this)
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(10), dp(14), dp(24))
        sv.addView(box)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        SpeakService.instance?.saveProgress()
        render()
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = Pal.round(Pal.card, dp(10).toFloat())
        c.setPadding(dp(14), dp(12), dp(14), dp(12))
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(10)
        c.layoutParams = lp
        return c
    }

    private fun render() {
        box.removeAllViews()
        val st = Store.stats
        val c1 = card()
        c1.addView(tv("我的收听", 17f, Pal.text, true))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(12), 0, 0)
        fun cell(num: String, label: String) {
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = Gravity.CENTER
            col.addView(tv(num, 24f, 0xFFE53935.toInt(), true))
            col.addView(tv(label, 12f, Pal.sub))
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        cell(st.days.size.toString(), "累计收听(天)")
        cell(String.format(Locale.US, "%.2f", st.readChars / 10000.0), "累计字数(万)")
        cell(String.format(Locale.US, "%.1f", st.listenMs / 3600000.0), "累计时长(小时)")
        c1.addView(row)
        box.addView(c1)

        val c2 = card()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val days = ArrayList<Pair<String, Long>>()
        for (i in 0 until 7) {
            val k = fmt.format(cal.time)
            days.add(Pair(k, st.dailyMs[k] ?: 0L))
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        val week = days.sumOf { it.second }
        c2.addView(tv("本周收听 " + (week / 60000) + " 分钟", 17f, Pal.text, true))
        val maxMs = maxOf(1L, days.maxOf { it.second })
        for ((k, ms) in days) {
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            line.gravity = Gravity.CENTER_VERTICAL
            line.setPadding(0, dp(6), 0, 0)
            line.addView(tv(k.substring(5), 12f, Pal.sub), LinearLayout.LayoutParams(dp(52), -2))
            val barv = android.view.View(this)
            barv.background = Pal.round(0xFF1E88E5.toInt(), dp(3).toFloat())
            val w = maxOf(dp(2), ((ms * 1.0 / maxMs) * dp(170)).toInt())
            line.addView(barv, LinearLayout.LayoutParams(w, dp(10)))
            val t = tv(" " + (ms / 60000) + " 分钟", 12f, Pal.text)
            line.addView(t)
            c2.addView(line)
        }
        box.addView(c2)

        val c3 = card()
        val totalWords = Store.books.sumOf { maxOf(0L, it.words) }
        c3.addView(tv("书架", 17f, Pal.text, true))
        c3.addView(tv("共 " + Store.books.size + " 本书,合计 " + String.format(Locale.US, "%.1f", totalWords / 10000.0) + " 万字", 14f, Pal.sub))
        c3.addView(tv("听单 " + Store.playlists.size + " 个", 14f, Pal.sub))
        box.addView(c3)
    }
}

package com.nena.readaloud

import android.content.Intent
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MinePage(
    private val act: AppCompatActivity,
    private val onToggleOverlay: () -> Unit,
    private val onChanged: () -> Unit
) {
    val view = ScrollView(act)
    private val box = LinearLayout(act)

    init {
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(24))
        view.addView(box)
        refresh()
    }

    private fun tv(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.setTypeface(null, android.graphics.Typeface.BOLD)
        return v
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(act)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(act.dp(8), act.dp(8), act.dp(8), act.dp(8))
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = act.dp(16)
        c.layoutParams = lp
        return c
    }

    private fun row(label: String, value: String?, click: (() -> Unit)?): LinearLayout {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, act.dp(16), 0, act.dp(16))
        val l = tv(label, 15f, Pal.text)
        r.addView(l, LinearLayout.LayoutParams(0, -2, 1f))
        if (value != null) r.addView(tv(value, 14f, Pal.sub))
        if (click != null) r.setOnClickListener { click() }
        return r
    }

    private fun switchRow(label: String, on: Boolean, change: (Boolean) -> Unit): LinearLayout {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, act.dp(8), 0, act.dp(8))
        r.addView(tv(label, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val sw = SwitchCompat(act)
        sw.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sw.isChecked = on
        sw.setOnCheckedChangeListener { b, v ->
            if (b.isPressed) change(v)
        }
        r.addView(sw)
        return r
    }

    fun refresh() {
        box.removeAllViews()
        view.setBackgroundColor(Pal.bg)
        val st = Store.stats
        val c1 = card()
        c1.addView(tv("我的收听", 15f, Pal.sub))
        val nums = LinearLayout(act)
        nums.orientation = LinearLayout.HORIZONTAL
        nums.setPadding(0, act.dp(12), 0, 0)
        fun cell(num: String, label: String) {
            val col = LinearLayout(act)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = Gravity.CENTER
            col.addView(tv(num, 26f, Pal.text, false))
            col.addView(tv(label, 12f, Pal.sub))
            nums.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        cell(st.days.size.toString(), "累计收听(天)")
        cell(String.format(Locale.US, "%.2f", st.readChars / 10000.0), "累计字数(万)")
        cell(String.format(Locale.US, "%.1f", st.listenMs / 3600000.0), "累计时长(小时)")
        c1.addView(nums)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        var week = 0L
        for (i in 0 until 7) {
            week += st.dailyMs[fmt.format(cal.time)] ?: 0L
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        val tags = Store.books.flatMap { it.tags }.distinct().size
        val authors = Store.books.map { it.author }.filter { it.isNotBlank() }.distinct().size
        val cps = Store.books.map { it.cp }.filter { it.isNotBlank() }.distinct().size
        val sub = tv(
            "本周收听 " + (week / 60000) + " 分钟  ·  书架 " + Store.books.size + " 本\n" +
                "标签 " + tags + " 个  ·  作者 " + authors + " 位  ·  CP " + cps + " 个",
            13f, Pal.sub
        )
        sub.setLineSpacing(0f, 1.3f)
        sub.setPadding(0, act.dp(12), 0, act.dp(4))
        c1.addView(sub)
        c1.addView(row("书库统计(标签 / 作者 / CP)", "›") { LibraryStats.show(act) })
        c1.addView(row("年度阅读报告", "›") { ReportDialog(act).show() })
        box.addView(c1)

        val c2 = card()
        c2.addView(tv("设置", 15f, Pal.sub))
        c2.addView(switchRow("夜间模式", Prefs.night) {
            Prefs.night = it
            onChanged()
        })
        c2.addView(switchRow("悬浮窗(桌面小图标)", Prefs.overlay) { onToggleOverlay() })
        c2.addView(row("阅读设置", "›") { SettingsUi.show(act, { onChanged() }, null) })
        c2.addView(row("朗读设置", "›") { SettingsUi.listen(act) })
        c2.addView(row("语音库(离线音源)", "›") { act.startActivity(Intent(act, VoiceActivity::class.java)) })
        c2.addView(row("书架视图", if (Prefs.view == 0) "网格" else "列表") {
            Prefs.view = 1 - Prefs.view
            onChanged()
        })
        c2.addView(row("关于", "书叶集 Vleaf") {
            AlertDialog.Builder(act).setTitle("书叶集 Vleaf")
                .setMessage("导入 epub / txt,按句朗读,离线语音库。\n版本 1.9")
                .setPositiveButton("好", null).show()
        })
        box.addView(c2)
    }
}

package com.nena.readaloud

import android.content.Intent
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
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
        r.addView(tv(label, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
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
        nums.setPadding(0, act.dp(12), 0, act.dp(8))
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
        box.addView(c1)

        val c2 = card()
        c2.addView(tv("设置", 15f, Pal.sub))
        c2.addView(switchRow("夜间模式", Prefs.night) {
            Prefs.night = it
            onChanged()
        })
        c2.addView(switchRow("悬浮窗", Prefs.overlay) { onToggleOverlay() })
        c2.addView(row("设置", "›") { act.startActivity(Intent(act, SettingsActivity::class.java)) })
        c2.addView(row("语音库", "›") { act.startActivity(Intent(act, VoiceActivity::class.java)) })
        c2.addView(row("视图设置", "›") { act.startActivity(Intent(act, SettingsActivity::class.java).putExtra("page", "view")) })
        c2.addView(row("阅读统计", "›") { ReadingStatsDialog(act).show() })
        val ver = try {
            act.packageManager.getPackageInfo(act.packageName, 0).versionName ?: "1.9"
        } catch (e: Exception) {
            "1.9"
        }
        c2.addView(row("关于", "版本 $ver") {
            AlertDialog.Builder(act).setTitle("关于").setMessage("版本 $ver").setPositiveButton("好", null).show()
        })
        box.addView(c2)
    }
}

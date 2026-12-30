package com.nena.readaloud

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

object SettingsUi {
    private fun label(act: AppCompatActivity, t: String, size: Float = 13f, color: Int = Pal.sub): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun pill(act: AppCompatActivity, t: String, on: Boolean, click: () -> Unit): TextView {
        val v = label(act, t, 13f, if (on) 0xFFFFFFFF.toInt() else Pal.text)
        v.gravity = Gravity.CENTER
        v.setPadding(act.dp(14), act.dp(7), act.dp(14), act.dp(7))
        v.background = Pal.round(if (on) Pal.accent else Pal.card, act.dp(16).toFloat())
        v.setOnClickListener { click() }
        return v
    }

    private fun container(act: AppCompatActivity): Pair<BottomSheetDialog, LinearLayout> {
        val dlg = BottomSheetDialog(act)
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        val g = GradientDrawable()
        g.setColor(Pal.bg)
        val r = act.dp(18).toFloat()
        g.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        box.background = g
        box.setPadding(act.dp(20), act.dp(16), act.dp(20), act.dp(18))
        return Pair(dlg, box)
    }

    private fun present(dlg: BottomSheetDialog, box: View, dim: Boolean) {
        dlg.setContentView(box)
        dlg.show()
        dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        if (!dim) dlg.window?.setDimAmount(0f)
        dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.skipCollapsed = true
    }

    private fun stepper(act: AppCompatActivity, name: String, value: () -> String, minus: () -> Unit, plus: () -> Unit): LinearLayout {
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val n = label(act, name)
        row.addView(n)
        val val_ = label(act, value(), 14f, Pal.text)
        val_.gravity = Gravity.CENTER
        fun btn(t: String, f: () -> Unit): TextView {
            val b = label(act, t, 16f, Pal.text)
            b.gravity = Gravity.CENTER
            b.background = Pal.round(Pal.card, act.dp(16).toFloat())
            b.setOnClickListener {
                f()
                val_.text = value()
            }
            return b
        }
        val lp = LinearLayout.LayoutParams(act.dp(34), act.dp(32))
        lp.leftMargin = act.dp(10)
        row.addView(btn("−", minus), lp)
        row.addView(val_, LinearLayout.LayoutParams(act.dp(44), -2))
        row.addView(btn("+", plus), LinearLayout.LayoutParams(act.dp(34), act.dp(32)))
        return row
    }

    fun show(act: AppCompatActivity, onChange: () -> Unit, pickFont: (() -> Unit)?) {
        val (dlg, box) = container(act)

        val r1 = LinearLayout(act)
        r1.orientation = LinearLayout.HORIZONTAL
        r1.addView(stepper(act, "字号", { Prefs.font.toString() }, {
            Prefs.font = (Prefs.font - 1).coerceAtLeast(12)
            onChange()
        }, {
            Prefs.font = (Prefs.font + 1).coerceAtMost(48)
            onChange()
        }), LinearLayout.LayoutParams(0, -2, 1f))
        r1.addView(stepper(act, "行距", { String.format("%.1f", Prefs.lineSp) }, {
            Prefs.lineSp = (Prefs.lineSp - 0.1f).coerceAtLeast(1.0f)
            onChange()
        }, {
            Prefs.lineSp = (Prefs.lineSp + 0.1f).coerceAtMost(2.6f)
            onChange()
        }), LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(r1)

        val r2 = LinearLayout(act)
        r2.orientation = LinearLayout.HORIZONTAL
        r2.gravity = Gravity.CENTER_VERTICAL
        r2.setPadding(0, act.dp(16), 0, 0)
        r2.addView(label(act, "背景"))
        val cur = if (Prefs.night) 5 else Prefs.theme.coerceIn(0, 4)
        val circles = ArrayList<View>()
        for ((i, th) in Themes.list.withIndex()) {
            val v = View(act)
            val g = GradientDrawable()
            g.shape = GradientDrawable.OVAL
            g.setColor(th.bg)
            g.setStroke(act.dp(if (i == cur) 2 else 1), if (i == cur) Pal.accent else 0xFFBDBDBD.toInt())
            v.background = g
            val lp = LinearLayout.LayoutParams(act.dp(30), act.dp(30))
            lp.leftMargin = act.dp(12)
            v.layoutParams = lp
            v.setOnClickListener {
                if (i == 5) {
                    Prefs.night = true
                } else {
                    Prefs.night = false
                    Prefs.theme = i
                }
                onChange()
                dlg.dismiss()
            }
            r2.addView(v)
            circles.add(v)
        }
        box.addView(r2)

        val r3 = LinearLayout(act)
        r3.orientation = LinearLayout.HORIZONTAL
        r3.gravity = Gravity.CENTER_VERTICAL
        r3.setPadding(0, act.dp(16), 0, 0)
        r3.addView(label(act, "字体"))
        val hs = HorizontalScrollView(act)
        hs.isHorizontalScrollBarEnabled = false
        val chips = LinearLayout(act)
        chips.orientation = LinearLayout.HORIZONTAL
        hs.addView(chips)
        r3.addView(hs, LinearLayout.LayoutParams(0, -2, 1f).also { it.leftMargin = act.dp(12) })
        fun renderFonts() {
            chips.removeAllViews()
            val names = ArrayList(Fonts.names)
            if (Prefs.fontFile.isNotEmpty()) names.add("自定义")
            for ((i, n) in names.withIndex()) {
                val c = pill(act, n.substringBefore("("), Prefs.fontIdx == i) {
                    Prefs.fontIdx = i
                    onChange()
                    renderFonts()
                }
                val lp = LinearLayout.LayoutParams(-2, -2)
                lp.rightMargin = act.dp(8)
                chips.addView(c, lp)
            }
            if (pickFont != null) {
                val c = pill(act, "导入字体+", false) {
                    dlg.dismiss()
                    pickFont()
                }
                chips.addView(c)
            }
        }
        renderFonts()
        box.addView(r3)

        val r4 = LinearLayout(act)
        r4.orientation = LinearLayout.HORIZONTAL
        r4.gravity = Gravity.CENTER_VERTICAL
        r4.setPadding(0, act.dp(16), 0, 0)
        val lcol = LinearLayout(act)
        lcol.gravity = Gravity.CENTER_VERTICAL
        lcol.addView(label(act, "段首缩进"))
        r4.addView(lcol, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = SwitchCompat(act)
        sw.isChecked = Prefs.indent
        sw.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sw.setOnCheckedChangeListener { _, on ->
            Prefs.indent = on
            onChange()
        }
        lcol.addView(sw, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = act.dp(10) })
        val slp = sleepBlock(act)
        slp.orientation = LinearLayout.HORIZONTAL
        slp.gravity = Gravity.CENTER_VERTICAL
        slp.setPadding(0, 0, 0, 0)
        (slp.getChildAt(0) as TextView).setPadding(0, 0, act.dp(10), 0)
        r4.addView(slp, LinearLayout.LayoutParams(0, -2, 1f).also { it.leftMargin = act.dp(10) })
        val b1 = label(act, "朗读设置", 14f, Pal.accent)
        b1.setPadding(act.dp(10), act.dp(6), act.dp(10), act.dp(6))
        b1.setOnClickListener {
            dlg.dismiss()
            listen(act)
        }
        val b2 = label(act, "语音库", 14f, Pal.accent)
        b2.setPadding(act.dp(10), act.dp(6), 0, act.dp(6))
        b2.setOnClickListener {
            dlg.dismiss()
            act.startActivity(Intent(act, VoiceActivity::class.java))
        }
        box.addView(r4)
        val r5 = LinearLayout(act)
        r5.orientation = LinearLayout.HORIZONTAL
        r5.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        r5.setPadding(0, act.dp(14), 0, 0)
        r5.addView(b1)
        r5.addView(b2)
        box.addView(r5)

        present(dlg, box, false)
    }

    private fun sleepBlock(act: AppCompatActivity): LinearLayout {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, act.dp(16), 0, act.dp(2))
        val names = arrayOf("不开启", "播完本章", "10 分钟", "20 分钟", "30 分钟", "45 分钟", "60 分钟", "90 分钟", "自定义时长…")
        val mins = intArrayOf(0, -1, 10, 20, 30, 45, 60, 90, -2)
        val btn = TextView(act)
        btn.textSize = 14f
        btn.setTextColor(Pal.text)
        btn.setPadding(act.dp(16), act.dp(10), act.dp(16), act.dp(10))
        btn.background = Pal.round(Pal.card, act.dp(16).toFloat())
        val cap = TextView(act)
        cap.text = "定时关闭"
        cap.textSize = 13f
        cap.setTextColor(Pal.sub)
        cap.setPadding(0, 0, 0, act.dp(6))
        box.addView(cap)
        box.addView(btn, LinearLayout.LayoutParams(-2, -2))
        fun sel(): Int {
            val s = SpeakService.instance ?: return 0
            if (s.sleepChapter >= 0) return 1
            if (s.sleepEndAt > 0L) {
                val k = mins.indexOf(s.sleepMinutes)
                return if (k >= 2) k else 8
            }
            return 0
        }
        fun refresh() {
            val s = SpeakService.instance
            val cur = sel()
            var t = names[cur].removeSuffix("…")
            if (s != null && s.sleepEndAt > 0L) t = (if (cur == 8) s.sleepMinutes.toString() + " 分钟" else t) + "(剩约 " + maxOf(1L, (s.sleepEndAt - android.os.SystemClock.elapsedRealtime()) / 60000L) + " 分钟)"
            btn.text = t + "  ▾"
        }
        btn.setOnClickListener {
            val pm = android.widget.PopupMenu(act, btn)
            for (i in names.indices) pm.menu.add(0, i, i, names[i])
            pm.setOnMenuItemClickListener { item ->
                val svc = SpeakService.instance
                val i = item.itemId
                if (svc == null) {
                    Toast.makeText(act, "请先开始朗读再设置定时", Toast.LENGTH_SHORT).show()
                } else when (mins[i]) {
                    0 -> svc.cancelSleep()
                    -1 -> svc.setSleepChapterEnd()
                    -2 -> Dialogs.input(act, "自定义时长(分钟)", "", "1 到 600") { t ->
                        val n = t.trim().toIntOrNull()
                        if (n != null && n in 1..600) {
                            svc.setSleepMinutes(n)
                            refresh()
                        } else Toast.makeText(act, "请输入 1 到 600 之间的分钟数", Toast.LENGTH_SHORT).show()
                    }
                    else -> svc.setSleepMinutes(mins[i])
                }
                refresh()
                true
            }
            pm.show()
        }
        refresh()
        return box
    }

    fun listen(act: AppCompatActivity) {
        val svc = SpeakService.instance
        val (dlg, box) = container(act)
        box.addView(label(act, "朗读设置", 16f, Pal.text))

        fun bar(max: Int, prog: Int, change: (Int) -> Unit, done: () -> Unit): SeekBar {
            val sb = SeekBar(act)
            sb.max = max
            sb.progress = prog
            sb.progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
            sb.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(x: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) change(p)
                }

                override fun onStartTrackingTouch(x: SeekBar?) {}
                override fun onStopTrackingTouch(x: SeekBar?) {
                    done()
                }
            })
            return sb
        }

        val rl = label(act, "语速 " + String.format("%.1f", Prefs.rate) + "x", 13f, Pal.sub)
        rl.setPadding(0, act.dp(14), 0, 0)
        box.addView(rl)
        box.addView(bar(25, Math.round((Prefs.rate - 0.5f) * 10), { p ->
            Prefs.rate = 0.5f + p / 10f
            rl.text = "语速 " + String.format("%.1f", Prefs.rate) + "x"
        }, { svc?.applyParams() }))
        val pl = label(act, "语调(仅系统语音) " + String.format("%.2f", Prefs.pitch), 13f, Pal.sub)
        pl.setPadding(0, act.dp(10), 0, 0)
        box.addView(pl)
        box.addView(bar(30, Math.round((Prefs.pitch - 0.5f) / 0.05f), { p ->
            Prefs.pitch = 0.5f + p * 0.05f
            pl.text = "语调(仅系统语音) " + String.format("%.2f", Prefs.pitch)
        }, { svc?.applyParams() }))

        val lg = label(act, "朗读语言", 13f, Pal.sub)
        lg.setPadding(0, act.dp(14), 0, act.dp(6))
        box.addView(lg)
        val chips = LinearLayout(act)
        chips.orientation = LinearLayout.VERTICAL
        fun renderLang() {
            chips.removeAllViews()
            for (start in 0 until minOf(5, Prefs.LANGS.size) step 5) {
                val line = LinearLayout(act)
                line.orientation = LinearLayout.HORIZONTAL
                for (i in start until minOf(start + 5, minOf(5, Prefs.LANGS.size))) {
                    val c = pill(act, Prefs.LANGS[i], Prefs.lang == i) {
                        if (Prefs.lang != i) {
                            Prefs.lang = i
                            svc?.applyLanguage()
                            svc?.applyParams()
                            renderLang()
                        }
                    }
                    c.maxLines = 1
                    c.ellipsize = null
                    val lp = LinearLayout.LayoutParams(0, -2, 1f)
                    lp.rightMargin = act.dp(8)
                    lp.bottomMargin = act.dp(8)
                    line.addView(c, lp)
                }
                chips.addView(line, LinearLayout.LayoutParams(-1, -2))
            }
        }
        renderLang()
        box.addView(chips)

        box.addView(VoicePick.pauseBlock(act, Pal.accent, Pal.text, Pal.sub, Pal.card))
        box.addView(VoicePick.build(act, Pal.accent, Pal.text, Pal.sub, Pal.card))
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, act.dp(2), 0, 0)
        val v1 = label(act, "设置语音库 ›", 14f, Pal.accent)
        v1.setOnClickListener {
            dlg.dismiss()
            act.startActivity(Intent(act, VoiceActivity::class.java))
        }
        row.addView(v1)
        box.addView(row)
        present(dlg, box, true)
    }
}

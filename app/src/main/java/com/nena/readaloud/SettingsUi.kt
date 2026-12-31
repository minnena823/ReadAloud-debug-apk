package com.nena.readaloud

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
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

    private fun cell(act: AppCompatActivity): LinearLayout {
        val l = LinearLayout(act)
        l.gravity = Gravity.CENTER_VERTICAL
        l.minimumHeight = act.dp(34)
        return l
    }

    /** 左右各占一半的一行,两列在整个面板里上下对齐 */
    private fun pair(act: AppCompatActivity, left: View, right: View): LinearLayout {
        val r = LinearLayout(act)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, act.dp(12), 0, 0)
        r.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(right, LinearLayout.LayoutParams(0, -2, 1f))
        return r
    }

    private fun switchCell(act: AppCompatActivity, name: String, on: Boolean, change: (Boolean) -> Unit): LinearLayout {
        val l = cell(act)
        l.addView(label(act, name))
        val sw = SwitchCompat(act)
        sw.isChecked = on
        sw.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sw.setOnCheckedChangeListener { _, v -> change(v) }
        l.addView(sw, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = act.dp(8) })
        return l
    }

    /** 字体选项:每行四个等宽格子,全部直接可见 */
    fun fontGrid(act: AppCompatActivity, onPick: () -> Unit, importFont: (() -> Unit)?): LinearLayout {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        fun render() {
            box.removeAllViews()
            val items = ArrayList<Pair<String, () -> Unit>>()
            val names = ArrayList(Fonts.names)
            if (Prefs.fontFile.isNotEmpty()) names.add("自定义")
            for ((i, n) in names.withIndex()) items.add(Pair(n) {
                Prefs.fontIdx = i
                onPick()
                render()
            })
            if (importFont != null) items.add(Pair("导入", importFont))
            for (start in items.indices step 4) {
                val line = LinearLayout(act)
                for (i in start until start + 4) {
                    val lp = LinearLayout.LayoutParams(0, -2, 1f)
                    if (i > start) lp.leftMargin = act.dp(8)
                    val it0 = items.getOrNull(i)
                    if (it0 == null) {
                        line.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f).also { it.leftMargin = lp.leftMargin })
                        continue
                    }
                    val p = pill(act, it0.first, i < names.size && Prefs.fontIdx == i, it0.second)
                    p.maxLines = 1
                    p.setPadding(act.dp(4), act.dp(7), act.dp(4), act.dp(7))
                    line.addView(p, lp)
                }
                box.addView(line, LinearLayout.LayoutParams(-1, -2).also { if (start > 0) it.topMargin = act.dp(8) })
            }
        }
        render()
        return box
    }

    fun show(act: AppCompatActivity, onChange: () -> Unit, pickFont: (() -> Unit)?, auto: (() -> Unit)? = null) {
        val (dlg, box) = container(act)

        val size = stepper(act, "字号", { Prefs.font.toString() }, {
            Prefs.font = (Prefs.font - 1).coerceAtLeast(12)
            onChange()
        }, {
            Prefs.font = (Prefs.font + 1).coerceAtMost(48)
            onChange()
        })
        val line = stepper(act, "行距", { String.format("%.1f", Prefs.lineSp) }, {
            Prefs.lineSp = (Prefs.lineSp - 0.1f).coerceAtLeast(1.0f)
            onChange()
        }, {
            Prefs.lineSp = (Prefs.lineSp + 0.1f).coerceAtMost(2.6f)
            onChange()
        })
        box.addView(pair(act, size, line).also { it.setPadding(0, 0, 0, 0) })

        val styles = switchCell(act, "显示文字样式", SettingsHub.textStyles(act)) { on ->
            SettingsHub.setTextStyles(act, on)
            onChange()
        }
        val more = cell(act)
        more.addView(pill(act, "更多间距 ›", false) {
            dlg.dismiss()
            spacing(act, onChange) { show(act, onChange, pickFont, auto) }
        })
        box.addView(pair(act, styles, more))

        val r2 = LinearLayout(act)
        r2.orientation = LinearLayout.HORIZONTAL
        r2.gravity = Gravity.CENTER_VERTICAL
        r2.setPadding(0, act.dp(14), 0, 0)
        r2.addView(label(act, "背景"))
        val cur = if (Prefs.night) 5 else Prefs.theme.coerceIn(0, 4)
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
        }
        box.addView(r2)

        val r3 = LinearLayout(act)
        r3.orientation = LinearLayout.HORIZONTAL
        r3.setPadding(0, act.dp(14), 0, 0)
        r3.addView(label(act, "字体").also { it.setPadding(0, act.dp(7), 0, 0) })
        val imp: (() -> Unit)? = if (pickFont == null) null else {
            {
                dlg.dismiss()
                pickFont()
            }
        }
        r3.addView(fontGrid(act, onChange, imp), LinearLayout.LayoutParams(0, -2, 1f).also { it.leftMargin = act.dp(12) })
        box.addView(r3)

        val ind = switchCell(act, "段首缩进", Prefs.indent) { on ->
            Prefs.indent = on
            onChange()
        }
        box.addView(pair(act, ind, timerCell(act)))

        box.addView(View(act).also { it.setBackgroundColor((Pal.sub and 0x00FFFFFF) or 0x26000000) },
            LinearLayout.LayoutParams(-1, maxOf(1, act.dp(1) / 2)).also { it.topMargin = act.dp(14) })
        val tools = LinearLayout(act)
        tools.setPadding(0, act.dp(8), 0, 0)
        fun tool(icon: Int, name: String, click: () -> Unit) {
            val c = LinearLayout(act)
            c.orientation = LinearLayout.VERTICAL
            c.gravity = Gravity.CENTER_HORIZONTAL
            c.setPadding(0, act.dp(6), 0, act.dp(2))
            val iv = ImageView(act)
            iv.setImageResource(icon)
            iv.setColorFilter(Pal.text)
            c.addView(iv, LinearLayout.LayoutParams(act.dp(24), act.dp(24)))
            val t = label(act, name, 12f, Pal.sub)
            t.setPadding(0, act.dp(5), 0, 0)
            c.addView(t, LinearLayout.LayoutParams(-2, -2))
            val tv = android.util.TypedValue()
            act.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
            c.setBackgroundResource(tv.resourceId)
            c.setOnClickListener {
                dlg.dismiss()
                click()
            }
            tools.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        }
        if (auto != null) tool(R.drawable.ic_auto_read, "自动翻页") { auto() }
        tool(R.drawable.ic_tune, "朗读设置") { listen(act) }
        tool(R.drawable.ic_headset, "语音库") { act.startActivity(Intent(act, VoiceActivity::class.java)) }
        box.addView(tools)

        present(dlg, box, false)
    }

    /** 更多间距:行、段、上、下、左右,改动即时生效 */
    fun spacing(act: AppCompatActivity, onChange: () -> Unit, back: (() -> Unit)? = null) {
        val (dlg, box) = container(act)
        val head = LinearLayout(act)
        head.gravity = Gravity.CENTER_VERTICAL
        if (back != null) {
            val iv = ImageView(act)
            iv.setImageResource(R.drawable.ic_back)
            iv.setColorFilter(Pal.text)
            iv.contentDescription = "返回"
            iv.setPadding(0, act.dp(8), act.dp(16), act.dp(8))
            iv.setOnClickListener {
                dlg.dismiss()
                back()
            }
            head.addView(iv, LinearLayout.LayoutParams(act.dp(38), act.dp(38)))
            // 系统返回键同样退回上一层
            dlg.setOnKeyListener { _, code, e ->
                if (code != android.view.KeyEvent.KEYCODE_BACK) false else {
                    if (e.action == android.view.KeyEvent.ACTION_UP) {
                        dlg.dismiss()
                        back()
                    }
                    true
                }
            }
        }
        head.addView(label(act, "更多间距", 16f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val reset = label(act, "还原默认设置", 13f, Pal.accent)
        reset.setPadding(act.dp(10), act.dp(6), 0, act.dp(6))
        head.addView(reset)
        box.addView(head)
        val rows = LinearLayout(act)
        rows.orientation = LinearLayout.VERTICAL
        box.addView(rows)
        fun one(name: String, value: () -> String, step: (Int) -> Unit) {
            val r = stepper(act, name, value, {
                step(-1)
                onChange()
            }, {
                step(1)
                onChange()
            })
            (r.getChildAt(0).layoutParams as LinearLayout.LayoutParams).let {
                it.width = 0
                it.weight = 1f
            }
            r.setPadding(0, act.dp(12), 0, 0)
            rows.addView(r)
        }
        fun f1(v: Float) = String.format("%.1f", v)
        fun render() {
            rows.removeAllViews()
            one("行间距", { f1(Prefs.lineSp) }) { Prefs.lineSp = (Prefs.lineSp + it * 0.1f).coerceIn(1.0f, 2.6f) }
            one("段间距", { f1(Prefs.paraGap) }) { Prefs.paraGap = (Prefs.paraGap + it * 0.1f).coerceIn(0f, 3f) }
            one("上间距", { Prefs.padTop.toString() }) { Prefs.padTop = (Prefs.padTop + it * 4).coerceIn(0, 120) }
            one("下间距", { Prefs.padBottom.toString() }) { Prefs.padBottom = (Prefs.padBottom + it * 4).coerceIn(0, 120) }
            one("左右间距", { Prefs.padSide.toString() }) { Prefs.padSide = (Prefs.padSide + it * 2).coerceIn(4, 60) }
        }
        reset.setOnClickListener {
            Prefs.resetSpacing()
            onChange()
            render()
        }
        render()
        present(dlg, box, false)
    }

    private fun timerCell(act: AppCompatActivity): LinearLayout {
        val names = arrayOf("关闭", "播完本章", "10 分钟", "20 分钟", "30 分钟", "45 分钟", "60 分钟", "90 分钟", "自定义")
        val mins = intArrayOf(0, -1, 10, 20, 30, 45, 60, 90, -2)
        val box = cell(act)
        box.addView(label(act, "定时"))
        val btn = pill(act, "", false) {}
        btn.maxLines = 1
        box.addView(btn, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = act.dp(10) })
        fun refresh() {
            val s = SpeakService.instance
            btn.text = when {
                s != null && s.sleepChapter >= 0 -> "播完本章"
                s != null && s.sleepEndAt > 0L ->
                    "剩 " + maxOf(1L, (s.sleepEndAt - android.os.SystemClock.elapsedRealtime() + 59999L) / 60000L) + " 分钟"
                else -> "关闭"
            } + " ▾"
        }
        btn.setOnClickListener {
            val pm = android.widget.PopupMenu(act, btn)
            for (i in names.indices) pm.menu.add(0, i, i, names[i])
            pm.setOnMenuItemClickListener { item ->
                val svc = SpeakService.instance
                val i = item.itemId
                if (svc == null) {
                    Toast.makeText(act, "朗读服务还没有就绪,请稍后再试", Toast.LENGTH_SHORT).show()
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

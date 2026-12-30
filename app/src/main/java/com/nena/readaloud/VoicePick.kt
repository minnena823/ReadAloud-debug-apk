package com.nena.readaloud

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

object VoicePick {
    private val keys = listOf("zh", "ja", "en")
    private val names = listOf("中文", "日语", "英语")
    private var cur = 0

    fun currentName(ctx: Context, k: String): String {
        val id = Prefs.voice(k)
        val m = if (id.isEmpty()) null else Voices.find(id)
        if (m == null || !Voices.installed(ctx, m)) return "系统语音"
        val sp = m.speakers.firstOrNull { it.lang == k && it.sid == Prefs.sid(k) }
        return sp?.name ?: m.name
    }

    fun choose(ctx: Context, k: String, done: () -> Unit) {
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        labels.add("系统语音(手机自带)")
        actions.add { Prefs.setVoice(k, "") }
        for (m in Voices.list) {
            if (k !in m.langs || !Voices.installed(ctx, m)) continue
            val tag = if (m.type == "online") "在线" else "离线"
            val sps = m.speakers.filter { it.lang == k }
            if (sps.isEmpty()) {
                labels.add(m.name + "(" + tag + ")")
                actions.add {
                    Prefs.setVoice(k, m.id)
                    Prefs.setSid(k, Voices.defaultSid(m, k))
                }
            } else {
                for (sp in sps) {
                    labels.add(sp.name + "(" + m.name + "·" + tag + ")")
                    actions.add {
                        Prefs.setVoice(k, m.id)
                        Prefs.setSid(k, sp.sid)
                    }
                }
            }
        }
        AlertDialog.Builder(ctx).setTitle("选择" + names[keys.indexOf(k)] + "默认语音")
            .setItems(labels.toTypedArray()) { _, w ->
                actions[w]()
                SpeakService.instance?.voiceChanged()
                done()
            }.setNegativeButton("取消", null).show()
    }

    fun build(ctx: Context, accent: Int, text: Int, sub: Int, card: Int): LinearLayout {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        val title = TextView(ctx)
        title.text = "语音库"
        title.textSize = 13f
        title.setTextColor(sub)
        title.setPadding(0, ctx.dp(16), 0, ctx.dp(8))
        box.addView(title)
        val chips = LinearLayout(ctx)
        val info = LinearLayout(ctx)
        info.gravity = Gravity.CENTER_VERTICAL
        info.setPadding(0, ctx.dp(18), 0, ctx.dp(4))
        fun render() {
            chips.removeAllViews()
            for (i in keys.indices) {
                val t = TextView(ctx)
                t.text = names[i]
                t.textSize = 13f
                t.gravity = Gravity.CENTER
                t.setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
                val on = i == cur
                t.setTextColor(if (on) 0xFFFFFFFF.toInt() else text)
                t.background = Pal.round(if (on) accent else card, ctx.dp(16).toFloat())
                t.setOnClickListener {
                    cur = i
                    render()
                }
                val lp = LinearLayout.LayoutParams(0, -2, 1f)
                lp.rightMargin = ctx.dp(8)
                chips.addView(t, lp)
            }
            info.removeAllViews()
            val k = keys[cur]
            val l = TextView(ctx)
            l.text = "当前默认语音:"
            l.textSize = 14f
            l.setTextColor(sub)
            info.addView(l)
            val n = TextView(ctx)
            n.text = currentName(ctx, k)
            n.textSize = 15f
            n.typeface = Typeface.DEFAULT_BOLD
            n.setTextColor(text)
            n.setPadding(ctx.dp(8), 0, ctx.dp(8), 0)
            n.maxLines = 1
            n.ellipsize = android.text.TextUtils.TruncateAt.END
            info.addView(n, LinearLayout.LayoutParams(0, -2, 1f))
            val btn = TextView(ctx)
            btn.text = "更换"
            btn.textSize = 13f
            btn.setTextColor(0xFFFFFFFF.toInt())
            btn.setPadding(ctx.dp(14), ctx.dp(6), ctx.dp(14), ctx.dp(6))
            btn.background = Pal.round(accent, ctx.dp(14).toFloat())
            btn.setOnClickListener { choose(ctx, k) { render() } }
            info.addView(btn)
        }
        render()
        box.addView(chips)
        box.addView(info)
        return box
    }

    private val pauseVals = floatArrayOf(0f, 0f, 0.6f, 1.0f, 1.4f, 1.8f)
    private val pauseNames = arrayOf("间隔少", "无额外", "较短", "标准", "较长", "很长")

    fun pauseBlock(ctx: Context, accent: Int, text: Int, sub: Int, card: Int): LinearLayout {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        val title = TextView(ctx)
        title.text = "停顿"
        title.textSize = 13f
        title.setTextColor(sub)
        title.setPadding(0, ctx.dp(16), 0, ctx.dp(8))
        box.addView(title)
        val area = LinearLayout(ctx)
        area.gravity = Gravity.CENTER_VERTICAL
        box.addView(area)
        val cap = TextView(ctx)
        cap.textSize = 12f
        cap.setTextColor(sub)
        cap.setPadding(ctx.dp(4), 0, 0, 0)
        fun cur(): Int {
            val c = Voices.pauseScale()
            if (PauseLess.on()) return 0
            var best = 3
            for (i in 1 until pauseVals.size) if (Math.abs(pauseVals[i] - c) < Math.abs(pauseVals[best] - c)) best = i
            return best
        }
        fun render() {
            area.removeAllViews()
            val sel = cur()
            for (i in pauseNames.indices) {
                val v = View(ctx)
                val on = i <= sel
                v.background = android.graphics.drawable.GradientDrawable().also {
                    it.cornerRadius = ctx.dp(5).toFloat()
                    it.setColor(if (on) accent else 0xFFFFFFFF.toInt())
                    it.setStroke(ctx.dp(2), accent)
                }
                v.setOnClickListener {
                    Voices.setPauseScale(ctx, pauseVals[i])
                    PauseLess.set(ctx, i == 0)
                    render()
                }
                area.addView(v, LinearLayout.LayoutParams(ctx.dp(26), ctx.dp(26)).also { it.rightMargin = ctx.dp(8) })
            }
            area.addView(cap)
            cap.text = pauseNames[sel]
        }
        render()
        return box
    }
}

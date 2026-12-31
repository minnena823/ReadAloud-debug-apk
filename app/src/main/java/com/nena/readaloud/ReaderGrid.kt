package com.nena.readaloud

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Spannable
import android.text.TextPaint
import android.text.style.AlignmentSpan
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.widget.TextView

object ReaderGrid {
    private class JSpan(val ls: Float) : MetricAffectingSpan() {
        override fun updateMeasureState(p: TextPaint) {
            p.letterSpacing = ls
        }

        override fun updateDrawState(p: TextPaint) {
            p.letterSpacing = ls
        }
    }

    private class SqSpan(val w: Int, val shift: Boolean) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            if (fm != null) paint.getFontMetricsInt(fm)
            return w
        }

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            if (text == null) return
            val full = paint.measureText(text, start, end)
            canvas.drawText(text, start, end, if (shift) x - (full - w) else x, y.toFloat(), paint)
        }
    }

    private class Plan(val starts: List<Int>, val spans: List<Any>)

    private const val NO_START = "，。、；：！？）】》〉」』〕〗〙〛”’…‥—～·%％,.;:!?)]}ゝゞ々ーぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ\"'"
    private const val NO_END = "（【《〈「『〔〖〘〚“‘([{\"'”’"
    private const val SQUEEZE = "，。、；：！？）】》〉」』〕”’（【《〈「『〔“‘"
    private const val OPENING = "（【《〈「『〔“‘"

    private var gridOn = true
    private var lastTxt: TextView? = null
    private var lastKey = ""
    private var verifiedKey = ""
    private val plans = ArrayList<Plan>()
    private val mine = ArrayList<Any>()

    fun apply(txt: TextView, pr: List<String>) {
        val ctx = txt.context
        val sp = ctx.getSharedPreferences("settings_hub", Context.MODE_PRIVATE)
        if (!sp.getBoolean("typo_v3", false)) {
            sp.edit().putBoolean("typo_v3", true).apply()
            Prefs.font = 18
            Prefs.lineSp = 1.8f
            txt.setTextSize(TypedValue.COMPLEX_UNIT_SP, Prefs.font.toFloat())
            txt.setLineSpacing(0f, Prefs.lineSp)
        }
        var cjk = 0
        var all = 0
        for (p in pr) {
            for (c in p) {
                if (c.isWhitespace()) continue
                all++
                if (c in '\u3040'..'\u30FF' || c in '\u3400'..'\u9FFF') cjk++
            }
            if (all > 2000) break
        }
        gridOn = all > 0 && cjk * 2 > all
        if (txt.letterSpacing != 0f) txt.letterSpacing = 0f
        if (lastTxt !== txt) {
            lastTxt = txt
            txt.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                run(txt)
                if (verifiedKey != lastKey) {
                    verifiedKey = lastKey
                    verify(txt)
                }
            }
        }
    }

    fun justify(txt: TextView) {
        lastKey = ""
        verifiedKey = ""
        run(txt)
    }

    private fun clearAll(sp: Spannable) {
        for (o in mine) sp.removeSpan(o)
        mine.clear()
        plans.clear()
    }

    private fun run(txt: TextView) {
        val sp = txt.text as? Spannable ?: return
        val w = txt.width - txt.totalPaddingLeft - txt.totalPaddingRight
        if (w <= 0) {
            txt.post { if (txt.width > 0) run(txt) }
            return
        }
        val key = System.identityHashCode(sp).toString() + "|" + w + "|" + txt.textSize + "|" + System.identityHashCode(txt.typeface)
        if (key == lastKey) return
        lastKey = key
        clearAll(sp)
        if (!gridOn) return
        val paint = TextPaint(txt.paint)
        paint.letterSpacing = 0f
        paint.textScaleX = 1f
        val full = sp.toString()
        val W = w.toFloat() - 3f
        var i = 0
        while (i < full.length) {
            var j = full.indexOf('\n', i)
            if (j < 0) j = full.length
            if (j - i >= 4) {
                try {
                    layoutPara(sp, full, i, j, paint, W, txt.textSize)
                } catch (e: Throwable) {
                }
            }
            i = j + 1
        }
    }

    private fun sqw(w: Float): Float = Math.floor((w * 0.5f).toDouble()).toFloat()

    private fun isWordCh(c: Char): Boolean =
        c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || "'-./_%@:#&".indexOf(c) >= 0

    private fun layoutPara(sp: Spannable, full: String, a: Int, b: Int, paint: TextPaint, W: Float, size: Float) {
        if (sp.getSpans(a, b, RelativeSizeSpan::class.java).isNotEmpty()) return
        if (sp.getSpans(a, b, AlignmentSpan::class.java).isNotEmpty()) return
        if (sp.getSpans(a, b, TypefaceSpan::class.java).isNotEmpty()) return
        for (k in a until b) {
            val c = full[k]
            if (c == ' ' || c == '\t' || c == '\u00A0') return
        }
        val n = b - a
        val wd = FloatArray(n)
        paint.getTextWidths(full, a, b, wd)
        val us = IntArray(n)
        val ue = IntArray(n)
        val uw = FloatArray(n)
        val ucp = IntArray(n)
        val nos = BooleanArray(n)
        val noe = BooleanArray(n)
        val sq = BooleanArray(n)
        var m = 0
        var k = 0
        while (k < n) {
            val c = full[a + k]
            var e = k + 1
            var ws = wd[k]
            var cps = 1
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9') {
                while (e < n && isWordCh(full[a + e])) {
                    ws += wd[e]
                    e++
                    cps++
                }
            } else if (Character.isHighSurrogate(c) && e < n) {
                ws += wd[e]
                e++
            }
            us[m] = k
            ue[m] = e
            uw[m] = ws
            ucp[m] = cps
            if (e - k == 1) {
                nos[m] = NO_START.indexOf(c) >= 0
                noe[m] = NO_END.indexOf(c) >= 0
                sq[m] = SQUEEZE.indexOf(c) >= 0
            }
            m++
            k = e
        }
        val added = ArrayList<Any>()
        val starts = ArrayList<Int>()
        val fl = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        var pos = 0
        while (pos < m) {
            var sum = 0f
            var kk = pos - 1
            while (kk + 1 < m && sum + uw[kk + 1] <= W) {
                sum += uw[kk + 1]
                kk++
            }
            if (kk < pos) {
                for (o in added) sp.removeSpan(o)
                return
            }
            if (kk == m - 1) break
            var tail = kk
            while (tail + 1 < m && (nos[tail + 1] || noe[tail])) tail++
            var e = kk
            var sel: List<Int> = emptyList()
            if (tail > kk) {
                var natural = 0f
                for (u in pos..tail) natural += uw[u]
                val need = natural - W
                if (need <= 0f) {
                    e = tail
                } else {
                    val pick = ArrayList<Int>()
                    var gain = 0f
                    var u = tail
                    while (u >= pos && gain < need) {
                        if (sq[u]) {
                            pick.add(u)
                            gain += uw[u] - sqw(uw[u])
                        }
                        u--
                    }
                    if (gain >= need) {
                        e = tail
                        sel = pick
                    }
                }
            }
            if (e == kk) {
                var q = kk
                while (q > pos && (noe[q] || nos[q + 1])) q--
                if (noe[q] || nos[q + 1]) {
                    for (o in added) sp.removeSpan(o)
                    return
                }
                e = q
            }
            var s = 0f
            var cp = 0
            for (u in pos..e) {
                s += uw[u]
                cp += ucp[u]
            }
            for (u in sel) {
                s -= uw[u] - sqw(uw[u])
                cp -= ucp[u]
            }
            if (cp < 1) cp = 1
            val ls = ((W - s) / cp / size).coerceIn(0f, 0.4f)
            if (e < m - 1 && ls > 0.0004f) {
                val js = JSpan(ls)
                sp.setSpan(js, a + us[pos], a + ue[e], fl)
                added.add(js)
            }
            for (u in sel) {
                val sx = SqSpan(sqw(uw[u]).toInt(), OPENING.indexOf(full[a + us[u]]) >= 0)
                sp.setSpan(sx, a + us[u], a + ue[u], fl)
                added.add(sx)
            }
            if (e + 1 < m) starts.add(a + us[e + 1])
            pos = e + 1
        }
        if (added.isNotEmpty()) {
            mine.addAll(added)
            plans.add(Plan(starts, added))
        }
    }

    private fun verify(txt: TextView) {
        val sp = txt.text as? Spannable ?: return
        val l = txt.layout ?: return
        val it = plans.iterator()
        while (it.hasNext()) {
            val p = it.next()
            var ok = true
            for (s in p.starts) {
                if (s >= sp.length) continue
                val ln = l.getLineForOffset(s)
                if (l.getLineStart(ln) != s) {
                    ok = false
                    break
                }
            }
            if (!ok) {
                for (o in p.spans) {
                    sp.removeSpan(o)
                    mine.remove(o)
                }
                it.remove()
            }
        }
    }
}

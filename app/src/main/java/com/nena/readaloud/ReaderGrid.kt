package com.nena.readaloud

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.text.Layout
import android.text.Spannable
import android.text.TextPaint
import android.text.style.AlignmentSpan
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import android.util.TypedValue
import android.widget.TextView

object ReaderGrid {
    private class JSpan(val ls: Float) : MetricAffectingSpan() {
        override fun updateMeasureState(p: TextPaint) { /* AY:off */ if (true) return

            p.letterSpacing = ls
        }

        override fun updateDrawState(p: TextPaint) { /* AY:off */ if (true) return

            p.letterSpacing = ls
        }
    }

    private class SqSpan(val opening: Boolean) : ReplacementSpan() {
        private fun full(paint: Paint, text: CharSequence, start: Int, end: Int): Float {
            val p = Paint(paint)
            p.letterSpacing = 0f
            return p.measureText(text, start, end)
        }

        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            if (fm != null) paint.getFontMetricsInt(fm)
            if (text == null) return 0
            val f = full(paint, text, start, end)
            return if (f >= paint.textSize * 0.9f) Math.ceil((f * 0.5f).toDouble()).toInt() else Math.ceil(f.toDouble()).toInt()
        }

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) { /* AY:off */ if (true) return

            if (text == null) return
            val f = full(paint, text, start, end)
            val dx = if (opening && f >= paint.textSize * 0.9f) -f * 0.5f else 0f
            canvas.drawText(text, start, end, x + dx, y.toFloat(), paint)
        }
    }

    private const val OPEN_SET = "（【《〈「『〔〖〘〚“‘"
    private const val CLOSE_SET = "）】》〉」』〕〗〙〛”’"
    private var phase = 0
    private var gridOn = true
    private var lastTxt: TextView? = null
    private var appliedKey = ""
    private var verified = true
    private var expected = IntArray(0)
    private val mine = ArrayList<Any>()

    fun apply(txt: TextView, pr: List<String>) { /* AY:off */ if (true) return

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
        if (gridOn && Build.VERSION.SDK_INT >= 26) txt.justificationMode = Layout.JUSTIFICATION_MODE_NONE
        if (lastTxt !== txt) {
            lastTxt = txt
            txt.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> step(txt) }
        }
    }

    fun justify(txt: TextView) { /* AY:off */ if (true) return

        mine.clear()
        appliedKey = ""
        phase = 0
        verified = true
        expected = IntArray(0)
        txt.requestLayout()
    }

    private fun clearAll(sp: Spannable) {
        for (o in mine) sp.removeSpan(o)
        mine.clear()
    }

    private fun step(txt: TextView) {
        val sp = txt.text as? Spannable ?: return
        if (!gridOn) {
            if (mine.isNotEmpty()) clearAll(sp)
            return
        }
        val l = txt.layout ?: return
        val w = txt.width - txt.totalPaddingLeft - txt.totalPaddingRight
        if (w <= 0) return
        val key = System.identityHashCode(sp).toString() + "|" + w + "|" + txt.textSize + "|" + System.identityHashCode(txt.typeface)
        if (key != appliedKey) {
            if (mine.isNotEmpty()) {
                clearAll(sp)
                return
            }
            appliedKey = key
            phase = 0
        }
        if (phase == 0) {
            phase = 1
            val added = try {
                addSq(sp)
            } catch (e: Throwable) {
                0
            }
            if (added > 0) return
        }
        if (phase == 1) {
            phase = 2
            try {
                applyFrom(sp, l, w.toFloat(), txt.textSize)
                verified = false
            } catch (e: Throwable) {
                clearAll(sp)
                verified = true
            }
            return
        }
        if (phase == 2 && !verified) {
            verified = true
            val l2 = txt.layout ?: return
            var bad = l2.lineCount != expected.size
            if (!bad) {
                for (i in expected.indices) {
                    if (l2.getLineStart(i) != expected[i]) {
                        bad = true
                        break
                    }
                }
            }
            if (bad) clearAll(sp)
            phase = 3
        }
    }

    private fun addSq(sp: Spannable): Int {
        val full = sp.toString()
        val skip = ArrayList<IntArray>()
        for (o in sp.getSpans(0, full.length, RelativeSizeSpan::class.java)) skip.add(intArrayOf(sp.getSpanStart(o), sp.getSpanEnd(o)))
        var n = 0
        for (i in full.indices) {
            val c = full[i]
            val op = OPEN_SET.indexOf(c) >= 0
            if (!op && CLOSE_SET.indexOf(c) < 0) continue
            var bad = false
            for (r in skip) {
                if (r[0] <= i && r[1] > i) {
                    bad = true
                    break
                }
            }
            if (bad) continue
            val s = SqSpan(op)
            sp.setSpan(s, i, i + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            mine.add(s)
            n++
        }
        return n
    }

    private fun applyFrom(sp: Spannable, l: Layout, w: Float, size: Float) {
        val full = sp.toString()
        val n = l.lineCount
        expected = IntArray(n) { l.getLineStart(it) }
        val skip = ArrayList<IntArray>()
        for (o in sp.getSpans(0, full.length, RelativeSizeSpan::class.java)) skip.add(intArrayOf(sp.getSpanStart(o), sp.getSpanEnd(o)))
        for (o in sp.getSpans(0, full.length, AlignmentSpan::class.java)) skip.add(intArrayOf(sp.getSpanStart(o), sp.getSpanEnd(o)))
        val target = w - 1.5f
        for (i in 0 until n) {
            val s = l.getLineStart(i)
            val e = l.getLineEnd(i)
            if (e <= s || e >= full.length) continue
            if (full[e - 1] == '\n') continue
            var special = false
            for (r in skip) {
                if (r[0] < e && r[1] > s) {
                    special = true
                    break
                }
            }
            if (special) continue
            val cp = Character.codePointCount(full, s, e)
            if (cp < 3) continue
            val lastStart = e - Character.charCount(Character.codePointBefore(full, e))
            val slack = target - l.getLineWidth(i)
            if (slack <= 0.5f) continue
            var sq = 0
            for (k in s until lastStart) {
                val ch = full[k]
                if (OPEN_SET.indexOf(ch) >= 0 || CLOSE_SET.indexOf(ch) >= 0) sq++
            }
            val eff = cp - 1 - sq
            if (eff < 2) continue
            val ls = slack / eff / size
            if (ls > 0.35f) continue
            val js = JSpan(ls)
            sp.setSpan(js, s, lastStart, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            mine.add(js)
        }
    }
}

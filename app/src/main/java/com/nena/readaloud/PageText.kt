package com.nena.readaloud

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.text.LineBreakConfig
import android.icu.text.BreakIterator
import android.os.Build
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AlignmentSpan
import android.text.style.CharacterStyle
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.ReplacementSpan
import android.text.style.ScaleXSpan
import android.util.AttributeSet
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import java.util.Locale

/**
 * 阅读页正文。中文、日文共用一套行调整规则:
 *  1. 断行由这里决定:先装满一行,避头尾不满足时只往下一行推。标点字形从不缩放。
 *  2. 每个非末行都用字距补到同一条右边线,段末行保持自然宽度。
 *  3. 中日文标点逐个定位(Cell)。部分手机字体会按前后文把 )、” 画窄,
 *     交给系统连着排时,画出来的宽度和量出来的不同,行尾就会空出小半格。
 *  4. 行尾标点只占到笔画为止,右侧自带的空白不计入,让标点本身贴住右边线;
 *     行首的起始括号同理贴住左边线。
 *  5. 汉字、假名与西文、数字相邻时留四分之一字宽,只影响显示,不往文字里加空格。
 *  6. 排完后按实际绘制宽度再核对一次,有差的行只修正那一行。
 *     选中、点读、书签、朗读高亮仍使用系统的同一套坐标。
 * 只增加字距标记,不改文字内容和偏移。
 */
class PageText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = android.R.attr.textViewStyle
) : AppCompatTextView(context, attrs, defStyle) {

    /** 排版标记自带位置,由 PageSpannable 按段落索引。 */
    private interface Mark {
        val from: Int
        val to: Int
    }

    /**
     * 一段连续文字的附加字距,单位像素。
     * 系统断行时读 updateMeasureState,绘制、选中、定位时读 updateDrawState。
     * 断行用的字距略小一点(fit),保证不会提前换行;画出来的字距(px)正好补到右边线。
     */
    private class GapSpan(
        val px: Float, val fit: Float, override val from: Int, override val to: Int
    ) : MetricAffectingSpan(), Mark {
        override fun updateDrawState(tp: TextPaint) = apply(tp, px)
        override fun updateMeasureState(tp: TextPaint) = apply(tp, fit)
        private fun apply(tp: TextPaint, v: Float) {
            val em = tp.textSize * tp.textScaleX
            if (em > 0f) tp.letterSpacing = v / em
        }
    }

    /**
     * 单独定位的一个字:占用宽度由排版决定,字形保持原样,从 dx 处开始画。
     * 系统断行、绘制、选中读到的是同一个宽度。
     */
    private class Cell(val adv: Int, val dx: Float, override val from: Int) : ReplacementSpan(), Mark {
        override val to: Int get() = from + 1

        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            if (fm != null) paint.getFontMetricsInt(fm)
            return adv
        }

        override fun draw(
            canvas: Canvas, text: CharSequence?, start: Int, end: Int,
            x: Float, top: Int, y: Int, bottom: Int, paint: Paint
        ) {
            if (text == null) return
            val tp = TextPaint(paint)
            if (paint is TextPaint) tp.set(paint)
            // 系统不会把颜色、底色、下划线交给单独定位的字,这里补上。
            if (text is Spanned) {
                for (c in text.getSpans(start, end, CharacterStyle::class.java)) {
                    if (c !is MetricAffectingSpan) c.updateDrawState(tp)
                }
            }
            tp.letterSpacing = 0f
            if (tp.bgColor != 0) {
                val bg = Paint()
                bg.color = tp.bgColor
                canvas.drawRect(x, top.toFloat(), x + adv, bottom.toFloat(), bg)
            }
            val under = tp.isUnderlineText
            val strike = tp.isStrikeThruText
            tp.isUnderlineText = false
            tp.isStrikeThruText = false
            canvas.drawText(text, start, end, x + dx, y.toFloat(), tp)
            if (under) {
                var a = tp.textSize / 9f
                var h = tp.textSize / 18f
                if (Build.VERSION.SDK_INT >= 29 && tp.underlineThickness > 0f) {
                    a = tp.underlinePosition
                    h = tp.underlineThickness
                }
                canvas.drawRect(x, y + a, x + adv, y + a + h, tp)
            }
            if (strike) {
                val a = -tp.textSize * 6f / 21f
                canvas.drawRect(x, y + a, x + adv, y + a + tp.textSize / 18f, tp)
            }
        }
    }

    private class Put(val at: Int, val adv: Int, val dx: Float)

    /**
     * 文字本身加上按段落索引的排版标记。系统的标记查询是逐个比对的,
     * 一章有几千个标点时会很慢,所以排版标记单独存放,用二分查找。
     * 同时拒绝旧排版代码写入的变形标记。
     */
    private class PageSpannable(src: CharSequence) : SpannableString(src) {
        // 父类构造时就会调用下面的查询,那时字段还是空的,所以用可空类型。
        private var index: List<Para>? = null
        var paras: List<Para>
            get() = index ?: emptyList()
            set(v) {
                index = v
            }

        override fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {
            if (what != null && (what is Mark || isLegacy(what))) return
            super.setSpan(what, start, end, flags)
        }

        override fun removeSpan(what: Any?) {
            if (what !is Mark) super.removeSpan(what)
        }

        override fun getSpanStart(what: Any?): Int = if (what is Mark) what.from else super.getSpanStart(what)
        override fun getSpanEnd(what: Any?): Int = if (what is Mark) what.to else super.getSpanEnd(what)
        override fun getSpanFlags(what: Any?): Int =
            if (what is Mark) Spanned.SPAN_EXCLUSIVE_EXCLUSIVE else super.getSpanFlags(what)

        /** 第一个结束位置不早于 at 的段落。 */
        private fun paraAt(at: Int): Int {
            var lo = 0
            var hi = paras.size
            while (lo < hi) {
                val m = (lo + hi) ushr 1
                if (paras[m].end < at) lo = m + 1 else hi = m
            }
            return lo
        }

        /** 第一个结束位置晚于 at 的标记。 */
        private fun markAfter(l: List<Mark>, at: Int): Int {
            var lo = 0
            var hi = l.size
            while (lo < hi) {
                val m = (lo + hi) ushr 1
                if (l[m].to <= at) lo = m + 1 else hi = m
            }
            return lo
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any?> getSpans(queryStart: Int, queryEnd: Int, kind: Class<T>?): Array<T> {
            val base = super.getSpans(queryStart, queryEnd, kind)
            if (paras.isEmpty() || kind == null) return base
            val g = kind.isAssignableFrom(GapSpan::class.java)
            val c = kind.isAssignableFrom(Cell::class.java)
            if (!g && !c) return base
            var more: ArrayList<Any>? = null
            val point = queryStart == queryEnd
            var i = paraAt(queryStart)
            while (i < paras.size && paras[i].start <= queryEnd) {
                val p = paras[i++]
                for (t in 0..1) {
                    if (if (t == 0) !g else !c) continue
                    val l: List<Mark> = if (t == 0) p.gapMarks else p.cellMarks
                    var k = markAfter(l, if (point) queryStart - 1 else queryStart)
                    while (k < l.size && (l[k].from < queryEnd || point && l[k].from == queryEnd)) {
                        val out = more ?: ArrayList<Any>().also { more = it }
                        out.add(l[k++])
                    }
                }
            }
            val add = more ?: return base
            val all = java.lang.reflect.Array.newInstance(kind, base.size + add.size) as Array<Any?>
            for (k in base.indices) all[k] = base[k]
            for (k in add.indices) all[base.size + k] = add[k]
            return all as Array<T>
        }

        override fun nextSpanTransition(start: Int, limit: Int, kind: Class<*>?): Int {
            var best = super.nextSpanTransition(start, limit, kind)
            if (paras.isEmpty()) return best
            val g = kind == null || kind.isAssignableFrom(GapSpan::class.java)
            val c = kind == null || kind.isAssignableFrom(Cell::class.java)
            if (!g && !c) return best
            var i = paraAt(start)
            while (i < paras.size && paras[i].start < best) {
                val p = paras[i++]
                for (t in 0..1) {
                    if (if (t == 0) !g else !c) continue
                    val l: List<Mark> = if (t == 0) p.gapMarks else p.cellMarks
                    val k = markAfter(l, start)
                    if (k >= l.size) continue
                    val at = if (l[k].from > start) l[k].from else l[k].to
                    if (at < best) best = at
                }
            }
            return best
        }
    }

    private class Para(val start: Int, val end: Int) {
        var lines = IntArray(0)
        var level = 0
        var sys: BooleanArray? = null
        var ws: FloatArray? = null
        val margin = HashMap<Int, Int>()
        val gaps = ArrayList<Gap>()
        val puts = ArrayList<Put>()
        var gapMarks: List<GapSpan> = emptyList()
        var cellMarks: List<Cell> = emptyList()
        val filled = HashSet<Int>()
        val fix = HashMap<Int, Float>()
        val ink = HashMap<Int, FloatArray>()
    }

    private class Gap(val start: Int, val end: Int, val px: Float, val fit: Float)

    private data class Key(
        val width: Int, val size: Float, val face: Typeface?, val scaleX: Float,
        val bold: Boolean, val skew: Float, val locale: String
    )

    private var ready = false
    private var page: PageSpannable? = null
    private var plans: List<Para> = emptyList()
    private var key: Key? = null
    private var settled: Key? = null

    init {
        ready = true
        isEmojiCompatEnabled = false
        setSpannableFactory(object : Spannable.Factory() {
            override fun newSpannable(source: CharSequence): Spannable =
                if (source is PageSpannable) source else PageSpannable(source)
        })
        super.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
        super.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        if (Build.VERSION.SDK_INT >= 26) super.setJustificationMode(Layout.JUSTIFICATION_MODE_NONE)
        if (Build.VERSION.SDK_INT >= 33) {
            lineBreakStyle = LineBreakConfig.LINE_BREAK_STYLE_NONE
            lineBreakWordStyle = LineBreakConfig.LINE_BREAK_WORD_STYLE_NONE
        }
    }

    // 这几项会和逐行补齐叠加,固定为关闭。
    override fun setBreakStrategy(breakStrategy: Int) = super.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
    override fun setHyphenationFrequency(frequency: Int) = super.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
    override fun setJustificationMode(mode: Int) {
        if (Build.VERSION.SDK_INT >= 26) super.setJustificationMode(Layout.JUSTIFICATION_MODE_NONE)
    }
    override fun setLetterSpacing(letterSpacing: Float) {
        if (!ready) super.setLetterSpacing(0f)
    }

    override fun setText(text: CharSequence?, type: TextView.BufferType?) {
        if (!ready || text.isNullOrEmpty()) {
            page = null
            plans = emptyList()
            key = null
            super.setText(text, type)
            return
        }
        val p = PageSpannable(text)
        for (o in p.getSpans(0, p.length, Any::class.java)) {
            if (isLegacy(o)) p.removeSpan(o)
        }
        page = p
        plans = emptyList()
        key = null
        val loc = localeOf(text)
        textLocale = loc
        // 中日文按整字宽排,关掉字体自带的假名、标点收紧,否则字宽会随相邻字变化。
        fontFeatureSettings = if (loc.language == "zh" || loc.language == "ja") CJK_FEATURES else null
        val w = width - compoundPaddingLeft - compoundPaddingRight
        if (w > 0) planAll(p, w)
        super.setText(p, TextView.BufferType.SPANNABLE)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val p = page
        val w = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        val fixed = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY
        if (p == null || w <= 0 || !fixed) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        if (key != keyFor(w)) {
            planAll(p, w)
            dropLayout()
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        // 逐段核对。只修正不一致的那一段,不影响其他段。
        var round = 0
        while (round < 3) {
            val l = layout ?: return
            val bad = plans.filter { !matches(l, it) }
            if (bad.isEmpty()) break
            for (q in bad) refine(p, q, w)
            dropLayout()
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            round++
        }
        if (settled !== key && trueUp(p, w)) {
            dropLayout()
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
        settled = key
    }

    /** 按系统实际绘制的行宽核对右边线,有差的行把差额补进这一行的字距;断行用的字距不变。 */
    private fun trueUp(t: PageSpannable, w: Int): Boolean {
        val l = layout ?: return false
        val redo = ArrayList<Para>()
        for (q in plans) {
            if (q.lines.size < 2 || !matches(l, q)) continue
            val first = l.getLineForOffset(q.start)
            var hit = false
            for (i in 0 until q.lines.size - 1) {
                val at = q.lines[i] - q.start
                if (at !in q.filled) continue
                val d = w - l.getLineMax(first + i)
                if (Math.abs(d) > 1f && Math.abs(d) < paint.textSize * 3f) {
                    q.fix[at] = d
                    hit = true
                }
            }
            if (hit) redo.add(q)
        }
        if (redo.isEmpty()) return false
        for (q in redo) {
            plan(t, q, w)
            attach(q)
        }
        return true
    }

    private fun dropLayout() {
        if (layout == null) return
        super.setLetterSpacing(0.01f)
        super.setLetterSpacing(0f)
    }

    private fun keyFor(w: Int) = Key(
        w, paint.textSize, paint.typeface, paint.textScaleX,
        paint.isFakeBoldText, paint.textSkewX, paint.textLocale.toLanguageTag()
    )

    private fun matches(l: Layout, p: Para): Boolean {
        if (p.lines.isEmpty()) return true
        val first = l.getLineForOffset(p.start)
        for ((i, s) in p.lines.withIndex()) {
            if (first + i >= l.lineCount || l.getLineStart(first + i) != s) return false
        }
        return l.getLineEnd(first + p.lines.size - 1) >= p.end
    }

    private fun planAll(t: PageSpannable, w: Int) {
        key = keyFor(w)
        t.paras = emptyList()
        val out = ArrayList<Para>()
        var s = 0
        while (s < t.length) {
            var e = s
            while (e < t.length && t[e] != '\n') e++
            if (e > s) {
                val p = Para(s, e)
                plan(t, p, w)
                attach(p)
                out.add(p)
            }
            s = e + 1
        }
        t.paras = out
        plans = out
    }

    private fun plan(t: PageSpannable, p: Para, w: Int) {
        p.gapMarks = emptyList()
        p.cellMarks = emptyList()
        p.gaps.clear()
        p.puts.clear()
        p.filled.clear()
        p.lines = IntArray(0)
        if (p.level > 1) return
        for (a in t.getSpans(p.start, p.end, AlignmentSpan::class.java)) {
            if (a.alignment != Layout.Alignment.ALIGN_NORMAL) return
        }
        if (t.getSpans(p.start, p.end, LeadingMarginSpan::class.java).isNotEmpty()) return

        val s = t.subSequence(p.start, p.end).toString()
        val n = s.length
        val ws = p.ws ?: widths(t, p, s).also { p.ws = it }
        val target = w.toFloat()
        val sys = p.sys ?: legalBreaks(s).also { p.sys = it }
        val given = if (p.level == 1) systemBreaks(t, p, w) else null

        var indent = 0
        while (indent < n && isSpace(s[indent])) indent++
        val starts = ArrayList<Int>()
        var i = 0
        var row = 0
        while (i < n) {
            starts.add(p.start + i)
            var e = n
            if (given != null) {
                e = given.getOrElse(row) { n }
            } else {
                var x = 0f
                var j = i
                while (j < n) {
                    val add = if (j > i) mixGap(s, j) else 0f
                    if (!isSpace(s[j]) && j > i && x + add + ws[j] > target) {
                        // 整个字放不下时,看去掉标点右侧空白后能不能放下。
                        if (s[j] !in CLOSERS || x + add + tailWidth(t, p, s, ws, j) > target) break
                    }
                    x += add + if (j == i && i > 0) ws[j] - headTrim(t, p, s, ws, j) else ws[j]
                    j++
                }
                if (j < n) {
                    var natural = j
                    while (natural > i && !sys[natural]) natural--
                    var good = natural
                    while (good > i && !(sys[good] && allowed(s, good))) good--
                    e = if (good > maxOf(i, if (i == 0) indent else i)) good else natural
                    if (e <= i) {
                        e = j
                        if (e > i + 1 && Character.isLowSurrogate(s[e])) e--
                    }
                }
            }
            // 段末行目标宽度取 0:只定位标点和中西文间隔,不拉字距。
            fill(t, p, s, ws, if (i == 0) indent else i, i, e, if (e < n) target else 0f, 1f + (p.margin[i] ?: 0) * paint.textSize * 0.12f)
            i = e
            row++
        }
        p.lines = starts.toIntArray()
    }

    /**
     * 系统断行与计划不一致时,把系统的实际断点记下来再排,直到逐行一致。
     * 不撤销整段:撤销会让整段退回参差不齐。
     */
    private fun refine(t: PageSpannable, p: Para, w: Int) {
        val sys = p.sys
        if (sys != null && p.level == 0) {
            // 行数多的长段需要更多轮,每行最多试几次。
            repeat(60 + p.lines.size * 6) {
                val real = systemBreaks(t, p, w)
                val mine = p.lines.drop(1).map { it - p.start } + (p.end - p.start)
                val k = mine.indices.firstOrNull { real.getOrNull(it) != mine[it] }
                if (k == null) return
                val at = if (k == 0) 0 else mine[k - 1]
                val end = real.getOrNull(k) ?: 0
                val m = p.margin[at] ?: 0
                if (end < mine[k] && m < 4) {
                    // 个别字体在系统断行时量得比绘制时宽,只给这一行多留一点。
                    p.margin[at] = m + 1
                } else {
                    p.margin.remove(at)
                    if (mine[k] < sys.size - 1) sys[mine[k]] = false
                    if (end in 1 until sys.size) sys[end] = true
                }
                plan(t, p, w)
                attach(p)
            }
        }
        p.level++
        p.margin.clear()
        plan(t, p, w)
        attach(p)
    }

    private fun legalBreaks(s: String): BooleanArray {
        val out = BooleanArray(s.length + 1)
        val bi = BreakIterator.getLineInstance(paint.textLocale)
        bi.setText(s)
        var b = bi.first()
        while (b != BreakIterator.DONE) {
            out[b] = true
            b = bi.next()
        }
        return out
    }

    /** 把 [from, end) 这一行补到 target。段首缩进、行首第一个字和行末最后一个字不参与:
     *  字距会分到字的左右两侧,且 Android 15 起行首行末的半份会被系统去掉,
     *  两端不参与才能让左右两条边在各系统版本上都对齐。
     */
    private fun fill(
        t: PageSpannable, p: Para, s: String, ws: FloatArray,
        head: Int, from: Int, end: Int, target: Float, spare: Float
    ) {
        var v = end
        while (v > from && isSpace(s[v - 1])) v--
        if (v <= from) return
        val em = paint.textSize
        val body = head + if (head + 1 < v && s[head].isHighSurrogate()) 2 else 1
        var last = v - 1
        while (last > body && ws[last] == 0f) last--

        // 需要单独定位的字:标点,以及紧挨西文的汉字。adv 是占宽,dx 是起笔位置。
        val size = v - from
        val adv = FloatArray(size)
        val dx = FloatArray(size)
        val cell = BooleanArray(size)
        for (k in from until v) {
            val c = s[k]
            var w = ws[k]
            var d = 0f
            var on = c in MARKS && !(k + 1 < v && s[k + 1] in SOLID)
            if (k > from && isWide(c) && isLatin(s[k - 1])) {
                w += em * MIX
                d = em * MIX
                on = true
            }
            if (k + 1 < v && isWide(c) && isLatin(s[k + 1])) {
                w += em * MIX
                on = true
            }
            if (k == from && from > 0 && c in OPENERS) {
                val cut = headTrim(t, p, s, ws, k)
                w -= cut
                d = -cut
                on = true
            }
            if (k == v - 1 && c in CLOSERS) {
                w = tailWidth(t, p, s, ws, k)
                on = true
            }
            adv[k - from] = w
            dx[k - from] = d
            cell[k - from] = on
        }

        var sum = 0f
        for (k in 0 until size) sum += adv[k]
        val slack = target - sum
        // 优先只拉开汉字、假名、标点和空格;西文单词内部保持原样。
        var all = false
        val soft = BooleanArray(s.length)
        for (k in body until last) {
            // 破折号紧跟标点时,字形由前面的标点决定,必须和它留在同一段里,否则会变成窄的西文破折号。
            soft[k] = flexible(s[k]) || s[k] in SOLID && k > body && soft[k - 1] && !isIdeograph(s[k - 1])
        }
        var cnt = (body until last).count { ws[it] > 0f && soft[it] }
        if (slack > 0.05f && (cnt == 0 || slack / cnt > em * 0.4f)) {
            all = true
            cnt = (body until last).count { ws[it] > 0f }
        }
        var gap = if (cnt > 0) (slack / cnt).coerceAtLeast(0f) else 0f
        // 后面是放不下的长单词或网址时,拉得太开反而难看,保持自然宽度。
        val latin = end < s.length && s[end].code < 0x250
        if (gap > em * (if (latin) 1f else 3f)) gap = 0f else if (gap > 0f) p.filled.add(from)
        fun wide(k: Int) = gap > 0f && k in body until last && ws[k] > 0f && (all || soft[k])

        val runs = ArrayList<IntArray>()
        var a = -1
        for (k in body..last) {
            val on = k < last && (ws[k] == 0f && a >= 0 || wide(k))
            if (on && a < 0) a = k
            if (!on && a >= 0) {
                runs.add(intArrayOf(a, k))
                a = -1
            }
        }
        // 加了字距后,字体的连字和字偶距会变,按实际要画的样子重新量,把误差收掉。
        val real = lineWidth(t, p, s, from, v, runs, cell)
        var fixed = 0f
        var free = 0
        for (k in from until v) {
            if (cell[k - from]) fixed += adv[k - from]
            if (wide(k)) free++
        }
        if (free > 0) gap = ((target - real - fixed) / free).coerceAtLeast(0f)
        // 单独定位的字只能占整数像素,零头往后结转,最后由其余字的字距收平。
        var carry = 0f
        var used = 0
        var cells = 0
        for (k in from until v) {
            if (!cell[k - from]) continue
            val want = adv[k - from] + (if (wide(k)) gap else 0f) + carry
            val px = Math.floor(want.toDouble() + 0.001).toInt().coerceAtLeast(0)
            carry = want - px
            used += px
            if (wide(k)) cells++
            p.puts.add(Put(p.start + k, px, dx[k - from] + if (wide(k)) gap / 2f else 0f))
        }
        if (gap <= 0f || free == cells) return
        val rest = free - cells
        val g = ((target - real - used) / rest).coerceAtLeast(0f)
        val px = (g + (p.fix[from] ?: 0f) / rest).coerceAtLeast(0f)
        for (q in runs) p.gaps.add(Gap(p.start + q[0], p.start + q[1], px, g - spare / rest))
    }

    private fun attach(p: Para) {
        p.gapMarks = p.gaps.map { GapSpan(it.px, it.fit, it.start, it.end) }
        p.cellMarks = p.puts.map { Cell(it.adv, it.dx, it.at) }
    }

    /** 一个标点的笔画左右边界,相对起笔位置。 */
    private fun inkOf(t: Spanned, p: Para, s: String, k: Int): FloatArray = p.ink.getOrPut(k) {
        val tp = TextPaint(paint)
        tp.set(paint)
        for (m in t.getSpans(p.start + k, p.start + k + 1, MetricAffectingSpan::class.java)) {
            if (m !is GapSpan && m !is Cell) m.updateMeasureState(tp)
        }
        tp.letterSpacing = 0f
        val b = Rect()
        tp.getTextBounds(s, k, k + 1, b)
        floatArrayOf(b.left.toFloat(), b.right.toFloat())
    }

    /** 标点在行尾时的占宽:到笔画右边为止,再留一点和汉字相同的边距。 */
    private fun tailWidth(t: Spanned, p: Para, s: String, ws: FloatArray, k: Int): Float {
        val r = inkOf(t, p, s, k)[1]
        return if (r <= 0f) ws[k] else minOf(ws[k], r + paint.textSize * EDGE)
    }

    /** 起始括号在行首时,左侧可以去掉的空白。 */
    private fun headTrim(t: Spanned, p: Para, s: String, ws: FloatArray, k: Int): Float {
        if (s[k] !in OPENERS) return 0f
        return (inkOf(t, p, s, k)[0] - paint.textSize * EDGE).coerceIn(0f, ws[k] * 0.6f)
    }

    /** 第 k 个字和前一个字之间,是否要留中西文间隔。 */
    private fun mixGap(s: String, k: Int): Float =
        if (isWide(s[k]) && isLatin(s[k - 1]) || isLatin(s[k]) && isWide(s[k - 1])) paint.textSize * MIX else 0f

    /**
     * 一行里不单独定位的字的底宽,不含字距本身。
     * 只要字距不为 0,系统就会关闭连字,所以用极小的字距来量;
     * 不直接用真实字距量,是因为 Android 15 会去掉一段文字首尾的字距,结果和排版时不同。
     */
    private fun lineWidth(
        t: Spanned, p: Para, s: String, from: Int, end: Int, runs: List<IntArray>, cell: BooleanArray
    ): Float {
        val tp = TextPaint(paint)
        var sum = 0f
        fun part(a: Int, b: Int, spaced: Boolean) {
            var x = a
            while (x < b) {
                if (cell[x - from]) {
                    x++
                    continue
                }
                var e = minOf(b, t.nextSpanTransition(p.start + x, p.start + b, MetricAffectingSpan::class.java) - p.start)
                for (k in x until e) if (cell[k - from]) {
                    e = k
                    break
                }
                tp.set(paint)
                for (m in t.getSpans(p.start + x, p.start + e, MetricAffectingSpan::class.java)) {
                    if (m !is GapSpan && m !is Cell) m.updateMeasureState(tp)
                }
                tp.letterSpacing = if (spaced) 0.00001f else 0f
                val out = FloatArray(e - x)
                tp.getTextWidths(s, x, e, out)
                sum += out.sum()
                x = e
            }
        }
        var at = from
        for (q in runs) {
            part(at, q[0], false)
            part(q[0], q[1], true)
            at = q[1]
        }
        part(at, end, false)
        return sum
    }

    /** 按实际字体、粗斜体、相对字号逐段量出每个字的宽度。 */
    private fun widths(t: Spanned, p: Para, s: String): FloatArray {
        val out = FloatArray(s.length)
        val tp = TextPaint(paint)
        var a = p.start
        while (a < p.end) {
            val e = t.nextSpanTransition(a, p.end, MetricAffectingSpan::class.java)
            tp.set(paint)
            tp.letterSpacing = 0f
            for (m in t.getSpans(a, e, MetricAffectingSpan::class.java)) m.updateMeasureState(tp)
            val part = FloatArray(e - a)
            tp.getTextWidths(s, a - p.start, e - p.start, part)
            part.copyInto(out, a - p.start)
            a = e
        }
        return out
    }

    private fun systemBreaks(t: Spanned, p: Para, w: Int): List<Int> {
        val l = StaticLayout.Builder.obtain(t, p.start, p.end, paint, w)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
        return (0 until l.lineCount).map { l.getLineEnd(it) - p.start }
    }

    companion object {
        private const val CJK_FEATURES = "'kern' 0, 'palt' 0, 'halt' 0, 'chws' 0"

        // 不放行首:中日文收尾标点、小假名、长音、叠字符号。
        private const val NO_HEAD =
            "，。、．；：！？,.;:!?）】》〉」』〕〗〙〛］｝)]}>»›”’〞〟" +
                "·・‧～〜%％‰℃°′″‼⁇⁈⁉ー゛゜ヽヾゝゞ々〻" +
                "ぁぃぅぇぉっゃゅょゎゕゖァィゥェォッャュョヮヵヶㇰㇱㇲㇳㇴㇵㇶㇷㇸㇹㇺㇻㇼㇽㇾㇿ"

        // 不放行尾:起始括号和引号。
        private const val NO_TAIL = "（【《〈「『〔〖〘〚［｛([{<«‹“‘〝"

        // 右侧或左侧自带空白的中日文标点。
        private const val CLOSERS = "，。、．；：！？）】》〉」』〕〗〙〛］｝”’〞〟"
        private const val OPENERS = "（【《〈「『〔〖〘〚［｛“‘〝"
        private const val MARKS = CLOSERS + OPENERS + "・"

        // 中西文间隔和行首行尾标点的边距,单位是字宽。
        private const val MIX = 0.25f
        private const val EDGE = 0.05f

        // 连用时不能拆开,也不能拉开。
        private const val SOLID = "—―…‥⸺─"

        /**
         * 按正文内容选断行语言,不跟随系统界面语言。
         * 界面是英文时,系统会把“”当西文引号,前后都不许断行,整行会缺好几个字。
         */
        private fun localeOf(t: CharSequence): Locale {
            var kana = 0
            var han = 0
            for (i in 0 until minOf(t.length, 20000)) {
                val c = t[i]
                if (c in '\u3041'..'\u30FA') kana++
                else if (c in '\u3400'..'\u9FFF') han++
            }
            val ui = Locale.getDefault()
            return when {
                kana * 10 > kana + han -> Locale.JAPAN
                han == 0 || ui.language == "zh" -> ui
                else -> Locale.SIMPLIFIED_CHINESE
            }
        }

        private fun allowed(s: String, at: Int): Boolean {
            if (at <= 0 || at >= s.length) return true
            var k = at - 1
            while (k > 0 && isSpace(s[k])) k--
            if (s[at] in NO_HEAD || s[k] in NO_TAIL) return false
            if (s[at] in SOLID) {
                if (s[at - 1] in SOLID) return false
                // Android 15 起,系统断行和绘制对“标点+破折号”的宽度算法不同,不在这里换行。
                if (Build.VERSION.SDK_INT >= 35 && !isIdeograph(s[at - 1])) return false
            }
            return true
        }

        private fun isIdeograph(c: Char) = c in '\u3400'..'\u9FFF' || c in '\u3041'..'\u30FA' || c.isLetterOrDigit()

        private fun isSpace(c: Char) = c == ' ' || c == '\u3000' || c == '\t' || c == '\u1680' ||
            (c in '\u2000'..'\u200A' && c != '\u2007') || c == '\u205F'

        private fun flexible(c: Char): Boolean {
            if (c in SOLID) return false
            return isSpace(c) || c == '\u00A0' || c in '\u2E80'..'\uD7FF' || c in '\uF900'..'\uFAFF' ||
                c in '\uFE30'..'\uFE4F' || c in '\uFF00'..'\uFFEF' || c.isSurrogate() || c in "“”‘’·"
        }

        private fun isWide(c: Char) = c in '\u3400'..'\u9FFF' || c in '\u3041'..'\u3096' ||
            c in '\u30A1'..'\u30FC' || c == '々' || c in '\uF900'..'\uFAFF'

        private fun isLatin(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in '\u00C0'..'\u024F'

        private fun isLegacy(o: Any): Boolean = o is ScaleXSpan ||
            (o is MetricAffectingSpan && o !is GapSpan && o !is Cell && o.javaClass.name.startsWith("com.nena.readaloud."))
    }
}

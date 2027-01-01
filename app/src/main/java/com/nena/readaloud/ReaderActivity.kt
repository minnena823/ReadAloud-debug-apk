package com.nena.readaloud

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.text.Spannable
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.GestureDetector
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.tabs.TabLayout
import java.io.File
import java.util.UUID
import kotlin.math.abs

class ReaderActivity : AppCompatActivity(), SpeakService.Listener {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    private lateinit var book: Book
    private var content: BookContent? = null
    private var svc: SpeakService? = null
    private var attached = false
    private var bound = false
    private var jumpCh = -1
    private var jumpPara = -1
    private var pendingPlain = -1
    private var pendingHit: Hit? = null
    private var menuShown = false
    private var started = false
    private var selActive = false
    private var selEnd = 0L
    private var swallow = false

    class Hit(val chapter: Int, val para: Int, val start: Int, val snippet: String, val keyAt: Int)

    private var hits: List<Hit> = emptyList()
    private var hitIdx = 0
    private var searchQuery = ""
    private var searchActive = false
    private val searchSpans = ArrayList<Any>()

    private lateinit var scroll: SwipeScrollView
    private lateinit var txt: TextView
    private lateinit var rootView: View
    private lateinit var topBar: LinearLayout
    private lateinit var menuPanel: LinearLayout
    private lateinit var seekCh: SeekBar
    private lateinit var tvChInfo: TextView
    private lateinit var bPlay: ImageView
    private lateinit var tvRate: TextView
    private lateinit var searchBar: LinearLayout
    private lateinit var searchInfo: TextView

    private var spannable: Spannable? = null
    private var ps = IntArray(0)
    private var ds = IntArray(0)
    private var curSpan: ForegroundColorSpan? = null
    private val annSpans = ArrayList<Any>()
    private val rates = floatArrayOf(1.0f, 1.2f, 1.5f, 1.8f, 2.0f, 0.8f)
    private val dash = DashDrawable()

    private inner class DashDrawable : Drawable() {
        var ranges: List<IntArray> = emptyList()

        /** 墨水屏模式下正在朗读的句子 */
        var cur: IntArray? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            paint.style = Paint.Style.STROKE
            paint.color = 0xFFB39DDB.toInt()
            paint.strokeCap = Paint.Cap.ROUND
        }

        override fun draw(c: Canvas) {
            val l = txt.layout ?: return
            val now = cur
            if (ranges.isEmpty() && now == null) return
            if (eink()) {
                paint.color = Themes.cur().fg
                paint.strokeWidth = dp(1).toFloat()
                paint.pathEffect = null
                // 想法是双线,第一条与朗读下划线在同一高度
                if (now != null) lines(c, l, listOf(now), dp(3))
                lines(c, l, ranges, dp(3))
                lines(c, l, ranges, dp(6))
                return
            }
            paint.color = 0xFFB39DDB.toInt()
            paint.strokeWidth = dp(1).toFloat() * 1.3f
            paint.pathEffect = DashPathEffect(floatArrayOf(dp(4).toFloat(), dp(3).toFloat()), 0f)
            lines(c, l, ranges, dp(3))
        }

        private fun lines(c: Canvas, l: android.text.Layout, list: List<IntArray>, dy: Int) {
            val ox = txt.totalPaddingLeft.toFloat()
            val oy = txt.totalPaddingTop.toFloat()
            for (r in list) {
                val a = r[0].coerceIn(0, txt.length())
                val b = r[1].coerceIn(0, txt.length())
                if (b <= a) continue
                val la = l.getLineForOffset(a)
                val lb = l.getLineForOffset(b)
                for (line in la..lb) {
                    var s = if (line == la) a else l.getLineStart(line)
                    val e = if (line == lb) b else l.getLineEnd(line)
                    // 段首空格和段间空行不画线
                    while (s < e && txt.text[s].isWhitespace()) s++
                    if (s >= e) continue
                    val x1 = l.getPrimaryHorizontal(s)
                    val x2 = if (e >= l.getLineEnd(line) - 1 && line != lb) l.getLineRight(line) else l.getPrimaryHorizontal(e)
                    if (x2 <= x1) continue
                    val y = l.getLineBaseline(line) + dy + oy
                    c.drawLine(x1 + ox, y, x2 + ox, y, paint)
                }
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private val pickFont = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFont(uri)
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            svc = (binder as SpeakService.LocalBinder).service
            tryAttach()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            svc = null
        }
    }

    private fun indentStr(): String = if (Prefs.indent) "\u3000\u3000" else ""

    // ---------- text model ----------
    private fun paras(): List<String> = svc?.paras ?: emptyList()

    private fun paraOfPlain(pl: Int): Int {
        if (ps.isEmpty()) return 0
        var lo = 0
        var hi = ps.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (ps[mid] <= pl) lo = mid else hi = mid - 1
        }
        return lo
    }

    private fun dispOf(pl: Int): Int {
        if (ps.isEmpty()) return 0
        val i = paraOfPlain(pl)
        val len = paras().getOrNull(i)?.length ?: 0
        return ds[i] + (pl - ps[i]).coerceIn(0, len)
    }

    private fun plainOfDisp(d: Int): Int {
        if (ds.isEmpty()) return 0
        var lo = 0
        var hi = ds.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (ds[mid] <= d) lo = mid else hi = mid - 1
        }
        val len = paras().getOrNull(lo)?.length ?: 0
        return ps[lo] + (d - ds[lo]).coerceIn(0, len)
    }

    private fun plainText(a: Int, b: Int): String {
        val pr = paras()
        if (pr.isEmpty()) return ""
        val sb = StringBuilder()
        for (p in paraOfPlain(a)..paraOfPlain(b)) {
            val from = (maxOf(a, ps[p]) - ps[p]).coerceIn(0, pr[p].length)
            val to = (minOf(b, ps[p] + pr[p].length) - ps[p]).coerceIn(from, pr[p].length)
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(pr[p], from, to)
        }
        return sb.toString()
    }

    private fun applyRich(b: SpannableStringBuilder, base: Int, sp: IntArray) {
        val a = base + sp[0]
        val e = base + sp[1]
        val f = sp[2]
        if (a < 0 || e > b.length || e <= a) return
        val fl = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        val lvl = (f shr 8) and 7
        val bold = (f and 1 != 0) || lvl in 1..6
        val ital = f and 2 != 0
        if (bold && ital) b.setSpan(android.text.style.StyleSpan(Typeface.BOLD_ITALIC), a, e, fl)
        else if (bold) b.setSpan(android.text.style.StyleSpan(Typeface.BOLD), a, e, fl)
        else if (ital) b.setSpan(android.text.style.StyleSpan(Typeface.ITALIC), a, e, fl)
        if (f and 4 != 0 || f and 64 != 0) b.setSpan(android.text.style.UnderlineSpan(), a, e, fl)
        if (f and 64 != 0) b.setSpan(ForegroundColorSpan(if (Prefs.night) 0xFF7AB8FF.toInt() else 0xFF1565C0.toInt()), a, e, fl)
        if (f and 8 != 0) b.setSpan(android.text.style.StrikethroughSpan(), a, e, fl)
        if (f and 16 != 0) {
            b.setSpan(android.text.style.TypefaceSpan("monospace"), a, e, fl)
            b.setSpan(BackgroundColorSpan(0x22808080), a, e, fl)
        }
        if (lvl in 1..6) b.setSpan(RelativeSizeSpan(floatArrayOf(1f, 1.6f, 1.4f, 1.25f, 1.12f, 1.05f, 1f)[lvl]), a, e, fl)
    }

    private var gridOn = true
    private var gridHooked = false
    private var gridW = -1

    private fun applyGrid() {
        val w = txt.width - txt.paddingLeft - txt.paddingRight
        if (w <= 0) {
            txt.post { if (txt.width > 0) applyGrid() }
            return
        }
        var ls = 0f
        if (gridOn) {
            val px = txt.textSize
            val n = Math.floor(((w - 2f) / px).toDouble()).toInt().coerceAtLeast(1)
            ls = (((w - 2f) / n - px) / px).coerceIn(0f, 0.35f)
        }
        if (Math.abs(txt.letterSpacing - ls) > 0.0005f) txt.letterSpacing = ls
    }

    private fun checkGrid(pr: List<String>) {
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
        if (!gridHooked) {
            gridHooked = true
            txt.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
                if (r - l != gridW) {
                    gridW = r - l
                    applyGrid()
                }
            }
        }
        applyGrid()
    }

    private fun buildText() {
        val pr = paras()
        val ind = indentStr()
        val b = SpannableStringBuilder()
        ps = IntArray(pr.size)
        ds = IntArray(pr.size)
        var plain = 0
        val stylesOn = getSharedPreferences("settings_hub", MODE_PRIVATE).getBoolean("text_styles", true)
        val st = if (stylesOn) try {
            EpubStyles2.get(book, svc?.chapter ?: 0, pr)
        } catch (e: Throwable) {
            null
        } else null
        for ((i, p) in pr.withIndex()) {
            ps[i] = plain
            val spl = st?.getOrNull(i)
            var cl = 0
            if (spl != null) for (sp in spl) if (sp[2] and 32 != 0) cl += sp[1] - sp[0]
            val center = cl * 10 >= p.length * 8 && cl > 0
            val pStart = b.length
            if (!center) b.append(ind)
            ds[i] = b.length
            b.append(p)
            if (spl != null) for (sp in spl) applyRich(b, ds[i], sp)
            b.append('\n')
            if (center) b.setSpan(android.text.style.AlignmentSpan.Standard(android.text.Layout.Alignment.ALIGN_CENTER), pStart, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val gs = b.length
            b.append('\n')
            b.setSpan(RelativeSizeSpan(Prefs.paraGap.coerceIn(0.01f, 3f)), gs, gs + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            plain += p.length + 1
        }
        ReaderGrid.apply(txt, pr)
        // 换章或重新排版后,原来的查词位置失效
        yomi?.dismiss()
        yomiSpan = null
        txt.setText(b, TextView.BufferType.SPANNABLE)
        spannable = txt.text as? Spannable
        ReaderGrid.justify(txt)
        curSpan = null
        annSpans.clear()
        searchSpans.clear()
        applyAnnotations()
        applySearchHighlight()
        markCurrent()
    }

    private fun applyAnnotations() {
        val sp = spannable ?: return
        for (o in annSpans) sp.removeSpan(o)
        annSpans.clear()
        val dr = ArrayList<IntArray>()
        val s = svc
        if (s != null && ps.isNotEmpty()) {
            for (m in Store.bookmarks) {
                if (m.bookId != book.id || m.chapter != s.chapter || m.start < 0 || m.end <= m.start) continue
                val a = dispOf(m.start)
                val b = dispOf(m.end)
                if (b <= a) continue
                if (m.color == THOUGHT_COLOR) {
                    dr.add(intArrayOf(a, b))
                } else {
                    val col = (BM.colors[m.color.coerceIn(0, BM.colors.size - 1)] and 0x00FFFFFF) or 0x66000000
                    val span = BackgroundColorSpan(col)
                    sp.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    annSpans.add(span)
                }
            }
        }
        dash.ranges = dr
        dash.setBounds(0, 0, txt.width, txt.height)
        dash.invalidateSelf()
        txt.invalidate()
    }

    private fun markCurrent() {
        val sp = spannable ?: return
        curSpan?.let { sp.removeSpan(it) }
        curSpan = null
        if (dash.cur != null) {
            dash.cur = null
            txt.invalidate()
        }
        val s = svc ?: return
        if (!started) return
        val p = s.para
        if (p !in ps.indices) return
        val rs = Sent.ranges(s.paras[p])
        val r = rs.getOrNull(s.sent.coerceIn(0, rs.size - 1)) ?: return
        if (r.isEmpty()) return
        if (eink()) {
            dash.cur = intArrayOf(ds[p] + r.first, ds[p] + r.last + 1)
            txt.invalidate()
            return
        }
        val span = ForegroundColorSpan(if (Prefs.night) 0xFF7AB8FF.toInt() else 0xFF1565C0.toInt())
        sp.setSpan(span, ds[p] + r.first, ds[p] + r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        curSpan = span
    }

    private fun eink(): Boolean = SettingsHub.eink(this)

    private fun turnChapter(dir: Int, action: () -> Unit) {
        if (eink()) {
            action()
            return
        }
        val w = scroll.width
        val h = scroll.height
        val root = window.decorView as? FrameLayout
        if (w <= 0 || h <= 0 || root == null) {
            action()
            return
        }
        val bmp = try {
            val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            scroll.draw(android.graphics.Canvas(b))
            b
        } catch (e: Throwable) {
            null
        }
        action()
        if (bmp == null) return
        val loc = IntArray(2)
        scroll.getLocationInWindow(loc)
        val iv = ImageView(this)
        iv.setImageBitmap(bmp)
        val lp = FrameLayout.LayoutParams(w, h)
        lp.leftMargin = loc[0]
        lp.topMargin = loc[1]
        root.addView(iv, lp)
        scroll.translationX = dir * w * 1f
        val dur = 260L
        val ip = android.view.animation.DecelerateInterpolator(1.4f)
        scroll.animate().translationX(0f).setDuration(dur).setInterpolator(ip)
            .withEndAction { scroll.translationX = 0f }.start()
        iv.animate().translationX(-dir * w * 1f).setDuration(dur).setInterpolator(ip)
            .withEndAction { root.removeView(iv) }.start()
        iv.postDelayed({ if (iv.parent != null) root.removeView(iv) }, dur + 120)
    }

    private fun scrollToDisp(d: Int, margin: Int) {
        txt.post {
            val l = txt.layout
            if (l != null) {
                val line = l.getLineForOffset(d.coerceIn(0, txt.length()))
                scroll.scrollTo(0, (l.getLineTop(line) + txt.paddingTop - margin).coerceAtLeast(0))
            }
        }
    }

    private fun ensureVisibleCurrent() {
        val s = svc ?: return
        val p = s.para
        if (p !in ds.indices) return
        val rs = Sent.ranges(s.paras[p])
        val r = rs.getOrNull(s.sent.coerceIn(0, rs.size - 1)) ?: return
        val l = txt.layout ?: return
        val d = ds[p] + r.first
        val y = l.getLineTop(l.getLineForOffset(d.coerceIn(0, txt.length()))) + txt.paddingTop
        if (y < scroll.scrollY + dp(40) || y > scroll.scrollY + scroll.height * 0.7f) {
            val to = (y - scroll.height / 4).coerceAtLeast(0)
            if (eink()) scroll.scrollTo(0, to) else scroll.smoothScrollTo(0, to)
        }
    }

    private fun firstLastPara(): Pair<Int, Int> {
        val l = txt.layout ?: return Pair(0, 0)
        val top = l.getLineForVertical(scroll.scrollY)
        val bot = l.getLineForVertical(scroll.scrollY + scroll.height)
        return Pair(paraOfPlain(plainOfDisp(l.getLineStart(top))), paraOfPlain(plainOfDisp(l.getLineStart(bot))))
    }

    // ---------- selection ----------
    private fun playingNow(): Boolean = svc?.playing == true

    private val selCb = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.clear()
            menu.add(0, 1, 0, "书签")
            menu.add(0, 2, 1, "想法")
            menu.add(0, 3, 2, "复制")
            menu.add(0, 5, 3, "朗读")
            menu.add(0, 6, 4, "分享")
            menu.add(0, 7, 5, "搜索")
            selActive = true
            clearSearch()
            yomiStart()
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            var changed = false
            for (i in menu.size() - 1 downTo 0) {
                val id = menu.getItem(i).itemId
                if (id != 1 && id != 2 && id != 3 && id != 5 && id != 6 && id != 7) {
                    menu.removeItem(id)
                    changed = true
                }
            }
            return changed
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val a = minOf(txt.selectionStart, txt.selectionEnd)
            val b = maxOf(txt.selectionStart, txt.selectionEnd)
            val id = item.itemId
            if (a >= 0 && b > a) {
                val pa = plainOfDisp(a)
                val pb = plainOfDisp(b)
                txt.post {
                    try {
                        doAction(id, pa, pb)
                    } catch (e: Exception) {
                        Toast.makeText(this@ReaderActivity, "操作失败:" + (e.message ?: ""), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            selActive = false
            selEnd = android.os.SystemClock.uptimeMillis()
            txt.removeCallbacks(yomiWatch)
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
            val l = txt.layout
            if (l == null) {
                outRect.set(0, 0, view.width, view.height)
                return
            }
            val a = minOf(txt.selectionStart, txt.selectionEnd).coerceAtLeast(0)
            val b = maxOf(txt.selectionStart, txt.selectionEnd).coerceAtLeast(0)
            val top = l.getLineTop(l.getLineForOffset(a)) + txt.totalPaddingTop
            val bottom = l.getLineBottom(l.getLineForOffset(b)) + txt.totalPaddingTop
            val x1 = l.getPrimaryHorizontal(a).toInt() + txt.totalPaddingLeft
            val x2 = l.getPrimaryHorizontal(b).toInt() + txt.totalPaddingLeft
            outRect.set(minOf(x1, x2), top, maxOf(x1, x2) + 1, bottom)
        }
    }

    // ---------- Yomitan 查词 ----------
    private var yomi: YomiPopup? = null
    private var yomiSpan: android.text.style.BackgroundColorSpan? = null
    private var yomiPara = 0
    private var yomiSeen = 0L
    private var yomiDone = 0L

    /** 划线期间盯着选区:停住不动约 0.4 秒后查词,拖动把手改了范围会重新查 */
    private val yomiWatch = object : Runnable {
        override fun run() {
            if (!selActive) return
            val a = minOf(txt.selectionStart, txt.selectionEnd)
            val b = maxOf(txt.selectionStart, txt.selectionEnd)
            if (a >= 0 && b > a) {
                val key = a.toLong() shl 32 or b.toLong()
                if (key == yomiSeen && key != yomiDone) {
                    yomiDone = key
                    yomiLookup(a, b)
                }
                yomiSeen = key
            }
            txt.postDelayed(this, 220)
        }
    }

    private fun yomiStart() {
        if (!Yomi.enabled(this)) return
        yomiSeen = 0L
        yomiDone = 0L
        txt.removeCallbacks(yomiWatch)
        txt.postDelayed(yomiWatch, 200)
    }

    private fun yomiLookup(a: Int, b: Int) {
        val pr = paras()
        if (pr.isEmpty() || ps.isEmpty()) return
        val pa = plainOfDisp(a)
        val p = paraOfPlain(pa).coerceIn(0, pr.size - 1)
        val text = pr[p]
        val from = (pa - ps[p]).coerceIn(0, text.length)
        val to = (plainOfDisp(b) - ps[p]).coerceIn(from, text.length)
        val l = txt.layout ?: return
        if (to <= from) return
        // 划线在屏幕下半部时,面板放到上面
        val y = l.getLineBottom(l.getLineForOffset(b)) + txt.totalPaddingTop - scroll.scrollY
        val popup = yomi ?: YomiPopup(this, findViewById(R.id.root), book.title) { yomiMark(it) }.also { yomi = it }
        yomiPara = p
        popup.lookup(text, from, to, y > scroll.height * 0.52f)
    }

    /** 高亮实际查到的词(可能比划线长或短) */
    private fun yomiMark(w: YomiWord?) {
        val sp = spannable ?: return
        yomiSpan?.let { sp.removeSpan(it) }
        yomiSpan = null
        if (w == null || yomiPara !in ds.indices) return
        val s = (ds[yomiPara] + w.start).coerceIn(0, sp.length)
        val e = (s + w.len).coerceIn(s, sp.length)
        val span = android.text.style.BackgroundColorSpan((Pal.accent and 0x00FFFFFF) or 0x55000000)
        sp.setSpan(span, s, e, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        yomiSpan = span
    }

    private fun doAction(id: Int, pa: Int, pb: Int) {
        when (id) {
            1 -> AlertDialog.Builder(this).setTitle("书签颜色").colorItems { w -> addMark(pa, pb, w, "") }.show()
            2 -> Dialogs.input(this, "想法", "", "写下你的想法…") {
                if (it.isNotBlank()) addMark(pa, pb, THOUGHT_COLOR, it.trim())
            }
            3 -> {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("text", plainText(pa, pb)))
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
            }
            5 -> readFrom(pa)
            6 -> {
                val text = plainText(pa, pb).trim()
                if (text.isNotEmpty()) ShareCard.pick(this, text, book.title, book.author)
            }
            7 -> {
                val q = plainText(pa, pb).trim().take(80)
                if (q.isNotEmpty()) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.baidu.com/s?wd=" + Uri.encode(q))))
                    } catch (e: Exception) {
                        Toast.makeText(this, "没有可用的浏览器", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun readFrom(pa: Int) {
        val s = svc ?: return
        val pr = paras()
        if (pr.isEmpty() || ps.isEmpty()) return
        val p = paraOfPlain(pa).coerceIn(0, pr.size - 1)
        started = true
        s.seek(p, Sent.indexAt(pr[p], (pa - ps[p]).coerceIn(0, pr[p].length)))
        if (!s.playing) onPlay()
    }

    private fun readAt(x: Float, y: Float) {
        val pr = paras()
        if (pr.isEmpty() || ps.isEmpty()) return
        val d = try {
            txt.getOffsetForPosition(x, y)
        } catch (e: Exception) {
            return
        }
        readFrom(plainOfDisp(d))
    }

    private fun addMark(pa: Int, pb: Int, color: Int, memo: String) {
        val s = svc ?: return
        val snippet = plainText(pa, pb).replace('\n', ' ').take(if (color == THOUGHT_COLOR) 120 else 40)
        Store.bookmarks.add(
            Bookmark(
                UUID.randomUUID().toString(), book.id, s.chapter, paraOfPlain(pa), snippet,
                System.currentTimeMillis(), color, memo, pa, pb
            )
        )
        Store.save()
        applyAnnotations()
        Toast.makeText(this, if (color == THOUGHT_COLOR) "已保存想法" else "已添加书签", Toast.LENGTH_SHORT).show()
    }

    private fun jumpMark(m: Bookmark) {
        pendingPlain = m.start
        svc?.jump(m.chapter, m.para)
    }

    private fun updateSelectable() {
        txt.setTextIsSelectable(true)
        txt.customSelectionActionModeCallback = selCb
        txt.customInsertionActionModeCallback = null
    }

    // ---------- gestures ----------
    private fun markAt(x: Float, y: Float): Bookmark? {
        val l = txt.layout ?: return null
        val s = svc ?: return null
        if (ps.isEmpty()) return null
        val yy = (y - txt.paddingTop).toInt()
        if (yy < 0 || yy > l.height) return null
        val line = l.getLineForVertical(yy)
        if (x < l.getLineLeft(line) + txt.paddingLeft - dp(6) || x > l.getLineRight(line) + txt.paddingLeft + dp(6)) return null
        val d = try {
            txt.getOffsetForPosition(x, y)
        } catch (e: Exception) {
            return null
        }
        val pl = plainOfDisp(d)
        return Store.bookmarks.filter {
            it.bookId == book.id && it.chapter == s.chapter && it.start >= 0 && pl >= it.start && pl < it.end
        }.minByOrNull { it.end - it.start }
    }

    private fun markDialog(m: Bookmark) {
        if (m.color == THOUGHT_COLOR) {
            AlertDialog.Builder(this).setTitle("想法").setMessage(Quote.thought(this, m.memo, m.note))
                .setPositiveButton("修改") { _, _ ->
                    Dialogs.input(this, "想法", m.memo, "写下你的想法…") {
                        if (it.isNotBlank()) {
                            m.memo = it.trim()
                            Store.save()
                        }
                    }
                }
                .setNeutralButton("删除想法") { _, _ ->
                    Store.bookmarks.removeAll { it.id == m.id }
                    Store.save()
                    applyAnnotations()
                }
                .setNegativeButton("关闭", null).show()
            return
        }
        AlertDialog.Builder(this).setTitle(m.note.take(24))
            .setItems(arrayOf("更改颜色", "取消书签")) { _, w ->
                if (w == 0) {
                    AlertDialog.Builder(this).colorItems { k ->
                        m.color = k
                        Store.save()
                        applyAnnotations()
                    }.show()
                } else {
                    Store.bookmarks.removeAll { it.id == m.id }
                    Store.save()
                    applyAnnotations()
                    Toast.makeText(this, "已取消书签", Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun onTap(x: Float, y: Float) {
        if (yomi?.showing == true) {
            yomi?.dismiss()
            return
        }
        if (searchActive) {
            clearSearch()
            return
        }
        val hit = markAt(x, y)
        if (hit != null && !selActive) {
            markDialog(hit)
            return
        }
        if (selActive || android.os.SystemClock.uptimeMillis() - selEnd < 500) return
        showMenu(!menuShown)
    }

    private fun showMenu(show: Boolean) {
        menuShown = show
        if (show) clearSearch()
        topBar.visibility = if (show) View.VISIBLE else View.GONE
        menuPanel.visibility = if (show) View.VISIBLE else View.GONE
        if (show) updateSeek()
    }

    private fun cycleRate() {
        var idx = rates.indexOfFirst { abs(it - Prefs.rate) < 0.05f }
        idx = (idx + 1) % rates.size
        Prefs.rate = rates[idx]
        tvRate.text = String.format("%.1fx", Prefs.rate)
        svc?.applyParams()
    }

    // ---------- lifecycle ----------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reader)
        val id = intent.getStringExtra("id")
        val b = Store.books.firstOrNull { it.id == id }
        if (b == null) {
            finish()
            return
        }
        book = b
        SpeakCfg.enter(this, b.id)
        book.lastRead = System.currentTimeMillis()
        Store.save()
        jumpCh = intent.getIntExtra("ch", -1)
        jumpPara = intent.getIntExtra("para", -1)
        rootView = findViewById(R.id.root)
        scroll = findViewById(R.id.scroll)
        txt = findViewById(R.id.txt)
        topBar = findViewById(R.id.topBar)
        menuPanel = findViewById(R.id.menuPanel)
        seekCh = findViewById(R.id.seekCh)
        tvChInfo = findViewById(R.id.tvChInfo)
        bPlay = findViewById(R.id.bPlay)
        tvRate = findViewById(R.id.tvRate)
        txt.overlay.add(dash)
        txt.addOnLayoutChangeListener { _, l, t, r, bt, _, _, _, _ ->
            dash.setBounds(0, 0, r - l, bt - t)
            dash.invalidateSelf()
        }
        findViewById<TextView>(R.id.tvTitle).text = book.title
        findViewById<View>(R.id.bBack).setOnClickListener { finish() }
        findViewById<View>(R.id.bSearch).setOnClickListener { showSearch() }
        findViewById<View>(R.id.bMark).setOnClickListener { showMarks() }
        findViewById<View>(R.id.tvPrevCh).setOnClickListener { svc?.let { s0 -> turnChapter(-1) { s0.gotoChapter(s0.chapter - 1) } } }
        findViewById<View>(R.id.tvNextCh).setOnClickListener { svc?.let { s0 -> turnChapter(1) { s0.gotoChapter(s0.chapter + 1) } } }
        findViewById<View>(R.id.bToc).setOnClickListener { showToc() }
        findViewById<View>(R.id.bBright).setOnClickListener { showBrightness() }
        findViewById<View>(R.id.bNight).setOnClickListener { toggleNight() }
        findViewById<View>(R.id.bSettings).setOnClickListener { openSettings() }
        findViewById<View>(R.id.bPrevS).setOnClickListener { svc?.stepSent(-1) }
        findViewById<View>(R.id.bNextS).setOnClickListener { svc?.stepSent(1) }
        findViewById<View>(R.id.tvVoice).setOnClickListener { SettingsUi.listen(this) }
        bPlay.setOnClickListener {
            started = true
            clearSearch()
            onPlay()
        }
        tvRate.setOnClickListener { cycleRate() }
        tvRate.text = String.format("%.1fx", Prefs.rate)
        seekCh.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) tvChInfo.text = chInfo(p)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                if (sb != null) {
                    clearSearch()
                    svc?.gotoChapter(sb.progress)
                }
            }
        })
        buildSearchBar()
        scroll.blocked = { selActive }
        scroll.onSwipe = { dir ->
            svc?.let {
                val target = it.chapter + dir
                val cnt = it.content?.count ?: 0
                if (target in 0 until cnt) {
                    clearSearch()
                    turnChapter(dir) { it.gotoChapter(target) }
                    Toast.makeText(this, "第" + (target + 1) + "章", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var downY = 0f
        scroll.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) downY = e.y
            if (e.actionMasked == MotionEvent.ACTION_MOVE && searchActive && abs(e.y - downY) > slop) clearSearch()
            false
        }
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (!auto) return false
                if (autoRun) pauseAuto() else resumeAuto()
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (auto) return true
                onTap(e.x, e.y)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (auto) return true
                swallow = true
                clearSearch()
                readAt(e.x, e.y)
                return true
            }
        })
        txt.setOnTouchListener { _, e ->
            gd.onTouchEvent(e)
            if (auto) {
                true
            } else if (swallow) {
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) swallow = false
                true
            } else {
                false
            }
        }
        updateSelectable()
        applyTheme()
        applyBright()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (auto) {
                    if (autoRun) pauseAuto()
                    else Toast.makeText(this@ReaderActivity, "点「退出自动阅读」可退出", Toast.LENGTH_SHORT).show()
                } else if (yomi?.showing == true) {
                    yomi?.dismiss()
                } else if (searchActive) {
                    clearSearch()
                } else if (menuShown) {
                    showMenu(false)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        bound = bindService(Intent(this, SpeakService::class.java), conn, BIND_AUTO_CREATE)
        Thread {
            try {
                val c = loadContent(book)
                runOnUiThread {
                    content = c
                    tryAttach()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "打开失败:" + (e.message ?: ""), Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }.start()
    }

    private fun loadContent(b: Book): BookContent =
        if (b.type == "epub") EpubContent(Store.fileOf(b)) else TxtContent(Store.fileOf(b), b.title)

    private fun tryAttach() {
        if (attached) return
        val s = svc ?: return
        val c = content ?: return
        attached = true
        s.listener = this
        if (book.chCount != c.count) {
            book.chCount = c.count
            Store.save()
        }
        val existing = s.content
        if (s.book?.id != book.id || existing == null) {
            s.open(book, c, book.chapter, book.para)
        } else {
            c.close()
            content = existing
        }
        if (jumpCh >= 0) s.jump(jumpCh, maxOf(jumpPara, 0))
        onChapter()
        onState()
    }

    private fun chInfo(p: Int): String {
        val c = svc?.content ?: return ""
        val t = c.titles.getOrNull(p) ?: ""
        return "第" + (p + 1) + "章 / 共" + c.count + "章 " + t
    }

    private fun updateSeek() {
        val s = svc ?: return
        val c = s.content ?: return
        seekCh.max = maxOf(0, c.count - 1)
        seekCh.progress = s.chapter
        tvChInfo.text = chInfo(s.chapter)
    }

    override fun onChapter() {
        val s = svc ?: return
        s.content ?: return
        buildText()
        val ph = pendingHit
        if (ph != null && ph.para in ps.indices) {
            pendingHit = null
            scrollToDisp(dispOf(ps[ph.para] + ph.start), dp(140))
        } else if (pendingPlain >= 0) {
            scrollToDisp(dispOf(pendingPlain), dp(90))
            pendingPlain = -1
        } else if (s.para in ds.indices) {
            scrollToDisp(ds[s.para], dp(60))
        } else {
            scroll.scrollTo(0, 0)
        }
        if (menuShown) updateSeek()
        if (s.paras.isEmpty()) Toast.makeText(this, "本章没有文字内容", Toast.LENGTH_SHORT).show()
    }

    override fun onPosition() {
        markCurrent()
        if (playingNow()) ensureVisibleCurrent()
    }

    override fun onState() {
        val playing = playingNow()
        if (playing) {
            started = true
            if (searchActive) clearSearch()
            if (autoRun) pauseAuto()
        }
        bPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        tvRate.text = String.format("%.1fx", Prefs.rate)
        markCurrent()
    }

    private fun onPlay() {
        val s = svc ?: return
        if (s.playing) {
            s.pause()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        ContextCompat.startForegroundService(
            this, Intent(this, SpeakService::class.java).setAction(SpeakService.A_START)
        )
        s.play()
    }

    // ---------- theme & settings ----------
    private fun tint(v: View, color: Int) {
        if (v is TextView) v.setTextColor(color)
        if (v is ImageView) v.setColorFilter(color)
        if (v is ViewGroup) for (i in 0 until v.childCount) tint(v.getChildAt(i), color)
    }

    private fun applyStyle() {
        val th = Themes.cur()
        // 上、下间距是正文区域外的固定留白,翻到哪里都看得到;章首、章末另有一段内留白
        (scroll.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            val t = dp(Prefs.padTop)
            val b = dp(Prefs.padBottom)
            if (it.topMargin != t || it.bottomMargin != b) {
                it.topMargin = t
                it.bottomMargin = b
                scroll.layoutParams = it
            }
        }
        txt.setPadding(dp(Prefs.padSide), dp(36), dp(Prefs.padSide), dp(108))
        txt.typeface = Fonts.typeface(this)
        txt.breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
        txt.hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        if (android.os.Build.VERSION.SDK_INT >= 35) txt.justificationMode = 2
        else if (android.os.Build.VERSION.SDK_INT >= 26) txt.justificationMode = android.text.Layout.JUSTIFICATION_MODE_INTER_WORD
        txt.setTextSize(TypedValue.COMPLEX_UNIT_SP, Prefs.font.toFloat())
        txt.setLineSpacing(0f, Prefs.lineSp)
        txt.setTextColor(th.fg)
        txt.highlightColor = (th.hl and 0x00FFFFFF) or 0x88000000.toInt()
    }

    private fun applyTheme() {
        val th = Themes.cur()
        val night = Prefs.night
        rootView.setBackgroundColor(th.bg)
        scroll.setBackgroundColor(th.bg)
        val pb = if (night) 0xFF1E1E1E.toInt() else 0xFFFFFFFF.toInt()
        val pf = if (night) 0xFFCCCCCC.toInt() else 0xFF333333.toInt()
        val rr = dp(20).toFloat()
        val gp = android.graphics.drawable.GradientDrawable()
        gp.setColor(pb)
        gp.cornerRadii = floatArrayOf(rr, rr, rr, rr, 0f, 0f, 0f, 0f)
        menuPanel.background = gp
        topBar.setBackgroundColor(pb)
        tint(menuPanel, pf)
        tint(topBar, pf)
        searchBar.background = Pal.round(pb, dp(24).toFloat())
        tint(searchBar, pf)
        bPlay.background = Pal.round(Pal.accent, dp(29).toFloat())
        bPlay.setColorFilter(0xFFFFFFFF.toInt())
        tvRate.setTextColor(Pal.accent)
        findViewById<TextView>(R.id.tvVoice).setTextColor(Pal.accent)
        findViewById<TextView>(R.id.tNight).text = if (night) "日间" else "夜间"
        findViewById<ImageView>(R.id.iNight).setImageResource(if (night) R.drawable.ic_sun else R.drawable.ic_moon)
        setBars(th.bg, !night && th.fg < 0xFF808080.toInt())
        applyStyle()
    }

    private fun rebuildKeepPos() {
        val first = firstLastPara().first
        applyTheme()
        buildText()
        if (first in ds.indices) scrollToDisp(ds[first], dp(40))
    }

    private fun toggleNight() {
        Prefs.night = !Prefs.night
        rebuildKeepPos()
    }

    private fun openSettings() {
        clearSearch()
        SettingsUi.show(this, { rebuildKeepPos() }, { pickFont.launch(arrayOf("*/*")) }, { enterAuto() })
    }

    // ---------- 自动阅读 ----------
    private var auto = false
    private var autoRun = false
    private var autoPanel: LinearLayout? = null
    private var autoY = 0f
    private var autoLast = 0L
    private var autoWait = 0L

    /** 每秒滚动的像素:4 到 80dp,低速段分得更细 */
    private fun autoPx(): Float {
        val k = Prefs.autoSpeed.coerceIn(0, 100) / 100f
        return (4f + 76f * k * k) * resources.displayMetrics.density
    }

    private val autoTick = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            if (!autoRun) return
            android.view.Choreographer.getInstance().postFrameCallback(this)
            val now = t / 1000000L
            val dt = if (autoLast == 0L) 0f else (now - autoLast).coerceIn(0L, 100L) / 1000f
            autoLast = now
            if (svc?.content == null || txt.layout == null) return
            if (scroll.held) {
                autoY = scroll.scrollY.toFloat()
                autoWait = 0L
                return
            }
            val max = (txt.height - scroll.height).coerceAtLeast(0)
            if (scroll.scrollY >= max) {
                // 已到章末:留出读完最后半屏的时间再翻到下一章
                if (autoWait == 0L) {
                    val left = minOf(txt.layout.height, scroll.height) * 0.5f
                    autoWait = now + (left / autoPx() * 1000f).toLong().coerceIn(1500L, 45000L)
                } else if (now >= autoWait) nextAuto()
                return
            }
            if (eink()) {
                val l = txt.layout
                val y = scroll.scrollY
                val line = l.getLineForVertical(y + scroll.height - txt.paddingTop)
                var to = l.getLineTop(line) + txt.paddingTop
                if (to <= y) to = y + scroll.height
                if (autoWait == 0L) autoWait = now + ((to - y) / autoPx() * 1000f).toLong().coerceAtLeast(1500L)
                else if (now >= autoWait) {
                    scroll.scrollTo(0, to)
                    autoWait = 0L
                }
                return
            }
            autoWait = 0L
            if (abs(scroll.scrollY - autoY) > 2f) autoY = scroll.scrollY.toFloat()
            autoY += autoPx() * dt
            scroll.scrollTo(0, autoY.toInt())
        }
    }

    private fun nextAuto() {
        autoWait = 0L
        val s = svc ?: return
        val cnt = s.content?.count ?: 0
        if (s.chapter + 1 >= cnt) {
            exitAuto()
            Toast.makeText(this, "已经读到最后", Toast.LENGTH_SHORT).show()
            return
        }
        turnChapter(1) { s.gotoChapter(s.chapter + 1) }
    }

    private fun askPauseSpeech(go: () -> Unit) {
        val s = svc
        if (s == null || !s.playing) {
            go()
            return
        }
        AlertDialog.Builder(this).setMessage("正在朗读,是否暂停朗读并进入自动阅读?")
            .setPositiveButton("是") { _, _ ->
                if (s.playing) s.pause()
                go()
            }
            .setNegativeButton("否", null).show()
    }

    private fun enterAuto() = askPauseSpeech {
        clearSearch()
        showMenu(false)
        auto = true
        runAuto()
        Toast.makeText(this, "自动阅读中,点击屏幕可暂停", Toast.LENGTH_SHORT).show()
    }

    private fun resumeAuto() = askPauseSpeech { if (auto) runAuto() }

    private fun runAuto() {
        autoPanel?.let { (rootView as ViewGroup).removeView(it) }
        autoPanel = null
        autoLast = 0L
        autoWait = 0L
        autoY = scroll.scrollY.toFloat()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!autoRun) {
            autoRun = true
            android.view.Choreographer.getInstance().postFrameCallback(autoTick)
        }
    }

    private fun stopAutoRun() {
        autoRun = false
        android.view.Choreographer.getInstance().removeFrameCallback(autoTick)
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun exitAuto() {
        stopAutoRun()
        auto = false
        autoPanel?.let { (rootView as ViewGroup).removeView(it) }
        autoPanel = null
    }

    private fun pauseAuto() {
        if (!auto) return
        stopAutoRun()
        if (autoPanel != null) return
        val night = Prefs.night
        val pb = if (night) 0xFF1E1E1E.toInt() else 0xFFFFFFFF.toInt()
        val pf = if (night) 0xFFCCCCCC.toInt() else 0xFF333333.toInt()
        fun tv(t: String, size: Float, c: Int): TextView {
            val v = TextView(this)
            v.text = t
            v.textSize = size
            v.setTextColor(c)
            return v
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.isClickable = true
        box.elevation = dp(8).toFloat()
        val rr = dp(20).toFloat()
        val g = android.graphics.drawable.GradientDrawable()
        g.setColor(pb)
        g.cornerRadii = floatArrayOf(rr, rr, rr, rr, 0f, 0f, 0f, 0f)
        box.background = g
        box.setPadding(dp(20), dp(16), dp(20), dp(10))
        val hint = tv("已暂停,点击屏幕继续", 13f, Pal.sub)
        hint.gravity = Gravity.CENTER
        box.addView(hint, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(14), 0, dp(14))
        row.addView(tv("速度", 14f, pf))
        val sb = SeekBar(this)
        sb.max = 100
        sb.progress = Prefs.autoSpeed
        sb.progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sb.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        row.addView(sb, LinearLayout.LayoutParams(0, -2, 1f))
        val num = tv(Prefs.autoSpeed.toString(), 14f, pf)
        num.gravity = Gravity.END
        row.addView(num, LinearLayout.LayoutParams(dp(30), -2))
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(x: SeekBar?, p: Int, fromUser: Boolean) {
                num.text = p.toString()
                if (fromUser) Prefs.autoSpeed = p
            }

            override fun onStartTrackingTouch(x: SeekBar?) {}
            override fun onStopTrackingTouch(x: SeekBar?) {}
        })
        box.addView(row)
        val out = tv("退出自动阅读", 15f, Pal.accent)
        out.gravity = Gravity.CENTER
        out.setPadding(0, dp(12), 0, dp(12))
        out.setOnClickListener { exitAuto() }
        box.addView(out, LinearLayout.LayoutParams(-1, -2))
        (rootView as ViewGroup).addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        autoPanel = box
    }

    private fun importFont(uri: Uri) {
        try {
            val name = Importer.displayName(this, uri)
            val dir = File(filesDir, "fonts")
            dir.mkdirs()
            val dest = File(dir, name)
            contentResolver.openInputStream(uri)?.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
            Typeface.createFromFile(dest)
            Prefs.fontFile = name
            Prefs.fontIdx = Fonts.names.size
            rebuildKeepPos()
            Toast.makeText(this, "字体已导入", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "字体导入失败", Toast.LENGTH_LONG).show()
        }
    }

    private fun applyBright() {
        val lp = window.attributes
        lp.screenBrightness = Prefs.bright
        window.attributes = lp
    }

    private fun showBrightness() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val cb = CheckBox(this)
        cb.text = "跟随系统亮度"
        cb.isChecked = Prefs.bright < 0f
        val sb = SeekBar(this)
        sb.max = 99
        sb.progress = ((if (Prefs.bright < 0f) 0.5f else Prefs.bright) * 100).toInt().coerceIn(1, 100) - 1
        sb.isEnabled = !cb.isChecked
        cb.setOnCheckedChangeListener { _, on ->
            sb.isEnabled = !on
            Prefs.bright = if (on) -1f else (sb.progress + 1) / 100f
            applyBright()
        }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(x: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && !cb.isChecked) {
                    Prefs.bright = (p + 1) / 100f
                    applyBright()
                }
            }

            override fun onStartTrackingTouch(x: SeekBar?) {}
            override fun onStopTrackingTouch(x: SeekBar?) {}
        })
        box.addView(cb)
        box.addView(sb)
        AlertDialog.Builder(this).setTitle("亮度").setView(Dialogs.wrap(this, box)).setPositiveButton("完成", null).show()
    }

    // ---------- toc & marks ----------
    private class SheetAdapter(val items: List<CharSequence>, val boldIdx: Int, val fg: Int, val ctx: Context) : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(p: Int): Any = items[p]
        override fun getItemId(p: Int): Long = p.toLong()
        override fun getView(p: Int, v: View?, parent: ViewGroup?): View {
            val tv = (v as? TextView) ?: TextView(ctx)
            tv.setPadding(ctx.dp(8), ctx.dp(14), ctx.dp(8), ctx.dp(14))
            tv.textSize = 15f
            tv.setTextColor(fg)
            tv.maxLines = 8
            tv.setLineSpacing(0f, 1.15f)
            tv.ellipsize = android.text.TextUtils.TruncateAt.END
            tv.setTypeface(null, if (p == boldIdx) Typeface.BOLD else Typeface.NORMAL)
            tv.text = items[p]
            return tv
        }
    }

    private fun sheetRoot(th: Theme): LinearLayout {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(th.bg)
        root.setPadding(dp(20), dp(14), dp(20), 0)
        return root
    }

    private fun sheetTitle(root: LinearLayout, th: Theme, t: String) {
        val title = TextView(this)
        title.text = t
        title.textSize = 17f
        title.setTextColor(th.fg)
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        root.addView(title)
    }

    private fun showToc() {
        clearSearch()
        val s = svc ?: return
        val c = s.content ?: return
        val th = Themes.cur()
        val dlg = BottomSheetDialog(this)
        val soft = (th.fg and 0x00FFFFFF) or 0x8C000000.toInt()
        val faint = (th.fg and 0x00FFFFFF) or 0x14000000
        val cur = s.chapter.coerceIn(0, maxOf(0, c.count - 1))

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(th.bg)
        val r = dp(22).toFloat()
        bg.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        root.background = bg

        val grip = View(this)
        grip.background = Pal.round(faint, dp(2).toFloat())
        root.addView(grip, LinearLayout.LayoutParams(dp(36), dp(4)).also {
            it.gravity = Gravity.CENTER_HORIZONTAL
            it.topMargin = dp(10)
        })

        fun text(t: String, size: Float, color: Int): TextView {
            val v = TextView(this)
            v.text = t
            v.textSize = size
            v.setTextColor(color)
            return v
        }
        val title = text(book.title, 18f, th.fg)
        title.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        title.maxLines = 2
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.setPadding(dp(24), dp(16), dp(24), 0)
        root.addView(title)
        if (book.author.isNotBlank()) root.addView(text(book.author, 13f, soft).also {
            it.maxLines = 1
            it.ellipsize = android.text.TextUtils.TruncateAt.END
            it.setPadding(dp(24), dp(4), dp(24), 0)
        })

        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = maxOf(1, c.count)
        bar.progress = cur + 1
        bar.progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        bar.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(soft)
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(3)).also {
            it.setMargins(dp(24), dp(16), dp(24), 0)
        })

        val info = LinearLayout(this)
        info.gravity = Gravity.CENTER_VERTICAL
        info.setPadding(dp(24), dp(2), dp(14), dp(2))
        info.addView(text("第 " + (cur + 1) + " 章 · 共 " + c.count + " 章", 12.5f, soft), LinearLayout.LayoutParams(0, -2, 1f))
        fun chip(t: String): TextView = text(t, 13f, Pal.accent).also {
            it.setPadding(dp(10), dp(10), dp(10), dp(10))
            info.addView(it)
        }
        val here = chip("定位当前")
        val sort = chip("正序 ↓")
        root.addView(info)
        root.addView(View(this).also { it.setBackgroundColor(faint) }, LinearLayout.LayoutParams(-1, maxOf(1, dp(1) / 2)))

        var desc = false
        fun chapterAt(pos: Int) = if (desc) c.count - 1 - pos else pos
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = c.count
            override fun getItem(p: Int): Any = chapterAt(p)
            override fun getItemId(p: Int): Long = chapterAt(p).toLong()
            override fun getView(p: Int, v: View?, parent: ViewGroup?): View {
                val row = (v as? LinearLayout) ?: LinearLayout(this@ReaderActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(52)
                    addView(View(context), LinearLayout.LayoutParams(dp(3), dp(18)))
                    addView(TextView(context).apply {
                        textSize = 15f
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(dp(17), dp(13), dp(12), dp(13))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(TextView(context).apply {
                        textSize = 11f
                        setPadding(0, 0, dp(24), 0)
                    })
                }
                val i = chapterAt(p)
                val on = i == cur
                val mark = row.getChildAt(0)
                mark.background = Pal.round(Pal.accent, dp(2).toFloat())
                mark.visibility = if (on) View.VISIBLE else View.INVISIBLE
                (row.getChildAt(1) as TextView).apply {
                    text = c.titles[i].trim()
                    // 读过的章节淡一些
                    setTextColor(if (on) Pal.accent else if (i < cur) soft else th.fg)
                    typeface = Typeface.create(if (on) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
                }
                (row.getChildAt(2) as TextView).apply {
                    text = if (on) "正在读" else ""
                    setTextColor(Pal.accent)
                }
                row.setBackgroundColor(if (on) (Pal.accent and 0x00FFFFFF) or 0x14000000 else 0)
                return row
            }
        }
        val lv = ListView(this)
        lv.isFastScrollEnabled = true
        lv.isNestedScrollingEnabled = true
        lv.divider = android.graphics.drawable.InsetDrawable(ColorDrawable(faint), dp(20), 0, dp(24), 0)
        lv.dividerHeight = maxOf(1, dp(1) / 2)
        lv.adapter = adapter
        root.addView(lv, LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.62f).toInt()))
        fun locate() {
            lv.setSelectionFromTop(if (desc) c.count - 1 - cur else cur, (resources.displayMetrics.heightPixels * 0.18f).toInt())
        }
        lv.setOnItemClickListener { _, _, pos, _ ->
            s.gotoChapter(chapterAt(pos))
            dlg.dismiss()
        }
        here.setOnClickListener { locate() }
        sort.setOnClickListener {
            desc = !desc
            sort.text = if (desc) "倒序 ↑" else "正序 ↓"
            adapter.notifyDataSetChanged()
            locate()
        }
        locate()
        dlg.setContentView(root)
        dlg.show()
        dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
        dlg.behavior.skipCollapsed = true
        dlg.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
    }

    private fun showMarks() {
        clearSearch()
        val th = Themes.cur()
        val dlg = BottomSheetDialog(this)
        val root = sheetRoot(th)
        sheetTitle(root, th, book.title)
        val tabs = TabLayout(this)
        tabs.setBackgroundColor(th.bg)
        tabs.setTabTextColors(0xFF888888.toInt(), th.fg)
        tabs.setSelectedTabIndicatorColor(Pal.accent)
        for (n in listOf("书签", "想法")) tabs.addTab(tabs.newTab().setText(n))
        root.addView(tabs)
        val filterHost = LinearLayout(this)
        filterHost.setPadding(0, dp(6), 0, 0)
        root.addView(filterHost)
        var colorF = -1
        val info = TextView(this)
        info.setTextColor(0xFF888888.toInt())
        info.textSize = 13f
        info.setPadding(dp(2), dp(10), dp(2), dp(6))
        root.addView(info)
        val lv = ListView(this)
        lv.isFastScrollEnabled = true
        lv.divider = null
        lv.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.6f).toInt())
        root.addView(lv)

        fun marks(tab: Int): List<Bookmark> =
            Store.bookmarks.filter {
                it.bookId == book.id &&
                    (if (tab == 1) it.color == THOUGHT_COLOR else it.color != THOUGHT_COLOR && (colorF < 0 || it.color == colorF))
            }.sortedBy { it.chapter * 100000L + it.para }

        fun label(m: Bookmark, tab: Int): CharSequence {
            if (tab == 1) return Quote.thought(this, m.memo, m.note)
            val col = BM.colors[m.color.coerceIn(0, BM.colors.size - 1)]
            val sp = SpannableString("● " + m.note)
            sp.setSpan(ForegroundColorSpan(col), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return sp
        }

        fun fill(tab: Int) {
            filterHost.removeAllViews()
            if (tab == 0) {
                filterHost.addView(colorFilterRow(colorF, th.fg, Pal.accent) {
                    colorF = it
                    fill(tab)
                })
            }
            val ms = marks(tab)
            info.text = if (ms.isEmpty()) (if (tab == 1) "还没有想法" else "还没有书签") else "共" + ms.size + "条 · 长按可编辑"
            lv.adapter = SheetAdapter(ms.map { label(it, tab) }, -1, th.fg, this)
            lv.setOnItemClickListener { _, _, pos, _ ->
                jumpMark(ms[pos])
                dlg.dismiss()
            }
            lv.setOnItemLongClickListener { _, _, pos, _ ->
                val m = ms[pos]
                if (tab == 1) {
                    AlertDialog.Builder(this).setItems(arrayOf("修改想法", "删除想法")) { _, w ->
                        if (w == 0) {
                            Dialogs.input(this, "想法", m.memo, "写下你的想法…") {
                                if (it.isNotBlank()) {
                                    m.memo = it.trim()
                                    Store.save()
                                    fill(tab)
                                }
                            }
                        } else {
                            Store.bookmarks.removeAll { it.id == m.id }
                            Store.save()
                            applyAnnotations()
                            fill(tab)
                        }
                    }.show()
                } else {
                    AlertDialog.Builder(this).setItems(arrayOf("改颜色", "删除书签")) { _, w ->
                        if (w == 0) {
                            AlertDialog.Builder(this).colorItems { k ->
                                m.color = k
                                Store.save()
                                applyAnnotations()
                                fill(tab)
                            }.show()
                        } else {
                            Store.bookmarks.removeAll { it.id == m.id }
                            Store.save()
                            applyAnnotations()
                            fill(tab)
                        }
                    }.show()
                }
                true
            }
        }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                fill(t.position)
            }

            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        fill(0)
        dlg.setContentView(root)
        dlg.setOnDismissListener { applyAnnotations() }
        dlg.show()
    }

    // ---------- search ----------
    private val orange = 0xFFFFB74D.toInt()
    private val orangeDeep = 0xFFFB8C00.toInt()

    private fun buildSearchBar() {
        searchBar = LinearLayout(this)
        searchBar.orientation = LinearLayout.HORIZONTAL
        searchBar.gravity = Gravity.CENTER_VERTICAL
        searchBar.setPadding(dp(14), dp(6), dp(8), dp(6))
        searchBar.elevation = dp(8).toFloat()
        searchBar.visibility = View.GONE
        fun btn(t: String, click: () -> Unit): TextView {
            val v = TextView(this)
            v.text = t
            v.textSize = 14f
            v.setPadding(dp(10), dp(10), dp(10), dp(10))
            v.setOnClickListener { click() }
            return v
        }
        searchBar.addView(btn("‹ 上一个") { stepHit(-1) })
        searchInfo = TextView(this)
        searchInfo.textSize = 13f
        searchInfo.gravity = Gravity.CENTER
        searchInfo.minWidth = dp(64)
        searchBar.addView(searchInfo)
        searchBar.addView(btn("下一个 ›") { stepHit(1) })
        val close = icon(R.drawable.ic_close, 0xFF888888.toInt(), 36)
        close.setPadding(dp(8), dp(8), dp(8), dp(8))
        close.setOnClickListener { clearSearch() }
        searchBar.addView(close, LinearLayout.LayoutParams(dp(36), dp(36)))
        val lp = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        lp.bottomMargin = dp(36)
        (rootView as FrameLayout).addView(searchBar, lp)
    }

    private fun stepHit(d: Int) {
        val n = hits.size
        if (n == 0) return
        gotoHit(((hitIdx + d) % n + n) % n)
    }

    private fun gotoHit(i: Int) {
        val h = hits.getOrNull(i) ?: return
        hitIdx = i
        searchActive = true
        menuShown = false
        topBar.visibility = View.GONE
        menuPanel.visibility = View.GONE
        searchBar.visibility = View.VISIBLE
        searchInfo.text = "" + (i + 1) + " / " + hits.size
        val s = svc ?: return
        if (h.chapter == s.chapter && h.para in ps.indices) {
            applySearchHighlight()
            scrollToDisp(dispOf(ps[h.para] + h.start), dp(140))
        } else {
            pendingHit = h
            s.jump(h.chapter, h.para)
        }
    }

    private fun applySearchHighlight() {
        val sp = spannable ?: return
        for (o in searchSpans) sp.removeSpan(o)
        searchSpans.clear()
        if (!searchActive || searchQuery.isEmpty() || ds.isEmpty()) return
        val ql = searchQuery.lowercase()
        val cur = hits.getOrNull(hitIdx)
        val s = svc
        for ((pi, p) in paras().withIndex()) {
            if (pi !in ds.indices) break
            val lp = p.lowercase()
            var from = 0
            while (true) {
                val i = lp.indexOf(ql, from)
                if (i < 0) break
                val isCur = cur != null && s != null && cur.chapter == s.chapter && cur.para == pi && cur.start == i
                val a = ds[pi] + i
                val bg = BackgroundColorSpan(if (isCur) orangeDeep else orange)
                val fg = ForegroundColorSpan(0xFF000000.toInt())
                sp.setSpan(bg, a, a + ql.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sp.setSpan(fg, a, a + ql.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                searchSpans.add(bg)
                searchSpans.add(fg)
                from = i + ql.length
            }
        }
    }

    private fun clearSearch() {
        if (!this::searchBar.isInitialized) return
        if (!searchActive && searchBar.visibility != View.VISIBLE) return
        searchActive = false
        pendingHit = null
        hits = emptyList()
        searchBar.visibility = View.GONE
        applySearchHighlight()
    }

    private fun showSearch() {
        clearSearch()
        val s = svc ?: return
        val c = s.content ?: return
        val th = Themes.cur()
        val dlg = BottomSheetDialog(this)
        val root = sheetRoot(th)
        sheetTitle(root, th, "全文搜索")
        val et = Dialogs.field(this, "输入关键词")
        et.setTextColor(th.fg)
        et.setHintTextColor(0xFF888888.toInt())
        et.imeOptions = EditorInfo.IME_ACTION_SEARCH
        val etBox = FrameLayout(this)
        etBox.setPadding(0, dp(6), 0, 0)
        etBox.addView(et, FrameLayout.LayoutParams(-1, -2))
        root.addView(etBox)
        val info = TextView(this)
        info.setTextColor(0xFF888888.toInt())
        info.textSize = 13f
        info.setPadding(dp(2), dp(10), dp(2), dp(6))
        root.addView(info)
        val lv = ListView(this)
        lv.divider = android.graphics.drawable.ColorDrawable(0xFFCCCCCC.toInt())
        lv.dividerHeight = dp(1)
        lv.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.55f).toInt())
        root.addView(lv)
        var results: List<Hit> = emptyList()
        var q = ""

        fun doSearch(query: String) {
            if (query.isBlank()) return
            q = query.trim()
            info.text = "搜索中…"
            Thread {
                val found = ArrayList<Hit>()
                val ql = q.lowercase()
                outer@ for (ch in 0 until c.count) {
                    val pr = try {
                        c.paragraphs(ch)
                    } catch (e: Exception) {
                        emptyList()
                    }
                    for ((pi, p) in pr.withIndex()) {
                        val lp = p.lowercase()
                        var from = 0
                        while (true) {
                            val i = lp.indexOf(ql, from)
                            if (i < 0) break
                            val a = maxOf(0, i - 18)
                            val e = minOf(p.length, i + ql.length + 32)
                            val pre = if (a > 0) "…" else ""
                            val post = if (e < p.length) "…" else ""
                            found.add(Hit(ch, pi, i, pre + p.substring(a, e).replace('\n', ' ') + post, pre.length + i - a))
                            from = i + ql.length
                            if (found.size >= 800) break@outer
                        }
                    }
                }
                runOnUiThread {
                    results = found
                    info.text = if (found.isEmpty()) "没有找到" else "共 " + found.size + " 处" + (if (found.size >= 800) "(仅显示前 800 处)" else "")
                    val items = found.map { h ->
                        val title = c.titles.getOrNull(h.chapter) ?: ""
                        val t = h.snippet + "\n" + title
                        val sp = SpannableString(t)
                        sp.setSpan(BackgroundColorSpan(orange), h.keyAt, h.keyAt + q.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sp.setSpan(ForegroundColorSpan(0xFF000000.toInt()), h.keyAt, h.keyAt + q.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        val ts = h.snippet.length + 1
                        sp.setSpan(ForegroundColorSpan(0xFF888888.toInt()), ts, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sp.setSpan(RelativeSizeSpan(0.8f), ts, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sp as CharSequence
                    }
                    lv.adapter = SheetAdapter(items, -1, th.fg, this)
                }
            }.start()
        }
        et.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                doSearch(et.text.toString())
                true
            } else {
                false
            }
        }
        lv.setOnItemClickListener { _, _, pos, _ ->
            if (pos in results.indices) {
                hits = results
                searchQuery = q
                dlg.dismiss()
                gotoHit(pos)
            }
        }
        dlg.setContentView(root)
        dlg.show()
        et.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        if (this::book.isInitialized) Tracker.readStart(book.id)
        if (this::book.isInitialized && ps.isNotEmpty()) {
            applyAnnotations()
            markCurrent()
        }
    }

    override fun onPause() {
        super.onPause()
        if (autoRun) pauseAuto()
        Tracker.readStop()
        SpeakCfg.commit(this)
        if (!this::book.isInitialized) return
        book.lastRead = System.currentTimeMillis()
        val s = svc
        if (s != null && attached && !s.playing && ps.isNotEmpty()) {
            val (first, last) = firstLastPara()
            if (s.para !in first..last) s.rememberPosition(first)
        }
        Store.save()
    }

    override fun onDestroy() {
    if (this::book.isInitialized) SpeakCfg.leave(this, book.id)
    if (svc?.listener === this) svc?.listener = null
    yomi?.destroy()
    yomi = null
        if (bound) {
            try {
                unbindService(conn)
            } catch (e: Exception) {
            }
        }
        if (!attached) content?.close()
        super.onDestroy()
    }
}

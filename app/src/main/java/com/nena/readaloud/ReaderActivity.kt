package com.nena.readaloud

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Typeface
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
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.CheckBox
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
import kotlin.math.cos
import kotlin.math.sin

class ReaderActivity : AppCompatActivity(), SpeakService.Listener {
    private lateinit var book: Book
    private var content: BookContent? = null
    private var svc: SpeakService? = null
    private var attached = false
    private var bound = false
    private var jumpCh = -1
    private var jumpPara = -1
    private var pendingPlain = -1
    private var menuShown = false
    private var started = false
    private var lastPlaying = false
    private var selActive = false
    private var selEnd = 0L
    private var swallow = false
    private var selBar: View? = null
    private var selSpan: BackgroundColorSpan? = null

    private lateinit var scroll: SwipeScrollView
    private lateinit var txt: TextView
    private lateinit var rootView: View
    private lateinit var topBar: LinearLayout
    private lateinit var menuPanel: LinearLayout
    private lateinit var seekCh: SeekBar
    private lateinit var tvChInfo: TextView
    private lateinit var bPlay: ImageView
    private lateinit var tvRate: TextView

    private var spannable: Spannable? = null
    private var ps = IntArray(0)
    private var ds = IntArray(0)
    private var curSpan: BackgroundColorSpan? = null
    private val annSpans = ArrayList<Any>()
    private val rates = floatArrayOf(1.0f, 1.2f, 1.5f, 1.8f, 2.0f, 0.8f)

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

    private fun buildText() {
        val pr = paras()
        val ind = indentStr()
        val b = SpannableStringBuilder()
        ps = IntArray(pr.size)
        ds = IntArray(pr.size)
        var plain = 0
        for ((i, p) in pr.withIndex()) {
            ps[i] = plain
            b.append(ind)
            ds[i] = b.length
            b.append(p)
            b.append('\n')
            val gs = b.length
            b.append('\n')
            b.setSpan(RelativeSizeSpan(0.45f), gs, gs + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            plain += p.length + 1
        }
        txt.setText(b, TextView.BufferType.SPANNABLE)
        spannable = txt.text as? Spannable
        curSpan = null
        annSpans.clear()
        applyAnnotations()
        markCurrent()
    }

    private fun applyAnnotations() {
        val sp = spannable ?: return
        for (o in annSpans) sp.removeSpan(o)
        annSpans.clear()
        val s = svc ?: return
        if (ps.isEmpty()) return
        for (m in Store.bookmarks) {
            if (m.bookId != book.id || m.chapter != s.chapter || m.start < 0 || m.end <= m.start) continue
            val a = dispOf(m.start)
            val b = dispOf(m.end)
            if (b <= a) continue
            val col = (BM.colors[m.color.coerceIn(0, BM.colors.size - 1)] and 0x00FFFFFF) or 0x66000000
            val span = BackgroundColorSpan(col)
            sp.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            annSpans.add(span)
        }
    }

    private fun markCurrent() {
        val sp = spannable ?: return
        curSpan?.let { sp.removeSpan(it) }
        curSpan = null
        val s = svc ?: return
        if (!started) return
        val p = s.para
        if (p !in ps.indices) return
        val rs = Sent.ranges(s.paras[p])
        val r = rs.getOrNull(s.sent.coerceIn(0, rs.size - 1)) ?: return
        if (r.isEmpty()) return
        val span = BackgroundColorSpan(Themes.cur().hl)
        sp.setSpan(span, ds[p] + r.first, ds[p] + r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        curSpan = span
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
            scroll.smoothScrollTo(0, (y - scroll.height / 4).coerceAtLeast(0))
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
            menu.add(0, 4, 3, "划线")
            menu.add(0, 5, 4, "朗读")
            selActive = true
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val a = minOf(txt.selectionStart, txt.selectionEnd)
            val b = maxOf(txt.selectionStart, txt.selectionEnd)
            if (a >= 0 && b > a) doAction(item.itemId, plainOfDisp(a), plainOfDisp(b))
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            selActive = false
            selEnd = android.os.SystemClock.uptimeMillis()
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

    private fun doAction(id: Int, pa: Int, pb: Int) {
        when (id) {
            1 -> addMark(pa, pb, 0, "")
            2 -> {
                val et = EditText(this)
                et.hint = "写下你的想法…"
                AlertDialog.Builder(this).setTitle("想法").setView(et)
                    .setPositiveButton("保存") { _, _ -> addMark(pa, pb, 1, et.text.toString().trim()) }
                    .setNegativeButton("取消", null).show()
            }
            3 -> {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("text", plainText(pa, pb)))
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
            }
            4 -> AlertDialog.Builder(this).setTitle("划线颜色").setItems(BM.names) { _, w -> addMark(pa, pb, w, "") }.show()
            5 -> readFrom(pa)
        }
    }

    private fun readFrom(pa: Int) {
        val pr = paras()
        if (pr.isEmpty()) return
        val p = paraOfPlain(pa)
        svc?.seek(p, Sent.indexAt(pr[p], pa - ps[p]))
        started = true
        showMenu(false)
        if (!playingNow()) onPlay()
    }

    private fun addMark(pa: Int, pb: Int, color: Int, memo: String) {
        val s = svc ?: return
        val snippet = plainText(pa, pb).replace('\n', ' ').take(40)
        Store.bookmarks.add(
            Bookmark(
                UUID.randomUUID().toString(), book.id, s.chapter, paraOfPlain(pa), snippet,
                System.currentTimeMillis(), color, memo, pa, pb
            )
        )
        Store.save()
        applyAnnotations()
        Toast.makeText(this, if (memo.isEmpty()) "已添加" else "已保存想法", Toast.LENGTH_SHORT).show()
    }

    private fun jumpMark(m: Bookmark) {
        pendingPlain = m.start
        svc?.jump(m.chapter, m.para)
    }

    private fun updateSelectable() {
        txt.setTextIsSelectable(!playingNow())
        txt.customSelectionActionModeCallback = selCb
        txt.customInsertionActionModeCallback = null
    }

    // ---------- sentence bar ----------
    private fun sentenceAt(x: Float, y: Float) {
        val pr = paras()
        if (pr.isEmpty() || ps.isEmpty()) return
        val d = try {
            txt.getOffsetForPosition(x, y)
        } catch (e: Exception) {
            return
        }
        val pl = plainOfDisp(d)
        val p = paraOfPlain(pl)
        val rs = Sent.ranges(pr[p])
        if (rs.isEmpty()) return
        val r = rs[Sent.indexAt(pr[p], pl - ps[p]).coerceIn(0, rs.size - 1)]
        showSelBar(ps[p] + r.first, ps[p] + r.last + 1)
    }

    private fun showSelBar(pa: Int, pb: Int) {
        dismissSelBar()
        val sp = spannable ?: return
        val a = dispOf(pa)
        val b = dispOf(pb)
        if (b <= a) return
        val span = BackgroundColorSpan((Themes.cur().hl and 0x00FFFFFF) or 0xCC000000.toInt())
        sp.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        selSpan = span
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.background = Pal.round(0xF2262626.toInt(), dp(14).toFloat())
        bar.setPadding(dp(6), dp(6), dp(6), dp(6))
        bar.elevation = dp(6).toFloat()
        val acts = listOf(
            Triple("划线", R.drawable.ic_underline, 4), Triple("想法", R.drawable.ic_pen, 2),
            Triple("书签", R.drawable.ic_bookmark, 1), Triple("复制", R.drawable.ic_copy, 3),
            Triple("朗读", R.drawable.ic_speak, 5)
        )
        for ((label, res, id) in acts) {
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = android.view.Gravity.CENTER
            col.setPadding(dp(12), dp(8), dp(12), dp(6))
            col.addView(icon(res, 0xFFFFFFFF.toInt(), 20), LinearLayout.LayoutParams(dp(20), dp(20)))
            val t = TextView(this)
            t.text = label
            t.textSize = 11f
            t.setTextColor(0xFFFFFFFF.toInt())
            t.gravity = android.view.Gravity.CENTER
            t.setPadding(0, dp(3), 0, 0)
            col.addView(t)
            col.setOnClickListener {
                dismissSelBar()
                doAction(id, pa, pb)
            }
            bar.addView(col)
        }
        val host = rootView as FrameLayout
        bar.visibility = View.INVISIBLE
        host.addView(bar, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.START))
        selBar = bar
        bar.post {
            val l = txt.layout ?: return@post
            val top = l.getLineTop(l.getLineForOffset(a)) + txt.paddingTop - scroll.scrollY
            val bottom = l.getLineBottom(l.getLineForOffset(b)) + txt.paddingTop - scroll.scrollY
            val cx = l.getPrimaryHorizontal(a) + txt.paddingLeft
            var yy = top - bar.height - dp(10)
            if (yy < dp(64)) yy = bottom + dp(10)
            bar.x = (cx - bar.width / 2f).coerceIn(dp(8).toFloat(), (host.width - bar.width - dp(8)).toFloat())
            bar.y = yy.toFloat().coerceIn(dp(64).toFloat(), (host.height - bar.height - dp(24)).toFloat())
            bar.visibility = View.VISIBLE
        }
    }

    private fun dismissSelBar() {
        selBar?.let { (rootView as FrameLayout).removeView(it) }
        selBar = null
        selSpan?.let { spannable?.removeSpan(it) }
        selSpan = null
    }

    // ---------- gestures ----------
    private fun onTap() {
        if (selBar != null) {
            dismissSelBar()
            return
        }
        if (selActive || android.os.SystemClock.uptimeMillis() - selEnd < 500) return
        showMenu(!menuShown)
    }

    private fun showMenu(show: Boolean) {
        menuShown = show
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
        findViewById<TextView>(R.id.tvTitle).text = book.title
        findViewById<View>(R.id.bBack).setOnClickListener { finish() }
        findViewById<View>(R.id.bSearch).setOnClickListener { showSearch() }
        findViewById<View>(R.id.bMark).setOnClickListener { showSheet(2) }
        findViewById<View>(R.id.tvPrevCh).setOnClickListener { svc?.let { it.gotoChapter(it.chapter - 1) } }
        findViewById<View>(R.id.tvNextCh).setOnClickListener { svc?.let { it.gotoChapter(it.chapter + 1) } }
        findViewById<View>(R.id.bToc).setOnClickListener { showSheet(0) }
        findViewById<View>(R.id.bBright).setOnClickListener { showBrightness() }
        findViewById<View>(R.id.bNight).setOnClickListener { toggleNight() }
        findViewById<View>(R.id.bSettings).setOnClickListener { openSettings() }
        findViewById<View>(R.id.bPrevS).setOnClickListener { svc?.stepSent(-1) }
        findViewById<View>(R.id.bNextS).setOnClickListener { svc?.stepSent(1) }
        findViewById<View>(R.id.tvVoice).setOnClickListener { SettingsUi.listen(this) }
        bPlay.setOnClickListener {
            started = true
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
                if (sb != null) svc?.gotoChapter(sb.progress)
            }
        })
        scroll.blocked = { selActive || selBar != null }
        scroll.onSwipe = { dir ->
            svc?.let {
                val target = it.chapter + dir
                val cnt = it.content?.count ?: 0
                if (target in 0 until cnt) {
                    it.gotoChapter(target)
                    Toast.makeText(this, "第" + (target + 1) + "章", Toast.LENGTH_SHORT).show()
                }
            }
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> if (selBar != null) dismissSelBar() }
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onTap()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                swallow = true
                sentenceAt(e.x, e.y)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (playingNow()) sentenceAt(e.x, e.y)
            }
        })
        txt.setOnTouchListener { _, e ->
            gd.onTouchEvent(e)
            if (swallow) {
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
                if (selBar != null) {
                    dismissSelBar()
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
        return "第" + (p + 1) + "章 / 共" + c.count + "章  " + t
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
        dismissSelBar()
        buildText()
        if (pendingPlain >= 0) {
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
        if (playing) started = true
        if (playing != lastPlaying) {
            lastPlaying = playing
            updateSelectable()
            if (playing) dismissSelBar()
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
        txt.typeface = Fonts.typeface(this)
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
        SettingsUi.show(this, { rebuildKeepPos() }, { pickFont.launch(arrayOf("*/*")) })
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
        box.setPadding(dp(20), dp(12), dp(20), dp(8))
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
        AlertDialog.Builder(this).setTitle("亮度").setView(box).setPositiveButton("完成", null).show()
    }

    private inner class SheetAdapter(val items: List<CharSequence>, val boldIdx: Int, val fg: Int) : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(p: Int): Any = items[p]
        override fun getItemId(p: Int): Long = p.toLong()
        override fun getView(p: Int, v: View?, parent: ViewGroup?): View {
            val tv = (v as? TextView) ?: TextView(this@ReaderActivity)
            tv.setPadding(dp(8), dp(14), dp(8), dp(14))
            tv.textSize = 15f
            tv.setTextColor(fg)
            tv.maxLines = 3
            tv.ellipsize = android.text.TextUtils.TruncateAt.END
            tv.setTypeface(null, if (p == boldIdx) Typeface.BOLD else Typeface.NORMAL)
            tv.text = items[p]
            return tv
        }
    }

    private fun showSheet(startTab: Int) {
        val s = svc ?: return
        val c = s.content ?: return
        val th = Themes.cur()
        val dlg = BottomSheetDialog(this)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(th.bg)
        root.setPadding(dp(16), dp(14), dp(16), 0)
        val title = TextView(this)
        title.text = book.title
        title.textSize = 17f
        title.setTextColor(th.fg)
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        root.addView(title)
        val tabs = TabLayout(this)
        tabs.setBackgroundColor(th.bg)
        tabs.setTabTextColors(0xFF888888.toInt(), th.fg)
        tabs.setSelectedTabIndicatorColor(0xFFE53935.toInt())
        for (n in listOf("目录", "笔记", "书签")) tabs.addTab(tabs.newTab().setText(n))
        root.addView(tabs)
        val info = TextView(this)
        info.setTextColor(0xFF888888.toInt())
        info.textSize = 13f
        info.setPadding(dp(4), dp(10), dp(4), dp(6))
        root.addView(info)
        val lv = android.widget.ListView(this)
        lv.isFastScrollEnabled = true
        lv.divider = null
        lv.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.6f).toInt())
        root.addView(lv)
        var desc = false

        fun marks(memoOnly: Boolean): List<Bookmark> =
            Store.bookmarks.filter { it.bookId == book.id && (!memoOnly || it.memo.isNotEmpty()) }
                .sortedBy { it.chapter * 100000L + it.para }

        fun label(m: Bookmark): CharSequence {
            val t = (c.titles.getOrNull(m.chapter) ?: "") + " · " + (if (m.memo.isNotEmpty()) m.memo else m.note)
            val sp = SpannableString("● $t")
            sp.setSpan(
                ForegroundColorSpan(BM.colors[m.color.coerceIn(0, BM.colors.size - 1)]), 0, 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            return sp
        }

        fun fill(tab: Int) {
            if (tab == 0) {
                info.text = "共" + c.count + "章 · " + (if (desc) "倒序(点击切换)" else "正序(点击切换)")
                info.setOnClickListener {
                    desc = !desc
                    fill(0)
                }
                val order = if (desc) (c.count - 1 downTo 0).toList() else (0 until c.count).toList()
                val items = order.map { c.titles[it] }
                lv.adapter = SheetAdapter(items, order.indexOf(s.chapter), th.fg)
                lv.setOnItemClickListener { _, _, pos, _ ->
                    s.gotoChapter(order[pos])
                    dlg.dismiss()
                }
                lv.onItemLongClickListener = null
                lv.setSelection(maxOf(0, order.indexOf(s.chapter) - 3))
            } else {
                val ms = marks(tab == 1)
                info.text = if (ms.isEmpty()) (if (tab == 1) "还没有笔记(菜单里「加笔记」)" else "还没有书签") else "共" + ms.size + "条 · 长按可编辑"
                info.setOnClickListener(null)
                lv.adapter = SheetAdapter(ms.map { label(it) }, -1, th.fg)
                lv.setOnItemClickListener { _, _, pos, _ ->
                    jumpMark(ms[pos])
                    dlg.dismiss()
                }
                lv.setOnItemLongClickListener { _, _, pos, _ ->
                    val m = ms[pos]
                    AlertDialog.Builder(this).setItems(arrayOf("改颜色", "写 / 改备注", "删除")) { _, w ->
                        when (w) {
                            0 -> AlertDialog.Builder(this).setItems(BM.names) { _, k ->
                                m.color = k
                                Store.save()
                                fill(tab)
                            }.show()
                            1 -> {
                                val et = EditText(this)
                                et.setText(m.memo)
                                AlertDialog.Builder(this).setTitle("备注").setView(et)
                                    .setPositiveButton("保存") { _, _ ->
                                        m.memo = et.text.toString().trim()
                                        Store.save()
                                        fill(tab)
                                    }.setNegativeButton("取消", null).show()
                            }
                            else -> {
                                Store.bookmarks.removeAll { it.id == m.id }
                                Store.save()
                                fill(tab)
                            }
                        }
                    }.show()
                    true
                }
            }
        }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                fill(t.position)
            }

            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        tabs.getTabAt(startTab)?.select()
        fill(startTab)
        dlg.setContentView(root)
        dlg.show()
    }

    private fun showSearch() {
        val c = svc?.content ?: return
        val et = EditText(this)
        et.hint = "输入关键词"
        et.setSingleLine()
        AlertDialog.Builder(this).setTitle("全文搜索").setView(et)
            .setPositiveButton("搜索") { _, _ ->
                val q = et.text.toString().trim()
                if (q.isNotEmpty()) doSearch(c, q)
            }.setNegativeButton("取消", null).show()
    }

    private fun doSearch(c: BookContent, q: String) {
        Toast.makeText(this, "搜索中…", Toast.LENGTH_SHORT).show()
        Thread {
            val hits = ArrayList<Triple<Int, Int, String>>()
            try {
                outer@ for (i in 0 until c.count) {
                    val ps = c.paragraphs(i)
                    for ((j, p) in ps.withIndex()) {
                        val k = p.indexOf(q, ignoreCase = true)
                        if (k >= 0) {
                            hits.add(Triple(i, j, p.substring(maxOf(0, k - 12), minOf(p.length, k + q.length + 30))))
                            if (hits.size >= 100) break@outer
                        }
                    }
                }
            } catch (e: Exception) {
            }
            runOnUiThread {
                if (hits.isEmpty()) {
                    Toast.makeText(this, "没有找到", Toast.LENGTH_SHORT).show()
                } else {
                    val labels = Array(hits.size) { (c.titles.getOrNull(hits[it].first) ?: "") + " · " + hits[it].third }
                    AlertDialog.Builder(this).setTitle("找到 ${hits.size} 处").setItems(labels) { _, w ->
                        svc?.jump(hits[w].first, hits[w].second)
                    }.setNegativeButton("关闭", null).show()
                }
            }
        }.start()
    }

    override fun onPause() {
        super.onPause()
        book.lastRead = System.currentTimeMillis()
        val s = svc
        if (s != null && attached && !s.playing && ps.isNotEmpty()) {
            val (first, last) = firstLastPara()
            if (s.para !in first..last) s.rememberPosition(first)
        }
        Store.save()
    }

    override fun onDestroy() {
        if (svc?.listener === this) svc?.listener = null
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

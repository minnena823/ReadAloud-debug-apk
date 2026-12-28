package com.nena.readaloud

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.tabs.TabLayout
import java.util.UUID

class ReaderActivity : AppCompatActivity(), SpeakService.Listener {
    private lateinit var book: Book
    private var content: BookContent? = null
    private var svc: SpeakService? = null
    private var attached = false
    private var bound = false
    private var jumpCh = -1
    private var jumpPara = -1
    private var lastScrolled = -1
    private var menuShown = false
    private var pinned = false
    private lateinit var list: RecyclerView
    private lateinit var playBtn: ImageButton
    private lateinit var toolbar: Toolbar
    private lateinit var rootView: View
    private lateinit var topBar: View
    private lateinit var playBar: View
    private lateinit var menuPanel: LinearLayout
    private lateinit var seekCh: SeekBar
    private lateinit var tvChInfo: TextView
    private lateinit var fab: TextView
    private val adapter = ParaAdapter()

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            svc = (binder as SpeakService.LocalBinder).service
            tryAttach()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            svc = null
        }
    }

    class VH(val tv: TextView) : RecyclerView.ViewHolder(tv) {
        var tx = 0f
        var ty = 0f
    }

    private fun indentStr(): String = if (Prefs.indent) "\u3000\u3000" else ""

    inner class ParaAdapter : RecyclerView.Adapter<VH>() {
        var data: List<String> = emptyList()
        var current = -1
        var curSent = 0

        fun submit(d: List<String>, cur: Int, s: Int) {
            data = d
            current = cur
            curSent = s
            notifyDataSetChanged()
        }

        fun markCurrent(c: Int, s: Int) {
            val old = current
            current = c
            curSent = s
            if (old in data.indices) notifyItemChanged(old)
            if (c in data.indices) notifyItemChanged(c)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context)
            tv.layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            tv.setPadding(dp(18), dp(6), dp(18), dp(6))
            val vh = VH(tv)
            tv.setOnTouchListener { _, e ->
                vh.tx = e.x
                vh.ty = e.y
                false
            }
            return vh
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val th = Themes.cur()
            val tv = holder.tv
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Prefs.font.toFloat())
            tv.setTextColor(th.fg)
            tv.setLineSpacing(0f, Prefs.lineSp)
            tv.setBackgroundColor(0)
            val ind = indentStr()
            val raw = data[position]
            if (position == current) {
                val sp = SpannableString(ind + raw)
                val rs = Sent.ranges(raw)
                val r = rs.getOrNull(curSent.coerceIn(0, rs.size - 1))
                if (r != null && !r.isEmpty()) {
                    sp.setSpan(
                        BackgroundColorSpan(th.hl), ind.length + r.first, ind.length + r.last + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                tv.text = sp
            } else {
                tv.text = ind + raw
            }
            tv.setOnClickListener {
                val p = holder.bindingAdapterPosition
                if (p >= 0) {
                    val off = try {
                        tv.getOffsetForPosition(holder.tx, holder.ty) - ind.length
                    } catch (e: Exception) {
                        0
                    }
                    onTextTap(p, off.coerceAtLeast(0))
                }
            }
        }

        override fun getItemCount(): Int = data.size
    }

    private fun onTextTap(p: Int, off: Int) {
        val s = svc
        if (s != null && (s.playing || pinned)) {
            s.seek(p, Sent.indexAt(adapter.data[p], off))
        } else {
            showMenu(!menuShown)
        }
    }

    private fun showMenu(show: Boolean) {
        menuShown = show
        topBar.visibility = if (show) View.VISIBLE else View.GONE
        menuPanel.visibility = if (show) View.VISIBLE else View.GONE
        if (show) updateSeek()
    }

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
        jumpCh = intent.getIntExtra("ch", -1)
        jumpPara = intent.getIntExtra("para", -1)
        rootView = findViewById(R.id.root)
        topBar = findViewById(R.id.topBar)
        playBar = findViewById(R.id.playBar)
        menuPanel = findViewById(R.id.menuPanel)
        seekCh = findViewById(R.id.seekCh)
        tvChInfo = findViewById(R.id.tvChInfo)
        fab = findViewById(R.id.fabListen)
        toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.title = book.title
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        list = findViewById(R.id.paras)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        playBtn = findViewById(R.id.bPlay)
        playBtn.setOnClickListener { onPlay() }
        findViewById<View>(R.id.bPrevCh).setOnClickListener { svc?.let { it.gotoChapter(it.chapter - 1) } }
        findViewById<View>(R.id.bNextCh).setOnClickListener { svc?.let { it.gotoChapter(it.chapter + 1) } }
        findViewById<View>(R.id.bPrevP).setOnClickListener { svc?.stepSent(-1) }
        findViewById<View>(R.id.bNextP).setOnClickListener { svc?.stepSent(1) }
        findViewById<View>(R.id.tvPrevCh).setOnClickListener { svc?.let { it.gotoChapter(it.chapter - 1) } }
        findViewById<View>(R.id.tvNextCh).setOnClickListener { svc?.let { it.gotoChapter(it.chapter + 1) } }
        findViewById<View>(R.id.bToc).setOnClickListener { showSheet(0) }
        findViewById<View>(R.id.bBright).setOnClickListener { showBrightness() }
        findViewById<View>(R.id.bNight).setOnClickListener { toggleNight() }
        findViewById<View>(R.id.bSettings).setOnClickListener { showSettings() }
        fab.setOnClickListener { onFab() }
        fab.setOnLongClickListener {
            pinned = false
            svc?.pause()
            onState()
            true
        }
        seekCh.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) tvChInfo.text = chInfo(p)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                if (sb != null) svc?.gotoChapter(sb.progress)
            }
        })
        applyTheme()
        applyBright()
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
        val c = s.content ?: return
        adapter.submit(s.paras, s.para, s.sent)
        toolbar.subtitle = c.titles.getOrNull(s.chapter) ?: ""
        lastScrolled = s.para
        scrollTo(s.para)
        if (menuShown) updateSeek()
        if (s.paras.isEmpty()) Toast.makeText(this, "本章没有文字内容", Toast.LENGTH_SHORT).show()
    }

    override fun onPosition() {
        val s = svc ?: return
        adapter.markCurrent(s.para, s.sent)
        if (s.para != lastScrolled) {
            lastScrolled = s.para
            scrollTo(s.para)
        }
    }

    override fun onState() {
        val playing = svc?.playing == true
        playBtn.setImageResource(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        playBar.visibility = if (playing || pinned) View.VISIBLE else View.GONE
        fab.text = if (playing) "停" else "听"
    }

    private fun scrollTo(p: Int) {
        if (p < 0) return
        (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(p, dp(60))
    }

    private fun tint(v: View, color: Int) {
        if (v is TextView) v.setTextColor(color)
        if (v is ViewGroup) for (i in 0 until v.childCount) tint(v.getChildAt(i), color)
    }

    private fun applyTheme() {
        val th = Themes.cur()
        rootView.setBackgroundColor(th.bg)
        list.setBackgroundColor(th.bg)
        val night = Prefs.night
        menuPanel.setBackgroundColor(if (night) 0xFF1E1E1E.toInt() else 0xFFF7F7F7.toInt())
        tint(menuPanel, if (night) 0xFFCCCCCC.toInt() else 0xFF333333.toInt())
        findViewById<TextView>(R.id.bNight).text = if (night) "☀\n日间" else "☾\n夜间"
        adapter.notifyDataSetChanged()
    }

    private fun toggleNight() {
        Prefs.night = !Prefs.night
        applyTheme()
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

    private fun ensureStarted() {
        ContextCompat.startForegroundService(
            this, Intent(this, SpeakService::class.java).setAction(SpeakService.A_START)
        )
    }

    private fun onFab() {
        if (!pinned) {
            pinned = true
            onPlay()
        } else if (svc?.playing == true) {
            svc?.pause()
        } else {
            onPlay()
        }
        onState()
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
        ensureStarted()
        s.play()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "目录").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, 2, 1, "加书签").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, 8, 2, "加笔记").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 3, 3, "本书书签").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 4, 4, "全文搜索").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 5, 5, "阅读/朗读设置").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 6, 6, "悬浮窗 开/关").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 7, 7, "收藏 / 取消收藏").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 9, 8, "语音库").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            1 -> showSheet(0)
            2 -> addBookmark(false)
            8 -> addBookmark(true)
            3 -> showSheet(2)
            4 -> showSearch()
            5 -> showSettings()
            6 -> toggleOverlay()
            7 -> {
                book.favorite = !book.favorite
                Store.save()
                Toast.makeText(this, if (book.favorite) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
            }
            9 -> startActivity(Intent(this, VoiceActivity::class.java))
        }
        return true
    }

    private fun addBookmark(withMemo: Boolean) {
        val s = svc ?: return
        val text = s.paras.getOrNull(s.para) ?: ""
        val ch = s.chapter
        val pa = s.para
        AlertDialog.Builder(this).setTitle("选择颜色").setItems(BM.names) { _, w ->
            fun save(memo: String) {
                Store.bookmarks.add(
                    Bookmark(UUID.randomUUID().toString(), book.id, ch, pa, text.take(30), System.currentTimeMillis(), w, memo)
                )
                Store.save()
                Toast.makeText(this, if (memo.isEmpty()) "已添加书签" else "已添加笔记", Toast.LENGTH_SHORT).show()
            }
            if (withMemo) {
                val et = EditText(this)
                et.hint = "写点什么…"
                AlertDialog.Builder(this).setTitle("笔记").setView(et)
                    .setPositiveButton("保存") { _, _ -> save(et.text.toString().trim()) }
                    .setNegativeButton("取消", null).show()
            } else {
                save("")
            }
        }.setNegativeButton("取消", null).show()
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
                    s.jump(ms[pos].chapter, ms[pos].para)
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

    private fun toggleOverlay() {
        val s = svc ?: return
        if (s.overlayShown) {
            Prefs.overlay = false
            s.setOverlay(false)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先允许「显示在其他应用上层」,再回来点一次", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        ensureStarted()
        Prefs.overlay = true
        s.setOverlay(true)
    }

    private fun showSettings() {
        val s = svc
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(8))

        fun lab(t: String): TextView {
            val v = TextView(this)
            v.text = t
            v.setPadding(0, dp(14), 0, 0)
            box.addView(v)
            return v
        }

        fun bar(max: Int, prog: Int, change: (Int) -> Unit, done: () -> Unit) {
            val sb = SeekBar(this)
            sb.max = max
            sb.progress = prog
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(x: SeekBar?, p: Int, fromUser: Boolean) {
                    change(p)
                }

                override fun onStartTrackingTouch(x: SeekBar?) {}
                override fun onStopTrackingTouch(x: SeekBar?) {
                    done()
                }
            })
            box.addView(sb)
        }

        val fl = lab("字体大小:${Prefs.font}sp")
        bar(36, Prefs.font - 12, { p ->
            Prefs.font = p + 12
            fl.text = "字体大小:${p + 12}sp"
            adapter.notifyDataSetChanged()
        }, {})

        val ll = lab("行距:" + String.format("%.2f", Prefs.lineSp))
        bar(15, Math.round((Prefs.lineSp - 1.0f) / 0.1f), { p ->
            Prefs.lineSp = 1.0f + p * 0.1f
            ll.text = "行距:" + String.format("%.2f", Prefs.lineSp)
            adapter.notifyDataSetChanged()
        }, {})

        val cb = CheckBox(this)
        cb.text = "段首缩进两格"
        cb.isChecked = Prefs.indent
        cb.setOnCheckedChangeListener { _, on ->
            Prefs.indent = on
            adapter.notifyDataSetChanged()
        }
        box.addView(cb)

        lab("阅读背景")
        val sp2 = Spinner(this)
        sp2.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Themes.names)
        sp2.setSelection(if (Prefs.night) 2 else Prefs.theme.coerceIn(0, 1))
        sp2.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val cur = if (Prefs.night) 2 else Prefs.theme.coerceIn(0, 1)
                if (pos != cur) {
                    Prefs.night = pos == 2
                    if (pos < 2) Prefs.theme = pos
                    applyTheme()
                }
            }

            override fun onNothingSelected(a: AdapterView<*>?) {}
        }
        box.addView(sp2)

        val rl = lab("语速:" + String.format("%.1f", Prefs.rate) + "x")
        bar(25, Math.round((Prefs.rate - 0.5f) * 10), { p ->
            Prefs.rate = 0.5f + p / 10f
            rl.text = "语速:" + String.format("%.1f", Prefs.rate) + "x"
        }, { s?.applyParams() })

        val pl = lab("语调(仅系统语音):" + String.format("%.2f", Prefs.pitch))
        bar(30, Math.round((Prefs.pitch - 0.5f) / 0.05f), { p ->
            Prefs.pitch = 0.5f + p * 0.05f
            pl.text = "语调(仅系统语音):" + String.format("%.2f", Prefs.pitch)
        }, { s?.applyParams() })

        lab("朗读语言")
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Prefs.LANGS)
        sp.setSelection(Prefs.lang)
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos != Prefs.lang) {
                    Prefs.lang = pos
                    s?.applyLanguage()
                    s?.applyParams()
                }
            }

            override fun onNothingSelected(a: AdapterView<*>?) {}
        }
        box.addView(sp)

        lab("朗读引擎:" + (s?.engineName ?: ""))
        val vb = Button(this)
        vb.text = "语音库(离线音源下载与选择)"
        vb.setOnClickListener { startActivity(Intent(this, VoiceActivity::class.java)) }
        box.addView(vb)
        val btn = Button(this)
        btn.text = "打开系统「文字转语音」设置"
        btn.setOnClickListener {
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
        box.addView(btn)

        val sv = ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this).setTitle("阅读/朗读设置").setView(sv).setPositiveButton("完成", null).show()
    }

    override fun onPause() {
        super.onPause()
        val s = svc
        if (s != null && attached && !s.playing) {
            val lm = list.layoutManager as LinearLayoutManager
            val first = lm.findFirstVisibleItemPosition()
            val last = lm.findLastVisibleItemPosition()
            if (first >= 0 && s.para !in first..last) s.rememberPosition(first)
        }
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

package com.nena.readaloud

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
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
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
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
import java.util.UUID

class ReaderActivity : AppCompatActivity(), SpeakService.Listener {
    private lateinit var book: Book
    private var content: BookContent? = null
    private var svc: SpeakService? = null
    private var attached = false
    private var bound = false
    private var jumpCh = -1
    private var lastScrolled = -1
    private var jumpPara = -1
    private lateinit var list: RecyclerView
    private lateinit var playBtn: ImageButton
    private lateinit var toolbar: Toolbar
    private lateinit var rootView: View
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
            if (c in data.indices && c != old) notifyItemChanged(c)
            if (c == old && c in data.indices) notifyItemChanged(c)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context)
            tv.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            tv.setPadding(dp(16), dp(8), dp(16), dp(8))
            tv.setLineSpacing(0f, 1.35f)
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
            tv.setBackgroundColor(0)
            val txt = data[position]
            if (position == current) {
                val sp = SpannableString(txt)
                val rs = Sent.ranges(txt)
                val r = rs.getOrNull(curSent.coerceIn(0, rs.size - 1))
                if (r != null && !r.isEmpty()) {
                    sp.setSpan(BackgroundColorSpan(th.hl), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                tv.text = sp
            } else {
                tv.text = txt
            }
            tv.setOnClickListener {
                val p = holder.bindingAdapterPosition
                if (p >= 0) {
                    val off = try {
                        tv.getOffsetForPosition(holder.tx, holder.ty)
                    } catch (e: Exception) {
                        0
                    }
                    svc?.seek(p, Sent.indexAt(data[p], off))
                }
            }
        }

        override fun getItemCount(): Int = data.size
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
        applyTheme()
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

    override fun onChapter() {
        val s = svc ?: return
        val c = s.content ?: return
        adapter.submit(s.paras, s.para, s.sent)
        toolbar.subtitle = c.titles.getOrNull(s.chapter) ?: ""
        lastScrolled = s.para
        scrollTo(s.para)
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
        playBtn.setImageResource(
            if (svc?.playing == true) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    private fun scrollTo(p: Int) {
        if (p < 0) return
        (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(p, dp(60))
    }

    private fun applyTheme() {
        val th = Themes.cur()
        rootView.setBackgroundColor(th.bg)
        list.setBackgroundColor(th.bg)
        adapter.notifyDataSetChanged()
    }

    private fun ensureStarted() {
        ContextCompat.startForegroundService(
            this, Intent(this, SpeakService::class.java).setAction(SpeakService.A_START)
        )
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
        menu.add(0, 3, 2, "书签列表").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 4, 3, "全文搜索").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 5, 4, "阅读/朗读设置").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 6, 5, "悬浮窗 开/关").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 7, 6, "收藏 / 取消收藏").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            1 -> showToc()
            2 -> addBookmark()
            3 -> showBookmarks()
            4 -> showSearch()
            5 -> showSettings()
            6 -> toggleOverlay()
            7 -> {
                book.favorite = !book.favorite
                Store.save()
                Toast.makeText(this, if (book.favorite) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
            }
        }
        return true
    }

    private fun showToc() {
        val s = svc ?: return
        val c = s.content ?: return
        val items = Array(c.count) { "${it + 1}. ${c.titles[it]}" }
        AlertDialog.Builder(this).setTitle("目录(共 ${c.count} 章)")
            .setSingleChoiceItems(items, s.chapter) { d, which ->
                s.gotoChapter(which)
                d.dismiss()
            }.setNegativeButton("关闭", null).show()
    }

    private fun addBookmark() {
        val s = svc ?: return
        val text = s.paras.getOrNull(s.para) ?: ""
        val ch = s.chapter
        val pa = s.para
        AlertDialog.Builder(this).setTitle("选择书签颜色").setItems(BM.names) { _, w ->
            Store.bookmarks.add(
                Bookmark(UUID.randomUUID().toString(), book.id, ch, pa, text.take(30), System.currentTimeMillis(), w)
            )
            Store.save()
            Toast.makeText(this, "已添加书签", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("取消", null).show()
    }

    private fun showBookmarks() {
        val s = svc ?: return
        val c = s.content ?: return
        val items = ArrayList(Store.bookmarks.filter { it.bookId == book.id }.sortedBy { it.chapter * 100000L + it.para })
        val labels = ArrayList<CharSequence>()
        fun fill() {
            labels.clear()
            for (m in items) {
                val sp = SpannableString("● " + (c.titles.getOrNull(m.chapter) ?: "") + " · " + m.note)
                sp.setSpan(
                    ForegroundColorSpan(BM.colors[m.color.coerceIn(0, BM.colors.size - 1)]),
                    0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                labels.add(sp)
            }
        }
        fill()
        val lv = ListView(this)
        val ad = ArrayAdapter<CharSequence>(this, android.R.layout.simple_list_item_1, labels)
        lv.adapter = ad
        val dlg = AlertDialog.Builder(this).setTitle("本书书签(点击跳转,长按删除)").setView(lv)
            .setNegativeButton("关闭", null).create()
        lv.setOnItemClickListener { _, _, pos, _ ->
            s.jump(items[pos].chapter, items[pos].para)
            dlg.dismiss()
        }
        lv.setOnItemLongClickListener { _, _, pos, _ ->
            val id = items[pos].id
            Store.bookmarks.removeAll { it.id == id }
            Store.save()
            items.removeAt(pos)
            fill()
            ad.notifyDataSetChanged()
            true
        }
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
            s.setOverlay(false)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先允许「显示在其他应用上层」,再回来点一次", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        ensureStarted()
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

        val rl = lab("语速:" + String.format("%.1f", Prefs.rate) + "x")
        bar(25, Math.round((Prefs.rate - 0.5f) * 10), { p ->
            Prefs.rate = 0.5f + p / 10f
            rl.text = "语速:" + String.format("%.1f", Prefs.rate) + "x"
        }, { s?.applyParams() })

        val pl = lab("语调:" + String.format("%.2f", Prefs.pitch))
        bar(30, Math.round((Prefs.pitch - 0.5f) / 0.05f), { p ->
            Prefs.pitch = 0.5f + p * 0.05f
            pl.text = "语调:" + String.format("%.2f", Prefs.pitch)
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

        lab("阅读背景")
        val sp2 = Spinner(this)
        sp2.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Themes.names)
        sp2.setSelection(Prefs.theme)
        sp2.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos != Prefs.theme) {
                    Prefs.theme = pos
                    applyTheme()
                }
            }

            override fun onNothingSelected(a: AdapterView<*>?) {}
        }
        box.addView(sp2)

        lab("朗读引擎:" + (s?.engineName ?: ""))
        val vb = Button(this)
        vb.text = "语音库(离线音源下载与选择)"
        vb.setOnClickListener { startActivity(Intent(this, VoiceActivity::class.java)) }
        box.addView(vb)
        val btn = Button(this)
        btn.text = "打开系统「文字转语音」设置(切换引擎/下载语音包)"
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

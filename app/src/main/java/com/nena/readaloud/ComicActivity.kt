package com.nena.readaloud

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import android.view.WindowManager
import android.graphics.Canvas
import android.graphics.Rect
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.ZipFile
import android.graphics.RectF
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.Button
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.tabs.TabLayout

class ZoomFrame(ctx: Context) : FrameLayout(ctx) {
    var scale = 1f
    var tx = 0f
    var ty = 0f
    var both = false
    var onZoom: ((Float) -> Unit)? = null
    var onSingleTap: ((Float) -> Unit)? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var lx = 0f
    private var ly = 0f
    private var panning = false
    private val sd = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            setZoom(scale * d.scaleFactor, d.focusX, d.focusY)
            return true
        }

        override fun onScaleEnd(d: ScaleGestureDetector) {
            onZoom?.invoke(scale)
        }
    })
    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onSingleTap?.invoke(e.x)
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1.05f) setZoom(1f, width / 2f, height / 2f) else setZoom(2f, e.x, e.y)
            onZoom?.invoke(scale)
            return true
        }
    })

    fun setZoom(s: Float, fx: Float, fy: Float) {
        val old = scale
        val n = s.coerceIn(1f, 4f)
        tx = fx - (fx - tx) * n / old
        ty = if (both) fy - (fy - ty) * n / old else 0f
        scale = n
        applyLayout()
    }

    fun applyLayout() {
        val c = getChildAt(0) ?: return
        val w = width
        val h = height
        if (w == 0 || h == 0) return
        val lp = c.layoutParams
        val nw = (w * scale).toInt()
        val nh = if (both) (h * scale).toInt() else h
        if (lp.width != nw || lp.height != nh) {
            lp.width = nw
            lp.height = nh
            c.layoutParams = lp
        }
        tx = tx.coerceIn(-(w * (scale - 1f)), 0f)
        ty = if (both) ty.coerceIn(-(h * (scale - 1f)), 0f) else 0f
        c.translationX = tx
        c.translationY = ty
    }

    fun resetView() {
        scale = 1f
        tx = 0f
        ty = 0f
        val c = getChildAt(0)
        if (c != null) {
            c.translationX = 0f
            c.translationY = 0f
        }
        applyLayout()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (ow != 0 && oh != 0 && (w != ow || h != oh)) resetView() else applyLayout()
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        gd.onTouchEvent(e)
        if (e.pointerCount >= 2) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lx = e.x
                ly = e.y
                panning = false
            }
            MotionEvent.ACTION_MOVE -> if (scale > 1.02f && !panning) {
                val dx = e.x - lx
                val dy = e.y - ly
                if (Math.hypot(dx.toDouble(), dy.toDouble()) > slop && (Math.abs(dx) > Math.abs(dy) || both)) {
                    panning = true
                    lx = e.x
                    ly = e.y
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        sd.onTouchEvent(e)
        gd.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_POINTER_UP) {
            val i = if (e.actionIndex == 0) 1 else 0
            if (i < e.pointerCount) {
                lx = e.getX(i)
                ly = e.getY(i)
            }
        } else if (!sd.isInProgress && e.pointerCount == 1 && scale > 1.02f) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lx = e.x
                    ly = e.y
                }
                MotionEvent.ACTION_MOVE -> {
                    tx += e.x - lx
                    if (both) ty += e.y - ly
                    lx = e.x
                    ly = e.y
                    applyLayout()
                }
            }
        }
        return true
    }
}

class BoxTag(val t: Bookmark, val xm: Int, val ym: Int)

class PageHolder(val root: FrameLayout, val iv: ImageView, val ov: FrameLayout) : RecyclerView.ViewHolder(root)

class ComicActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    private var book: Book? = null
    private var zip: ZipFile? = null
    private val names = ArrayList<String>()
    private lateinit var rv: RecyclerView
    private lateinit var lm: LinearLayoutManager
    private lateinit var zoom: ZoomFrame
    private lateinit var top: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var seek: SeekBar
    private lateinit var pageTv: TextView
    private lateinit var markBtn: ImageView
    private lateinit var fab: ImageView
    private lateinit var fabL: ImageView
    private lateinit var panel: LinearLayout
    private lateinit var showItem: TextView
    private lateinit var editBar: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private val exec = Executors.newFixedThreadPool(2)
    private var mode = 0
    private var showThoughts = true
    private var overlayOn = true
    private var editing = false
    private var spread = false
    private var fit = 2
    private val fitNames = arrayOf("原始大小", "布满整个窗口", "符合窗口大小", "符合窗口高度", "符合窗口宽度")
    private val spreadOn: Boolean get() = spread && mode != 0
    private var screenW = 1080
    private var lastSaved = -1
    private val snapshot = HashMap<String, Triple<String, Int, Int>>()
    private val newIds = HashSet<String>()
    private val cache = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 6).toInt()) {
        override fun sizeOf(k: Int, v: Bitmap): Int = v.byteCount / 1024
    }
    private val modeNames = arrayOf("竖向连续", "左→右翻页", "右→左翻页")

    private fun dp(x: Int): Int = (x * resources.displayMetrics.density + 0.5f).toInt()
    private fun sp() = getSharedPreferences("comic_" + book!!.id, MODE_PRIVATE)
    private fun gsp() = getSharedPreferences("comic", MODE_PRIVATE)

    private fun pageLabel(i: Int): String {
        val n = names.getOrNull(i) ?: return "第" + (i + 1) + "页"
        val base = n.substringBeforeLast('.')
        return if (base.contains('_')) base.substringAfter('_') else "第" + (i + 1) + "页"
    }

    private fun marks(): List<Bookmark> = Store.bookmarks.filter { it.bookId == book!!.id }
    private fun bookmarksOf(): List<Bookmark> = marks().filter { it.color != THOUGHT_COLOR }.sortedBy { it.chapter }
    private fun allThoughts(): List<Bookmark> = marks().filter { it.color == THOUGHT_COLOR }.sortedBy { it.chapter }
    private fun thoughtsOf(p: Int): List<Bookmark> = allThoughts().filter { it.chapter == p }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id")
        val b = Store.books.firstOrNull { it.id == id }
        if (b == null) {
            finish()
            return
        }
        book = b
        screenW = resources.displayMetrics.widthPixels
        try {
            val z = ZipFile(Store.fileOf(b))
            zip = z
            for (e in z.entries()) if (!e.isDirectory && ComicImport.isImageName(e.name)) names.add(e.name)
            names.sort()
        } catch (e: Throwable) {
            Toast.makeText(this, "无法打开:" + (e.message ?: ""), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        for (m in Store.bookmarks) if (m.bookId == b.id && m.memo.isNotEmpty() && m.color != THOUGHT_COLOR) m.color = THOUGHT_COLOR
        val s = sp()
        mode = s.getInt("mode", gsp().getInt("mode", 0))
        showThoughts = s.getBoolean("thoughts", true)
        spread = s.getBoolean("spread", false)
        fit = s.getInt("fit", gsp().getInt("fit", 2)).coerceIn(0, 4)
        requestedOrientation = if (gsp().getBoolean("rotate", false)) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        zoom = ZoomFrame(this)
        rv = RecyclerView(this)
        rv.setItemViewCacheSize(3)
        zoom.addView(rv, FrameLayout.LayoutParams(-1, -1))
        root.addView(zoom, FrameLayout.LayoutParams(-1, -1))
        zoom.onZoom = { z -> sp().edit().putFloat("zoom", z).apply() }
        zoom.onSingleTap = { x -> onTap(x) }

        top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        top.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE6000000.toInt(), 0x00000000))
        top.setPadding(dp(4), dp(30), dp(6), dp(18))
        top.addView(iconBtn(R.drawable.ic_back) { finish() }, LinearLayout.LayoutParams(dp(44), dp(44)))
        val tt = TextView(this)
        tt.text = b.title
        tt.setTextColor(Color.WHITE)
        tt.textSize = 16f
        tt.maxLines = 1
        tt.ellipsize = android.text.TextUtils.TruncateAt.END
        top.addView(tt, LinearLayout.LayoutParams(0, -2, 1f))
        markBtn = iconBtn(R.drawable.ic_bookmark) { addBookmark() }
        top.addView(markBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        top.addView(iconBtn(R.drawable.ic_pen) { thoughtIconClick() }, LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.visibility = View.GONE
        panel.background = GradientDrawable().also {
            it.setColor(0xE61C1C1E.toInt())
            it.cornerRadius = dp(14).toFloat()
        }
        panel.setPadding(dp(4), dp(4), dp(4), dp(4))
        showItem = panelItem("") {
            showThoughts = !showThoughts
            sp().edit().putBoolean("thoughts", showThoughts).apply()
            panel.visibility = View.GONE
            refreshBoxes()
        }
        panel.addView(showItem)
        panel.addView(panelItem("输入想法") {
            panel.visibility = View.GONE
            inputDialog("输入想法", "写下这张图的想法", "", true) { text -> if (text.isNotEmpty()) newThought(text) }
        })
        panel.addView(panelItem("编辑想法") {
            panel.visibility = View.GONE
            enterEdit()
        })
        root.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).also {
            it.topMargin = dp(84)
            it.rightMargin = dp(12)
        })

        bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.gravity = Gravity.CENTER_VERTICAL
        bottom.setBackgroundColor(0xB3000000.toInt())
        bottom.setPadding(dp(6), dp(8), dp(6), dp(16))
        pageTv = TextView(this)
        pageTv.setTextColor(0xCCFFFFFF.toInt())
        pageTv.textSize = 12f
        pageTv.setSingleLine()
        pageTv.ellipsize = android.text.TextUtils.TruncateAt.END
        pageTv.gravity = Gravity.CENTER
        pageTv.textAlignment = View.TEXT_ALIGNMENT_CENTER
        val mid = LinearLayout(this)
        mid.orientation = LinearLayout.VERTICAL
        bottom.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        mid.addView(pageTv, LinearLayout.LayoutParams(-1, -2))
        seek = SeekBar(this)
        seek.max = maxOf(0, names.size - 1)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    pageTv.text = pageLabel(p) + "  " + (p + 1) + " / " + names.size
                    goTo(p)
                }
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        mid.addView(seek, LinearLayout.LayoutParams(-1, -2))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        fab = iconBtn(R.drawable.ic_tune) { settingsSheet() }
        fabL = iconBtn(R.drawable.ic_toc) { tocSheet() }
        bottom.addView(fabL, 0, LinearLayout.LayoutParams(dp(44), dp(44)))
        bottom.addView(fab, LinearLayout.LayoutParams(dp(44), dp(44)))

        editBar = LinearLayout(this)
        editBar.visibility = View.GONE
        editBar.addView(pillBtn("取消", false) { exitEdit(false) })
        editBar.addView(pillBtn("保存", true) { exitEdit(true) }, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = dp(10) })
        root.addView(editBar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).also {
            it.rightMargin = dp(16)
            it.bottomMargin = dp(24)
        })
        setContentView(root)

        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) {
                updatePage()
            }
        })
        val want = if (savedInstanceState != null) savedInstanceState.getInt("pg", -1) else intent.getIntExtra("page", -1)
        val start = (if (want >= 0) want else b.chapter).coerceIn(0, maxOf(0, names.size - 1))
        applyMode(start)
        val z0 = s.getFloat("zoom", gsp().getFloat("defZoom", 1f))
        zoom.post {
            if (savedInstanceState == null && z0 > 1.01f) zoom.setZoom(z0, zoom.width / 2f, zoom.height / 2f)
        }
        refreshPanelText()
        setOverlay(true)
        ui.postDelayed({ if (!editing) setOverlay(false) }, 2500)
    }

    private fun iconBtn(res: Int, click: () -> Unit): ImageView {
        val v = ImageView(this)
        v.setImageResource(res)
        v.setColorFilter(Color.WHITE)
        v.setPadding(dp(10), dp(10), dp(10), dp(10))
        v.setOnClickListener { click() }
        return v
    }

    private fun panelItem(t: String, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = 14f
        v.setTextColor(Color.WHITE)
        v.setPadding(dp(18), dp(11), dp(18), dp(11))
        v.setOnClickListener { click() }
        return v
    }

    private fun pillBtn(t: String, primary: Boolean, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = 14f
        v.gravity = Gravity.CENTER
        v.setTextColor(if (primary) Color.WHITE else 0xFFDDDDDD.toInt())
        v.setPadding(dp(22), dp(10), dp(22), dp(10))
        v.background = GradientDrawable().also {
            it.setColor(if (primary) 0xFF1F7A6D.toInt() else 0xE61C1C1E.toInt())
            it.cornerRadius = dp(20).toFloat()
        }
        v.setOnClickListener { click() }
        return v
    }

    private fun thoughtIconClick() {
        if (spreadOn) {
            panel.visibility = View.GONE
            AlertDialog.Builder(this).setTitle("无法输入想法")
                .setMessage("当前是跨页合并模式,需要先在设置里关闭「跨页合并」,才能输入或编辑想法。")
                .setPositiveButton("知道了", null).show()
            return
        }
        panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun refreshPanelText() {
        showItem.text = if (showThoughts) "关闭想法" else "显示想法"
    }

    private fun onTap(x: Float) {
        if (editing) return
        panel.visibility = View.GONE
        val w = zoom.width.toFloat()
        if (mode != 0 && zoom.scale <= 1.02f && x < w * 0.28f) {
            step(if (mode == 2) 1 else -1)
        } else if (mode != 0 && zoom.scale <= 1.02f && x > w * 0.72f) {
            step(if (mode == 2) -1 else 1)
        } else {
            setOverlay(!overlayOn)
        }
    }

    private fun setOverlay(on: Boolean) {
        overlayOn = on
        val v = if (on && !editing) View.VISIBLE else View.GONE
        top.visibility = v
        bottom.visibility = v
        if (!on) panel.visibility = View.GONE
    }

    private fun currentPos(): Int {
        val p = lm.findFirstVisibleItemPosition()
        return if (p < 0) 0 else p
    }

    private fun currentPage(): Int = if (spreadOn) currentPos() * 2 else currentPos()
    private fun posOfPage(p: Int): Int = if (spreadOn) p / 2 else p

    private fun applyMode(page: Int) {
        rv.onFlingListener = null
        lm = LinearLayoutManager(this, if (mode == 0) RecyclerView.VERTICAL else RecyclerView.HORIZONTAL, mode == 2)
        rv.layoutManager = lm
        if (mode != 0) PagerSnapHelper().attachToRecyclerView(rv)
        zoom.both = mode != 0
        rv.adapter = PageAdapter()
        zoom.applyLayout()
        lm.scrollToPositionWithOffset(posOfPage(page), 0)
        updatePage()
    }

    private fun goTo(p: Int) {
        lm.scrollToPositionWithOffset(posOfPage(p.coerceIn(0, maxOf(0, names.size - 1))), 0)
    }

    private fun step(d: Int) {
        val cnt = rv.adapter?.itemCount ?: names.size
        val n = (currentPos() + d).coerceIn(0, maxOf(0, cnt - 1))
        rv.smoothScrollToPosition(n)
    }

    private fun updatePage() {
        val p = currentPage()
        pageTv.text = (if (spreadOn) "第" + (p + 1) + "-" + minOf(p + 2, names.size) + "页" else pageLabel(p)) + "  " + (p + 1) + " / " + names.size
        if (!seek.isPressed) seek.progress = p
        markBtn.setColorFilter(if (bookmarksOf().any { it.chapter == p }) 0xFFFFC400.toInt() else Color.WHITE)
        val b = book ?: return
        if (p != lastSaved) {
            lastSaved = p
            b.chapter = p
            b.lastRead = System.currentTimeMillis()
        }
    }

    private fun refreshBoxes() {
        refreshPanelText()
        for (i in 0 until rv.childCount) {
            val h = rv.getChildViewHolder(rv.getChildAt(i)) as? PageHolder ?: continue
            val pos = h.adapterPosition
            if (pos >= 0) fillBoxes(h, pos)
        }
    }

    // ---------- 输入框(与标题左右对齐) ----------
    private fun inputDialog(title: String, hint: String, init: String, multi: Boolean, ok: (String) -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(6), dp(24), 0)
        val et = EditText(this)
        et.setText(init)
        et.setSelection(init.length)
        et.hint = hint
        et.textSize = 15f
        et.background = null
        et.setPadding(0, dp(10), 0, dp(8))
        et.gravity = Gravity.BOTTOM or Gravity.START
        if (multi) {
            et.minLines = 1
            et.maxLines = 5
        } else {
            et.setSingleLine()
        }
        box.addView(et, LinearLayout.LayoutParams(-1, -2))
        val line = View(this)
        line.setBackgroundColor(0xFF1F7A6D.toInt())
        box.addView(line, LinearLayout.LayoutParams(-1, dp(2)))
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("确定") { _, _ -> ok(et.text.toString().trim()) }
            .setNegativeButton("取消", null).show()
    }

    // ---------- 书签 ----------
    private fun addBookmark() {
        val p = currentPage()
        inputDialog("书签名称", "书签名称", pageLabel(p), false) { name ->
            val bm = Bookmark(UUID.randomUUID().toString(), book!!.id, p, -1, name.ifEmpty { pageLabel(p) }, System.currentTimeMillis())
            Store.bookmarks.add(bm)
            Store.save()
            updatePage()
            Toast.makeText(this, "已添加书签", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- 想法 ----------
    private fun newThought(text: String) {
        if (spreadOn) {
            Toast.makeText(this, "跨页合并时不能添加想法,请先在设置里关闭", Toast.LENGTH_LONG).show()
            return
        }
        val p = currentPage()
        val v = lm.findViewByPosition(p)
        var fy = 0.5f
        if (mode == 0 && v != null && v.height > 0) fy = ((rv.height / 2f - v.top) / v.height).coerceIn(0.1f, 0.9f)
        val t = Bookmark(UUID.randomUUID().toString(), book!!.id, p, -1, pageLabel(p), System.currentTimeMillis(), THOUGHT_COLOR, text, 500, (fy * 1000).toInt())
        if (!editing) enterEdit(false)
        newIds.add(t.id)
        Store.bookmarks.add(t)
        showThoughts = true
        refreshBoxes()
    }

    private fun enterEdit(refresh: Boolean = true) {
        if (editing) return
        if (spreadOn) {
            Toast.makeText(this, "跨页合并时不能编辑想法,请先在设置里关闭", Toast.LENGTH_LONG).show()
            return
        }
        editing = true
        snapshot.clear()
        newIds.clear()
        for (t in allThoughts()) snapshot[t.id] = Triple(t.memo, t.start, t.end)
        showThoughts = true
        editBar.visibility = View.VISIBLE
        setOverlay(false)
        if (refresh) refreshBoxes()
        Toast.makeText(this, "拖动想法框调整位置,完成后点「保存」", Toast.LENGTH_SHORT).show()
    }

    private fun exitEdit(save: Boolean) {
        if (!editing) return
        if (save) {
            Store.save()
        } else {
            for (t in allThoughts()) {
                val s = snapshot[t.id]
                if (s != null) {
                    t.memo = s.first
                    t.start = s.second
                    t.end = s.third
                }
            }
            Store.bookmarks.removeAll { it.id in newIds }
        }
        editing = false
        newIds.clear()
        editBar.visibility = View.GONE
        showThoughts = sp().getBoolean("thoughts", true) || save
        refreshBoxes()
        setOverlay(true)
    }

    private fun thoughtMenu(t: Bookmark) {
        AlertDialog.Builder(this).setTitle(pageLabel(t.chapter)).setMessage(t.memo)
            .setPositiveButton("修改文字") { _, _ ->
                inputDialog("修改想法", "想法内容", t.memo, true) { text ->
                    if (text.isNotEmpty()) {
                        t.memo = text
                        if (!editing) Store.save()
                        refreshBoxes()
                    }
                }
            }
            .setNeutralButton("删除") { _, _ ->
                Store.bookmarks.removeAll { it.id == t.id }
                if (!editing) Store.save()
                refreshBoxes()
            }
            .setNegativeButton("关闭", null).show()
    }

    private fun placeBoxes(ov: FrameLayout) {
        ov.post {
            val placed = ArrayList<RectF>()
            val gap = dp(4).toFloat()
            for (k in 0 until ov.childCount) {
                val tv = ov.getChildAt(k)
                val tg = tv.tag as? BoxTag ?: continue
                if (tv.width == 0) continue
                val maxX = maxOf(0f, (ov.width - tv.width).toFloat())
                val maxY = maxOf(0f, (ov.height - tv.height).toFloat())
                var x = ((tg.xm / 1000f) * ov.width - tv.width / 2f).coerceIn(0f, maxX)
                var y = ((tg.ym / 1000f) * ov.height - tv.height / 2f).coerceIn(0f, maxY)
                val r = free(x, y, tv.width.toFloat(), tv.height.toFloat(), maxX, maxY, placed, gap)
                x = r.first
                y = r.second
                tv.translationX = x
                tv.translationY = y
                placed.add(RectF(x, y, x + tv.width, y + tv.height))
            }
        }
    }

    private fun free(x0: Float, y0: Float, w: Float, h: Float, maxX: Float, maxY: Float, others: List<RectF>, gap: Float): Pair<Float, Float> {
        fun ok(x: Float, y: Float): Boolean {
            val r = RectF(x - gap, y - gap, x + w + gap, y + h + gap)
            return others.none { RectF.intersects(r, it) }
        }
        if (ok(x0, y0)) return Pair(x0, y0)
        val stepPx = dp(10).toFloat()
        for (i in 1..80) {
            val d = stepPx * i
            val cands = arrayOf(Pair(x0, y0 + d), Pair(x0, y0 - d), Pair(x0 + d, y0), Pair(x0 - d, y0), Pair(x0 + d, y0 + d), Pair(x0 - d, y0 + d), Pair(x0 + d, y0 - d), Pair(x0 - d, y0 - d))
            for (c in cands) {
                val cx = c.first.coerceIn(0f, maxX)
                val cy = c.second.coerceIn(0f, maxY)
                if (ok(cx, cy)) return Pair(cx, cy)
            }
        }
        return Pair(x0, y0)
    }

    private fun fillBoxes(h: PageHolder, pos: Int) {
        h.ov.removeAllViews()
        if (!showThoughts) return
        val pages = if (spreadOn) listOf(pos * 2, pos * 2 + 1) else listOf(pos)
        val list = ArrayList<Pair<Bookmark, Int>>()
        for (pg in pages) for (t in thoughtsOf(pg)) {
            val first = pg % 2 == 0
            val leftHalf = if (mode == 2) !first else first
            val xm = if (!spreadOn) t.start else (if (leftHalf) 0 else 500) + t.start / 2
            list.add(Pair(t, xm))
        }
        for ((t, xm) in list) {
            val tv = TextView(this)
            tv.text = t.memo
            tv.textSize = 12f
            tv.setTextColor(Color.WHITE)
            tv.maxWidth = (screenW * 0.55f).toInt()
            tv.setLineSpacing(0f, 1.1f)
            tv.setPadding(dp(10), dp(6), dp(10), dp(6))
            tv.alpha = if (editing) 1f else 0.85f
            tv.background = GradientDrawable().also {
                it.setColor(if (editing) 0xCC000000.toInt() else 0x99000000.toInt())
                it.cornerRadius = dp(14).toFloat()
                if (editing) it.setStroke(dp(1), 0xFF9FD8CE.toInt())
            }
            tv.tag = BoxTag(t, xm, t.end)
            tv.setOnClickListener { if (!editing) thoughtMenu(t) }
            var sx = 0f
            var sy = 0f
            var ox = 0f
            var oy = 0f
            var moved = false
            tv.setOnTouchListener { v, e ->
                if (!editing) return@setOnTouchListener false
                val ov = h.ov
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = e.rawX
                        sy = e.rawY
                        ox = v.translationX
                        oy = v.translationY
                        moved = false
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - sx
                        val dy = e.rawY - sy
                        if (Math.hypot(dx.toDouble(), dy.toDouble()) > dp(6)) moved = true
                        v.translationX = (ox + dx).coerceIn(0f, maxOf(0f, (ov.width - v.width).toFloat()))
                        v.translationY = (oy + dy).coerceIn(0f, maxOf(0f, (ov.height - v.height).toFloat()))
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (!moved) {
                            thoughtMenu(t)
                        } else {
                            val others = ArrayList<RectF>()
                            for (k in 0 until ov.childCount) {
                                val o = ov.getChildAt(k)
                                if (o !== v) others.add(RectF(o.translationX, o.translationY, o.translationX + o.width, o.translationY + o.height))
                            }
                            val maxX = maxOf(0f, (ov.width - v.width).toFloat())
                            val maxY = maxOf(0f, (ov.height - v.height).toFloat())
                            val r = free(v.translationX, v.translationY, v.width.toFloat(), v.height.toFloat(), maxX, maxY, others, dp(4).toFloat())
                            v.translationX = r.first
                            v.translationY = r.second
                            t.start = (((r.first + v.width / 2f) / ov.width) * 1000).toInt().coerceIn(0, 1000)
                            t.end = (((r.second + v.height / 2f) / ov.height) * 1000).toInt().coerceIn(0, 1000)
                        }
                        true
                    }
                    else -> true
                }
            }
            h.ov.addView(tv, FrameLayout.LayoutParams(-2, -2))
        }
        placeBoxes(h.ov)
    }

    // ---------- 右下角设置(分页) ----------
    private fun themedAdapter(items: List<CharSequence>): ArrayAdapter<CharSequence> = object : ArrayAdapter<CharSequence>(this, android.R.layout.simple_list_item_1, items) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = super.getView(position, convertView, parent) as TextView
            v.setTextColor(Pal.text)
            v.textSize = 14f
            v.setPadding(dp(20), dp(12), dp(20), dp(12))
            return v
        }
    }

    private fun settingsSheet() {
        val dlg = BottomSheetDialog(this)
        val rootV = LinearLayout(this)
        rootV.orientation = LinearLayout.VERTICAL
        rootV.background = GradientDrawable().also {
            it.setColor(Pal.bg)
            it.cornerRadii = floatArrayOf(dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), 0f, 0f, 0f, 0f)
        }
        val tt = TextView(this)
        tt.text = "漫画设置"
        tt.textSize = 16f
        tt.setTextColor(Pal.text)
        tt.setPadding(dp(24), dp(18), dp(24), dp(4))
        rootV.addView(tt)
        val content = FrameLayout(this)
        content.addView(settingsPane())
        rootV.addView(content, LinearLayout.LayoutParams(-1, -2))
        dlg.setContentView(rootV)
        showSheet(dlg)
    }

    private fun sheetH(): Int {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return (resources.displayMetrics.heightPixels * (if (land) 0.62f else 0.7f)).toInt()
    }

    private fun showSheet(dlg: BottomSheetDialog) {
        dlg.setOnShowListener {
            dlg.behavior.skipCollapsed = true
            dlg.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        }
        dlg.show()
    }

    private fun tocSheet() {
        val dlg = BottomSheetDialog(this)
        val rootV = LinearLayout(this)
        rootV.orientation = LinearLayout.VERTICAL
        rootV.background = GradientDrawable().also {
            it.setColor(Pal.bg)
            it.cornerRadii = floatArrayOf(dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), 0f, 0f, 0f, 0f)
        }
        val tabs = TabLayout(this)
        tabs.setBackgroundColor(Color.TRANSPARENT)
        tabs.setTabTextColors(Pal.sub, Pal.accent)
        tabs.setSelectedTabIndicatorColor(Pal.accent)
        for (n in listOf("目录", "书签", "想法")) tabs.addTab(tabs.newTab().setText(n))
        rootV.addView(tabs, LinearLayout.LayoutParams(-1, -2))
        val content = FrameLayout(this)
        rootV.addView(content, LinearLayout.LayoutParams(-1, sheetH()))
        fun fill(i: Int) {
            content.removeAllViews()
            when (i) {
                0 -> content.addView(tocPane(dlg))
                1 -> content.addView(listPane(dlg, true))
                else -> content.addView(listPane(dlg, false))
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
        dlg.setContentView(rootV)
        showSheet(dlg)
    }

    private fun label(t: String): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = 13f
        v.setTextColor(Pal.sub)
        v.setPadding(0, dp(18), 0, dp(8))
        return v
    }

    private fun settingsPane(): View {
        val sv = android.widget.ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(24), dp(4), dp(24), dp(8))
        sv.addView(col)
        col.addView(label("阅读方式"))
        val row = LinearLayout(this)
        val chips = ArrayList<TextView>()
        fun paint() {
            for ((i, c) in chips.withIndex()) {
                c.setTextColor(if (i == mode) Color.WHITE else Pal.text)
                c.background = Pal.round(if (i == mode) Pal.accent else Pal.card, dp(16).toFloat())
            }
        }
        for (i in modeNames.indices) {
            val c = TextView(this)
            c.text = modeNames[i]
            c.textSize = 13f
            c.gravity = Gravity.CENTER
            c.setPadding(dp(4), dp(10), dp(4), dp(10))
            c.setOnClickListener {
                if (mode != i) {
                    val cur = currentPage()
                    mode = i
                    sp().edit().putInt("mode", i).apply()
                    gsp().edit().putInt("mode", i).apply()
                    applyMode(cur)
                }
                paint()
            }
            chips.add(c)
            row.addView(c, LinearLayout.LayoutParams(0, -2, 1f).also { it.rightMargin = dp(8) })
        }
        paint()
        col.addView(row)
        col.addView(label("缩放比例"))
        val pct = TextView(this)
        pct.text = Math.round(zoom.scale * 100).toString() + "%"
        pct.textSize = 15f
        pct.setTextColor(Pal.text)
        col.addView(pct)
        val sb = SeekBar(this)
        sb.max = 60
        sb.progress = ((zoom.scale * 100 - 100) / 5).toInt().coerceIn(0, 60)
        sb.progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sb.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    val z = (100 + p * 5) / 100f
                    pct.text = (100 + p * 5).toString() + "%"
                    zoom.setZoom(z, zoom.width / 2f, zoom.height / 2f)
                }
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                sp().edit().putFloat("zoom", zoom.scale).apply()
            }
        })
        col.addView(sb)
        col.addView(label("图片展示"))
        val head = TextView(this)
        head.textSize = 15f
        head.setTextColor(Pal.text)
        head.setPadding(0, dp(8), 0, dp(8))
        val opts = LinearLayout(this)
        opts.orientation = LinearLayout.VERTICAL
        opts.visibility = View.GONE
        val optViews = ArrayList<TextView>()
        fun paintFit(open: Boolean) {
            head.text = fitNames[fit] + (if (open) "  ▴" else "  ▾")
            for ((k, v) in optViews.withIndex()) v.setTextColor(if (k == fit) Pal.accent else Pal.text)
        }
        for (k in fitNames.indices) {
            val v = TextView(this)
            v.text = fitNames[k]
            v.textSize = 14f
            v.setPadding(dp(16), dp(10), 0, dp(10))
            v.setOnClickListener {
                fit = k
                sp().edit().putInt("fit", k).apply()
                opts.visibility = View.GONE
                paintFit(false)
                applyMode(currentPage())
            }
            optViews.add(v)
            opts.addView(v)
        }
        head.setOnClickListener {
            val open = opts.visibility != View.VISIBLE
            opts.visibility = if (open) View.VISIBLE else View.GONE
            paintFit(open)
        }
        paintFit(false)
        val headRow = LinearLayout(this)
        headRow.gravity = Gravity.CENTER_VERTICAL
        headRow.addView(head, LinearLayout.LayoutParams(0, -2, 1f))
        val reset = TextView(this)
        reset.text = "重置当前视图"
        reset.textSize = 13f
        reset.setTextColor(Pal.accent)
        reset.setPadding(dp(12), dp(8), 0, dp(8))
        reset.setOnClickListener {
            zoom.resetView()
            sp().edit().putFloat("zoom", 1f).apply()
            applyMode(currentPage())
            Toast.makeText(this, "已重置视图", Toast.LENGTH_SHORT).show()
        }
        headRow.addView(reset)
        col.addView(headRow)
        col.addView(opts)
        val sw = androidx.appcompat.widget.SwitchCompat(this)
        sw.text = "显示想法"
        sw.setTextColor(Pal.text)
        sw.isChecked = showThoughts
        sw.setOnCheckedChangeListener { _, on ->
            showThoughts = on
            sp().edit().putBoolean("thoughts", on).apply()
            refreshBoxes()
        }
        val sp2 = androidx.appcompat.widget.SwitchCompat(this)
        sp2.text = "跨页模式"
        sp2.setTextColor(Pal.text)
        sp2.isChecked = spread
        sp2.setOnCheckedChangeListener { _, on ->
            spread = on
            sp().edit().putBoolean("spread", on).apply()
            if (on && mode == 0) Toast.makeText(this, "竖向连续模式不需要合并;切换到翻页模式后生效", Toast.LENGTH_LONG).show()
            applyMode(currentPage())
        }
        sp2.setPadding(0, dp(10), 0, dp(10))
        col.addView(sp2)
        val rot = androidx.appcompat.widget.SwitchCompat(this)
        rot.text = "允许横屏阅读"
        rot.setTextColor(Pal.text)
        rot.isChecked = gsp().getBoolean("rotate", false)
        rot.setOnCheckedChangeListener { _, on ->
            gsp().edit().putBoolean("rotate", on).apply()
            requestedOrientation = if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        rot.setPadding(0, dp(10), 0, dp(10))
        col.addView(rot)
        sw.setPadding(0, dp(10), 0, dp(10))
        col.addView(sw)
        val exp = TextView(this)
        exp.text = "导出当前图片"
        exp.textSize = 15f
        exp.setTextColor(Pal.accent)
        exp.setPadding(0, dp(14), 0, dp(8))
        exp.setOnClickListener { exportDialog() }
        col.addView(exp)
        return sv
    }

    private fun tocPane(dlg: BottomSheetDialog): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(20), dp(10), dp(20), dp(6))
        val et = EditText(this)
        et.hint = "跳转到第几页(1-" + names.size + ")"
        et.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        et.setSingleLine()
        et.textSize = 14f
        et.setTextColor(Pal.text)
        et.setHintTextColor(Pal.sub)
        row.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        val go = TextView(this)
        go.text = "跳转"
        go.textSize = 14f
        go.setTextColor(Pal.accent)
        go.setPadding(dp(16), dp(8), 0, dp(8))
        go.setOnClickListener {
            val n = et.text.toString().toIntOrNull()
            if (n != null && n in 1..names.size) {
                goTo(n - 1)
                dlg.dismiss()
            } else Toast.makeText(this, "请输入 1 到 " + names.size + " 之间的页码", Toast.LENGTH_SHORT).show()
        }
        row.addView(go)
        val lv = ListView(this)
        lv.divider = null
        lv.adapter = themedAdapter(names.indices.map { (it + 1).toString() + "   " + pageLabel(it) })
        lv.setSelection(currentPage())
        lv.setOnItemClickListener { _, _, pos, _ ->
            goTo(pos)
            dlg.dismiss()
        }
        col.addView(lv, LinearLayout.LayoutParams(-1, 0, 1f))
        return col
    }

    private fun listPane(dlg: BottomSheetDialog, bookmarks: Boolean): View {
        val items = if (bookmarks) bookmarksOf() else allThoughts()
        if (items.isEmpty()) {
            val e = TextView(this)
            e.text = if (bookmarks) "还没有书签\n点右上角书签图标添加" else "还没有想法\n点右上角笔图标添加"
            e.setTextColor(Pal.sub)
            e.gravity = Gravity.CENTER
            e.setLineSpacing(0f, 1.3f)
            return e
        }
        val lv = ListView(this)
        lv.divider = null
        lv.adapter = themedAdapter(items.map {
            if (bookmarks) it.note + "   ·   第" + (it.chapter + 1) + "页" else QuoteUtil.withQuote(this, it.memo, it.note + " · 第" + (it.chapter + 1) + "页")
        })
        lv.setOnItemClickListener { _, _, pos, _ ->
            goTo(items[pos].chapter)
            dlg.dismiss()
        }
        lv.setOnItemLongClickListener { _, _, pos, _ ->
            val m = items[pos]
            val opts = if (bookmarks) arrayOf("重命名", "删除") else arrayOf("删除")
            AlertDialog.Builder(this).setItems(opts) { _, w ->
                val act = opts[w]
                if (act == "重命名") {
                    inputDialog("重命名书签", "书签名称", m.note, false) { name ->
                        if (name.isNotEmpty()) {
                            val i = Store.bookmarks.indexOfFirst { it.id == m.id }
                            if (i >= 0) Store.bookmarks[i] = m.copy(note = name)
                            Store.save()
                        }
                    }
                } else {
                    Store.bookmarks.removeAll { it.id == m.id }
                    Store.save()
                    refreshBoxes()
                    updatePage()
                }
                dlg.dismiss()
            }.show()
            true
        }
        return lv
    }

    private fun exportDialog() {
        val checks = booleanArrayOf(true, false)
        AlertDialog.Builder(this).setTitle("导出当前图片")
            .setMultiChoiceItems(arrayOf("导出原图", "导出当前显示(含跨页)"), checks) { _, i, on -> checks[i] = on }
            .setPositiveButton("导出") { _, _ ->
                if (!checks[0] && !checks[1]) Toast.makeText(this, "请至少勾选一项", Toast.LENGTH_SHORT).show()
                else doExport(checks[0], checks[1])
            }
            .setNegativeButton("取消", null).show()
    }

    private fun doExport(orig: Boolean, shown: Boolean) {
        val p = currentPage()
        val pos = currentPos()
        val pages = if (spreadOn) listOf(p, p + 1).filter { it < names.size } else listOf(p)
        val base = (book?.title ?: "漫画").replace(Regex("[\\\\/:*?\"<>|]"), "_")
        Toast.makeText(this, "正在导出…", Toast.LENGTH_SHORT).show()
        Thread {
            var n = 0
            try {
                if (orig) {
                    for (pg in pages) {
                        val e = zip?.getEntry(names[pg]) ?: continue
                        val bytes = zip!!.getInputStream(e).use { it.readBytes() }
                        val ext = names[pg].substringAfterLast('.').lowercase()
                        val mime = when (ext) {
                            "png" -> "image/png"
                            "webp" -> "image/webp"
                            "gif" -> "image/gif"
                            else -> "image/jpeg"
                        }
                        val label = pageLabel(pg).replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        if (Exporter.saveFile(this, base + "_" + (pg + 1) + "_" + label + "." + ext, mime, bytes) != null) n++
                    }
                }
                if (shown) {
                    val bmp = if (spreadOn) composeSpread(pos) else decode(p)
                    if (bmp != null) {
                        val bo = java.io.ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, bo)
                        if (Exporter.saveFile(this, base + "_当前显示_" + (p + 1) + ".jpg", "image/jpeg", bo.toByteArray()) != null) n++
                    }
                }
            } catch (e: Throwable) {
            }
            runOnUiThread { ExportUi.showDone(this, if (n > 0) "已导出 $n 张图片到 下载/书叶集" else "导出失败", false) }
        }.start()
    }

    private fun cachedDecode(i: Int): Bitmap? {
        cache.get(i)?.let { return it }
        val b = decode(i)
        if (b != null) cache.put(i, b)
        return b
    }

    private fun composeSpread(pos: Int): Bitmap? {
        val a = cachedDecode(pos * 2) ?: return null
        val b = if (pos * 2 + 1 < names.size) cachedDecode(pos * 2 + 1) else null
        if (b == null) return a
        val left = if (mode == 2) b else a
        val right = if (mode == 2) a else b
        val h = minOf(maxOf(left.height, right.height), 3000)
        val lw = left.width * h / left.height
        val rw = right.width * h / right.height
        val out = Bitmap.createBitmap(lw + rw, h, Bitmap.Config.RGB_565)
        val cv = Canvas(out)
        cv.drawColor(Color.BLACK)
        cv.drawBitmap(left, null, Rect(0, 0, lw, h), null)
        cv.drawBitmap(right, null, Rect(lw, 0, lw + rw, h), null)
        return out
    }

    private fun decode(i: Int): Bitmap? {
        return try {
            val z = zip ?: return null
            val e = z.getEntry(names[i]) ?: return null
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            z.getInputStream(e).use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1
            val target = screenW * 3
            while (o.outWidth / (s * 2) >= target || (o.outWidth / s).toLong() * (o.outHeight / s) > 14_000_000L) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            z.getInputStream(e).use { BitmapFactory.decodeStream(it, null, o2) }
        } catch (t: Throwable) {
            null
        }
    }

    inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {
        override fun getItemCount(): Int = if (spreadOn) (names.size + 1) / 2 else names.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val root = FrameLayout(parent.context)
            val wrapH = mode == 0 && (fit == 0 || fit == 4)
            root.layoutParams = RecyclerView.LayoutParams(-1, if (wrapH) -2 else -1)
            val iv = ImageView(parent.context)
            when (fit) {
                0 -> {
                    iv.scaleType = ImageView.ScaleType.CENTER
                    root.addView(iv, FrameLayout.LayoutParams(-1, if (mode == 0) -2 else -1))
                }
                1 -> {
                    iv.scaleType = ImageView.ScaleType.CENTER_CROP
                    root.addView(iv, FrameLayout.LayoutParams(-1, -1))
                }
                2 -> {
                    iv.scaleType = ImageView.ScaleType.FIT_CENTER
                    root.addView(iv, FrameLayout.LayoutParams(-1, -1))
                }
                3 -> {
                    iv.scaleType = ImageView.ScaleType.FIT_CENTER
                    iv.adjustViewBounds = true
                    root.addView(iv, FrameLayout.LayoutParams(-2, -1, Gravity.CENTER_HORIZONTAL))
                }
                else -> {
                    iv.scaleType = ImageView.ScaleType.FIT_CENTER
                    iv.adjustViewBounds = true
                    root.addView(iv, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
                }
            }
            val ov = FrameLayout(parent.context)
            root.addView(ov, FrameLayout.LayoutParams(-1, -1))
            ov.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) placeBoxes(ov)
            }
            return PageHolder(root, iv, ov)
        }

        override fun onBindViewHolder(h: PageHolder, pos: Int) {
            h.iv.tag = pos
            fillBoxes(h, pos)
            val key = if (spreadOn) 1_000_000 + pos else pos
            val c = cache.get(key)
            if (c != null) {
                h.iv.minimumHeight = 0
                h.iv.setImageBitmap(c)
                return
            }
            h.iv.setImageDrawable(null)
            if (mode == 0) h.iv.minimumHeight = (screenW * 1.4f * zoom.scale).toInt()
            exec.execute {
                val bmp = if (spreadOn) composeSpread(pos) else decode(pos)
                if (bmp != null) cache.put(key, bmp)
                ui.post {
                    if (h.iv.tag == pos && bmp != null) {
                        h.iv.minimumHeight = 0
                        h.iv.setImageBitmap(bmp)
                        placeBoxes(h.ov)
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        recreate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        try {
            outState.putInt("pg", currentPage())
            Store.save()
        } catch (e: Throwable) {
        }
        super.onSaveInstanceState(outState)
    }

    override fun onBackPressed() {
        if (editing) exitEdit(false) else super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        book?.let { Tracker.comicStart(it.id) }
    }

    override fun onPause() {
        Tracker.comicStop()
        Store.save()
        super.onPause()
    }

    override fun onDestroy() {
        try {
            zip?.close()
        } catch (e: Throwable) {
        }
        exec.shutdownNow()
        super.onDestroy()
    }
}

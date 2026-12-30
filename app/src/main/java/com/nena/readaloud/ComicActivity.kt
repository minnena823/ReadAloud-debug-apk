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
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.ZipFile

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

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        applyLayout()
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

class PageHolder(val root: FrameLayout, val iv: ImageView, val ov: FrameLayout) : RecyclerView.ViewHolder(root)

class ComicActivity : AppCompatActivity() {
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
    private lateinit var markTv: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val exec = Executors.newFixedThreadPool(2)
    private var mode = 0
    private var showThoughts = true
    private var overlayOn = true
    private var screenW = 1080
    private var lastSaved = -1
    private val cache = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 6).toInt()) {
        override fun sizeOf(k: Int, v: Bitmap): Int = v.byteCount / 1024
    }
    private val modeNames = arrayOf("竖向连续(条漫)", "横向翻页 左→右", "横向翻页 右→左(日漫)")
    private val zoomSteps = floatArrayOf(1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

    private fun dp(x: Int): Int = (x * resources.displayMetrics.density + 0.5f).toInt()
    private fun sp() = getSharedPreferences("comic_" + book!!.id, MODE_PRIVATE)

    private fun pageLabel(i: Int): String {
        val n = names.getOrNull(i) ?: return "第" + (i + 1) + "页"
        val base = n.substringBeforeLast('.')
        return if (base.contains('_')) base.substringAfter('_') else "第" + (i + 1) + "页"
    }

    private fun marks(): List<Bookmark> = Store.bookmarks.filter { it.bookId == book!!.id }
    private fun bookmarksOf(): List<Bookmark> = marks().filter { it.memo.isEmpty() }.sortedBy { it.chapter }
    private fun thoughtsOf(p: Int): List<Bookmark> = marks().filter { it.memo.isNotEmpty() && it.chapter == p }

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
        val s = sp()
        mode = s.getInt("mode", getSharedPreferences("comic", MODE_PRIVATE).getInt("mode", 0))
        showThoughts = s.getBoolean("thoughts", true)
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
        top.setBackgroundColor(0xCC000000.toInt())
        top.setPadding(dp(4), dp(28), dp(8), dp(8))
        val back = ImageView(this)
        back.setImageResource(R.drawable.ic_back)
        back.setColorFilter(Color.WHITE)
        back.setPadding(dp(10), dp(10), dp(10), dp(10))
        back.setOnClickListener { finish() }
        top.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val tt = TextView(this)
        tt.text = b.title
        tt.setTextColor(Color.WHITE)
        tt.textSize = 16f
        tt.maxLines = 1
        tt.ellipsize = android.text.TextUtils.TruncateAt.END
        top.addView(tt, LinearLayout.LayoutParams(0, -2, 1f))
        markTv = barBtn("书签") { bookmarkDialog() }
        top.addView(markTv)
        top.addView(barBtn("想法") { thoughtDialog() })
        top.addView(barBtn("设置") { settingsDialog() })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setBackgroundColor(0xCC000000.toInt())
        bottom.setPadding(dp(16), dp(10), dp(16), dp(20))
        pageTv = TextView(this)
        pageTv.setTextColor(Color.WHITE)
        pageTv.textSize = 13f
        pageTv.gravity = Gravity.CENTER
        bottom.addView(pageTv, LinearLayout.LayoutParams(-1, -2))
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
        bottom.addView(seek, LinearLayout.LayoutParams(-1, -2))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)

        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) {
                updatePage()
            }
        })
        val want = intent.getIntExtra("page", -1)
        val start = (if (want >= 0) want else b.chapter).coerceIn(0, maxOf(0, names.size - 1))
        applyMode(start)
        val z0 = s.getFloat("zoom", 1f)
        zoom.post {
            if (z0 > 1.01f) zoom.setZoom(z0, zoom.width / 2f, zoom.height / 2f)
        }
        setOverlay(true)
        ui.postDelayed({ setOverlay(false) }, 2500)
    }

    private fun barBtn(t: String, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = 13f
        v.setTextColor(Color.WHITE)
        v.setPadding(dp(10), dp(10), dp(10), dp(10))
        v.setOnClickListener { click() }
        return v
    }

    private fun onTap(x: Float) {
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
        top.visibility = if (on) View.VISIBLE else View.GONE
        bottom.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun currentPage(): Int {
        val p = lm.findFirstVisibleItemPosition()
        return if (p < 0) 0 else p
    }

    private fun applyMode(page: Int) {
        rv.onFlingListener = null
        lm = LinearLayoutManager(this, if (mode == 0) RecyclerView.VERTICAL else RecyclerView.HORIZONTAL, mode == 2)
        rv.layoutManager = lm
        if (mode != 0) PagerSnapHelper().attachToRecyclerView(rv)
        zoom.both = mode != 0
        rv.adapter = PageAdapter()
        zoom.applyLayout()
        lm.scrollToPositionWithOffset(page, 0)
        updatePage()
    }

    private fun goTo(p: Int) {
        lm.scrollToPositionWithOffset(p.coerceIn(0, maxOf(0, names.size - 1)), 0)
    }

    private fun step(d: Int) {
        val n = (currentPage() + d).coerceIn(0, maxOf(0, names.size - 1))
        rv.smoothScrollToPosition(n)
    }

    private fun updatePage() {
        val p = currentPage()
        pageTv.text = pageLabel(p) + "  " + (p + 1) + " / " + names.size
        if (!seek.isPressed) seek.progress = p
        markTv.setTextColor(if (bookmarksOf().any { it.chapter == p }) 0xFFFFC400.toInt() else Color.WHITE)
        val b = book ?: return
        if (p != lastSaved) {
            lastSaved = p
            b.chapter = p
            b.lastRead = System.currentTimeMillis()
        }
    }

    // ---------- 书签 ----------
    private fun input(title: String, init: String, ok: (String) -> Unit) {
        val et = EditText(this)
        et.setText(init)
        et.setSelection(init.length)
        AlertDialog.Builder(this).setTitle(title).setView(et)
            .setPositiveButton("确定") { _, _ -> ok(et.text.toString().trim()) }
            .setNegativeButton("取消", null).show()
    }

    private fun bookmarkDialog() {
        val list = bookmarksOf()
        val labels = ArrayList<String>()
        labels.add("＋ 在当前页(第" + (currentPage() + 1) + "页)添加书签")
        for (m in list) labels.add(m.note + "  ·  第" + (m.chapter + 1) + "页")
        val dlg = AlertDialog.Builder(this).setTitle("书签(长按可重命名/删除)").setItems(labels.toTypedArray()) { d, w ->
            d.dismiss()
            if (w == 0) {
                val p = currentPage()
                input("书签名称", pageLabel(p)) { name ->
                    val bm = Bookmark(UUID.randomUUID().toString(), book!!.id, p, -1, name.ifEmpty { pageLabel(p) }, System.currentTimeMillis())
                    Store.bookmarks.add(bm)
                    Store.save()
                    updatePage()
                    Toast.makeText(this, "已添加书签", Toast.LENGTH_SHORT).show()
                }
            } else {
                goTo(list[w - 1].chapter)
            }
        }.setNegativeButton("关闭", null).create()
        dlg.show()
        dlg.listView.setOnItemLongClickListener { _, _, pos, _ ->
            if (pos == 0) return@setOnItemLongClickListener true
            val m = list[pos - 1]
            dlg.dismiss()
            AlertDialog.Builder(this).setTitle(m.note).setItems(arrayOf("重命名", "删除")) { _, w ->
                if (w == 0) {
                    input("重命名书签", m.note) { name ->
                        val i = Store.bookmarks.indexOfFirst { it.id == m.id }
                        if (i >= 0 && name.isNotEmpty()) {
                            Store.bookmarks[i] = Bookmark(m.id, m.bookId, m.chapter, m.para, name, m.time, m.color, m.memo, m.start, m.end)
                            Store.save()
                        }
                    }
                } else {
                    Store.bookmarks.removeAll { it.id == m.id }
                    Store.save()
                    updatePage()
                }
            }.show()
            true
        }
    }

    // ---------- 想法(浮框) ----------
    private fun thoughtDialog() {
        val items = arrayOf("＋ 在当前页添加想法", "本页想法(" + thoughtsOf(currentPage()).size + ")", "想法浮框:" + (if (showThoughts) "已显示" else "已隐藏"))
        AlertDialog.Builder(this).setTitle("想法").setItems(items) { _, w ->
            when (w) {
                0 -> addThought()
                1 -> {
                    val ts = thoughtsOf(currentPage())
                    if (ts.isEmpty()) Toast.makeText(this, "本页还没有想法", Toast.LENGTH_SHORT).show()
                    else AlertDialog.Builder(this).setTitle("本页想法").setItems(ts.map { it.memo }.toTypedArray()) { _, i -> thoughtMenu(ts[i]) }.show()
                }
                else -> {
                    showThoughts = !showThoughts
                    sp().edit().putBoolean("thoughts", showThoughts).apply()
                    rv.adapter?.notifyDataSetChanged()
                }
            }
        }.show()
    }

    private fun addThought() {
        val p = currentPage()
        val v = lm.findViewByPosition(p)
        var fy = 0.5f
        if (mode == 0 && v != null && v.height > 0) fy = ((rv.height / 2f - v.top) / v.height).coerceIn(0.08f, 0.92f)
        val exist = thoughtsOf(p).map { it.end / 1000f }
        while (exist.any { Math.abs(it - fy) < 0.07f } && fy < 0.9f) fy += 0.08f
        val yPerMille = (fy * 1000).toInt()
        input("写下这张图的想法", "") { text ->
            if (text.isEmpty()) return@input
            Store.bookmarks.add(Bookmark(UUID.randomUUID().toString(), book!!.id, p, -1, pageLabel(p), System.currentTimeMillis(), 0, text, 500, yPerMille))
            Store.save()
            rv.adapter?.notifyItemChanged(p)
            Toast.makeText(this, "已添加想法", Toast.LENGTH_SHORT).show()
        }
    }

    private fun thoughtMenu(t: Bookmark) {
        AlertDialog.Builder(this).setTitle(pageLabel(t.chapter)).setMessage(t.memo)
            .setPositiveButton("编辑") { _, _ ->
                input("编辑想法", t.memo) { text ->
                    val i = Store.bookmarks.indexOfFirst { it.id == t.id }
                    if (i >= 0 && text.isNotEmpty()) {
                        Store.bookmarks[i] = Bookmark(t.id, t.bookId, t.chapter, t.para, t.note, t.time, t.color, text, t.start, t.end)
                        Store.save()
                        rv.adapter?.notifyItemChanged(t.chapter)
                    }
                }
            }
            .setNeutralButton("删除") { _, _ ->
                Store.bookmarks.removeAll { it.id == t.id }
                Store.save()
                rv.adapter?.notifyItemChanged(t.chapter)
            }
            .setNegativeButton("关闭", null).show()
    }

    // ---------- 设置 ----------
    private fun settingsDialog() {
        val items = arrayOf(
            "阅读方式:" + modeNames[mode],
            "缩放比例:" + Math.round(zoom.scale * 100) + "%",
            "想法浮框:" + (if (showThoughts) "显示" else "隐藏")
        )
        AlertDialog.Builder(this).setTitle("漫画设置(只对这一本生效)").setItems(items) { _, w ->
            when (w) {
                0 -> AlertDialog.Builder(this).setTitle("阅读方式").setSingleChoiceItems(modeNames, mode) { d, i ->
                    d.dismiss()
                    val cur = currentPage()
                    mode = i
                    sp().edit().putInt("mode", i).apply()
                    applyMode(cur)
                }.show()
                1 -> {
                    val labels = zoomSteps.map { Math.round(it * 100).toString() + "%" }.toTypedArray()
                    var cur = 0
                    for (i in zoomSteps.indices) if (Math.abs(zoomSteps[i] - zoom.scale) < Math.abs(zoomSteps[cur] - zoom.scale)) cur = i
                    AlertDialog.Builder(this).setTitle("缩放比例(也可以双指缩放)").setSingleChoiceItems(labels, cur) { d, i ->
                        d.dismiss()
                        zoom.setZoom(zoomSteps[i], zoom.width / 2f, zoom.height / 2f)
                        sp().edit().putFloat("zoom", zoom.scale).apply()
                    }.show()
                }
                else -> {
                    showThoughts = !showThoughts
                    sp().edit().putBoolean("thoughts", showThoughts).apply()
                    rv.adapter?.notifyDataSetChanged()
                }
            }
        }.setNegativeButton("关闭", null).show()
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

    private fun placeBoxes(ov: FrameLayout) {
        ov.post {
            for (k in 0 until ov.childCount) {
                val tv = ov.getChildAt(k)
                val t = tv.tag as? Bookmark ?: continue
                val x = (t.start / 1000f) * ov.width - tv.width / 2f
                val y = (t.end / 1000f) * ov.height - tv.height / 2f
                tv.translationX = x.coerceIn(0f, maxOf(0f, (ov.width - tv.width).toFloat()))
                tv.translationY = y.coerceIn(0f, maxOf(0f, (ov.height - tv.height).toFloat()))
            }
        }
    }

    private fun fillBoxes(h: PageHolder, pos: Int) {
        h.ov.removeAllViews()
        if (!showThoughts) return
        for (t in thoughtsOf(pos)) {
            val tv = TextView(this)
            tv.text = t.memo
            tv.textSize = 12f
            tv.setTextColor(Color.WHITE)
            tv.maxWidth = (screenW * 0.6f).toInt()
            tv.setPadding(dp(10), dp(5), dp(10), dp(5))
            tv.alpha = 0.85f
            tv.background = GradientDrawable().also {
                it.setColor(0x99000000.toInt())
                it.cornerRadius = dp(14).toFloat()
            }
            tv.tag = t
            tv.setOnClickListener { thoughtMenu(t) }
            h.ov.addView(tv, FrameLayout.LayoutParams(-2, -2))
        }
        placeBoxes(h.ov)
    }

    inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {
        override fun getItemCount(): Int = names.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val root = FrameLayout(parent.context)
            root.layoutParams = RecyclerView.LayoutParams(-1, if (mode == 0) -2 else -1)
            val iv = ImageView(parent.context)
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            if (mode == 0) iv.adjustViewBounds = true
            root.addView(iv, FrameLayout.LayoutParams(-1, if (mode == 0) -2 else -1))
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
            val c = cache.get(pos)
            if (c != null) {
                h.iv.minimumHeight = 0
                h.iv.setImageBitmap(c)
                return
            }
            h.iv.setImageDrawable(null)
            if (mode == 0) h.iv.minimumHeight = (screenW * 1.4f * zoom.scale).toInt()
            exec.execute {
                val bmp = decode(pos)
                if (bmp != null) cache.put(pos, bmp)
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

    override fun onPause() {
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

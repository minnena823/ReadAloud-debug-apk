package com.nena.readaloud

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import java.io.File
import android.view.Gravity
import android.graphics.Typeface
import android.provider.Settings
import androidx.core.content.ContextCompat
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import java.text.Collator
import java.util.Collections
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity() {

    sealed class Row {
        object Up : Row()
        class F(val folder: Folder, val count: Int) : Row()
        class B(val book: Book) : Row()
        class M(val mark: Bookmark, val book: Book?) : Row()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.title)
        val sub: TextView = v.findViewById(R.id.sub)
        val star: ImageView = v.findViewById(R.id.star)
        val more: ImageView = v.findViewById(R.id.more)
        val tile: TextView = v.findViewById(R.id.tile)
        val card: View = v.findViewById(R.id.card)
        val cover: ImageView = v.findViewById(R.id.cover)
        val spine: View = v.findViewById(R.id.spine)
        val folderIcon: ImageView = v.findViewById(R.id.folderIcon)
    }

    private var tab = 0
    private var cur: Folder? = null
    private var query = ""
    private var filterKind = 0
    private var filterVal = ""
    private var lastGrid: Boolean? = null
    private var page = 0
    private var sub = 0
    private lateinit var titleTv: TextView
    private lateinit var searchBtn: ImageView
    private lateinit var plusBtn: ImageView
    private lateinit var searchRow: EditText
    private lateinit var chips: LinearLayout
    private lateinit var chipWeek: TextView
    private lateinit var subTabs: TabLayout
    private lateinit var playlistPage: PlaylistPage
    private lateinit var minePage: MinePage
    private lateinit var navIcons: List<ImageView>
    private lateinit var navLabels: List<TextView>
    private var pendingCoverBook: Book? = null
    private var markColor = -1
    private lateinit var markRow: LinearLayout
    private val pickCover = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val b = pendingCoverBook
        pendingCoverBook = null
        if (uri != null && b != null) {
            val ok = try {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                bytes != null && Importer.saveCover(b, bytes)
            } catch (e: Exception) {
                false
            }
            if (ok) {
                Store.save()
                rebuild()
            } else {
                Toast.makeText(this, "封面设置失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    private var measuring = false
    private val collator: Collator = Collator.getInstance(Locale.CHINA)
    private val sortNames = arrayOf("手动(可拖动排序)", "导入时间", "修改时间", "拼音顺序(书名)", "作者名称", "CP名称")
    private val rows = ArrayList<Row>()
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private val adapter = RowAdapter()
    private var dropRow: Row? = null
    private var hlView: View? = null

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importUris(uris, false)
    }
    private val pickTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scanTree(uri)
    }

    private fun gridMode(): Boolean = Prefs.view == 0 && tab != 2 && tab >= 0

    private fun wanZi(n: Long): String = when {
        n < 0 -> ""
        n >= 10000 -> String.format(Locale.US, "%.1f万字", n / 10000.0)
        else -> "${n}字"
    }

    private fun progressText(b: Book): String {
        if (b.chapter == 0 && b.para == 0) return "未读"
        if (b.chCount <= 0) return "读到第" + (b.chapter + 1) + "章"
        val pct = ((b.chapter + 1) * 1000f / b.chCount).toInt() / 10f
        return "已读" + String.format(Locale.US, "%.1f", minOf(pct, 100f)) + "%"
    }

    inner class RowAdapter : RecyclerView.Adapter<VH>() {
        override fun getItemViewType(position: Int): Int = if (gridMode()) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(
                LayoutInflater.from(parent.context)
                    .inflate(if (viewType == 1) R.layout.item_grid else R.layout.item_row, parent, false)
            )

        override fun getItemCount(): Int = rows.size

        private val tileColors = intArrayOf(
            0xFF7A8B99.toInt(), 0xFF8C7B75.toInt(), 0xFF6F8F7B.toInt(), 0xFF9A8C6B.toInt(),
            0xFF7E7A99.toInt(), 0xFF8A6F7A.toInt(), 0xFF5F8A8B.toInt(), 0xFF9B7F6A.toInt()
        )

        override fun onBindViewHolder(h: VH, position: Int) {
            val r = rows[position]
            val grid = getItemViewType(position) == 1
            val ctx = h.itemView.context
            h.itemView.setBackgroundColor(Pal.bg)
            h.title.setTextColor(Pal.text)
            h.title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL))
            h.sub.setTextColor(Pal.sub)
            h.star.visibility = View.GONE
            h.more.visibility = View.VISIBLE
            h.more.setOnClickListener(null)
            h.star.setOnClickListener(null)
            h.more.setImageResource(R.drawable.ic_more)
            h.more.setColorFilter(if (grid) 0xFFFFFFFF.toInt() else Pal.sub)
            h.cover.visibility = View.GONE
            h.folderIcon.visibility = View.GONE
            h.tile.visibility = View.VISIBLE
            h.tile.text = ""
            h.spine.visibility = View.VISIBLE
            h.tile.typeface = android.graphics.Typeface.DEFAULT
            h.card.clipToOutline = true
            val radius = ctx.dp(if (grid) 6 else 4).toFloat()
            h.card.background = Pal.round(Pal.card, radius)
            if (grid) {
                val colW = (ctx.resources.displayMetrics.widthPixels - ctx.dp(24)) / 3 - ctx.dp(16)
                val lp = h.card.layoutParams
                lp.height = (colW * 1.42f).toInt()
                h.card.layoutParams = lp
            }
            when (r) {
                is Row.Up -> {
                    h.tile.visibility = View.GONE
                    h.spine.visibility = View.GONE
                    h.folderIcon.setImageResource(R.drawable.ic_back)
                    h.folderIcon.setColorFilter(Pal.sub)
                    h.folderIcon.visibility = View.VISIBLE
                    h.title.text = "返回上一级"
                    h.sub.text = "把书拖到这里可移出文件夹"
                    h.more.visibility = View.GONE
                    h.itemView.setOnClickListener {
                        cur = null
                        rebuild()
                    }
                }
                is Row.F -> {
                    h.tile.visibility = View.GONE
                    h.spine.visibility = View.GONE
                    h.folderIcon.setImageResource(R.drawable.ic_folder)
                    h.folderIcon.setColorFilter(Pal.sub)
                    h.folderIcon.visibility = View.VISIBLE
                    h.title.text = r.folder.name
                    h.sub.text = r.count.toString() + " 本"
                    h.more.setOnClickListener { folderMenu(r.folder) }
                    h.itemView.setOnClickListener {
                        cur = r.folder
                        rebuild()
                    }
                }
                is Row.B -> {
                    val b = r.book
                    val bmp = Covers.load(b)
                    if (bmp != null) {
                        h.cover.setImageBitmap(bmp)
                        h.cover.visibility = View.VISIBLE
                        h.tile.visibility = View.GONE
                        h.spine.visibility = View.GONE
                    } else {
                        val c = tileColors[(b.title.hashCode() and 0x7fffffff) % tileColors.size]
                        h.card.background = Pal.round(c, radius)
                        h.tile.text = if (grid) b.title else b.title.take(4)
                    }
                    h.title.text = b.title
                    val folder = Store.folders.firstOrNull { it.id == b.folderId }
                    h.sub.text = if (grid) {
                        listOf(progressText(b), wanZi(b.words)).filter { it.isNotEmpty() }.joinToString(" · ")
                    } else {
                        listOf(
                            progressText(b), wanZi(b.words), b.author, b.cp,
                            b.tags.joinToString(" ") { "#$it" },
                            if (folder != null && (query.isNotEmpty() || tab != 0 || filterKind != 0)) folder.name else ""
                        ).filter { it.isNotEmpty() }.joinToString(" · ")
                    }
                    h.star.visibility = View.VISIBLE
                    h.star.setImageResource(if (b.favorite) R.drawable.ic_star_fill else R.drawable.ic_star)
                    h.star.setColorFilter(if (b.favorite) 0xFFF5B301.toInt() else if (grid) 0xFFFFFFFF.toInt() else Pal.sub)
                    h.star.setOnClickListener {
                        b.favorite = !b.favorite
                        Store.save()
                        rebuild()
                    }
                    h.more.setOnClickListener { bookMenu(b) }
                    h.itemView.setOnClickListener { openBook(b, -1, -1) }
                }
                is Row.M -> {
                    val col = BM.colors[r.mark.color.coerceIn(0, BM.colors.size - 1)]
                    h.spine.visibility = View.GONE
                    h.tile.visibility = View.GONE
                    h.card.background = Pal.round((col and 0x00FFFFFF) or 0x66000000, radius)
                    h.title.text = r.mark.note
                    h.sub.text = (r.book?.title ?: "(已删除的书)") + " · 第" + (r.mark.chapter + 1) + "章" +
                        (if (r.mark.memo.isNotEmpty()) " · " + r.mark.memo else "")
                    h.more.setOnClickListener {
                        confirm("删除这个书签?") {
                            Store.bookmarks.removeAll { it.id == r.mark.id }
                            Store.save()
                            rebuild()
                        }
                    }
                    h.itemView.setOnClickListener {
                        val b = r.book
                        if (b != null) openBook(b, r.mark.chapter, r.mark.para)
                    }
                }
            }
        }
    }

    private val touch = ItemTouchHelper(object : ItemTouchHelper.Callback() {
        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
            val pos = vh.bindingAdapterPosition
            val ok = tab == 0 && query.isEmpty() && filterKind == 0 && pos in rows.indices && rows[pos] is Row.B
            val dirs = if (gridMode()) {
                ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
            } else {
                ItemTouchHelper.UP or ItemTouchHelper.DOWN
            }
            return if (ok) ItemTouchHelper.Callback.makeMovementFlags(dirs, 0) else 0
        }

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val a = vh.bindingAdapterPosition
            val b = target.bindingAdapterPosition
            if (a !in rows.indices || b !in rows.indices) return false
            if (Prefs.sort != 0) return false
            val ra = rows[a]
            val rb = rows[b]
            if (ra is Row.B && rb is Row.B) {
                Collections.swap(rows, a, b)
                val ia = Store.books.indexOf(ra.book)
                val ib = Store.books.indexOf(rb.book)
                if (ia >= 0 && ib >= 0) Collections.swap(Store.books, ia, ib)
                adapter.notifyItemMoved(a, b)
                return true
            }
            return false
        }

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}

        override fun isLongPressDragEnabled(): Boolean = true

        override fun onChildDraw(
            c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
            dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
        ) {
            super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
            if (actionState != ItemTouchHelper.ACTION_STATE_DRAG) return
            val cx = vh.itemView.left + dX + vh.itemView.width / 2f
            val cy = vh.itemView.top + dY + vh.itemView.height / 2f
            var found: View? = null
            for (i in 0 until rv.childCount) {
                val ch = rv.getChildAt(i)
                if (ch === vh.itemView) continue
                if (cx >= ch.left && cx <= ch.right && cy >= ch.top + ch.translationY && cy <= ch.bottom + ch.translationY) {
                    found = ch
                    break
                }
            }
            val pos = if (found != null) rv.getChildAdapterPosition(found) else -1
            val row = if (pos in rows.indices) rows[pos] else null
            val isTarget = row is Row.F || row === Row.Up
            val newHl = if (isTarget) found else null
            if (hlView !== newHl) {
                hlView?.setBackgroundColor(Pal.bg)
                hlView = newHl
                hlView?.setBackgroundColor(Pal.hl)
            }
            dropRow = if (isTarget) row else null
        }

        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            hlView?.setBackgroundColor(Pal.bg)
            hlView = null
            val d = dropRow
            dropRow = null
            val r = rows.getOrNull(vh.bindingAdapterPosition)
            if (d != null && r is Row.B) {
                r.book.folderId = if (d is Row.F) d.folder.id else null
                Store.save()
                rv.post {
                    rebuild()
                    Toast.makeText(this@MainActivity, "已移动", Toast.LENGTH_SHORT).show()
                }
            } else {
                Store.save()
            }
        }
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildShell()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (page == 1 && sub == 0 && playlistPage.back()) {
                    return
                }
                if (page == 0 && filterKind != 0) {
                    filterKind = 0
                    filterVal = ""
                    rebuild()
                } else if (page == 0 && cur != null) {
                    cur = null
                    rebuild()
                } else if (page != 0) {
                    showPage(0)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        addOnNewIntentListener { handleIntent(it) }
        showPage(0)
        handleIntent(intent)
    }

    private fun chip(t: String, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = 13f
        v.setPadding(dp(8), dp(8), dp(8), dp(8))
        v.setOnClickListener { click() }
        return v
    }

    private fun buildShell() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(20), dp(16), dp(8), dp(4))
        titleTv = TextView(this)
        titleTv.textSize = 26f
        titleTv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        titleTv.letterSpacing = 0.02f
        header.addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f))
        searchBtn = icon(R.drawable.ic_search, Pal.text, 44) 
        searchBtn.setPadding(dp(10), dp(10), dp(10), dp(10))
        searchBtn.setOnClickListener {
            searchRow.visibility = if (searchRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (searchRow.visibility == View.GONE) {
                searchRow.setText("")
            } else {
                searchRow.requestFocus()
            }
        }
        header.addView(searchBtn)
        plusBtn = icon(R.drawable.ic_add, Pal.text, 44) 
        plusBtn.setPadding(dp(10), dp(10), dp(10), dp(10))
        plusBtn.setOnClickListener { showPlusMenu(it) }
        header.addView(plusBtn)
        root.addView(header)

        searchRow = EditText(this)
        searchRow.hint = "搜索书名 / 作者 / CP / 标签"
        searchRow.setSingleLine()
        searchRow.visibility = View.GONE
        searchRow.setPadding(dp(20), dp(8), dp(20), dp(8))
        searchRow.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                query = s?.toString() ?: ""
                rebuild()
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        root.addView(searchRow)

        chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        chips.gravity = Gravity.CENTER_VERTICAL
        chips.setPadding(dp(12), dp(0), dp(12), dp(4))
        chipWeek = chip("本周读 0 分钟") { showPage(2) }
        chips.addView(chipWeek)
        val sp = View(this)
        chips.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        chips.addView(chip("排序") { sortDialog() })
        chips.addView(chip("筛选") { filterDialog() })
        root.addView(chips)

        subTabs = TabLayout(this)
        subTabs.tabMode = TabLayout.MODE_FIXED
        subTabs.setSelectedTabIndicatorHeight(dp(2))
        subTabs.setSelectedTabIndicatorColor(Pal.accent)
        subTabs.tabRippleColor = null
        for (n in listOf("听单", "收藏", "书签", "最近阅读")) subTabs.addTab(subTabs.newTab().setText(n))
        subTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                sub = t.position
                showPage(1)
            }

            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        root.addView(subTabs)
        markRow = LinearLayout(this)
        markRow.setPadding(dp(12), dp(4), dp(12), 0)
        markRow.visibility = View.GONE
        root.addView(markRow)

        val host = FrameLayout(this)
        list = RecyclerView(this)
        list.setPadding(dp(12), dp(4), dp(12), dp(16))
        list.clipToPadding = false
        list.adapter = adapter
        touch.attachToRecyclerView(list)
        host.addView(list, FrameLayout.LayoutParams(-1, -1))
        empty = TextView(this)
        empty.gravity = Gravity.CENTER
        empty.textSize = 15f
        empty.setPadding(dp(24), dp(24), dp(24), dp(24))
        empty.setLineSpacing(0f, 1.3f)
        host.addView(empty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        playlistPage = PlaylistPage(this)
        host.addView(playlistPage.view, FrameLayout.LayoutParams(-1, -1))
        minePage = MinePage(this, { toggleOverlayPref() }, { applyAll() })
        host.addView(minePage.view, FrameLayout.LayoutParams(-1, -1))
        root.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))

        val divider = View(this)
        divider.tag = "divider"
        root.addView(divider, LinearLayout.LayoutParams(-1, 1))
        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        val ics = ArrayList<ImageView>()
        val labs = ArrayList<TextView>()
        val res = listOf(R.drawable.ic_shelf, R.drawable.ic_headset, R.drawable.ic_user)
        for ((i, n) in listOf("书架", "听单", "我的").withIndex()) {
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = Gravity.CENTER
            col.setPadding(0, dp(8), 0, dp(8))
            val ic = icon(res[i], Pal.sub, 24)
            col.addView(ic, LinearLayout.LayoutParams(dp(24), dp(24)))
            val t = TextView(this)
            t.text = n
            t.textSize = 11f
            t.gravity = Gravity.CENTER
            t.setPadding(0, dp(3), 0, 0)
            col.addView(t, LinearLayout.LayoutParams(-2, -2))
            col.setOnClickListener { showPage(i) }
            nav.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            ics.add(ic)
            labs.add(t)
        }
        navIcons = ics
        navLabels = labs
        root.addView(nav)
        setContentView(root)
    }

    private fun applyAll() {
        rebuild()
        playlistPage.refresh()
        minePage.refresh()
    }

    private fun showPage(p: Int) {
        page = p
        tab = when (p) {
            0 -> 0
            1 -> if (sub == 0) -1 else sub
            else -> -1
        }
        if (p == 1 && subTabs.selectedTabPosition != sub) subTabs.getTabAt(sub)?.select()
        titleTv.text = when (p) {
            0 -> if (cur != null) cur!!.name else "书架"
            1 -> "听单"
            else -> "我的"
        }
        val showList = p == 0 || (p == 1 && sub > 0)
        list.visibility = if (showList) View.VISIBLE else View.GONE
        playlistPage.view.visibility = if (p == 1 && sub == 0) View.VISIBLE else View.GONE
        minePage.view.visibility = if (p == 2) View.VISIBLE else View.GONE
        chips.visibility = if (p == 0) View.VISIBLE else View.GONE
        subTabs.visibility = if (p == 1) View.VISIBLE else View.GONE
        markRow.visibility = if (p == 1 && sub == 2) View.VISIBLE else View.GONE
        searchBtn.visibility = if (p == 0) View.VISIBLE else View.GONE
        plusBtn.visibility = if (p == 0 || (p == 1 && sub == 0)) View.VISIBLE else View.GONE
        if (p != 0) searchRow.visibility = View.GONE
        if (p == 1 && sub == 0) playlistPage.refresh()
        if (p == 2) minePage.refresh()
        rebuild()
    }

    private fun showPlusMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        if (page == 0) {
            pm.menu.add(0, 1, 0, "切换 网格/列表 视图")
            pm.menu.add(0, 2, 1, "导入文件")
            pm.menu.add(0, 3, 2, "扫描文件夹并导入")
            pm.menu.add(0, 4, 3, "新建文件夹")
        } else {
            pm.menu.add(0, 5, 0, "新建听单")
        }
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    Prefs.view = 1 - Prefs.view
                    rebuild()
                }
                2 -> pickFiles.launch(arrayOf("*/*"))
                3 -> {
                    Toast.makeText(this, "请选择要扫描的文件夹(例如 Download 或 Documents)", Toast.LENGTH_LONG).show()
                    pickTree.launch(null)
                }
                4 -> input("新建文件夹", "") { name ->
                    if (name.isNotBlank()) {
                        Store.folders.add(Folder(UUID.randomUUID().toString(), name.trim()))
                        Store.save()
                        rebuild()
                    }
                }
                5 -> playlistPage.newList()
            }
            true
        }
        pm.show()
    }

    override fun onResume() {
        super.onResume()
        rebuild()
        if (page == 2) minePage.refresh()
        if (page == 1 && sub == 0) playlistPage.refresh()
        measureMissing()
        scanCovers()
    }

    private fun scanCovers() {
        if (Prefs.coverScanned) return
        Prefs.coverScanned = true
        Thread {
            for (b in Store.books.filter { it.type == "epub" && it.cover.isEmpty() }) {
                try {
                    val c = EpubContent(Store.fileOf(b))
                    try {
                        c.coverBytes()?.let { Importer.saveCover(b, it) }
                    } finally {
                        c.close()
                    }
                } catch (e: Exception) {
                }
            }
            Store.save()
            runOnUiThread { rebuild() }
        }.start()
    }

    private fun measureMissing() {
        if (measuring) return
        val todo = Store.books.filter { it.words < 0 }
        if (todo.isEmpty()) return
        measuring = true
        Thread {
            for (b in todo) {
                try {
                    Importer.measure(b)
                } catch (e: Exception) {
                    b.words = 0
                }
            }
            Store.save()
            runOnUiThread {
                measuring = false
                rebuild()
            }
        }.start()
    }

    private fun handleIntent(i: Intent?) {
        if (i == null || i.action != Intent.ACTION_VIEW) return
        val u = i.data ?: return
        i.action = null
        importUris(listOf(u), true)
    }

    private fun countIn(f: Folder): Int = Store.books.count { it.folderId == f.id }

    private fun emptyLast(a: String, b: String): Int = when {
        a.isEmpty() && b.isEmpty() -> 0
        a.isEmpty() -> 1
        b.isEmpty() -> -1
        else -> collator.compare(a, b)
    }

    private fun sorted(l: List<Book>): List<Book> {
        if (Prefs.sort == 0) return l
        val cmp: Comparator<Book> = when (Prefs.sort) {
            1 -> compareBy<Book> { it.added }
            2 -> compareBy<Book> { it.modified }
            3 -> Comparator<Book> { a, b -> collator.compare(a.title, b.title) }
            4 -> Comparator<Book> { a, b ->
                val c = emptyLast(a.author, b.author)
                if (c != 0) c else collator.compare(a.title, b.title)
            }
            else -> Comparator<Book> { a, b ->
                val c = emptyLast(a.cp, b.cp)
                if (c != 0) c else collator.compare(a.title, b.title)
            }
        }
        val s = l.sortedWith(cmp)
        return if (Prefs.sortDesc) s.reversed() else s
    }

    private fun matchQuery(b: Book, q: String): Boolean =
        b.title.lowercase().contains(q) || b.author.lowercase().contains(q) || b.cp.lowercase().contains(q) ||
            b.tags.any { it.lowercase().contains(q) } || b.extra.values.any { it.lowercase().contains(q) }

    private fun matchFilter(b: Book): Boolean = when (filterKind) {
        1 -> b.tags.contains(filterVal)
        2 -> b.author == filterVal
        3 -> b.cp == filterVal
        else -> true
    }

    fun rebuild() {
        if (cur != null && Store.folders.none { it.id == cur!!.id }) cur = null
        val g = gridMode()
        if (lastGrid != g) {
            list.layoutManager = if (g) GridLayoutManager(this, 3) else LinearLayoutManager(this)
            lastGrid = g
        }
        rows.clear()
        val q = query.trim().lowercase()
        when (tab) {
            0 -> {
                if (q.isNotEmpty() || filterKind != 0) {
                    if (filterKind == 0) {
                        for (f in Store.folders) if (f.name.lowercase().contains(q)) rows.add(Row.F(f, countIn(f)))
                    }
                    for (b in sorted(Store.books.filter { matchFilter(it) && (q.isEmpty() || matchQuery(it, q)) })) rows.add(Row.B(b))
                } else if (cur == null) {
                    for (f in Store.folders) rows.add(Row.F(f, countIn(f)))
                    for (b in sorted(Store.books.filter { it.folderId == null })) rows.add(Row.B(b))
                } else {
                    rows.add(Row.Up)
                    for (b in sorted(Store.books.filter { it.folderId == cur!!.id })) rows.add(Row.B(b))
                }
            }
            1 -> {
                for (b in sorted(Store.books.filter { it.favorite && matchFilter(it) && (q.isEmpty() || matchQuery(it, q)) })) rows.add(Row.B(b))
            }
            2 -> {
                markRow.removeAllViews()
                markRow.addView(colorFilterRow(markColor, Pal.text, Pal.accent) {
                    markColor = it
                    rebuild()
                })
                for (m in Store.bookmarks.filter { markColor < 0 || it.color == markColor }.sortedByDescending { it.time }) {
                    rows.add(Row.M(m, Store.books.firstOrNull { it.id == m.bookId }))
                }
            }
            3 -> {
                for (b in Store.books.filter { it.lastRead > 0 }.sortedByDescending { it.lastRead }.take(60)) rows.add(Row.B(b))
            }
        }
        applyPal()
        adapter.notifyDataSetChanged()
        empty.visibility = if (rows.isEmpty() && list.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        empty.text = when (tab) {
            1 -> "还没有收藏\n点书左上角的星标收藏"
            2 -> "还没有书签\n阅读时长按选中文字即可添加"
            3 -> "还没有阅读记录"
            else -> "这里还没有书\n点右上角「＋」导入文件"
        }
        val kinds = arrayOf("", "标签", "作者", "CP")
        if (page == 0) {
            titleTv.text = if (cur != null) cur!!.name else "书架"
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val cal = java.util.Calendar.getInstance()
            var week = 0L
            for (i in 0 until 7) {
                week += Store.stats.dailyMs[fmt.format(cal.time)] ?: 0L
                cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
            }
            chipWeek.text = "本周读 " + (week / 60000) + " 分钟"
            if (filterKind != 0) titleTv.text = kinds[filterKind] + ":" + filterVal
        }
    }

    private fun toggleOverlayPref() {
        if (!Prefs.overlay) {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "请先允许「显示在其他应用上层」,再回来点一次", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                return
            }
            Prefs.overlay = true
        } else {
            Prefs.overlay = false
        }
        ContextCompat.startForegroundService(
            this, Intent(this, SpeakService::class.java).setAction(SpeakService.A_OVERLAY)
        )
        Toast.makeText(this, if (Prefs.overlay) "悬浮窗已开启" else "悬浮窗已关闭", Toast.LENGTH_SHORT).show()
        minePage.refresh()
    }

    private fun applyPal() {
        val content = findViewById<ViewGroup>(android.R.id.content)
        val root = content.getChildAt(0)
        root?.setBackgroundColor(Pal.bg)
        setBars(Pal.bg, !Prefs.night)
        list.setBackgroundColor(Pal.bg)
        empty.setTextColor(Pal.sub)
        titleTv.setTextColor(Pal.text)
        searchBtn.setColorFilter(Pal.text)
        plusBtn.setColorFilter(Pal.text)
        searchRow.setTextColor(Pal.text)
        searchRow.setHintTextColor(Pal.sub)
        chipWeek.setTextColor(Pal.sub)
        for (i in 1 until chips.childCount) (chips.getChildAt(i) as? TextView)?.setTextColor(Pal.sub)
        subTabs.setBackgroundColor(Pal.bg)
        subTabs.setTabTextColors(Pal.sub, Pal.text)
        subTabs.setSelectedTabIndicatorColor(Pal.accent)
        root?.findViewWithTag<View>("divider")?.setBackgroundColor(Pal.line)
        for (i in navIcons.indices) {
            val c = if (i == page) Pal.accent else Pal.sub
            navIcons[i].setColorFilter(c)
            navLabels[i].setTextColor(c)
        }
    }

    private fun sortDialog() {
        val b = AlertDialog.Builder(this).setTitle("排序方式")
        b.setSingleChoiceItems(sortNames, Prefs.sort) { d, w ->
            Prefs.sort = w
            Prefs.sortDesc = (w == 1 || w == 2)
            d.dismiss()
            rebuild()
        }
        b.setPositiveButton(if (Prefs.sortDesc) "改为升序" else "改为降序") { _, _ ->
            Prefs.sortDesc = !Prefs.sortDesc
            rebuild()
        }
        b.setNegativeButton("关闭", null).show()
    }

    private fun filterDialog() {
        val labels = ArrayList<String>()
        val kinds = ArrayList<Int>()
        val vals = ArrayList<String>()
        labels.add("全部(取消筛选)"); kinds.add(0); vals.add("")
        for (t in Store.books.flatMap { it.tags }.distinct().sortedWith { a, b -> collator.compare(a, b) }) {
            labels.add("标签:$t"); kinds.add(1); vals.add(t)
        }
        for (t in Store.books.map { it.author }.filter { it.isNotBlank() }.distinct().sortedWith { a, b -> collator.compare(a, b) }) {
            labels.add("作者:$t"); kinds.add(2); vals.add(t)
        }
        for (t in Store.books.map { it.cp }.filter { it.isNotBlank() }.distinct().sortedWith { a, b -> collator.compare(a, b) }) {
            labels.add("CP:$t"); kinds.add(3); vals.add(t)
        }
        AlertDialog.Builder(this).setTitle("筛选").setItems(labels.toTypedArray()) { _, w ->
            filterKind = kinds[w]
            filterVal = vals[w]
            rebuild()
        }.setNegativeButton("关闭", null).show()
    }

    private fun statsDialog() {
        val s = Store.stats
        val msg = "累计收听:" + s.days.size + " 天\n" +
            "累计字数:" + String.format(Locale.US, "%.2f", s.readChars / 10000.0) + " 万字\n" +
            "累计时长:" + String.format(Locale.US, "%.1f", s.listenMs / 3600000.0) + " 小时"
        AlertDialog.Builder(this).setTitle("我的收听").setMessage(msg).setPositiveButton("好", null).show()
    }

    private fun editInfo(b: Book) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(8))
        fun field(hint: String, v: String): EditText {
            val e = EditText(this)
            e.hint = hint
            e.setText(v)
            e.setSingleLine()
            box.addView(e)
            return e
        }
        val eAuthor = field("作者", b.author)
        val eCp = field("CP", b.cp)
        val eTags = field("标签(用逗号或空格分隔)", b.tags.joinToString(","))
        val extraBox = LinearLayout(this)
        extraBox.orientation = LinearLayout.VERTICAL
        box.addView(extraBox)
        fun addRow(k: String, v: String) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            val ek = EditText(this)
            ek.hint = "字段名"
            ek.setText(k)
            ek.setSingleLine()
            ek.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            val ev = EditText(this)
            ev.hint = "内容"
            ev.setText(v)
            ev.setSingleLine()
            ev.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f)
            val del = TextView(this)
            del.text = "✕"
            del.textSize = 20f
            del.setPadding(dp(12), dp(8), dp(4), dp(8))
            del.setOnClickListener { extraBox.removeView(row) }
            row.addView(ek)
            row.addView(ev)
            row.addView(del)
            extraBox.addView(row)
        }
        for ((k, v) in b.extra) addRow(k, v)
        val add = Button(this)
        add.text = "＋ 添加自定义字段"
        add.setOnClickListener { addRow("", "") }
        box.addView(add)
        val sv = ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this).setTitle("编辑《${b.title}》").setView(sv)
            .setPositiveButton("保存") { _, _ ->
                b.author = eAuthor.text.toString().trim()
                b.cp = eCp.text.toString().trim()
                b.tags = eTags.text.toString().split(Regex("[,，、;；\\s]+")).filter { it.isNotBlank() }.distinct().toMutableList()
                val ex = LinkedHashMap<String, String>()
                for (i in 0 until extraBox.childCount) {
                    val row = extraBox.getChildAt(i) as LinearLayout
                    val k = (row.getChildAt(0) as EditText).text.toString().trim()
                    val v = (row.getChildAt(1) as EditText).text.toString().trim()
                    if (k.isNotEmpty()) ex[k] = v
                }
                b.extra = ex
                b.modified = System.currentTimeMillis()
                Store.save()
                rebuild()
            }.setNegativeButton("取消", null).show()
    }

    private fun openBook(b: Book, ch: Int, para: Int) {
        startActivity(
            Intent(this, ReaderActivity::class.java).putExtra("id", b.id).putExtra("ch", ch).putExtra("para", para)
        )
    }

    private fun input(title: String, init: String, ok: (String) -> Unit) {
        val et = EditText(this)
        et.setText(init)
        et.setSelectAllOnFocus(true)
        AlertDialog.Builder(this).setTitle(title).setView(et)
            .setPositiveButton("确定") { _, _ -> ok(et.text.toString()) }
            .setNegativeButton("取消", null).show()
    }

    private fun confirm(msg: String, ok: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg)
            .setPositiveButton("确定") { _, _ -> ok() }
            .setNegativeButton("取消", null).show()
    }

    private fun folderMenu(f: Folder) {
        AlertDialog.Builder(this).setTitle(f.name).setItems(arrayOf("重命名", "删除文件夹(书会回到书架)")) { _, w ->
            if (w == 0) {
                input("重命名文件夹", f.name) { n ->
                    if (n.isNotBlank()) {
                        f.name = n.trim()
                        Store.save()
                        rebuild()
                    }
                }
            } else {
                confirm("删除文件夹「${f.name}」?里面的书不会被删除。") {
                    for (b in Store.books) if (b.folderId == f.id) b.folderId = null
                    Store.folders.remove(f)
                    if (cur?.id == f.id) cur = null
                    Store.save()
                    rebuild()
                }
            }
        }.show()
    }

    private fun bookMenu(b: Book) {
        val items = arrayOf(if (b.favorite) "取消收藏" else "收藏", "重命名", "编辑作者 / CP / 标签", "移动到文件夹", "设置封面…", "移除封面", "删除")
        AlertDialog.Builder(this).setTitle(b.title).setItems(items) { _, w ->
            when (w) {
                0 -> {
                    b.favorite = !b.favorite
                    Store.save()
                    rebuild()
                }
                1 -> input("重命名", b.title) { n ->
                    if (n.isNotBlank()) {
                        b.title = n.trim()
                        Store.save()
                        rebuild()
                    }
                }
                2 -> editInfo(b)
                3 -> moveDialog(b)
                4 -> {
                    pendingCoverBook = b
                    pickCover.launch(arrayOf("image/*"))
                }
                5 -> {
                    File(Store.coversDir, b.cover).delete()
                    b.cover = ""
                    Covers.invalidate(b.id)
                    Store.save()
                    rebuild()
                }
                6 -> confirm("删除《${b.title}》?书签也会一起删除。") { deleteBook(b) }
            }
        }.show()
    }

    private fun moveDialog(b: Book) {
        val names = ArrayList<String>()
        names.add("书架(不放入文件夹)")
        for (f in Store.folders) names.add(f.name)
        AlertDialog.Builder(this).setTitle("移动到").setItems(names.toTypedArray()) { _, w ->
            b.folderId = if (w == 0) null else Store.folders[w - 1].id
            Store.save()
            rebuild()
        }.show()
    }

    private fun deleteBook(b: Book) {
        val s = SpeakService.instance
        if (s != null && s.book?.id == b.id) s.pause()
        Store.fileOf(b).delete()
        Store.books.remove(b)
        Store.bookmarks.removeAll { it.bookId == b.id }
        Store.save()
        rebuild()
    }

    private fun importUris(uris: List<Uri>, openFirst: Boolean) {
        val folderId = if (tab == 0) cur?.id else null
        Toast.makeText(this, "正在导入…", Toast.LENGTH_SHORT).show()
        Thread {
            val got = ArrayList<Book>()
            var skipped = 0
            for (u in uris) {
                val b = try {
                    Importer.copyIn(this, u, folderId)
                } catch (e: Exception) {
                    null
                }
                if (b != null) got.add(b) else skipped++
            }
            runOnUiThread {
                var n = 0
                var first: Book? = null
                for (b in got) {
                    val r = Store.addBook(b)
                    if (r === b) n++
                    if (first == null) first = r
                }
                rebuild()
                Toast.makeText(
                    this,
                    "已导入 $n 本" + (if (skipped > 0) ",$skipped 个不支持或失败(仅支持 epub / txt)" else ""),
                    Toast.LENGTH_LONG
                ).show()
                if (openFirst && first != null) openBook(first, -1, -1)
            }
        }.start()
    }

    private fun scanTree(uri: Uri) {
        Toast.makeText(this, "正在扫描,请稍候…", Toast.LENGTH_SHORT).show()
        Thread {
            val found = ArrayList<DocumentFile>()
            fun walk(d: DocumentFile, depth: Int) {
                if (depth > 8 || found.size > 2000) return
                for (f in d.listFiles()) {
                    if (f.isDirectory) {
                        walk(f, depth + 1)
                    } else {
                        val n = (f.name ?: "").lowercase()
                        if (n.endsWith(".epub") || n.endsWith(".txt")) found.add(f)
                    }
                }
            }
            val root = DocumentFile.fromTreeUri(this, uri)
            if (root != null) walk(root, 0)
            runOnUiThread { showScanResult(found) }
        }.start()
    }

    private fun showScanResult(found: List<DocumentFile>) {
        if (found.isEmpty()) {
            Toast.makeText(this, "没有找到 epub / txt 文件", Toast.LENGTH_LONG).show()
            return
        }
        val labels = Array(found.size) { (found[it].name ?: "?") + "  (" + (found[it].length() / 1024) + " KB)" }
        val checked = BooleanArray(found.size) { true }
        val dlg = AlertDialog.Builder(this).setTitle("找到 ${found.size} 个文档")
            .setMultiChoiceItems(labels, checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("导入所选") { _, _ ->
                val sel = found.indices.filter { checked[it] }.map { found[it].uri }
                if (sel.isNotEmpty()) importUris(sel, false)
            }
            .setNeutralButton("全选/全不选", null)
            .setNegativeButton("取消", null).create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val all = checked.all { it }
            for (i in checked.indices) {
                checked[i] = !all
                dlg.listView.setItemChecked(i, !all)
            }
        }
    }
}

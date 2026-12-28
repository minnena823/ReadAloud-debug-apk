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
        val mosaic: LinearLayout = v.findViewById(R.id.mosaic)
        val check: ImageView = v.findViewById(R.id.check)
    }

    private var tab = 0
    private var query = ""
    private var lastGrid: Boolean? = null
    private var page = 0
    private var sub = 0
    private var markColor = -1
    private var editMode = false
    private val selected = LinkedHashSet<String>()
    private var openFolder: Folder? = null
    private var pendingCoverBook: Book? = null
    private var measuring = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val collator: Collator = Collator.getInstance(Locale.CHINA)
    private val sortNames = arrayOf("手动顺序(置顶可调整)", "导入时间", "修改时间", "拼音顺序(书名)", "作者名称", "CP名称")
    private val rows = ArrayList<Row>()
    private val panelRows = ArrayList<Row>()

    private lateinit var shellRoot: LinearLayout
    private lateinit var rootFrame: FrameLayout
    private lateinit var header: LinearLayout
    private lateinit var editHeader: LinearLayout
    private lateinit var selAllTv: TextView
    private lateinit var countTv: TextView
    private lateinit var backBtn: ImageView
    private lateinit var titleTv: TextView
    private lateinit var searchBtn: ImageView
    private lateinit var plusBtn: ImageView
    private lateinit var searchRow: EditText
    private lateinit var chips: LinearLayout
    private lateinit var chipWeek: TextView
    private lateinit var subTabs: TabLayout
    private lateinit var markRow: LinearLayout
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private lateinit var playlistPage: PlaylistPage
    private lateinit var minePage: MinePage
    private lateinit var miniBar: LinearLayout
    private lateinit var miniCard: FrameLayout
    private lateinit var miniCover: ImageView
    private lateinit var miniTile: TextView
    private lateinit var miniTitle: TextView
    private lateinit var miniSub: TextView
    private lateinit var miniPrev: ImageView
    private lateinit var miniPlay: ImageView
    private lateinit var miniNext: ImageView
    private lateinit var divider: View
    private lateinit var nav: LinearLayout
    private lateinit var navIcons: List<ImageView>
    private lateinit var navLabels: List<TextView>
    private lateinit var editBar: LinearLayout
    private val editCells = ArrayList<LinearLayout>()
    private lateinit var panel: LinearLayout
    private lateinit var panelTitle: TextView
    private lateinit var panelEdit: TextView
    private lateinit var panelClose: ImageView
    private lateinit var panelList: RecyclerView
    private lateinit var panelEmpty: TextView
    private val adapter = RowAdapter(rows, false)
    private val panelAdapter = RowAdapter(panelRows, true)
    private var dragMoved = false
    private var lastMiniId: String? = null

    private val ticker = object : Runnable {
        override fun run() {
            updateMini()
            handler.postDelayed(this, 800)
        }
    }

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
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importUris(uris, false)
    }
    private val pickTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scanTree(uri)
    }

    private fun gridMode(): Boolean = Prefs.view == 0 && tab != 2 && tab >= 0

    inner class RowAdapter(private val data: List<Row>, private val inPanel: Boolean) : RecyclerView.Adapter<VH>() {
        override fun getItemViewType(position: Int): Int = if (inPanel || gridMode()) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(
                LayoutInflater.from(parent.context)
                    .inflate(if (viewType == 1) R.layout.item_grid else R.layout.item_row, parent, false)
            )

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val r = data[position]
            val grid = getItemViewType(position) == 1
            val ctx = h.itemView.context
            h.itemView.setBackgroundColor(if (inPanel) Pal.bg else Pal.bg)
            h.title.setTextColor(Pal.text)
            h.title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            h.sub.setTextColor(Pal.sub)
            h.star.visibility = View.GONE
            h.more.visibility = View.VISIBLE
            h.more.setOnClickListener(null)
            h.star.setOnClickListener(null)
            h.more.setImageResource(R.drawable.ic_more_v)
            h.more.setColorFilter(Pal.sub)
            h.check.visibility = View.GONE
            h.itemView.setOnLongClickListener(null)
            h.cover.visibility = View.GONE
            h.tile.visibility = View.VISIBLE
            h.mosaic.visibility = View.GONE
            if (grid) {
                val cols = 3
                val colW = (ctx.resources.displayMetrics.widthPixels - ctx.dp(24)) / cols - ctx.dp(16)
                val lp = h.card.layoutParams
                lp.height = (colW * 1.42f).toInt()
                h.card.layoutParams = lp
            }
            when (r) {
                is Row.F -> {
                    BookUi.bindFolder(ctx, h.card, h.tile, h.cover, h.mosaic, r.folder, grid)
                    h.title.text = r.folder.name
                    h.sub.text = "共" + r.count + "本"
                    h.more.setOnClickListener { folderMenu(r.folder) }
                    h.itemView.setOnClickListener { openFolderPanel(r.folder) }
                }
                is Row.B -> {
                    val b = r.book
                    BookUi.bindBook(ctx, h.card, h.tile, h.cover, h.mosaic, b, grid)
                    h.title.text = b.title
                    val folder = Store.folders.firstOrNull { it.id == b.folderId }
                    h.sub.text = if (grid) {
                        BookUi.progress(b) + (if (b.words >= 0) "\n" + BookUi.words(b.words) else "")
                    } else {
                        listOf(
                            BookUi.progress(b), BookUi.words(b.words), b.author, b.cp,
                            b.tags.joinToString(" ") { "#$it" },
                            if (folder != null && (query.isNotEmpty() || tab != 0)) folder.name else ""
                        ).filter { it.isNotEmpty() }.joinToString(" · ")
                    }
                    if (editMode) {
                        h.more.visibility = View.GONE
                        BookUi.setCheck(h.check, true, selected.contains(b.id))
                        h.itemView.setOnClickListener { toggleSel(b.id) }
                    } else {
                        h.star.visibility = View.VISIBLE
                        h.star.setImageResource(if (b.favorite) R.drawable.ic_star_fill else R.drawable.ic_star)
                        h.star.setColorFilter(if (b.favorite) 0xFFF5B301.toInt() else Pal.sub)
                        h.star.setOnClickListener {
                            b.favorite = !b.favorite
                            Store.save()
                            rebuild()
                        }
                        h.more.setOnClickListener { bookMenu(b) }
                        h.itemView.setOnClickListener { openBook(b, -1, -1) }
                        if (inPanel) {
                            h.itemView.setOnLongClickListener {
                                val clip = android.content.ClipData.newPlainText("book", b.id)
                                it.startDragAndDrop(clip, View.DragShadowBuilder(it), null, 0)
                                true
                            }
                        }
                    }
                }
                is Row.M -> {
                    val col = BM.colors[r.mark.color.coerceIn(0, BM.colors.size - 1)]
                    h.tile.visibility = View.GONE
                    h.card.background = Pal.round((col and 0x00FFFFFF) or 0x66000000, ctx.dp(4).toFloat())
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

    private var hoverRow: Row? = null
    private var hoverView: View? = null
    private var mergeReady = false
    private val dwellRun = Runnable {
        mergeReady = true
        hoverView?.setBackgroundColor(Pal.hl)
        hoverView?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    private fun clearHover() {
        handler.removeCallbacks(dwellRun)
        hoverView?.setBackgroundColor(Pal.bg)
        hoverView = null
        hoverRow = null
        mergeReady = false
    }

    private fun reorderBook(src: Book, target: Book) {
        val srcPos = rows.indexOfFirst { it is Row.B && it.book.id == src.id }
        val tgtPos = rows.indexOfFirst { it is Row.B && it.book.id == target.id }
        Store.books.remove(src)
        val tIdx = Store.books.indexOf(target)
        if (tIdx < 0) {
            Store.books.add(0, src)
        } else {
            Store.books.add(if (srcPos < tgtPos) tIdx + 1 else tIdx, src)
        }
        Store.save()
        rebuild()
    }

    private val touch = ItemTouchHelper(object : ItemTouchHelper.Callback() {
        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
            val pos = vh.bindingAdapterPosition
            val ok = tab == 0 && !editMode && query.isEmpty() && pos in rows.indices && rows[pos] is Row.B
            val dirs = if (gridMode()) {
                ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
            } else {
                ItemTouchHelper.UP or ItemTouchHelper.DOWN
            }
            return if (ok) ItemTouchHelper.Callback.makeMovementFlags(dirs, 0) else 0
        }

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean = false
        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
        override fun isLongPressDragEnabled(): Boolean = true

        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(vh, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                dragMoved = false
                clearHover()
            }
        }

        override fun onChildDraw(
            c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
            dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
        ) {
            super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
            if (actionState != ItemTouchHelper.ACTION_STATE_DRAG || !isCurrentlyActive) return
            if (Math.abs(dX) > dp(10) || Math.abs(dY) > dp(10)) dragMoved = true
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
            if (row !== hoverRow) {
                handler.removeCallbacks(dwellRun)
                hoverView?.setBackgroundColor(Pal.bg)
                mergeReady = false
                hoverRow = if (row is Row.F || row is Row.B) row else null
                hoverView = if (hoverRow != null) found else null
                when (hoverRow) {
                    is Row.F -> hoverView?.setBackgroundColor(Pal.hl)
                    is Row.B -> {
                        hoverView?.setBackgroundColor(Pal.card)
                        handler.postDelayed(dwellRun, 600)
                    }
                    else -> {}
                }
            }
        }

        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            val d = hoverRow
            val ready = mergeReady
            clearHover()
            val r = rows.getOrNull(vh.bindingAdapterPosition)
            if (r is Row.B) {
                val b = r.book
                when {
                    d is Row.F -> rv.post {
                        Store.moveToFolder(b, d.folder.id)
                        Store.save()
                        rebuild()
                        Toast.makeText(this@MainActivity, "已放入「" + d.folder.name + "」", Toast.LENGTH_SHORT).show()
                    }
                    d is Row.B && d.book.id != b.id && ready -> rv.post { mergeDialog(b, d.book) }
                    d is Row.B && d.book.id != b.id -> rv.post {
                        if (Prefs.sort == 0) {
                            reorderBook(b, d.book)
                        } else {
                            Toast.makeText(this@MainActivity, "切换到「手动顺序」排序后,才能拖动调整位置", Toast.LENGTH_SHORT).show()
                        }
                    }
                    !dragMoved -> rv.post { enterEdit(b.id) }
                }
            }
        }
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildShell()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    editMode -> exitEdit()
                    openFolder != null -> closePanel()
                    page == 1 && sub == 0 && playlistPage.back() -> {}
                    searchRow.visibility == View.VISIBLE -> searchBtn.performClick()
                    page != 0 -> showPage(0)
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
        addOnNewIntentListener { handleIntent(it) }
        showPage(0)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        rebuild()
        if (page == 2) minePage.refresh()
        if (page == 1 && sub == 0) playlistPage.refresh()
        measureMissing()
        scanCovers()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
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

    // ---------- shell ----------
    private fun textBtn(t: String, size: Float = 13f, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setPadding(dp(10), dp(8), dp(10), dp(8))
        v.setOnClickListener { click() }
        return v
    }

    private fun buildShell() {
        val shell = LinearLayout(this)
        shell.orientation = LinearLayout.VERTICAL
        shellRoot = shell

        header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), dp(16), dp(8), dp(4))
        backBtn = icon(R.drawable.ic_back, Pal.text, 44)
        backBtn.setPadding(dp(10), dp(10), dp(10), dp(10))
        backBtn.visibility = View.GONE
        backBtn.setOnClickListener { playlistPage.back() }
        header.addView(backBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        titleTv = TextView(this)
        titleTv.textSize = 26f
        titleTv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        titleTv.letterSpacing = 0.02f
        titleTv.maxLines = 1
        titleTv.ellipsize = android.text.TextUtils.TruncateAt.END
        titleTv.setPadding(dp(12), 0, 0, 0)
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
        header.addView(searchBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        plusBtn = icon(R.drawable.ic_add, Pal.text, 44)
        plusBtn.setPadding(dp(10), dp(10), dp(10), dp(10))
        plusBtn.setOnClickListener {
            if (page == 1 && sub == 0 && playlistPage.cur != null) playlistPage.menu(it) else showPlusMenu(it)
        }
        header.addView(plusBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        shell.addView(header)

        editHeader = LinearLayout(this)
        editHeader.orientation = LinearLayout.HORIZONTAL
        editHeader.gravity = Gravity.CENTER_VERTICAL
        editHeader.setPadding(dp(8), dp(22), dp(8), dp(12))
        editHeader.visibility = View.GONE
        selAllTv = textBtn("全选", 15f) { toggleSelectAll() }
        editHeader.addView(selAllTv)
        countTv = TextView(this)
        countTv.textSize = 16f
        countTv.gravity = Gravity.CENTER
        editHeader.addView(countTv, LinearLayout.LayoutParams(0, -2, 1f))
        editHeader.addView(textBtn("取消", 15f) { exitEdit() }.also { it.tag = "cancel" })
        shell.addView(editHeader)

        searchRow = EditText(this)
        searchRow.hint = "搜索书名 / 作者 / CP / 标签 / 书签"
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
        shell.addView(searchRow)

        chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        chips.gravity = Gravity.CENTER_VERTICAL
        chips.setPadding(dp(12), 0, dp(12), dp(4))
        chipWeek = textBtn("本周读 0 分钟") { showPage(2) }
        chips.addView(chipWeek)
        chips.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        chips.addView(textBtn("排序") { sortDialog() })
        chips.addView(textBtn("编辑") { enterEdit(null) })
        shell.addView(chips)

        subTabs = TabLayout(this)
        subTabs.tabMode = TabLayout.MODE_FIXED
        subTabs.setSelectedTabIndicatorHeight(dp(2))
        subTabs.tabRippleColor = null
        for (n in listOf("书单", "收藏", "书签", "最近阅读")) subTabs.addTab(subTabs.newTab().setText(n))
        subTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                sub = t.position
                showPage(1)
            }

            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        shell.addView(subTabs)
        markRow = LinearLayout(this)
        markRow.setPadding(dp(12), dp(4), dp(12), 0)
        markRow.visibility = View.GONE
        shell.addView(markRow)

        val host = FrameLayout(this)
        list = RecyclerView(this)
        list.setPadding(dp(12), dp(4), dp(12), dp(16))
        list.clipToPadding = false
        list.adapter = adapter
        touch.attachToRecyclerView(list)
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        list.addOnItemTouchListener(
            DragSelect(slop, { p -> (rows.getOrNull(p) as? Row.B)?.book?.id }, { editMode }, selected, { updateEditUi() })
        )
        list.setOnDragListener { _, e ->
            when (e.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> e.clipDescription?.label?.toString() == "book"
                android.view.DragEvent.ACTION_DROP -> {
                    val id = e.clipData?.getItemAt(0)?.text?.toString()
                    if (id != null) dropToShelf(id, e.x, e.y)
                    true
                }
                else -> true
            }
        }
        host.addView(list, FrameLayout.LayoutParams(-1, -1))
        empty = TextView(this)
        empty.gravity = Gravity.CENTER
        empty.textSize = 15f
        empty.setPadding(dp(24), dp(24), dp(24), dp(24))
        empty.setLineSpacing(0f, 1.3f)
        host.addView(empty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        playlistPage = PlaylistPage(this)
        playlistPage.onDetail = { updateHeader() }
        host.addView(playlistPage.view, FrameLayout.LayoutParams(-1, -1))
        minePage = MinePage(this, { toggleOverlayPref() }, { applyAll() })
        host.addView(minePage.view, FrameLayout.LayoutParams(-1, -1))
        shell.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))

        buildMini()
        shell.addView(miniBar)
        divider = View(this)
        shell.addView(divider, LinearLayout.LayoutParams(-1, 1))
        nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        val ics = ArrayList<ImageView>()
        val labs = ArrayList<TextView>()
        val res = listOf(R.drawable.ic_shelf, R.drawable.ic_headset, R.drawable.ic_user)
        for ((i, n) in listOf("书架", "书单", "我的").withIndex()) {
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
        shell.addView(nav)
        buildEditBar()
        shell.addView(editBar)

        rootFrame = FrameLayout(this)
        rootFrame.addView(shell, FrameLayout.LayoutParams(-1, -1))
        buildPanel()
        val plp = FrameLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.62f).toInt(), Gravity.BOTTOM)
        rootFrame.addView(panel, plp)
        setContentView(rootFrame)
    }

    private fun buildMini() {
        miniBar = LinearLayout(this)
        miniBar.orientation = LinearLayout.HORIZONTAL
        miniBar.gravity = Gravity.CENTER_VERTICAL
        miniBar.setPadding(dp(16), dp(8), dp(8), dp(8))
        miniBar.visibility = View.GONE
        miniCard = FrameLayout(this)
        miniCover = ImageView(this)
        miniCover.scaleType = ImageView.ScaleType.CENTER_CROP
        miniTile = TextView(this)
        miniTile.gravity = Gravity.CENTER
        miniTile.textSize = 12f
        miniCard.addView(miniTile, FrameLayout.LayoutParams(-1, -1))
        miniCard.addView(miniCover, FrameLayout.LayoutParams(-1, -1))
        miniCard.clipToOutline = true
        miniBar.addView(miniCard, LinearLayout.LayoutParams(dp(42), dp(56)))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(12), 0, dp(8), 0)
        miniTitle = TextView(this)
        miniTitle.textSize = 14f
        miniTitle.maxLines = 1
        miniTitle.ellipsize = android.text.TextUtils.TruncateAt.END
        miniSub = TextView(this)
        miniSub.textSize = 12f
        miniSub.maxLines = 1
        miniSub.ellipsize = android.text.TextUtils.TruncateAt.END
        col.addView(miniTitle)
        col.addView(miniSub)
        miniBar.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        miniPrev = icon(R.drawable.ic_prev, Pal.text, 40)
        miniPlay = icon(R.drawable.ic_play, Pal.text, 40)
        miniNext = icon(R.drawable.ic_next, Pal.text, 40)
        for (v in listOf(miniPrev, miniPlay, miniNext)) {
            v.setPadding(dp(9), dp(9), dp(9), dp(9))
            miniBar.addView(v, LinearLayout.LayoutParams(dp(40), dp(40)))
        }
        val open = View.OnClickListener {
            SpeakService.instance?.book?.let { openBook(it, -1, -1) }
        }
        miniCard.setOnClickListener(open)
        col.setOnClickListener(open)
        miniPlay.setOnClickListener { SpeakService.instance?.toggle() }
        miniPrev.setOnClickListener {
            val s = SpeakService.instance ?: return@setOnClickListener
            if (s.plActive) s.plPrev() else s.gotoChapter(s.chapter - 1)
        }
        miniNext.setOnClickListener {
            val s = SpeakService.instance ?: return@setOnClickListener
            if (s.plActive) s.plNext() else s.gotoChapter(s.chapter + 1)
        }
    }

    private fun updateMini() {
        val s = SpeakService.instance
        val b = s?.book
        val show = page == 1 && !editMode && s != null && b != null && openFolder == null
        miniBar.visibility = if (show) View.VISIBLE else View.GONE
        if (!show || s == null || b == null) return
        miniBar.setBackgroundColor(Pal.bg)
        miniTitle.setTextColor(Pal.text)
        miniSub.setTextColor(Pal.sub)
        miniTitle.text = b.title
        miniSub.text = (if (b.author.isNotEmpty()) b.author + " · " else "") + (s.content?.titles?.getOrNull(s.chapter) ?: "")
        val bmp = Covers.load(b)
        miniCard.background = Pal.round(Pal.card, dp(6).toFloat())
        if (bmp != null) {
            miniCover.setImageBitmap(bmp)
            miniCover.visibility = View.VISIBLE
            miniTile.visibility = View.GONE
        } else {
            miniCover.visibility = View.GONE
            miniTile.visibility = View.VISIBLE
            miniTile.setTextColor(Pal.sub)
            miniTile.text = b.title.take(2)
        }
        for (v in listOf(miniPrev, miniPlay, miniNext)) v.setColorFilter(Pal.text)
        miniPlay.setImageResource(if (s.playing) R.drawable.ic_pause else R.drawable.ic_play)
        val id = s.plCurrentId() ?: b.id
        if (id != lastMiniId) {
            lastMiniId = id
            if (sub == 0) playlistPage.refreshMarks()
        }
    }

    private fun buildEditBar() {
        editBar = LinearLayout(this)
        editBar.orientation = LinearLayout.VERTICAL
        editBar.visibility = View.GONE
        val specs = listOf(
            Triple(R.drawable.ic_pin, "置顶", { actPin() }),
            Triple(R.drawable.ic_addlist, "加入书单", { actAddToList() }),
            Triple(R.drawable.ic_folder, "移动至", { actMove() }),
            Triple(R.drawable.ic_share, "分享", { actShare() }),
            Triple(R.drawable.ic_trash, "删除", { actDelete() }),
            Triple(R.drawable.ic_more, "更多", { actMore() })
        )
        for (r in 0..1) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for (c in 0..2) {
                val (res, label, fn) = specs[r * 3 + c]
                val cell = LinearLayout(this)
                cell.orientation = LinearLayout.VERTICAL
                cell.gravity = Gravity.CENTER
                cell.setPadding(0, dp(12), 0, dp(12))
                cell.tag = res
                cell.addView(icon(res, Pal.text, 24), LinearLayout.LayoutParams(dp(24), dp(24)))
                val t = TextView(this)
                t.text = label
                t.textSize = 12f
                t.gravity = Gravity.CENTER
                t.setPadding(0, dp(4), 0, 0)
                cell.addView(t)
                cell.setOnClickListener { if (selected.isNotEmpty()) fn() }
                row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
                editCells.add(cell)
            }
            editBar.addView(row)
        }
    }

    private fun buildPanel() {
        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.visibility = View.GONE
        panel.elevation = dp(16).toFloat()
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(20), dp(10), dp(8), dp(4))
        panelTitle = TextView(this)
        panelTitle.textSize = 17f
        panelTitle.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        panelTitle.setOnClickListener { openFolder?.let { f -> folderMenu(f) } }
        top.addView(panelTitle, LinearLayout.LayoutParams(0, -2, 1f))
        panelEdit = textBtn("编辑", 14f) { if (editMode) exitEdit() else enterEdit(null) }
        top.addView(panelEdit)
        panelClose = icon(R.drawable.ic_close, Pal.text, 40)
        panelClose.setPadding(dp(10), dp(10), dp(10), dp(10))
        panelClose.setOnClickListener { closePanel() }
        top.addView(panelClose, LinearLayout.LayoutParams(dp(40), dp(40)))
        panel.addView(top)
        val fl = FrameLayout(this)
        panelList = RecyclerView(this)
        panelList.layoutManager = GridLayoutManager(this, 3)
        panelList.adapter = panelAdapter
        panelList.setPadding(dp(12), dp(4), dp(12), dp(16))
        panelList.clipToPadding = false
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        panelList.addOnItemTouchListener(
            DragSelect(slop, { p -> (panelRows.getOrNull(p) as? Row.B)?.book?.id }, { editMode }, selected, { updateEditUi() })
        )
        fl.addView(panelList, FrameLayout.LayoutParams(-1, -1))
        panelEmpty = TextView(this)
        panelEmpty.text = "文件夹是空的\n把书拖到文件夹上即可放入"
        panelEmpty.gravity = Gravity.CENTER
        panelEmpty.setLineSpacing(0f, 1.3f)
        fl.addView(panelEmpty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        panel.addView(fl, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.setOnDragListener { _, e ->
            when (e.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> e.clipDescription?.label?.toString() == "book"
                android.view.DragEvent.ACTION_DROP -> {
                    val id = e.clipData?.getItemAt(0)?.text?.toString()
                    if (id != null && !editMode) enterEdit(id)
                    true
                }
                else -> true
            }
        }
    }

    // ---------- pages ----------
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
        if (p != 0) searchRow.visibility = View.GONE
        if (editMode && p != 0) exitEdit()
        if (p == 1 && sub == 0) playlistPage.refresh()
        if (p == 2) minePage.refresh()
        rebuild()
    }

    private fun updateHeader() {
        val detail = page == 1 && sub == 0 && playlistPage.cur != null
        titleTv.text = when (page) {
            0 -> "书架"
            1 -> if (detail) playlistPage.cur!!.name else "书单"
            else -> "我的"
        }
        backBtn.visibility = if (detail) View.VISIBLE else View.GONE
        searchBtn.visibility = if (page == 0 || (page == 1 && sub > 0)) View.VISIBLE else View.GONE
        plusBtn.visibility = if (page == 0 || (page == 1 && sub == 0)) View.VISIBLE else View.GONE
        plusBtn.setImageResource(if (detail) R.drawable.ic_more else R.drawable.ic_add)
        subTabs.visibility = if (page == 1 && !detail) View.VISIBLE else View.GONE
        markRow.visibility = if (page == 1 && sub == 2) View.VISIBLE else View.GONE
        chips.visibility = if (page == 0 && !editMode) View.VISIBLE else View.GONE
        val showList = page == 0 || (page == 1 && sub > 0)
        list.visibility = if (showList) View.VISIBLE else View.GONE
        playlistPage.view.visibility = if (page == 1 && sub == 0) View.VISIBLE else View.GONE
        minePage.view.visibility = if (page == 2) View.VISIBLE else View.GONE
        header.visibility = if (editMode) View.GONE else View.VISIBLE
        editHeader.visibility = if (editMode) View.VISIBLE else View.GONE
        nav.visibility = if (editMode) View.GONE else View.VISIBLE
        divider.visibility = if (editMode) View.GONE else View.VISIBLE
        editBar.visibility = if (editMode) View.VISIBLE else View.GONE
        updateMini()
    }

    private fun showPlusMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        if (page == 0) {
            pm.menu.add(0, 1, 0, "切换 网格/列表 视图")
            pm.menu.add(0, 2, 1, "导入文件")
            pm.menu.add(0, 3, 2, "扫描文件夹并导入")
            pm.menu.add(0, 4, 3, "新建文件夹")
        } else {
            pm.menu.add(0, 5, 0, "新建书单")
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
        setBars(Pal.bg, !Prefs.night)
        rootFrame.setBackgroundColor(Pal.bg)
        shellRoot.setBackgroundColor(Pal.bg)
        list.setBackgroundColor(Pal.bg)
        empty.setTextColor(Pal.sub)
        titleTv.setTextColor(Pal.text)
        searchBtn.setColorFilter(Pal.text)
        plusBtn.setColorFilter(Pal.text)
        backBtn.setColorFilter(Pal.text)
        searchRow.setTextColor(Pal.text)
        searchRow.setHintTextColor(Pal.sub)
        chipWeek.setTextColor(Pal.sub)
        for (i in 1 until chips.childCount) (chips.getChildAt(i) as? TextView)?.setTextColor(Pal.sub)
        subTabs.setBackgroundColor(Pal.bg)
        subTabs.setTabTextColors(Pal.sub, Pal.text)
        subTabs.setSelectedTabIndicatorColor(Pal.accent)
        divider.setBackgroundColor(Pal.line)
        for (i in navIcons.indices) {
            val c = if (i == page) Pal.accent else Pal.sub
            navIcons[i].setColorFilter(c)
            navLabels[i].setTextColor(c)
        }
        editHeader.setBackgroundColor(Pal.bg)
        selAllTv.setTextColor(Pal.accent)
        countTv.setTextColor(Pal.text)
        (editHeader.findViewWithTag<View>("cancel") as? TextView)?.setTextColor(Pal.accent)
        editBar.setBackgroundColor(Pal.bg)
        for (cell in editCells) {
            val red = cell.tag == R.drawable.ic_trash
            val col = if (red) 0xFFE53935.toInt() else Pal.text
            (cell.getChildAt(0) as? ImageView)?.setColorFilter(col)
            (cell.getChildAt(1) as? TextView)?.setTextColor(col)
        }
        val gp = android.graphics.drawable.GradientDrawable()
        gp.setColor(Pal.bg)
        val r = dp(18).toFloat()
        gp.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        panel.background = gp
        panelTitle.setTextColor(Pal.text)
        panelEdit.setTextColor(Pal.accent)
        panelClose.setColorFilter(Pal.text)
        panelEmpty.setTextColor(Pal.sub)
        panelList.setBackgroundColor(Pal.bg)
    }

    // ---------- rebuild ----------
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

    fun rebuild() {
        if (openFolder != null && Store.folders.none { it.id == openFolder!!.id }) closePanel()
        val g = gridMode()
        if (lastGrid != g) {
            list.layoutManager = if (g) GridLayoutManager(this, 3) else LinearLayoutManager(this)
            lastGrid = g
        }
        rows.clear()
        val q = query.trim().lowercase()
        when (tab) {
            0 -> {
                if (q.isNotEmpty()) {
                    for (f in Store.folders) if (f.name.lowercase().contains(q)) rows.add(Row.F(f, countIn(f)))
                    for (b in sorted(Store.books.filter { matchQuery(it, q) })) rows.add(Row.B(b))
                } else {
                    for (f in Store.folders) rows.add(Row.F(f, countIn(f)))
                    for (b in sorted(Store.books.filter { it.folderId == null })) rows.add(Row.B(b))
                }
            }
            1 -> for (b in sorted(Store.books.filter { it.favorite && (q.isEmpty() || matchQuery(it, q)) })) rows.add(Row.B(b))
            2 -> {
                markRow.removeAllViews()
                markRow.addView(colorFilterRow(markColor, Pal.text, Pal.accent) {
                    markColor = it
                    rebuild()
                })
                for (m in Store.bookmarks.filter { markColor < 0 || it.color == markColor }.sortedByDescending { it.time }) {
                    val bk = Store.books.firstOrNull { it.id == m.bookId }
                    if (q.isNotEmpty() && !(m.note.lowercase().contains(q) || m.memo.lowercase().contains(q) ||
                            (bk?.title ?: "").lowercase().contains(q))
                    ) continue
                    rows.add(Row.M(m, bk))
                }
            }
            3 -> {
                for (b in Store.books.filter { it.lastRead > 0 && (q.isEmpty() || matchQuery(it, q)) }
                    .sortedByDescending { it.lastRead }.take(60)) rows.add(Row.B(b))
            }
        }
        applyPal()
        adapter.notifyDataSetChanged()
        empty.visibility = if (rows.isEmpty() && list.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        empty.text = when (tab) {
            1 -> "还没有收藏\n点书下方的星标收藏"
            2 -> "还没有书签\n阅读时长按选中文字即可添加"
            3 -> "还没有阅读记录"
            else -> if (q.isNotEmpty()) "没有找到相关的书" else "这里还没有书\n点右上角「＋」导入文件"
        }
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = java.util.Calendar.getInstance()
        var week = 0L
        for (i in 0 until 7) {
            week += Store.stats.dailyMs[fmt.format(cal.time)] ?: 0L
            cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
        }
        chipWeek.text = "本周读 " + (week / 60000) + " 分钟"
        refreshPanel()
        updateHeader()
        updateEditUi()
    }

    // ---------- folder panel ----------
    private fun openFolderPanel(f: Folder) {
        openFolder = f
        panel.visibility = View.VISIBLE
        refreshPanel()
    }

    private fun closePanel() {
        openFolder = null
        panel.visibility = View.GONE
        if (editMode) exitEdit()
    }

    private fun refreshPanel() {
        val f = openFolder ?: return
        val live = Store.folders.firstOrNull { it.id == f.id }
        if (live == null) {
            closePanel()
            return
        }
        panelTitle.text = live.name + "  ·  " + countIn(live) + "本"
        panelRows.clear()
        for (b in sorted(Store.folderBooks(live.id).sortedByDescending { it.folderAt })) panelRows.add(Row.B(b))
        panelAdapter.notifyDataSetChanged()
        panelEmpty.visibility = if (panelRows.isEmpty()) View.VISIBLE else View.GONE
        panelEdit.text = if (editMode) "完成" else "编辑"
    }

    private fun dropToShelf(id: String, x: Float, y: Float) {
        val b = Store.books.firstOrNull { it.id == id } ?: return
        val v = list.findChildViewUnder(x, y)
        val pos = if (v != null) list.getChildAdapterPosition(v) else -1
        val row = rows.getOrNull(pos)
        when {
            row is Row.F -> {
                Store.moveToFolder(b, row.folder.id)
                Toast.makeText(this, "已放入「" + row.folder.name + "」", Toast.LENGTH_SHORT).show()
            }
            row is Row.B && row.book.id != b.id -> {
                mergeDialog(b, row.book)
                return
            }
            else -> {
                Store.moveToFolder(b, null)
                Toast.makeText(this, "已移出文件夹", Toast.LENGTH_SHORT).show()
            }
        }
        Store.save()
        rebuild()
    }

    private fun mergeDialog(a: Book, b: Book) {
        input("新建文件夹", "新建文件夹") { name ->
            val f = Folder(UUID.randomUUID().toString(), name.trim().ifEmpty { "新建文件夹" })
            Store.folders.add(f)
            Store.moveToFolder(a, f.id)
            Store.moveToFolder(b, f.id)
            Store.save()
            rebuild()
            openFolderPanel(f)
        }
    }

    private fun moveBooks(bs: List<Book>, fid: String?) {
        for (b in bs) Store.moveToFolder(b, fid)
        Store.save()
        rebuild()
    }

    // ---------- edit mode ----------
    private fun selectableIds(): List<String> =
        if (openFolder != null) panelRows.mapNotNull { (it as? Row.B)?.book?.id }
        else rows.mapNotNull { (it as? Row.B)?.book?.id }

    private fun enterEdit(first: String?) {
        editMode = true
        selected.clear()
        if (first != null) selected.add(first)
        rebuild()
    }

    private fun exitEdit() {
        editMode = false
        selected.clear()
        rebuild()
    }

    private fun toggleSel(id: String) {
        if (!selected.add(id)) selected.remove(id)
        updateEditUi()
    }

    private fun toggleSelectAll() {
        val all = selectableIds()
        if (selected.containsAll(all) && all.isNotEmpty()) selected.clear() else selected.addAll(all)
        updateEditUi()
    }

    private fun updateEditUi() {
        if (!editMode) return
        countTv.text = if (selected.isEmpty()) "请选择书籍" else "已选择" + selected.size + "本书"
        val all = selectableIds()
        selAllTv.text = if (all.isNotEmpty() && selected.containsAll(all)) "取消全选" else "全选"
        for (cell in editCells) cell.alpha = if (selected.isEmpty()) 0.35f else 1f
        adapter.notifyDataSetChanged()
        panelAdapter.notifyDataSetChanged()
    }

    private fun selBooks(): List<Book> = Store.books.filter { selected.contains(it.id) }

    private fun actPin() {
        val bs = selBooks()
        Store.books.removeAll(bs)
        Store.books.addAll(0, bs)
        if (Prefs.sort != 0) {
            Prefs.sort = 0
            Toast.makeText(this, "已置顶,书架切换为手动顺序", Toast.LENGTH_SHORT).show()
        }
        Store.save()
        exitEdit()
    }

    private fun actAddToList() {
        val names = ArrayList<String>()
        for (p in Store.playlists) names.add(p.name)
        names.add("＋ 新建书单…")
        AlertDialog.Builder(this).setTitle("加入书单").setItems(names.toTypedArray()) { _, w ->
            val ids = selBooks().map { it.id }
            if (w == Store.playlists.size) {
                input("新建书单", "") { n ->
                    if (n.isNotBlank()) {
                        val p = Playlist(UUID.randomUUID().toString(), n.trim())
                        p.items.addAll(ids)
                        Store.playlists.add(p)
                        Store.save()
                        Toast.makeText(this, "已加入「" + p.name + "」", Toast.LENGTH_SHORT).show()
                        exitEdit()
                    }
                }
            } else {
                val p = Store.playlists[w]
                var n = 0
                for (id in ids) if (!p.items.contains(id)) {
                    p.items.add(id)
                    n++
                }
                Store.save()
                Toast.makeText(this, "已加入「" + p.name + "」" + n + " 本", Toast.LENGTH_SHORT).show()
                exitEdit()
            }
        }.setNegativeButton("取消", null).show()
    }

    private fun actMove() {
        val names = ArrayList<String>()
        names.add("书架(移出文件夹)")
        for (f in Store.folders) names.add(f.name)
        names.add("＋ 新建文件夹…")
        AlertDialog.Builder(this).setTitle("移动至").setItems(names.toTypedArray()) { _, w ->
            val bs = selBooks()
            when {
                w == 0 -> {
                    moveBooks(bs, null)
                    exitEdit()
                }
                w == names.size - 1 -> input("新建文件夹", "新建文件夹") { n ->
                    val f = Folder(UUID.randomUUID().toString(), n.trim().ifEmpty { "新建文件夹" })
                    Store.folders.add(f)
                    moveBooks(bs, f.id)
                    exitEdit()
                }
                else -> {
                    moveBooks(bs, Store.folders[w - 1].id)
                    exitEdit()
                }
            }
        }.setNegativeButton("取消", null).show()
    }

    private fun actShare() {
        val bs = selBooks()
        if (bs.isEmpty()) return
        try {
            val uris = ArrayList<Uri>()
            for (b in bs) uris.add(androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", Store.fileOf(b)))
            val send = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
            send.type = when {
                bs.all { b -> b.type == "epub" } -> "application/epub+zip"
                bs.all { b -> b.type != "epub" } -> "text/plain"
                else -> "*/*"
            }
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "分享"))
        } catch (e: Exception) {
            Toast.makeText(this, "分享失败:" + (e.message ?: ""), Toast.LENGTH_SHORT).show()
        }
    }

    private fun actDelete() {
        val bs = selBooks()
        confirm("删除选中的 ${bs.size} 本书?文件和书签都会删除。") {
            for (b in bs) Store.deleteBook(b)
            Store.save()
            exitEdit()
        }
    }

    private fun actMore() {
        val bs = selBooks()
        if (bs.size == 1) {
            val b = bs[0]
            AlertDialog.Builder(this).setTitle(b.title)
                .setItems(arrayOf("信息", "重命名", "编辑作者 / CP / 标签", "设置封面…", "移除封面")) { _, w ->
                    when (w) {
                        0 -> infoDialog(b)
                        1 -> input("重命名", b.title) { n ->
                            if (n.isNotBlank()) {
                                b.title = n.trim()
                                Store.save()
                                exitEdit()
                            }
                        }
                        2 -> editInfo(b)
                        3 -> {
                            pendingCoverBook = b
                            pickCover.launch(arrayOf("image/*"))
                        }
                        else -> removeCover(b)
                    }
                }.show()
        } else {
            batchEdit(bs)
        }
    }

    private fun removeCover(b: Book) {
        if (b.cover.isNotEmpty()) File(Store.coversDir, b.cover).delete()
        b.cover = ""
        Covers.invalidate(b.id)
        Store.save()
        rebuild()
    }

    private fun batchEdit(bs: List<Book>) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(8))
        val a = EditText(this)
        a.hint = "作者(留空则不改)"
        val c = EditText(this)
        c.hint = "CP(留空则不改)"
        val t = EditText(this)
        t.hint = "追加标签(逗号或空格分隔)"
        for (e in listOf(a, c, t)) {
            e.setSingleLine()
            box.addView(e)
        }
        AlertDialog.Builder(this).setTitle("批量编辑 ${bs.size} 本").setView(box)
            .setPositiveButton("应用") { _, _ ->
                val tags = t.text.toString().split(Regex("[,，、;；\\s]+")).filter { it.isNotBlank() }
                for (b in bs) {
                    if (a.text.isNotBlank()) b.author = a.text.toString().trim()
                    if (c.text.isNotBlank()) b.cp = c.text.toString().trim()
                    for (x in tags) if (!b.tags.contains(x)) b.tags.add(x)
                    b.modified = System.currentTimeMillis()
                }
                Store.save()
                exitEdit()
            }.setNegativeButton("取消", null).show()
    }


    // ---------- dialogs ----------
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

    private fun folderMenu(f: Folder) {
        AlertDialog.Builder(this).setTitle(f.name)
            .setItems(arrayOf("打开", "重命名", "仅删除文件夹(书会回到书架)", "删除文件夹和里面的书")) { _, w ->
                when (w) {
                    0 -> openFolderPanel(f)
                    1 -> input("重命名文件夹", f.name) { n ->
                        if (n.isNotBlank()) {
                            f.name = n.trim()
                            Store.save()
                            rebuild()
                        }
                    }
                    2 -> confirm("仅删除文件夹「${f.name}」?里面的书会回到书架,不会被删除。") {
                        for (b in Store.books) if (b.folderId == f.id) Store.moveToFolder(b, null)
                        Store.folders.remove(f)
                        if (openFolder?.id == f.id) closePanel()
                        Store.save()
                        rebuild()
                    }
                    else -> {
                        val inside = Store.folderBooks(f.id)
                        if (inside.isEmpty()) {
                            Store.folders.remove(f)
                            if (openFolder?.id == f.id) closePanel()
                            Store.save()
                            rebuild()
                        } else {
                            AlertDialog.Builder(this).setTitle("删除文件夹和里面的书?")
                                .setMessage("文件夹「${f.name}」里的 ${inside.size} 本书会被彻底删除,文件和书签也会一起删除,无法恢复。")
                                .setPositiveButton("继续") { _, _ ->
                                    AlertDialog.Builder(this).setTitle("再确认一次")
                                        .setMessage("真的要删除这 ${inside.size} 本书吗?")
                                        .setPositiveButton("彻底删除") { _, _ ->
                                            for (b in inside) Store.deleteBook(b)
                                            Store.folders.remove(f)
                                            if (openFolder?.id == f.id) closePanel()
                                            Store.save()
                                            rebuild()
                                        }.setNegativeButton("取消", null).show()
                                }.setNegativeButton("取消", null).show()
                        }
                    }
                }
            }.show()
    }

    private fun infoDialog(b: Book) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(12), dp(24), dp(8))
        val bmp = Covers.load(b)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        val card = FrameLayout(this)
        card.background = Pal.round(Pal.card, dp(6).toFloat())
        card.clipToOutline = true
        if (bmp != null) {
            val iv = ImageView(this)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.setImageBitmap(bmp)
            card.addView(iv, FrameLayout.LayoutParams(-1, -1))
        } else {
            val t = TextView(this)
            t.text = b.title
            t.textSize = 11f
            t.gravity = Gravity.CENTER
            t.setTextColor(Pal.sub)
            t.setPadding(dp(6), dp(6), dp(6), dp(6))
            card.addView(t, FrameLayout.LayoutParams(-1, -1))
        }
        head.addView(card, LinearLayout.LayoutParams(dp(84), dp(118)))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), 0, 0, 0)
        fun line(k: String, v: String) {
            val tv = TextView(this)
            tv.text = k + ":" + v
            tv.textSize = 14f
            tv.setLineSpacing(0f, 1.2f)
            tv.setPadding(0, dp(3), 0, dp(3))
            col.addView(tv)
        }
        val wordsFull = if (b.words < 0) "统计中…" else String.format(Locale.US, "%,d 字(约 %.2f 万)", b.words, b.words / 10000.0)
        val size = Store.fileOf(b).length()
        val sizeText = if (size >= 1048576) String.format(Locale.US, "%.2f MB", size / 1048576.0) else (size / 1024).toString() + " KB"
        line("书名", b.title)
        line("作者", if (b.author.isEmpty()) "未设置" else b.author)
        line("CP", if (b.cp.isEmpty()) "未设置" else b.cp)
        line("字数", wordsFull)
        head.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(head)
        val more = TextView(this)
        val df = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        more.text = "封面:" + (if (bmp != null) "已设置" else "无") + "\n格式:" + b.type.uppercase() + " · " + sizeText +
            "\n章节:" + (if (b.chCount > 0) b.chCount.toString() else "未知") + "\n进度:" + BookUi.progress(b) +
            "\n标签:" + (if (b.tags.isEmpty()) "无" else b.tags.joinToString(" ") { "#$it" }) +
            "\n导入:" + df.format(java.util.Date(b.added))
        for ((k, v) in b.extra) more.text = more.text.toString() + "\n" + k + ":" + v
        more.textSize = 14f
        more.setLineSpacing(0f, 1.3f)
        more.setPadding(0, dp(14), 0, 0)
        box.addView(more)
        val sv = ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this).setTitle("信息").setView(sv).setPositiveButton("好", null).show()
    }

    private fun bookMenu(b: Book) {
        val items = arrayOf("信息", "重命名", "编辑作者 / CP / 标签", "移动到文件夹", "设置封面…", "移除封面", "删除")
        AlertDialog.Builder(this).setTitle(b.title).setItems(items) { _, w ->
            when (w) {
                0 -> infoDialog(b)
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
                5 -> removeCover(b)
                else -> confirm("删除《${b.title}》?书签也会一起删除。") {
                    Store.deleteBook(b)
                    Store.save()
                    rebuild()
                }
            }
        }.show()
    }

    private fun moveDialog(b: Book) {
        val names = ArrayList<String>()
        names.add("书架(移出文件夹)")
        for (f in Store.folders) names.add(f.name)
        AlertDialog.Builder(this).setTitle("移动到").setItems(names.toTypedArray()) { _, w ->
            moveBooks(listOf(b), if (w == 0) null else Store.folders[w - 1].id)
        }.show()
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
                if (editMode) exitEdit() else rebuild()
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

    private fun importUris(uris: List<Uri>, openFirst: Boolean) {
        val folderId = if (page == 0) openFolder?.id else null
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

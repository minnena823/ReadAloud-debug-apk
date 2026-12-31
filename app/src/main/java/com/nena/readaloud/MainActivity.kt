package com.nena.readaloud

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import java.text.Collator
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    sealed class Row {
        class F(val folder: Folder, val count: Int) : Row()
        class B(val book: Book) : Row()
        class M(val mark: Bookmark, val book: Book?) : Row()
        class G(val bookId: String, val book: Book?, val count: Int, val thought: Boolean) : Row()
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

    private val ARM_MS = 500L
    private val THOUGHT_BG = 0x66B39DDB

    private var tab = 0
    private var query = ""
    private var searchField = 0
    private var adv: AdvFilter? = null
    private var lastGrid: Boolean? = null
    private var page = 0
    private var sub = 0
    private var markColor = -1
    private var chBtns: List<ImageView> = emptyList()
    private var thoughtCat = 0
    private var favCat = 0
    private var thoughtSort = 0

    private fun isComicMark(mk: Bookmark): Boolean = Store.books.firstOrNull { it.id == mk.bookId }?.type == "comic"

    private fun catMatch(mk: Bookmark): Boolean = when (markColor) {
        -1 -> true
        -2 -> isComicMark(mk)
        else -> !isComicMark(mk) && mk.color == markColor
    }

    private fun thoughtCatMatch(mk: Bookmark): Boolean = when (thoughtCat) {
        1 -> !isComicMark(mk)
        2 -> isComicMark(mk)
        else -> true
    }

    private val markChipH = 32

    private fun chipBg() = Pal.round((Pal.accent and 0x00FFFFFF) or 0x33000000, dp(markChipH) / 2f)

    private fun fillMarkFilter() {
        markRow.addView(markChip("全部", markColor == -1) { markColor = -1; rebuild() })
        markRow.addView(markChip("漫画", markColor == -2) { markColor = -2; rebuild() })
        for (i in BM.colors.indices) {
            val v = ImageView(this)
            val g = android.graphics.drawable.GradientDrawable()
            g.shape = android.graphics.drawable.GradientDrawable.OVAL
            g.setColor(BM.colors[i])
            g.setSize(dp(14), dp(14))
            v.setImageDrawable(g)
            v.scaleType = ImageView.ScaleType.CENTER
            v.contentDescription = BM.names[i]
            if (i == markColor) v.background = chipBg()
            v.setOnClickListener {
                markColor = i
                rebuild()
            }
            markRow.addView(v, LinearLayout.LayoutParams(0, dp(markChipH), 1f).also { it.leftMargin = dp(2) })
        }
    }

    /** 收藏、书签、想法三页共用同一种小标签,高度固定,三页对齐 */
    private fun markChip(t: String, on: Boolean, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = 13f
        v.maxLines = 1
        v.gravity = Gravity.CENTER
        v.includeFontPadding = false
        v.setTextColor(if (on) Pal.accent else Pal.text)
        v.setPadding(dp(12), 0, dp(12), 0)
        if (on) v.background = chipBg()
        v.setOnClickListener { click() }
        v.layoutParams = LinearLayout.LayoutParams(-2, dp(markChipH))
        return v
    }

    // ---------- 书签、想法的显示方式与搜索范围 ----------
    /** 搜索范围:0 内容,1 书名 */
    private var markField = 0

    /** 按书名显示时,当前点开的书 */
    private var openMark: String? = null

    private fun markPage(): Boolean = page == 1 && (sub == 2 || sub == 3)

    private fun byBook(): Boolean = getSharedPreferences("shelf", MODE_PRIVATE).getBoolean("mark_by_book_$sub", false)

    private fun addMarkRows(l: List<Bookmark>, thought: Boolean) {
        val open = openMark
        if (open == null && byBook()) {
            for ((id, ms) in l.groupBy { it.bookId }) {
                rows.add(Row.G(id, Store.books.firstOrNull { it.id == id }, ms.size, thought))
            }
            return
        }
        for (m in l) if (open == null || m.bookId == open) rows.add(Row.M(m, Store.books.firstOrNull { it.id == m.bookId }))
    }

    private fun closeMark() {
        openMark = null
        rebuild()
    }

    private fun markViewMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(1, 0, 0, "全部显示")
        pm.menu.add(1, 1, 1, "按书名显示")
        pm.menu.setGroupCheckable(1, true, true)
        pm.menu.findItem(if (byBook()) 1 else 0).isChecked = true
        pm.setOnMenuItemClickListener { item ->
            getSharedPreferences("shelf", MODE_PRIVATE).edit().putBoolean("mark_by_book_$sub", item.itemId == 1).apply()
            rebuild()
            true
        }
        pm.show()
    }

    // ---------- 书架网格:一屏正好九个封面 ----------
    /** 书架列表平常的可视高度,搜索和编辑时不跟着变 */
    private var shelfH = 0
    private var cellOver = 0

    /**
     * 返回封面高度与每行额外间隔。一屏 = 三行封面 + 前两行的标题,第三行标题正好在屏幕外。
     * 高宽比超出合理范围的屏幕(很矮、横屏)按原比例显示。
     */
    private fun shelfCard(h: VH, colW: Int): Pair<Int, Int> {
        val natural = Pair((colW * 1.42f).toInt(), 0)
        if (shelfH <= 0) return natural
        if (cellOver == 0) {
            val lp = h.card.layoutParams
            val keep = lp.height
            lp.height = 0
            h.title.text = "书名Ag\n书名Ag"
            h.sub.text = "已读1%"
            h.itemView.setPadding(dp(8), dp(10), dp(8), dp(8))
            h.itemView.measure(
                View.MeasureSpec.makeMeasureSpec(colW + dp(16), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            cellOver = h.itemView.measuredHeight
            lp.height = keep
        }
        val ovh = cellOver
        val room = shelfH - dp(4) - 2 * ovh - dp(10) - dp(5)
        val c = room / 3
        val max = (colW * 1.6f).toInt()
        return when {
            c < colW * 1.15f -> natural
            c <= max -> Pair(c, 0)
            else -> Pair(max, ((room - 3 * max) / 2).coerceAtMost(dp(48)))
        }
    }

    private var editMode = false
    private val selected = LinkedHashSet<String>()
    private var openFolder: Folder? = null
    private var pendingCoverBook: Book? = null
    private var currentInfo: BookInfo? = null
    private var measuring = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val collator: Collator = Collator.getInstance(Locale.CHINA)
    private val sortNames = arrayOf("手动顺序(置顶可调整)", "导入时间", "修改时间", "拼音顺序(书名)", "作者名称", "CP名称", "原作名称")
    private val searchNames = arrayOf("书名", "作者", "CP", "原作", "标签")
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
    private lateinit var searchBox: LinearLayout
    private lateinit var searchRow: EditText
    private lateinit var modeRow: LinearLayout
    private lateinit var advBtn: TextView
    private val modeChips = ArrayList<TextView>()
    private lateinit var markModeRow: LinearLayout
    private val markModeChips = ArrayList<TextView>()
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
    private lateinit var scrim: View
    private lateinit var panel: LinearLayout
    private lateinit var panelTitle: TextView
    private lateinit var panelEdit: TextView
    private lateinit var panelClose: ImageView
    private lateinit var panelList: RecyclerView
    private lateinit var panelEmpty: TextView
    private val adapter = RowAdapter(rows, false)
    private val panelAdapter = RowAdapter(panelRows, true)
    private var dragMoved = false
    private var dragBook: Book? = null
    private var hoverRow: Row? = null
    private var hoverView: View? = null
    private var armed = false
    private var lastCx = 0f
    private var lastCy = 0f
    private var lastMiniId: String? = null
    private var dragView: View? = null
    private var dragFolder: Folder? = null

    private fun shrinkDrag(on: Boolean) {
        val v = dragView ?: return
        val s = if (on) 0.62f else 1f
        v.animate().scaleX(s).scaleY(s).setDuration(160).start()
    }

    private val armRunnable = Runnable {
        if ((hoverRow is Row.B || hoverRow is Row.F) && dragMoved) {
            armed = true
            hoverView?.setBackgroundColor(Pal.hl)
            hoverView?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            shrinkDrag(true)
        }
    }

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
                currentInfo?.refreshCover()
            } else {
                Toast.makeText(this, "封面设置失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    private val pickImages = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) imagesToBook(ComicImport.collectUris(this, uris))
    }
    private val pickImageTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) Thread {
            val imgs = ComicImport.collectTree(this, uri)
            runOnUiThread { imagesToBook(imgs) }
        }.start()
    }

    private fun imagesToBook(imgs: List<ComicImport.Img>) {
        if (imgs.isEmpty()) {
            Toast.makeText(this, "没有找到图片(支持 jpg/png/webp/gif)", Toast.LENGTH_LONG).show()
            return
        }
        val fmts = arrayOf("漫画", "PDF", "EPUB")
        input("书名(共 " + imgs.size + " 张图片)", "新漫画") { title ->
            AlertDialog.Builder(this).setTitle("格式").setItems(fmts) { _, w ->
                Toast.makeText(this, "正在生成,图片多时需要一会儿…", Toast.LENGTH_LONG).show()
                val folderId = if (page == 0) openFolder?.id else null
                Thread {
                    val res = try {
                        ComicImport.fromImages(this, imgs, title.ifBlank { "新漫画" }.trim(), w, folderId)
                    } catch (e: Throwable) {
                        Pair(null, "失败:" + (e.message ?: e.javaClass.simpleName))
                    }
                    runOnUiThread {
                        val b = res.first
                        if (b != null) {
                            val added = Store.addBook(b)
                            Store.save()
                            rebuild()
                            if (w == 0) Toast.makeText(this, "已导入《" + added.title + "》", Toast.LENGTH_LONG).show()
                            else ExportUi.showDone(this, "转换成功,已导入《" + added.title + "》。" + res.second, false)
                        } else {
                            Toast.makeText(this, "生成失败 " + res.second, Toast.LENGTH_LONG).show()
                        }
                    }
                }.start()
            }.show()
        }
    }

    private fun gridMode(): Boolean = Prefs.view == 0 && tab != 2 && tab != 3 && tab >= 0

    inner class RowAdapter(private val data: List<Row>, private val inPanel: Boolean) : RecyclerView.Adapter<VH>() {
        override fun getItemViewType(position: Int): Int = if (inPanel || gridMode()) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(
                LayoutInflater.from(parent.context)
                    .inflate(if (viewType == 1) R.layout.item_grid else R.layout.item_row, parent, false)
            )

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(h: VH, position: Int) {
        h.card.visibility = View.VISIBLE
        val clp = h.card.layoutParams
        if (h.card.tag !is IntArray) h.card.tag = intArrayOf(clp.width, clp.height)
        (h.card.tag as IntArray).let { clp.width = it[0]; clp.height = it[1] }
        h.card.layoutParams = clp

            val r = data[position]
            val grid = getItemViewType(position) == 1
            val ctx = h.itemView.context
            h.itemView.setBackgroundColor(Pal.bg)
            h.title.setTextColor(Pal.text)
            h.title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            h.sub.setTextColor(Pal.sub)
            h.star.visibility = View.GONE
            h.more.visibility = View.VISIBLE
            h.more.setOnClickListener(null)
            h.star.setOnClickListener(null)
            h.more.setImageResource(R.drawable.ic_more_v)
            h.check.visibility = View.GONE
            h.itemView.setOnLongClickListener(null)
            h.cover.visibility = View.GONE
            h.tile.visibility = View.VISIBLE
            h.mosaic.visibility = View.GONE
            if (grid) {
                val colW = (ctx.resources.displayMetrics.widthPixels - ctx.dp(24)) / 3 - ctx.dp(16)
                val lp = h.card.layoutParams
                val size = if (inPanel) Pair((colW * 1.42f).toInt(), 0) else shelfCard(h, colW)
                lp.height = size.first
                h.card.layoutParams = lp
                h.itemView.setPadding(ctx.dp(8), ctx.dp(10), ctx.dp(8), ctx.dp(8) + size.second)
                h.itemView.layoutParams?.let {
                    it.height = if (inPanel || cellOver == 0) ViewGroup.LayoutParams.WRAP_CONTENT else size.first + cellOver + size.second
                    h.itemView.layoutParams = it
                }
            }
            when (r) {
                is Row.F -> {
                    BookUi.bindFolder(ctx, h.card, h.tile, h.cover, h.mosaic, r.folder, grid)
                    BookUi.styleBar(h.star, h.more, false, grid)
                    h.more.setColorFilter(Pal.sub)
                    h.title.text = r.folder.name
                    h.sub.text = "共" + r.count + "本"
                    h.more.setOnClickListener { folderMenu(r.folder) }
                    h.itemView.setOnClickListener { openFolderPanel(r.folder) }
                }
                is Row.B -> {
                    val b = r.book
                    BookUi.bindBook(ctx, h.card, h.tile, h.cover, h.mosaic, b, grid)
                    val hasCover = h.cover.visibility == View.VISIBLE
                    BookUi.styleBar(h.star, h.more, hasCover, grid)
                    val tint = BookUi.barTint(hasCover, grid)
                    h.more.setColorFilter(tint)
                    h.title.text = b.title
                    val folder = Store.folders.firstOrNull { it.id == b.folderId }
                    h.sub.text = if (grid) {
                        BookUi.progress(b)
                    } else {
                        listOf(
                            BookUi.progress(b), b.author, b.cp,
                            b.tags.joinToString(" ") { "#$it" },
                            if (folder != null && (searching() || tab != 0)) folder.name else ""
                        ).filter { it.isNotEmpty() }.joinToString(" · ")
                    }
                    if (editMode) {
                        h.more.visibility = View.GONE
                        BookUi.setCheck(h.check, true, selected.contains(b.id))
                        h.itemView.setOnClickListener { toggleSel(b.id) }
                    } else {
                        h.star.visibility = View.VISIBLE
                        h.star.setImageResource(if (b.favorite) R.drawable.ic_heart_fill else R.drawable.ic_heart)
                        h.star.setColorFilter(if (b.favorite) 0xFFE53935.toInt() else tint)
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
                is Row.G -> {
                    val b = r.book
                    if (b != null) {
                        BookUi.bindBook(ctx, h.card, h.tile, h.cover, h.mosaic, b, false)
                    } else {
                        BookUi.styleCard(ctx, h.card, false)
                        h.tile.text = ""
                    }
                    h.title.text = b?.title ?: "(已删除的书)"
                    h.sub.text = r.count.toString() + (if (r.thought) " 条想法" else " 个书签")
                    h.more.visibility = View.GONE
                    h.itemView.setOnClickListener {
                        openMark = r.bookId
                        rebuild()
                        list.scrollToPosition(0)
                    }
                }
                is Row.M -> {
                    val thought = r.mark.color == THOUGHT_COLOR
                    h.tile.visibility = View.GONE
                    if (thought) {
                        h.card.visibility = View.GONE
                        h.title.text = r.mark.memo
                        h.sub.text = QuoteUtil.quoteThen(ctx, r.mark.note, (r.book?.title ?: "(已删除的书)") + " · 第" + (r.mark.chapter + 1) + (if (r.book?.type == "comic") "页" else "章"))
                    } else {
                        val col = BM.colors[r.mark.color.coerceIn(0, BM.colors.size - 1)]
                        val clp2 = h.card.layoutParams
                        clp2.width = ctx.dp(12)
                        clp2.height = ctx.dp(12)
                        h.card.layoutParams = clp2
                        h.card.visibility = View.VISIBLE
                        val dot = android.graphics.drawable.GradientDrawable()
                        dot.shape = android.graphics.drawable.GradientDrawable.OVAL
                        if (r.book?.type == "comic") {
                        dot.setColor(0xFFFFFFFF.toInt())
                        dot.setStroke(ctx.dp(2), 0xFF9A9A9A.toInt())
                        } else {
                        dot.setColor(col)
                        }
                        h.card.background = dot
                        h.title.text = r.mark.note
                        h.sub.text = (r.book?.title ?: "(已删除的书)") + " · 第" + (r.mark.chapter + 1) + (if (r.book?.type == "comic") "页" else "章")
                    }
                    h.more.setColorFilter(Pal.sub)
                    h.more.setOnClickListener {
                        val del = {
                            confirm(if (thought) "删除这个想法?" else "删除这个书签?") {
                                Store.bookmarks.removeAll { it.id == r.mark.id }
                                Store.save()
                                rebuild()
                            }
                        }
                        if (thought) {
                            AlertDialog.Builder(this@MainActivity).setItems(arrayOf("修改", "删除")) { _, w ->
                                if (w == 0) {
                                    Dialogs.input(this@MainActivity, "修改想法", r.mark.memo, "想法内容") { t ->
                                        if (t.isNotBlank()) {
                                            r.mark.memo = t.trim()
                                            Store.save()
                                            rebuild()
                                        }
                                    }
                                } else del()
                            }.show()
                        } else del()
                    }
                    h.itemView.setOnClickListener {
                        val b = r.book
                        if (b != null) openBook(b, r.mark.chapter, r.mark.para)
                    }
                }
            }
        }
    }

    private fun clearHover() {
        handler.removeCallbacks(armRunnable)
        if (armed || hoverRow is Row.F) shrinkDrag(false)
        hoverView?.setBackgroundColor(Pal.bg)
        hoverView = null
        hoverRow = null
        armed = false
    }

    private fun shelfOrder(): List<String> =
        getSharedPreferences("shelf", MODE_PRIVATE).getString("order", "")!!.split(",").filter { it.isNotEmpty() }

    private fun commitShelf() {
        val order = rows.mapNotNull {
            when (it) {
                is Row.F -> "f:" + it.folder.id
                is Row.B -> "b:" + it.book.id
                else -> null
            }
        }
        getSharedPreferences("shelf", MODE_PRIVATE).edit().putString("order", order.joinToString(",")).apply()
    }

    private fun commitOrder(b: Book) {
        if (Prefs.sort != 0) {
            Toast.makeText(this, "当前不是手动顺序,请先在「排序」里选择「手动顺序」", Toast.LENGTH_LONG).show()
            rebuild()
            return
        }
        val shelf = rows.filterIsInstance<Row.B>().map { it.book }
        val rest = Store.books.filter { x -> shelf.none { it.id == x.id } }
        Store.books.clear()
        Store.books.addAll(shelf)
        Store.books.addAll(rest)
        Store.save()
        rebuild()
    }

    private fun reorder(b: Book, cx: Float, cy: Float) {
        if (Prefs.sort != 0) {
            Toast.makeText(this, "当前不是手动顺序,请先在「排序」里选择「手动顺序」", Toast.LENGTH_LONG).show()
            return
        }
        var best: View? = null
        var bestD = Float.MAX_VALUE
        var bestRow: Row? = null
        for (i in 0 until list.childCount) {
            val ch = list.getChildAt(i)
            val p = list.getChildAdapterPosition(ch)
            val row = rows.getOrNull(p) ?: continue
            if (row is Row.B && row.book.id == b.id) continue
            val dx = ch.left + ch.width / 2f - cx
            val dy = ch.top + ch.height / 2f - cy
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                best = ch
                bestRow = row
            }
        }
        val bv = best ?: return
        Store.books.remove(b)
        if (bestRow is Row.B) {
            val before = if (gridMode()) cx < bv.left + bv.width / 2f else cy < bv.top + bv.height / 2f
            val idx = Store.books.indexOf(bestRow.book).let { if (it < 0) 0 else it }
            Store.books.add(if (before) idx else idx + 1, b)
        } else {
            val first = Store.books.indexOfFirst { it.folderId == null }
            Store.books.add(if (first < 0) Store.books.size else first, b)
        }
        Store.save()
        rebuild()
    }

    private val touch = ItemTouchHelper(object : ItemTouchHelper.Callback() {
        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
            val pos = vh.bindingAdapterPosition
            val ok = tab == 0 && !editMode && !searching() && pos in rows.indices && (rows[pos] is Row.B || rows[pos] is Row.F)
            val dirs = if (gridMode()) {
                ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
            } else {
                ItemTouchHelper.UP or ItemTouchHelper.DOWN
            }
            return if (ok) ItemTouchHelper.Callback.makeMovementFlags(dirs, 0) else 0
        }

        override fun getMoveThreshold(vh: RecyclerView.ViewHolder): Float = 0.7f

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = vh.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from !in rows.indices || to !in rows.indices) return false
            val a = rows[from]
            val t = rows[to]
            if (!((a is Row.F || a is Row.B) && (t is Row.F || t is Row.B))) return false
            if (a is Row.F) {
                if (Prefs.sort != 0 && t !is Row.F) return false
            } else {
                if (Prefs.sort != 0 || armed) return false
            }
            val it0 = rows.removeAt(from)
            rows.add(to, it0)
            adapter.notifyItemMoved(from, to)
            if (a is Row.B) clearHover()
            return true
        }

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
        override fun isLongPressDragEnabled(): Boolean = true

        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(vh, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh != null) {
                dragMoved = false
                dragView = vh.itemView
                clearHover()
                dragBook = (rows.getOrNull(vh.bindingAdapterPosition) as? Row.B)?.book
                dragFolder = (rows.getOrNull(vh.bindingAdapterPosition) as? Row.F)?.folder
                lastCx = vh.itemView.left + vh.itemView.width / 2f
                lastCy = vh.itemView.top + vh.itemView.height / 2f
            }
        }

        override fun onChildDraw(
            c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
            dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
        ) {
            super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
            if (actionState != ItemTouchHelper.ACTION_STATE_DRAG || !isCurrentlyActive) return
            if (Math.abs(dX) > dp(10) || Math.abs(dY) > dp(10)) dragMoved = true
            if (dragFolder != null) return
            val cx = vh.itemView.left + dX + vh.itemView.width / 2f
            val cy = vh.itemView.top + dY + vh.itemView.height / 2f
            lastCx = cx
            lastCy = cy
            var found: View? = null
            var frow: Row? = null
            for (i in 0 until rv.childCount) {
                val ch = rv.getChildAt(i)
                if (ch === vh.itemView) continue
                if (cx >= ch.left && cx <= ch.right && cy >= ch.top && cy <= ch.bottom) {
                    val row = rows.getOrNull(rv.getChildAdapterPosition(ch))
                    if (row is Row.F || row is Row.B) {
                        found = ch
                        frow = row
                    }
                    break
                }
            }
            if (found == null) {
                if (hoverRow != null) clearHover()
                return
            }
            val same = when {
                hoverRow is Row.F && frow is Row.F -> (hoverRow as Row.F).folder.id == frow.folder.id
                hoverRow is Row.B && frow is Row.B -> (hoverRow as Row.B).book.id == frow.book.id
                else -> false
            }
            if (!same) {
                clearHover()
                hoverRow = frow
                hoverView = found
                handler.postDelayed(armRunnable, ARM_MS)
            }
        }

        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            val tgt = hoverRow
            val wasArmed = armed
            val cx = lastCx
            val cy = lastCy
            val b = dragBook
            val df = dragFolder
            dragFolder = null
            if (df != null) {
                clearHover()
                rv.post {
                    val order = rows.filterIsInstance<Row.F>().map { it.folder }
                    if (order.size == Store.folders.size) {
                        Store.folders.clear()
                        Store.folders.addAll(order)
                        Store.save()
                    }
                    if (Prefs.sort == 0) commitShelf()
                    rebuild()
                }
                return
            }
            clearHover()
            vh.itemView.scaleX = 1f
            vh.itemView.scaleY = 1f
            dragView = null
            dragBook = null
            if (b == null) return
            when {
                tgt is Row.F && wasArmed -> rv.post {
                    Store.moveToFolder(b, tgt.folder.id)
                    Store.save()
                    rebuild()
                    Toast.makeText(this@MainActivity, "已放入「" + tgt.folder.name + "」", Toast.LENGTH_SHORT).show()
                }
                tgt is Row.B && wasArmed && tgt.book.id != b.id -> rv.post { mergeDialog(b, tgt.book) }
                !dragMoved -> rv.post { enterEdit(b.id) }
                else -> rv.post {
                    if (Prefs.sort == 0) commitShelf()
                    commitOrder(b)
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
                    markPage() && openMark != null -> closeMark()
                    searchBox.visibility == View.VISIBLE -> toggleSearch()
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

    private fun toggleSearch() {
        val show = searchBox.visibility != View.VISIBLE
        setSearchVisible(show)
        if (show) searchRow.requestFocus()
    }

    private fun setSearchVisible(show: Boolean) {
        searchBox.visibility = if (show) View.VISIBLE else View.GONE
        if (!show && (query.isNotEmpty() || adv != null)) {
            query = ""
            adv = null
            searchRow.setText("")
            if (this::list.isInitialized) rebuild()
        }
    }

    private fun searching(): Boolean = query.isNotBlank() || adv != null

    private fun matchSearch(b: Book): Boolean {
        val q = query.trim().lowercase()
        if (q.isNotEmpty()) {
            val ok = when (searchField) {
                0 -> b.title.lowercase().contains(q)
                1 -> b.author.lowercase().contains(q)
                2 -> b.cp.lowercase().contains(q)
                3 -> (b.extra[BookInfo.WORK] ?: "").lowercase().contains(q)
                else -> b.tags.any { it.lowercase().contains(q) }
            }
            if (!ok) return false
        }
        return adv?.matches(b) ?: true
    }

    private fun markMatch(m: Bookmark): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        val t = Store.books.firstOrNull { it.id == m.bookId }?.title ?: ""
        return if (markField == 1) t.lowercase().contains(q)
        else m.note.lowercase().contains(q) || m.memo.lowercase().contains(q)
    }

    private fun updateModeChips() {
        for ((i, c) in modeChips.withIndex()) {
            val on = i == searchField
            c.setTextColor(if (on) 0xFFFFFFFF.toInt() else Pal.text)
            c.background = Pal.round(if (on) Pal.accent else Pal.card, dp(14).toFloat())
        }
        for ((i, c) in markModeChips.withIndex()) {
            val on = i == markField
            c.setTextColor(if (on) 0xFFFFFFFF.toInt() else Pal.text)
            c.background = Pal.round(if (on) Pal.accent else Pal.card, dp(14).toFloat())
        }
        advBtn.text = if (adv != null) "高级搜索 ●" else "高级搜索"
        advBtn.setTextColor(Pal.accent)
    }

    private fun buildShell() {
        val shell = LinearLayout(this)
        shell.orientation = LinearLayout.VERTICAL
        shellRoot = shell

        header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), dp(14), dp(8), dp(2))
        backBtn = icon(R.drawable.ic_back, Pal.text, 44)
        backBtn.setPadding(dp(10), dp(10), dp(10), dp(10))
        backBtn.visibility = View.GONE
        backBtn.setOnClickListener { if (markPage()) closeMark() else playlistPage.back() }
        header.addView(backBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        titleTv = TextView(this)
        titleTv.textSize = 20f
        titleTv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        titleTv.letterSpacing = 0.02f
        titleTv.maxLines = 1
        titleTv.ellipsize = android.text.TextUtils.TruncateAt.END
        titleTv.setPadding(dp(12), 0, 0, 0)
        header.addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f))
        searchBtn = icon(R.drawable.ic_search, Pal.text, 44)
        searchBtn.setPadding(dp(10), dp(10), dp(10), dp(10))
        searchBtn.setOnClickListener { toggleSearch() }
        header.addView(searchBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        plusBtn = icon(R.drawable.ic_add, Pal.text, 44)
        plusBtn.setPadding(dp(10), dp(10), dp(10), dp(10))
        plusBtn.setOnClickListener {
            if (markPage()) markViewMenu(it)
            else if (page == 1 && sub == 0 && playlistPage.cur != null) playlistPage.menu(it) else showPlusMenu(it)
        }
        header.addView(plusBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        shell.addView(header)

        searchBox = LinearLayout(this)
        searchBox.orientation = LinearLayout.VERTICAL
        searchBox.visibility = View.GONE
        searchBox.setPadding(dp(20), dp(4), dp(20), dp(4))
        searchRow = EditText(this)
        searchRow.hint = "输入关键词"
        searchRow.setSingleLine()
        searchRow.textSize = 15f
        searchRow.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                query = s?.toString() ?: ""
                rebuild()
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        searchBox.addView(searchRow, LinearLayout.LayoutParams(-1, -2))
        modeRow = LinearLayout(this)
        modeRow.orientation = LinearLayout.HORIZONTAL
        modeRow.gravity = Gravity.CENTER_VERTICAL
        modeRow.setPadding(0, dp(6), 0, dp(4))
        for ((i, n) in searchNames.withIndex()) {
            val c = TextView(this)
            c.text = n
            c.textSize = 12f
            c.maxLines = 1
            c.gravity = Gravity.CENTER
            c.setPadding(dp(2), dp(6), dp(2), dp(6))
            c.setOnClickListener {
                searchField = i
                updateModeChips()
                rebuild()
            }
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.rightMargin = dp(6)
            modeRow.addView(c, lp)
            modeChips.add(c)
        }
        advBtn = TextView(this)
        advBtn.textSize = 12f
        advBtn.maxLines = 1
        advBtn.gravity = Gravity.CENTER
        advBtn.setPadding(dp(2), dp(6), dp(2), dp(6))
        advBtn.setOnClickListener {
            AdvancedSearch.show(this, adv) {
                adv = it
                updateModeChips()
                rebuild()
            }
        }
        modeRow.addView(advBtn, LinearLayout.LayoutParams(0, -2, 1.8f))
        searchBox.addView(modeRow)
        markModeRow = LinearLayout(this)
        markModeRow.gravity = Gravity.CENTER_VERTICAL
        markModeRow.setPadding(0, dp(6), 0, dp(4))
        markModeRow.visibility = View.GONE
        for ((i, n) in listOf("内容", "书名").withIndex()) {
            val c = TextView(this)
            c.text = n
            c.textSize = 12f
            c.maxLines = 1
            c.gravity = Gravity.CENTER
            c.setPadding(dp(2), dp(6), dp(2), dp(6))
            c.setOnClickListener {
                markField = i
                rebuild()
            }
            markModeRow.addView(c, LinearLayout.LayoutParams(0, -2, 1f).also { it.rightMargin = dp(6) })
            markModeChips.add(c)
        }
        markModeRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 3f))
        searchBox.addView(markModeRow)
        shell.addView(searchBox)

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
        subTabs.tabMode = TabLayout.MODE_AUTO
        subTabs.setSelectedTabIndicatorHeight(dp(2))
        subTabs.tabRippleColor = null
        for (n in listOf("书单", "收藏", "书签", "想法", "历史")) subTabs.addTab(subTabs.newTab().setText(n))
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
        markRow.gravity = Gravity.CENTER_VERTICAL
        markRow.setPadding(dp(12), dp(8), dp(12), dp(4))
        markRow.visibility = View.GONE
        shell.addView(markRow)

        val host = FrameLayout(this)
        list = RecyclerView(this)
        list.setPadding(dp(12), dp(4), dp(12), dp(16))
        list.clipToPadding = false
        list.adapter = adapter
        list.addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ ->
            if (page == 0 && !editMode && searchBox.visibility != View.VISIBLE && b - t > 0 && b - t != shelfH) {
                shelfH = b - t
                cellOver = 0
                list.post { if (gridMode()) adapter.notifyDataSetChanged() }
            }
        }
        touch.attachToRecyclerView(list)
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        list.addOnItemTouchListener(
            DragSelect(slop, { p -> (rows.getOrNull(p) as? Row.B)?.book?.id }, { editMode }, selected, { updateEditUi() })
        )
        host.addView(list, FrameLayout.LayoutParams(-1, -1))
        empty = TextView(this)
        empty.gravity = Gravity.CENTER
        empty.textSize = 15f
        empty.setPadding(dp(24), dp(24), dp(24), dp(24))
        empty.setLineSpacing(0f, 1.3f)
        host.addView(empty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        playlistPage = PlaylistPage(this)
        playlistPage.onDetail = { updateHeader() }
        playlistPage.onOpenBook = { openBook(it, -1, -1) }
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

        rootFrame = FrameLayout(this)
        rootFrame.addView(shell, FrameLayout.LayoutParams(-1, -1))
        scrim = View(this)
        scrim.setBackgroundColor(0x99000000.toInt())
        scrim.visibility = View.GONE
        scrim.setOnClickListener { closePanel() }
        scrim.setOnDragListener { _, e ->
            when (e.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> e.clipDescription?.label?.toString() == "book"
                android.view.DragEvent.ACTION_DROP -> {
                    val id = e.clipData?.getItemAt(0)?.text?.toString()
                    if (id != null) dropOut(id)
                    true
                }
                else -> true
            }
        }
        rootFrame.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        buildPanel()
        rootFrame.addView(panel, FrameLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.84f).toInt(), Gravity.BOTTOM))
        buildEditHeader()
        rootFrame.addView(editHeader, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        buildEditBar()
        rootFrame.addView(editBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(rootFrame)
        updateModeChips()
    }

    private fun buildEditHeader() {
        editHeader = LinearLayout(this)
        editHeader.orientation = LinearLayout.HORIZONTAL
        editHeader.gravity = Gravity.CENTER_VERTICAL
        editHeader.setPadding(dp(8), dp(16), dp(8), dp(12))
        editHeader.visibility = View.GONE
        editHeader.elevation = dp(24).toFloat()
        selAllTv = textBtn("全选", 15f) { toggleSelectAll() }
        editHeader.addView(selAllTv)
        countTv = TextView(this)
        countTv.textSize = 16f
        countTv.gravity = Gravity.CENTER
        editHeader.addView(countTv, LinearLayout.LayoutParams(0, -2, 1f))
        editHeader.addView(textBtn("取消", 15f) { exitEdit() }.also { it.tag = "cancel" })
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
        miniPlay = icon(R.drawable.ic_play, Pal.text, 52)
        miniNext = icon(R.drawable.ic_next, Pal.text, 40)
        miniPrev.setPadding(dp(9), dp(9), dp(9), dp(9))
        miniNext.setPadding(dp(9), dp(9), dp(9), dp(9))
        miniPlay.setPadding(dp(11), dp(11), dp(11), dp(11))
        val chPrev = icon(R.drawable.ic_ch_prev, Pal.text, 34)
        val chNext = icon(R.drawable.ic_ch_next, Pal.text, 34)
        chPrev.setPadding(dp(7), dp(7), dp(7), dp(7))
        chNext.setPadding(dp(7), dp(7), dp(7), dp(7))
        chBtns = listOf(chPrev, chNext)
        chPrev.setOnClickListener { SpeakService.instance?.let { it.gotoChapter(it.chapter - 1) } }
        chNext.setOnClickListener { SpeakService.instance?.let { it.gotoChapter(it.chapter + 1) } }
        miniBar.addView(miniPrev, LinearLayout.LayoutParams(dp(40), dp(40)))
        miniBar.addView(chPrev, LinearLayout.LayoutParams(dp(34), dp(34)))
        miniBar.addView(miniPlay, LinearLayout.LayoutParams(dp(52), dp(52)))
        miniBar.addView(chNext, LinearLayout.LayoutParams(dp(34), dp(34)))
        miniBar.addView(miniNext, LinearLayout.LayoutParams(dp(40), dp(40)))
        val open = View.OnClickListener {
            SpeakService.instance?.book?.let { openBook(it, -1, -1) }
        }
        miniCard.setOnClickListener(open)
        col.setOnClickListener(open)
        miniPlay.setOnClickListener { SpeakService.instance?.toggle() }
        miniPrev.setOnClickListener {
            val s = SpeakService.instance ?: return@setOnClickListener
            if (s.plActive) s.plPrev() else Toast.makeText(this, "当前不是书单播放", Toast.LENGTH_SHORT).show()
        }
        miniNext.setOnClickListener {
            val s = SpeakService.instance ?: return@setOnClickListener
            if (s.plActive) s.plNext() else Toast.makeText(this, "当前不是书单播放", Toast.LENGTH_SHORT).show()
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
        miniPrev.setColorFilter(Pal.text)
        miniNext.setColorFilter(Pal.text)
        for (c in chBtns) c.setColorFilter(Pal.text)
        miniPlay.setColorFilter(Pal.accent)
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
        editBar.elevation = dp(24).toFloat()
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
        panel.isClickable = true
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
        openMark = null
        tab = when (p) {
            0 -> 0
            1 -> if (sub == 0) -1 else sub
            else -> -1
        }
        if (p == 1 && subTabs.selectedTabPosition != sub) subTabs.getTabAt(sub)?.select()
        setSearchVisible(false)
        if (editMode && p != 0) exitEdit()
        if (p == 1 && sub == 0) playlistPage.refresh()
        if (p == 2) minePage.refresh()
        rebuild()
    }

    private fun updateHeader() {
        val detail = page == 1 && sub == 0 && playlistPage.cur != null
        val markDetail = markPage() && openMark != null
        titleTv.text = when (page) {
            0 -> "书架"
            1 -> when {
                detail -> playlistPage.cur!!.name
                markDetail -> Store.books.firstOrNull { it.id == openMark }?.title ?: "(已删除的书)"
                else -> "书单"
            }
            else -> "我的"
        }
        backBtn.visibility = if (detail || markDetail) View.VISIBLE else View.GONE
        searchBtn.visibility = if (page == 0 || (page == 1 && sub >= 1)) View.VISIBLE else View.GONE
        val markSearch = markPage()
        plusBtn.visibility = if (page == 0 || (page == 1 && sub == 0) || (markSearch && !markDetail)) View.VISIBLE else View.GONE
        plusBtn.setImageResource(if (markSearch) R.drawable.ic_pen else if (detail) R.drawable.ic_more else R.drawable.ic_add)
        markModeRow.visibility = if (markSearch) View.VISIBLE else View.GONE
        modeRow.visibility = if (markSearch) View.GONE else View.VISIBLE
        searchRow.hint = if (markSearch) (if (markField == 1) "搜索书名" else "搜索书签或想法的内容") else "输入关键词"
        subTabs.visibility = if (page == 1 && !detail && !markDetail) View.VISIBLE else View.GONE
        markRow.visibility = if (page == 1 && (sub == 1 || sub == 2 || sub == 3)) View.VISIBLE else View.GONE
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
        if (editMode) {
            editHeader.post { shellRoot.setPadding(0, editHeader.height, 0, 0) }
        } else {
            shellRoot.setPadding(0, 0, 0, 0)
        }
        panelList.setPadding(dp(12), dp(4), dp(12), if (editMode) dp(150) else dp(16))
        list.setPadding(dp(12), dp(4), dp(12), if (editMode) dp(150) else dp(16))
        updateMini()
    }

    private fun showPlusMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        if (page == 0) {
            pm.menu.add(0, 1, 0, "切换视图")
            pm.menu.add(0, 2, 1, "导入文件")
            pm.menu.add(0, 6, 2, "多选图片导入")
            pm.menu.add(0, 7, 3, "图片文件夹导入")
            pm.menu.add(0, 4, 4, "新建文件夹")
        } else {
            pm.menu.add(0, 5, 0, "新建书单")
            if (sub == 0 && playlistPage.cur == null) pm.menu.add(0, 8, 1, "切换视图")
        }
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    Prefs.view = 1 - Prefs.view
                    rebuild()
                }
                2 -> startActivity(Intent(this, ImportActivity::class.java).putExtra("folder", openFolder?.id))
                4 -> input("新建文件夹", "") { name ->
                    if (name.isNotBlank()) {
                        Store.folders.add(Folder(UUID.randomUUID().toString(), name.trim()))
                        Store.save()
                        rebuild()
                    }
                }
                5 -> playlistPage.newList()
                8 -> playlistPage.toggleOverviewView()
                6 -> pickImages.launch(arrayOf("image/*"))
                7 -> pickImageTree.launch(null)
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
            // 没有通知权限时,顶部只会剩系统自己画的提示
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 21)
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
        updateModeChips()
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
            5 -> Comparator<Book> { a, b ->
                val c = emptyLast(a.cp, b.cp)
                if (c != 0) c else collator.compare(a.title, b.title)
            }
            else -> Comparator<Book> { a, b ->
                val c = emptyLast(a.extra[BookInfo.WORK] ?: "", b.extra[BookInfo.WORK] ?: "")
                if (c != 0) c else collator.compare(a.title, b.title)
            }
        }
        val s = l.sortedWith(cmp)
        return if (Prefs.sortDesc) s.reversed() else s
    }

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
                if (searching()) {
                    if (searchField == 0 && adv == null) {
                        for (f in Store.folders) if (f.name.lowercase().contains(q)) rows.add(Row.F(f, countIn(f)))
                    }
                    for (b in sorted(Store.books.filter { matchSearch(it) })) rows.add(Row.B(b))
                } else {
                    val shelf = ArrayList<Row>()
                    for (f in Store.folders) shelf.add(Row.F(f, countIn(f)))
                    for (b in sorted(Store.books.filter { it.folderId == null })) shelf.add(Row.B(b))
                    val ord = shelfOrder()
                    if (Prefs.sort == 0 && ord.isNotEmpty()) {
                        fun key(r0: Row): String = if (r0 is Row.F) "f:" + r0.folder.id else "b:" + (r0 as Row.B).book.id
                        rows.addAll(shelf.withIndex().sortedBy { (i, r0) ->
                            val k = ord.indexOf(key(r0))
                            if (k >= 0) 10000 + k else i
                        }.map { it.value })
                    } else {
                        rows.addAll(shelf)
                    }
                }
            }
            1 -> {
                markRow.removeAllViews()
                markRow.addView(markChip("全部", favCat == 0) { favCat = 0; rebuild() })
                markRow.addView(markChip("书籍", favCat == 1) { favCat = 1; rebuild() })
                markRow.addView(markChip("漫画", favCat == 2) { favCat = 2; rebuild() })
                for (b in sorted(Store.books.filter {
                    it.favorite && matchSearch(it) && (favCat == 0 || (favCat == 1 && it.type != "comic") || (favCat == 2 && it.type == "comic"))
                })) rows.add(Row.B(b))
            }
            2 -> {
                markRow.removeAllViews()
                fillMarkFilter()
                addMarkRows(Store.bookmarks.filter {
                    it.color != THOUGHT_COLOR && catMatch(it) && markMatch(it) &&
                        (markColor < 0 || Store.books.firstOrNull { b -> b.id == it.bookId }?.type != "comic")
                }.sortedByDescending { it.time }, false)
            }
            3 -> {
                markRow.removeAllViews()
                markRow.addView(markChip("全部", thoughtCat == 0) { thoughtCat = 0; rebuild() })
                markRow.addView(markChip("文本", thoughtCat == 1) { thoughtCat = 1; rebuild() })
                markRow.addView(markChip("漫画", thoughtCat == 2) { thoughtCat = 2; rebuild() })
                markRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                val sortChip = markChip(if (thoughtSort == 0) "排序:时间 ▾" else "排序:书名 ▾", false) {
                    AlertDialog.Builder(this).setTitle("想法排序").setSingleChoiceItems(arrayOf("按时间(新到旧)", "按书名"), thoughtSort) { d, w ->
                        thoughtSort = w
                        d.dismiss()
                        rebuild()
                    }.show()
                }
                sortChip.setTextColor(0xFFE08A00.toInt())
                markRow.addView(sortChip)
                addMarkRows(Store.bookmarks.filter { it.color == THOUGHT_COLOR && markMatch(it) && thoughtCatMatch(it) }
                    .let { l ->
                        if (thoughtSort == 1) l.sortedWith { a, b ->
                            collator.compare(
                                Store.books.firstOrNull { it.id == a.bookId }?.title ?: "",
                                Store.books.firstOrNull { it.id == b.bookId }?.title ?: ""
                            )
                        } else l.sortedByDescending { it.time }
                    }, true)
            }
            4 -> {
                for (b in Store.books.filter { it.lastRead > 0 && matchSearch(it) }
                    .sortedByDescending { it.lastRead }.take(60)) rows.add(Row.B(b))
            }
        }
        applyPal()
        adapter.notifyDataSetChanged()
        empty.visibility = if (rows.isEmpty() && list.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        empty.text = when (tab) {
            1 -> "还没有收藏\n点书封面下方的心标收藏"
            2 -> if (q.isNotEmpty()) "没有找到相关书签" else "还没有书签\n阅读时长按选中文字即可添加"
            3 -> if (q.isNotEmpty()) "没有找到相关想法" else "还没有想法\n阅读时长按选中文字,点「想法」即可添加"
            4 -> "还没有阅读记录"
            else -> if (searching()) "没有找到相关的书" else "这里还没有书\n点右上角「＋」导入文件"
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
        scrim.visibility = View.VISIBLE
        panel.visibility = View.VISIBLE
        refreshPanel()
        updateMini()
    }

    private fun closePanel() {
        openFolder = null
        scrim.visibility = View.GONE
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
        panelTitle.text = live.name + " · " + countIn(live) + "本"
        panelRows.clear()
        for (b in sorted(Store.folderBooks(live.id).sortedByDescending { it.folderAt })) panelRows.add(Row.B(b))
        panelAdapter.notifyDataSetChanged()
        panelEmpty.visibility = if (panelRows.isEmpty()) View.VISIBLE else View.GONE
        panelEdit.text = if (editMode) "完成" else "编辑"
    }

    private fun dropOut(id: String) {
        val b = Store.books.firstOrNull { it.id == id } ?: return
        Store.moveToFolder(b, null)
        Store.save()
        Toast.makeText(this, "已移出文件夹", Toast.LENGTH_SHORT).show()
        rebuild()
        if (openFolder != null && countIn(openFolder!!) == 0) closePanel()
    }

    private fun mergeDialog(a: Book, b: Book) {
        val f = Folder(UUID.randomUUID().toString(), "新建文件夹")
        Store.folders.add(f)
        Store.moveToFolder(a, f.id)
        Store.moveToFolder(b, f.id)
        Store.save()
        rebuild()
        input("文件夹名称", f.name) { name ->
            f.name = name.trim().ifEmpty { "新建文件夹" }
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
        if (bs.size == 1) showBookInfo(bs[0]) else batchEdit(bs)
    }

    private fun batchEdit(bs: List<Book>) {
        Dialogs.form(
            this, "批量编辑 ${bs.size} 本",
            listOf("作者(留空则不改)", "CP(留空则不改)", "追加标签(逗号或空格分隔)"), emptyList()
        ) { v ->
            val tags = v[2].split(Regex("[,，、;；\\s]+")).filter { it.isNotBlank() }
            for (b in bs) {
                if (v[0].isNotBlank()) b.author = v[0].trim()
                if (v[1].isNotBlank()) b.cp = v[1].trim()
                for (x in tags) if (!b.tags.contains(x)) b.tags.add(x)
                b.modified = System.currentTimeMillis()
            }
            Store.save()
            exitEdit()
        }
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
        AlertDialog.Builder(this).setTitle(f.name).setItems(arrayOf("重命名", "一键加入书单", "解散文件夹", "删除全部文件")) { _, w ->
            when (w) {
                0 -> input("重命名文件夹", f.name) { n ->
                    if (n.isNotBlank()) {
                        f.name = n.trim()
                        Store.save()
                        rebuild()
                    }
                }
                1 -> addFolderToLists(f)
                2 -> {
                    for (b in Store.books) if (b.folderId == f.id) Store.moveToFolder(b, null)
                    Store.folders.remove(f)
                    if (openFolder?.id == f.id) closePanel()
                    Store.save()
                    rebuild()
                }
                else -> {
                    val bs = Store.folderBooks(f.id).toList()
                    confirm("删除文件夹「${f.name}」以及里面的全部 ${bs.size} 本书?文件和书签都会一起删除,无法恢复。") {
                        for (b in bs) Store.deleteBook(b)
                        Store.folders.remove(f)
                        if (openFolder?.id == f.id) closePanel()
                        Store.save()
                        rebuild()
                    }
                }
            }
        }.show()
    }

    private fun addFolderToLists(f: Folder) {
        val books = Store.folderBooks(f.id).toList()
        if (books.isEmpty()) {
            Toast.makeText(this, "文件夹是空的", Toast.LENGTH_SHORT).show()
            return
        }
        val sel = LinkedHashSet<Playlist>()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val et = Dialogs.field(this, "搜索书单")
        box.addView(et)
        val lv = ListView(this)
        lv.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        box.addView(lv, LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.4f).toInt()))
        var shown: List<Playlist> = Store.playlists.toList()
        fun load(q0: String) {
            val q = q0.trim().lowercase()
            shown = Store.playlists.filter { q.isEmpty() || it.name.lowercase().contains(q) }
            lv.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, shown.map { it.name })
            for ((i, p) in shown.withIndex()) lv.setItemChecked(i, sel.contains(p))
        }
        lv.setOnItemClickListener { _, _, pos, _ ->
            val p = shown[pos]
            if (lv.isItemChecked(pos)) sel.add(p) else sel.remove(p)
        }
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                load(s?.toString() ?: "")
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        load("")
        AlertDialog.Builder(this).setTitle("一键加入书单(" + books.size + " 本)").setView(Dialogs.wrap(this, box))
            .setPositiveButton("加入") { _, _ ->
                var n = 0
                for (p in sel) for (b in books) if (!p.items.contains(b.id)) {
                    p.items.add(b.id)
                    n++
                }
                Store.save()
                Toast.makeText(this, if (sel.isEmpty()) "没有选择书单" else "已加入 " + sel.size + " 个书单,新增 " + n + " 条", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("新建书单") { _, _ ->
                input("新建书单", "") { name ->
                    if (name.isNotBlank()) {
                        val p = Playlist(UUID.randomUUID().toString(), name.trim())
                        p.items.addAll(books.map { it.id })
                        Store.playlists.add(p)
                        Store.save()
                        Toast.makeText(this, "已新建「" + p.name + "」并加入 " + books.size + " 本", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("取消", null).show()
    }

    private fun showBookInfo(b: Book) {
        val info = BookInfo(this, b, {
            pendingCoverBook = b
            pickCover.launch(arrayOf("image/*"))
        }, { rebuild() })
        currentInfo = info
        info.show()
    }

    private fun bookMenu(b: Book) {
        val items = arrayOf("书籍设置", "移动文件夹", "导出", "删除")
        AlertDialog.Builder(this).setTitle(b.title).setItems(items) { _, w ->
            when (w) {
                0 -> showBookInfo(b)
                1 -> moveDialog(b)
                2 -> ExportUi.show(this, b)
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

    private fun openBook(b: Book, ch: Int, para: Int) {
        if (b.type == "comic") {
            startActivity(Intent(this, ComicActivity::class.java).putExtra("id", b.id).putExtra("page", ch))
            return
        }
        startActivity(
            Intent(this, ReaderActivity::class.java).putExtra("id", b.id).putExtra("ch", ch).putExtra("para", para)
        )
    }

    private fun input(title: String, init: String, ok: (String) -> Unit) {
        Dialogs.input(this, title, init, "", ok)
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
                    ImportConvert.copyIn(this, u, folderId)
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
                    "已导入 $n 本" + (if (skipped > 0) ",$skipped 个无法读取(可读取:EPUB、TXT、PDF、MOBI、AZW3、HTML、Markdown、Word docx)" else ""),
                    Toast.LENGTH_LONG
                ).show()
                if (openFirst && first != null) openBook(first, -1, -1)
            }
        }.start()
    }
}

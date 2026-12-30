package com.nena.readaloud

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.Collator
import java.util.Collections
import java.util.Locale
import java.util.UUID

class PlaylistPage(private val act: AppCompatActivity) {
    var cur: Playlist? = null
    val view: LinearLayout = LinearLayout(act)
    var onDetail: ((Playlist?) -> Unit)? = null
    var onOpenBook: ((Book) -> Unit)? = null
    private val top = LinearLayout(act)
    private val bottom = LinearLayout(act)
    private val rv = RecyclerView(act)
    private val emptyTv = TextView(act)
    private val collator: Collator = Collator.getInstance(Locale.CHINA)
    private val selected = LinkedHashSet<String>()
    private var edit = false
    private var lastCur: Playlist? = null
    private var lastClickId: String? = null
    private var lastClickAt = 0L
    private val adapter = Ad()
    private var overviewGrid: Boolean
        get() = act.getSharedPreferences("shelf", android.content.Context.MODE_PRIVATE).getBoolean("pl_grid", false)
        set(v) = act.getSharedPreferences("shelf", android.content.Context.MODE_PRIVATE).edit().putBoolean("pl_grid", v).apply()

    fun toggleOverviewView() {
        overviewGrid = !overviewGrid
        refresh()
    }
    private lateinit var helper: ItemTouchHelper
    private val modeNames = arrayOf("顺序阅读", "乱序阅读", "单本循环")
    private val modeIcons = intArrayOf(R.drawable.ic_toc, R.drawable.ic_shuffle, R.drawable.ic_repeat)
    private val covers = HashMap<String, Bitmap?>()
    private var coverTarget: Playlist? = null
    private var picker: androidx.activity.result.ActivityResultLauncher<String>? = null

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

    private fun count(): Int = cur?.items?.size ?: Store.playlists.size
    private fun bookOf(id: String): Book? = Store.books.firstOrNull { it.id == id }

    private fun coverFile(p: Playlist): File = File(Store.coversDir, "pl_" + p.id + ".jpg")

    private fun coverOf(p: Playlist): Bitmap? {
        if (covers.containsKey(p.id)) return covers[p.id]
        val f = coverFile(p)
        val bmp = if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        covers[p.id] = bmp
        return bmp
    }

    private fun saveCover(p: Playlist, uri: Uri) {
        try {
            val bytes = act.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var sample = 1
            while (o.outWidth / sample > 900) sample *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = sample
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2)
            if (bmp == null) {
                Toast.makeText(act, "无法读取这张图片", Toast.LENGTH_SHORT).show()
                return
            }
            coverFile(p).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            covers.remove(p.id)
            adapter.notifyDataSetChanged()
            Toast.makeText(act, "已设置书单封面", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Toast.makeText(act, "设置封面失败:" + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    private fun clearCover(p: Playlist) {
        coverFile(p).delete()
        covers.remove(p.id)
        adapter.notifyDataSetChanged()
    }

    private fun coverDialog(p: Playlist) {
        val has = coverFile(p).exists()
        val items = if (has) arrayOf("从相册选择图片", "恢复默认(书封面拼图)") else arrayOf("从相册选择图片")
        AlertDialog.Builder(act).setTitle("书单封面").setItems(items) { _, w ->
            if (w == 0) {
                coverTarget = p
                val l = picker
                if (l != null) l.launch("image/*") else Toast.makeText(act, "无法打开相册", Toast.LENGTH_SHORT).show()
            } else {
                clearCover(p)
            }
        }.setNegativeButton("取消", null).show()
    }

    inner class Ad : RecyclerView.Adapter<VH>() {
        override fun getItemCount(): Int = count()
        override fun getItemViewType(position: Int): Int = if ((cur?.grid ?: overviewGrid)) 2 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = VH(
            LayoutInflater.from(parent.context)
                .inflate(if (viewType == 2) R.layout.item_grid else R.layout.item_row, parent, false)
        )

        override fun onBindViewHolder(h: VH, position: Int) {
            val grid = getItemViewType(position) == 2
            h.itemView.setBackgroundColor(Pal.bg)
            h.title.setTextColor(Pal.text)
            h.title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL))
            h.sub.setTextColor(Pal.sub)
            h.star.visibility = View.GONE
            h.more.visibility = View.VISIBLE
            h.more.setImageResource(R.drawable.ic_more_v)
            h.star.setOnTouchListener(null)
            h.itemView.setOnLongClickListener(null)
            h.check.visibility = View.GONE
            if (grid) {
                val colW = (act.resources.displayMetrics.widthPixels - act.dp(24)) / 3 - act.dp(16)
                val lp = h.card.layoutParams
                lp.height = (colW * 1.42f).toInt()
                h.card.layoutParams = lp
            }
            val pl = cur
            if (pl == null) {
                val p = Store.playlists[position]
                val bs = p.items.mapNotNull { bookOf(it) }.take(4)
                BookUi.bindMosaic(act, h.card, h.tile, h.cover, h.mosaic, bs, false)
                val cb = coverOf(p)
                if (cb != null) {
                    h.cover.setImageBitmap(cb)
                    h.cover.scaleType = ImageView.ScaleType.CENTER_CROP
                    h.cover.visibility = View.VISIBLE
                    h.mosaic.visibility = View.GONE
                    h.tile.visibility = View.GONE
                }
                BookUi.styleBar(h.star, h.more, false, false)
                h.more.setColorFilter(Pal.sub)
                h.title.text = p.name
                h.sub.text = p.items.size.toString() + " 本"
                h.more.setOnClickListener { listMenu(p) }
                h.itemView.setOnClickListener {
                    cur = p
                    refresh()
                }
                h.itemView.setOnLongClickListener {
                    helper.startDrag(h)
                    true
                }
                return
            }
            val id = pl.items[position]
            val b = bookOf(id)
            if (b != null) {
                BookUi.bindBook(act, h.card, h.tile, h.cover, h.mosaic, b, grid)
            } else {
                BookUi.styleCard(act, h.card, grid)
                h.cover.visibility = View.GONE
                h.mosaic.visibility = View.GONE
                h.tile.visibility = View.VISIBLE
                h.tile.text = "已删除"
            }
            val hasCover = h.cover.visibility == View.VISIBLE
            BookUi.styleBar(h.star, h.more, hasCover, grid)
            val tint = BookUi.barTint(hasCover, grid)
            h.more.setColorFilter(tint)
            val playingId = SpeakService.instance?.plCurrentId() ?: SpeakService.instance?.book?.id
            val isPlaying = playingId == id
            h.title.setTextColor(if (isPlaying) Pal.accent else Pal.text)
            h.title.text = (if (isPlaying) "♪ " else "") + (b?.title ?: "(已删除的书)")
            h.sub.text = listOf(
                if (pl.showAuthor) (b?.author ?: "") else "", if (pl.showCp) (b?.cp ?: "") else "",
                if (b != null) BookUi.progress(b) else ""
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            BookUi.setCheck(h.check, edit, selected.contains(id))
            if (!edit) {
                h.star.visibility = View.VISIBLE
                h.star.setImageResource(R.drawable.ic_drag)
                h.star.setColorFilter(tint)
                h.star.setOnTouchListener { _, e ->
                    if (e.action == MotionEvent.ACTION_DOWN) helper.startDrag(h)
                    false
                }
                h.star.setOnClickListener(null)
                h.more.visibility = View.VISIBLE
            } else {
                h.more.visibility = View.GONE
            }
            h.more.setOnClickListener {
                val p = h.bindingAdapterPosition
                if (p >= 0) itemMenu(pl, p)
            }
            h.itemView.setOnClickListener {
                val p = h.bindingAdapterPosition
                if (p < 0) return@setOnClickListener
                val pid = pl.items[p]
                if (edit) {
                    toggle(pid)
                    return@setOnClickListener
                }
                val now = android.os.SystemClock.uptimeMillis()
                if (pid == lastClickId && now - lastClickAt < 380) {
                    lastClickId = null
                    bookOf(pid)?.let { onOpenBook?.invoke(it) }
                } else {
                    lastClickId = pid
                    lastClickAt = now
                    playFrom(p)
                }
            }
            h.itemView.setOnLongClickListener {
                val p = h.bindingAdapterPosition
                if (p >= 0 && !edit) enterEdit(pl.items[p])
                true
            }
        }
    }

    init {
        view.orientation = LinearLayout.VERTICAL
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        view.addView(top)
        val fl = FrameLayout(act)
        rv.layoutManager = LinearLayoutManager(act)
        rv.adapter = adapter
        rv.setPadding(act.dp(12), 0, act.dp(12), act.dp(12))
        rv.clipToPadding = false
        fl.addView(rv, FrameLayout.LayoutParams(-1, -1))
        emptyTv.gravity = Gravity.CENTER
        emptyTv.textSize = 15f
        emptyTv.setLineSpacing(0f, 1.3f)
        fl.addView(emptyTv, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        view.addView(fl, LinearLayout.LayoutParams(-1, 0, 1f))
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.visibility = View.GONE
        view.addView(bottom)
        try {
            picker = act.activityResultRegistry.register("playlist_cover_" + UUID.randomUUID(), ActivityResultContracts.GetContent()) { uri ->
                val t = coverTarget
                if (uri != null && t != null) saveCover(t, uri)
            }
        } catch (e: Throwable) {
        }
        helper = ItemTouchHelper(object : ItemTouchHelper.Callback() {
            override fun getMovementFlags(r: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                if (edit) return 0
                val pl = cur
                val g = if (pl == null) overviewGrid else pl.grid
                val d = if (g) {
                    ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
                } else {
                    ItemTouchHelper.UP or ItemTouchHelper.DOWN
                }
                return ItemTouchHelper.Callback.makeMovementFlags(d, 0)
            }

            override fun isLongPressDragEnabled(): Boolean = false
            override fun onMove(r: RecyclerView, vh: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder): Boolean {
                val pl = cur
                val a = vh.bindingAdapterPosition
                val b = t.bindingAdapterPosition
                if (a < 0 || b < 0) return false
                if (pl == null) Collections.swap(Store.playlists, a, b) else Collections.swap(pl.items, a, b)
                adapter.notifyItemMoved(a, b)
                return true
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, d: Int) {}
            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(vh, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh != null) {
                    vh.itemView.scaleX = 1.05f
                    vh.itemView.scaleY = 1.05f
                    vh.itemView.alpha = 0.92f
                }
            }

            override fun clearView(r: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(r, vh)
                vh.itemView.scaleX = 1f
                vh.itemView.scaleY = 1f
                vh.itemView.alpha = 1f
                Store.save()
            }
        })
        helper.attachToRecyclerView(rv)
        rv.addOnItemTouchListener(
            DragSelect(
                android.view.ViewConfiguration.get(act).scaledTouchSlop,
                { pos -> cur?.items?.getOrNull(pos) }, { edit }, selected, { updateEdit() }
            )
        )
        refresh()
    }

    fun back(): Boolean {
        if (edit) {
            exitEdit()
            return true
        }
        if (cur != null) {
            cur = null
            refresh()
            return true
        }
        return false
    }

    fun refreshMarks() {
        if (cur != null && !edit) adapter.notifyDataSetChanged()
    }

    private fun enterEdit(first: String?) {
        edit = true
        selected.clear()
        if (first != null) selected.add(first)
        refresh()
    }

    private fun exitEdit() {
        edit = false
        selected.clear()
        refresh()
    }

    private fun toggle(id: String) {
        if (!selected.add(id)) selected.remove(id)
        updateEdit()
    }

    private fun updateEdit() {
        buildTop()
        buildBottom()
        adapter.notifyDataSetChanged()
    }

    private fun txt(t: String, size: Float, color: Int): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun buildTop() {
        top.removeAllViews()
        val pl = cur ?: return
        if (edit) {
            val all = txt(if (selected.size == pl.items.size && pl.items.isNotEmpty()) "取消全选" else "全选", 15f, Pal.accent)
            all.setPadding(act.dp(20), act.dp(14), act.dp(12), act.dp(14))
            all.setOnClickListener {
                if (selected.size == pl.items.size) selected.clear() else selected.addAll(pl.items)
                updateEdit()
            }
            top.addView(all)
            val c = txt("已选择" + selected.size + "项", 15f, Pal.text)
            c.gravity = Gravity.CENTER
            top.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
            val cancel = txt("取消", 15f, Pal.accent)
            cancel.setPadding(act.dp(12), act.dp(14), act.dp(20), act.dp(14))
            cancel.setOnClickListener { exitEdit() }
            top.addView(cancel)
            return
        }
        val play = LinearLayout(act)
        play.orientation = LinearLayout.HORIZONTAL
        play.gravity = Gravity.CENTER_VERTICAL
        play.setPadding(act.dp(20), act.dp(12), act.dp(8), act.dp(12))
        val ic = act.icon(R.drawable.ic_play, Pal.accent, 22)
        play.addView(ic, LinearLayout.LayoutParams(act.dp(22), act.dp(22)))
        val t = txt("播放全部", 16f, Pal.text)
        t.setPadding(act.dp(10), 0, 0, 0)
        play.addView(t)
        val n = txt("(" + pl.items.size + ")", 13f, Pal.sub)
        n.setPadding(act.dp(4), 0, 0, 0)
        play.addView(n)
        play.setOnClickListener {
            val start = if (Prefs.plMode == 1 && pl.items.isNotEmpty()) (0 until pl.items.size).random() else 0
            playFrom(start)
        }
        top.addView(play, LinearLayout.LayoutParams(0, -2, 1f))
        val mode = LinearLayout(act)
        mode.gravity = Gravity.CENTER_VERTICAL
        mode.setPadding(act.dp(8), act.dp(12), act.dp(8), act.dp(12))
        mode.addView(act.icon(modeIcons[Prefs.plMode], Pal.sub, 20), LinearLayout.LayoutParams(act.dp(20), act.dp(20)))
        val ml = txt(modeNames[Prefs.plMode], 12f, Pal.sub)
        ml.setPadding(act.dp(4), 0, 0, 0)
        mode.addView(ml)
        mode.setOnClickListener { cycleMode() }
        top.addView(mode)
        val e = txt("编辑", 14f, Pal.accent)
        e.setPadding(act.dp(10), act.dp(12), act.dp(20), act.dp(12))
        e.setOnClickListener { enterEdit(null) }
        top.addView(e)
    }

    private fun cycleMode() {
        val m = (Prefs.plMode + 1) % 3
        val s = SpeakService.instance
        if (s != null) s.setPlMode(m) else Prefs.plMode = m
        Toast.makeText(act, modeNames[m], Toast.LENGTH_SHORT).show()
        buildTop()
        buildBottom()
    }

    private fun cell(res: Int, label: String, color: Int, enabled: Boolean, click: () -> Unit): LinearLayout {
        val c = LinearLayout(act)
        c.orientation = LinearLayout.VERTICAL
        c.gravity = Gravity.CENTER
        c.setPadding(0, act.dp(10), 0, act.dp(10))
        c.alpha = if (enabled) 1f else 0.35f
        c.addView(act.icon(res, color, 22), LinearLayout.LayoutParams(act.dp(22), act.dp(22)))
        val t = txt(label, 11f, color)
        t.setPadding(0, act.dp(3), 0, 0)
        c.addView(t)
        c.setOnClickListener { if (enabled) click() }
        c.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        return c
    }

    private fun buildBottom() {
        bottom.removeAllViews()
        if (!edit) {
            bottom.visibility = View.GONE
            return
        }
        bottom.visibility = View.VISIBLE
        bottom.setBackgroundColor(Pal.bg)
        val any = selected.isNotEmpty()
        val pl = cur ?: return
        bottom.addView(cell(R.drawable.ic_close, "移除", Pal.text, any) {
            pl.items.removeAll(selected)
            Store.save()
            exitEdit()
        })
        bottom.addView(cell(R.drawable.ic_pin, "置顶", Pal.text, any) {
            val keep = pl.items.filter { selected.contains(it) }
            pl.items.removeAll(selected)
            pl.items.addAll(0, keep)
            Store.save()
            exitEdit()
        })
        bottom.addView(cell(R.drawable.ic_next, "下一首", Pal.text, any) {
            queueNext(pl.items.filter { selected.contains(it) })
            exitEdit()
        })
        bottom.addView(cell(R.drawable.ic_trash, "删除", 0xFFE53935.toInt(), any) {
            AlertDialog.Builder(act).setMessage("从书架彻底删除选中的 ${selected.size} 本书?文件和书签都会删除。")
                .setPositiveButton("删除") { _, _ ->
                    for (id in selected.toList()) bookOf(id)?.let { Store.deleteBook(it) }
                    Store.save()
                    exitEdit()
                }.setNegativeButton("取消", null).show()
        })
        bottom.addView(cell(modeIcons[Prefs.plMode], modeNames[Prefs.plMode], Pal.accent, true) { cycleMode() })
    }

    private fun queueNext(ids: List<String>) {
        val s = SpeakService.instance
        if (s == null || !s.plActive) {
            Toast.makeText(act, "开始播放书单后,才能设置「下一首」", Toast.LENGTH_SHORT).show()
            return
        }
        for (id in ids.reversed()) s.queueNext(id)
        Toast.makeText(act, "已加入下一首播放", Toast.LENGTH_SHORT).show()
    }

    fun refresh() {
        val pl = cur
        view.setBackgroundColor(Pal.bg)
        rv.setBackgroundColor(Pal.bg)
        emptyTv.setTextColor(Pal.sub)
        if (pl == null) edit = false
        rv.layoutManager = if ((pl != null && pl.grid) || (pl == null && overviewGrid)) GridLayoutManager(act, 3) else LinearLayoutManager(act)
        buildTop()
        buildBottom()
        emptyTv.text = if (pl == null) "还没有书单\n点右上角「＋」新建" else "书单是空的\n点右上角「⋯」选择「增加文件」"
        emptyTv.visibility = if (count() == 0) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
        if (lastCur !== pl) {
            lastCur = pl
            onDetail?.invoke(pl)
        }
    }

    fun menu(anchor: View) {
        val pl = cur ?: return
        val pm = PopupMenu(act, anchor)
        pm.menu.add(0, 1, 0, "增加文件")
        pm.menu.add(0, 2, 1, "重命名书单")
        pm.menu.add(0, 6, 2, "设置书单封面")
        pm.menu.add(0, 3, 3, "更改排序")
        pm.menu.add(0, 4, 4, if (pl.grid) "更改显示:列表" else "更改显示:网格")
        pm.menu.add(0, 5, 5, "删除书单")
        pm.setOnMenuItemClickListener { it ->
            when (it.itemId) {
                1 -> addBooks(pl)
                2 -> rename(pl)
                6 -> coverDialog(pl)
                3 -> sortDialog(pl)
                4 -> {
                    pl.grid = !pl.grid
                    Store.save()
                    refresh()
                }
                5 -> deleteList(pl)
            }
            true
        }
        pm.show()
    }

    fun newList() {
        Dialogs.input(act, "新建书单", "", "书单名称") { n0 ->
            val n = n0.trim()
            if (n.isNotEmpty()) {
                val p = Playlist(UUID.randomUUID().toString(), n)
                Store.playlists.add(p)
                Store.save()
                cur = p
                refresh()
            }
        }
    }

    private fun rename(p: Playlist) {
        Dialogs.input(act, "重命名书单", p.name, "书单名称") { n0 ->
            val n = n0.trim()
            if (n.isNotEmpty()) {
                p.name = n
                Store.save()
                lastCur = null
                refresh()
            }
        }
    }

    private fun deleteList(p: Playlist) {
        AlertDialog.Builder(act).setMessage("删除书单「${p.name}」?书不会被删除。")
            .setPositiveButton("删除") { _, _ ->
                Store.playlists.remove(p)
                coverFile(p).delete()
                covers.remove(p.id)
                Store.save()
                cur = null
                refresh()
            }.setNegativeButton("取消", null).show()
    }

    private fun listMenu(p: Playlist) {
        AlertDialog.Builder(act).setTitle(p.name).setItems(arrayOf("重命名", "设置书单封面", "删除书单")) { _, w ->
            when (w) {
                0 -> rename(p)
                1 -> coverDialog(p)
                else -> deleteList(p)
            }
        }.show()
    }

    private fun itemMenu(pl: Playlist, pos: Int) {
        val id = pl.items.getOrNull(pos) ?: return
        AlertDialog.Builder(act).setItems(arrayOf("置顶", "从书单移除")) { _, w ->
            if (w == 0) {
                pl.items.removeAt(pos)
                pl.items.add(0, id)
            } else {
                pl.items.removeAt(pos)
            }
            Store.save()
            refresh()
        }.show()
    }

    private fun addBooks(pl: Playlist) {
        val sel = LinkedHashSet<String>()
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        val et = Dialogs.field(act, "搜索书名 / 作者 / CP / 标签")
        box.addView(et)
        val lv = ListView(act)
        lv.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        box.addView(lv, LinearLayout.LayoutParams(-1, (act.resources.displayMetrics.heightPixels * 0.5f).toInt()))
        var shown: List<Book> = emptyList()
        fun load(q0: String) {
            val q = q0.trim().lowercase()
            shown = Store.books.filter {
                !pl.items.contains(it.id) && (q.isEmpty() || it.title.lowercase().contains(q) || it.author.lowercase().contains(q) ||
                    it.cp.lowercase().contains(q) || it.tags.any { t -> t.lowercase().contains(q) })
            }
            lv.adapter = ArrayAdapter(
                act, android.R.layout.simple_list_item_multiple_choice,
                shown.map { it.title + (if (it.author.isNotEmpty()) "  · " + it.author else "") }
            )
            for ((i, b) in shown.withIndex()) lv.setItemChecked(i, sel.contains(b.id))
        }
        lv.setOnItemClickListener { _, _, pos, _ ->
            val id = shown[pos].id
            if (lv.isItemChecked(pos)) sel.add(id) else sel.remove(id)
        }
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                load(s?.toString() ?: "")
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        load("")
        AlertDialog.Builder(act).setTitle("增加文件").setView(Dialogs.wrap(act, box))
            .setPositiveButton("添加") { _, _ ->
                pl.items.addAll(sel)
                Store.save()
                refresh()
            }.setNegativeButton("取消", null).show()
    }

    private fun sortDialog(pl: Playlist) {
        val names = arrayOf("书名(拼音)", "作者", "CP", "导入时间(新到旧)", "导入时间(旧到新)", "阅读进度")
        AlertDialog.Builder(act).setTitle("更改排序").setItems(names) { _, w ->
            fun bk(id: String): Book? = bookOf(id)
            val cmp: Comparator<String> = when (w) {
                0 -> Comparator<String> { a, b -> collator.compare(bk(a)?.title ?: "", bk(b)?.title ?: "") }
                1 -> Comparator<String> { a, b -> collator.compare(bk(a)?.author ?: "", bk(b)?.author ?: "") }
                2 -> Comparator<String> { a, b -> collator.compare(bk(a)?.cp ?: "", bk(b)?.cp ?: "") }
                3 -> Comparator<String> { a, b -> (bk(b)?.added ?: 0L).compareTo(bk(a)?.added ?: 0L) }
                4 -> Comparator<String> { a, b -> (bk(a)?.added ?: 0L).compareTo(bk(b)?.added ?: 0L) }
                else -> Comparator<String> { a, b -> (bk(b)?.lastRead ?: 0L).compareTo(bk(a)?.lastRead ?: 0L) }
            }
            pl.items.sortWith(cmp)
            Store.save()
            refresh()
        }.show()
    }

    private fun playFrom(pos: Int) {
        val pl = cur ?: return
        val ids = pl.items.filter { id -> Store.books.any { it.id == id } }
        if (ids.isEmpty()) {
            Toast.makeText(act, "书单里没有可播放的书", Toast.LENGTH_SHORT).show()
            return
        }
        val start = maxOf(0, ids.indexOf(pl.items.getOrNull(pos)))
        Tracker.activePlaylist = pl.id
        ContextCompat.startForegroundService(
            act,
            Intent(act, SpeakService::class.java).setAction(SpeakService.A_PLAYLIST)
                .putExtra("ids", ids.toTypedArray()).putExtra("start", start).putExtra("plid", pl.id)
        )
    }
}

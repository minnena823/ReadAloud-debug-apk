package com.nena.readaloud

import android.content.Intent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.Collator
import java.util.Collections
import java.util.Locale
import java.util.UUID

class PlaylistPage(private val act: AppCompatActivity) {
    var cur: Playlist? = null
    val view: LinearLayout = LinearLayout(act)
    private val actions = LinearLayout(act)
    private val rv = RecyclerView(act)
    private val emptyTv = TextView(act)
    private val collator: Collator = Collator.getInstance(Locale.CHINA)
    private val adapter = Ad()
    private lateinit var helper: ItemTouchHelper

    class VH(v: View, val idx: TextView, val title: TextView, val sub: TextView, val handle: ImageView, val more: ImageView) :
        RecyclerView.ViewHolder(v)

    private fun count(): Int = cur?.items?.size ?: Store.playlists.size

    inner class Ad : RecyclerView.Adapter<VH>() {
        override fun getItemCount(): Int = count()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val row = LinearLayout(act)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(act.dp(20), act.dp(12), act.dp(4), act.dp(12))
            row.layoutParams = RecyclerView.LayoutParams(-1, -2)
            val idx = TextView(act)
            idx.gravity = Gravity.CENTER
            idx.textSize = 14f
            row.addView(idx, LinearLayout.LayoutParams(act.dp(36), -2))
            val col = LinearLayout(act)
            col.orientation = LinearLayout.VERTICAL
            val title = TextView(act)
            title.textSize = 15f
            title.maxLines = 2
            title.ellipsize = android.text.TextUtils.TruncateAt.END
            val sub = TextView(act)
            sub.textSize = 12f
            sub.maxLines = 1
            sub.ellipsize = android.text.TextUtils.TruncateAt.END
            col.addView(title)
            col.addView(sub)
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            val handle = act.icon(R.drawable.ic_drag, Pal.sub, 40)
            handle.setPadding(act.dp(10), act.dp(10), act.dp(10), act.dp(10))
            row.addView(handle)
            val more = act.icon(R.drawable.ic_more, Pal.sub, 40)
            more.setPadding(act.dp(10), act.dp(10), act.dp(10), act.dp(10))
            row.addView(more)
            return VH(row, idx, title, sub, handle, more)
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            h.itemView.setBackgroundColor(Pal.bg)
            h.title.setTextColor(Pal.text)
            h.sub.setTextColor(Pal.sub)
            h.idx.setTextColor(Pal.sub)
            h.handle.setColorFilter(Pal.sub)
            h.more.setColorFilter(Pal.sub)
            h.handle.setOnTouchListener(null)
            val pl = cur
            if (pl == null) {
                val p = Store.playlists[position]
                h.idx.text = (position + 1).toString()
                h.title.text = p.name
                h.sub.text = p.items.size.toString() + " 本"
                h.handle.visibility = View.GONE
                h.itemView.setOnClickListener {
                    cur = p
                    refresh()
                }
                h.more.setOnClickListener { listMenu(p) }
            } else {
                val id = pl.items[position]
                val b = Store.books.firstOrNull { it.id == id }
                val playing = SpeakService.instance?.book?.id == id && SpeakService.instance?.playing == true
                h.idx.text = if (playing) "♪" else (position + 1).toString()
                h.title.text = b?.title ?: "(已删除的书)"
                h.sub.text = listOf(
                    b?.author ?: "", b?.cp ?: "",
                    if (b != null && b.words >= 0) String.format(Locale.US, "%.1f万字", b.words / 10000.0) else ""
                ).filter { it.isNotEmpty() }.joinToString(" · ")
                h.handle.visibility = View.VISIBLE
                h.handle.setOnTouchListener { _, e ->
                    if (e.action == MotionEvent.ACTION_DOWN) helper.startDrag(h)
                    false
                }
                h.itemView.setOnClickListener {
                    val p = h.bindingAdapterPosition
                    if (p >= 0) playFrom(p)
                }
                h.more.setOnClickListener {
                    val p = h.bindingAdapterPosition
                    if (p >= 0) {
                        AlertDialog.Builder(act).setItems(arrayOf("从这本开始播放", "移到最前", "从听单移除")) { _, w ->
                            when (w) {
                                0 -> playFrom(p)
                                1 -> {
                                    val x = pl.items.removeAt(p)
                                    pl.items.add(0, x)
                                    Store.save()
                                    refresh()
                                }
                                else -> {
                                    pl.items.removeAt(p)
                                    Store.save()
                                    refresh()
                                }
                            }
                        }.show()
                    }
                }
            }
        }
    }

    init {
        view.orientation = LinearLayout.VERTICAL
        actions.orientation = LinearLayout.HORIZONTAL
        view.addView(actions)
        val fl = FrameLayout(act)
        rv.layoutManager = LinearLayoutManager(act)
        rv.adapter = adapter
        fl.addView(rv, FrameLayout.LayoutParams(-1, -1))
        emptyTv.gravity = Gravity.CENTER
        emptyTv.textSize = 15f
        fl.addView(emptyTv, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        view.addView(fl, LinearLayout.LayoutParams(-1, 0, 1f))
        helper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled(): Boolean = false
            override fun onMove(r: RecyclerView, vh: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder): Boolean {
                val pl = cur ?: return false
                val a = vh.bindingAdapterPosition
                val b = t.bindingAdapterPosition
                if (a < 0 || b < 0) return false
                Collections.swap(pl.items, a, b)
                adapter.notifyItemMoved(a, b)
                return true
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, d: Int) {}
            override fun clearView(r: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(r, vh)
                Store.save()
            }
        })
        helper.attachToRecyclerView(rv)
        refresh()
    }

    fun back(): Boolean {
        if (cur != null) {
            cur = null
            refresh()
            return true
        }
        return false
    }

    private fun btn(t: String, click: () -> Unit): TextView {
        val b = TextView(act)
        b.text = t
        b.textSize = 14f
        b.setTextColor(Pal.accent)
        b.setPadding(act.dp(20), act.dp(12), act.dp(8), act.dp(12))
        b.setOnClickListener { click() }
        return b
    }

    fun refresh() {
        val pl = cur
        view.setBackgroundColor(Pal.bg)
        rv.setBackgroundColor(Pal.bg)
        emptyTv.setTextColor(Pal.sub)
        actions.removeAllViews()
        if (pl == null) {
            emptyTv.text = "还没有听单\n点右上角「＋」新建"
        } else {
            actions.addView(btn("返回") { back() })
            actions.addView(btn("播放全部") { playFrom(0) })
            actions.addView(btn("添加书目") { addBooks(pl) })
            actions.addView(btn("排序") { sortDialog(pl) })
            emptyTv.text = "「" + pl.name + "」是空的\n点「添加书目」"
        }
        emptyTv.visibility = if (count() == 0) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    fun newList() {
        val et = EditText(act)
        et.hint = "听单名称"
        AlertDialog.Builder(act).setTitle("新建听单").setView(et)
            .setPositiveButton("创建") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) {
                    val p = Playlist(UUID.randomUUID().toString(), n)
                    Store.playlists.add(p)
                    Store.save()
                    cur = p
                    refresh()
                }
            }.setNegativeButton("取消", null).show()
    }

    private fun listMenu(p: Playlist) {
        AlertDialog.Builder(act).setTitle(p.name).setItems(arrayOf("重命名", "删除听单")) { _, w ->
            if (w == 0) {
                val et = EditText(act)
                et.setText(p.name)
                AlertDialog.Builder(act).setTitle("重命名").setView(et)
                    .setPositiveButton("确定") { _, _ ->
                        val n = et.text.toString().trim()
                        if (n.isNotEmpty()) {
                            p.name = n
                            Store.save()
                            refresh()
                        }
                    }.setNegativeButton("取消", null).show()
            } else {
                AlertDialog.Builder(act).setMessage("删除听单「${p.name}」?书不会被删除。")
                    .setPositiveButton("删除") { _, _ ->
                        Store.playlists.remove(p)
                        Store.save()
                        refresh()
                    }.setNegativeButton("取消", null).show()
            }
        }.show()
    }

    private fun addBooks(pl: Playlist) {
        val sel = LinkedHashSet<String>()
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(act.dp(16), act.dp(8), act.dp(16), 0)
        val et = EditText(act)
        et.hint = "搜索书名 / 作者 / CP / 标签"
        et.setSingleLine()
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
        AlertDialog.Builder(act).setTitle("添加书目").setView(box)
            .setPositiveButton("添加") { _, _ ->
                pl.items.addAll(sel)
                Store.save()
                refresh()
            }.setNegativeButton("取消", null).show()
    }

    private fun sortDialog(pl: Playlist) {
        val names = arrayOf("书名(拼音)", "作者", "CP", "导入时间(新到旧)", "导入时间(旧到新)")
        AlertDialog.Builder(act).setTitle("按…排序").setItems(names) { _, w ->
            fun bk(id: String): Book? = Store.books.firstOrNull { it.id == id }
            val cmp: Comparator<String> = when (w) {
                0 -> Comparator<String> { a, b -> collator.compare(bk(a)?.title ?: "", bk(b)?.title ?: "") }
                1 -> Comparator<String> { a, b -> collator.compare(bk(a)?.author ?: "", bk(b)?.author ?: "") }
                2 -> Comparator<String> { a, b -> collator.compare(bk(a)?.cp ?: "", bk(b)?.cp ?: "") }
                3 -> Comparator<String> { a, b -> (bk(b)?.added ?: 0L).compareTo(bk(a)?.added ?: 0L) }
                else -> Comparator<String> { a, b -> (bk(a)?.added ?: 0L).compareTo(bk(b)?.added ?: 0L) }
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
            Toast.makeText(act, "听单里没有可播放的书", Toast.LENGTH_SHORT).show()
            return
        }
        val target = pl.items.getOrNull(pos)
        val start = maxOf(0, ids.indexOf(target))
        ContextCompat.startForegroundService(
            act,
            Intent(act, SpeakService::class.java).setAction(SpeakService.A_PLAYLIST)
                .putExtra("ids", ids.toTypedArray()).putExtra("start", start)
        )
        Toast.makeText(act, "开始播放听单", Toast.LENGTH_SHORT).show()
    }
}

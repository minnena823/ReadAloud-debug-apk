package com.nena.readaloud

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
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

class PlaylistActivity : AppCompatActivity() {
    private var cur: Playlist? = null
    private lateinit var titleBar: TextView
    private lateinit var actions: LinearLayout
    private lateinit var rv: RecyclerView
    private lateinit var emptyTv: TextView
    private val collator: Collator = Collator.getInstance(Locale.CHINA)
    private val adapter = Ad()
    private lateinit var helper: ItemTouchHelper

    class VH(v: View, val idx: TextView, val title: TextView, val sub: TextView, val handle: TextView, val more: TextView) :
        RecyclerView.ViewHolder(v)

    private fun count(): Int = cur?.items?.size ?: Store.playlists.size

    inner class Ad : RecyclerView.Adapter<VH>() {
        override fun getItemCount(): Int = count()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val row = LinearLayout(this@PlaylistActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(12), dp(10), dp(4), dp(10))
            row.layoutParams = RecyclerView.LayoutParams(-1, -2)
            val idx = TextView(this@PlaylistActivity)
            idx.gravity = Gravity.CENTER
            idx.textSize = 14f
            row.addView(idx, LinearLayout.LayoutParams(dp(36), -2))
            val col = LinearLayout(this@PlaylistActivity)
            col.orientation = LinearLayout.VERTICAL
            val title = TextView(this@PlaylistActivity)
            title.textSize = 16f
            title.maxLines = 2
            title.ellipsize = android.text.TextUtils.TruncateAt.END
            val sub = TextView(this@PlaylistActivity)
            sub.textSize = 12f
            sub.maxLines = 1
            sub.ellipsize = android.text.TextUtils.TruncateAt.END
            col.addView(title)
            col.addView(sub)
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            val handle = TextView(this@PlaylistActivity)
            handle.text = "≡"
            handle.textSize = 24f
            handle.setPadding(dp(12), dp(6), dp(12), dp(6))
            row.addView(handle)
            val more = TextView(this@PlaylistActivity)
            more.text = "⋮"
            more.textSize = 22f
            more.setPadding(dp(10), dp(6), dp(10), dp(6))
            row.addView(more)
            return VH(row, idx, title, sub, handle, more)
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            h.itemView.setBackgroundColor(Pal.bg)
            h.title.setTextColor(Pal.text)
            h.sub.setTextColor(Pal.sub)
            h.idx.setTextColor(Pal.sub)
            h.handle.setTextColor(Pal.sub)
            h.more.setTextColor(Pal.sub)
            h.handle.setOnTouchListener(null)
            val pl = cur
            if (pl == null) {
                val p = Store.playlists[position]
                h.idx.text = "♫"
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
                h.idx.text = if (playing) "▶" else (position + 1).toString()
                h.title.text = b?.title ?: "(已删除的书)"
                h.sub.text = listOf(
                    b?.author ?: "", b?.cp ?: "", if (b != null && b.words >= 0) String.format(Locale.US, "%.1f万字", b.words / 10000.0) else ""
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
                        AlertDialog.Builder(this@PlaylistActivity).setItems(arrayOf("从这本开始播放", "移到最前", "从听单移除")) { _, w ->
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        titleBar = TextView(this)
        titleBar.textSize = 18f
        titleBar.setTextColor(0xFFFFFFFF.toInt())
        titleBar.setBackgroundColor(0xFF1E88E5.toInt())
        titleBar.setPadding(dp(16), dp(16), dp(16), dp(16))
        titleBar.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        root.addView(titleBar)
        actions = LinearLayout(this)
        actions.orientation = LinearLayout.HORIZONTAL
        root.addView(actions)
        val fl = android.widget.FrameLayout(this)
        rv = RecyclerView(this)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter
        fl.addView(rv, android.widget.FrameLayout.LayoutParams(-1, -1))
        emptyTv = TextView(this)
        emptyTv.gravity = Gravity.CENTER
        emptyTv.textSize = 15f
        fl.addView(emptyTv, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        root.addView(fl, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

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
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (cur != null) {
                    cur = null
                    refresh()
                } else {
                    finish()
                }
            }
        })
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun btn(t: String, click: () -> Unit): Button {
        val b = Button(this)
        b.text = t
        b.textSize = 13f
        b.isAllCaps = false
        b.setOnClickListener { click() }
        b.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        return b
    }

    private fun refresh() {
        val pl = cur
        (rv.parent as View).setBackgroundColor(Pal.bg)
        window.decorView.setBackgroundColor(Pal.bg)
        emptyTv.setTextColor(Pal.sub)
        actions.removeAllViews()
        if (pl == null) {
            titleBar.text = "←  听单"
            actions.addView(btn("＋ 新建听单") { newList() })
            emptyTv.text = "还没有听单\n点上面「新建听单」"
        } else {
            titleBar.text = "←  听单 · " + pl.name
            actions.addView(btn("▶ 播放全部") { playFrom(0) })
            actions.addView(btn("＋ 添加书目") { addBooks(pl) })
            actions.addView(btn("排序") { sortDialog(pl) })
            emptyTv.text = "听单是空的\n点「添加书目」"
        }
        emptyTv.visibility = if (count() == 0) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun newList() {
        val et = EditText(this)
        et.hint = "听单名称"
        AlertDialog.Builder(this).setTitle("新建听单").setView(et)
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
        AlertDialog.Builder(this).setTitle(p.name).setItems(arrayOf("重命名", "删除听单")) { _, w ->
            if (w == 0) {
                val et = EditText(this)
                et.setText(p.name)
                AlertDialog.Builder(this).setTitle("重命名").setView(et)
                    .setPositiveButton("确定") { _, _ ->
                        val n = et.text.toString().trim()
                        if (n.isNotEmpty()) {
                            p.name = n
                            Store.save()
                            refresh()
                        }
                    }.setNegativeButton("取消", null).show()
            } else {
                AlertDialog.Builder(this).setMessage("删除听单「${p.name}」?书不会被删除。")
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
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(8), dp(16), 0)
        val et = EditText(this)
        et.hint = "搜索书名 / 作者 / CP / 标签"
        et.setSingleLine()
        box.addView(et)
        val lv = ListView(this)
        lv.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        box.addView(lv, LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.5f).toInt()))
        var shown: List<Book> = emptyList()
        fun load(q0: String) {
            val q = q0.trim().lowercase()
            shown = Store.books.filter {
                !pl.items.contains(it.id) && (q.isEmpty() || it.title.lowercase().contains(q) || it.author.lowercase().contains(q) ||
                    it.cp.lowercase().contains(q) || it.tags.any { t -> t.lowercase().contains(q) })
            }
            lv.adapter = ArrayAdapter(
                this, android.R.layout.simple_list_item_multiple_choice,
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
        AlertDialog.Builder(this).setTitle("添加书目").setView(box)
            .setPositiveButton("添加") { _, _ ->
                pl.items.addAll(sel)
                Store.save()
                refresh()
            }.setNegativeButton("取消", null).show()
    }

    private fun sortDialog(pl: Playlist) {
        val names = arrayOf("书名(拼音)", "作者", "CP", "导入时间(新到旧)", "导入时间(旧到新)")
        AlertDialog.Builder(this).setTitle("按…排序").setItems(names) { _, w ->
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
            Toast.makeText(this, "听单里没有可播放的书", Toast.LENGTH_SHORT).show()
            return
        }
        val target = pl.items.getOrNull(pos)
        val start = maxOf(0, ids.indexOf(target))
        ContextCompat.startForegroundService(
            this,
            Intent(this, SpeakService::class.java).setAction(SpeakService.A_PLAYLIST)
                .putExtra("ids", ids.toTypedArray()).putExtra("start", start)
        )
        Toast.makeText(this, "开始播放听单", Toast.LENGTH_SHORT).show()
    }
}

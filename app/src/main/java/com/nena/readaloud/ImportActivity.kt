package com.nena.readaloud

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 导入文件:列出手机里可读取的文档,也可以转到系统文件页自己找 */
class ImportActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    class Doc(val file: File) {
        val name: String = file.name
        val ext: String = name.substringAfterLast('.', "").lowercase()
        val size: Long = file.length()
        val time: Long = file.lastModified()
        val key: String get() = "$name|$size"
        var done = false
    }

    private val sortNames = arrayOf("时间", "大小", "类型", "名称")
    private var sort = 0
    private var all: List<Doc> = emptyList()
    private val shown = ArrayList<Doc>()
    private val picked = LinkedHashSet<String>()
    private var scanned = false
    private var scanning = false
    private var importing = false
    private val folderId: String? by lazy { intent.getStringExtra("folder") }
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private lateinit var sortTv: TextView
    private lateinit var search: EditText
    private lateinit var list: RecyclerView
    private lateinit var note: TextView
    private lateinit var grant: TextView
    private lateinit var fullRow: LinearLayout
    private lateinit var allTv: TextView
    private lateinit var goTv: TextView
    private val adapter = Ad()

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importAll(uris.map { Pair(it, "") })
    }
    private val askRead = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scan(false) else Toast.makeText(this, "没有存储权限,可以用「目录查找」选择文件", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sort = getSharedPreferences("import", MODE_PRIVATE).getInt("sort", 0)
        build()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (importing) Toast.makeText(this@ImportActivity, "正在导入,请稍候", Toast.LENGTH_SHORT).show() else finish()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (!scanned && !scanning && allowed()) scan(false) else refresh()
    }

    // ---------- 权限 ----------
    private fun allowed(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            } catch (e: ActivityNotFoundException) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (e2: ActivityNotFoundException) {
                    Toast.makeText(this, "这台手机没有提供授权页面,请用「目录查找」", Toast.LENGTH_LONG).show()
                }
            }
        } else askRead.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    // ---------- 扫描 ----------
    private fun scan(full: Boolean) {
        if (scanning) return
        if (!allowed()) {
            requestAccess()
            return
        }
        scanning = true
        refresh()
        Thread {
            val root = Environment.getExternalStorageDirectory()
            val found = LinkedHashMap<String, Doc>()
            fun walk(d: File, depth: Int) {
                if (depth < 0 || found.size >= 5000) return
                for (f in d.listFiles() ?: return) {
                    if (f.name.startsWith(".")) continue
                    if (f.isDirectory) {
                        if (d == root && f.name == "Android" && depth > 0) walk(File(f, "media"), 8) else walk(f, depth - 1)
                    } else if (ImportConvert.supported(f.name) && f.length() > 0L) found[f.absolutePath] = Doc(f)
                }
            }
            try {
                if (full) walk(root, 14) else {
                    walk(root, 0)
                    for (n in listOf("Download", "Downloads", "Documents", "Books", "Book", "tencent", "Tencent", "BaiduNetdisk", "Quark", "Android/media")) {
                        walk(File(root, n), 8)
                    }
                }
            } catch (e: Exception) {
            }
            val docs = ArrayList(found.values)
            runOnUiThread {
                all = docs
                markDone()
                scanning = false
                scanned = true
                refresh()
                if (full) Toast.makeText(this, "共找到 " + docs.size + " 个文件", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    /** 已导入:导入记录里有且书还在,或书架上有同名同大小的书 */
    private fun markDone() {
        val sp = getSharedPreferences("import_src", MODE_PRIVATE)
        val ids = Store.books.map { it.id }.toHashSet()
        val same = Store.books.map { it.title + "|" + Store.fileOf(it).length() }.toHashSet()
        for (d in all) {
            val id = sp.getString(d.key, null)
            d.done = (id != null && id in ids) || (d.name.substringBeforeLast('.') + "|" + d.size) in same
        }
    }

    // ---------- 导入 ----------
    private fun importAll(items: List<Pair<Uri, String>>) {
        if (importing || items.isEmpty()) return
        importing = true
        goTv.text = "正在导入"
        val app = applicationContext
        val folder = folderId
        Thread {
            var bad = 0
            val got = ArrayList<Pair<Book, String>>()
            for ((i, it0) in items.withIndex()) {
                runOnUiThread { goTv.text = "正在导入 " + (i + 1) + "/" + items.size }
                val b = try {
                    ImportConvert.copyIn(app, it0.first, folder)
                } catch (e: Throwable) {
                    null
                }
                if (b != null) got.add(Pair(b, it0.second)) else bad++
            }
            runOnUiThread {
                val ed = app.getSharedPreferences("import_src", MODE_PRIVATE).edit()
                var n = 0
                for ((b, key) in got) {
                    val r = Store.addBook(b)
                    if (r === b) n++
                    if (key.isNotEmpty()) ed.putString(key, r.id)
                }
                ed.apply()
                importing = false
                val old = got.size - n
                Toast.makeText(
                    app, "已导入 $n 本" + (if (old > 0) ",$old 本已在书架" else "") +
                        (if (bad > 0) ",$bad 个无法读取(可读取:EPUB、TXT、PDF、MOBI、AZW3、HTML、Markdown、Word docx)" else ""),
                    Toast.LENGTH_LONG
                ).show()
                if (got.isNotEmpty()) finish() else refresh()
            }
        }.start()
    }

    // ---------- 界面 ----------
    private fun tv(t: String, size: Float, color: Int): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun build() {
        setBars(Pal.bg, !Prefs.night)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(8), dp(12), dp(8), dp(10))
        val back = icon(R.drawable.ic_back, Pal.text, 44)
        back.setPadding(dp(10), dp(10), dp(10), dp(10))
        back.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        head.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val seg = LinearLayout(this)
        seg.background = Pal.round(Pal.bg, dp(17).toFloat()).also { it.setStroke(dp(1), Pal.accent) }
        fun part(t: String, on: Boolean, click: () -> Unit) {
            val v = tv(t, 14f, if (on) 0xFFFFFFFF.toInt() else Pal.accent)
            v.gravity = Gravity.CENTER
            v.maxLines = 1
            v.setPadding(dp(16), 0, dp(16), 0)
            if (on) v.background = Pal.round(Pal.accent, dp(17).toFloat())
            v.setOnClickListener { click() }
            seg.addView(v, LinearLayout.LayoutParams(-2, dp(34)))
        }
        part("文件扫描", true) { scan(false) }
        part("目录查找", false) { if (!importing) pickFiles.launch(arrayOf("*/*")) }
        head.addView(seg)
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        sortTv = tv("", 14f, Pal.text)
        sortTv.gravity = Gravity.CENTER
        sortTv.maxLines = 1
        sortTv.setPadding(dp(4), dp(8), dp(8), dp(8))
        sortTv.setOnClickListener { sortMenu() }
        head.addView(sortTv)
        root.addView(head)

        val sr = LinearLayout(this)
        sr.gravity = Gravity.CENTER_VERTICAL
        sr.setPadding(dp(16), 0, dp(8), dp(10))
        search = EditText(this)
        search.background = Pal.round(Pal.card, dp(18).toFloat())
        search.hint = "搜索文件名"
        search.setHintTextColor(Pal.sub)
        search.setTextColor(Pal.text)
        search.textSize = 14f
        search.setSingleLine()
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH
        search.setPadding(dp(16), 0, dp(16), 0)
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        fun hideKeys() {
            search.clearFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        }
        search.setOnEditorActionListener { _, _, _ ->
            hideKeys()
            true
        }
        sr.addView(search, LinearLayout.LayoutParams(0, dp(36), 1f))
        val sb = tv("搜索", 15f, Pal.accent)
        sb.setPadding(dp(14), dp(8), dp(12), dp(8))
        sb.setOnClickListener { hideKeys() }
        sr.addView(sb)
        root.addView(sr)
        root.addView(line(), LinearLayout.LayoutParams(-1, 1))

        val host = FrameLayout(this)
        list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        host.addView(list, FrameLayout.LayoutParams(-1, -1))
        val mid = LinearLayout(this)
        mid.orientation = LinearLayout.VERTICAL
        mid.gravity = Gravity.CENTER_HORIZONTAL
        mid.setPadding(dp(32), 0, dp(32), 0)
        note = tv("", 14f, Pal.sub)
        note.gravity = Gravity.CENTER
        note.setLineSpacing(0f, 1.4f)
        mid.addView(note)
        grant = tv("去授权", 15f, 0xFFFFFFFF.toInt())
        grant.background = Pal.round(Pal.accent, dp(20).toFloat())
        grant.setPadding(dp(28), dp(10), dp(28), dp(10))
        grant.setOnClickListener { requestAccess() }
        mid.addView(grant, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(16) })
        host.addView(mid, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        root.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))

        fullRow = LinearLayout(this)
        fullRow.gravity = Gravity.CENTER
        fullRow.setBackgroundColor(Pal.card)
        fullRow.setPadding(0, dp(12), 0, dp(12))
        fullRow.addView(tv("没找到目标文档,试试 ", 13f, Pal.sub))
        val fs = tv("全盘扫描", 13f, Pal.text)
        fs.paintFlags = fs.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        fullRow.addView(fs)
        fullRow.setOnClickListener { scan(true) }
        root.addView(fullRow, LinearLayout.LayoutParams(-1, -2))

        val bar = LinearLayout(this)
        allTv = tv("全选", 16f, Pal.text)
        allTv.gravity = Gravity.CENTER
        allTv.setOnClickListener {
            val free = shown.filter { !it.done }.map { it.file.absolutePath }
            if (free.isNotEmpty() && picked.containsAll(free)) picked.removeAll(free.toSet()) else picked.addAll(free)
            refresh()
        }
        goTv = tv("", 16f, 0xFFFFFFFF.toInt())
        goTv.gravity = Gravity.CENTER
        goTv.setBackgroundColor(Pal.accent)
        goTv.setOnClickListener {
            if (importing) return@setOnClickListener
            val sel = all.filter { it.file.absolutePath in picked }
            if (sel.isEmpty()) Toast.makeText(this, "请先选择文件", Toast.LENGTH_SHORT).show()
            else importAll(sel.map { Pair(Uri.fromFile(it.file), it.key) })
        }
        bar.addView(allTv, LinearLayout.LayoutParams(0, dp(54), 1f))
        bar.addView(goTv, LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(bar)
        setContentView(root)
        refresh()
    }

    private fun line(): View = View(this).also { it.setBackgroundColor(Pal.line) }

    private fun sortMenu() {
        val pm = PopupMenu(this, sortTv)
        for ((i, n) in sortNames.withIndex()) pm.menu.add(1, i, i, "按$n")
        pm.menu.setGroupCheckable(1, true, true)
        pm.menu.findItem(sort).isChecked = true
        pm.setOnMenuItemClickListener {
            sort = it.itemId
            getSharedPreferences("import", MODE_PRIVATE).edit().putInt("sort", sort).apply()
            refresh()
            list.scrollToPosition(0)
            true
        }
        pm.show()
    }

    private fun refresh() {
        if (!this::goTv.isInitialized) return
        val q = search.text.toString().trim().lowercase()
        val co = Collator.getInstance(Locale.CHINA)
        val byName = Comparator<Doc> { a, b -> co.compare(a.name, b.name) }
        val cmp: Comparator<Doc> = when (sort) {
            1 -> compareByDescending<Doc> { it.size }
            2 -> compareBy<Doc> { it.ext }.then(byName)
            3 -> byName
            else -> compareByDescending<Doc> { it.time }
        }
        shown.clear()
        shown.addAll(all.filter { q.isEmpty() || it.name.lowercase().contains(q) }.sortedWith(cmp))
        picked.retainAll(all.filter { !it.done }.map { it.file.absolutePath }.toSet())
        adapter.notifyDataSetChanged()
        val ok = allowed()
        sortTv.text = "按" + sortNames[sort] + " ▾"
        note.text = when {
            !ok -> "需要允许访问手机里的文件,才能列出可导入的文档。\n不想授权时,点「目录查找」也能选择文件导入。"
            scanning -> "正在扫描…"
            shown.isEmpty() -> if (q.isNotEmpty()) "没有找到相关文件" else "没有找到可导入的文件"
            else -> ""
        }
        note.visibility = if (note.text.isEmpty() || (scanning && shown.isNotEmpty())) View.GONE else View.VISIBLE
        grant.visibility = if (ok) View.GONE else View.VISIBLE
        fullRow.visibility = if (ok) View.VISIBLE else View.GONE
        val free = shown.filter { !it.done }.map { it.file.absolutePath }
        allTv.text = if (free.isNotEmpty() && picked.containsAll(free)) "取消全选" else "全选"
        if (!importing) goTv.text = "导入(" + picked.size + ")"
    }

    private fun sizeText(n: Long): String = when {
        n >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", n / 1073741824.0)
        n >= 1L shl 20 -> String.format(Locale.US, "%.2f MB", n / 1048576.0)
        n >= 1024L -> String.format(Locale.US, "%.1f KB", n / 1024.0)
        else -> "$n B"
    }

    private class VH(
        val row: View, val type: TextView, val name: TextView, val info: TextView, val done: TextView, val check: ImageView
    ) : RecyclerView.ViewHolder(row)

    private inner class Ad : RecyclerView.Adapter<VH>() {
        override fun getItemCount(): Int = shown.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val c = this@ImportActivity
            val wrap = LinearLayout(c)
            wrap.orientation = LinearLayout.VERTICAL
            wrap.layoutParams = RecyclerView.LayoutParams(-1, -2)
            val row = LinearLayout(c)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(16), dp(14), dp(16), dp(14))
            val type = tv("", 10f, 0xFFFFFFFF.toInt())
            type.typeface = Typeface.DEFAULT_BOLD
            type.gravity = Gravity.CENTER
            type.maxLines = 1
            type.setPadding(0, dp(6), 0, 0)
            row.addView(type, LinearLayout.LayoutParams(dp(34), dp(42)))
            val col = LinearLayout(c)
            col.orientation = LinearLayout.VERTICAL
            val name = tv("", 15f, Pal.text)
            name.maxLines = 2
            name.ellipsize = TextUtils.TruncateAt.MIDDLE
            val info = tv("", 12f, Pal.sub)
            info.setPadding(0, dp(3), 0, 0)
            col.addView(name)
            col.addView(info)
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).also {
                it.leftMargin = dp(16)
                it.rightMargin = dp(12)
            })
            val done = tv("已导入", 12f, Pal.sub)
            row.addView(done)
            val check = ImageView(c)
            check.setPadding(dp(4), dp(4), dp(4), dp(4))
            check.setImageResource(R.drawable.ic_check)
            row.addView(check, LinearLayout.LayoutParams(dp(22), dp(22)))
            wrap.addView(row)
            wrap.addView(line(), LinearLayout.LayoutParams(-1, 1).also { it.leftMargin = dp(16) })
            return VH(wrap, type, name, info, done, check)
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val d = shown[position]
            h.type.text = when (d.ext) {
                "markdown" -> "MD"
                "xhtml", "htm" -> "HTML"
                else -> d.ext.uppercase()
            }
            h.type.textSize = if (h.type.text.length > 3) 9f else 11f
            h.type.background = Sheet(typeColor(d.ext), dp(4).toFloat())
            h.name.text = d.name
            h.info.text = sizeText(d.size) + "   " + dateFmt.format(Date(d.time))
            h.done.visibility = if (d.done) View.VISIBLE else View.GONE
            h.check.visibility = if (d.done) View.GONE else View.VISIBLE
            val on = d.file.absolutePath in picked
            val g = GradientDrawable()
            g.shape = GradientDrawable.OVAL
            if (on) g.setColor(Pal.accent) else g.setStroke(dp(1), 0xFFBDBDBD.toInt())
            h.check.background = g
            h.check.imageTintList = ColorStateList.valueOf(if (on) 0xFFFFFFFF.toInt() else 0)
            h.row.setOnClickListener {
                if (d.done || importing) return@setOnClickListener
                val p = d.file.absolutePath
                if (!picked.add(p)) picked.remove(p)
                refresh()
            }
        }
    }

    private fun typeColor(ext: String): Int = when (ext) {
        "pdf" -> 0xFF6C7BFF
        "epub" -> 0xFFFFA126
        "txt" -> 0xFF14B8A0
        "docx" -> 0xFF3E8EF7
        "mobi", "azw", "azw3", "prc" -> 0xFFE5697B
        else -> 0xFF8A94A6
    }.toInt()

    /** 右上角折起的文件图标底 */
    private class Sheet(color: Int, private val r: Float) : Drawable() {
        private val body = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color }
        private val fold = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = 0xCCFFFFFF.toInt() }

        override fun draw(c: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            c.drawRoundRect(0f, 0f, w, h, r, r, body)
            val f = w * 0.24f
            val p = Path()
            p.moveTo(w - f - r * 0.6f, r * 0.6f)
            p.lineTo(w - r * 0.6f, f + r * 0.6f)
            p.lineTo(w - f - r * 0.6f, f + r * 0.6f)
            p.close()
            c.drawPath(p, fold)
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}

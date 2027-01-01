package com.nena.readaloud

import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BookInfo(
    private val act: AppCompatActivity,
    private val b: Book,
    private val pickCover: () -> Unit,
    private val onChanged: () -> Unit
) {
    private val dlg = Dialog(act, android.R.style.Theme_DeviceDefault_NoActionBar)
    private var editing = false
    private lateinit var content: LinearLayout
    private lateinit var actionTv: TextView
    private val extraRows = ArrayList<Pair<EditText, EditText>>()
    private var eTitle: EditText? = null
    private var eAuthor: EditText? = null
    private var eCp: EditText? = null
    private var eWork: EditText? = null
    private var eTags: EditText? = null

    fun show() {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)
        val bar = LinearLayout(act)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(act.dp(8), act.dp(10), act.dp(16), act.dp(6))
        val back = act.icon(R.drawable.ic_back, Pal.text, 44)
        back.setPadding(act.dp(10), act.dp(10), act.dp(10), act.dp(10))
        back.setOnClickListener { dlg.dismiss() }
        bar.addView(back, LinearLayout.LayoutParams(act.dp(44), act.dp(44)))
        val t = TextView(act)
        t.text = "书籍信息"
        t.textSize = 18f
        t.setTextColor(Pal.text)
        t.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        t.setPadding(act.dp(8), 0, 0, 0)
        bar.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        actionTv = TextView(act)
        actionTv.textSize = 15f
        actionTv.setTextColor(Pal.accent)
        actionTv.setPadding(act.dp(12), act.dp(8), act.dp(4), act.dp(8))
        actionTv.setOnClickListener {
            if (editing) save() else {
                editing = true
                render()
            }
        }
        bar.addView(actionTv)
        root.addView(bar)
        val sv = ScrollView(act)
        content = LinearLayout(act)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(act.dp(24), act.dp(8), act.dp(24), act.dp(32))
        sv.addView(content)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Pal.bg))
        dlg.window?.setLayout(-1, -1)
        dlg.window?.statusBarColor = Pal.bg
        render()
        dlg.show()
    }

    fun refreshCover() {
        if (dlg.isShowing) render()
    }

    private fun label(t: String): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = 14f
        v.setTextColor(Pal.sub)
        v.layoutParams = LinearLayout.LayoutParams(act.dp(76), -2)
        return v
    }

    private fun row(name: String, value: View): LinearLayout {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, act.dp(8), 0, act.dp(8))
        r.addView(label(name))
        r.addView(value, LinearLayout.LayoutParams(0, -2, 1f))
        return r
    }

    private fun text(v: String): TextView {
        val t = TextView(act)
        t.text = if (v.isEmpty()) "-" else v
        t.textSize = 15f
        t.setTextColor(Pal.text)
        t.setLineSpacing(0f, 1.15f)
        return t
    }

    private fun edit(v: String, hint: String): EditText {
        val e = EditText(act)
        e.setText(v)
        e.hint = hint
        e.setSingleLine()
        e.textSize = 15f
        e.setTextColor(Pal.text)
        e.setHintTextColor(Pal.sub)
        return e
    }

    private fun size(): String {
        val n = Store.fileOf(b).length()
        return if (n >= 1048576) String.format(Locale.US, "%.1f MB", n / 1048576.0) else (n / 1024).toString() + " KB"
    }

    private fun render() {
        content.removeAllViews()
        extraRows.clear()
        actionTv.text = if (editing) "保存" else "修改"
        val head = LinearLayout(act)
        head.orientation = LinearLayout.VERTICAL
        head.gravity = Gravity.CENTER_HORIZONTAL
        val card = android.widget.FrameLayout(act)
        val tile = TextView(act)
        val cover = ImageView(act)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        val mosaic = LinearLayout(act)
        card.addView(tile, android.widget.FrameLayout.LayoutParams(-1, -1))
        card.addView(cover, android.widget.FrameLayout.LayoutParams(-1, -1))
        card.addView(mosaic, android.widget.FrameLayout.LayoutParams(-1, -1))
        // 先放进布局拿到尺寸,再填封面:预览字要按卡片高度算行数
        head.addView(card, LinearLayout.LayoutParams(act.dp(112), act.dp(158)))
        BookUi.bindBook(act, card, tile, cover, mosaic, b, true)
        if (editing) {
            val r = LinearLayout(act)
            r.gravity = Gravity.CENTER
            val a = text("更换封面")
            a.setTextColor(Pal.accent)
            a.setPadding(act.dp(14), act.dp(12), act.dp(14), act.dp(4))
            a.setOnClickListener { pickCover() }
            val d = text("移除封面")
            d.setTextColor(Pal.accent)
            d.setPadding(act.dp(14), act.dp(12), act.dp(14), act.dp(4))
            d.setOnClickListener {
                if (b.cover.isNotEmpty()) File(Store.coversDir, b.cover).delete()
                b.cover = ""
                Covers.invalidate(b.id)
                Store.save()
                onChanged()
                render()
            }
            r.addView(a)
            r.addView(d)
            head.addView(r)
        }
        head.setPadding(0, act.dp(8), 0, act.dp(12))
        content.addView(head, LinearLayout.LayoutParams(-1, -2))

        if (editing) {
            eTitle = edit(b.title, "书名")
            eAuthor = edit(b.author, "作者")
            eCp = edit(b.cp, "CP")
            eWork = edit(b.extra[WORK] ?: "", "原作")
            eTags = edit(b.tags.joinToString(","), "标签,用逗号分隔")
            content.addView(row("书名", eTitle!!))
            content.addView(row("作者", eAuthor!!))
            content.addView(row("CP", eCp!!))
            content.addView(row("原作", eWork!!))
            content.addView(row("标签", eTags!!))
            val box = LinearLayout(act)
            box.orientation = LinearLayout.VERTICAL
            content.addView(row("其他标签", box))
            fun addExtra(k: String, v: String) {
                val line = LinearLayout(act)
                line.gravity = Gravity.CENTER_VERTICAL
                val ek = edit(k, "名称")
                val ev = edit(v, "内容")
                line.addView(ek, LinearLayout.LayoutParams(0, -2, 1f))
                line.addView(ev, LinearLayout.LayoutParams(0, -2, 1.4f))
                val del = act.icon(R.drawable.ic_close, Pal.sub, 32)
                del.setPadding(act.dp(8), act.dp(8), act.dp(8), act.dp(8))
                line.addView(del, LinearLayout.LayoutParams(act.dp(32), act.dp(32)))
                box.addView(line)
                val p = Pair(ek, ev)
                extraRows.add(p)
                del.setOnClickListener {
                    box.removeView(line)
                    extraRows.remove(p)
                }
            }
            for ((k, v) in b.extra) if (k != WORK) addExtra(k, v)
            val add = text("＋ 添加自定义标签")
            add.setTextColor(Pal.accent)
            add.setPadding(0, act.dp(8), 0, act.dp(8))
            add.setOnClickListener { addExtra("", "") }
            box.addView(add)
        } else {
            content.addView(row("书名", text(b.title)))
            content.addView(row("作者", text(b.author)))
            content.addView(row("CP", text(b.cp)))
            content.addView(row("原作", text(b.extra[WORK] ?: "")))
            content.addView(row("标签", text(b.tags.joinToString(" ") { "#$it" })))
            content.addView(row("其他标签", text(b.extra.entries.filter { it.key != WORK }.joinToString("\n") { it.key + ":" + it.value })))
        }
        content.addView(row("格式", text(b.type.uppercase())))
        content.addView(row("大小", text(size())))
        content.addView(row("章节", text(if (b.chCount > 0) "共" + b.chCount + "章" else "")))
        content.addView(row("字数", text(if (b.words >= 0) BookUi.words(b.words) else "统计中…")))
        content.addView(row("导入时间", text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(b.added)))))
    }

    private fun save() {
        val title = eTitle?.text?.toString()?.trim() ?: ""
        if (title.isEmpty()) {
            Toast.makeText(act, "书名不能为空", Toast.LENGTH_SHORT).show()
            return
        }
        b.title = title
        b.author = eAuthor?.text?.toString()?.trim() ?: ""
        b.cp = eCp?.text?.toString()?.trim() ?: ""
        b.tags = (eTags?.text?.toString() ?: "").split(Regex("[,，、;；\\s]+")).filter { it.isNotBlank() }.distinct().toMutableList()
        val ex = LinkedHashMap<String, String>()
        val work = eWork?.text?.toString()?.trim() ?: ""
        if (work.isNotEmpty()) ex[WORK] = work
        for ((k, v) in extraRows) {
            val key = k.text.toString().trim()
            if (key.isNotEmpty() && key != WORK) ex[key] = v.text.toString().trim()
        }
        b.extra = ex
        b.modified = System.currentTimeMillis()
        Store.save()
        onChanged()
        editing = false
        render()
    }

    companion object {
        const val WORK = "原作"
    }
}

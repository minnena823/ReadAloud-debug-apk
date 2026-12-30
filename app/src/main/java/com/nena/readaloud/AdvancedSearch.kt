package com.nena.readaloud

import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class AdvFilter {
    var titleIn = ""
    var titleEx = ""
    val authorIn = LinkedHashSet<String>()
    val authorEx = LinkedHashSet<String>()
    val cpIn = LinkedHashSet<String>()
    val cpEx = LinkedHashSet<String>()
    val workIn = LinkedHashSet<String>()
    val workEx = LinkedHashSet<String>()
    val tagIn = LinkedHashSet<String>()
    val tagEx = LinkedHashSet<String>()

    fun isEmpty(): Boolean = titleIn.isBlank() && titleEx.isBlank() && authorIn.isEmpty() && authorEx.isEmpty() &&
        cpIn.isEmpty() && cpEx.isEmpty() && workIn.isEmpty() && workEx.isEmpty() && tagIn.isEmpty() && tagEx.isEmpty()

    private fun words(s: String): List<String> = s.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }

    fun matches(b: Book): Boolean {
        val t = b.title.lowercase()
        if (!words(titleIn).all { t.contains(it) }) return false
        if (words(titleEx).any { t.contains(it) }) return false
        if (authorIn.isNotEmpty() && b.author !in authorIn) return false
        if (b.author in authorEx) return false
        if (cpIn.isNotEmpty() && b.cp !in cpIn) return false
        if (b.cp in cpEx) return false
        val w = b.extra[BookInfo.WORK] ?: ""
        if (workIn.isNotEmpty() && w !in workIn) return false
        if (w in workEx) return false
        if (tagIn.isNotEmpty() && b.tags.none { it in tagIn }) return false
        if (b.tags.any { it in tagEx }) return false
        return true
    }
}

object AdvancedSearch {
    private fun pickMulti(act: AppCompatActivity, title: String, all: List<String>, set: MutableSet<String>, done: () -> Unit) {
        val sel = LinkedHashSet(set)
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        val et = Dialogs.field(act, "搜索" + title)
        box.addView(et)
        val lv = ListView(act)
        lv.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        box.addView(lv, LinearLayout.LayoutParams(-1, (act.resources.displayMetrics.heightPixels * 0.45f).toInt()))
        var shown: List<String> = all
        fun load(q0: String) {
            val q = q0.trim().lowercase()
            shown = all.filter { q.isEmpty() || it.lowercase().contains(q) }
            lv.adapter = ArrayAdapter(act, android.R.layout.simple_list_item_multiple_choice, shown)
            for ((i, v) in shown.withIndex()) lv.setItemChecked(i, v in sel)
        }
        lv.setOnItemClickListener { _, _, pos, _ ->
            val v = shown[pos]
            if (lv.isItemChecked(pos)) sel.add(v) else sel.remove(v)
        }
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                load(s?.toString() ?: "")
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        load("")
        AlertDialog.Builder(act).setTitle(title).setView(Dialogs.wrap(act, box))
            .setPositiveButton("确定") { _, _ ->
                set.clear()
                set.addAll(sel)
                done()
            }
            .setNeutralButton("清空") { _, _ ->
                set.clear()
                done()
            }
            .setNegativeButton("取消", null).show()
    }

    fun show(act: AppCompatActivity, cur: AdvFilter?, onApply: (AdvFilter?) -> Unit) {
        val f = AdvFilter()
        if (cur != null) {
            f.titleIn = cur.titleIn
            f.titleEx = cur.titleEx
            f.authorIn.addAll(cur.authorIn)
            f.cpIn.addAll(cur.cpIn)
            f.cpEx.addAll(cur.cpEx)
            f.tagIn.addAll(cur.tagIn)
            f.tagEx.addAll(cur.tagEx)
        }
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        fun sec(t: String) {
            val v = TextView(act)
            v.text = t
            v.textSize = 13f
            v.setTextColor(0xFF888888.toInt())
            v.setPadding(0, act.dp(14), 0, act.dp(4))
            col.addView(v)
        }
        sec("书名")
        val eIn = Dialogs.field(act, "包含的词(空格分隔,需全部包含)", f.titleIn)
        val eEx = Dialogs.field(act, "排除的词(空格分隔)", f.titleEx)
        col.addView(eIn)
        col.addView(eEx)
        fun pickRow(name: String, all: List<String>, inc: MutableSet<String>, exc: MutableSet<String>?) {
            sec(name)
            val line = LinearLayout(act)
            line.orientation = LinearLayout.HORIZONTAL
            fun mk(label: String, set: MutableSet<String>): TextView {
                val t = TextView(act)
                t.textSize = 14f
                t.setTextColor(0xFF1F7A6D.toInt())
                t.gravity = Gravity.CENTER_VERTICAL
                t.setPadding(0, act.dp(8), act.dp(16), act.dp(8))
                fun upd() {
                    t.text = label + (if (set.isEmpty()) "" else "(" + set.size + ")") + "  ›"
                }
                upd()
                t.setOnClickListener {
                    pickMulti(act, name + " · " + label, all, set) { upd() }
                }
                return t
            }
            line.addView(mk("选择", inc), LinearLayout.LayoutParams(0, -2, 1f))
            if (exc != null) line.addView(mk("排除", exc), LinearLayout.LayoutParams(0, -2, 1f))
            else line.addView(TextView(act), LinearLayout.LayoutParams(0, -2, 1f))
            col.addView(line)
        }
        val coll = java.text.Collator.getInstance(java.util.Locale.CHINA)
        pickRow("作者", Store.books.map { it.author }.filter { it.isNotBlank() }.distinct().sortedWith { a, b -> coll.compare(a, b) }, f.authorIn, null)
        pickRow("CP", Store.books.map { it.cp }.filter { it.isNotBlank() }.distinct().sortedWith { a, b -> coll.compare(a, b) }, f.cpIn, f.cpEx)
        pickRow("原作", Store.books.map { it.extra[BookInfo.WORK] ?: "" }.filter { it.isNotBlank() }.distinct().sortedWith { a, b -> coll.compare(a, b) }, f.workIn, f.workEx)
        pickRow("标签", Store.books.flatMap { it.tags }.distinct().sortedWith { a, b -> coll.compare(a, b) }, f.tagIn, f.tagEx)
        val sv = ScrollView(act)
        sv.addView(col)
        AlertDialog.Builder(act).setTitle("高级搜索").setView(Dialogs.wrap(act, sv))
            .setPositiveButton("应用") { _, _ ->
                f.titleIn = eIn.text.toString()
                f.titleEx = eEx.text.toString()
                onApply(if (f.isEmpty()) null else f)
            }
            .setNeutralButton("清除") { _, _ -> onApply(null) }
            .setNegativeButton("取消", null).show()
    }
}

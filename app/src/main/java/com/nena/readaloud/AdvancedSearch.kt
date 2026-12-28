package com.nena.readaloud

import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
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
    val tagIn = LinkedHashSet<String>()
    val tagEx = LinkedHashSet<String>()

    fun isEmpty(): Boolean = titleIn.isBlank() && titleEx.isBlank() && authorIn.isEmpty() && authorEx.isEmpty() &&
        cpIn.isEmpty() && cpEx.isEmpty() && tagIn.isEmpty() && tagEx.isEmpty()

    private fun words(s: String): List<String> = s.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }

    fun matches(b: Book): Boolean {
        val t = b.title.lowercase()
        if (!words(titleIn).all { t.contains(it) }) return false
        if (words(titleEx).any { t.contains(it) }) return false
        if (authorIn.isNotEmpty() && b.author !in authorIn) return false
        if (b.author in authorEx) return false
        if (cpIn.isNotEmpty() && b.cp !in cpIn) return false
        if (b.cp in cpEx) return false
        if (tagIn.isNotEmpty() && b.tags.none { it in tagIn }) return false
        if (b.tags.any { it in tagEx }) return false
        return true
    }
}

object AdvancedSearch {
    fun show(act: AppCompatActivity, cur: AdvFilter?, onApply: (AdvFilter?) -> Unit) {
        val f = AdvFilter()
        if (cur != null) {
            f.titleIn = cur.titleIn
            f.titleEx = cur.titleEx
            f.authorIn.addAll(cur.authorIn); f.authorEx.addAll(cur.authorEx)
            f.cpIn.addAll(cur.cpIn); f.cpEx.addAll(cur.cpEx)
            f.tagIn.addAll(cur.tagIn); f.tagEx.addAll(cur.tagEx)
        }
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        fun sec(t: String): TextView {
            val v = TextView(act)
            v.text = t
            v.textSize = 13f
            v.setTextColor(0xFF888888.toInt())
            v.setPadding(0, act.dp(14), 0, act.dp(4))
            col.addView(v)
            return v
        }
        sec("书名")
        val eIn = Dialogs.field(act, "包含的词(空格分隔,需全部包含)", f.titleIn)
        val eEx = Dialogs.field(act, "排除的词(空格分隔)", f.titleEx)
        col.addView(eIn)
        col.addView(eEx)
        val btns = ArrayList<() -> Unit>()
        fun pickRow(name: String, all: List<String>, inc: MutableSet<String>, exc: MutableSet<String>) {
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
                    if (all.isEmpty()) return@setOnClickListener
                    val checked = BooleanArray(all.size) { all[it] in set }
                    AlertDialog.Builder(act).setTitle(name + " · " + label)
                        .setMultiChoiceItems(all.toTypedArray(), checked) { _, i, c -> checked[i] = c }
                        .setPositiveButton("确定") { _, _ ->
                            set.clear()
                            for (i in all.indices) if (checked[i]) set.add(all[i])
                            upd()
                        }.setNegativeButton("取消", null).show()
                }
                return t
            }
            line.addView(mk("包含", inc), LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(mk("排除", exc), LinearLayout.LayoutParams(0, -2, 1f))
            col.addView(line)
        }
        val coll = java.text.Collator.getInstance(java.util.Locale.CHINA)
        pickRow("作者", Store.books.map { it.author }.filter { it.isNotBlank() }.distinct().sortedWith { a, b -> coll.compare(a, b) }, f.authorIn, f.authorEx)
        pickRow("CP", Store.books.map { it.cp }.filter { it.isNotBlank() }.distinct().sortedWith { a, b -> coll.compare(a, b) }, f.cpIn, f.cpEx)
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

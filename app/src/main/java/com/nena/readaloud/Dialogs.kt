package com.nena.readaloud

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog

object Dialogs {
    fun wrap(ctx: Context, v: View): View {
        val box = FrameLayout(ctx)
        box.setPadding(ctx.dp(24), ctx.dp(8), ctx.dp(24), 0)
        box.addView(v, FrameLayout.LayoutParams(-1, -2))
        return box
    }

    fun field(ctx: Context, hint: String, value: String = ""): EditText {
        val e = EditText(ctx)
        e.hint = hint
        e.setText(value)
        e.setSingleLine()
        e.setSelectAllOnFocus(true)
        return e
    }

    fun input(ctx: Context, title: String, init: String = "", hint: String = "", ok: (String) -> Unit) {
        val et = field(ctx, hint, init)
        AlertDialog.Builder(ctx).setTitle(title).setView(wrap(ctx, et))
            .setPositiveButton("确定") { _, _ -> ok(et.text.toString()) }
            .setNegativeButton("取消", null).show()
    }

    fun form(ctx: Context, title: String, hints: List<String>, values: List<String>, ok: (List<String>) -> Unit) {
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        val es = hints.indices.map { i -> field(ctx, hints[i], values.getOrElse(i) { "" }).also { col.addView(it) } }
        AlertDialog.Builder(ctx).setTitle(title).setView(wrap(ctx, col))
            .setPositiveButton("确定") { _, _ -> ok(es.map { it.text.toString() }) }
            .setNegativeButton("取消", null).show()
    }
}

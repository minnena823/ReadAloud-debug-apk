package com.nena.readaloud

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

object BookUi {
    fun progress(b: Book): String {
        if (b.chapter == 0 && b.para == 0) return "未读"
        if (b.chCount <= 0) return "已读"
        val pct = (b.chapter * 100 / b.chCount).coerceIn(1, 100)
        return "已读" + pct + "%"
    }

    fun words(n: Long): String = when {
        n < 0 -> ""
        n >= 10000 -> String.format(Locale.US, "%.1f万字", n / 10000.0)
        else -> "${n}字"
    }

    private fun panel(ctx: Context, grid: Boolean): android.graphics.drawable.GradientDrawable =
        Pal.round(Pal.card, ctx.dp(if (grid) 4 else 3).toFloat())

    fun styleCard(ctx: Context, card: View, grid: Boolean) {
        val g = Pal.round(Pal.bg, ctx.dp(if (grid) 8 else 4).toFloat())
        g.setStroke(ctx.dp(1), Pal.line)
        card.background = g
        card.clipToOutline = true
    }

    fun barTint(hasCover: Boolean, grid: Boolean): Int =
        if (grid && hasCover) 0xFFFFFFFF.toInt() else Pal.sub

    fun styleBar(star: ImageView, more: ImageView, hasCover: Boolean, grid: Boolean) {
        if (grid && hasCover) {
            star.setBackgroundResource(R.drawable.overlay_btn)
            more.setBackgroundResource(R.drawable.overlay_btn)
        } else {
            star.background = null
            more.background = null
        }
        // 网格视图:图标的可见左右边与上方文字的左右边对齐;有封面图时图标带圆底,两侧对称
        val card = star.parent as? FrameLayout ?: return
        val tile = card.findViewById<TextView>(R.id.tile)
        val d = card.resources.displayMetrics.density
        var left = 8 * d
        var right = 8 * d
        if (grid && !hasCover && tile != null && tile.visibility == View.VISIBLE) {
            left = 8 * d + tile.paddingLeft - 6.5f * d
            right = 8 * d + tile.paddingRight - 12.9f * d
        }
        (star.layoutParams as FrameLayout.LayoutParams).let {
            it.leftMargin = left.toInt()
            star.layoutParams = it
        }
        (more.layoutParams as FrameLayout.LayoutParams).let {
            it.rightMargin = right.toInt()
            more.layoutParams = it
        }
    }

    /**
     * 封面预览字:文字框宽度取整数个字宽,左右留白相等,所以框在卡片里居中、字从框左边排到右边。
     * 行数按真实行高量出来,放不下的整行省略,不会只露半行。卡片高度需要先设好。
     */
    private fun fitTile(ctx: Context, card: View, tile: TextView, inset: Int, title: String) {
        val em = tile.textSize
        // 卡片有固定尺寸时(书籍信息页)按实际尺寸排;书架格子宽度是自适应的,按三列推算
        val size = card.layoutParams ?: return run { tile.text = title }
        val cardW = if (size.width > 0) size.width else (ctx.resources.displayMetrics.widthPixels - ctx.dp(24)) / 3 - ctx.dp(16)
        val boxW = cardW - inset * 2
        val n = ((boxW - ctx.dp(14) - 2) / em).toInt().coerceAtLeast(1)
        val pad = ((boxW - n * em - 2) / 2f).toInt().coerceAtLeast(0)
        val top = ctx.dp(9)
        tile.setPadding(pad, top, pad, 0)
        tile.breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
        tile.hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        tile.maxLines = 30
        tile.text = title
        tile.measure(
            View.MeasureSpec.makeMeasureSpec(boxW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val l = tile.layout ?: return
        val room = size.height - inset * 2 - top - ctx.dp(31)
        var lines = 0
        while (lines < l.lineCount && l.getLineBottom(lines) <= room) lines++
        tile.maxLines = lines.coerceAtLeast(1)
    }

    fun bindBook(
        ctx: Context, card: View, tile: TextView, cover: ImageView, mosaic: LinearLayout, b: Book, grid: Boolean
    ) {
        mosaic.visibility = View.GONE
        styleCard(ctx, card, grid)
        val bmp = Covers.load(b)
        if (bmp != null) {
            cover.setImageBitmap(bmp)
            cover.visibility = View.VISIBLE
            tile.visibility = View.GONE
        } else {
            cover.visibility = View.GONE
            tile.visibility = View.VISIBLE
            val inset = ctx.dp(if (grid) 8 else 3)
            val lp = tile.layoutParams as FrameLayout.LayoutParams
            lp.setMargins(inset, inset, inset, inset)
            tile.layoutParams = lp
            tile.background = panel(ctx, grid)
            tile.typeface = android.graphics.Typeface.DEFAULT
            tile.gravity = Gravity.TOP or Gravity.START
            tile.setTextColor(if (Prefs.night) 0xFF9A9A9A.toInt() else 0xFF8A8A8A.toInt())
            tile.textSize = if (grid) 13f else 8f
            tile.ellipsize = android.text.TextUtils.TruncateAt.END
            tile.setLineSpacing(0f, 1.2f)
            tile.textAlignment = View.TEXT_ALIGNMENT_GRAVITY
            if (grid) {
                fitTile(ctx, card, tile, inset, b.title)
            } else {
                tile.maxLines = 3
                tile.setPadding(ctx.dp(3), ctx.dp(4), ctx.dp(3), ctx.dp(4))
                tile.text = b.title
            }
        }
    }

    fun bindFolder(
        ctx: Context, card: View, tile: TextView, cover: ImageView, mosaic: LinearLayout, f: Folder, grid: Boolean
    ) {
        bindMosaic(
            ctx, card, tile, cover, mosaic,
            Store.folderBooks(f.id).sortedByDescending { it.folderAt }.take(4), grid
        )
    }

    fun bindMosaic(
        ctx: Context, card: View, tile: TextView, cover: ImageView, mosaic: LinearLayout, books: List<Book>, grid: Boolean
    ) {
        styleCard(ctx, card, grid)
        tile.visibility = View.GONE
        cover.visibility = View.GONE
        mosaic.visibility = View.VISIBLE
        mosaic.removeAllViews()
        val pad = ctx.dp(if (grid) 6 else 2)
        mosaic.setPadding(pad, pad, pad, pad)
        val gap = ctx.dp(if (grid) 3 else 1)
        for (r in 0..1) {
            val row = LinearLayout(ctx)
            row.orientation = LinearLayout.HORIZONTAL
            mosaic.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
            for (c in 0..1) {
                val b = books.getOrNull(r * 2 + c)
                val cell = FrameLayout(ctx)
                cell.background = Pal.round(Pal.card, ctx.dp(3).toFloat())
                cell.clipToOutline = true
                val lp = LinearLayout.LayoutParams(0, -1, 1f)
                lp.setMargins(gap, gap, gap, gap)
                row.addView(cell, lp)
                if (b != null) {
                    val bmp = Covers.load(b)
                    if (bmp != null) {
                        val iv = ImageView(ctx)
                        iv.scaleType = ImageView.ScaleType.CENTER_CROP
                        iv.setImageBitmap(bmp)
                        cell.addView(iv, FrameLayout.LayoutParams(-1, -1))
                    } else {
                        val t = TextView(ctx)
                        t.text = b.title
                        t.textSize = if (grid) 7f else 4f
                        t.maxLines = 4
                        t.ellipsize = android.text.TextUtils.TruncateAt.END
                        t.setTextColor(0xFF8A8A8A.toInt())
                        t.gravity = Gravity.TOP or Gravity.START
                        t.setPadding(ctx.dp(3), ctx.dp(3), ctx.dp(2), ctx.dp(2))
                        cell.addView(t, FrameLayout.LayoutParams(-1, -1))
                    }
                }
            }
        }
    }

    fun setCheck(check: ImageView, editing: Boolean, on: Boolean) {
        if (!editing) {
            check.visibility = View.GONE
            return
        }
        check.visibility = View.VISIBLE
        check.setBackgroundResource(if (on) R.drawable.sel_on else R.drawable.sel_off)
        check.setImageResource(R.drawable.ic_check)
        check.setColorFilter(if (on) 0xFFFFFFFF.toInt() else 0x00FFFFFF)
    }
}

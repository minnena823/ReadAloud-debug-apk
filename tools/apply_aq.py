#!/usr/bin/env python3
import os, re

SRC = "app/src/main/java/com/nena/readaloud"
warn = []

def rd(name):
    p = os.path.join(SRC, name)
    if not os.path.exists(p):
        warn.append("找不到文件 " + name)
        return None, p
    return open(p, encoding="utf-8").read(), p

def lines_of(s):
    return [l.strip() for l in s.strip("\n").split("\n") if l.strip()]

def build(lines):
    return re.compile(r"[ \t]*" + r"[ \t]*\r?\n[ \t]*".join(re.escape(l) for l in lines))

def patch(name, old, new, label, marker=None, soft=False):
    txt, p = rd(name)
    if txt is None:
        return
    if marker and marker in txt:
        print("已应用:", name, label)
        return
    ol = lines_of(old)
    nl = lines_of(new)
    if nl and len(nl) >= len(ol) and build(nl).search(txt):
        print("已应用:", name, label)
        return
    m = build(ol).search(txt)
    if not m:
        if nl and not soft:
            warn.append(name + " : " + label)
        else:
            print("已应用:", name, label)
        return
    indent = re.match(r"[ \t]*", m.group(0)).group(0)
    rep = "\n".join(indent + l for l in nl) if nl else ""
    txt = txt[:m.start()] + rep + txt[m.end():]
    open(p, "w", encoding="utf-8").write(txt)
    print("已修改:", name, label)

def remove_all(name, line, label, after=""):
    txt, p = rd(name)
    if txt is None:
        return
    cut = txt.find(after) if after else 0
    if cut < 0:
        cut = 0
    pat = re.compile(r"[ \t]*" + re.escape(line) + r"[ \t]*\r?\n")
    tail, n = pat.subn("", txt[cut:])
    if n:
        open(p, "w", encoding="utf-8").write(txt[:cut] + tail)
        print("已修改:", name, label, "(删除 %d 处)" % n)
    else:
        print("已应用:", name, label)

def finish():
    if warn:
        print("==== 以下几处没有找到要修改的位置(不影响其余修改)====")
        for w in warn:
            print("  - " + w)
    print("完成")

# SettingsActivity:清除缓存搬到「关于」
patch("SettingsActivity.kt", """body.addView(row("清除缓存", "›") { SettingsHub.clearCache(this) })""", "", "设置页去掉清除缓存")

# SettingsUi:段首缩进 + 定时关闭同一排,朗读设置/语音库置底右下角
remove_all("SettingsUi.kt", "box.addView(sleepBlock(act))", "去掉底部单独的定时关闭", "fun show(")
patch("SettingsUi.kt", """r4.addView(label(act, "段首缩进"))""", """val lcol = LinearLayout(act)
lcol.gravity = Gravity.CENTER_VERTICAL
lcol.addView(label(act, "段首缩进"))
r4.addView(lcol, LinearLayout.LayoutParams(0, -2, 1f))""", "段首缩进放左半列")
patch("SettingsUi.kt", """r4.addView(sw, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = act.dp(10) })""",
      """lcol.addView(sw, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = act.dp(10) })""", "开关放左半列")
patch("SettingsUi.kt", """r4.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))""", """val slp = sleepBlock(act)
slp.orientation = LinearLayout.HORIZONTAL
slp.gravity = Gravity.CENTER_VERTICAL
slp.setPadding(0, 0, 0, 0)
(slp.getChildAt(0) as TextView).setPadding(0, 0, act.dp(10), 0)
r4.addView(slp, LinearLayout.LayoutParams(0, -2, 1f).also { it.leftMargin = act.dp(10) })""", "定时关闭放右半列")
patch("SettingsUi.kt", """r4.addView(b1)
r4.addView(b2)
box.addView(r4)""", """box.addView(r4)
val r5 = LinearLayout(act)
r5.orientation = LinearLayout.HORIZONTAL
r5.gravity = Gravity.END or Gravity.CENTER_VERTICAL
r5.setPadding(0, act.dp(14), 0, 0)
r5.addView(b1)
r5.addView(b2)
box.addView(r5)""", "朗读设置/语音库置底右下角")

# MainActivity:书架网格改成固定格子(一行/两行标题占同样高度)
patch("MainActivity.kt", """if (!inPanel && gridMode() && list.height > 0) {
val availH = list.height - list.paddingTop - list.paddingBottom
val chPx = ((availH - h.itemView.context.dp(104)) / 3).coerceIn(h.itemView.context.dp(90), h.itemView.context.dp(170))
val gl = h.card.layoutParams
gl.height = chPx
gl.width = (chPx * 0.72f).toInt()
h.card.layoutParams = gl
val il = h.itemView.layoutParams
if (il != null) {
il.height = ViewGroup.LayoutParams.WRAP_CONTENT
h.itemView.layoutParams = il
}
}""", "", "去掉上一版会裁掉封面右侧的写法")
patch("MainActivity.kt", """val chPx = ((availH - 178 * dpx) / 3f).coerceIn(100 * dpx, 150 * dpx).toInt()""", """val blk = 2f * (h.title.paint.fontSpacing + dpx) + h.sub.paint.fontSpacing + 32 * dpx
val chPx = ((availH - 2f * blk - 10 * dpx) / 3f).coerceIn(90 * dpx, 150 * dpx).toInt()""", "标题块高度按实际字体计算", soft=True)
patch("MainActivity.kt", """il.height = chPx + (84 * dpx).toInt()""", """il.height = chPx + blk.toInt()""", "格子高度", soft=True)
patch("MainActivity.kt", """h.card.layoutParams = clp""", """h.card.layoutParams = clp
if ((inPanel || gridMode()) && h.itemView.layoutParams != null) {
val il = h.itemView.layoutParams
if (!inPanel && list.height > 0) {
val dpx = h.itemView.resources.displayMetrics.density
val availH = list.height - list.paddingTop - list.paddingBottom
val blk = 2f * (h.title.paint.fontSpacing + dpx) + h.sub.paint.fontSpacing + 32 * dpx
val chPx = ((availH - 2f * blk - 10 * dpx) / 3f).coerceIn(90 * dpx, 150 * dpx).toInt()
val gl = h.card.layoutParams
gl.height = chPx
h.card.layoutParams = gl
il.height = chPx + blk.toInt()
} else {
il.height = ViewGroup.LayoutParams.WRAP_CONTENT
}
h.itemView.layoutParams = il
}""", "书架网格固定格子", marker="val blk = ")
finish()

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

def grid_block(new_block):
    txt, p = rd("MainActivity.kt")
    if txt is None:
        return
    if "val ovh = " in txt:
        print("已应用: MainActivity.kt 书架网格(按实测高度)")
        return
    start_marker = "if ((inPanel || gridMode()) && h.itemView.layoutParams != null) {"
    si = txt.find(start_marker)
    lines = [l for l in new_block.strip("\n").split("\n") if l.strip()]
    if si >= 0:
        ls = txt.rfind("\n", 0, si) + 1
        indent = txt[ls:si]
        depth = 0
        i = si + len(start_marker) - 1
        end = -1
        while i < len(txt):
            c = txt[i]
            if c == "{":
                depth += 1
            elif c == "}":
                depth -= 1
                if depth == 0:
                    end = i + 1
                    break
            i += 1
        if end < 0:
            warn.append("MainActivity.kt : 书架网格(找不到旧块结尾)")
            return
        if end < len(txt) and txt[end] == "\r":
            end += 1
        if end < len(txt) and txt[end] == "\n":
            end += 1
        rep = "\n".join(indent + l.strip() for l in lines) + "\n"
        txt = txt[:ls] + rep + txt[end:]
    else:
        a = txt.find("h.card.layoutParams = clp")
        if a < 0:
            warn.append("MainActivity.kt : 书架网格(找不到插入位置)")
            return
        eol = txt.find("\n", a)
        ls = txt.rfind("\n", 0, a) + 1
        m0 = re.match(r"[ \t]*", txt[ls:a])
        indent = m0.group(0) if m0 else ""
        rep = "\n".join(indent + l.strip() for l in lines) + "\n"
        txt = txt[:eol + 1] + rep + txt[eol + 1:]
    open(p, "w", encoding="utf-8").write(txt)
    print("已修改: MainActivity.kt 书架网格(按实测高度)")

grid_block("""if ((inPanel || gridMode()) && h.itemView.layoutParams != null) {
if (!inPanel) {
h.title.setLines(2)
h.itemView.post {
val il = h.itemView.layoutParams
val lh = list.height - list.paddingTop - list.paddingBottom
if (il != null && lh > 0 && list.width > 0) {
val dpx = h.itemView.resources.displayMetrics.density
val gl = h.card.layoutParams
gl.height = 0
h.card.layoutParams = gl
il.height = ViewGroup.LayoutParams.WRAP_CONTENT
h.itemView.measure(View.MeasureSpec.makeMeasureSpec(list.width / 3, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
val ovh = h.itemView.measuredHeight + (6 * dpx).toInt()
val chPx = ((lh - 2f * ovh - 10 * dpx) / 3f).coerceIn(90 * dpx, 150 * dpx).toInt()
gl.height = chPx
h.card.layoutParams = gl
il.height = chPx + ovh
h.itemView.layoutParams = il
}
}
} else {
val il = h.itemView.layoutParams
il.height = ViewGroup.LayoutParams.WRAP_CONTENT
h.itemView.layoutParams = il
}
}""")
patch("MainActivity.kt", """h.title.setLines(2)""", """h.title.setLines(2)
h.itemView.post {
val pb2 = (46 * h.itemView.resources.displayMetrics.density).toInt()
val hp2 = maxOf(h.tile.paddingLeft, h.tile.paddingRight)
h.tile.setPadding(hp2, h.tile.paddingTop, hp2, maxOf(h.tile.paddingBottom, pb2))
h.tile.gravity = android.view.Gravity.CENTER_HORIZONTAL or (h.tile.gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK)
h.tile.textAlignment = View.TEXT_ALIGNMENT_CENTER
h.title.textAlignment = View.TEXT_ALIGNMENT_CENTER
h.sub.textAlignment = View.TEXT_ALIGNMENT_CENTER
}""", "封面预览字避开底部图标并居中", marker="val pb2 = ")
finish()

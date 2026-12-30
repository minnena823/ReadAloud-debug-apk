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

def patch(name, old, new, label):
    txt, p = rd(name)
    if txt is None:
        return
    ol = lines_of(old)
    nl = lines_of(new)
    if nl and len(nl) >= len(ol) and build(nl).search(txt):
        print("已应用:", name, label)
        return
    m = build(ol).search(txt)
    if not m:
        if nl:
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

# 2. 定时关闭:朗读设置里全部删除,放到阅读页「设置」最底部
remove_all("SettingsUi.kt", "box.addView(sleepBlock(act))", "朗读设置里去掉定时关闭", "fun listen(")
patch("SettingsUi.kt", """present(dlg, box, false)""", """box.addView(sleepBlock(act))
present(dlg, box, false)""", "阅读设置最底部加定时关闭")

# 1. 排版:改成逐行填满的断行方式
patch("ReaderActivity.kt", """txt.breakStrategy = android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY""",
      """txt.breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE""", "断行策略改为逐行填满")

# 4. 内置 Edge 声音也可以移除;自动命名
patch("Voices.kt", """fun edgeModels(): List<VoiceModel> = EDGE.map {""",
      """fun edgeModels(): List<VoiceModel> = EDGE.filter { !EdgeHide.hidden(it[0]) }.map {""", "内置 Edge 可被移除")
patch("VoiceActivity.kt", """if (m.id.startsWith("online:edge:")) return row""", "", "内置 Edge 也显示移除")
patch("VoiceActivity.kt", """Voices.status.remove(m.id)
render()
}.setNegativeButton("取消", null).show()
}
l.setTextColor(Pal.sub)""", """Voices.status.remove(m.id)
if (m.id.startsWith("online:edge:")) EdgeHide.hide(this, m.id.removePrefix("online:edge:"))
render()
}.setNegativeButton("取消", null).show()
}
l.setTextColor(Pal.sub)""", "移除内置 Edge 时记录")
patch("VoiceActivity.kt", """edits[0].setText(vl[w].first)""", """edits[0].setText(vl[w].first)
name.setText("Edge " + vl[w].second.substringBefore("(").trim())""", "选声音后自动改名")
patch("VoiceActivity.kt", """o.put("name", name.text.toString().trim().ifEmpty { "在线音库" })""",
      """o.put("name", (if (kind == "edge" && name.text.toString().trim() == title + " " + langNames[k]) edgeName(k, edits[0].text.toString().trim()) else name.text.toString().trim()).ifEmpty { "在线音库" })""", "保存时自动命名")
patch("VoiceActivity.kt", """private fun edgeVoices(k: String): List<Pair<String, String>> = when (k) {""",
      """private fun edgeName(k: String, v: String): String {
val hit = edgeVoices(k).firstOrNull { it.first == v }
return "Edge " + (hit?.second?.substringBefore("(")?.trim() ?: v.substringAfterLast('-').removeSuffix("Neural"))
}
private fun edgeVoices(k: String): List<Pair<String, String>> = when (k) {""", "edgeName 函数")

# 5. 每本书单独保存朗读设置
patch("ReaderActivity.kt", """book = b
book.lastRead = System.currentTimeMillis()""", """book = b
SpeakCfg.enter(this, b.id)
book.lastRead = System.currentTimeMillis()""", "进入书时载入该书朗读设置")
patch("ReaderActivity.kt", """Tracker.readStop()
if (!this::book.isInitialized) return""", """Tracker.readStop()
SpeakCfg.commit(this)
if (!this::book.isInitialized) return""", "暂停时保存该书朗读设置")
patch("ReaderActivity.kt", """override fun onDestroy() {
if (svc?.listener === this) svc?.listener = null""", """override fun onDestroy() {
if (this::book.isInitialized) SpeakCfg.leave(this, book.id)
if (svc?.listener === this) svc?.listener = null""", "退出书时恢复默认设置")

# 6. 主页 9 本书完整显示
patch("MainActivity.kt", """h.card.layoutParams = clp""", """h.card.layoutParams = clp
if (!inPanel && gridMode() && list.height > 0) {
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
}""", "主页三行封面完整显示")
finish()

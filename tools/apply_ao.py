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

def patch(name, old, new, label, marker=None):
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

patch("Voices.kt", '''arrayOf("zh-CN-YunyangNeural", "Edge 云扬(男)", "zh"),
arrayOf("zh-CN-YunjianNeural", "Edge 云健(男)", "zh"),''', "", "中文默认只留晓晓/晓伊/云希")

patch("VoiceActivity.kt",
 '''voiceRow(m.name, if (m.type == "online") "在线音库" else "离线音库", Prefs.voice(k) == m.id, { preview(m, k, sid) }) { apply(k, m, sid) }''',
 '''withRemove(voiceRow(m.name, if (m.type == "online") "在线音库" else "离线音库", Prefs.voice(k) == m.id, { preview(m, k, sid) }) { apply(k, m, sid) }, m)''',
 "上方列表加移除(1)")
patch("VoiceActivity.kt",
 '''voiceRow(sp.name, m.name, Prefs.voice(k) == m.id && Prefs.sid(k) == sp.sid, { preview(m, k, sp.sid) }) {
apply(k, m, sp.sid)
}''',
 '''withRemove(voiceRow(sp.name, m.name, Prefs.voice(k) == m.id && Prefs.sid(k) == sp.sid, { preview(m, k, sp.sid) }) {
apply(k, m, sp.sid)
}, m)''',
 "上方列表加移除(2)")
patch("VoiceActivity.kt",
 '''} else {
r1.addView(link("删除") {''',
 '''} else if (m.type == "online" && !m.id.startsWith("online:edge:")) {
r1.addView(link("删除") {''',
 "音库管理只能删除在线音库")
patch("VoiceActivity.kt",
 '''box.addView(link("报错记录") { startActivity(Intent(this, SettingsActivity::class.java).putExtra("page", "errors")) })''', "",
 "报错记录移到关于")
patch("VoiceActivity.kt",
 '''val edits = fields.map { add(it.label, it.def) }''',
 '''val edits = fields.map { add(it.label, it.def) }
if (kind == "edge") {
val pickV = link("▾ 从列表选择声音") {
val vl = edgeVoices(k)
AlertDialog.Builder(this).setTitle("选择声音")
.setItems(vl.map { it.second }.toTypedArray()) { _, w -> edits[0].setText(vl[w].first) }
.show()
}
pickV.setPadding(0, dp(6), 0, dp(2))
box.addView(pickV)
}''', "Edge 声音下拉", marker="val pickV = link(")
patch("VoiceActivity.kt",
 '''private fun onlineForm(kind: String) {''',
 '''private fun withRemove(row: View, m: VoiceModel): View {
if (m.id.startsWith("online:edge:")) return row
val isOnline = m.type == "online"
val l = link("移除") {
val msg = if (isOnline) "移除在线音库「${m.name}」?音库管理里对应的项目也会一起删除。" else "移除离线音库「${m.name}」?已下载的文件会被删除,音库管理里这一项会变回「下载」。"
AlertDialog.Builder(this).setMessage(msg).setPositiveButton("移除") { _, _ ->
Voices.delete(this, m)
SpeakService.instance?.voiceChanged()
Voices.status.remove(m.id)
render()
}.setNegativeButton("取消", null).show()
}
l.setTextColor(Pal.sub)
(row as LinearLayout).addView(l)
return row
}
private fun edgeVoices(k: String): List<Pair<String, String>> = when (k) {
"ja" -> listOf("ja-JP-NanamiNeural" to "Nanami 七海(女)", "ja-JP-KeitaNeural" to "Keita 圭太(男)")
"en" -> listOf("en-US-AvaNeural" to "Ava(女)", "en-US-EmmaNeural" to "Emma(女)", "en-US-JennyNeural" to "Jenny(女)", "en-US-AriaNeural" to "Aria(女)", "en-GB-SoniaNeural" to "Sonia 英式(女)", "en-US-GuyNeural" to "Guy(男)", "en-US-BrianNeural" to "Brian(男)", "en-US-AndrewNeural" to "Andrew(男)", "en-US-ChristopherNeural" to "Christopher(男)", "en-GB-RyanNeural" to "Ryan 英式(男)")
else -> listOf("zh-CN-XiaoxiaoNeural" to "晓晓(女)", "zh-CN-XiaoyiNeural" to "晓伊(女)", "zh-CN-YunxiNeural" to "云希(男)", "zh-CN-YunyangNeural" to "云扬(男)", "zh-CN-YunjianNeural" to "云健(男)", "zh-CN-YunxiaNeural" to "云夏(男,少年)")
}
private fun onlineForm(kind: String) {''', "withRemove / edgeVoices 函数", marker="private fun withRemove(")
patch("VoiceActivity.kt", '''Voices.setPauseScale(this, pauseVals[w])''', '''Voices.setPauseScale(this, pauseVals[w])
PauseLess.set(this, false)''', "停顿对话框同步")

patch("VoicePick.kt", '''private val pauseVals = floatArrayOf(0f, 0.6f, 1.0f, 1.4f, 1.8f)''', '''private val pauseVals = floatArrayOf(0f, 0f, 0.6f, 1.0f, 1.4f, 1.8f)''', "停顿档位数值")
patch("VoicePick.kt", '''private val pauseNames = arrayOf("无额外", "较短", "标准", "较长", "很长")''', '''private val pauseNames = arrayOf("间隔少", "无额外", "较短", "标准", "较长", "很长")''', "停顿档位名称")
patch("VoicePick.kt",
 '''var best = 2
for (i in pauseVals.indices) if (Math.abs(pauseVals[i] - c) < Math.abs(pauseVals[best] - c)) best = i''',
 '''if (PauseLess.on()) return 0
var best = 3
for (i in 1 until pauseVals.size) if (Math.abs(pauseVals[i] - c) < Math.abs(pauseVals[best] - c)) best = i''',
 "停顿当前档位")
patch("VoicePick.kt", '''Voices.setPauseScale(ctx, pauseVals[i])''', '''Voices.setPauseScale(ctx, pauseVals[i])
PauseLess.set(ctx, i == 0)''', "停顿点选")

patch("SpeakService.kt",
 '''val pcm = FloatArray(lead + audio.size + pad)
System.arraycopy(audio, 0, pcm, lead, audio.size)''',
 '''val audioF = if (PauseLess.on()) PauseLess.trim(audio, sr) else audio
val pcm = FloatArray(lead + audioF.size + pad)
System.arraycopy(audioF, 0, pcm, lead, audioF.size)''',
 "间隔少")

patch("ReaderActivity.kt", '''EpubStyles.get(book, svc?.chapter ?: 0, pr)''', '''EpubStyles2.get(book, svc?.chapter ?: 0, pr)''', "样式匹配 v2")
patch("ReaderActivity.kt", '''checkGrid(pr)''', '''ReaderGrid.apply(txt, pr)''', "网格对齐 v2")
patch("ReaderActivity.kt", '''b.setSpan(RelativeSizeSpan(0.45f), gs, gs + 1,''', '''b.setSpan(RelativeSizeSpan(0.8f), gs, gs + 1,''', "段间距")

patch("Exporter.kt", '''EpubStyles.get(b, i, ps)''', '''EpubStyles2.get(b, i, ps)''', "导出样式 v2")
patch("Exporter.kt", '''.setTitle("导出《" + b.title + "》").setItems(items)''', '''.setTitle("导出格式").setItems(items)''', "导出弹窗标题")
patch("Exporter.kt", '''"导出长图(选一章)", "导出 EPUB", "导出 PDF", "导出 Word(docx)"''', '''"导出长图(章节单位)", "导出 EPUB", "导出 PDF", "导出 docx"''', "导出选项文字")

patch("ImportConvert.kt", '''val title = t.ifEmpty { base }''', '''val parts = t.split(" - ")
val title = (if (parts.size >= 3) parts[0] else t).trim().ifEmpty { base }''', "HTML 标题只取书名")

patch("MainActivity.kt",
 '''override fun onBindViewHolder(h: VH, position: Int) {
h.card.visibility = View.VISIBLE''',
 '''override fun onBindViewHolder(h: VH, position: Int) {
h.card.visibility = View.VISIBLE
val clp = h.card.layoutParams
if (h.card.tag !is IntArray) h.card.tag = intArrayOf(clp.width, clp.height)
(h.card.tag as IntArray).let { clp.width = it[0]; clp.height = it[1] }
h.card.layoutParams = clp''',
 "书签圆圈(1)")
patch("MainActivity.kt",
 '''h.card.visibility = View.GONE
val col = BM.colors[r.mark.color.coerceIn(0, BM.colors.size - 1)]
val dotText = android.text.SpannableString("● " + r.mark.note)
dotText.setSpan(android.text.style.ForegroundColorSpan(col), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
dotText.setSpan(android.text.style.RelativeSizeSpan(1.3f), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
h.title.text = dotText''',
 '''val col = BM.colors[r.mark.color.coerceIn(0, BM.colors.size - 1)]
val clp2 = h.card.layoutParams
clp2.width = ctx.dp(12)
clp2.height = ctx.dp(12)
h.card.layoutParams = clp2
h.card.visibility = View.VISIBLE
val dot = android.graphics.drawable.GradientDrawable()
dot.shape = android.graphics.drawable.GradientDrawable.OVAL
if (r.book?.type == "comic") {
dot.setColor(0xFFFFFFFF.toInt())
dot.setStroke(ctx.dp(2), 0xFF9A9A9A.toInt())
} else {
dot.setColor(col)
}
h.card.background = dot
h.title.text = r.mark.note''', "书签圆圈(2)")

finish()

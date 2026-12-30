package com.nena.readaloud

import android.net.Uri
import java.util.zip.ZipFile

object RichText {
    const val B_ON = '\uE000'
    const val B_OFF = '\uE001'
    const val I_ON = '\uE002'
    const val I_OFF = '\uE003'
    const val U_ON = '\uE004'
    const val U_OFF = '\uE005'
    const val S_ON = '\uE006'
    const val S_OFF = '\uE007'
    const val C_ON = '\uE008'
    const val C_OFF = '\uE009'
    const val CA_ON = '\uE00A'
    const val CA_OFF = '\uE00B'
    const val L_ON = '\uE00C'
    const val L_OFF = '\uE00D'
    const val H_BASE = '\uE010'
    const val H_OFF = '\uE01F'

    fun isMarker(c: Char): Boolean = c in '\uE000'..'\uE01F'
    fun strip(s: String): String = if (s.none { isMarker(it) }) s else s.filter { !isMarker(it) }

    class State {
        var b = 0
        var i = 0
        var u = 0
        var s = 0
        var c = 0
        var h = 0
        var ca = 0
        var lk = 0
        fun flags(): Int = (if (b > 0) 1 else 0) or (if (i > 0) 2 else 0) or (if (u > 0) 4 else 0) or
            (if (s > 0) 8 else 0) or (if (c > 0) 16 else 0) or (if (ca > 0) 32 else 0) or (if (lk > 0) 64 else 0) or (h shl 8)

        fun apply(m: Char) {
            when (m) {
                B_ON -> b++
                B_OFF -> if (b > 0) b--
                I_ON -> i++
                I_OFF -> if (i > 0) i--
                U_ON -> u++
                U_OFF -> if (u > 0) u--
                S_ON -> s++
                S_OFF -> if (s > 0) s--
                C_ON -> c++
                C_OFF -> if (c > 0) c--
                CA_ON -> ca++
                CA_OFF -> if (ca > 0) ca--
                L_ON -> lk++
                L_OFF -> if (lk > 0) lk--
                H_OFF -> h = 0
                else -> if (m in '\uE011'..'\uE016') h = m - H_BASE
            }
        }
    }

    fun parse(line: String, st: State): Pair<String, ArrayList<IntArray>> {
        val sb = StringBuilder()
        val spans = ArrayList<IntArray>()
        var start = 0
        var cur = st.flags()
        fun close() {
            if (cur != 0 && sb.length > start) spans.add(intArrayOf(start, sb.length, cur))
        }
        for (ch in line) {
            if (isMarker(ch)) {
                close()
                st.apply(ch)
                cur = st.flags()
                start = sb.length
            } else sb.append(ch)
        }
        close()
        return Pair(sb.toString(), spans)
    }

    private fun ws(c: Char) = c.isWhitespace() || c == '\u3000' || c == '\u00A0'

    fun trimPair(plain: String, spans: List<IntArray>): Pair<String, List<IntArray>>? {
        var a = 0
        var e = plain.length
        while (a < e && ws(plain[a])) a++
        while (e > a && ws(plain[e - 1])) e--
        if (a >= e) return null
        val out = ArrayList<IntArray>()
        for (sp in spans) {
            val s = maxOf(sp[0], a) - a
            val t = minOf(sp[1], e) - a
            if (t > s) out.add(intArrayOf(s, t, sp[2]))
        }
        return Pair(plain.substring(a, e), out)
    }

    fun wrap(text: String, f: Int): String {
        if (f == 0 || text.isEmpty()) return text
        val on = StringBuilder()
        val off = StringBuilder()
        if (f and 1 != 0) {
            on.append(B_ON)
            off.insert(0, B_OFF)
        }
        if (f and 2 != 0) {
            on.append(I_ON)
            off.insert(0, I_OFF)
        }
        if (f and 4 != 0) {
            on.append(U_ON)
            off.insert(0, U_OFF)
        }
        if (f and 8 != 0) {
            on.append(S_ON)
            off.insert(0, S_OFF)
        }
        if (f and 16 != 0) {
            on.append(C_ON)
            off.insert(0, C_OFF)
        }
        if (f and 32 != 0) {
            on.append(CA_ON)
            off.insert(0, CA_OFF)
        }
        if (f and 64 != 0) {
            on.append(L_ON)
            off.insert(0, L_OFF)
        }
        val lvl = (f shr 8) and 7
        if (lvl in 1..6) {
            on.append(H_BASE + lvl)
            off.insert(0, H_OFF)
        }
        return on.toString() + text + off.toString()
    }

    fun inject(text: String, spans: List<IntArray>): String {
        if (spans.isEmpty()) return text
        val sorted = spans.sortedBy { it[0] }
        val sb = StringBuilder()
        var pos = 0
        for (sp in sorted) {
            val s = sp[0].coerceIn(0, text.length)
            val e = sp[1].coerceIn(s, text.length)
            if (s < pos) continue
            sb.append(text, pos, s)
            sb.append(wrap(text.substring(s, e), sp[2]))
            pos = e
        }
        sb.append(text, pos, text.length)
        return sb.toString()
    }

    fun segments(marked: String): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        val st = State()
        val sb = StringBuilder()
        var cur = 0
        fun flush() {
            if (sb.isNotEmpty()) out.add(Pair(sb.toString(), cur))
            sb.setLength(0)
        }
        for (ch in marked) {
            if (isMarker(ch)) {
                flush()
                st.apply(ch)
                cur = st.flags()
            } else sb.append(ch)
        }
        flush()
        return out
    }

    private fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun toHtml(marked: String): String {
        val sb = StringBuilder()
        for ((t, f) in segments(marked)) {
            var s = esc(t)
            val lvl = (f shr 8) and 7
            if (lvl in 1..6) {
                val size = floatArrayOf(1f, 1.6f, 1.4f, 1.25f, 1.12f, 1.05f, 1f)[lvl]
                s = "<span style=\"font-weight:bold;font-size:" + size + "em\">" + s + "</span>"
            }
            if (f and 16 != 0) s = "<code>$s</code>"
            if (f and 8 != 0) s = "<s>$s</s>"
            if (f and 4 != 0 || f and 64 != 0) s = "<u>$s</u>"
            if (f and 2 != 0) s = "<i>$s</i>"
            if (f and 1 != 0) s = "<b>$s</b>"
            sb.append(s)
        }
        return sb.toString()
    }

    fun centered(marked: String): Boolean = marked.indexOf(CA_ON) >= 0

    fun toMd(marked: String): String {
        val sb = StringBuilder()
        for ((t, f) in segments(marked)) {
            var s = t
            if (s.isBlank()) {
                sb.append(s)
                continue
            }
            if (f and 16 != 0) s = "`$s`"
            if (f and 8 != 0) s = "~~$s~~"
            if (f and 4 != 0) s = "<u>$s</u>"
            if (f and 2 != 0) s = "*$s*"
            if (f and 1 != 0) s = "**$s**"
            sb.append(s)
        }
        return sb.toString()
    }

    // ---------- Markdown ----------
    fun mdLine(s0: String): String {
        var t = s0.trim()
        if (t.isEmpty()) return ""
        var quote = false
        if (t.startsWith(">")) {
            quote = true
            t = t.replace(Regex("^>+\\s?"), "")
        }
        val tbl = t.startsWith("|") && t.endsWith("|") && t.length > 2
        if (tbl) {
            if (t.matches(Regex("^\\|[\\s:|-]+\\|$"))) return ""
            t = t.trim('|').split('|').joinToString("  │  ") { it.trim() }
        }
        var lead = ""
        val task = Regex("^([-*+])\\s+\\[([ xX])]\\s+").find(t)
        if (task != null) {
            lead = if (task.groupValues[2] == " ") "☐ " else "☑ "
            t = t.substring(task.value.length)
        } else {
            val bl = Regex("^([-*+])\\s+").find(t)
            if (bl != null) {
                lead = "· "
                t = t.substring(bl.value.length)
            } else {
                val nl = Regex("^(\\d+)[.)]\\s+").find(t)
                if (nl != null) {
                    lead = nl.groupValues[1] + ". "
                    t = t.substring(nl.value.length)
                }
            }
        }
        val h = Regex("^(#{4,6})\\s+(.*)$").find(t)
        var lvl = 0
        if (h != null) {
            lvl = h.groupValues[1].length
            t = h.groupValues[2]
        }
        t = t.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
        t = Regex("\\[\\[([^\\]|]*)\\|([^\\]]*)]]").replace(t) { "$U_ON${it.groupValues[2]}$U_OFF" }
        t = Regex("\\[\\[([^\\]]*)]]").replace(t) { "$U_ON${it.groupValues[1]}$U_OFF" }
        t = Regex("\\[([^\\]]*)]\\([^)]*\\)").replace(t) { "$U_ON${it.groupValues[1]}$U_OFF" }
        t = Regex("`([^`]+)`").replace(t) { "$C_ON${it.groupValues[1]}$C_OFF" }
        t = Regex("(\\*\\*|__)(.+?)\\1").replace(t) { "$B_ON${it.groupValues[2]}$B_OFF" }
        t = Regex("~~(.+?)~~").replace(t) { "$S_ON${it.groupValues[1]}$S_OFF" }
        t = Regex("==(.+?)==").replace(t) { "$B_ON${it.groupValues[1]}$B_OFF" }
        t = Regex("(?<![*\\w])[*_]([^*_]+)[*_](?![*\\w])").replace(t) { "$I_ON${it.groupValues[1]}$I_OFF" }
        var out = lead + t
        if (lvl in 4..6) out = "${H_BASE + (lvl - 1)}$out$H_OFF"
        if (quote) out = "$I_ON▎ $out$I_OFF"
        return out.trim()
    }

    // ---------- HTML ----------
    private val VOID = setOf("br", "img", "hr", "meta", "link", "input", "wbr", "col", "area", "base")

    fun cssFlags(decl: String): Int {
        val d = decl.lowercase()
        var f = 0
        if (Regex("font-weight\\s*:\\s*(bold|bolder|[6-9]00)").containsMatchIn(d)) f = f or 1
        if (Regex("font-style\\s*:\\s*(italic|oblique)").containsMatchIn(d)) f = f or 2
        if (Regex("text-decoration[a-z-]*\\s*:[^;]*underline").containsMatchIn(d)) f = f or 4
        if (Regex("text-decoration[a-z-]*\\s*:[^;]*line-through").containsMatchIn(d)) f = f or 8
        if (Regex("font-family\\s*:[^;]*(monospace|courier|consolas)").containsMatchIn(d)) f = f or 16
        if (Regex("text-align\\s*:\\s*center").containsMatchIn(d)) f = f or 32
        val m = Regex("font-size\\s*:\\s*([0-9.]+)\\s*(em|%)").find(d)
        if (m != null) {
            var v = m.groupValues[1].toFloatOrNull() ?: 1f
            if (m.groupValues[2] == "%") v /= 100f
            val lvl = when {
                v >= 1.5f -> 1
                v >= 1.3f -> 2
                v >= 1.15f -> 3
                else -> 0
            }
            if (lvl > 0) f = f or (lvl shl 8)
        }
        return f
    }

    fun parseCss(css0: String): Map<String, Int> {
        val out = HashMap<String, Int>()
        val s = css0.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        var i = 0
        while (true) {
            val a = s.indexOf('{', i)
            if (a < 0) break
            val b = s.indexOf('}', a)
            if (b < 0) break
            val sel = s.substring(i, a)
            val decl = s.substring(a + 1, b)
            i = b + 1
            val f = cssFlags(decl)
            if (f == 0) continue
            for (part in sel.split(',')) {
                val last = part.trim().split(Regex("[\\s>+~]+")).lastOrNull() ?: continue
                if (last.isEmpty() || last.contains(':') || last.contains('[') || last.contains('#') || last.contains('*')) continue
                val bits = last.split('.')
                val tag = bits[0]
                val cls = bits.drop(1).filter { c -> c.isNotEmpty() && c.all { it.isLetterOrDigit() || it == '_' || it == '-' } }
                if (cls.isNotEmpty()) {
                    for (c in cls) out[c] = (out[c] ?: 0) or f
                } else if (tag.isNotEmpty() && tag.all { it.isLetterOrDigit() }) {
                    out["t:" + tag.lowercase()] = (out["t:" + tag.lowercase()] ?: 0) or f
                }
            }
        }
        return out
    }

    private fun tagFlags(name: String, attrs: String, classes: Map<String, Int>): Int {
        var f = when (name) {
            "b", "strong" -> 1
            "i", "em", "cite", "dfn", "var" -> 2
            "u", "ins" -> 4
            "s", "strike", "del" -> 8
            "code", "tt", "kbd", "samp", "pre" -> 16
            "h1", "h2", "h3" -> 1 or 32 or ((name[1] - '0') shl 8)
            "h4", "h5", "h6" -> 1 or ((name[1] - '0') shl 8)
            "a" -> if (attrs.contains("href")) 64 else 0
            else -> 0
        }
        f = f or (classes["t:" + name] ?: 0)
        if (attrs.isNotEmpty()) {
            Regex("style\\s*=\\s*\"([^\"]*)\"|style\\s*=\\s*'([^']*)'").find(attrs)?.let { f = f or cssFlags(it.groupValues[1] + it.groupValues[2]) }
            Regex("class\\s*=\\s*\"([^\"]*)\"|class\\s*=\\s*'([^']*)'").find(attrs)?.let {
                for (c in (it.groupValues[1] + it.groupValues[2]).split(' ')) f = f or (classes[c] ?: 0)
            }
        }
        return f
    }

    private fun offMarkers(f: Int): String {
        val sb = StringBuilder()
        val lvl = (f shr 8) and 7
        if (lvl in 1..6) sb.append(H_OFF)
        if (f and 16 != 0) sb.append(C_OFF)
        if (f and 32 != 0) sb.append(CA_OFF)
        if (f and 64 != 0) sb.append(L_OFF)
        if (f and 8 != 0) sb.append(S_OFF)
        if (f and 4 != 0) sb.append(U_OFF)
        if (f and 2 != 0) sb.append(I_OFF)
        if (f and 1 != 0) sb.append(B_OFF)
        return sb.toString()
    }

    private fun onMarkers(f: Int): String {
        val sb = StringBuilder()
        if (f and 1 != 0) sb.append(B_ON)
        if (f and 2 != 0) sb.append(I_ON)
        if (f and 4 != 0) sb.append(U_ON)
        if (f and 8 != 0) sb.append(S_ON)
        if (f and 16 != 0) sb.append(C_ON)
        if (f and 32 != 0) sb.append(CA_ON)
        if (f and 64 != 0) sb.append(L_ON)
        val lvl = (f shr 8) and 7
        if (lvl in 1..6) sb.append(H_BASE + lvl)
        return sb.toString()
    }

    private fun markTags(s: String, classes: Map<String, Int>): String {
        val stack = ArrayList<Pair<String, Int>>()
        return Regex("<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>").replace(s) { m ->
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2].lowercase()
            val attrs = m.groupValues[3]
            if (!closing) {
                if (name in VOID || attrs.trimEnd().endsWith("/")) m.value
                else {
                    val f = tagFlags(name, attrs, classes)
                    stack.add(Pair(name, f))
                    onMarkers(f) + m.value
                }
            } else {
                var idx = -1
                for (k in stack.indices.reversed()) if (stack[k].first == name) {
                    idx = k
                    break
                }
                if (idx < 0) m.value
                else {
                    val sb = StringBuilder()
                    for (k in stack.size - 1 downTo idx) sb.append(offMarkers(stack[k].second))
                    while (stack.size > idx) stack.removeAt(stack.size - 1)
                    sb.toString() + m.value
                }
            }
        }
    }

    fun htmlToRich(html: String, classes: Map<String, Int> = emptyMap()): Pair<List<String>, List<List<IntArray>>> {
        var s = html.replace(Regex("[\\r\\n\\t]+"), " ")
        s = Regex("(?is)<head\\b.*?</head>").replace(s, "")
        s = Regex("(?is)<(script|style)\\b.*?</\\1>").replace(s, "")
        s = Regex("(?is)<rt\\b[^>]*>.*?</rt>").replace(s, "")
        s = Regex("(?is)<rp\\b[^>]*>.*?</rp>").replace(s, "")
        s = markTags(s, classes)
        s = Regex("(?i)</(p|div|h[1-6]|li|tr|blockquote|section|article|dd|dt|figcaption)\\s*>|<br\\s*/?>").replace(s, "\n")
        s = Regex("(?s)<[^>]*>").replace(s, "")
        s = decodeEntities(s)
        val st = State()
        val plains = ArrayList<String>()
        val spans = ArrayList<List<IntArray>>()
        for (line in s.split('\n')) {
            val (p, sp) = parse(line, st)
            val t = trimPair(p, sp) ?: continue
            plains.add(t.first)
            spans.add(t.second)
        }
        return Pair(plains, spans)
    }

    fun htmlToMarked(html: String, classes: Map<String, Int> = emptyMap()): List<String> {
        val (p, sp) = htmlToRich(html, classes)
        return p.indices.map { inject(p[it], sp[it]) }
    }
}

object EpubStyles {
    private val cache = LinkedHashMap<String, List<List<IntArray>>?>()

    private fun norm(p: String): String {
        val out = ArrayList<String>()
        for (s in p.split('/')) {
            when (s) {
                "", "." -> {}
                ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
                else -> out.add(s)
            }
        }
        return out.joinToString("/")
    }

    private fun read(z: ZipFile, path: String): String? {
        val e = z.getEntry(path) ?: z.getEntry(Uri.decode(path)) ?: return null
        return z.getInputStream(e).use { TextDecode.decode(it.readBytes()) }
    }

    private fun attr(tag: String, name: String): String =
        Regex("\\b" + name + "\\s*=\\s*[\"']([^\"']*)[\"']").find(tag)?.groupValues?.get(1) ?: ""

    private fun spine(z: ZipFile): List<String> {
        val container = read(z, "META-INF/container.xml") ?: return emptyList()
        val opfPath = Regex("full-path\\s*=\\s*[\"']([^\"']+)[\"']").find(container)?.groupValues?.get(1) ?: return emptyList()
        val opf = read(z, opfPath) ?: return emptyList()
        val base = opfPath.substringBeforeLast('/', "")
        val hrefs = HashMap<String, String>()
        val types = HashMap<String, String>()
        val props = HashMap<String, String>()
        for (m in Regex("<(?:\\w+:)?item\\b[^>]*>").findAll(opf)) {
            val id = attr(m.value, "id")
            hrefs[id] = attr(m.value, "href")
            types[id] = attr(m.value, "media-type")
            props[id] = attr(m.value, "properties")
        }
        val out = ArrayList<String>()
        for (m in Regex("<(?:\\w+:)?itemref\\b[^>]*>").findAll(opf)) {
            val id = attr(m.value, "idref")
            val href = hrefs[id] ?: continue
            if (!(types[id] ?: "").contains("html")) continue
            if ((props[id] ?: "").split(' ').contains("nav")) continue
            val path = norm((if (base.isEmpty()) "" else "$base/") + Uri.decode(href.substringBefore('#')))
            if (z.getEntry(path) == null && z.getEntry(Uri.decode(path)) == null) continue
            out.add(path)
        }
        return out
    }

    private val docs = LinkedHashMap<String, Pair<List<String>, List<List<IntArray>>>>()

    private fun rich(z: ZipFile, path: String, key: String): Pair<List<String>, List<List<IntArray>>> {
        synchronized(docs) {
            docs[key + "|" + path]?.let { return it }
        }
        val html = read(z, path) ?: ""
        val classes = HashMap<String, Int>()
        for (m in Regex("(?is)<style\\b[^>]*>(.*?)</style>").findAll(html)) {
            try {
                classes.putAll(RichText.parseCss(m.groupValues[1]))
            } catch (e: Throwable) {
            }
        }
        val dir = path.substringBeforeLast('/', "")
        for (m in Regex("(?i)<link\\b[^>]*>").findAll(html)) {
            if (!attr(m.value, "rel").lowercase().contains("stylesheet")) continue
            val href = attr(m.value, "href")
            if (href.isEmpty()) continue
            val cp = norm((if (dir.isEmpty()) "" else "$dir/") + Uri.decode(href.substringBefore('#')))
            try {
                read(z, cp)?.let { classes.putAll(RichText.parseCss(it)) }
            } catch (e: Throwable) {
            }
        }
        val r = RichText.htmlToRich(html, classes)
        synchronized(docs) {
            if (docs.size > 16) docs.remove(docs.keys.first())
            docs[key + "|" + path] = r
        }
        return r
    }

    private fun hasStyle(l: List<List<IntArray>>) = l.any { it.isNotEmpty() }

    fun get(book: Book, ch: Int, paras: List<String>): List<List<IntArray>>? {
        if (book.type != "epub" || paras.isEmpty()) return null
        val key = book.id + "#" + ch + "#" + paras.size + "#" + paras[0].hashCode() + "#" + paras[paras.size - 1].hashCode()
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        var res: List<List<IntArray>>? = null
        var bestHits = 0
        var anyStyled = false
        try {
            ZipFile(Store.fileOf(book)).use { z ->
                val paths = spine(z)
                val order = ArrayList<Int>()
                if (ch in paths.indices) order.add(ch)
                for (d in 1..3) {
                    if (ch - d in paths.indices) order.add(ch - d)
                    if (ch + d in paths.indices) order.add(ch + d)
                }
                val need = maxOf(1, (paras.size * 6 + 9) / 10)
                for (i in order) {
                    val (plain, spans) = rich(z, paths[i], book.id)
                    if (plain.isEmpty()) continue
                    if (hasStyle(spans)) anyStyled = true
                    if (!hasStyle(spans)) {
                        if (plain == paras) {
                            res = spans
                            break
                        }
                        continue
                    }
                    val (al, hits) = if (plain == paras) Pair(spans, paras.size) else align(paras, plain, spans)
                    if (hits > bestHits) {
                        bestHits = hits
                        res = al
                    }
                    if (hits >= need) break
                }
            }
        } catch (e: Throwable) {
            res = null
            diagErr(book, e)
        }
        if (res == null && anyStyled) diag(book, ch, paras)
        synchronized(cache) {
            if (cache.size > 12) cache.remove(cache.keys.first())
            cache[key] = res
        }
        return res
    }

    private val reported = HashSet<String>()

    private fun diagErr(book: Book, e: Throwable) {
        try {
            synchronized(reported) {
                if (!reported.add("err" + book.id)) return
            }
            Voices.appCtx?.let { Voices.recordError(it, "文字样式解析出错", "书:" + book.title + "\n" + e.javaClass.simpleName + ":" + (e.message ?: "")) }
        } catch (x: Throwable) {
        }
    }

    private fun diag(book: Book, ch: Int, paras: List<String>) {
        try {
            synchronized(reported) {
                if (!reported.add(book.id)) return
            }
            Voices.appCtx?.let {
                Voices.recordError(it, "文字样式没有匹配上", "书:" + book.title + " 章:" + ch + "\n段落数 " + paras.size + "\n首段:" + paras[0].take(40))
            }
        } catch (e: Throwable) {
        }
    }

    private fun nonWs(s: String): List<Int> {
        val out = ArrayList<Int>()
        for (i in s.indices) if (!s[i].isWhitespace() && s[i] != '\u3000' && s[i] != '\u00A0') out.add(i)
        return out
    }

    private fun align(paras: List<String>, plain: List<String>, spans: List<List<IntArray>>): Pair<List<List<IntArray>>, Int> {
        val out = ArrayList<List<IntArray>>()
        var ptr = 0
        var hit = 0
        for (q in paras) {
            val qn = nonWs(q)
            val qs = String(CharArray(qn.size) { q[qn[it]] })
            var found = -1
            var j = ptr
            while (j < plain.size && j < ptr + 8) {
                val pn = nonWs(plain[j])
                if (pn.size == qn.size && String(CharArray(pn.size) { plain[j][pn[it]] }) == qs) {
                    found = j
                    break
                }
                j++
            }
            if (found < 0) {
                out.add(emptyList())
                continue
            }
            val pn = nonWs(plain[found])
            val map = HashMap<Int, Int>()
            for (t in pn.indices) map[pn[t]] = qn[t]
            val res = ArrayList<IntArray>()
            for (sp in spans[found]) {
                var s = sp[0]
                while (s < sp[1] && !map.containsKey(s)) s++
                var e = sp[1] - 1
                while (e >= s && !map.containsKey(e)) e--
                if (e >= s) res.add(intArrayOf(map[s]!!, map[e]!! + 1, sp[2]))
            }
            out.add(res)
            ptr = found + 1
            hit++
        }
        return Pair(out, hit)
    }
}

package com.nena.readaloud

import android.net.Uri
import java.util.zip.ZipFile

object EpubStyles2 {
    private val cache = LinkedHashMap<String, List<List<IntArray>>?>()
    private val docs = LinkedHashMap<String, Pair<List<String>, List<List<IntArray>>>>()
    private val reported = HashSet<String>()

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
            if (docs.size > 24) docs.remove(docs.keys.first())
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
        var sample = ""
        try {
            ZipFile(Store.fileOf(book)).use { z ->
                val paths = spine(z)
                val near = ArrayList<Int>()
                if (ch in paths.indices) near.add(ch)
                for (d in 1..3) {
                    if (ch - d in paths.indices) near.add(ch - d)
                    if (ch + d in paths.indices) near.add(ch + d)
                }
                val need = maxOf(1, (paras.size * 6 + 9) / 10)
                fun tryIdx(i: Int): Boolean {
                    val (plain, spans) = rich(z, paths[i], book.id)
                    if (plain.isEmpty()) return false
                    if (i == ch && sample.isEmpty()) sample = plain.take(2).joinToString(" | ") { it.take(30) }
                    val styled = hasStyle(spans)
                    if (styled) anyStyled = true
                    if (plain == paras) {
                        res = spans
                        bestHits = paras.size
                        return true
                    }
                    if (!styled) return false
                    val (al, hits) = align(paras, plain, spans)
                    if (hits > bestHits) {
                        bestHits = hits
                        res = al
                    }
                    return hits >= need
                }
                var done = false
                for (i in near) {
                    if (tryIdx(i)) {
                        done = true
                        break
                    }
                }
                if (!done && anyStyled && bestHits == 0) {
                    for (i in paths.indices) {
                        if (i in near) continue
                        if (tryIdx(i)) break
                    }
                }
            }
        } catch (e: Throwable) {
            res = null
            note(book, "err", "文字样式解析出错", "书:" + book.title + "\n" + e.javaClass.simpleName + ":" + (e.message ?: ""))
        }
        if (res == null && anyStyled) {
            note(book, "miss", "文字样式没有匹配上", "书:" + book.title + " 章:" + ch + "\n阅读段落数 " + paras.size + "\n阅读首段:" + paras[0].take(40) + "\n文件里这一章开头:" + sample)
        }
        synchronized(cache) {
            if (cache.size > 12) cache.remove(cache.keys.first())
            cache[key] = res
        }
        return res
    }

    private fun note(book: Book, kind: String, title: String, detail: String) {
        try {
            synchronized(reported) {
                if (!reported.add(kind + book.id)) return
            }
            Voices.appCtx?.let { Voices.recordError(it, title, detail) }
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

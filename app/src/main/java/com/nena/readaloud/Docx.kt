package com.nena.readaloud

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object DocxReader {
    private fun unesc(s: String): String = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    private fun entry(z: ZipFile, name: String): String? {
        val e = z.getEntry(name) ?: return null
        return z.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) }
    }

    fun read(f: File, base: String): RawBook {
        ZipFile(f).use { z ->
            val doc = entry(z, "word/document.xml") ?: throw IllegalStateException("不是有效的 Word 文档(.docx)")
            val styles = HashMap<String, String>()
            entry(z, "word/styles.xml")?.let { st ->
                for (m in Regex("<w:style\\b[^>]*w:styleId=\"([^\"]+)\"[^>]*>(.*?)</w:style>", RegexOption.DOT_MATCHES_ALL).findAll(st)) {
                    val nm = Regex("<w:name w:val=\"([^\"]+)\"").find(m.groupValues[2])?.groupValues?.get(1) ?: continue
                    styles[m.groupValues[1]] = nm.lowercase()
                }
            }
            var title = base
            var author = ""
            entry(z, "docProps/core.xml")?.let { c ->
                Regex("<dc:title>(.*?)</dc:title>", RegexOption.DOT_MATCHES_ALL).find(c)?.groupValues?.get(1)?.trim()?.let { if (it.isNotEmpty()) title = unesc(it) }
                Regex("<dc:creator>(.*?)</dc:creator>", RegexOption.DOT_MATCHES_ALL).find(c)?.groupValues?.get(1)?.trim()?.let { author = unesc(it) }
            }
            val chapters = ArrayList<Pair<String, List<String>>>()
            var curTitle = title
            var cur = ArrayList<String>()
            var hasHeading = false
            fun flush() {
                if (cur.isNotEmpty()) chapters.add(Pair(curTitle, cur))
                cur = ArrayList()
            }
            for (pm in Regex("<w:p[ >].*?</w:p>", RegexOption.DOT_MATCHES_ALL).findAll(doc)) {
                val p = pm.value
                val sb = StringBuilder()
                val runs = Regex("<w:r[ >].*?</w:r>", RegexOption.DOT_MATCHES_ALL).findAll(p).toList()
                for (r in runs) {
                    val rv = r.value
                    val rpr = Regex("<w:rPr>.*?</w:rPr>", RegexOption.DOT_MATCHES_ALL).find(rv)?.value ?: ""
                    fun on(tag: String): Boolean {
                        val m = Regex("<w:" + tag + "(?: [^>]*)?/?>").find(rpr) ?: return false
                        return !Regex("w:val=\"(0|false|none)\"").containsMatchIn(m.value)
                    }
                    var fl = 0
                    if (on("b")) fl = fl or 1
                    if (on("i")) fl = fl or 2
                    if (on("u")) fl = fl or 4
                    if (on("strike") || on("dstrike")) fl = fl or 8
                    val rs = StringBuilder()
                    for (t in Regex("<w:t(?: [^>]*)?>(.*?)</w:t>|<w:tab/>|<w:br/>", RegexOption.DOT_MATCHES_ALL).findAll(rv)) {
                        val v = t.value
                        if (v.startsWith("<w:tab")) rs.append("  ") else if (v.startsWith("<w:br")) rs.append(' ') else rs.append(unesc(t.groupValues[1]))
                    }
                    sb.append(RichText.wrap(rs.toString(), fl))
                }
                val marked = sb.toString().trim()
                val text = RichText.strip(marked).trim()
                if (text.isEmpty()) continue
                val sid = Regex("<w:pStyle w:val=\"([^\"]+)\"").find(p)?.groupValues?.get(1) ?: ""
                val name = (styles[sid] ?: sid).lowercase()
                val lvl = Regex("heading\\s*(\\d)|标题\\s*(\\d)").find(name)
                val isHead = name == "title" || name.contains("标题") && lvl == null || (lvl != null && (lvl.groupValues[1].ifEmpty { lvl.groupValues[2] }.toIntOrNull() ?: 9) <= 2)
                if (isHead && text.length <= 60) {
                    flush()
                    curTitle = text
                    hasHeading = true
                } else cur.add(marked)
            }
            flush()
            if (!hasHeading && chapters.size == 1) {
                val all = chapters[0].second
                chapters.clear()
                var i = 0
                var n = 1
                while (i < all.size) {
                    chapters.add(Pair("第 $n 部分", all.subList(i, minOf(i + 40, all.size)).toList()))
                    i += 40
                    n++
                }
            }
            return RawBook(title, author, chapters, null)
        }
    }
}

object DocxWriter {
    private fun esc(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            if (c.code < 32 && c != '\t') continue
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun para(text: String, style: String?, extra: String = "", body: Boolean = false): String {
        val ppr = StringBuilder("<w:pPr>")
        if (style != null) ppr.append("<w:pStyle w:val=\"").append(style).append("\"/>")
        ppr.append(extra)
        if (body) ppr.append("<w:ind w:firstLineChars=\"200\" w:firstLine=\"480\"/>")
        ppr.append("</w:pPr>")
        val runs = StringBuilder()
        for ((t, f) in RichText.segments(text)) {
            val rpr = StringBuilder()
            if (f and 1 != 0) rpr.append("<w:b/>")
            if (f and 2 != 0) rpr.append("<w:i/>")
            if (f and 4 != 0) rpr.append("<w:u w:val=\"single\"/>")
            if (f and 8 != 0) rpr.append("<w:strike/>")
            if (f and 16 != 0) rpr.append("<w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\" w:eastAsia=\"等线\"/><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"EEEEEE\"/>")
            val lvl = (f shr 8) and 7
            if (lvl in 1..6) {
                rpr.append("<w:b/><w:sz w:val=\"" + intArrayOf(24, 34, 30, 27, 25, 24, 24)[lvl] + "\"/>")
            }
            runs.append("<w:r>")
            if (rpr.isNotEmpty()) runs.append("<w:rPr>").append(rpr).append("</w:rPr>")
            runs.append("<w:t xml:space=\"preserve\">").append(esc(t)).append("</w:t></w:r>")
        }
        return "<w:p>" + ppr + runs + "</w:p>"
    }

    fun build(b: RawBook): ByteArray {
        val bo = ByteArrayOutputStream()
        val z = ZipOutputStream(bo)
        fun add(name: String, data: String) {
            z.putNextEntry(ZipEntry(name))
            z.write(data.toByteArray(Charsets.UTF_8))
            z.closeEntry()
        }
        add("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/><Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/><Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/></Types>")
        add("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/><Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/></Relationships>")
        add("word/_rels/document.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>")
        add("docProps/core.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>" + esc(b.title) + "</dc:title><dc:creator>" + esc(b.author) + "</dc:creator></cp:coreProperties>")
        add("word/styles.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:eastAsia=\"宋体\"/><w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/><w:lang w:val=\"en-US\" w:eastAsia=\"zh-CN\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"80\" w:line=\"360\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style><w:style w:type=\"paragraph\" w:styleId=\"Title\"><w:name w:val=\"Title\"/><w:basedOn w:val=\"Normal\"/><w:pPr><w:jc w:val=\"center\"/><w:spacing w:before=\"2400\" w:after=\"240\"/></w:pPr><w:rPr><w:b/><w:sz w:val=\"52\"/></w:rPr></w:style><w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"240\"/><w:outlineLvl w:val=\"0\"/></w:pPr><w:rPr><w:b/><w:sz w:val=\"34\"/></w:rPr></w:style></w:styles>")
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>")
        sb.append(para(b.title, "Title"))
        if (b.author.isNotEmpty()) sb.append(para(b.author, null, "<w:jc w:val=\"center\"/>"))
        for (c in b.chapters) {
            sb.append(para(c.first, "Heading1", "<w:pageBreakBefore/>"))
            for (t in c.second) sb.append(para(t, null, "", true))
        }
        sb.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1800\" w:bottom=\"1440\" w:left=\"1800\" w:header=\"851\" w:footer=\"992\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>")
        add("word/document.xml", sb.toString())
        z.close()
        return bo.toByteArray()
    }
}

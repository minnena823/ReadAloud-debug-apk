package com.nena.readaloud

object Sent {
    private const val ENDERS = "。！？!?…；;"
    private const val TAIL = "。！？!?…；;.”’」』）)\"'】》"
    private const val SOFT = "，,、：:"

    private fun nextNotLower(s: String, from: Int): Boolean {
        var i = from
        while (i < s.length && s[i].isWhitespace()) i++
        return i >= s.length || !s[i].isLowerCase()
    }

    fun ranges(s: String): List<IntRange> {
        val n = s.length
        val raw = ArrayList<IntRange>()
        var start = 0
        var i = 0
        while (i < n) {
            val c = s[i]
            var cut = false
            if (ENDERS.indexOf(c) >= 0) cut = true
            else if (c == '.') cut = i + 1 >= n || (s[i + 1].isWhitespace() && nextNotLower(s, i + 1))
            else if (i - start >= 120 && SOFT.indexOf(c) >= 0) cut = true
            if (cut) {
                var j = i + 1
                while (j < n && TAIL.indexOf(s[j]) >= 0) j++
                raw.add(start until j)
                start = j
                i = j
            } else {
                i++
            }
        }
        if (start < n) raw.add(start until n)
        val out = ArrayList<IntRange>()
        for (r in raw) {
            val t = s.substring(r.first, r.last + 1)
            if (out.isNotEmpty() && !t.any { it.isLetterOrDigit() }) {
                val p = out.removeAt(out.size - 1)
                out.add(p.first..r.last)
            } else {
                out.add(r)
            }
        }
        if (out.isEmpty()) out.add(0 until n)
        return out
    }

    fun text(s: String, r: IntRange): String =
        if (r.isEmpty()) "" else s.substring(r.first, r.last + 1)

    fun speakable(t: String): Boolean = t.any { it.isLetterOrDigit() }

    fun indexAt(s: String, offset: Int): Int {
        val rs = ranges(s)
        for ((i, r) in rs.withIndex()) if (offset <= r.last) return i
        return rs.size - 1
    }
}

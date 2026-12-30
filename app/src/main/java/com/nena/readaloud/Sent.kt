package com.nena.readaloud

object Sent {
    @Volatile
    @JvmField
    var minLen = 5

    @Volatile
    @JvmField
    var weakCut = true

    private const val STRONG = "。！？!?…‼⁇."
    private const val WEAK = "，,、；;：:"
    private const val CLOSE = "」』”’）)】》〉\"'"
    private const val OPEN = "「『“‘（(【《〈"

    private fun cuts(s: String): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i]
            if (STRONG.indexOf(c) >= 0 || (weakCut && WEAK.indexOf(c) >= 0)) {
                var j = i + 1
                while (j < n && (STRONG.indexOf(s[j]) >= 0 || WEAK.indexOf(s[j]) >= 0 || CLOSE.indexOf(s[j]) >= 0)) j++
                if (c == '.' && j < n && !s[j].isWhitespace()) {
                    i++
                    continue
                }
                out.add(j)
                i = j
            } else if (CLOSE.indexOf(c) >= 0 && i + 1 < n && OPEN.indexOf(s[i + 1]) >= 0) {
                out.add(i + 1)
                i += 1
            } else {
                i++
            }
        }
        return out
    }

    private fun lastMeaningful(piece: String): Char {
        var k = piece.length - 1
        while (k >= 0 && (piece[k].isWhitespace() || CLOSE.indexOf(piece[k]) >= 0)) k--
        return if (k >= 0) piece[k] else ' '
    }

    private fun weight(s: String, a: Int, b: Int): Int {
        var n = 0
        for (i in a until b) if (!s[i].isWhitespace()) n++
        return n
    }

    fun ranges(s: String): List<IntRange> {
        val ends = ArrayList<Int>()
        for (c in cuts(s)) if (c > 0 && c < s.length) ends.add(c)
        ends.add(s.length)
        val pieces = ArrayList<IntArray>()
        var start = 0
        for (e in ends) {
            if (e > start) pieces.add(intArrayOf(start, e))
            start = e
        }
        var i = 0
        while (i < pieces.size) {
            val p = pieces[i]
            val last = lastMeaningful(s.substring(p[0], p[1]))
            val strong = STRONG.indexOf(last) >= 0
            if (!strong && weight(s, p[0], p[1]) < minLen && i + 1 < pieces.size) {
                pieces[i + 1][0] = p[0]
                pieces.removeAt(i)
                continue
            }
            i++
        }
        if (pieces.size >= 2) {
            val lp = pieces[pieces.size - 1]
            if (weight(s, lp[0], lp[1]) < 3) {
                pieces[pieces.size - 2][1] = lp[1]
                pieces.removeAt(pieces.size - 1)
            }
        }
        val res = ArrayList<IntRange>()
        for (p in pieces) {
            var a = p[0]
            var b = p[1]
            while (a < b && s[a].isWhitespace()) a++
            while (b > a && s[b - 1].isWhitespace()) b--
            if (b > a) res.add(a until b)
        }
        if (res.isEmpty()) res.add(0 until s.length)
        return res
    }

    fun text(s: String, r: IntRange): String {
        if (r.isEmpty()) return ""
        val a = r.first.coerceIn(0, s.length)
        val b = (r.last + 1).coerceIn(a, s.length)
        return s.substring(a, b)
    }

    fun indexAt(s: String, offset: Int): Int {
        val rs = ranges(s)
        var idx = 0
        for ((i, r) in rs.withIndex()) {
            if (offset >= r.first) idx = i
            if (offset <= r.last) return i
        }
        return idx
    }

    fun softEnd(t: String): String {
        var k = t.length - 1
        while (k >= 0 && (t[k].isWhitespace() || CLOSE.indexOf(t[k]) >= 0)) k--
        if (k < 0) return t
        return if (WEAK.indexOf(t[k]) >= 0) t.substring(0, k) + "。" + t.substring(k + 1) else t
    }

    fun speakable(t: String): Boolean = t.any { it.isLetterOrDigit() }

    fun pauseMs(piece: String, endOfPara: Boolean): Int {
        val c = lastMeaningful(piece)
        var ms = when {
            c == '…' -> 640
            c == '！' || c == '？' || c == '!' || c == '?' || c == '‼' || c == '⁇' -> 600
            c == '。' || c == '.' -> 560
            c == '；' || c == ';' -> 420
            c == '：' || c == ':' -> 380
            c == '，' || c == ',' -> 340
            c == '、' -> 260
            else -> 300
        }
        if (endOfPara) ms += 360
        return ms
    }
}

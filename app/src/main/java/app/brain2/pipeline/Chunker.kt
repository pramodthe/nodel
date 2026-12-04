package app.brain2.pipeline

/** Paragraph chunking within the on-device token budget (design.md §6.3: chunk ≤ 2,500 tokens ≈ chars/4). */
object Chunker {
    data class Piece(val idx: Int, val text: String, val start: Int, val end: Int)

    fun chunk(text: String, maxChars: Int = 6_000): List<Piece> {
        // Paragraph ranges, split on blank lines.
        val paras = mutableListOf<IntRange>(); var from = 0
        Regex("\\n\\s*\\n").findAll(text).forEach { m -> if (m.range.first > from) paras += from until m.range.first; from = m.range.last + 1 }
        if (from < text.length) paras += from until text.length
        paras.removeAll { text.substring(it.first, it.last + 1).isBlank() }
        if (paras.isEmpty()) return emptyList()
        val out = mutableListOf<Piece>()
        var s = paras.first().first; var e = paras.first().last + 1
        for (r in paras.drop(1)) {
            if (r.last + 1 - s > maxChars) { out += Piece(out.size, text.substring(s, e), s, e); s = r.first }
            e = r.last + 1
        }
        out += Piece(out.size, text.substring(s, e), s, e)
        // A single giant paragraph is hard-split on sentence-ish boundaries.
        return out.flatMap { p -> if (p.text.length <= maxChars) listOf(p) else hardSplit(p, maxChars) }
            .mapIndexed { i, p -> p.copy(idx = i) }
    }

    private fun hardSplit(p: Piece, maxChars: Int): List<Piece> {
        val out = mutableListOf<Piece>(); var s = 0
        while (s < p.text.length) {
            var e = minOf(p.text.length, s + maxChars)
            if (e < p.text.length) p.text.lastIndexOf(". ", e).takeIf { it > s + maxChars / 2 }?.let { e = it + 1 }
            out += Piece(0, p.text.substring(s, e), p.start + s, p.start + e); s = e
        }
        return out
    }
}

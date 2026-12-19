package app.treelune.tools.study

import org.json.JSONArray
import org.json.JSONObject

/**
 * A text with holes as it is written on screen: the text whole, and the passages of it that are
 * hidden. Stored as segments, some of them holes (StudyQuestions.SEGMENTS); pure.
 *
 * @property holes The passages hidden, in order, none touching another's letters
 */
data class StudyHoles(val text: String, val holes: List<Hole>) {

    /** The passage from [start] to [end] (excluded), hidden: its id, none until it is saved, and the other answers accepted. */
    data class Hole(val start: Int, val end: Int, val id: String?, val accepted: List<String>)

    fun answer(hole: Hole): String = text.substring(hole.start, hole.end)

    /** This text with the passage from [from] to [to] hidden, the spaces at its ends left out; itself when there is nothing to hide there, or when it meets a hole. */
    fun hidden(from: Int, to: Int): StudyHoles {
        var start = minOf(from, to).coerceIn(0, text.length)
        var end = maxOf(from, to).coerceIn(0, text.length)
        while (start < end && text[start].isWhitespace()) start++
        while (end > start && text[end - 1].isWhitespace()) end--
        if (start == end || holes.any { it.start < end && start < it.end }) return this
        return copy(holes = (holes + Hole(start, end, null, emptyList())).sortedBy { it.start })
    }

    /** The word at [at], where the cursor stands: what « Hide » hides when nothing is selected. */
    fun wordAt(at: Int): IntRange? {
        fun letter(i: Int) = i in text.indices && (text[i].isLetterOrDigit() || text[i] == '-')
        var start = at.coerceIn(0, text.length)
        var end = start
        while (letter(start - 1)) start--
        while (letter(end)) end++
        return if (start == end) null else start until end
    }

    fun shown(hole: Hole): StudyHoles = copy(holes = holes - hole)

    /**
     * Its text become [next], as a hand types it: what stands before and after the change stays,
     * the holes after it following. A hole changed inside keeps its place, its answer the new
     * letters; one emptied, or crossed by the change, is a hole no more.
     */
    fun typed(next: String): StudyHoles {
        if (next == text) return this
        var head = 0
        while (head < text.length && head < next.length && text[head] == next[head]) head++
        var tail = 0
        while (tail < text.length - head && tail < next.length - head && text[text.length - 1 - tail] == next[next.length - 1 - tail]) tail++
        val end = text.length - tail
        val shift = next.length - text.length
        return StudyHoles(next, holes.mapNotNull { hole ->
            when {
                hole.end <= head -> hole
                hole.start >= end -> hole.copy(start = hole.start + shift, end = hole.end + shift)
                hole.start <= head && hole.end >= end -> hole.copy(end = hole.end + shift).takeIf { it.end > it.start }
                else -> null
            }
        })
    }

    /** Its stored form: the segments in order, a hole's answer the letters it hides. */
    fun segments(): JSONArray {
        val out = JSONArray()
        var at = 0
        fun plain(to: Int) { if (to > at) out.put(JSONObject().put(StudyQuestions.TEXT, text.substring(at, to))) }
        holes.forEach { hole ->
            plain(hole.start)
            out.put(JSONObject().put(StudyQuestions.ANSWER, answer(hole)).apply {
                hole.id?.let { put(StudyQuestions.ID, it) }
                if (hole.accepted.isNotEmpty()) put(StudyQuestions.ACCEPTED, JSONArray(hole.accepted))
            })
            at = hole.end
        }
        plain(text.length)
        return out
    }

    companion object {
        fun of(segments: JSONArray?): StudyHoles {
            val text = StringBuilder()
            val holes = mutableListOf<Hole>()
            StudyDeck.objects(segments).forEach { segment ->
                if (!segment.has(StudyQuestions.ANSWER)) text.append(segment.optString(StudyQuestions.TEXT))
                else {
                    val start = text.length
                    text.append(segment.optString(StudyQuestions.ANSWER))
                    holes += Hole(start, text.length, segment.optString(StudyQuestions.ID).takeIf { it.isNotEmpty() }, StudyDeck.strings(segment.optJSONArray(StudyQuestions.ACCEPTED)))
                }
            }
            return StudyHoles(text.toString(), holes)
        }
    }
}

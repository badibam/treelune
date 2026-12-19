package app.treelune.tools.study

import android.content.Context
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * The journal each entry of a Study tool keeps in its state (docs/TOOLS.md, « Study »): its answers,
 * each with the card's FSRS state it left, and its reports. The calendar of a card is the state of
 * its last answer, written with it: no calendar and no count stored apart, which could drift.
 * Undoing the last answer takes it out, and the calendar before it comes back.
 */
object StudyJournal {

    /** What the entry of a line of another tool holds in data. */
    const val SOURCE_ENTRY = "source_entry"
    const val DIRECTION = "direction"

    /** The state's two lists. */
    const val REVIEWS = "reviews"
    const val REPORTS = "reports"

    /** What an answer holds; a report has [ITEM], [AT] and [NOTE]. */
    const val ITEM = "item"
    const val AT = "at"
    const val ANSWER = "answer"
    const val RATING = "rating"
    const val STABILITY = "stability"
    const val DIFFICULTY = "difficulty"
    const val DUE = "due"
    const val FSRS_VERSION = "fsrs_version"
    const val NOTE = "note"

    /** What the state says of the journal for an entry to be found by: the rating of its last answer, whether one of its cards is reported. */
    const val LAST_RATING = "last_rating"
    const val REPORTED = "reported"

    /**
     * What goes in the state beside the two lists, drawn from them at every write of either, null
     * for what is to be cleared: what a filter or a trigger compares, which cannot look in a list.
     */
    fun derived(reviews: JSONArray?, reports: JSONArray?): Map<String, Any?> = mapOf(
        LAST_RATING to StudyDeck.objects(reviews).maxByOrNull { it.getLong(AT) }?.optString(RATING),
        REPORTED to ((reports?.length() ?: 0) > 0).takeIf { it }
    )

    /** One answer: the card, when, what was answered (null when there was nothing to fill in), its rating and the state it left. */
    data class Review(val key: StudyDue.CardKey, val at: Long, val answer: Any?, val rating: Fsrs.Rating, val state: Fsrs.State, val entryId: String, val index: Int)

    /** A card reported, and what was noted. */
    data class Report(val key: StudyDue.CardKey, val at: Long, val note: String?, val entryId: String)

    /** A tool's journal, read whole. [entries] gives the entry of each line answered or reported, by card. */
    class Journal(val reviews: List<Review>, val reports: List<Report>, val entries: Map<StudyDue.CardKey, String>) {
        val cards: Map<StudyDue.CardKey, StudyDue.Card> by lazy {
            reviews.sortedBy { it.at }.groupBy { it.key }.mapValues { (_, all) -> StudyDue.Card(all.first().at, all.last().state, all.last().rating, all.size) }
        }
        val reported: Set<StudyDue.CardKey> by lazy { reports.map { it.key }.toSet() }
    }

    /**
     * The journals of every entry of the tool [toolId], those of lines gone from the source included.
     *
     * @throws IllegalStateException on an answer that does not read, a corrupt journal
     */
    suspend fun read(context: Context, toolId: String): Journal =
        of(AppDatabase.getDatabase(context).toolDataDao().getByToolInstance(toolId))

    fun of(entries: List<ToolDataEntity>): Journal {
        val lines = entries.mapNotNull { entry -> lineKey(entry)?.let { it to entry.id } }.toMap()
        return Journal(entries.flatMap { reviews(it) }, entries.flatMap { reports(it) }, lines)
    }

    /** The card of an entry that stands for a line of another tool; null for an entry written here. */
    fun lineKey(entry: ToolDataEntity): StudyDue.CardKey? {
        val data = JSONObject(entry.data)
        val line = data.optJSONObject(SOURCE_ENTRY)?.optString("id")?.takeIf { it.isNotEmpty() } ?: return null
        return StudyDue.CardKey(line, data.optString(DIRECTION).takeIf { it.isNotEmpty() } ?: error("the entry ${entry.id} names a line without its direction"))
    }

    /** The card an answer or a report of [entry] is about: the line's, or the part it names. */
    private fun key(entry: ToolDataEntity, line: StudyDue.CardKey?, json: JSONObject): StudyDue.CardKey = line
        ?: StudyDue.CardKey(entry.id, json.optString(ITEM).takeIf { it.isNotEmpty() } ?: error("an answer of ${entry.id} names no question"))

    private fun state(entry: ToolDataEntity): JSONObject? = entry.state?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }

    /** The answers of [entry], in their order. */
    fun reviews(entry: ToolDataEntity): List<Review> {
        val list = state(entry)?.optJSONArray(REVIEWS) ?: return emptyList()
        val line = lineKey(entry)
        return (0 until list.length()).map { index ->
            val json = list.getJSONObject(index)
            val at = json.getLong(AT)
            Review(key(entry, line, json), at, json.opt(ANSWER)?.takeIf { it != JSONObject.NULL }, Fsrs.Rating.valueOf(json.getString(RATING)),
                Fsrs.State(json.getDouble(STABILITY), json.getDouble(DIFFICULTY), at, json.getLong(DUE)), entry.id, index)
        }
    }

    fun reports(entry: ToolDataEntity): List<Report> {
        val list = state(entry)?.optJSONArray(REPORTS) ?: return emptyList()
        val line = lineKey(entry)
        return (0 until list.length()).map { list.getJSONObject(it) }
            .map { Report(key(entry, line, it), it.getLong(AT), it.optString(NOTE).takeIf { n -> n.isNotEmpty() }, entry.id) }
    }

    /** An answer as it is stored; [item] null for a line, whose entry is one card. */
    fun reviewJson(item: String?, at: Long, answer: Any?, rating: Fsrs.Rating, state: Fsrs.State): JSONObject = JSONObject().apply {
        item?.let { put(ITEM, it) }
        put(AT, at)
        answer?.let { put(ANSWER, JSONObject.wrap(it)) }
        put(RATING, rating.name)
        put(STABILITY, state.stability)
        put(DIFFICULTY, state.difficulty)
        put(DUE, state.due)
        put(FSRS_VERSION, Fsrs.VERSION)
    }

    fun reportJson(item: String?, at: Long, note: String?): JSONObject = JSONObject().apply {
        item?.let { put(ITEM, it) }
        put(AT, at)
        note?.takeIf { it.isNotBlank() }?.let { put(NOTE, it.trim()) }
    }

    /**
     * [state] without the answers and the reports of the items [gone], nor the reports of those
     * [corrected]: what a change of an entry's questions leaves of its journal. Null when nothing is.
     */
    fun after(state: String?, gone: Set<String>, corrected: Set<String>): String? {
        val json = state?.takeIf { it.isNotBlank() }?.let { JSONObject(it) } ?: return null
        fun keep(list: String, out: Set<String>) {
            val kept = StudyDeck.objects(json.optJSONArray(list)).filter { it.optString(ITEM) !in out }
            if (kept.isEmpty()) json.remove(list) else json.put(list, JSONArray(kept))
        }
        keep(REVIEWS, gone)
        keep(REPORTS, gone + corrected)
        derived(json.optJSONArray(REVIEWS), json.optJSONArray(REPORTS)).forEach { (key, value) -> if (value == null) json.remove(key) else json.put(key, value) }
        return json.takeIf { it.length() > 0 }?.toString()
    }
}

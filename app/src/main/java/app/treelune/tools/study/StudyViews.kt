package app.treelune.tools.study

import android.content.Context
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.OptionValues
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.SortKey
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.utils.JsonUtils
import app.treelune.core.views.ToolView
import app.treelune.core.views.View
import app.treelune.core.views.ViewPeriod
import org.json.JSONArray
import org.json.JSONObject

/** What the views of a Study tool share: its config read, the fields that designate a card. */
private object StudyRows {

    fun strings(context: Context) = Strings.`for`(tool = "study", context = context)

    /** The tool [config] makes. @throws IllegalStateException when it does not read */
    fun deckOf(config: JSONObject, context: Context): StudyDeck = strings(context).let { s ->
        try {
            StudyDeck.of(config, s::shared, s::tool)
        } catch (e: IllegalArgumentException) {
            throw IllegalStateException(e.message ?: "")
        }
    }

    fun field(key: String, type: FieldType, s: StringsContext, config: Map<String, Any>? = null) =
        "data.$key" to FieldDefinition(key, s.tool("card_$key"), null, type, false, config)

    /** An entry of the tools [tools], none named for the tool's own. */
    fun entry(tools: List<String>): Map<String, Any> =
        mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.ENTRY.name), ReferenceTarget.TOOL_INSTANCES to tools))

    fun directions(deck: StudyDeck): Map<String, Any> =
        mapOf("options" to ChoiceSettings.storedOptions(deck.directions.map { it.key }, deck.directions.associate { it.key to it.name }))

    fun ratings(s: StringsContext): Map<String, Any> = Fsrs.Rating.entries.map { it.name }.let { ratings ->
        mapOf("options" to ChoiceSettings.storedOptions(ratings, ratings.associateWith { s.tool("rating_${it.lowercase()}") }))
    }

    fun reference(id: String): JSONObject = JSONObject().put("kind", ReferenceKind.ENTRY.name).put("id", id)

    fun row(toolId: String, id: String, name: String, timestamp: Long?, created: Long, data: JSONObject) = ToolDataEntity(
        id = id, toolInstanceId = toolId, tooltype = "study", timestamp = timestamp, name = name, data = data.toString(),
        createdAt = created, updatedAt = timestamp ?: created, extra = null, state = null
    )

    /** What a card is called: its question, then its direction (« cane · Italian ») or its entry's title. */
    fun name(deck: StudyDeck, source: StudySource, key: StudyDue.CardKey): String {
        deck.direction(key.part)?.let { direction ->
            return listOfNotNull(source.values(key.thing, direction.front.take(1)).firstOrNull()?.second?.toString(), direction.name).joinToString(" · ")
        }
        val entry = source.entries[key.thing]
        val data = source.data(key.thing)
        val item = data?.let { StudyQuestions.items(it) }?.firstOrNull { it.id == key.part }
        val asked = item?.json?.optString(if (item.form == StudyQuestions.Form.HOLE || item.form == StudyQuestions.Form.COVER) StudyQuestions.ANSWER else StudyQuestions.TEXT)
        return listOfNotNull(entry?.get("name") as? String, asked?.let { app.treelune.core.markup.Markup.plain(it) }?.takeIf { it.isNotBlank() }).joinToString(" · ")
    }
}

/**
 * A Study tool's cards as a view (core/views, its name [NAME]): one row per thing that comes back
 * in review, those never seen included, those of lines gone from the source left out — what the
 * tool itself counts, read as entries. « 12 cards to review » is a count of [DUE], a gauge
 * « acquired / all » two counts. A card has no date of its own: the view takes no period.
 *
 * Its rows say the tool's own rules (StudyDue): due as the session offers it (its last answer
 * falling due before today ends, or failed), acquired from a stability of StudyDue.ACQUIRED_DAYS
 * days, whatever the day's limits; a card reported is not due, nor is any in the manual rhythm,
 * where none has a date it comes back.
 */
object StudyCards : ToolView {

    const val NAME = "cards"

    const val LINE = "line"
    const val DIRECTION = "direction"
    const val ENTRY = "entry"
    const val ITEM = "item"
    const val GROUPS = "groups"
    const val NEW = "new"
    const val DUE = "due"
    const val ACQUIRED = "acquired"
    const val DUE_AT = "due_at"
    const val STARTED = "started"
    const val LAST_RATING = "last_rating"
    const val REVIEWS = "reviews"
    const val REPORTED = "reported"

    override val name = NAME

    /** The soonest to come back first, a new card last. */
    override val defaultSort = listOf(SortKey("data.$DUE_AT", ascending = true))

    override suspend fun open(context: Context, toolInstanceId: String, config: JSONObject, s: StringsContext): View {
        val deck = StudyRows.deckOf(config, context)
        return object : View {
            override val fields = fields(deck, toolInstanceId, StudyRows.strings(context))
            override val period = ViewPeriod.NONE
            override suspend fun rows(start: Long?, end: Long?, at: Long): List<ToolDataEntity> = rows(context, toolInstanceId, deck, at)
        }
    }

    override suspend fun fields(context: Context, config: JSONObject, s: StringsContext): Map<String, FieldDefinition> =
        fields(StudyRows.deckOf(config, context), null, StudyRows.strings(context))

    /** The fields of a row, by path: what designates the card by where the questions come from, then what the journal says of it. */
    private fun fields(deck: StudyDeck, toolId: String?, s: StringsContext): Map<String, FieldDefinition> {
        val designated = if (deck.readsLines) listOf(
            StudyRows.field(LINE, FieldType.REFERENCE, s, StudyRows.entry(listOf(deck.sourceId))),
            StudyRows.field(DIRECTION, FieldType.CHOICE, s, StudyRows.directions(deck))
        ) else listOf(
            StudyRows.field(ENTRY, FieldType.REFERENCE, s, StudyRows.entry(listOfNotNull(toolId))),
            StudyRows.field(ITEM, FieldType.TEXT, s, mapOf("length" to "SHORT"))
        )
        return (designated + listOf(
            StudyRows.field(GROUPS, FieldType.TEXT, s, mapOf("length" to "SHORT")),
            StudyRows.field(NEW, FieldType.BOOLEAN, s),
            StudyRows.field(DUE, FieldType.BOOLEAN, s),
            StudyRows.field(ACQUIRED, FieldType.BOOLEAN, s),
            StudyRows.field(DUE_AT, FieldType.DATETIME, s),
            StudyRows.field(STARTED, FieldType.DATETIME, s),
            StudyRows.field(LAST_RATING, FieldType.CHOICE, s, StudyRows.ratings(s)),
            StudyRows.field(REVIEWS, FieldType.NUMERIC, s, mapOf("decimals" to 0)),
            StudyRows.field(REPORTED, FieldType.BOOLEAN, s)
        )).toMap()
    }

    /**
     * The tool's cards at [at], each with what its journal says of it.
     *
     * @throws IllegalStateException when the source or the journal cannot be read
     */
    private suspend fun rows(context: Context, toolId: String, deck: StudyDeck, at: Long): List<ToolDataEntity> {
        val read = StudyService.read(context, toolId, deck, at)
        return read.source.things.flatMap { thing ->
            // Its values in every series of tiles as one text, which « contains » filters
            val groups = thing.values.flatMap { (path, values) -> values.map { OptionValues.label(read.source.fields.getValue(path), it, context) } }.sorted().joinToString(", ")
            thing.asks.map { part ->
                val key = StudyDue.CardKey(thing.id, part)
                val card = read.journal.cards[key]
                val reported = key in read.journal.reported
                val data = JSONObject()
                    .put(if (deck.readsLines) LINE else ENTRY, StudyRows.reference(thing.id))
                    .put(if (deck.readsLines) DIRECTION else ITEM, part)
                    .put(GROUPS, groups.ifEmpty { null } ?: JSONObject.NULL)
                    .put(NEW, card == null)
                    .put(DUE, !deck.manual && card != null && !reported && StudyDue.isDue(card, read.dayEnd))
                    .put(ACQUIRED, card != null && card.last.stability >= StudyDue.ACQUIRED_DAYS)
                    .put(DUE_AT, card?.last?.due?.takeIf { !deck.manual } ?: JSONObject.NULL)
                    .put(STARTED, card?.first ?: JSONObject.NULL)
                    .put(LAST_RATING, card?.lastRating?.name ?: JSONObject.NULL)
                    .put(REVIEWS, card?.answers ?: 0)
                    .put(REPORTED, reported)
                StudyRows.row(toolId, "${thing.id}@$part", StudyRows.name(deck, read.source, key), card?.last?.reviewedAt, card?.first ?: 0L, data)
            }
        }
    }
}

/**
 * A Study tool's answers as a view (its name [NAME]): one row per answer, dated when it was given,
 * with what it was about, its rating and the state it left its card in. Those of lines gone from
 * the source stay: they were given.
 */
object StudyReviews : ToolView {

    const val NAME = "reviews"

    const val ENTRY = "entry"

    override val name = NAME

    override val defaultSort = listOf(SortKey("timestamp", ascending = false))

    override suspend fun open(context: Context, toolInstanceId: String, config: JSONObject, s: StringsContext): View {
        val deck = StudyRows.deckOf(config, context)
        return object : View {
            override val fields = fields(deck, toolInstanceId, StudyRows.strings(context))
            override val period = ViewPeriod.OPTIONAL
            override suspend fun rows(start: Long?, end: Long?, at: Long): List<ToolDataEntity> = rows(context, toolInstanceId, deck, start, end, at)
        }
    }

    override suspend fun fields(context: Context, config: JSONObject, s: StringsContext): Map<String, FieldDefinition> =
        fields(StudyRows.deckOf(config, context), null, StudyRows.strings(context))

    private fun fields(deck: StudyDeck, toolId: String?, s: StringsContext): Map<String, FieldDefinition> {
        val designated = if (deck.readsLines) listOf(
            StudyRows.field(StudyJournal.SOURCE_ENTRY, FieldType.REFERENCE, s, StudyRows.entry(listOf(deck.sourceId))),
            StudyRows.field(StudyJournal.DIRECTION, FieldType.CHOICE, s, StudyRows.directions(deck))
        ) else listOf(
            StudyRows.field(ENTRY, FieldType.REFERENCE, s, StudyRows.entry(listOfNotNull(toolId))),
            StudyRows.field(StudyJournal.ITEM, FieldType.TEXT, s, mapOf("length" to "SHORT")),
            // Of any type, as the question asks it: its text alone
            StudyRows.field(StudyJournal.ANSWER, FieldType.TEXT, s)
        )
        return mapOf("timestamp" to FieldDefinition("timestamp", s.tool("card_answered_at"), null, FieldType.DATETIME, false, null)) + designated + listOf(
            StudyRows.field(StudyJournal.RATING, FieldType.CHOICE, s, StudyRows.ratings(s)),
            StudyRows.field(StudyJournal.STABILITY, FieldType.NUMERIC, s, mapOf("decimals" to 2)),
            StudyRows.field(StudyJournal.DIFFICULTY, FieldType.NUMERIC, s, mapOf("decimals" to 2)),
            StudyRows.field("due", FieldType.DATETIME, s).let { (path, _) -> path to FieldDefinition("due", s.tool("card_due_at"), null, FieldType.DATETIME, false, null) }
        )
    }

    private suspend fun rows(context: Context, toolId: String, deck: StudyDeck, start: Long?, end: Long?, at: Long): List<ToolDataEntity> {
        val source = StudySource.read(context, toolId, deck, at)
        return StudyJournal.read(context, toolId).reviews
            .filter { review -> review.at <= at && (start == null || review.at >= start) && (end == null || review.at <= end) }
            .map { review ->
                val data = JSONObject()
                if (deck.readsLines) data.put(StudyJournal.SOURCE_ENTRY, StudyRows.reference(review.key.thing)).put(StudyJournal.DIRECTION, review.key.part)
                else data.put(ENTRY, StudyRows.reference(review.key.thing)).put(StudyJournal.ITEM, review.key.part)
                    .put(StudyJournal.ANSWER, review.answer?.let { text(source, review) } ?: JSONObject.NULL)
                data.put(StudyJournal.RATING, review.rating.name).put(StudyJournal.STABILITY, review.state.stability)
                    .put(StudyJournal.DIFFICULTY, review.state.difficulty).put(StudyJournal.DUE, review.state.due)
                // Told apart by its instant, its place in the journal where two share one
                StudyRows.row(toolId, "${review.key.thing}@${review.key.part}@${review.at}@${review.index}", StudyRows.name(deck, source, review.key), review.at, review.at, data)
            }
    }

    /** An answer as a text: options by their labels, several joined, in the order given. */
    private fun text(source: StudySource, review: StudyJournal.Review): String {
        val field = source.data(review.key.thing)?.let { StudyQuestions.items(it) }?.firstOrNull { it.id == review.key.part }?.field()
        val labels = field?.takeIf { it.type.hasOptions }?.let { ChoiceSettings.fromConfig(it.config) }
        return ((review.answer as? List<*>) ?: listOf(review.answer)).joinToString(", ") { value -> labels?.labelOf(value.toString()) ?: OptionValues.of(value).firstOrNull().orEmpty() }
    }
}

/**
 * A Study tool's shortcuts as a view (its name [NAME]): one row per choice of tiles kept under a
 * name, by its id, in the config's order. A reference to a row (ROW) names what to review, a
 * brick's, and opens the page with its tiles chosen. A row has no date: the view takes no period.
 */
object StudyShortcuts : ToolView {

    const val NAME = "shortcuts"

    override val name = NAME

    /** In the config's order: no key. */
    override val defaultSort: List<SortKey> = emptyList()

    override suspend fun open(context: Context, toolInstanceId: String, config: JSONObject, s: StringsContext): View {
        val fields = fields(context, config, s)
        return object : View {
            override val fields = fields
            override val period = ViewPeriod.NONE
            override suspend fun rows(start: Long?, end: Long?, at: Long): List<ToolDataEntity> =
                StudyDeck.objects(config.optJSONArray(StudyDeck.SHORTCUTS)).map { shortcut ->
                    StudyRows.row(toolInstanceId, shortcut.getString(StudyDeck.ID), shortcut.getString(StudyDeck.NAME), null, 0L, JSONObject())
                }
        }
    }

    override suspend fun fields(context: Context, config: JSONObject, s: StringsContext): Map<String, FieldDefinition> =
        mapOf("name" to FieldDefinition("name", s.shared("label_name"), null, FieldType.TEXT, false, null))
}

package app.treelune.tools.study

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.fields.OptionValues
import app.treelune.core.selection.Edge
import app.treelune.core.selection.PeriodType
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.LogManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Study tool's operations, for the screen and the AI alike (docs/TOOLS.md, « Study »):
 * - due: the cards to offer now for a choice of tiles (`values`, `directions`, or the name of a
 *   `shortcut`, which a Task's step can give), by a `rule` — what
 *   is due and new (StudyDue), every card, or `count` of them at random —, each with what it asks
 * - counts: what the page shows: the cards due and new in the tiles chosen, what each tile would
 *   give if touched, the shortcuts, the cards reported
 * - review: an answer written, judged where the app judges, its state computed by FSRS, in the
 *   manual rhythm too, which shows nothing of it: the tool may change rhythm later
 * - undo: a card's last answer taken out
 * - report, resolve: a card set aside until it is corrected, or put back
 * - accept: one more answer accepted for a short text
 *
 * A card is designated as `due` gives it: `entry` and `item` for a question written here,
 * `source_entry` and `direction` for a line of another tool, whose entry is made at its first
 * answer or report. The answers are read through the view `reviews`.
 */
class StudyService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(tool = "study", context = context)
    private val coordinator = Coordinator(context)

    /** What an operation is refused for, said to whoever asked it. */
    private class Refused(message: String) : Exception(message)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        val toolId = params.optString("tool_instance_id").takeIf { it.isNotEmpty() }
            ?: return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val config = config(toolId) ?: return OperationResult.error(s.shared("service_error_tool_instance_not_found").format(toolId))
        return try {
            val deck = StudyDeck.of(config, s::shared, s::tool)
            when (operation) {
                "due" -> due(toolId, deck, params)
                "counts" -> counts(toolId, deck, params)
                "review" -> review(toolId, deck, params)
                "undo" -> undo(toolId, deck, params)
                "report" -> report(toolId, deck, params)
                "resolve" -> resolve(toolId, deck, params)
                "accept" -> accept(toolId, deck, params)
                else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Refused) {
            OperationResult.error(e.message ?: "")
        } catch (e: IllegalArgumentException) {
            OperationResult.error(e.message ?: s.shared("service_error_operation_failed"))
        } catch (e: IllegalStateException) {
            // A source or a field gone, named by the error
            OperationResult.error(e.message ?: s.shared("service_error_operation_failed"))
        }
    }

    private suspend fun config(toolId: String): JSONObject? {
        val result = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolId))
        val tool = result.data?.get("tool_instance") as? Map<*, *> ?: return null
        if (tool["tooltype"] != "study") return null
        @Suppress("UNCHECKED_CAST")
        return (tool["config"] as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
    }

    /** The choice of tiles [params] give, each field and direction one the tool has. */
    private fun scope(deck: StudyDeck, params: JSONObject): StudyDeck.Scope {
        params.optString("shortcut").takeIf { it.isNotEmpty() }?.let { name ->
            return deck.shortcuts.firstOrNull { it.name.trim().equals(name.trim(), ignoreCase = true) }?.scope
                ?: throw Refused(s.tool("error_shortcut_unknown").format(name, deck.shortcuts.joinToString(", ") { it.name }))
        }
        val scope = StudyDeck.Scope.of(params, s::tool)
        scope.values.keys.firstOrNull { it !in deck.filterFields }?.let { throw Refused(s.tool("error_not_a_filter").format(it, deck.filterFields.joinToString(", "))) }
        scope.directions.firstOrNull { deck.direction(it) == null }?.let { throw Refused(s.tool("error_direction_unknown").format(it)) }
        return scope
    }

    // -----------------------------------------------------------------------------------------
    // Reading
    // -----------------------------------------------------------------------------------------

    private suspend fun due(toolId: String, deck: StudyDeck, params: JSONObject): OperationResult {
        val scope = scope(deck, params)
        val rule = params.optString("rule").takeIf { it.isNotEmpty() }?.let { given ->
            StudyDue.Rule.entries.firstOrNull { it.name == given } ?: throw Refused(s.tool("error_rule").format(given))
        } ?: StudyDue.Rule.DUE
        val count = params.optInt("count", 0)
        if (rule == StudyDue.Rule.RANDOM && count < 1) throw Refused(s.tool("error_count"))
        val read = read(context, toolId, deck, System.currentTimeMillis())
        val offer = when (rule) {
            StudyDue.Rule.DUE -> read.offer(scope)
            StudyDue.Rule.ALL -> StudyDue.Offer(read.all(scope))
            StudyDue.Rule.RANDOM -> StudyDue.Offer(read.all(scope).shuffled().take(count))
        }
        return OperationResult.success(mapOf(StudyDeck.RHYTHM to rhythm(deck), "due" to offer.due, "new" to offer.new, "cards" to offer.cards.map { card(deck, read.source, it) }))
    }

    private fun rhythm(deck: StudyDeck) = if (deck.manual) StudyDeck.MANUAL else StudyDeck.AUTOMATIC

    /** A card as [due] gives it: what designates it, why it comes, and what it asks. */
    private fun card(deck: StudyDeck, source: StudySource, offered: StudyDue.Offered): Map<String, Any?> {
        val (thing, part) = offered.key
        val kind = "kind" to offered.kind.name.lowercase()
        val direction = deck.direction(part)
        if (direction != null) {
            fun face(paths: List<String>) = source.values(thing, paths).map { (path, value) -> mapOf("field" to path, "value" to value) }
            return mapOf(StudyJournal.SOURCE_ENTRY to thing, StudyJournal.DIRECTION to part, kind, "front" to face(direction.front), "back" to face(direction.back))
        }
        return mapOf(ENTRY to thing, StudyJournal.ITEM to part, kind, "name" to source.entries[thing]?.get("name"),
            "data" to JsonUtils.toMap(StudyQuestions.alone(source.data(thing) ?: error("the entry $thing holds nothing"), part)))
    }

    private suspend fun counts(toolId: String, deck: StudyDeck, params: JSONObject): OperationResult {
        val scope = scope(deck, params)
        val read = read(context, toolId, deck, System.currentTimeMillis())
        val chosen = read.offer(scope)
        /** How many cards the session would have with the tiles of [scope]. */
        fun offered(scope: StudyDeck.Scope) = read.offer(scope).cards.size
        /** Every card of [scope], and how many were passed at their last answer. */
        fun held(scope: StudyDeck.Scope) = read.all(scope).let { mapOf("cards" to it.size, "passed" to StudyDue.passed(it, read.journal.cards)) }
        return OperationResult.success(held(scope) + mapOf(
            StudyDeck.RHYTHM to rhythm(deck),
            "due" to chosen.due,
            "new" to chosen.new,
            "total" to read.source.things.sumOf { it.asks.size },
            "reported" to read.present(read.journal.reports.map { it.key }).size,
            "series" to deck.filterFields.map { path ->
                val field = read.source.fields.getValue(path)
                mapOf("field" to path, "label" to field.displayName, "values" to read.source.valuesOf(path).map { value ->
                    mapOf("value" to value, "label" to OptionValues.label(field, value, context),
                        "chosen" to (value in scope.values[path].orEmpty()), "with" to offered(scope.toggled(path, value))) + held(scope.toggled(path, value))
                })
            },
            "directions" to deck.directions.map { d ->
                mapOf("direction" to d.key, "name" to d.name, "chosen" to (d.key in scope.directions), "with" to offered(scope.toggledDirection(d.key))) + held(scope.toggledDirection(d.key))
            },
            "shortcuts" to deck.shortcuts.map { shortcut -> read.offer(shortcut.scope).let { mapOf("name" to shortcut.name, "due" to it.due, "new" to it.new) } + held(shortcut.scope) }
        ))
    }

    // -----------------------------------------------------------------------------------------
    // Writing the journal
    // -----------------------------------------------------------------------------------------

    /**
     * The card [params] designate, checked to be one of the tool's, with the entry that keeps its
     * journal: null for a line never answered nor reported. [item] is what it asks, for a question
     * written here.
     */
    private class Target(val key: StudyDue.CardKey, val entry: ToolDataEntity?, val item: StudyQuestions.Item?)

    private suspend fun target(toolId: String, deck: StudyDeck, params: JSONObject): Target {
        fun required(name: String) = params.optString(name).takeIf { it.isNotEmpty() } ?: throw Refused(s.shared("service_error_missing_required_params").format(name))
        val dao = AppDatabase.getDatabase(context).toolDataDao()
        if (!deck.readsLines) {
            val id = required(ENTRY)
            val entry = dao.getById(id)?.takeIf { it.toolInstanceId == toolId } ?: throw Refused(s.shared("service_error_entry_not_found").format(id))
            val part = required(StudyJournal.ITEM)
            val item = StudyQuestions.items(JSONObject(entry.data)).firstOrNull { it.id == part } ?: throw Refused(s.tool("error_item_unknown").format(part, id))
            return Target(StudyDue.CardKey(id, part), entry, item)
        }
        val line = required(StudyJournal.SOURCE_ENTRY)
        val direction = required(StudyJournal.DIRECTION).let { deck.direction(it) ?: throw Refused(s.tool("error_direction_unknown").format(it)) }
        val source = StudySource.read(context, toolId, deck, System.currentTimeMillis())
        val thing = source.things.firstOrNull { it.id == line } ?: throw Refused(s.tool("error_not_a_line").format(line, source.name))
        if (direction.key !in thing.asks) throw Refused(s.tool("error_no_question").format(line, direction.name))
        val key = StudyDue.CardKey(line, direction.key)
        return Target(key, dao.getByToolInstance(toolId).firstOrNull { StudyJournal.lineKey(it) == key }, null)
    }

    /** [change] made to the list [list] of the journal of [target], its entry made when it is a line's first; the entry's id. */
    private suspend fun write(toolId: String, target: Target, list: String, change: (List<JSONObject>) -> List<JSONObject>): String {
        val entry = target.entry
        val current = entry?.state?.takeIf { it.isNotBlank() }?.let { JSONObject(it) } ?: JSONObject()
        val next = JSONArray(change(StudyDeck.objects(current.optJSONArray(list))))
        fun held(name: String) = if (name == list) next else current.optJSONArray(name)
        // An empty list is none: its key goes
        val state = mapOf(list to JsonUtils.toList(next).ifEmpty { null }) +
            StudyJournal.derived(held(StudyJournal.REVIEWS), held(StudyJournal.REPORTS))
        val result = if (entry != null) coordinator.processUserAction("tool_data.update", mapOf("id" to entry.id, "state" to state))
            else coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to toolId, "state" to state, "data" to mapOf(
                StudyJournal.SOURCE_ENTRY to mapOf("kind" to "ENTRY", "id" to target.key.thing), StudyJournal.DIRECTION to target.key.part)))
        if (!result.isSuccess) throw Refused(result.error ?: s.shared("service_error_operation_failed"))
        return entry?.id ?: result.data?.get("id") as String
    }

    private suspend fun review(toolId: String, deck: StudyDeck, params: JSONObject): OperationResult {
        val target = target(toolId, deck, params)
        val before = target.entry?.let { entry -> StudyJournal.reviews(entry).filter { it.key == target.key } }.orEmpty()
        if (target.entry != null && StudyJournal.reports(target.entry).any { it.key == target.key }) throw Refused(s.tool("error_reported"))
        val answer = JsonUtils.toValue(params.opt(StudyJournal.ANSWER)?.takeIf { it != JSONObject.NULL })
        val given = params.optString(StudyJournal.RATING).takeIf { it.isNotEmpty() }?.let { name ->
            Fsrs.Rating.entries.firstOrNull { it.name == name } ?: throw Refused(s.tool("error_rating").format(name))
        }
        val item = target.item
        val verdict = item?.takeIf { it.form.judged }?.let {
            if (!StudyJudge.answered(it, answer)) throw Refused(s.tool("error_no_answer"))
            StudyJudge.judge(it, answer)
        }
        val right = verdict?.let { it.right || params.optBoolean("was_right", false) }
        val rating = when {
            // Judged wrong, or in part: to review again, whoever rates it
            right == false -> if (given == null || given == Fsrs.Rating.AGAIN) Fsrs.Rating.AGAIN else throw Refused(s.tool("error_rating_wrong"))
            // The manual rhythm asks no one how easy it was
            given == null && right == true && deck.manual -> Fsrs.Rating.GOOD
            given == null -> throw Refused(s.shared("service_error_missing_required_params").format(StudyJournal.RATING))
            right == true && given == Fsrs.Rating.AGAIN -> throw Refused(s.tool("error_rating_right"))
            else -> given
        }
        val now = System.currentTimeMillis()
        val state = Fsrs.review(before.lastOrNull()?.state, rating, now, deck.desiredRetention)
        val kept = answer?.takeIf { item != null && item.form != StudyQuestions.Form.RECALL }
        val id = write(toolId, target, StudyJournal.REVIEWS) { it + StudyJournal.reviewJson(target.item?.id, now, kept, rating, state) }
        return OperationResult.success(buildMap {
            put("id", id)
            put("rating", rating.name)
            right?.let { put("right", it) }
            verdict?.let { put("points", if (right == true) 1.0 else it.points) }
            put("stability", state.stability)
            put("difficulty", state.difficulty)
            put("due", state.due)
        })
    }

    private suspend fun undo(toolId: String, deck: StudyDeck, params: JSONObject): OperationResult {
        val target = target(toolId, deck, params)
        val entry = target.entry ?: throw Refused(s.tool("error_nothing_to_undo"))
        val last = StudyJournal.reviews(entry).lastOrNull { it.key == target.key } ?: throw Refused(s.tool("error_nothing_to_undo"))
        write(toolId, target, StudyJournal.REVIEWS) { it.filterIndexed { index, _ -> index != last.index } }
        dropEmpty(toolId, entry.id)
        return OperationResult.success(mapOf("id" to entry.id))
    }

    private suspend fun report(toolId: String, deck: StudyDeck, params: JSONObject): OperationResult {
        val target = target(toolId, deck, params)
        val item = target.item?.id
        // Reported once: again, its note is the last one
        val id = write(toolId, target, StudyJournal.REPORTS) { reports ->
            reports.filter { item != null && it.optString(StudyJournal.ITEM) != item } + StudyJournal.reportJson(item, System.currentTimeMillis(), params.optString(StudyJournal.NOTE))
        }
        return OperationResult.success(mapOf("id" to id))
    }

    private suspend fun resolve(toolId: String, deck: StudyDeck, params: JSONObject): OperationResult {
        val target = target(toolId, deck, params)
        val entry = target.entry?.takeIf { e -> StudyJournal.reports(e).any { it.key == target.key } } ?: throw Refused(s.tool("error_not_reported"))
        val item = target.item?.id
        write(toolId, target, StudyJournal.REPORTS) { reports -> reports.filter { item != null && it.optString(StudyJournal.ITEM) != item } }
        dropEmpty(toolId, entry.id)
        return OperationResult.success(mapOf("id" to entry.id))
    }

    /** The entry [id] of a line deleted once its journal is empty: the line is then new again, as if never answered. */
    private suspend fun dropEmpty(toolId: String, id: String) {
        val entry = AppDatabase.getDatabase(context).toolDataDao().getById(id) ?: return
        if (entry.toolInstanceId != toolId || StudyJournal.lineKey(entry) == null) return
        if (StudyJournal.reviews(entry).isNotEmpty() || StudyJournal.reports(entry).isNotEmpty()) return
        val result = coordinator.processUserAction("tool_data.delete", mapOf("id" to id))
        if (!result.isSuccess) throw Refused(result.error ?: s.shared("service_error_operation_failed"))
    }

    private suspend fun accept(toolId: String, deck: StudyDeck, params: JSONObject): OperationResult {
        val target = target(toolId, deck, params)
        val item = target.item?.takeIf { it.form in setOf(StudyQuestions.Form.SHORT_TEXT, StudyQuestions.Form.HOLE, StudyQuestions.Form.COVER) }
            ?: throw Refused(s.tool("error_accept_form"))
        val answer = params.optString(StudyJournal.ANSWER).trim().ifEmpty { throw Refused(s.tool("error_no_answer")) }
        val entry = target.entry!!
        if (item.accepted.none { StudyJudge.normal(it) == StudyJudge.normal(answer) }) {
            val data = JSONObject(entry.data)
            // The item of this copy, not the one read before
            val part = StudyQuestions.items(data).first { it.id == item.id }.json
            part.put(StudyQuestions.ACCEPTED, JSONArray(StudyDeck.strings(part.optJSONArray(StudyQuestions.ACCEPTED)) + answer))
            val result = coordinator.processUserAction("tool_data.update", mapOf("id" to entry.id, "data" to JsonUtils.toMap(data)))
            if (!result.isSuccess) throw Refused(result.error ?: s.shared("service_error_operation_failed"))
        }
        return OperationResult.success(mapOf("id" to entry.id))
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(tool = "study", context = context)
        return if (operation in OPERATIONS) s.tool("verbalize_$operation") else s.shared("action_verbalize_unknown")
    }

    /** A Study tool read at one instant: what it studies, its journal and today's bounds, offering any choice of tiles. */
    class Read(val deck: StudyDeck, val source: StudySource, val journal: StudyJournal.Journal, private val dayStart: Long, val dayEnd: Long) {
        fun offer(scope: StudyDeck.Scope): StudyDue.Offer =
            StudyDue.offer(deck, source.things, journal.cards, journal.reported, dayStart, dayEnd, scope)

        fun all(scope: StudyDeck.Scope): List<StudyDue.Offered> = StudyDue.all(source.things, journal.cards, journal.reported, dayEnd, scope, deck.manual)

        /** Those of [keys] still studied: what a line gone from the source was asked is left out. */
        fun present(keys: List<StudyDue.CardKey>): List<StudyDue.CardKey> {
            val asked = source.things.associate { it.id to it.asks.toSet() }
            return keys.filter { it.part in asked[it.thing].orEmpty() }
        }
    }

    companion object {
        const val ENTRY = "entry"
        val OPERATIONS = setOf("due", "counts", "review", "undo", "report", "resolve", "accept")

        /**
         * The tool [toolId] read at [now], today in the app's calendar (its zone and the hour its
         * days start at). The time it takes is logged: it is measured on the phone before being kept.
         *
         * @throws IllegalStateException when the source or the journal cannot be read
         */
        suspend fun read(context: Context, toolId: String, deck: StudyDeck, now: Long): Read {
            val started = System.nanoTime()
            val resolver = TimeResolver.at(now)
            val dayStart = resolver.instant(TimePoint.Relative(PeriodType.DAY, 0, Edge.START))
            val dayEnd = resolver.instant(TimePoint.Relative(PeriodType.DAY, 1, Edge.START))
            val read = Read(deck, StudySource.read(context, toolId, deck, now), StudyJournal.read(context, toolId), dayStart, dayEnd)
            LogManager.service("Study: tool $toolId read in ${(System.nanoTime() - started) / 1_000_000} ms (${read.source.things.size} things, ${read.journal.reviews.size} answers)")
            return read
        }
    }
}

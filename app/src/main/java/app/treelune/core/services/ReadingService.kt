package app.treelune.core.services

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.toJson
import app.treelune.core.reading.FailureReason
import app.treelune.core.conditions.Condition
import app.treelune.core.conditions.ConditionJudge
import app.treelune.core.reading.FieldReading
import app.treelune.core.reading.GroupedReading
import app.treelune.core.reading.ReadingGroup
import app.treelune.core.terms.TermReader
import app.treelune.core.reading.ReadingResult
import app.treelune.core.reading.Reduction
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * The core's reading: one value from the entries of one tool instance, or from one entry
 * (docs/DATA.md, « Reading of the core »), the door every reader goes through -- a Path's
 * rule, a variable's term, a step's file.
 *
 * - read, a variable: `variable` (its name) and `at`, the instants to read it at (milliseconds);
 *   a value or a failure per instant, in the same order (the variables service computes it).
 * - read, a field: `selection` (a tool instance, one entry, or a view — a tool's own rows, a
 *   variable's series, one row per step, its period needing a start: core/views —, its period
 *   and filters, relative dates resolved against
 *   `reference`, milliseconds, which the reader gives: the instant a
 *   variable is read at), `field` (a path, absent to count) and `reduction`. It gives `value` with
 *   `field`, the type and settings of the result, or `failure` with its causes as data: a reading
 *   without a value is an answer, which each reader decides what to do with.
 * - read, a field at several instants: `at` in place of `reference`, the instants a reader reads a
 *   range at (a chart's grid, a step each); `field` once, and `values`, a value or a failure per
 *   instant in the same order, `{"at", "value" | "failure"}`. One read of the entries serves them
 *   all when the filters say no relative date: only the period then moves with the instant.
 * - series, a variable's series over a period, its rows themselves, for the AI: `variable` (its name,
 *   or `name.key`), `start` and `end` (milliseconds, a start needed), `filters`, `sort`, `limit`,
 *   `fields` as tool_data.get takes them, `reference` the instant its last step is computed at.
 * - `if_none` (Term.IfNone), set by hand: `NOW` makes a date and time read from no entry the
 *   instant read at, rather than a failure (the first meal of today not taken yet); an entry
 *   without its value stays a failure.
 * - grouped, `group` beside (ReadingGroup): each group of entries reduced by `field` and
 *   `reduction`, the groups kept, their values reduced again; the units of a period are its
 *   groups even without entries, counted from its start (required) to its end, or to the instant
 *   read without one; the value the groups are compared with is read once at that instant.
 */
class ReadingService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        return when (operation) {
            "read" -> app.treelune.core.reading.ReadingScope.around { read(params) }
            "series" -> app.treelune.core.reading.ReadingScope.around { series(params) }
            else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
    }

    /** A variable's series over a period, its steps with a value alone (VariableSeries), each its `timestamp` and its values under `data`. */
    private suspend fun series(params: JSONObject): OperationResult {
        val written = params.optString("variable")
        val name = written.substringBefore('.')
        val variable = app.treelune.core.database.AppDatabase.getDatabase(context).variableDao().getAll().firstOrNull { it.name == name }
            ?: return OperationResult.error(s.shared("variable_error_name_unknown").format(name))
        val at = (params.opt("reference") as? Number)?.toLong() ?: return OperationResult.error(s.shared("service_error_reading_param").format("reference"))
        val start = (params.opt("start") as? Number)?.toLong()
        val end = (params.opt("end") as? Number)?.toLong()
        val target = app.treelune.core.selection.Reference(ReferenceKind.VARIABLE, variable.id)
        return try {
            val view = app.treelune.core.views.Views.of(target, app.treelune.core.views.Views.SERIES, context, s)
            // `name.key` for one of its values, as a value at an instant is asked
            val asked = params.optJSONArray("fields")?.let { array -> (0 until array.length()).map { array.getString(it) } }
                ?: written.substringAfter('.', "").takeIf { it.isNotEmpty() }?.let { listOf(app.treelune.core.variables.VariableSeries.path(it)) }
            asked?.firstOrNull { it !in view.fields }?.let {
                return OperationResult.error(s.shared("service_error_view_field").format(app.treelune.core.views.Views.SERIES, it, view.fields.keys.joinToString(", ")))
            }
            val sort = when (val parsed = app.treelune.core.fields.EntrySort.parse(params.optJSONArray("sort") ?: org.json.JSONArray(), view.fields) { s.shared(it) }) {
                is app.treelune.core.fields.EntrySort.Parsed.Refused -> return OperationResult.error(parsed.error)
                is app.treelune.core.fields.EntrySort.Parsed.Ready -> parsed.keys.ifEmpty { app.treelune.core.variables.VariableSeries.DEFAULT_SORT }
            }
            val selection = EntrySelection(target, period = EntryPeriod(start?.let { TimePoint.Fixed(it) }, end?.let { TimePoint.Fixed(it) }), sort = sort,
                limit = (params.opt("limit") as? Number)?.toInt(), view = app.treelune.core.views.Views.SERIES)
            (selection.problem(views = true) { s.shared(it) } ?: app.treelune.core.views.Views.periodProblem(view, selection, s))?.let { return OperationResult.error(it) }
            val rows = app.treelune.core.views.ViewRows.read(context, view, variable.id, selection, start, end, params.optJSONArray("filters") ?: org.json.JSONArray(), at, s)
            OperationResult.success(mapOf("variable_id" to variable.id, "name" to variable.name, "label" to variable.label, "rows" to rows.map { row ->
                // The step's date always goes, which says what the value is of
                mapOf("timestamp" to row["timestamp"], "data" to (row["data"] as? Map<*, *>).orEmpty().filterKeys { asked == null || app.treelune.core.variables.VariableSeries.path(it.toString()) in asked })
            }))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            OperationResult.error(e.message ?: s.shared("error_unknown"))
        }
    }

    private suspend fun read(params: JSONObject): OperationResult {
        // A variable: computed at each instant asked, by the variables service; `name` for all its
        // values, `name.key` for one
        params.optString("variable").takeIf { it.isNotEmpty() }?.let { written ->
            val (name, key) = if ('.' in written) written.substringBeforeLast('.') to written.substringAfterLast('.') else written to null
            val result = Coordinator(context).processUserAction("variables.evaluate", buildMap {
                put("name", name)
                key?.let { put("value", it) }
                put("at", (params.optJSONArray("at")?.let { JsonUtils.toList(it) }
                    ?: return OperationResult.error(s.shared("service_error_reading_param").format("at"))))
            })
            return if (result.isSuccess) OperationResult.success(result.data ?: emptyMap()) else OperationResult.error(result.error ?: "")
        }
        val selection = try {
            EntrySelection.fromJson(params.optJSONObject("selection")
                ?: return OperationResult.error(s.shared("service_error_reading_param").format("selection"))) { s.shared(it) }
        } catch (e: IllegalArgumentException) {
            return OperationResult.error(e.message ?: s.shared("service_error_reading_param").format("selection"))
        }
        selection.problem(views = true) { s.shared(it) }?.let { return OperationResult.error(it) }
        selection.unordered { s.shared(it) }?.let { return OperationResult.error(it) }
        if (selection.target.kind !in app.treelune.core.terms.TermFields.SOURCES) {
            return OperationResult.error(s.shared("service_error_reading_source").format(selection.target.kind.name))
        }
        // One instant, or several read in one go
        val instants = params.optJSONArray("at")?.let { array ->
            (0 until array.length()).map { (array.opt(it) as? Number)?.toLong() ?: return OperationResult.error(s.shared("service_error_reading_param").format("at")) }
        }
        val reference = (params.opt("reference") as? Number)?.toLong()
        if (instants == null && reference == null) return OperationResult.error(s.shared("service_error_reading_param").format("reference"))
        val reduction = Reduction.entries.firstOrNull { it.name == params.optString("reduction") }
            ?: return OperationResult.error(s.shared("service_error_reading_reduction").format(
                params.optString("reduction"), Reduction.entries.joinToString(", ") { it.name }))
        // A source deleted since is an answer, not an error: whoever reads decides what it means.
        // A read that fails is an error, never taken for a deletion
        when (sourceGone(selection.target)) {
            null -> return OperationResult.error(s.shared("service_error_reading_source_unread"))
            true -> {
                val gone = failure(ReadingResult.Failure(FailureReason.SOURCE_NOT_FOUND, null))
                return OperationResult.success(if (instants == null) gone else mapOf("values" to instants.map { mapOf("at" to it) + gone }))
            }
            false -> {}
        }
        // One entry read is the only entry of its reading, in its tool; a tool's are those its filters keep
        val entry = if (selection.target.kind == ReferenceKind.ENTRY) {
            app.treelune.core.database.AppDatabase.getDatabase(context).toolDataDao().getById(selection.target.id!!)
                ?.let { app.treelune.core.services.ToolDataEntries.toMap(it) }
                ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(selection.target.id))
        } else null
        // A view: its fields, its rows computed at each read (core/views)
        val view = selection.view?.let { name ->
            try { app.treelune.core.views.Views.of(selection.target, name, context, s) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { return OperationResult.error(e.message ?: "") }
        }
        view?.let { app.treelune.core.views.Views.periodProblem(it, selection, s) }?.let { return OperationResult.error(it) }
        val toolInstanceId = entry?.get("tool_instance_id") as? String ?: selection.target.id!!
        val fields = view?.fields ?: ToolFields.readable(toolInstanceId, context, s)
        // The computed fields the value and the groups are read of: those alone are computed, at the instant read
        val computed = if (view != null) emptySet() else app.treelune.core.fields.ComputedFields.named(listOf(params.optString("field"), params.optJSONObject("group")?.optString("field")))
        val config = if (computed.isEmpty()) null else app.treelune.core.database.AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(toolInstanceId)?.let { org.json.JSONObject(it.config_json) }
        suspend fun entries(toolInstanceId: String, filters: org.json.JSONArray, at: Long, ordered: EntrySelection = selection, enough: ((List<Map<String, Any?>>) -> Boolean)? = null): List<Map<String, Any?>> = when {
            entry != null -> if (config == null) listOf(entry) else app.treelune.core.fields.ComputedFields.add(listOf(entry), config, computed, context, at)
            view != null -> {
                val (start, end) = selection.period.instants(TimeResolver.at(at))
                app.treelune.core.views.ViewRows.read(context, view, toolInstanceId, selection, start, end, filters, at, s, enough)
            }
            else -> readEntries(toolInstanceId, filters, at, ordered, computed)
        }

        val path = params.optString("field").takeIf { it.isNotEmpty() }
        val field = path?.let { fields[it] ?: return OperationResult.error(
            s.shared("service_error_filter_unknown_field").format(it, fields.keys.joinToString(", "))) }
        if (reduction !in Reduction.forField(field)) {
            return OperationResult.error(s.shared("service_error_reading_reduction_type").format(
                reduction.name, field?.type?.name ?: "-", Reduction.forField(field).joinToString(", ") { it.name }))
        }
        val group = try {
            params.optJSONObject("group")?.let { ReadingGroup.fromJson(it) { key -> s.shared(key) } }
        } catch (e: IllegalArgumentException) {
            return OperationResult.error(e.message ?: "")
        }
        // A streak of rows: its condition beside it, the row's value on its left; a group's streak is the group's own
        val rowWhile = params.optJSONObject(app.treelune.core.reading.Streaks.WHILE)
        app.treelune.core.reading.Streaks.problem(reduction, rowWhile, group) { s.shared(it) }?.let { return OperationResult.error(it) }
        val streak = rowWhile?.let { Condition.fromJson(ReadingGroup.keepCondition(it), "", { key -> s.shared(key) }) }
        val value = field.takeIf { reduction != Reduction.COUNT } ?: FieldReading.COUNT_FIELD
        group?.problem(fields, value) { s.shared(it) }?.let { return OperationResult.error(it) }
        if (group != null && GroupedReading.needsStart(group) && selection.period.start == null) {
            return OperationResult.error(s.shared("reading_error_group_start"))
        }
        val keep = group?.keepCondition()?.let { Condition.fromJson(it, "", { key -> s.shared(key) }) }
        val groupWhile = group?.whileCondition()?.let { Condition.fromJson(it, "", { key -> s.shared(key) }) }
        val ifNone = params.optString(app.treelune.core.terms.Term.IF_NONE).takeIf { it.isNotEmpty() }?.let { given ->
            app.treelune.core.terms.Term.IfNone.entries.firstOrNull { it.name == given }
                ?: return OperationResult.error(s.shared("reading_error_if_none_value").format(given, app.treelune.core.terms.Term.IfNone.entries.joinToString(", ") { it.name }))
        }
        app.treelune.core.terms.Term.ifNoneProblem(ifNone, field, reduction, group != null) { s.shared(it) }?.let { return OperationResult.error(it) }

        // The values a condition compares with, read once at the instant
        suspend fun rightOf(condition: Condition?, at: Long): List<Any?>? = condition?.right?.map { side ->
            when (val read = TermReader(context).read((side as Condition.Side.Of).term, at)) {
                is TermReader.Read.Value -> read.value
                is TermReader.Read.Failed -> throw IllegalStateException(s.shared("reading_error_group_keep").format(read.message))
            }
        }

        /** Whether a row holds the streak's condition, its right side read at [at]; null for a reading that is no streak of rows. */
        suspend fun streakAt(at: Long): ((Map<String, Any?>) -> Boolean)? {
            val right = rightOf(streak, at) ?: return null
            val calendar = TimeResolver.at(at)
            return { row -> ConditionJudge.holds(field!!, streak!!.op, FieldReading.valueAt(row, path!!), right, calendar) { s.shared(it) } == true }
        }

        /** The entries of one instant's period reduced: grouped, or all at once, a streak counted by [holds]. */
        suspend fun reduced(rows: List<Map<String, Any?>>, at: Long, holds: ((Map<String, Any?>) -> Boolean)?): ReadingResult {
            // No entry, and the term says what that is worth: the instant read at
            if (ifNone == app.treelune.core.terms.Term.IfNone.NOW && rows.isEmpty()) return ReadingResult.Value(at, field!!)
            val calendar = TimeResolver.at(at)
            if (group == null) {
                return if (holds == null) FieldReading.reduce(rows, path, field, reduction, at, calendar)
                    else ReadingResult.Value(app.treelune.core.reading.Streaks.count(rows, holds), FieldReading.COUNT_FIELD)
            }
            val (start, end) = selection.period.instants(calendar)
            val right = rightOf(keep, at)
            val whileRight = rightOf(groupWhile, at)
            return GroupedReading.reduce(rows, path, field, reduction, group, fields.getValue(group.field),
                GroupedReading.listed(group, fields.getValue(group.field), start, end ?: at, calendar), calendar,
                { v -> ConditionJudge.holds(value, keep!!.op, v, right!!, calendar) { s.shared(it) } == true }, at,
                { v -> ConditionJudge.holds(value, groupWhile!!.op, v, whileRight!!, calendar) { s.shared(it) } == true })
        }

        /** The reading at one instant, its own entries read: a streak's read no further than the first that breaks it. */
        suspend fun readAt(at: Long): ReadingResult {
            val holds = streakAt(at)
            val rows = entries(toolInstanceId, selection.storedFilters(fields, TimeResolver.at(at)) { s.shared(it) }, at,
                enough = if (holds == null) null else { read -> !read.all(holds) })
            return reduced(rows, at, holds)
        }

        if (instants == null) {
            return try {
                OperationResult.success(result(readAt(reference!!)))
            } catch (e: IllegalArgumentException) {
                OperationResult.error(e.message ?: "")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                OperationResult.error(e.message ?: "")
            }
        }

        // Several instants: the filters on values are the same at each when none holds a relative
        // date, and the entries of every period are then read at once, each instant keeping those
        // its own period takes. A relative date written in a filter: the entries the other filters
        // keep read at once, that filter judged at each instant in memory, as a view's rows are
        // (RowsReading), rather than a read per instant — a variable's series of 180 days read
        // 180 times. Otherwise each instant reads its own
        // A computed field that follows the instant (an age) is computed at each, its entries read there;
        // an order by one is of each instant too
        val byMove = selection.filtersByMove()
        val moves = app.treelune.core.fields.ComputedFields.orderMoves(selection.sort, toolInstanceId, context) || (config != null && app.treelune.core.fields.ComputedFields.moves(config, computed))
        val together = entry == null && app.treelune.core.selection.SharedRead.pays(selection, instants.size)
        val values = try {
            // A view moves with the instant too: its rows are computed at it (a series' last step).
            // In memory, the rows keep the order the base gave them: no sort of its own there
            if (!moves && selection.filtersMove && byMove != null && view == null && together) {
                val (fixed, moving) = byMove
                val shared = app.treelune.core.selection.SharedRead.of(selection.period, instants)
                val rows = entries(toolInstanceId, selection.copy(period = shared.union, filters = fixed).storedFilters(fields, TimeResolver.at(instants.first())) { s.shared(it) }, instants.first(), selection.copy(limit = null))
                val judged = selection.copy(period = app.treelune.core.selection.EntryPeriod(), filters = moving, sort = emptyList())
                instants.mapIndexed { i, at -> at to reduced(app.treelune.core.views.RowsReading.selected(shared.at(i, rows), judged, fields, TimeResolver.at(at)) { s.shared(it) }, at, streakAt(at)) }
            } else if (moves || selection.filtersMove || view != null || (selection.limit != null && !together)) {
                instants.map { at -> at to readAt(at) }
            } else {
                val shared = app.treelune.core.selection.SharedRead.of(selection.period, instants)
                val rows = entries(toolInstanceId, selection.copy(period = shared.union).storedFilters(fields, TimeResolver.at(instants.first())) { s.shared(it) }, instants.first(), selection.copy(limit = null))
                instants.mapIndexed { i, at -> at to reduced(shared.at(i, rows, selection.limit), at, streakAt(at)) }
            }
        } catch (e: IllegalArgumentException) {
            return OperationResult.error(e.message ?: "")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            return OperationResult.error(e.message ?: "")
        }
        return OperationResult.success(mapOf(
            "field" to JsonUtils.toMap((group?.let { ReadingGroup.resultField(value, it.reduction) } ?: value).toJson()),
            "values" to values.map { (at, result) -> mapOf("at" to at) + result(result).filterKeys { it != "field" } }
        ))
    }

    /**
     * The entries of [toolInstanceId] the stored [filters] keep, in [selection]'s order and count,
     * a filter's variable or reading read at [at] (FilterTerms), with their [computed] fields.
     *
     * @throws IllegalStateException when they cannot be read
     */
    private suspend fun readEntries(toolInstanceId: String, filters: org.json.JSONArray, at: Long, selection: EntrySelection, computed: Set<String>): List<Map<String, Any?>> {
        val entries = Coordinator(context).processUserAction("tool_data.get", mapOf(
            "tool_instance_id" to toolInstanceId,
            "filters" to JsonUtils.toList(filters),
            "reference" to at,
            app.treelune.core.fields.ComputedFields.KEY to computed.toList()
        ) + selection.orderParams())
        if (!entries.isSuccess) throw IllegalStateException(entries.error ?: "")
        return (entries.data?.get("entries") as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<String, Any?>>()
    }

    /** A result as data: its value with its field, or its failure. */
    private fun result(result: ReadingResult): Map<String, Any> = when (result) {
        is ReadingResult.Value -> mapOf("value" to result.value, "field" to JsonUtils.toMap(result.field.toJson()))
        is ReadingResult.Failure -> failure(result)
    }

    /** Whether the tool instance or the entry read was deleted; null when that cannot be read. */
    private suspend fun sourceGone(source: app.treelune.core.selection.Reference): Boolean? {
        val result = Coordinator(context).processUserAction("references.names", mapOf("references" to listOf(JsonUtils.toMap(source.toJson()))))
        if (!result.isSuccess) return null
        return ((result.data?.get("references") as? List<*>)?.firstOrNull() as? Map<*, *>)?.get("deleted") as? Boolean
    }

    /** A failure as data, with its words for whoever shows it. */
    private fun failure(failure: ReadingResult.Failure): Map<String, Any> = mapOf("failure" to mapOf(
        "reason" to failure.reason.name,
        "field" to failure.field,
        "entries" to failure.entries,
        "message" to when (failure.reason) {
            FailureReason.NO_ENTRY -> s.shared("reading_failure_no_entry").format(failure.field ?: "")
            FailureReason.MISSING_VALUE -> s.shared("reading_failure_missing_value").format(failure.entries.size, failure.field ?: "")
            FailureReason.SOURCE_NOT_FOUND -> s.shared("reading_failure_source_not_found")
        }
    ))

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "read", "series" -> s.shared("action_verbalize_readings_read")
            else -> s.shared("action_verbalize_unknown")
        }
    }
}

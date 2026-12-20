package app.treelune.tools.statistics

import android.content.Context
import app.treelune.core.conditions.AppConditionSources
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.fields.ComputedFields
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.SortKey
import app.treelune.core.fields.ToolFields
import app.treelune.core.reading.FieldReading
import app.treelune.core.reading.FailureReason
import app.treelune.core.reading.ReadingResult
import app.treelune.core.reading.Reduction
import app.treelune.core.selection.Edge
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.PeriodType
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.services.ToolDataEntries
import app.treelune.core.strings.Strings
import app.treelune.core.terms.Term
import app.treelune.core.terms.TermFields
import app.treelune.core.utils.JsonUtils
import app.treelune.core.variables.VariableSeries
import app.treelune.core.views.RowsReading
import app.treelune.core.views.ViewRows
import app.treelune.core.views.Views
import org.json.JSONObject

/**
 * The table a question is put to: a line per step, moment or entry, a column per data.
 *
 * @property at The instant of each line: a step's end, a moment, an entry's date; null for a line without a date
 * @property ids The entry each line is, or is opened by; null for a step
 * @property columns The values of each data, by key, as stored, null where there is none
 */
class Table(val at: List<Long?>, val ids: List<String?>, val columns: Map<String, List<Any?>>) {
    val size: Int get() = at.size
    /** Whether its lines follow one another in time. */
    val inTime: Boolean get() = at.all { it != null }
}

/**
 * Reads the tables of a Statistics tool, computed at each reading and stored nowhere, through the
 * core's own doors: `readings.read` and `variables.evaluate` at several instants, `tool_data.get`,
 * a tool's views. It knows no other tool type.
 *
 * - A step (a day, a week, a month): each data read over the step, a reading without a period of
 *   its own reading the step. Only the steps over: the one going on would be read half done. A
 *   step without a value is worth what its data says (Followed.Empty), from the data's first entry
 *   on: before it, nothing was noted yet, which is never zero.
 * - A window: a line per entry of one of the data, whose fields are the entry's own; every other
 *   data read over the window, relative to that moment. A window not over yet makes no line.
 * - An entry: the fields of the entry, and those of the entry its Reference field designates.
 * - An entry designated: what the entries designating it give, reduced, and its own fields.
 *
 * @throws IllegalStateException from each read when a source cannot be read, with what to say
 */
class Tables(private val context: Context, private val config: JSONObject, private val now: Long) {

    private val s = Strings.`for`(tool = "statistics", context = context)
    private val coordinator = Coordinator(context)
    private val calendar = TimeResolver.at(now)
    private val sources = AppConditionSources(context, null)

    val followed: List<Followed> = try { Followed.all(config, s::shared) } catch (e: IllegalArgumentException) { throw IllegalStateException(e.message) }
    private val byKey = followed.associateBy { it.key }
    private val period = try { Followed.period(config, s::shared) } catch (e: IllegalArgumentException) { throw IllegalStateException(e.message) }

    private fun data(key: String): Followed = byKey[key] ?: throw IllegalStateException(s.tool("error_unknown_data").format(key, followed.joinToString(", ") { it.name }))

    /** The field the values of [data] are of, named as the data. */
    suspend fun field(data: Followed): FieldDefinition {
        val field = try {
            TermFields.of(data.term, data.name, { s.shared(it) }, sources::targetFields, sources::variableField)
        } catch (e: IllegalArgumentException) {
            throw IllegalStateException(e.message)
        } ?: throw IllegalStateException(s.tool("error_term").format(data.name))
        return field.copy(name = data.key, displayName = data.name, description = null)
    }

    /** The fields of every data that reads, by key; why each other does not, in [failed]. */
    suspend fun fields(failed: MutableMap<String, String> = mutableMapOf()): Map<String, FieldDefinition> = followed.mapNotNull { data ->
        try {
            data.key to field(data)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            failed[data.key] = e.message ?: ""
            null
        }
    }.toMap()

    /** The table of the data [keys] over [lines]. */
    suspend fun read(lines: Lines, keys: Collection<String>): Table = when (lines.unit) {
        LineUnit.DAY -> steps(PeriodType.DAY, keys)
        LineUnit.WEEK -> steps(PeriodType.WEEK, keys)
        LineUnit.MONTH -> steps(PeriodType.MONTH, keys)
        LineUnit.WINDOW -> windows(lines, keys)
        LineUnit.ENTRY -> entries(lines, keys)
        LineUnit.DESIGNATED -> designated(lines, keys)
    }

    // -----------------------------------------------------------------------------------------
    // Steps
    // -----------------------------------------------------------------------------------------

    private suspend fun steps(unit: PeriodType, keys: Collection<String>): Table {
        val (start, end) = period.instants(calendar)
        val from = start ?: keys.mapNotNull { firstEntry(data(it)) }.minOrNull() ?: throw IllegalStateException(s.tool("error_period_start"))
        val instants = over(unit, from, end, calendar, now)
        if (instants.size > MAX_STEPS) throw IllegalStateException(s.tool("error_steps").format(MAX_STEPS))
        return Table(instants, instants.map { null }, keys.associateWith { key ->
            // Several questions read the same steps of the same data: once for them all
            read.getOrPut(Triple(key, unit, instants.firstOrNull())) { stepped(data(key), unit, instants) }
        })
    }

    private val read = mutableMapOf<Triple<String, PeriodType, Long?>, List<Any?>>()

    /** The values of [data] at each step of [unit] ending at [instants], which follow one another, a step without any worth what the data says. */
    suspend fun stepped(data: Followed, unit: PeriodType, instants: List<Long>): List<Any?> {
        if (instants.isEmpty()) return emptyList()
        val step = EntryPeriod(TimePoint.Relative(unit, 0, Edge.START), TimePoint.Relative(unit, 0, Edge.END))
        val read = at(data, instants, step)
        // What its entries began with: noted before the first step, every step counts
        val begun = firstEntry(data)
        val first = if (begun != null) instants.indexOfFirst { it >= begun } else read.indexOfFirst { it is Cell.Value }
        if (first < 0) return instants.map { null }
        return filled(read, first, data, field(data), (unitDays(unit)))
    }

    private fun unitDays(unit: PeriodType) = when (unit) { PeriodType.WEEK -> 7; PeriodType.MONTH -> 30; else -> 1 }

    /** What reading one data at one instant gives. */
    private sealed interface Cell {
        data class Value(val value: Any) : Cell
        /** Nothing noted */
        data object Nothing : Cell
        /** Noted, but not to be computed: an entry without the field */
        data object Unknown : Cell
    }

    /** [data] read at each of [instants], over [within] when its reading has no period of its own. */
    private suspend fun at(data: Followed, instants: List<Long>, within: EntryPeriod): List<Cell> {
        val term = data.term
        val result = when (term) {
            is Term.Variable -> coordinator.processUserAction("variables.evaluate", mapOf("variable_id" to term.id, "value" to term.value, "at" to instants))
            is Term.Reading -> coordinator.processUserAction("readings.read", bounded(term, within).params() + ("at" to instants))
            else -> throw IllegalStateException(s.tool("error_term").format(data.name))
        }
        if (!result.isSuccess) throw IllegalStateException(s.tool("error_read").format(data.name, result.error ?: ""))
        val values = if (term is Term.Variable) ((result.data?.get("results") as? List<*>)?.singleOrNull() as? Map<*, *>)?.get("values") as? List<*>
            else result.data?.get("values") as? List<*>
        val cells = values.orEmpty().map { it as Map<*, *> }.map { value ->
            (value["failure"] as? Map<*, *>)?.let { failure ->
                val reasons = listOfNotNull(failure["reason"]) + (failure["causes"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("reason") }
                if (reasons.isNotEmpty() && reasons.all { it == FailureReason.NO_ENTRY.name }) Cell.Nothing else Cell.Unknown
            } ?: value["value"]?.let { Cell.Value(it) } ?: Cell.Nothing
        }
        // A sum and a count of no entry are 0: whether anything was noted is asked apart
        if (term !is Term.Reading || term.group != null || term.reduction !in setOf(Reduction.SUM, Reduction.COUNT)) return cells
        if (term.reduction == Reduction.COUNT) return cells.map { if ((it as? Cell.Value)?.let { v -> (v.value as Number).toInt() == 0 } == true) Cell.Nothing else it }
        val counted = coordinator.processUserAction("readings.read", bounded(Term.Reading(term.selection, null, Reduction.COUNT), within).params() + ("at" to instants))
        if (!counted.isSuccess) throw IllegalStateException(s.tool("error_read").format(data.name, counted.error ?: ""))
        val counts = (counted.data?.get("values") as? List<*>).orEmpty().map { ((it as Map<*, *>)["value"] as? Number)?.toInt() ?: 0 }
        return cells.mapIndexed { i, cell -> if (cell is Cell.Value && counts[i] == 0) Cell.Nothing else cell }
    }

    private fun bounded(term: Term.Reading, within: EntryPeriod): Term.Reading =
        if (term.selection.period.isEmpty) term.copy(selection = term.selection.copy(period = within)) else term

    /** [cells] as values, from [first] on, a step where nothing was noted worth what [data] says. */
    private fun filled(cells: List<Cell>, first: Int, data: Followed, field: FieldDefinition, days: Int): List<Any?> {
        var last: Any? = null
        var lastAt = -1
        return cells.mapIndexed { i, cell ->
            if (i < first) return@mapIndexed null
            when (cell) {
                is Cell.Value -> cell.value.also { last = it; lastAt = i }
                Cell.Unknown -> null
                Cell.Nothing -> when (data.empty) {
                    Followed.Empty.UNKNOWN -> null
                    Followed.Empty.ZERO -> zero(field)
                    Followed.Empty.LAST -> last?.takeIf { data.limit == null || (i - lastAt) * days <= data.limit }
                    Followed.Empty.VALUE -> Kinds.number(data.normal, field, calendar)?.let { if (field.type == FieldType.TIME) data.normal else it }
                }
            }
        }
    }

    private val firsts = mutableMapOf<String, Long?>()

    /** When the first entry [data] reads was dated; null for a variable, whose entries are not its own, and without any. */
    private suspend fun firstEntry(data: Followed): Long? {
        val term = data.term as? Term.Reading ?: return null
        if (term.selection.target.kind == ReferenceKind.VARIABLE) return null
        return firsts.getOrPut(data.key) {
            val whole = term.selection.copy(period = EntryPeriod(), limit = null)
            val result = coordinator.processUserAction("readings.read", Term.Reading(whole, TIMESTAMP, Reduction.MIN).params() + ("reference" to now))
            (result.data?.get("value") as? Number)?.toLong()
        }
    }

    // -----------------------------------------------------------------------------------------
    // Windows
    // -----------------------------------------------------------------------------------------

    private suspend fun windows(lines: Lines, keys: Collection<String>): Table {
        val opening = reading(data(lines.of!!))
        val from = lines.fromTime?.let { calendar.minuteOfDay(it) }
        val to = lines.toTime?.let { calendar.minuteOfDay(it) }
        val moments = entriesOf(opening.selection, period).mapNotNull { entry -> (entry[TIMESTAMP] as? Number)?.toLong()?.let { it to entry } }
            .filter { (at, _) -> from == null || to == null || calendar.minuteOfDay(calendar.timeOf(at))!!.let { if (from <= to) it in from..to else it >= from || it <= to } }
            .filter { (at, _) -> closed(lines.window, at) }
            .sortedBy { it.first }
        val instants = moments.map { it.first }
        return Table(instants, moments.map { it.second["id"] as? String }, keys.associateWith { key ->
            val data = data(key)
            val term = data.term as? Term.Reading
            // The entry's own value, for a data of the same entries; the window's otherwise
            if (term?.field != null && term.selection.target == opening.selection.target && term.selection.view == opening.selection.view) own(term, moments.map { it.second })
            else over(data, instants, lines.window)
        })
    }

    /** Whether the window [window] opened at [at] is over now. */
    fun closed(window: EntryPeriod, at: Long): Boolean = window.instants(TimeResolver.at(at)).second!! < now

    /**
     * [data] read over the window [window] of each of [instants]: nothing noted is zero for a count or a
     * sum, and no value otherwise; before the data's first entry, nothing is known. A variable is
     * read at the moment itself.
     */
    suspend fun over(data: Followed, instants: List<Long>, window: EntryPeriod): List<Any?> {
        if (instants.isEmpty()) return emptyList()
        val begun = firstEntry(data)
        val field = field(data)
        val counted = (data.term as? Term.Reading)?.reduction in setOf(Reduction.SUM, Reduction.COUNT)
        return at(data, instants, window).mapIndexed { i, cell ->
            when {
                cell is Cell.Value -> cell.value
                cell == Cell.Nothing && counted && begun != null && instants[i] >= begun -> zero(field)
                else -> null
            }
        }
    }

    private fun zero(field: FieldDefinition): Any = when (field.type) {
        FieldType.BOOLEAN -> false
        FieldType.DURATION -> 0L
        else -> 0.0
    }

    // -----------------------------------------------------------------------------------------
    // Entries
    // -----------------------------------------------------------------------------------------

    private fun reading(data: Followed): Term.Reading = (data.term as? Term.Reading)?.takeIf { it.selection.target.kind == ReferenceKind.TOOL_INSTANCE }
        ?: throw IllegalStateException(s.tool("error_not_entries").format(data.name))

    /** The entries of [selection], or the rows of its view, within [period] when they have a date, as entries are given. */
    private suspend fun entriesOf(selection: EntrySelection, period: EntryPeriod): List<Map<String, Any?>> {
        val id = selection.target.id!!
        val view = selection.view?.let { Views.of(selection.target, it, context, s) }
        val fields = view?.fields ?: ToolFields.readable(id, context, s)
        val read = selection.copy(period = if (TIMESTAMP in fields) period else EntryPeriod(), limit = null, sort = if (TIMESTAMP in fields) listOf(SortKey(TIMESTAMP, true)) else emptyList())
        val filters = read.storedFilters(fields, calendar) { s.shared(it) }
        if (view != null) return read.period.instants(calendar).let { (start, end) -> ViewRows.read(context, view, id, read, start, end, filters, now, s) }
        val result = coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to id, "filters" to JsonUtils.toList(filters), "reference" to now,
            ComputedFields.KEY to ComputedFields.named(fields.keys).toList()) + read.orderParams())
        if (!result.isSuccess) throw IllegalStateException(result.error ?: s.shared("service_error_operation_failed"))
        @Suppress("UNCHECKED_CAST")
        return (result.data?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<String, Any?>>()
    }

    /** The field of [term] in each of [entries], null in those its own filters leave out. */
    private suspend fun own(term: Term.Reading, entries: List<Map<String, Any?>>): List<Any?> {
        val kept = kept(term.selection, entries)
        return entries.map { entry -> if (entry["id"] in kept) FieldReading.valueAt(entry, term.field!!) else null }
    }

    /** The ids of those of [entries] the filters of [selection] keep. */
    private suspend fun kept(selection: EntrySelection, entries: List<Map<String, Any?>>): Set<Any?> {
        if (selection.filters.length() == 0) return entries.map { it["id"] }.toSet()
        // Judged by the base, which alone reads a variable or a reading on a filter's right
        return entriesOf(selection, EntryPeriod()).map { it["id"] }.toSet()
    }

    private suspend fun entries(lines: Lines, keys: Collection<String>): Table {
        val main = reading(data(lines.of!!))
        val rows = entriesOf(main.selection, period)
        val at = rows.map { (it[TIMESTAMP] as? Number)?.toLong() }
        return Table(at, rows.map { it["id"] as? String }, keys.associateWith { key ->
            val data = data(key)
            if (data.term is Term.Variable) {
                // A variable has a value at an instant alone
                if (at.any { it == null }) throw IllegalStateException(s.tool("error_variable_undated").format(data.name))
                return@associateWith over(data, at.filterNotNull(), EntryPeriod())
            }
            val term = valued(data)
            if (term.selection.target == main.selection.target && term.selection.view == main.selection.view) return@associateWith own(term, rows)
            // Through the Reference field that leads to its tool
            val target = term.selection.target.id!!
            val leading = fieldsOf(main.selection).filter { (_, field) -> field.type == FieldType.REFERENCE && leads(field, target) }
            val path = leading.keys.singleOrNull() ?: throw IllegalStateException(s.tool(if (leading.isEmpty()) "error_no_reference" else "error_several_references").format(data.name, data(lines.of).name))
            val followed = entriesOf(term.selection, EntryPeriod()).associateBy { it["id"] }
            rows.map { row -> ReferenceTarget.referencesOf(FieldReading.valueAt(row, path)).singleOrNull()?.let { followed[it.id] }?.let { FieldReading.valueAt(it, term.field!!) } }
        })
    }

    private suspend fun fieldsOf(selection: EntrySelection): Map<String, FieldDefinition> = ToolFields.ofTarget(selection.target, selection.view, context, s)

    /** Whether [field], a Reference, is declared to designate entries of the tool [toolId]. */
    private fun leads(field: FieldDefinition, toolId: String): Boolean =
        ReferenceTarget.fromConfig(field.config).let { ReferenceKind.ENTRY in it.kinds && toolId in it.toolInstances }

    /** The reading of [data], refused when it reads no field of an entry: a count says nothing of one. */
    private fun valued(data: Followed): Term.Reading = reading(data).also { if (it.field == null) throw IllegalStateException(s.tool("error_count_entry").format(data.name)) }

    private suspend fun designated(lines: Lines, keys: Collection<String>): Table {
        val main = reading(data(lines.of!!))
        val path = lines.reference!!
        val reference = fieldsOf(main.selection)[path]?.takeIf { it.type == FieldType.REFERENCE } ?: throw IllegalStateException(s.tool("error_reference_gone").format(path, data(lines.of).name))
        val designating = entriesOf(main.selection.copy(filters = org.json.JSONArray()), period)
        // Each entry designated, once, in the order first designated
        val byId = linkedMapOf<String, MutableList<Map<String, Any?>>>()
        designating.forEach { row -> ReferenceTarget.referencesOf(FieldReading.valueAt(row, path)).filter { it.kind == ReferenceKind.ENTRY }.mapNotNull { it.id }.distinct().forEach { byId.getOrPut(it) { mutableListOf() } += row } }
        val ids = byId.keys.toList()
        return Table(ids.map { null }, ids, keys.associateWith { key ->
            val data = data(key)
            val term = reading(data)
            when {
                term.selection.target == main.selection.target && term.selection.view == main.selection.view -> {
                    if (term.group != null || term.reduction == Reduction.STREAK) throw IllegalStateException(s.tool("error_grouped").format(data.name))
                    val kept = kept(term.selection, designating)
                    val fields = fieldsOf(term.selection)
                    ids.map { id ->
                        val rows = byId.getValue(id).filter { it["id"] in kept }.let { rows -> app.treelune.core.fields.EntrySort.ordered(rows, term.selection.sort, fields, calendar) }
                        (FieldReading.reduce(rows, term.field, term.field?.let { fields[it] }, term.reduction, now, calendar) as? ReadingResult.Value)?.value
                    }
                }
                leads(reference, term.selection.target.id!!) -> {
                    val own = entriesOf(valued(data).selection, EntryPeriod()).associateBy { it["id"] }
                    ids.map { id -> own[id]?.let { FieldReading.valueAt(it, term.field!!) } }
                }
                else -> throw IllegalStateException(s.tool("error_no_reference").format(data.name, data(lines.of).name))
            }
        })
    }

    /** The lines [data] is summed up over on its own: the days, or its entries when they have no date. */
    suspend fun natural(data: Followed): Lines {
        val selection = (data.term as? Term.Reading)?.selection?.takeIf { it.target.kind == ReferenceKind.TOOL_INSTANCE } ?: return Lines(LineUnit.DAY)
        return if (TIMESTAMP in fieldsOf(selection)) Lines(LineUnit.DAY) else Lines(LineUnit.ENTRY, data.key)
    }

    // -----------------------------------------------------------------------------------------
    // What the screen offers as lines
    // -----------------------------------------------------------------------------------------

    /** A line a question may be put over beside the steps, what it is called, and whether its entries have a date to open a window. */
    data class Offered(val lines: Lines, val label: String, val dated: Boolean)

    /** The tools the data read, and what their Reference fields lead to, each once, by its own name. */
    suspend fun offered(): List<Offered> {
        val tools = AppDatabase.getDatabase(context).toolInstanceDao()
        suspend fun name(id: String) = tools.getToolInstanceById(id)?.let { JSONObject(it.config_json).optString("name") } ?: id
        val firsts = followed.filter { (it.term as? Term.Reading)?.selection?.target?.kind == ReferenceKind.TOOL_INSTANCE }
            .distinctBy { (it.term as Term.Reading).selection.let { selection -> selection.target.id to selection.view } }
        return firsts.flatMap { data ->
            val selection = (data.term as Term.Reading).selection
            val fields = try { fieldsOf(selection) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { return@flatMap emptyList() }
            listOf(Offered(Lines(LineUnit.ENTRY, data.key), name(selection.target.id!!), TIMESTAMP in fields)) +
                fields.filter { (_, field) -> field.type == FieldType.REFERENCE && ReferenceKind.ENTRY in ReferenceTarget.fromConfig(field.config).kinds }.map { (path, field) ->
                    val led = ReferenceTarget.fromConfig(field.config).toolInstances.singleOrNull()?.let { name(it) }
                    Offered(Lines(LineUnit.DESIGNATED, data.key, path), led ?: field.displayName, false)
                }
        }
    }

    companion object {
        const val TIMESTAMP = "timestamp"

        /** The most steps read: ten years of days. */
        const val MAX_STEPS = 3700

        /** The last instants of the steps of [unit] from the one holding [from] to the one holding [end], those not over at [now] left out. */
        fun over(unit: PeriodType, from: Long, end: Long?, calendar: TimeResolver, now: Long): List<Long> =
            VariableSeries.instants(from, end, now, unit, calendar).filter { it < now }
    }
}

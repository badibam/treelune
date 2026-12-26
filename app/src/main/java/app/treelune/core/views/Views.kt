package app.treelune.core.views

import android.content.Context
import androidx.sqlite.db.SimpleSQLiteQuery
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.fields.EntryFilter
import app.treelune.core.fields.EntryFilters
import app.treelune.core.fields.EntrySort
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FilterTerms
import app.treelune.core.fields.SortKey
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.services.ToolDataEntries
import app.treelune.core.strings.StringsContext
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.variables.VariableSeries
import org.json.JSONArray
import org.json.JSONObject

/**
 * The views of the app, found by a selection's target and its `view` (View): a variable's series,
 * [SERIES]; a tool's, by its type's declaration (ToolTypeContract.views).
 */
object Views {

    /** A variable's series, the one view a variable has (VariableSeries). */
    const val SERIES = "series"

    /**
     * The view [name] of [target].
     *
     * @throws IllegalStateException when the target has no view of that name, is gone, or the
     *   view cannot be opened, with what to say
     */
    suspend fun of(target: Reference, name: String, context: Context, s: StringsContext): View = when (target.kind) {
        ReferenceKind.VARIABLE -> {
            if (name != SERIES) throw IllegalStateException(s.shared("selection_problem_view_unknown").format(name, SERIES))
            VariableSeries.view(context, target.id!!, s)
        }
        ReferenceKind.TOOL_INSTANCE -> {
            val tool = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(target.id!!)
                ?: throw IllegalStateException(s.shared("service_error_tool_instance_not_found"))
            val declared = ToolTypeManager.getToolType(tool.tooltype)?.views().orEmpty()
            val view = declared.firstOrNull { it.name == name }
                ?: throw IllegalStateException(s.shared("selection_problem_view_unknown").format(name, declared.joinToString(", ") { it.name }.ifEmpty { "-" }))
            // Its fields are named in its own tool type's words, whoever reads it
            view.open(context, tool.id, JSONObject(tool.config_json), app.treelune.core.strings.Strings.`for`(tool = tool.tooltype, context = context))
        }
        else -> throw IllegalStateException(s.shared("selection_problem_view_target").format(target.kind.name))
    }

    /** Why [view] cannot be read over the period of [selection], which names it; null when it can. */
    fun periodProblem(view: View, selection: EntrySelection, s: StringsContext): String? = when (view.period) {
        // Rows without a date of their own: a period would keep none or all
        ViewPeriod.NONE -> if (selection.period.isEmpty) null else s.shared("reading_error_view_period").format(selection.view)
        // Its rows have no first one: « the whole history » means nothing
        ViewPeriod.NEEDS_START -> if (selection.period.start != null) null else s.shared("reading_error_series_start")
        ViewPeriod.OPTIONAL -> null
    }

    /** The default order of the view [name] of [target]; null when it has none of that name, which its reading then refuses. */
    suspend fun defaultSort(target: Reference, name: String, context: Context): List<SortKey>? = when (target.kind) {
        ReferenceKind.VARIABLE -> if (name == SERIES) VariableSeries.DEFAULT_SORT else null
        ReferenceKind.TOOL_INSTANCE -> AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(target.id!!)
            ?.let { ToolTypeManager.getToolType(it.tooltype) }?.views()?.firstOrNull { it.name == name }?.defaultSort
        else -> null
    }

    /**
     * The row [reference] designates (a ROW: its thing, view and row), as its view gives it now;
     * null when its thing is gone or its view no longer gives it. The thing is a variable for its
     * series, a tool for any other view. A series' step is never designated: its rows need a period.
     *
     * @throws IllegalStateException when the view cannot be opened or read
     */
    suspend fun row(reference: Reference, context: Context, s: StringsContext): ToolDataEntity? {
        val view = reference.view ?: return null
        if (view == SERIES) throw IllegalStateException(s.shared("reference_row_series"))
        val tool = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(reference.id ?: return null) ?: return null
        return of(Reference(ReferenceKind.TOOL_INSTANCE, tool.id), view, context, s).rows(null, null, System.currentTimeMillis())
            .firstOrNull { it.id == reference.row }
    }

    /** The names of the views of the tool type [tooltype], for a selector to offer. */
    fun namesOf(tooltype: String): List<String> = ToolTypeManager.getToolType(tooltype)?.views()?.map { it.name }.orEmpty()
}

/**
 * A view's rows as a selection reads them: computed at the instant read, kept by its filters —
 * judged by the SQL that judges a tool's entries, so that a filter means the same on a view as on
 * a tool —, in its sort, the first of its limit.
 *
 * A view computed step by step (SteppedView), read in the order of its dates, is computed no
 * further than its result needs: by slices from the end the sort keeps, until the limit is reached
 * or the reader has enough. A slice reads again all its steps read, which costs as much as some
 * hundred steps (measured on a year of days): the first is the limit's size, no smaller than
 * [LEAST_SLICE]; the next ones what the share of steps kept so far says is missing (84 days kept of
 * 90: the 6 missing), and for a filter that keeps next to nothing, or a streak, whose end nothing
 * tells, [GROWTH] times the one before, so that they stay few.
 */
object ViewRows {

    /**
     * The rows of the view [selection] names, read whole at [at], its period and its filters resolved there,
     * with the view's fields: what a Task's step reads in place of a tool's entries.
     *
     * @throws IllegalStateException when the view is gone, does not take the period, or cannot be read
     */
    suspend fun of(context: Context, selection: EntrySelection, at: Long, s: StringsContext): Pair<Map<String, FieldDefinition>, List<Map<String, Any?>>> {
        val view = Views.of(selection.target, selection.view!!, context, s)
        Views.periodProblem(view, selection, s)?.let { throw IllegalStateException(it) }
        val resolver = app.treelune.core.selection.TimeResolver.at(at)
        val (start, end) = selection.period.instants(resolver)
        return view.fields to read(context, view, selection.target.id!!, selection, start, end, selection.storedFilters(view.fields, resolver) { s.shared(it) }, at, s)
    }

    /**
     * The rows of [view] [selection] reads at [at], its period bounds [start] to [end], kept by
     * the stored [filters] (EntrySelection.storedFilters, the period's bounds among them), as
     * entries are given (ToolDataEntries.toMap). [sourceId] stands for the tool the rows are
     * judged as rows of.
     *
     * @param enough Whether the rows read so far, in order, settle what the reader makes of them
     *   whatever comes after (a streak broken); null for a reader that needs them all
     * @throws IllegalStateException when they cannot be computed, or the filters do not read
     */
    suspend fun read(
        context: Context,
        view: View,
        sourceId: String,
        selection: EntrySelection,
        start: Long?,
        end: Long?,
        filters: JSONArray,
        at: Long,
        s: StringsContext,
        enough: ((List<Map<String, Any?>>) -> Boolean)? = null
    ): List<Map<String, Any?>> {
        // The filters read once, at the first rows they judge, whatever the number of slices
        var parsed: List<EntryFilter>? = null
        suspend fun kept(rows: List<ToolDataEntity>): List<Map<String, Any?>> {
            val passing = if (rows.isEmpty() || filters.length() == 0) rows
                else filtered(context, sourceId, rows, view.fields, parsed ?: parsed(context, view.fields, filters, at, s).also { parsed = it }, at)
            return EntrySort.ordered(passing.map { ToolDataEntries.toMap(it) }, selection.sort, view.fields, app.treelune.core.selection.TimeResolver.at(at))
        }
        val limit = selection.limit
        // No two steps share a date: the first key alone orders them
        val byDate = selection.sort.firstOrNull()?.takeIf { it.field == "timestamp" }
        if (view !is SteppedView || byDate == null || (limit == null && enough == null)) {
            val rows = kept(rowsOf(view, sourceId, selection.view, start, end, at))
            return limit?.let { rows.take(it) } ?: rows
        }
        val steps = view.steps(start, end, at).let { if (byDate.ascending) it else it.reversed() }
        val rows = mutableListOf<Map<String, Any?>>()
        var from = 0
        var size = maxOf(limit ?: 0, LEAST_SLICE)
        while (from < steps.size && (limit == null || rows.size < limit) && enough?.invoke(rows) != true) {
            // Not from + size, which a huge limit would overflow
            val slice = steps.subList(from, from + minOf(size, steps.size - from))
            rows += kept(view.rowsOf(slice))
            from += slice.size
            // At most every step left, which a huge limit would overflow
            val grown = minOf(slice.size, steps.size) * GROWTH
            size = if (limit == null || rows.isEmpty()) grown
                else (((limit - rows.size).toLong() * from + rows.size - 1) / rows.size).coerceIn(LEAST_SLICE.toLong(), maxOf(grown, LEAST_SLICE).toLong()).toInt()
        }
        return limit?.let { rows.take(it) } ?: rows
    }

    /**
     * The rows of [view], the view [name] of [sourceId], before any filter. Without a period they
     * depend on the instant alone: the reading scope around keeps them, for the readings that
     * filter them each its own way.
     */
    private suspend fun rowsOf(view: View, sourceId: String, name: String?, start: Long?, end: Long?, at: Long): List<ToolDataEntity> {
        val kept = kotlin.coroutines.coroutineContext[app.treelune.core.reading.ReadingScope]?.rows
        if (kept == null || name == null || view.period != ViewPeriod.NONE) return view.rows(start, end, at)
        return kept.getOrPut(Triple(sourceId, name, at)) { view.rows(start, end, at) }
    }

    /** [filters] as SQL judges them, a side that is a variable or a reading read at [at]. */
    private suspend fun parsed(context: Context, fields: Map<String, FieldDefinition>, filters: JSONArray, at: Long, s: StringsContext): List<EntryFilter> {
        val given = FilterTerms.resolved(filters, at, context) { s.shared(it) }
        return when (val read = EntryFilters.parse(given, fields) { s.shared(it) }) {
            is EntryFilters.Parsed.Refused -> throw IllegalStateException(read.error)
            is EntryFilters.Parsed.Ready -> read.filters
        }
    }

    /**
     * [rows] [filters] keep, judged by the SQL that judges a tool's entries (EntryFilters), the
     * rows standing for the table (`WITH tool_data`), as the triggers judge an entry's copy
     * (EntryWrites.passes).
     */
    private suspend fun filtered(
        context: Context,
        sourceId: String,
        rows: List<ToolDataEntity>,
        fields: Map<String, FieldDefinition>,
        filters: List<EntryFilter>,
        at: Long
    ): List<ToolDataEntity> {
        // Every row judged as one of the same tool
        val select = EntryFilters.select(sourceId, filters, fields, null, 0, app.treelune.core.selection.TimeResolver.at(at))
        val dao = AppDatabase.getDatabase(context).toolDataDao()
        // In slices, the arguments of one query being bounded
        return rows.map { it.copy(toolInstanceId = sourceId) }.chunked(ROWS_PER_QUERY).flatMap { slice ->
            val table = slice.joinToString(" UNION ALL ") { "SELECT ${COLUMNS.joinToString { column -> "? AS `$column`" }}" }
            val args = slice.flatMap { listOf(it.id, it.toolInstanceId, it.tooltype, it.timestamp, it.name, it.data, it.createdAt, it.updatedAt, it.extra, it.state) } + select.args
            dao.getFiltered(SimpleSQLiteQuery("WITH tool_data AS ($table) " + select.clause, args.toTypedArray()))
        }
    }

    /** The columns of tool_data a row fills, in the order [filtered] binds them. */
    private val COLUMNS = listOf("id", "tool_instance_id", "tooltype", "timestamp", "name", "data", "created_at", "updated_at", "extra", "state")

    /** The least steps of a slice: a month of days. */
    private const val LEAST_SLICE = 30

    /** How many times a slice is the one before, at most. */
    private const val GROWTH = 4

    /** Rows per query: ten arguments each, far under SQLite's bound. */
    private const val ROWS_PER_QUERY = 500
}

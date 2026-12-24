package app.treelune.tools.chart

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.formatValue
import app.treelune.core.fitting.FitResult
import app.treelune.core.reading.FailureReason
import app.treelune.core.reading.FieldReading
import app.treelune.core.reading.Reduction
import app.treelune.core.selection.Edge
import app.treelune.core.selection.Reference
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.terms.Term
import app.treelune.core.selection.RelativePeriod
import app.treelune.core.selection.resolveRelativePeriod
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.JsonUtils
import app.treelune.core.views.ViewRows
import app.treelune.core.views.Views

/**
 * Where a chart's tables come from: the app's own doors, read the same way wherever they serve.
 *
 * - An Entries source reads its tool's entries in the displayed period through tool_data.get,
 *   filtered as its selection says: a row per entry, its instant, its name and its fields by path.
 * - A Grid source steps through the displayed period (GridSteps) and reads each column at the end
 *   of every step, a step still running at now, in one call per column: a variable through
 *   variables.evaluate, a reading through readings.read with `at`. A reading without a period of
 *   its own reads its step. Besides its columns, a row gives `timestamp` (its step's start),
 *   `weekday` and `week`, what a calendar of rects is drawn on.
 *
 * A cell that could not be read is a failure with its words and the entries to correct.
 *
 * @throws IllegalStateException from each read when a source cannot be read at all: a tool gone,
 *   a variable deleted, a field no longer there
 */
class ChartSources(private val context: Context) {

    private val s = Strings.`for`(tool = "chart", context = context)
    private val coordinator = Coordinator(context)

    /** The columns a layer gives, its transforms before [upTo] applied. */
    suspend fun columns(layer: Layer, upTo: Int = layer.transforms.size): Map<String, FieldDefinition> =
        layer.transforms.take(upTo).fold(ChartTable(sourceColumns(layer.source), emptyList())) { table, transform -> table.transformed(transform) }.columns

    /** The columns a source gives, before any transform. */
    suspend fun sourceColumns(source: Source): Map<String, FieldDefinition> = when (source) {
        is Source.Entries -> {
            val selection = source.selection
            val fields = drawable(if (selection.view != null) Views.of(selection.target, selection.view, context, s).fields else ToolFields.readable(selection.target.id ?: error("a selection's tool"), context, s))
            source.selection.fields?.let { kept -> fields.filterKeys { it in kept || it == TIMESTAMP } } ?: fields
        }
        is Source.Grid -> gridColumns() + source.columns.associate { it.name to columnField(it) }
    }

    /** The fields of a tool a chart draws: all but its images, which are no value on an axis. */
    private fun drawable(fields: Map<String, FieldDefinition>): Map<String, FieldDefinition> =
        fields.filterValues { it.type != FieldType.FILE }

    /** The columns every row of a grid gives, beside its own. */
    fun gridColumns(): Map<String, FieldDefinition> {
        val order = GridSteps.weekOrder(AppConfigManager.getWeekStartDay()).map { it.toString() }
        return mapOf(
            TIMESTAMP to FieldDefinition(TIMESTAMP, s.tool("column_timestamp"), null, FieldType.DATETIME, false, null),
            WEEKDAY to FieldDefinition(WEEKDAY, s.tool("column_weekday"), null, FieldType.CHOICE, false,
                mapOf("options" to ChoiceSettings.storedOptions(order, order.associateWith { s.shared("day_of_week_$it") }))),
            WEEK to FieldDefinition(WEEK, s.tool("column_week"), null, FieldType.DATE, false, null)
        )
    }

    /** The field a grid's column holds values of: its variable's, or its reading's, named as the column. */
    private suspend fun columnField(column: GridColumn): FieldDefinition {
        val field = when (val term = column.term) {
            is Term.Variable -> {
                val result = coordinator.processUserAction("variables.get", mapOf("variable_id" to term.id))
                if (!result.isSuccess) throw IllegalStateException(result.error ?: s.tool("error_variable").format(column.name))
                // The field of the value the column reads
                val declared = (((result.data?.get("variable") as? Map<*, *>)?.get("definition") as? Map<*, *>)?.get("values") as? List<*>).orEmpty()
                    .filterIsInstance<Map<*, *>>().firstOrNull { it["key"] == term.value }?.get("field") as? Map<*, *>
                // A formula whose type is deduced computes numbers; a time of day is no value on an axis
                if (declared?.get("type") == FieldType.TIME.name) throw IllegalStateException(s.shared("variable_error_time_elsewhere").format(column.name))
                FieldDefinition(column.name, column.name, null,
                    FieldType.entries.firstOrNull { it.name == declared?.get("type") } ?: FieldType.NUMERIC, false,
                    (declared?.get("config") as? Map<*, *>)?.entries?.mapNotNull { (k, v) -> v?.let { k.toString() to it } }?.toMap())
            }
            is Term.Reading -> {
                val value = if (term.reduction == Reduction.COUNT || term.field == null) FieldReading.COUNT_FIELD
                    else ToolFields.ofTarget(term.selection.target, term.selection.view, context, s)[term.field]
                        ?: throw IllegalStateException(s.tool("error_reading_field").format(column.name, term.field))
                // Grouped, the groups' values reduced
                term.group?.let { app.treelune.core.reading.ReadingGroup.resultField(value, it.reduction) } ?: value
            }
            is Term.Constant, is Term.Self, is Term.Drawn -> throw IllegalStateException(s.tool("error_column_term").format(column.name))
        }
        return field.copy(name = column.name, displayName = column.name, description = null)
    }

    /**
     * The table of each layer of [spec], its transforms applied, the displayed period resolved at
     * [now]; in the order of ChartSpec.layers.
     */
    suspend fun tables(spec: ChartSpec, now: Long): List<ChartTable> {
        val resolver = TimeResolver.at(now)
        val (start, end) = spec.period.instants(resolver)
        prefetchVariables(spec, start, end ?: now, now, resolver)
        return spec.layers.map { layer ->
            val read = when (val source = layer.source) {
                is Source.Entries -> entries(source, spec.period, now)
                is Source.Grid -> grid(source, start ?: throw IllegalStateException(s.tool("error_grid_start")), end ?: now, now, resolver)
            }
            val table = layer.transforms.filter { it !is Transform.Fit }.fold(read) { t, transform ->
                if (transform is Transform.Filter) t.filtered(transform, resolver) { s.shared(it) } else t.transformed(transform)
            }
            layer.fit?.let { fit ->
                val facet = (spec.composition as? Composition.Facet)?.field
                ChartFits.fitted(table, fit, layer.channel(Channel.X)?.bandPosition, facet, resolver)
            } ?: table
        }
    }

    /** Why lines of [tables] are not drawn, a sentence each, for under the chart. */
    fun missingLines(tables: List<ChartTable>): List<String> = tables.flatMap { table ->
        table.missing.groupBy { it.why }.map { (why, lines) ->
            val names = lines.filter { it.category.isNotEmpty() }.joinToString(", ") { line ->
                line.category.entries.filter { it.value != null }.joinToString(" · ") { (name, value) ->
                    val field = table.columns.getValue(name)
                    if (field.type == FieldType.REFERENCE) referenceText(value!!) else field.formatValue(value, context)
                }.ifEmpty { s.shared("label_no_value") }
            }
            val line = if (names.isEmpty()) s.tool("fit_line") else s.tool("fit_line_of").format(names)
            val x = table.columns.getValue(lines.first().on).displayName
            val y = table.columns.getValue(lines.first().field).displayName
            when (why) {
                is FitResult.TooFew -> s.tool("fit_too_few").format(line, why.needed)
                FitResult.TooFewPlaces -> s.tool("fit_too_few_places").format(line, x)
                is FitResult.NotPositive -> s.tool("fit_not_positive").format(line, listOfNotNull(x.takeIf { why.x }, y.takeIf { why.y }).joinToString(", "))
                is FitResult.Line -> error("a line drawn is not missing")
            }
        }
    }.distinct()

    private suspend fun entries(source: Source.Entries, period: EntryPeriod, now: Long): ChartTable {
        val toolId = source.selection.target.id ?: error("a selection's tool")
        // A view's rows in place of the entries (a Study tool's answers), read as they would be
        val view = source.selection.view?.let { Views.of(source.selection.target, it, context, s) }
        val fields = view?.fields ?: ToolFields.readable(toolId, context, s)
        val columns = drawable(source.selection.fields?.let { kept -> fields.filterKeys { it in kept || it == TIMESTAMP } } ?: fields)
        // Entries without a date are all shown: the period says when, and they are of no time
        val selection = source.selection.copy(period = if (TIMESTAMP in fields) period else EntryPeriod())
        val filters = selection.storedFilters(fields, TimeResolver.at(now)) { s.shared(it) }
        val read = if (view != null) {
            val (start, end) = selection.period.instants(TimeResolver.at(now))
            ViewRows.read(context, view, toolId, selection, start, end, filters, now, s)
        } else readEntries(toolId, selection, filters, columns.keys)
        // A reference shows the name of what it designates: the names read once for the whole
        // table, a failed read failing the chart rather than taken for a deletion
        val referencePaths = columns.filterValues { it.type == FieldType.REFERENCE }.keys
        val names = app.treelune.core.fields.referenceValueTexts(read.flatMap { entry -> referencePaths.map { FieldReading.valueAt(entry, it) } }, context)
        val rows = read.map { entry ->
            Row(columns.keys.associateWith { path ->
                val value = FieldReading.valueAt(entry, path)
                Cell.Value(if (path in referencePaths) named(value, names) else value)
                // A view's row is no entry to open
            }, entryId = (entry["id"] as? String).takeIf { view == null })
        }
        return ChartTable(columns, rows)
    }

    /** The entries of the tool [toolId] [selection] keeps, those of their computed fields among [columns] with them. */
    private suspend fun readEntries(toolId: String, selection: app.treelune.core.selection.EntrySelection, filters: org.json.JSONArray, columns: Set<String>): List<Map<String, Any?>> {
        val result = coordinator.processUserAction("tool_data.get", mapOf(
            "tool_instance_id" to toolId,
            "filters" to JsonUtils.toList(filters),
            app.treelune.core.fields.ComputedFields.KEY to app.treelune.core.fields.ComputedFields.named(columns).toList()
        // Its order and its count: the first entries of that order, within the period shown
        ) + selection.orderParams())
        if (!result.isSuccess) throw IllegalStateException(result.error ?: s.shared("service_error_operation_failed"))
        @Suppress("UNCHECKED_CAST")
        return (result.data?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<String, Any?>>()
    }

    /**
     * The variables every grid layer's columns read, computed together in one call per step's
     * instants (variables.evaluate with `variable_ids`): one evaluator for them all, so what they
     * share — the totals the shares divide — is read once per step rather than once per column.
     */
    private val variableCells = mutableMapOf<Pair<List<Long>, Pair<String, String>>, List<Cell>>()

    private suspend fun prefetchVariables(spec: ChartSpec, start: Long?, end: Long, now: Long, resolver: TimeResolver) {
        variableCells.clear()
        start ?: return
        spec.layers.mapNotNull { it.source as? Source.Grid }
            .groupBy { source -> gridSteps(source, start, end, now, resolver).map { minOf(it.second, now) } }
            .forEach { (instants, sources) ->
                val ids = sources.flatMap { it.columns }.mapNotNull { (it.term as? Term.Variable)?.id }.distinct()
                if (instants.isEmpty() || ids.isEmpty()) return@forEach
                val result = coordinator.processUserAction("variables.evaluate", mapOf("variable_ids" to ids, "at" to instants))
                // Named by the columns that read them, as one column's own read would be
                if (!result.isSuccess) throw IllegalStateException(s.tool("error_column_read").format(
                    sources.flatMap { it.columns }.filter { it.term is Term.Variable }.joinToString(", ") { it.name }, result.error ?: ""))
                (result.data?.get("variables") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().forEach { variable ->
                    (variable["results"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().forEach { value ->
                        variableCells[instants to (variable["variable_id"] as String to value["key"] as String)] = cellsOf(value["values"] as? List<*>)
                    }
                }
            }
    }

    private fun gridSteps(source: Source.Grid, start: Long, end: Long, now: Long, resolver: TimeResolver) =
        GridSteps.of(source.step, start, end, now, AppConfigManager.getDayStartHour(), AppConfigManager.getWeekStartDay(), resolver.zone)

    private suspend fun grid(source: Source.Grid, start: Long, end: Long, now: Long, resolver: TimeResolver): ChartTable {
        val steps = gridSteps(source, start, end, now, resolver)
        // Each step is read at its end, the one running at now
        val instants = steps.map { minOf(it.second, now) }
        val columns = gridColumns() + source.columns.associate { it.name to columnField(it) }
        val read = source.columns.associate { column -> column.name to readColumn(column, source, instants) }
        val rows = steps.mapIndexed { i, (stepStart, stepEnd) ->
            val week = resolveRelativePeriod(RelativePeriod(0, app.treelune.core.selection.PeriodType.WEEK), stepStart,
                resolver.dayStartHour, resolver.weekStartDay, resolver.zone).timestamp
            Row(
                cells = mapOf(
                    TIMESTAMP to Cell.Value(stepStart),
                    WEEKDAY to Cell.Value(GridSteps.weekday(stepStart, resolver.zone).toString()),
                    WEEK to Cell.Value(app.treelune.core.utils.DateUtils.timestampToIso8601Date(week, resolver.zone))
                ) + read.mapValues { (_, cells) -> cells[i] },
                span = stepStart to stepEnd
            )
        }
        return ChartTable(columns, rows)
    }

    /** A column read at every instant: a value or a failure each. */
    private suspend fun readColumn(column: GridColumn, source: Source.Grid, instants: List<Long>): List<Cell> {
        if (instants.isEmpty()) return emptyList()
        (column.term as? Term.Variable)?.let { term -> variableCells[instants to (term.id to term.value)]?.let { return it } }
        val result = when (val term = column.term) {
            is Term.Variable -> coordinator.processUserAction("variables.evaluate", mapOf("variable_id" to term.id, "value" to term.value, "at" to instants))
            is Term.Reading -> {
                // Without a period of its own, a reading reads its step: the step's unit around the instant read
                val selection = if (term.selection.period.isEmpty) term.selection.copy(period = EntryPeriod(
                    TimePoint.Relative(source.step, 0, Edge.START), TimePoint.Relative(source.step, 0, Edge.END))) else term.selection
                coordinator.processUserAction("readings.read", term.copy(selection = selection).params() + ("at" to instants))
            }
            is Term.Constant, is Term.Self, is Term.Drawn -> throw IllegalStateException(s.tool("error_column_term").format(column.name))
        }
        if (!result.isSuccess) throw IllegalStateException(s.tool("error_column_read").format(column.name, result.error ?: ""))
        // A variable's value comes under its result, a reading's at once
        val values = if (column.term is Term.Variable) ((result.data?.get("results") as? List<*>)?.singleOrNull() as? Map<*, *>)?.get("values") as? List<*>
            else result.data?.get("values") as? List<*>
        return cellsOf(values)
    }

    /** A column's values as cells: a value, or a failure with its words and the entries to correct. */
    private fun cellsOf(values: List<*>?): List<Cell> {
        return values.orEmpty().map { row ->
            val value = row as? Map<*, *> ?: return@map Cell.Value(null)
            (value["failure"] as? Map<*, *>)?.let { failure ->
                val entries = ((failure["entries"] as? List<*>).orEmpty() +
                    (failure["causes"] as? List<*>).orEmpty().flatMap { (it as? Map<*, *>)?.get("entries") as? List<*> ?: emptyList<Any>() })
                    .map { it.toString() }.distinct()
                // A reading names its reason, a variable the reason of each of its causes
                val reasons = listOfNotNull(failure["reason"]) +
                    (failure["causes"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("reason") }
                Cell.Failed(failure["message"] as? String ?: "", entries,
                    noEntry = reasons.isNotEmpty() && reasons.all { it == FailureReason.NO_ENTRY.name })
            } ?: Cell.Value(value["value"])
        }
    }

    companion object {
        /**
         * A reference's stored [value] with the name [names] gives what it designates, under
         * "name", which the chart's texts show: the reference alone, or each of a list (a
         * multiple reference, which a flatten spreads a row each). Anything else is left as is.
         */
        /**
         * The text of a reference's cell, a reference or a list of them: the names [named] gave
         * them, joined by commas; its id for one that has none.
         */
        fun referenceText(value: Any): String = when (value) {
            is List<*> -> value.filterNotNull().joinToString(", ") { referenceText(it) }
            is Map<*, *> -> (value["name"] ?: value["id"] ?: value).toString()
            else -> value.toString()
        }

        internal fun named(value: Any?, names: Map<Reference, String>): Any? = when (value) {
            is List<*> -> value.map { named(it, names) }
            is Map<*, *> -> ReferenceTarget.referenceOf(value)?.let { names[it] }?.let { value + ("name" to it) } ?: value
            else -> value
        }

        /** The columns of a grid's row beside its own, which a grid's column may not be named. */
        const val TIMESTAMP = "timestamp"
        const val WEEKDAY = "weekday"
        const val WEEK = "week"
        val RESERVED = setOf(TIMESTAMP, WEEKDAY, WEEK, ChartKeys.REPEAT)
    }
}

package app.treelune.tools.statistics

import android.content.Context
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.fields.CoreFields
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.SortKey
import app.treelune.core.selection.PeriodType
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.views.SteppedView
import app.treelune.core.views.ToolView
import app.treelune.core.views.View
import app.treelune.core.views.ViewPeriod
import org.json.JSONObject

private fun row(toolId: String, id: String, name: String?, at: Long, data: JSONObject) = ToolDataEntity(
    id = id, toolInstanceId = toolId, tooltype = "statistics", timestamp = at, name = name, data = data.toString(),
    createdAt = at, updatedAt = at, extra = null, state = null
)

/**
 * The table of a Statistics tool by step of [unit] as a view (core/views): a row per step over,
 * dated from its end, each data under its key (`data.<key>`), a step without a value worth what the
 * data says. What a chart or the AI reads to see two data side by side.
 */
class StatisticsSteps(override val name: String, private val unit: PeriodType) : ToolView {

    override val defaultSort = listOf(SortKey(Tables.TIMESTAMP, ascending = false))

    override suspend fun open(context: Context, toolInstanceId: String, config: JSONObject, s: StringsContext): View {
        val read = fields(context, config, s)
        return object : SteppedView {
            override val fields = read
            override val period = ViewPeriod.NEEDS_START
            override fun steps(start: Long?, end: Long?, at: Long): List<Long> = Tables.over(unit, start!!, end, TimeResolver.at(at), at)
            override suspend fun rowsOf(steps: List<Long>): List<ToolDataEntity> {
                if (steps.isEmpty()) return emptyList()
                val tables = Tables(context, config, System.currentTimeMillis())
                // In the order of time, a value that still holds being the one before
                val ordered = steps.sorted()
                val columns = tables.followed.filter { "data.${it.key}" in read }.associate { it.key to tables.stepped(it, unit, ordered) }
                return ordered.mapIndexedNotNull { i, at ->
                    val values = columns.mapNotNull { (key, column) -> column[i]?.let { key to it } }
                    if (values.isEmpty()) null else row(toolInstanceId, "$toolInstanceId@$name@$at", null, at, JSONObject().apply { values.forEach { (key, value) -> put(key, value) } })
                }
            }
        }
    }

    override suspend fun fields(context: Context, config: JSONObject, s: StringsContext): Map<String, FieldDefinition> =
        mapOf(Tables.TIMESTAMP to CoreFields.timestamp { s.shared(it) }) +
            Tables(context, config, System.currentTimeMillis()).fields().filterValues { Kinds.isRead(it) }.mapKeys { "data.${it.key}" }
}

/**
 * The draws made by the experiments of a Statistics tool as a view (its name `draws`): a row per
 * draw, dated when it was made, with its side by its label and, when it is of an entry, that entry.
 * Those to come do not exist anywhere.
 */
object StatisticsDraws : ToolView {

    const val EXPERIMENT = "experiment"
    const val LABEL = "label"

    override val name = "draws"
    override val defaultSort = listOf(SortKey(Tables.TIMESTAMP, ascending = false))

    override suspend fun open(context: Context, toolInstanceId: String, config: JSONObject, s: StringsContext): View {
        val read = fields(toolInstanceId, context)
        return object : View {
            override val fields = read
            override val period = ViewPeriod.OPTIONAL
            override suspend fun rows(start: Long?, end: Long?, at: Long): List<ToolDataEntity> =
                Experiments(context, toolInstanceId, config).all().flatMap { experiment ->
                    experiment.draws.filter { it.at <= at && (start == null || it.at >= start) && (end == null || it.at <= end) }.map { draw ->
                        val label = experiment.question.sides[draw.side]
                        row(toolInstanceId, "${experiment.entry.id}@${draw.number}", label, draw.at, JSONObject()
                            .put(EXPERIMENT, reference(experiment.entry.id)).put(LABEL, label).put(Draw.NUMBER, draw.number)
                            .put(Draw.ELEMENT, draw.element?.let { reference(it) } ?: JSONObject.NULL))
                    }
                }
        }
    }

    override suspend fun fields(context: Context, config: JSONObject, s: StringsContext): Map<String, FieldDefinition> = fields(null, context)

    private fun reference(id: String) = JSONObject().put("kind", ReferenceKind.ENTRY.name).put("id", id)

    private fun fields(toolId: String?, context: Context): Map<String, FieldDefinition> {
        val s = Strings.`for`(tool = "statistics", context = context)
        fun entry(tools: List<String>) = mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.ENTRY.name), ReferenceTarget.TOOL_INSTANCES to tools))
        fun field(key: String, type: FieldType, config: Map<String, Any>? = null) = "data.$key" to FieldDefinition(key, s.tool("draw_$key"), null, type, false, config)
        return mapOf(
            Tables.TIMESTAMP to CoreFields.timestamp { s.shared(it) },
            field(EXPERIMENT, FieldType.REFERENCE, entry(listOfNotNull(toolId))),
            field(LABEL, FieldType.TEXT, mapOf("length" to "SHORT")),
            field(Draw.NUMBER, FieldType.NUMERIC, mapOf("decimals" to 0)),
            field(Draw.ELEMENT, FieldType.REFERENCE, entry(emptyList()))
        )
    }
}

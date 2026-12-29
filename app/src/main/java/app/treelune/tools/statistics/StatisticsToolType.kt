package app.treelune.tools.statistics

import android.content.Context
import androidx.compose.runtime.Composable
import app.treelune.core.conditions.AppConditionSources
import app.treelune.core.conditions.ConditionCheck
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.events.EventPoints
import app.treelune.core.events.EventValues
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.CoreFields
import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.EntryMeanings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FieldValueSchema
import app.treelune.core.fields.StateField
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.ElementKeys
import app.treelune.core.fields.settings.RowFields
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.selection.Edge
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.PeriodType
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.services.ExecutableService
import app.treelune.core.strings.Strings
import app.treelune.core.terms.Term
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolOperation
import app.treelune.core.tools.ToolScheduler
import app.treelune.core.tools.ToolTile
import app.treelune.core.tools.ToolTypeContract
import app.treelune.core.utils.JsonUtils
import app.treelune.core.views.ReadLoops
import app.treelune.tools.statistics.ui.StatisticsScreen
import app.treelune.tools.statistics.ui.rememberStatisticsTile
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Statistics tool (docs/TOOLS.md, « Statistics »): it reads a few data the other tools keep
 * (Followed), says what goes with what, and checks it by experiments whose draws the app makes.
 *
 * An entry is a question (Question) put to a table computed at each reading (Tables): its answer is
 * computed too (Answers), unless it was frozen; an experiment keeps its draws and its verdict
 * (Experiments), the app's alone. It knows no other tool type: everything is read through the
 * core's bricks.
 */
object StatisticsToolType : ToolTypeContract {

    const val STATUS = "status"
    const val RUNNING = "running"
    const val DONE = "done"
    const val ABANDONED = "abandoned"
    const val DRAWS = "draws"
    const val VERDICT = "verdict"
    const val FROZEN = "frozen"

    /** What a draw gives the event it emits, beside the experiment. */
    const val EVENT_LABEL = "label"
    const val EVENT_NUMBER = "number"

    private fun s(context: Context) = Strings.`for`(tool = "statistics", context = context)

    override fun getDisplayName(context: Context): String = s(context).tool("display_name")
    override fun getGuideText(context: Context): String = s(context).tool("guide_text")
    override fun getGuideScreen(context: Context): String = s(context).tool("guide_screen")
    override fun getUsage(context: Context): String = s(context).tool("usage")
    override fun getAIDetail(context: Context): String = s(context).tool("ai_detail")
    override fun getFamily() = app.treelune.core.tools.ToolFamily.VISUALIZE

    override fun getDefaultTileSize(): app.treelune.core.look.TileSize = app.treelune.core.look.TileSize.of(4, 2)
    override fun getItemSpec(): app.treelune.core.look.ItemSpec? = app.treelune.core.look.ItemSpec.LINES
    override fun getDefaultShowFieldLabels(): Boolean = true
    override fun getDefaultIconName(): String = "chart-scatter"
    override fun getSuggestedIcons(): List<String> = listOf("chart-scatter", "flask-conical", "dices", "microscope", "scale", "lightbulb")

    override fun takesUserFields(): Boolean = false

    override fun views(): List<app.treelune.core.views.ToolView> = listOf(StatisticsSteps("days", PeriodType.DAY), StatisticsSteps("weeks", PeriodType.WEEK), StatisticsSteps("months", PeriodType.MONTH), StatisticsDraws)

    override fun viewReads(config: JSONObject): Set<ReadLoops.Computed> = ReadLoops.readBy(config.optJSONArray(Followed.LIST))

    // -----------------------------------------------------------------------------------------
    // The config
    // -----------------------------------------------------------------------------------------

    override fun getConfigSettings(context: Context): List<SettingNode> {
        val s = s(context)
        fun field(name: String, type: FieldType, config: Map<String, Any>? = null) = FieldDefinition(name, s.tool("field_$name"), s.tool("schema_$name"), type, false, config)
        val short = mapOf("length" to TextLength.SHORT.name)
        val empty = Followed.Empty.entries.map { it.key }
        return listOf(
            SettingNode.ListOf(Followed.LIST, s.tool("field_followed"), SettingNode.Item.Of(listOf(
                SettingNode.Field(field(Followed.KEY, FieldType.TEXT, short), systemWritten = true),
                SettingNode.Field(field(Followed.NAME, FieldType.TEXT, short), required = true),
                SettingNode.Term(Followed.TERM, s.tool("field_term"), setOf(Term.Kind.READING, Term.Kind.VARIABLE), s.tool("reference_line"), s.tool("empty_period_line"), required = true),
                SettingNode.Variant(
                    selector = SettingNode.Field(field(Followed.WHEN_EMPTY, FieldType.CHOICE, mapOf("options" to ChoiceSettings.storedOptions(empty, empty.associateWith { s.tool("empty_$it") }))), required = true, default = Followed.Empty.UNKNOWN.key),
                    cases = mapOf(
                        Followed.Empty.UNKNOWN.key to emptyList(),
                        Followed.Empty.ZERO.key to emptyList(),
                        Followed.Empty.LAST.key to listOf(SettingNode.Field(field(Followed.LIMIT, FieldType.NUMERIC, mapOf("min" to 1, "decimals" to 0)))),
                        Followed.Empty.VALUE.key to listOf(SettingNode.Field(field(Followed.NORMAL, FieldType.NUMERIC, mapOf("decimals" to 3)), required = true))
                    ),
                    descriptions = empty.associateWith { s.tool("schema_empty_$it") }
                )
            ), description = s.tool("schema_followed_one")), summary = listOf(Followed.NAME), description = s.tool("schema_followed"), help = SettingNode.Help(s.tool("help_followed"))),
            SettingNode.Section(s.tool("section_period"), listOf(SettingNode.Period(Followed.PERIOD, s.tool("field_period"), s.tool("reference_reading"), required = true))),
            SettingNode.Section(s.tool("section_experiments"), listOf(
                SettingNode.Field(field(Followed.NOTIFY, FieldType.BOOLEAN), required = true, default = true),
                EventPoints.node(Strings.`for`(context = context)::shared)
            ))
        )
    }

    /** A new tool reads the year gone by: a start its steps need, changed at will. */
    override fun newConfig(defaults: JSONObject, context: Context): JSONObject = JSONObject(defaults.toString()).put(Followed.PERIOD,
        EntryPeriod(TimePoint.Relative(PeriodType.DAY, -365, Edge.START)).toJson())

    /** Each data gets its key at its creation, kept from then on: renaming it keeps the questions that name it. */
    override fun completeConfig(config: JSONObject, previous: JSONObject?): JSONObject = JSONObject(config.toString()).also { completed ->
        ElementKeys.complete(ElementKeys.objects(completed.optJSONArray(Followed.LIST)), Followed.KEY) { ElementKeys.keyOf("d_", it.optString(Followed.NAME)) }
    }

    /** What only reading the app tells: each data reads, of a type a question takes, and its step without a value is worth something it can be; none a question names leaves. */
    override suspend fun refuseConfig(config: JSONObject, toolId: String?, context: Context): String? {
        val s = s(context)
        val now = System.currentTimeMillis()
        val tables = try { Tables(context, config, now) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { return e.message }
        if (tables.followed.map { it.name.trim().lowercase() }.let { it.size != it.toSet().size }) return s.tool("error_data_names")
        for (data in tables.followed) {
            // Its own steps and draws, computed from its data, would be read by them
            if (toolId != null && ReadLoops.Computed(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, toolId) in ReadLoops.readBy(data.term.toJson())) return s.tool("error_reads_itself").format(data.name)
            val field = try { tables.field(data) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { return e.message }
            if (!Kinds.isRead(field)) return s.tool("error_not_read").format(data.name)
            val worth = when (data.empty) {
                Followed.Empty.ZERO -> field.type != FieldType.TIME && field.type != FieldType.CHOICE
                Followed.Empty.VALUE -> field.type == FieldType.NUMERIC || field.type == FieldType.SCALE
                else -> true
            }
            if (!worth) return s.tool("error_empty_${data.empty.key}").format(data.name)
        }
        if (toolId != null) {
            val kept = tables.followed.map { it.key }.toSet()
            val answers = Answers(context, tables, now)
            AppDatabase.getDatabase(context).toolDataDao().getByToolInstance(toolId).forEach { entry ->
                val question = Question(JSONObject(entry.data), s::shared)
                question.named.firstOrNull { it !in kept }?.let { return s.tool("error_data_used").format(it, entry.name ?: answers.title(question)) }
            }
        }
        return null
    }

    // -----------------------------------------------------------------------------------------
    // The entries
    // -----------------------------------------------------------------------------------------

    override fun getEntryFields(config: JSONObject, context: Context): EntryFields {
        val s = s(context)
        fun field(name: String, type: FieldType, options: Map<String, Any>? = null) = FieldDefinition(name, s.tool("state_$name"), s.tool("schema_state_$name"), type, false, options)
        fun text() = JSONObject().put("type", "string")
        fun instant() = JSONObject().put("type", "number").put("format", FieldValueSchema.EPOCH_MILLIS)
        val draw = JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray(listOf(Draw.NUMBER, Draw.AT, Draw.SIDE))).put("properties", JSONObject()
            .put(Draw.NUMBER, JSONObject().put("type", "number").put("description", s.tool("schema_draw_number")))
            .put(Draw.AT, instant().put("description", s.tool("schema_draw_at")))
            .put(Draw.SIDE, text().put("enum", JSONArray(Draw.SIDES)).put("description", s.tool("schema_draw_side")))
            .put(Draw.ELEMENT, JSONObject().put("type", "object").put("description", s.tool("schema_draw_element"))))
        val statuses = listOf(RUNNING, DONE, ABANDONED)
        return EntryFields(
            name = CoreFieldUsage.OPTIONAL,
            nameLength = TextLength.MEDIUM,
            nameLabel = CoreFields.TITLE_LABEL,
            timestamp = CoreFieldUsage.ABSENT,
            structure = Question.nodes(context),
            state = listOf(
                StateField(field(STATUS, FieldType.CHOICE, mapOf("options" to ChoiceSettings.storedOptions(statuses, statuses.associateWith { s.tool("status_$it") }))), filterable = true, journal = true),
                StateField(field(DRAWS, FieldType.TEXT), filterable = false, journal = true, schema = JSONObject().put("type", "array").put("items", draw)),
                StateField(field(VERDICT, FieldType.TEXT), filterable = false, journal = true, schema = JSONObject().put("type", "object")),
                StateField(field(FROZEN, FieldType.TEXT), filterable = false, schema = JSONObject().put("type", "object").put("properties", JSONObject().put("timestamp", instant())))
            ),
            stateByApp = true
        )
    }

    override fun getEntryMeanings(context: Context): EntryMeanings = s(context).let { s -> EntryMeanings(name = s.tool("entry_name"), data = s.tool("entry_data"), state = s.tool("entry_state")) }

    /** What a question may ask of this tool's data (Question.problem); for an experiment by element, enough of them to part. */
    override suspend fun refuseEntry(config: JSONObject, data: Map<String, Any?>, state: Map<String, Any?>, context: Context): String? {
        val s = s(context)
        val now = System.currentTimeMillis()
        return try {
            val json = JsonUtils.toJSONObject(data)
            val question = Question(json, s::shared)
            val tables = Tables(context, config, now)
            val fields = tables.fields()
            question.problem(fields, tables.followed.associate { it.key to it.name }, s, TimeResolver.at(now))?.let { return it }
            if (question.type != Question.EXPERIMENT) return null
            if (question.judging.all { it in fields }) ConditionCheck(AppConditionSources(context, RowsOf(fields)), s::shared).refuse(Question.nodes(context), json)?.let { return it }
            // Drawn already, its elements are what they were
            if (question.drawBy == Question.BY_ELEMENT && state[DRAWS] == null) {
                val count = tables.read(question.lines, emptyList()).ids.size
                if (count < Question.LEAST_DRAWS) return s.tool("error_elements").format(count, Question.LEAST_DRAWS)
            }
            null
        } catch (e: IllegalArgumentException) {
            e.message
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            e.message
        }
    }

    /** The data as the fields of a line, which a condition put on it names by their keys. */
    class RowsOf(private val fields: Map<String, FieldDefinition>) : RowFields {
        override suspend fun at(root: JSONObject, path: List<Any>, context: Context): Map<String, FieldDefinition> = fields
        override fun dependsOn(root: JSONObject, path: List<Any>): Any = fields.keys
    }

    /** What an experiment compares is fixed from its first draw, what a frozen question asks while it is frozen. */
    override suspend fun refuseChange(config: JSONObject, before: ToolDataEntity?, after: ToolDataEntity, context: Context): String? {
        if (before == null) return null
        fun asked(entry: ToolDataEntity) = JsonUtils.toMap(JSONObject(entry.data)) - Question.ON_TILE
        val state = before.state?.takeIf { it.isNotBlank() }?.let { JSONObject(it) } ?: return null
        if (asked(before) == asked(after)) return null
        return when {
            state.has(STATUS) -> s(context).tool("error_begun")
            state.has(FROZEN) -> s(context).tool("error_frozen")
            else -> null
        }
    }

    override fun getOperations(context: Context): List<ToolOperation> {
        val s = s(context)
        val id = SettingNode.Field(FieldDefinition("id", s.tool("param_id"), s.tool("schema_param_id"), FieldType.TEXT, false, mapOf("length" to TextLength.SHORT.name)), required = true)
        return listOf(
            ToolOperation("overview", s.tool("operation_overview"), emptyList()),
            ToolOperation("answer", s.tool("operation_answer"), listOf(id)),
            ToolOperation("ask", s.tool("operation_ask"), Question.nodes(context)),
            ToolOperation("freeze", s.tool("operation_freeze"), listOf(id)),
            ToolOperation("unfreeze", s.tool("operation_unfreeze"), listOf(id)),
            ToolOperation("draw", s.tool("operation_draw"), listOf(id.copy(required = false))),
            ToolOperation("abandon", s.tool("operation_abandon"), listOf(id))
        )
    }

    override fun eventValues(context: Context): List<EventPoints.Given> = s(context).let { s ->
        listOf(EventPoints.Given(EVENT_LABEL, EventValues.Type.TEXT, s.tool("event_label")), EventPoints.Given(EVENT_NUMBER, EventValues.Type.NUMBER, s.tool("event_number")))
    }

    override fun getScheduler(): ToolScheduler = StatisticsScheduler

    override fun getService(context: Context): ExecutableService = StatisticsService(context)

    override fun getDatabaseEntities(): List<Class<*>> = listOf(ToolDataEntity::class.java)

    @Composable
    override fun getUsageScreen(toolInstanceId: String, configJson: String, zoneName: String, onNavigateBack: () -> Unit, onLongClick: () -> Unit, openAt: OpenAt?) {
        StatisticsScreen(toolInstanceId = toolInstanceId, onNavigateBack = onNavigateBack, onConfigureClick = onLongClick, openAt = openAt)
    }

    override val tileButton = DRAW

    /** The draw of an occasion, asked just before it: done at once, its side said. */
    override fun gestures(config: JSONObject, context: Context) = listOf(app.treelune.core.gestures.Gesture(DRAW, app.treelune.core.ui.ButtonAction.START, s(context).tool("gesture_draw"), opens = false))

    override fun holdsGesture(config: JSONObject, name: String) = name == DRAW

    override suspend fun playAtOnce(tool: ToolInstance, name: String, context: Context): String {
        val result = app.treelune.core.coordinator.Coordinator(context).processUserAction("statistics.draw", mapOf("tool_instance_id" to tool.id))
        if (!result.isSuccess) throw IllegalStateException(result.error ?: "")
        return s(context).tool("draw_said").format(result.data?.get(EVENT_LABEL), result.data?.get(EVENT_NUMBER), result.data?.get("of"))
    }

    private const val DRAW = "draw"

    @Composable
    override fun rememberTile(tool: ToolInstance, open: (OpenAt) -> Unit): ToolTile = rememberStatisticsTile(tool, open)
}

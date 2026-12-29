package app.treelune.tools.questionnaire

import android.content.Context
import androidx.compose.runtime.Composable
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.StateField
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.ScheduleSettings
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.services.ExecutableService
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolOperation
import app.treelune.core.tools.ToolScheduler
import app.treelune.core.tools.ToolTypeContract
import app.treelune.tools.questionnaire.ui.QuestionnaireScreen
import org.json.JSONObject

/**
 * A questionnaire (docs/TOOLS.md, « Questionnaire »): its questions are the user's
 * fields of a dated entry. What makes it a tool: the passing, one question per screen; the planned
 * invitation; the passing by the AI in a chat, which speaks the same field types.
 *
 * On demand, nothing is written before the end of the passing. Planned, at the time due the app
 * creates the entry « to fill », dated from that time, and notifies; each answer is saved as it is
 * given, and the passing resumes at the first question without one. An entry is to fill, filled,
 * ignored or expired; ignored is a gap chosen, expired one the questionnaire's expiry made
 * (WaitingExpiry), both kept in the history.
 */
object QuestionnaireToolType : ToolTypeContract {

    object Status {
        const val TO_FILL = "to_fill"
        const val FILLED = "filled"
        const val IGNORED = "ignored"
        const val EXPIRED = "expired"
        val ALL = listOf(TO_FILL, FILLED, IGNORED, EXPIRED)
    }

    const val STATUS = "status"
    const val FILLED_AT = "filled_at"

    private fun s(context: Context) = Strings.`for`(tool = "questionnaire", context = context)

    override fun getDisplayName(context: Context): String = s(context).tool("display_name")
    override fun getGuideText(context: Context): String = Strings.`for`(tool = "questionnaire", context = context).tool("guide_text")
    override fun getGuideScreen(context: Context): String = Strings.`for`(tool = "questionnaire", context = context).tool("guide_screen")
    override fun getUsage(context: Context): String = s(context).tool("usage")
    override fun getAIDetail(context: Context): String = s(context).tool("ai_detail")
    override fun getFamily() = app.treelune.core.tools.ToolFamily.NOTE

    override fun getDefaultTileSize(): app.treelune.core.look.TileSize = app.treelune.core.look.TileSize.of(4, 1)
    override fun getItemSpec(): app.treelune.core.look.ItemSpec? = app.treelune.core.look.ItemSpec.LINES
    override fun getDefaultShowFieldLabels(): Boolean = true
    override fun getDefaultIconName(): String = "clipboard-list"
    override fun getSuggestedIcons(): List<String> = listOf("clipboard-list", "list-checks", "message-circle-question-mark", "notebook-pen")

    override fun getConfigSettings(context: Context): List<SettingNode> {
        val s = s(context)
        val shared = Strings.`for`(context = context)
        return listOf(
            ScheduleSettings.group(s.tool("field_schedule"), shared::shared),
            // An invitation notifies, emits an event, or both
            SettingNode.Field(FieldDefinition("notify", s.tool("field_notify"), s.tool("schema_notify"), FieldType.BOOLEAN, false, null), required = true, default = true),
            app.treelune.core.events.EventPoints.node(shared::shared),
            SettingNode.Field(FieldDefinition("enabled", s.tool("field_enabled"), s.tool("schema_enabled"), FieldType.BOOLEAN, false, null), required = true, default = true),
            // When one left to fill expires: never by default
            app.treelune.core.tools.WaitingExpiry.node(shared::shared)
        )
    }

    /** Its user's fields are its questions, named so in the config's form. */
    override fun getUserFieldsLabel(context: Context): String = s(context).tool("questions")

    /**
     * Each question asked only if its condition holds (`ask_if`, QuestionnaireJudge), judged on
     * arriving at it: « Only if » on its page; its sides the questions before it, the moment the
     * answers are about and its parts, the app's data.
     */
    override fun userFieldNodes(context: Context): List<SettingNode> = listOf(
        SettingNode.Condition(QuestionnaireJudge.ASK_IF, s(context).tool("field_ask_if"), reference = s(context).tool("ask_if_reference"), emptyPeriod = null, entry = true),
        SettingNode.Field(FieldDefinition(QuestionnaireJudge.REQUIRED, s(context).tool("field_required"), s(context).tool("schema_required"), FieldType.BOOLEAN, false, null), default = false)
    )

    /** Filled by whoever it is, the entry holds the answer of each mandatory question asked; one filled already stays so, its answers corrected freely. */
    override suspend fun refuseChange(config: JSONObject, before: ToolDataEntity?, after: ToolDataEntity, context: Context): String? {
        fun state(entry: ToolDataEntity?) = entry?.state?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
        val state = state(after)?.takeIf { it.optString(STATUS) == Status.FILLED } ?: return null
        if (state(before)?.optString(STATUS) == Status.FILLED) return null
        val answers = app.treelune.core.utils.JsonUtils.toMap(after.extra?.takeIf { it.isNotBlank() })
        val plannedAt = (state.opt(app.treelune.core.tools.PlannedTime.KEY) as? Number)?.toLong() ?: after.timestamp
        val judged = app.treelune.core.reading.ExcludedEntry.around(after.id) { QuestionnaireJudge.missing(context, config, answers, plannedAt, System.currentTimeMillis()) }
        return when (judged) {
            is QuestionnaireJudge.Judged.Broken -> judged.error
            is QuestionnaireJudge.Judged.Missing -> judged.questions.takeIf { it.isNotEmpty() }?.let { missing -> s(context).tool("error_required").format(missing.joinToString(", ") { it.displayName }) }
            is QuestionnaireJudge.Judged.Next -> null
        }
    }

    /** What a question's condition reads of the entry: the questions before it, the moment (QuestionnaireJudge.ROW_FIELDS). */
    override fun getRowFields(): app.treelune.core.fields.settings.RowFields = QuestionnaireJudge.ROW_FIELDS

    /** An entry: no name, the moment it is about; the user's fields are the questions; its state. */
    override fun getEntryFields(config: JSONObject, context: Context): EntryFields {
        val s = s(context)
        return EntryFields(
            name = CoreFieldUsage.ABSENT,
            timestamp = CoreFieldUsage.REQUIRED,
            state = listOf(
                StateField(FieldDefinition(STATUS, s.tool("field_status"), s.tool("schema_status"), FieldType.CHOICE, false,
                    mapOf("options" to ChoiceSettings.storedOptions(Status.ALL, Status.ALL.associateWith { s.tool("status_$it") }, emptyMap()))), filterable = true),
                StateField(FieldDefinition(FILLED_AT, s.tool("field_filled_at"), s.tool("schema_filled_at"), FieldType.DATETIME, false, null), filterable = false),
                StateField(FieldDefinition(app.treelune.core.tools.PlannedTime.KEY, s.tool("field_planned_at"), s.tool("schema_planned_at"), FieldType.DATETIME, false, null), filterable = true)
            ),
            start = START
        )
    }

    override fun getEntryMeanings(context: Context): app.treelune.core.fields.EntryMeanings {
        val s = Strings.`for`(tool = "questionnaire", context = context)
        return app.treelune.core.fields.EntryMeanings(
            timestamp = s.tool("entry_timestamp"),
            extra = s.tool("entry_extra"),
            state = s.tool("entry_state")
        )
    }

    /**
     * A questionnaire written by someone is either passed, its answers in it (blank ones
     * included, a question left unanswered is still answered so), or put to fill later. Ignoring
     * is a gap chosen on one the app planned (QuestionnaireService), never a start. One passed
     * without an invitation is planned for its own date, so that `planned_at` always says the
     * moment the answers are about, invited or not (a Task filing them reads that field alone).
     */
    val START = app.treelune.core.fields.EntryStart(listOf(Status.TO_FILL, Status.FILLED)) { status, now, timestamp ->
        JSONObject().put(STATUS, status).apply {
            if (status == Status.FILLED) {
                put(FILLED_AT, now)
                timestamp?.let { put(app.treelune.core.tools.PlannedTime.KEY, it) }
            }
        }
    }

    /** Filling and ignoring an entry, for the screen and the AI alike. */
    override fun getOperations(context: Context): List<ToolOperation> {
        val s = s(context)
        val id = SettingNode.Field(FieldDefinition("id", s.tool("field_entry"), app.treelune.core.strings.Strings.`for`(context = context).shared("tool_operation_entry_id"), FieldType.TEXT, false, mapOf("length" to TextLength.SHORT.name)), required = true)
        return listOf(
            ToolOperation("complete", s.tool("operation_complete"), listOf(id)),
            ToolOperation("ignore", s.tool("operation_ignore"), listOf(id)),
            ToolOperation("ignore_all", s.tool("operation_ignore_all"), emptyList()),
            ToolOperation("invite", s.tool("operation_invite"), emptyList()),
            ToolOperation("next", s.tool("operation_next"), listOf(id,
                SettingNode.Field(FieldDefinition("after", s.tool("field_after"), s.tool("schema_after"), FieldType.TEXT, false, mapOf("length" to TextLength.SHORT.name)))))
        )
    }

    /** An invitation not filled yet waits. */
    override fun getWaiting(config: JSONObject): List<JSONObject> =
        listOf(app.treelune.core.conditions.Conditions.onField("state.$STATUS", "in", listOf(Status.TO_FILL)))

    override fun getService(context: Context): ExecutableService = QuestionnaireService(context)
    override fun getScheduler(): ToolScheduler = QuestionnaireScheduler

    override fun getDatabaseEntities(): List<Class<*>> = listOf(ToolDataEntity::class.java)

    @Composable
    override fun getUsageScreen(toolInstanceId: String, configJson: String, zoneName: String, onNavigateBack: () -> Unit, onLongClick: () -> Unit, openAt: app.treelune.core.tools.OpenAt?) {
        QuestionnaireScreen(toolInstanceId = toolInstanceId, onNavigateBack = onNavigateBack, onConfigureClick = onLongClick, openEntryId = (openAt as? app.treelune.core.tools.OpenAt.Entry)?.id,
            fillNow = openAt == app.treelune.core.tools.OpenAt.New)
    }

    override val tileButton = app.treelune.core.gestures.Gestures.FILL

    override val tileValue = true

    override fun gestures(config: JSONObject, context: Context) = listOf(app.treelune.core.gestures.Gestures.fill(context))

    override fun holdsGesture(config: JSONObject, name: String) = name == app.treelune.core.gestures.Gestures.FILL

    @Composable
    override fun rememberTile(tool: ToolInstance, open: (app.treelune.core.tools.OpenAt) -> Unit): app.treelune.core.tools.ToolTile =
        app.treelune.tools.questionnaire.ui.rememberQuestionnaireTile(tool, open)
}

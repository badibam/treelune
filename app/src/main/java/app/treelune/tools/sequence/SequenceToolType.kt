package app.treelune.tools.sequence

import app.treelune.core.fields.toFieldDefinitions
import android.content.Context
import androidx.compose.runtime.Composable
import app.treelune.core.conditions.Conditions
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FileField
import app.treelune.core.files.FileKind
import app.treelune.core.fields.FixedField
import app.treelune.core.fields.StateField
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.ScheduleSettings
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.services.ExecutableService
import app.treelune.core.strings.Strings
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolOperation
import app.treelune.core.tools.ToolScheduler
import app.treelune.core.tools.ToolTile
import app.treelune.core.tools.ToolTypeContract
import app.treelune.tools.sequence.ui.SequenceScreen
import app.treelune.tools.sequence.ui.rememberSequenceTile
import org.json.JSONObject

/**
 * A session (docs/TOOLS.md, « Session (Sequence) »): a run of steps prepared ahead, then done following
 * the screen, a timer or « Done » per step, a signal at each change. It guides; it measures
 * nothing. An entry says that a session took place: when, how long, how far.
 *
 * The config holds the steps (SequencePlan), the signals and an optional schedule. An entry runs
 * while the session does: its state keeps the run (SequenceRun), and its data what is left of it
 * once over, written by the session's operations alone.
 */
object SequenceToolType : ToolTypeContract {

    object Status {
        const val PLANNED = "planned"
        const val RUNNING = "running"
        /** Its steps over, written; it waits for « Finish the session », its user fields with it */
        const val TO_FINISH = "to_finish"
        const val DONE = "done"
        const val STOPPED = "stopped"
        const val IGNORED = "ignored"
        /** Planned and never started, ended by the sequence's expiry (WaitingExpiry) */
        const val EXPIRED = "expired"
        val ALL = listOf(PLANNED, RUNNING, TO_FINISH, DONE, STOPPED, IGNORED, EXPIRED)
    }

    /** The signal at each change of step. */
    object StepSignal {
        const val SOUND_AND_VIBRATION = "sound_and_vibration"
        const val SOUND = "sound"
        const val VIBRATION = "vibration"
        const val NONE = "none"
        val ALL = listOf(SOUND_AND_VIBRATION, SOUND, VIBRATION, NONE)
    }

    // Config
    const val STEP_SIGNAL = "step_signal"
    const val COUNTDOWN = "countdown"
    const val VOICE = "voice"
    const val ENABLED = "enabled"
    /** Whether a session offers a background sound (docs/TOOLS.md, « Session ») */
    const val BACKGROUND_ENABLED = "background_enabled"
    /** The background proposed at launch */
    const val BACKGROUND_FILES = "background_files"
    const val DEFAULT_BACKGROUND_VOLUME = 50

    // Config and entry: how the background plays
    const val BACKGROUND_SHUFFLE = "background_shuffle"
    const val BACKGROUND_LOOP = "background_loop"
    const val BACKGROUND_VOLUME = "background_volume"

    /** Sounds only, linked: a copied one would be copied whole into each session. */
    val BACKGROUND_FILE_CONFIG: Map<String, Any> = FileField.config(listOf(FileKind.AUDIO)) + (FileField.STORAGE to FileField.LINKED)
    val BACKGROUND_VOLUME_CONFIG: Map<String, Any> = mapOf("min" to 0, "max" to 100, "step" to 5)

    // Entry: state
    const val STATUS = "status"
    const val STARTED_AT = "started_at"
    const val ENDED_AT = "ended_at"
    const val RUN = "run"

    // Entry: data
    const val DURATION = "duration"
    const val PAUSED = "paused"
    const val STEPS_DONE = "steps_done"
    const val STEPS_SKIPPED = "steps_skipped"
    const val STEPS_NOT_DONE = "steps_not_done"
    /** The steps a finished session keeps, a JSON list (SequenceSteps) */
    const val KEPT_STEPS = "steps"
    /** The correction of a session that keeps its steps: their states, one a step */
    const val STEP_STATUSES = "step_statuses"
    /** The background files chosen for the session, its own links */
    const val BACKGROUND = "background"
    /** The program the session played, by its id (SequenceVariants.PROGRAMS); its steps kept apart, it outlives the program */
    const val PROGRAM = "program"

    private fun s(context: Context) = Strings.`for`(tool = "sequence", context = context)

    /** A step's timer, in minutes and seconds: a rest of 30 s, 2 m 30 s, an hour as 60 m. */
    val STEP_UNITS = app.treelune.core.fields.DurationUnits.MINUTE_SECOND.config()

    /** A session's duration and its pauses, to the second the app measures them at, past the hour. */
    val SESSION_UNITS = app.treelune.core.fields.DurationUnits.HOUR_MINUTE_SECOND.config()

    private fun field(name: String, label: String, type: FieldType, description: String? = null, config: Map<String, Any>? = null) =
        FieldDefinition(name, label, description, type, false, config)

    /**
     * A step's files as a term: a fixed value, the tool's own files of [config]'s kinds, or one
     * entry's field followed, read when a session starts.
     */
    private fun fileTerm(name: String, label: String, description: String, config: Map<String, Any>, text: (String) -> String) = SettingNode.Term(
        name, label, setOf(app.treelune.core.terms.Term.Kind.CONSTANT, app.treelune.core.terms.Term.Kind.READING),
        reference = text("reference_session_start"), emptyPeriod = null,
        value = field(name, label, FieldType.FILE, description, config)
    )

    private fun choice(values: List<String>, labels: (String) -> String): Map<String, Any> =
        mapOf("options" to ChoiceSettings.storedOptions(values, values.associateWith(labels), emptyMap()))

    override fun getDisplayName(context: Context): String = s(context).tool("display_name")
    override fun getUsage(context: Context): String = s(context).tool("usage")
    override fun getGuideText(context: Context): String = s(context).tool("guide_text")
    override fun getGuideScreen(context: Context): String = s(context).tool("guide_screen")
    override fun getFamily() = app.treelune.core.tools.ToolFamily.PRACTICE

    override fun getDefaultTileSize(): app.treelune.core.look.TileSize = app.treelune.core.look.TileSize.of(4, 1)
    override fun getItemSpec(): app.treelune.core.look.ItemSpec? = app.treelune.core.look.ItemSpec.ONE_LINE
    override fun getDefaultShowFieldLabels(): Boolean = true
    override fun getDefaultIconName(): String = "timer"
    override fun getSuggestedIcons(): List<String> = listOf("timer", "dumbbell", "flower-2", "list-ordered", "hourglass", "chef-hat", "music")

    override fun getConfigSettings(context: Context): List<SettingNode> {
        val s = s(context)
        val shared = Strings.`for`(context = context)
        return listOf(
            SettingNode.Section(s.tool("section_session"), listOf(variant(s::tool, shared::shared))),
            SettingNode.Section(s.tool("section_background"), listOf(
                SettingNode.Field(field(BACKGROUND_ENABLED, s.tool("field_background_enabled"), FieldType.BOOLEAN, s.tool("schema_background_enabled")), default = false, help = SettingNode.Help(s.tool("help_background_enabled")))
            )),
            SettingNode.Section(s.tool("section_background_default"), listOf(
                SettingNode.Field(field(BACKGROUND_FILES, s.tool("field_background_files"), FieldType.FILE, s.tool("schema_background_files"), BACKGROUND_FILE_CONFIG)),
                SettingNode.Field(field(BACKGROUND_SHUFFLE, s.tool("field_background_shuffle"), FieldType.BOOLEAN, s.tool("schema_background_shuffle")), default = false),
                SettingNode.Field(field(BACKGROUND_LOOP, s.tool("field_background_loop"), FieldType.BOOLEAN, s.tool("schema_background_loop")), default = true),
                SettingNode.Field(field(BACKGROUND_VOLUME, s.tool("field_background_volume"), FieldType.SCALE, s.tool("schema_background_volume"), BACKGROUND_VOLUME_CONFIG), default = DEFAULT_BACKGROUND_VOLUME)
            ), shownWith = SettingNode.ShownWith(BACKGROUND_ENABLED, "true")),
            SettingNode.Section(s.tool("section_signals"), listOf(
                SettingNode.Field(field(STEP_SIGNAL, s.tool("field_step_signal"), FieldType.CHOICE, s.tool("schema_step_signal"),
                    choice(StepSignal.ALL) { s.tool("step_signal_$it") }), required = true, default = StepSignal.SOUND_AND_VIBRATION),
                SettingNode.Field(field(COUNTDOWN, s.tool("field_countdown"), FieldType.BOOLEAN, s.tool("schema_countdown")), required = true, default = true),
                SettingNode.Field(field(VOICE, s.tool("field_voice"), FieldType.BOOLEAN, s.tool("schema_voice")), required = true, default = false)
            )),
            SettingNode.Section(s.tool("section_schedule"), listOf(
                ScheduleSettings.group(s.tool("field_schedule"), shared::shared),
                // A planned session notifies, emits an event, or both
                SettingNode.Field(FieldDefinition("notify", s.tool("field_notify"), s.tool("schema_notify"), FieldType.BOOLEAN, false, null), required = true, default = true),
                app.treelune.core.events.EventPoints.node(shared::shared),
                SettingNode.Field(field(ENABLED, s.tool("field_enabled"), FieldType.BOOLEAN, s.tool("schema_enabled")), required = true, default = true),
                // When a session planned and never started expires: never by default
                app.treelune.core.tools.WaitingExpiry.node(shared::shared)
            ))
        )
    }

    /**
     * What makes a session (SequenceVariants): its steps; a timer, its length proposed at launch;
     * a medium, played from an entry chosen at launch among a selection's, from the file field
     * named, offered in the order of a sort; or programs, each its own steps, one chosen at launch.
     */
    private fun variant(text: (String) -> String, sharedText: (String) -> String) = SettingNode.Variant(
        selector = SettingNode.Field(field(SequenceVariants.VARIANT, text("field_variant"), FieldType.CHOICE, text("schema_variant"),
            choice(SequenceVariants.ALL) { text("variant_$it") }), required = true, default = SequenceVariants.STEPS),
        cases = mapOf(
            SequenceVariants.STEPS to listOf(steps(text)),
            SequenceVariants.TIMER to listOf(
                SettingNode.Field(field(SequenceVariants.TIMER_DURATION, text("field_timer_duration"), FieldType.DURATION, text("schema_timer_duration"), SESSION_UNITS),
                    required = true, default = SequenceVariants.DEFAULT_TIMER)
            ),
            SequenceVariants.MEDIA to listOf(
                SettingNode.Selection(SequenceVariants.MEDIA_SOURCE, text("field_media_source"), text("reference_session_start"), required = true),
                groupBySort(text),
                SettingNode.Field(field(SequenceVariants.MEDIA_FIELD, text("field_media_field"), FieldType.TEXT, text("schema_media_field"), mapOf("length" to TextLength.SHORT.name)),
                    required = true, fieldOf = SequenceVariants.MEDIA_SOURCE, fieldOfKinds = setOf(FileKind.AUDIO, FileKind.VIDEO)),
                SettingNode.ListOf(SequenceVariants.MEDIA_LIST_SHOWN, text("field_media_list_shown"),
                    SettingNode.Item.Value(field("media_list_shown_field", text("field_media_shown_field"), FieldType.TEXT, text("schema_media_shown_field"), mapOf("length" to TextLength.SHORT.name)),
                        fieldOf = SequenceVariants.MEDIA_SOURCE),
                    distinct = true, description = text("schema_media_list_shown"), help = SettingNode.Help(text("help_media_list_shown"))),
                SettingNode.ListOf(SequenceVariants.MEDIA_SHOWN, text("field_media_shown"),
                    SettingNode.Item.Value(field("media_shown_field", text("field_media_shown_field"), FieldType.TEXT, text("schema_media_shown_field"), mapOf("length" to TextLength.SHORT.name)),
                        fieldOf = SequenceVariants.MEDIA_SOURCE),
                    distinct = true, description = text("schema_media_shown"), help = SettingNode.Help(text("help_media_shown"))),
                SettingNode.Field(field(SequenceVariants.MEDIA_IMAGES, text("field_media_images"), FieldType.TEXT, text("schema_media_images"), mapOf("length" to TextLength.SHORT.name)),
                    fieldOf = SequenceVariants.MEDIA_SOURCE, fieldOfKinds = setOf(FileKind.IMAGE))
            ),
            SequenceVariants.PROGRAMS to listOf(
                // The fields every program fills in (a level, a length, a part of the body), to choose among them
                SettingNode.ListOf(SequenceVariants.PROGRAM_FIELDS, text("field_program_fields"),
                    SettingNode.Item.Of(app.treelune.core.fields.settings.FieldTypeSettings.definitionNodes(sharedText)), fieldDefinitions = true,
                    summary = listOf("display_name", "type"), description = text("schema_program_fields")),
                SettingNode.ListOf(SequenceVariants.PROGRAMS, text("field_programs"), SettingNode.Item.Of(listOf(
                    // Given from its name at the save, fixed from then on: what a played session and a reference keep
                    SettingNode.Field(field(SequenceVariants.PROGRAM_ID, text("field_program_id"), FieldType.TEXT, text("schema_program_id"), mapOf("length" to TextLength.SHORT.name)), systemWritten = true),
                    SettingNode.Field(field(SequenceVariants.PROGRAM_NAME, text("field_program_name"), FieldType.TEXT, text("schema_program_name"), mapOf("length" to TextLength.SHORT.name)), required = true),
                    SettingNode.Field(field(SequenceVariants.PROGRAM_DESCRIPTION, text("field_program_description"), FieldType.TEXT, text("schema_program_description"), mapOf("length" to TextLength.LONG.name))),
                    SettingNode.FieldValues(SequenceVariants.PROGRAM_VALUES, text("field_program_values"), SequenceVariants.PROGRAM_FIELDS, text("schema_program_values")),
                    // The user's fields its sessions fill in: all of them while absent
                    SettingNode.ListOf(SequenceVariants.ASKED_FIELDS, text("field_asked_fields"),
                        SettingNode.Item.Value(field("asked_field", text("field_asked_field"), FieldType.TEXT, text("schema_asked_field"), mapOf("length" to TextLength.SHORT.name)),
                            keyOf = SettingNode.KeyOf.FIELDS),
                        distinct = true, description = text("schema_asked_fields"), allWhenAbsent = text("field_asked_fields_all")),
                    steps(text)
                ), description = text("schema_program_element")), required = true, minItems = 1,
                    summary = listOf(SequenceVariants.PROGRAM_NAME), description = text("schema_programs"), help = SettingNode.Help(text("help_programs"))),
                SettingNode.Sort(SequenceVariants.PROGRAM_SORT, text("field_program_sort"), text("schema_program_sort"), view = SequencePlayable.NAME),
                groupBySort(text),
                SettingNode.ListOf(SequenceVariants.PROGRAM_SHOWN, text("field_program_shown"),
                    SettingNode.Item.Value(field("program_shown_field", text("field_program_shown_field"), FieldType.TEXT, text("schema_program_shown_field"), mapOf("length" to TextLength.SHORT.name)),
                        rowField = true),
                    distinct = true, description = text("schema_program_shown"))
            )
        ),
        descriptions = SequenceVariants.ALL.associateWith { text("schema_variant_$it") }
    )

    /** Whether the list to choose from is grouped by the first field of its sort (SequenceGroups), the box saying what the sort lacks for it. */
    private fun groupBySort(text: (String) -> String): SettingNode.Section {
        val box = SettingNode.Field(field(SequenceGroups.KEY, text("field_group_by_sort"), FieldType.BOOLEAN, text("schema_group_by_sort")), default = false)
        return SettingNode.Section(text("field_group_by_sort"), listOf(box), drawn = app.treelune.tools.sequence.ui.GroupBySortSetting(box))
    }

    /** The name a step in a block is written under once, for the AI that reads the schema (SchemaNotation). */
    private const val BLOCK_STEP = "BlockStep"

    /** The name an element of a session's course is written under once: a session of steps and each program have one (SchemaNotation). */
    private const val COURSE_ELEMENT = "CourseElement"

    /** The steps of a session, as its config holds them under "steps"; [text] gives the tool's strings. */
    fun steps(text: (String) -> String): SettingNode.ListOf = stepList(text, depth = 0)

    /**
     * The list of elements at [depth]: steps or blocks, the blocks of a block holding steps only,
     * stored without their kind (SequencePlan).
     */
    private fun stepList(text: (String) -> String, depth: Int): SettingNode.ListOf {
        val item = if (depth == SequencePlan.MAX_DEPTH) stepNodes(text, inBlock = true) else listOf(
            SettingNode.Variant(
                selector = SettingNode.Field(field(SequencePlan.KIND, text("field_kind"), FieldType.CHOICE, text("schema_kind"),
                    choice(listOf(SequencePlan.KIND_STEP, SequencePlan.KIND_BLOCK)) { text("kind_$it") }), required = true, default = SequencePlan.KIND_STEP),
                cases = mapOf(
                    SequencePlan.KIND_STEP to stepNodes(text, inBlock = depth > 0),
                    SequencePlan.KIND_BLOCK to listOf(
                        SettingNode.Field(field(SequencePlan.NAME, text("field_block_name"), FieldType.TEXT, text("schema_block_name"), mapOf("length" to TextLength.SHORT.name)), required = true),
                        SettingNode.Field(field(SequencePlan.REPEAT, text("field_repeat"), FieldType.NUMERIC, text("schema_repeat"), mapOf("min" to 1, "decimals" to 0)), required = true, default = 2),
                        stepList(text, depth + 1)
                    )
                ),
                descriptions = mapOf(SequencePlan.KIND_STEP to text("schema_kind_step"), SequencePlan.KIND_BLOCK to text("schema_kind_block")),
                // A block's step, here and in a block in a block, written once for the AI
                definitions = if (depth > 0) mapOf(SequencePlan.KIND_STEP to BLOCK_STEP) else emptyMap()
            )
        )
        // The session's course at the top, a block's steps below; at the deepest, steps only
        val element = when {
            depth == 0 -> "schema_element"
            depth == SequencePlan.MAX_DEPTH -> "schema_inner_element"
            else -> "schema_block_element"
        }
        return SettingNode.ListOf(SequencePlan.STEPS, text("field_steps"),
            SettingNode.Item.Of(item, description = text(element), definition = when (depth) {
                SequencePlan.MAX_DEPTH -> BLOCK_STEP
                0 -> COURSE_ELEMENT
                else -> null
            }), required = true, minItems = 1,
            summary = listOf(SequencePlan.NAME), description = text(if (depth == 0) "schema_steps" else "schema_block_steps"))
    }

    /**
     * A step: its name, its instruction, its images and its sound or video, each file a term (its
     * own files, or one entry's field followed), how long it lasts — no time of its own, a duration
     * written, its medium's — and whether the next step then comes by itself; in a block, whether
     * its last round leaves it out.
     */
    private fun stepNodes(text: (String) -> String, inBlock: Boolean): List<SettingNode> {
        val duration = listOf(SettingNode.Field(field(SequencePlan.DURATION, text("field_step_duration"), FieldType.DURATION, text("schema_step_duration"), STEP_UNITS), required = true))
        return listOfNotNull(
            SettingNode.Field(field(SequencePlan.NAME, text("field_step_name"), FieldType.TEXT, text("schema_step_name"), mapOf("length" to TextLength.SHORT.name)), required = true),
            SettingNode.Field(field(SequencePlan.INSTRUCTION, text("field_instruction"), FieldType.TEXT, text("schema_instruction"), mapOf("length" to TextLength.LONG.name))),
            fileTerm(SequencePlan.IMAGES, text("field_step_images"), text("schema_step_images"), FileField.config(listOf(FileKind.IMAGE)), text),
            fileTerm(SequencePlan.MEDIA, text("field_step_media"), text("schema_step_media"), FileField.config(listOf(FileKind.AUDIO, FileKind.VIDEO), max = 1), text),
            SettingNode.Variant(
                selector = SettingNode.Field(field(SequencePlan.LENGTH, text("field_length"), FieldType.CHOICE, text("schema_length"),
                    choice(StepLength.KEYS) { text("length_$it") }), required = true, default = StepLength.NONE.key),
                cases = mapOf(StepLength.NONE.key to emptyList(), StepLength.FIXED.key to duration, StepLength.MEDIA.key to emptyList()),
                descriptions = StepLength.KEYS.associateWith { text("schema_length_$it") }
            ),
            SettingNode.Field(field(SequencePlan.AUTO_NEXT, text("field_auto_next"), FieldType.BOOLEAN, text("schema_auto_next")), required = true, default = false, help = SettingNode.Help(text("help_auto_next"))),
            if (inBlock) SettingNode.Field(field(SequencePlan.SKIP_LAST_ROUND, text("field_skip_last_round"), FieldType.BOOLEAN, text("schema_skip_last_round")), default = false, help = SettingNode.Help(text("help_skip_last_round"))) else null
        )
    }

    /**
     * An entry: no name, the moment the session started or was planned for; in data what is left
     * of it once over, in state its life and, while it runs, the run itself. All are written by
     * the session's operations alone.
     */
    override fun getEntryFields(config: JSONObject, context: Context): EntryFields {
        val s = s(context)
        fun data(name: String, type: FieldType, config: Map<String, Any>? = null) =
            FixedField(field(name, s.tool("field_$name"), type, s.tool("schema_$name"), config), systemWritten = true)
        val count = mapOf("min" to 0, "decimals" to 0)
        return EntryFields(
            name = CoreFieldUsage.ABSENT,
            timestamp = CoreFieldUsage.REQUIRED,
            data = listOf(
                data(DURATION, FieldType.DURATION, SESSION_UNITS),
                data(PAUSED, FieldType.DURATION, SESSION_UNITS),
                data(STEPS_DONE, FieldType.NUMERIC, count),
                data(STEPS_SKIPPED, FieldType.NUMERIC, count),
                data(STEPS_NOT_DONE, FieldType.NUMERIC, count),
                FixedField(field(KEPT_STEPS, s.tool("field_kept_steps"), FieldType.TEXT, s.tool("schema_kept_steps"), mapOf("length" to TextLength.UNLIMITED.name)), systemWritten = true),
                data(BACKGROUND, FieldType.FILE, BACKGROUND_FILE_CONFIG),
                data(BACKGROUND_SHUFFLE, FieldType.BOOLEAN),
                data(BACKGROUND_LOOP, FieldType.BOOLEAN),
                data(BACKGROUND_VOLUME, FieldType.SCALE, BACKGROUND_VOLUME_CONFIG),
                data(PROGRAM, FieldType.TEXT, mapOf("length" to TextLength.SHORT.name))
            ),
            state = listOf(
                StateField(field(STATUS, s.tool("field_status"), FieldType.CHOICE, s.tool("schema_status"), choice(Status.ALL) { s.tool("status_$it") }), filterable = true),
                StateField(field(STARTED_AT, s.tool("field_started_at"), FieldType.DATETIME, s.tool("schema_started_at")), filterable = false),
                StateField(field(app.treelune.core.tools.PlannedTime.KEY, s.tool("field_planned_at"), FieldType.DATETIME, s.tool("schema_planned_at")), filterable = true),
                StateField(field(ENDED_AT, s.tool("field_ended_at"), FieldType.DATETIME, s.tool("schema_ended_at")), filterable = false),
                StateField(field(RUN, s.tool("field_run"), FieldType.TEXT, s.tool("schema_run"), mapOf("length" to TextLength.UNLIMITED.name)), filterable = false)
            ),
            // A session is planned, started or noted by the tool's own operations
            start = app.treelune.core.fields.EntryStart(emptyList(), refusal = s.tool("start_refused"))
        )
    }

    override fun getEntryMeanings(context: Context): app.treelune.core.fields.EntryMeanings {
        val s = Strings.`for`(tool = "sequence", context = context)
        return app.treelune.core.fields.EntryMeanings(
            timestamp = s.tool("entry_timestamp"),
            data = s.tool("entry_data"),
            extra = s.tool("entry_extra"),
            state = s.tool("entry_state")
        )
    }

    /**
     * What the AI may do: mark a session done, a planned one or one that was not, correct one
     * over, ignore a planned one. Starting and every gesture of a session running belong to
     * whoever does it: the screen and the notification call them, the AI is never offered them
     * (SequenceService).
     */
    override fun getOperations(context: Context): List<ToolOperation> {
        val s = s(context)
        val id = SettingNode.Field(field("id", s.tool("field_entry"), FieldType.TEXT, Strings.`for`(context = context).shared("tool_operation_entry_id"), mapOf("length" to TextLength.SHORT.name)), required = true)
        val count = mapOf("min" to 0, "decimals" to 0)
        return listOf(
            ToolOperation(SequenceService.COMPLETE, s.tool("operation_complete"), listOf(
                SettingNode.Field(field("id", s.tool("field_entry"), FieldType.TEXT, s.tool("schema_complete_id"), mapOf("length" to TextLength.SHORT.name))),
                SettingNode.Field(field("timestamp", s.tool("field_when"), FieldType.DATETIME, s.tool("schema_complete_timestamp"))),
                SettingNode.Field(field(DURATION, s.tool("field_duration"), FieldType.DURATION, s.tool("schema_complete_duration"), SESSION_UNITS)),
                SettingNode.Field(field("entry", s.tool("field_media_entry"), FieldType.TEXT, s.tool("schema_complete_entry"), mapOf("length" to TextLength.SHORT.name))),
                SettingNode.Field(field(PROGRAM, s.tool("field_program"), FieldType.TEXT, s.tool("schema_complete_program"), mapOf("length" to TextLength.SHORT.name)))
            )),
            ToolOperation(SequenceService.CORRECT, s.tool("operation_correct"), listOf(
                id,
                SettingNode.Field(field("timestamp", s.tool("field_when"), FieldType.DATETIME, s.tool("schema_correct_timestamp"))),
                SettingNode.Field(field(DURATION, s.tool("field_duration"), FieldType.DURATION, s.tool("schema_correct_duration"), SESSION_UNITS)),
                SettingNode.Field(field(STEPS_DONE, s.tool("field_steps_done"), FieldType.NUMERIC, s.tool("schema_correct_steps_done"), count)),
                SettingNode.Field(field(STEPS_SKIPPED, s.tool("field_steps_skipped"), FieldType.NUMERIC, s.tool("schema_correct_steps_skipped"), count)),
                SettingNode.Field(field(STEPS_NOT_DONE, s.tool("field_steps_not_done"), FieldType.NUMERIC, s.tool("schema_correct_steps_not_done"), count)),
                // A session that keeps its steps is corrected step by step, its counts following
                SettingNode.ListOf(STEP_STATUSES, s.tool("field_step_statuses"), SettingNode.Item.Value(field("status", s.tool("field_step_status"), FieldType.CHOICE,
                    s.tool("schema_step_statuses"), choice(SequenceSteps.STATUSES) { s.tool("step_status_$it") })), description = s.tool("schema_step_statuses_list"))
            )),
            ToolOperation(SequenceService.IGNORE, s.tool("operation_ignore"), listOf(id)),
            ToolOperation(SequenceService.IGNORE_ALL, s.tool("operation_ignore_all"), emptyList()),
            ToolOperation(SequenceService.PLAN, s.tool("operation_plan"), emptyList())
        )
    }

    /** A planned session not done yet waits, and a session over not finished yet. */
    override fun getWaiting(config: JSONObject): List<JSONObject> =
        listOf(Conditions.onField("state.$STATUS", "in", listOf(Status.PLANNED, Status.TO_FINISH)))

    override fun getService(context: Context): ExecutableService = SequenceService(context)

    override fun views(): List<app.treelune.core.views.ToolView> = listOf(SequencePlayable)

    /**
     * A step without a length of its own that would pass by itself: nothing would ever end it. A
     * medium's field: a file field of its selection's tool that takes sounds or videos.
     */
    /** A program without its id gets one from its name, fixed from then on: renaming it keeps the sessions that played it. */
    override fun completeConfig(config: JSONObject, previous: JSONObject?): JSONObject {
        val completed = JSONObject(config.toString())
        app.treelune.core.fields.settings.ElementKeys.complete(SequenceVariants.programs(completed), SequenceVariants.PROGRAM_ID) {
            app.treelune.core.fields.settings.ElementKeys.keyOf("", it.optString(SequenceVariants.PROGRAM_NAME)).ifEmpty { "program" }
        }
        // A field taken out of the tool leaves the programs' fields to fill
        val names = (completed.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()).map { it.name }.toSet()
        SequenceVariants.programs(completed).forEach { program ->
            val asked = program.optJSONArray(SequenceVariants.ASKED_FIELDS) ?: return@forEach
            program.put(SequenceVariants.ASKED_FIELDS, org.json.JSONArray((0 until asked.length()).map { asked.optString(it) }.filter { it in names }))
        }
        return completed
    }

    /**
     * A session's user's fields written by the AI or an outside client held to those its program
     * asks (SequenceVariants.ASKED_FIELDS): one it does not ask is refused, unless it holds a value
     * already, kept correctable; the refusal names those it asks.
     */
    override fun refuseUserFields(config: JSONObject, data: Map<String, Any?>, before: Map<String, Any?>, given: Map<String, Any?>, context: Context): String? {
        val program = data[PROGRAM] as? String
        val asked = SequenceVariants.askedFields(config, program) ?: return null
        val refused = given.filter { (name, value) -> value != null && name !in asked && before[name] == null }.keys
        if (refused.isEmpty()) return null
        val fields = config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()
        fun named(names: Collection<String>) = names.joinToString(", ") { name -> fields.firstOrNull { it.name == name }?.let { "${it.displayName} ($name)" } ?: name }
        val programName = SequenceVariants.program(config, program!!)?.optString(SequenceVariants.PROGRAM_NAME) ?: program
        return s(context).tool("error_field_not_asked").format(named(refused), programName,
            fields.filter { it.name in asked }.map { it.name }.ifEmpty { null }?.let { named(it) } ?: s(context).tool("asked_fields_none"))
    }

    override suspend fun refuseConfig(config: JSONObject, toolId: String?, context: Context): String? = when (SequenceVariants.of(config)) {
        SequenceVariants.STEPS -> SequencePlan.endless(config)?.let { s(context).tool("error_auto_next_without_length").format(it) }
        SequenceVariants.PROGRAMS -> SequenceVariants.programs(config).firstNotNullOfOrNull { program ->
            SequencePlan.endless(program)?.let { s(context).tool("error_program_auto_next_without_length").format(program.optString(SequenceVariants.PROGRAM_NAME), it) }
        } ?: refusePrograms(config, context)
        SequenceVariants.MEDIA -> refuseMediaField(config, context)
        else -> null
    }

    /** The programs' order naming the columns of their rows, each with an order; the fields shown, columns of their rows. */
    private suspend fun refusePrograms(config: JSONObject, context: Context): String? {
        val shared = Strings.`for`(context = context)
        val fields = try { SequencePlayable.fields(context, config, s(context)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { return e.message }
        config.optJSONArray(SequenceVariants.PROGRAM_SORT)?.let { sort ->
            (app.treelune.core.fields.EntrySort.parse(sort, fields) { shared.shared(it) } as? app.treelune.core.fields.EntrySort.Parsed.Refused)?.let { return it.error }
        }
        val shown = config.optJSONArray(SequenceVariants.PROGRAM_SHOWN) ?: return null
        return (0 until shown.length()).map { shown.optString(it) }.firstOrNull { it !in fields.keys || it == "name" }?.let { s(context).tool("error_program_shown").format(it) }
    }

    override fun getRowFields(): app.treelune.core.fields.settings.RowFields = SequenceProgramFields

    private suspend fun refuseMediaField(config: JSONObject, context: Context): String? {
        val s = s(context)
        val toolId = config.optJSONObject(SequenceVariants.MEDIA_SOURCE)?.optJSONObject("target")?.optString("id")?.takeIf { it.isNotEmpty() } ?: return null
        val path = config.optString(SequenceVariants.MEDIA_FIELD)
        val fields = try {
            app.treelune.core.fields.ToolFields.filterable(toolId, context, s)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            return e.message
        }
        val field = fields[path]
        val plays = field != null && field.type == FieldType.FILE && FileField.kinds(field.config).any { it == FileKind.AUDIO || it == FileKind.VIDEO }
        if (!plays) return s.tool("error_media_field").format(path)
        return SequenceVariants.paths(config, SequenceVariants.MEDIA_LIST_SHOWN).firstOrNull { it !in fields.keys }?.let { s.tool("error_media_list_shown").format(it) }
    }
    override fun getScheduler(): ToolScheduler = SequenceScheduler

    override fun getDatabaseEntities(): List<Class<*>> = listOf(ToolDataEntity::class.java)

    @Composable
    override fun getUsageScreen(toolInstanceId: String, configJson: String, zoneName: String, onNavigateBack: () -> Unit, onLongClick: () -> Unit, openAt: OpenAt?) {
        SequenceScreen(toolInstanceId = toolInstanceId, onNavigateBack = onNavigateBack, onConfigureClick = onLongClick, openAt = openAt)
    }

    override val tileButton = app.treelune.core.gestures.Gestures.START

    override fun gestures(config: JSONObject, context: Context) =
        listOf(app.treelune.core.gestures.Gestures.start(context, app.treelune.core.ui.ButtonAction.START, opens = true))

    override fun holdsGesture(config: JSONObject, name: String) = name == app.treelune.core.gestures.Gestures.START

    @Composable
    override fun rememberTile(tool: ToolInstance, open: (OpenAt) -> Unit): ToolTile = rememberSequenceTile(tool)
}

/** What the fields shown under each program choose among (SequenceVariants.PROGRAM_SHOWN): the columns of the programs' rows (SequencePlayable), their name aside. */
object SequenceProgramFields : app.treelune.core.fields.settings.RowFields {

    override suspend fun at(root: JSONObject, path: List<Any>, context: Context): Map<String, FieldDefinition> = try {
        SequencePlayable.fields(context, root, Strings.`for`(tool = "sequence", context = context)) - "name"
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: IllegalStateException) {
        emptyMap()
    }

    override fun dependsOn(root: JSONObject, path: List<Any>): Any = root.optJSONArray(SequenceVariants.PROGRAM_FIELDS).toString()
}

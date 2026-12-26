package app.treelune.tools.study

import app.treelune.core.fields.settings.ElementKeys
import android.content.Context
import androidx.compose.runtime.Composable
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.EntryStart
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FixedField
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.StateField
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.settings.RowFields
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.services.ExecutableService
import app.treelune.core.strings.Strings
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.RemovedByConfig
import app.treelune.core.tools.ToolOperation
import app.treelune.core.tools.ToolTile
import app.treelune.core.tools.ToolTypeContract
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.study.ui.StudyScreen
import app.treelune.tools.study.ui.rememberStudyTile
import app.treelune.core.fields.EntrySort
import app.treelune.core.fields.OptionValues
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Study tool (docs/TOOLS.md, « Study »): questions written in it, or the lines of another tool,
 * reviewed by spaced repetition, each coming back just before it is forgotten (Fsrs), or, in the
 * manual rhythm, whenever the person starts a session.
 *
 * An entry is a thing to review, and keeps in its state the journal of its answers (StudyJournal).
 * Questions written here: the entry holds them (StudyQuestions), written by the user or the AI as
 * any entry. Lines of another tool: the content stays there, the entry naming the line and the
 * direction, made by the app at the first answer. The journal is the app's alone, written by the
 * tool's operations (StudyService).
 */
object StudyToolType : ToolTypeContract {

    private fun s(context: Context) = Strings.`for`(tool = "study", context = context)

    override fun getDisplayName(context: Context): String = s(context).tool("display_name")
    override fun getGuideText(context: Context): String = s(context).tool("guide_text")
    override fun getGuideScreen(context: Context): String = s(context).tool("guide_screen")
    override fun getUsage(context: Context): String = s(context).tool("usage")
    override fun getAIDetail(context: Context): String = s(context).tool("ai_detail")
    override fun getFamily() = app.treelune.core.tools.ToolFamily.PRACTICE

    override fun getDefaultTileSize(): app.treelune.core.look.TileSize = app.treelune.core.look.TileSize.of(4, 1)
    override fun getItemSpec(): app.treelune.core.look.ItemSpec? = app.treelune.core.look.ItemSpec.ONE_LINE
    override fun getDefaultShowFieldLabels(): Boolean = true
    override fun getDefaultIconName(): String = "layers"
    override fun getSuggestedIcons(): List<String> = listOf("layers", "languages", "brain", "graduation-cap", "book-open-check", "repeat")

    /** The user's fields go with the questions written here; a line of another tool has its own there. */
    override fun userFieldsShownWith() = SettingNode.ShownWith(StudyDeck.CONTENT, StudyDeck.WRITTEN)

    /** Its cards, one row each, its answers and its shortcuts (StudyViews). */
    override fun views(): List<app.treelune.core.views.ToolView> = listOf(StudyCards, StudyReviews, StudyShortcuts)

    // -----------------------------------------------------------------------------------------
    // The config
    // -----------------------------------------------------------------------------------------

    private fun field(name: String, label: String, type: FieldType, description: String?, config: Map<String, Any>? = null) =
        FieldDefinition(name, label, description, type, false, config)

    private fun short() = mapOf("length" to TextLength.SHORT.name)

    private fun options(values: List<String>, label: (String) -> String) = mapOf("options" to ChoiceSettings.storedOptions(values, values.associateWith(label)))

    override fun getConfigSettings(context: Context): List<SettingNode> {
        val s = s(context)
        fun paths(name: String, label: String, description: String, element: String, required: Boolean) =
            SettingNode.ListOf(name, label, SettingNode.Item.Value(field(name, s.tool("field_face_field"), FieldType.TEXT, element, short()), rowField = true),
                required = required, minItems = if (required) 1 else 0, distinct = true, description = description)
        // What only the app's choice of the day uses
        val automatic = SettingNode.ShownWith(StudyDeck.RHYTHM, StudyDeck.AUTOMATIC)
        return listOf(
            SettingNode.Section(s.tool("section_content"), listOf(SettingNode.Variant(
                selector = SettingNode.Field(field(StudyDeck.CONTENT, s.tool("field_content"), FieldType.CHOICE, s.tool("schema_content"),
                    options(listOf(StudyDeck.WRITTEN, StudyDeck.LINES)) { s.tool("content_$it") }), required = true, default = StudyDeck.WRITTEN),
                cases = mapOf(
                    StudyDeck.WRITTEN to emptyList(),
                    StudyDeck.LINES to listOf(
                        SettingNode.Selection(StudyDeck.SOURCE, s.tool("field_source"), s.tool("reference_review"), required = true),
                        SettingNode.ListOf(StudyDeck.DIRECTIONS, s.tool("field_directions"), SettingNode.Item.Of(listOf(
                            SettingNode.Field(field(StudyDeck.KEY, StudyDeck.KEY, FieldType.TEXT, s.tool("schema_direction_key"), short()), systemWritten = true),
                            SettingNode.Field(field(StudyDeck.NAME, s.tool("field_direction_name"), FieldType.TEXT, s.tool("schema_direction_name"), short()), required = true),
                            paths(StudyDeck.FRONT, s.tool("field_front"), s.tool("schema_front"), s.tool("schema_face_field"), required = true),
                            paths(StudyDeck.BACK, s.tool("field_back"), s.tool("schema_back"), s.tool("schema_face_field"), required = true)
                        ), description = s.tool("schema_direction_element")), required = true, minItems = 1, summary = listOf(StudyDeck.NAME),
                            description = s.tool("schema_directions"), help = SettingNode.Help(s.tool("help_directions"))),
                        SettingNode.Field(field(StudyDeck.AFTER_ANOTHER, s.tool("field_after_another"), FieldType.BOOLEAN, s.tool("schema_after_another")), required = true, default = false, shownWith = automatic)
                    )
                ),
                descriptions = mapOf(StudyDeck.WRITTEN to s.tool("schema_content_written"), StudyDeck.LINES to s.tool("schema_content_lines"))
            ))),
            SettingNode.Section(s.tool("section_choosing"), listOf(
                paths(StudyDeck.FILTER_FIELDS, s.tool("field_filter_fields"), s.tool("schema_filter_fields"), s.tool("schema_filter_field"), required = false),
                SettingNode.ListOf(StudyDeck.SHORTCUTS, s.tool("field_shortcuts"), SettingNode.Item.Of(listOf(
                    SettingNode.Field(field(StudyDeck.ID, StudyDeck.ID, FieldType.TEXT, s.tool("schema_shortcut_id"), short()), systemWritten = true),
                    SettingNode.Field(field(StudyDeck.NAME, s.tool("field_shortcut_name"), FieldType.TEXT, s.tool("schema_shortcut_name"), short()), required = true),
                    SettingNode.RowValues(StudyDeck.VALUES, s.tool("field_shortcut_values"), s.tool("schema_shortcut_values")),
                    SettingNode.ListOf(StudyDeck.DIRECTIONS, s.tool("field_directions"), SettingNode.Item.Value(
                        field("direction", s.tool("field_direction"), FieldType.TEXT, s.tool("schema_param_direction"), short()), keyOf = SettingNode.KeyOf(listOf(StudyDeck.DIRECTIONS))),
                        distinct = true, shownWith = SettingNode.ShownWith(StudyDeck.CONTENT, StudyDeck.LINES), description = s.tool("schema_shortcut_directions"))
                ), description = s.tool("schema_shortcut")), summary = listOf(StudyDeck.NAME), description = s.tool("schema_shortcuts"), help = SettingNode.Help(s.tool("help_shortcuts")))
            )),
            SettingNode.Section(s.tool("section_day"), listOf(
                SettingNode.Field(field(StudyDeck.RHYTHM, s.tool("field_rhythm"), FieldType.CHOICE, s.tool("schema_rhythm"),
                    options(listOf(StudyDeck.AUTOMATIC, StudyDeck.MANUAL)) { s.tool("rhythm_$it") }), required = true, default = StudyDeck.AUTOMATIC, help = SettingNode.Help(s.tool("help_rhythm"))),
                SettingNode.Field(field(StudyDeck.NEW_PER_DAY, s.tool("field_new_per_day"), FieldType.NUMERIC, s.tool("schema_new_per_day"), mapOf("min" to 0, "max" to 9999, "decimals" to 0)), required = true, default = 20, shownWith = automatic, help = SettingNode.Help(s.tool("help_new_per_day"))),
                SettingNode.Sort(StudyDeck.NEW_ORDER, s.tool("field_new_order"), s.tool("schema_new_order"), rowField = true),
                SettingNode.Field(field(StudyDeck.REVIEWS_PER_DAY, s.tool("field_reviews_per_day"), FieldType.NUMERIC, s.tool("schema_reviews_per_day"), mapOf("min" to 0, "max" to 9999, "decimals" to 0)), required = true, default = 200, shownWith = automatic, help = SettingNode.Help(s.tool("help_reviews_per_day"))),
                SettingNode.Field(field(StudyDeck.DESIRED_RETENTION, s.tool("field_desired_retention"), FieldType.NUMERIC, s.tool("schema_desired_retention"), mapOf("min" to 0.7, "max" to 0.99, "decimals" to 2)), required = true, default = 0.9, shownWith = automatic, help = SettingNode.Help(s.tool("help_desired_retention")))
            ))
        )
    }

    override fun getRowFields(): RowFields = StudyRowFields

    /** Each direction gets its key and each shortcut its id at its creation, kept from then on: renaming one keeps its answers, the other what designates it. */
    override fun completeConfig(config: JSONObject, previous: JSONObject?): JSONObject {
        val completed = JSONObject(config.toString())
        ElementKeys.complete(StudyDeck.objects(completed.optJSONArray(StudyDeck.DIRECTIONS)), StudyDeck.KEY) {
            ElementKeys.keyOf("d_", it.optString(StudyDeck.NAME))
        }
        ElementKeys.complete(StudyDeck.objects(completed.optJSONArray(StudyDeck.SHORTCUTS)), StudyDeck.ID) {
            ElementKeys.keyOf("s_", it.optString(StudyDeck.NAME))
        }
        return completed
    }

    /**
     * What only reading the app tells: the source is one tool that keeps entries, not a Study tool;
     * its filters read; every field the config names is there, and one a card, a tile or an order
     * can use; a shortcut chooses among the tiles.
     */
    override suspend fun refuseConfig(config: JSONObject, toolId: String?, context: Context): String? {
        val s = s(context)
        val deck = try { StudyDeck.of(config, s::shared, s::tool) } catch (e: IllegalArgumentException) {
            return s.tool("error_config_reads").format(e.message ?: "")
        }
        val (name, fields) = when (val source = deck.source) {
            null -> {
                val own = StudyRowFields.own(config)
                // When an entry was added and changed, its title, as any tool's entries have
                val core = app.treelune.core.fields.EntryFilters.filterableFields(getEntryFields(config, context), emptyList()) { s.shared(it) }
                config.optString("name") to core + own
            }
            else -> {
                if ((config.optJSONArray("extra_fields")?.length() ?: 0) > 0) return s.tool("error_lines_fields")
                if (source.target.kind != ReferenceKind.TOOL_INSTANCE || source.target.id == null) return s.tool("error_source_tool")
                val coordinator = Coordinator(context)
                val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to deck.sourceId)).data?.get("tool_instance") as? Map<*, *>
                    ?: return s.tool("error_source_gone")
                val type = app.treelune.core.tools.ToolTypeManager.getToolType(tool["tooltype"] as? String ?: "")
                if (type == null || type === this || !type.keepsEntries()) return s.tool("error_source_kind").format(tool["name"])
                val fields = try { ToolFields.filterable(deck.sourceId, context, s) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { return e.message }
                // Its filters, read as the tool will read them
                val read = coordinator.processUserAction("tool_data.get", mapOf(
                    "tool_instance_id" to deck.sourceId,
                    "filters" to JsonUtils.toList(source.storedFilters(fields, app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis())) { s.shared(it) }),
                    "limit" to 1
                ))
                if (!read.isSuccess) return read.error
                (tool["name"] as? String ?: "") to fields
            }
        }
        deck.refusedField({ fields[it]?.type }, name, s::tool)?.let { return it }
        deck.filterFields.firstOrNull { !OptionValues.offers(fields.getValue(it)) }?.let { return s.tool("error_filter_type").format(fields.getValue(it).displayName) }
        deck.newOrder.firstOrNull { !EntrySort.sortable(fields.getValue(it.field)) }?.let { return s.tool("error_order_type").format(fields.getValue(it.field).displayName) }
        if (deck.directions.map { it.name.trim().lowercase() }.let { it.size != it.toSet().size }) return s.tool("error_direction_names")
        deck.shortcuts.forEach { shortcut ->
            if (shortcut.scope.empty) return s.tool("error_shortcut_empty").format(shortcut.name)
            shortcut.scope.values.keys.firstOrNull { it !in deck.filterFields }?.let { return s.tool("error_shortcut_field").format(shortcut.name, it) }
            shortcut.scope.directions.firstOrNull { deck.direction(it) == null }?.let { return s.tool("error_direction_unknown").format(it) }
        }
        if (deck.shortcuts.map { it.name.trim().lowercase() }.let { it.size != it.toSet().size }) return s.tool("error_shortcut_names")
        return null
    }

    /**
     * Where the questions come from changed, or their source, removes every entry; a direction
     * removed, its own, said by its name. Only after the user's or the AI's agreement, as every
     * entry a config change deletes (confirm_migration).
     */
    override fun entriesRemovedByConfig(previous: JSONObject, config: JSONObject, entries: List<ToolDataEntity>, context: Context): List<RemovedByConfig> {
        val s = s(context)
        if (StudyDeck.readsLines(previous) != StudyDeck.readsLines(config)) return listOf(RemovedByConfig(entries) { s.tool("removed_content_changed").format(it) })
        if (!StudyDeck.readsLines(config)) return emptyList()
        fun sourceOf(c: JSONObject) = c.optJSONObject(StudyDeck.SOURCE)?.optJSONObject("target")?.optString("id")
        if (sourceOf(previous) != sourceOf(config)) return listOf(RemovedByConfig(entries) { s.tool("removed_source_changed").format(it) })
        val kept = StudyDeck.objects(config.optJSONArray(StudyDeck.DIRECTIONS)).map { it.optString(StudyDeck.KEY) }.toSet()
        return StudyDeck.objects(previous.optJSONArray(StudyDeck.DIRECTIONS))
            .filter { it.optString(StudyDeck.KEY) !in kept }
            .map { direction ->
                val key = direction.optString(StudyDeck.KEY)
                RemovedByConfig(entries.filter { JSONObject(it.data).optString(StudyJournal.DIRECTION) == key }) {
                    s.tool("removed_direction").format(it, direction.optString(StudyDeck.NAME))
                }
            }
    }

    // -----------------------------------------------------------------------------------------
    // The entries
    // -----------------------------------------------------------------------------------------

    /** An entry's journal: its answers and its reports, the app's alone (StudyJournal). */
    private fun journal(s: app.treelune.core.strings.StringsContext, lines: Boolean): List<StateField> {
        fun text() = JSONObject().put("type", "string")
        fun instant() = JSONObject().put("type", "number").put("format", app.treelune.core.fields.FieldValueSchema.EPOCH_MILLIS)
        fun number() = JSONObject().put("type", "number")
        fun list(properties: JSONObject, required: List<String>) = JSONObject().put("type", "array").put("items", JSONObject().put("type", "object")
            .put("properties", properties).put("required", JSONArray(required)).put("additionalProperties", false))
        fun said(schema: JSONObject, key: String) = schema.put("description", s.tool("schema_review_$key"))
        val item = if (lines) emptyList() else listOf(StudyJournal.ITEM)
        val review = JSONObject().apply {
            if (!lines) {
                put(StudyJournal.ITEM, said(text(), "item"))
                put(StudyJournal.ANSWER, said(JSONObject().put("type", JSONArray().put("string").put("number").put("array")), "answer"))
            }
            put(StudyJournal.AT, said(instant(), "at"))
            put(StudyJournal.RATING, said(text().put("enum", JSONArray(Fsrs.Rating.entries.map { it.name })), "rating"))
            put(StudyJournal.STABILITY, said(number(), "stability"))
            put(StudyJournal.DIFFICULTY, said(number(), "difficulty"))
            put(StudyJournal.DUE, said(instant(), "due"))
            put(StudyJournal.FSRS_VERSION, said(text(), "fsrs_version"))
        }
        val report = JSONObject().apply {
            if (!lines) put(StudyJournal.ITEM, said(text(), "item"))
            put(StudyJournal.AT, said(instant(), "reported_at"))
            put(StudyJournal.NOTE, said(text(), "note"))
        }
        return listOf(
            StateField(field(StudyJournal.REVIEWS, s.tool("field_reviews"), FieldType.TEXT, s.tool("schema_reviews")), filterable = false, journal = true,
                schema = list(review, item + listOf(StudyJournal.AT, StudyJournal.RATING, StudyJournal.STABILITY, StudyJournal.DIFFICULTY, StudyJournal.DUE, StudyJournal.FSRS_VERSION))),
            StateField(field(StudyJournal.REPORTS, s.tool("field_reports"), FieldType.TEXT, s.tool("schema_reports")), filterable = false, journal = true,
                schema = list(report, item + StudyJournal.AT)),
            // Drawn from the two lists at each of their writes (StudyJournal.derived)
            StateField(field(StudyJournal.LAST_RATING, s.tool("card_last_rating"), FieldType.CHOICE, s.tool("schema_last_rating"),
                options(Fsrs.Rating.entries.map { it.name }) { s.tool("rating_${it.lowercase()}") }), filterable = true, journal = true),
            StateField(field(StudyJournal.REPORTED, s.tool("card_reported"), FieldType.BOOLEAN, s.tool("schema_reported")), filterable = true, journal = true)
        )
    }

    override fun getEntryFields(config: JSONObject, context: Context): EntryFields {
        val s = s(context)
        if (!StudyDeck.readsLines(config)) return EntryFields(
            name = CoreFieldUsage.OPTIONAL,
            nameLength = TextLength.MEDIUM,
            nameLabel = app.treelune.core.fields.CoreFields.TITLE_LABEL,
            timestamp = CoreFieldUsage.ABSENT,
            structure = StudyQuestions.nodes(context),
            state = journal(s, lines = false),
            stateByApp = true
        )
        val source = config.optJSONObject(StudyDeck.SOURCE)?.optJSONObject("target")?.optString("id")?.takeIf { it.isNotEmpty() }
        return EntryFields(
            name = CoreFieldUsage.ABSENT,
            timestamp = CoreFieldUsage.ABSENT,
            data = listOf(
                FixedField(field(StudyJournal.SOURCE_ENTRY, s.tool("field_source_entry"), FieldType.REFERENCE, s.tool("schema_source_entry"),
                    mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.ENTRY.name), ReferenceTarget.TOOL_INSTANCES to listOfNotNull(source)))),
                    required = true, systemWritten = true),
                FixedField(field(StudyJournal.DIRECTION, s.tool("field_direction"), FieldType.TEXT, s.tool("schema_direction"), short()), required = true, systemWritten = true)
            ),
            state = journal(s, lines = true),
            // Made by the app alone, at a line's first answer: any other creation is refused with what to do instead
            start = EntryStart(emptyList(), refusal = s.tool("start_refused"), withStatus = false),
            stateByApp = true
        )
    }

    override fun getEntryMeanings(context: Context): app.treelune.core.fields.EntryMeanings {
        val s = s(context)
        return app.treelune.core.fields.EntryMeanings(
            name = s.tool("entry_name"),
            data = s.tool("entry_data"),
            extra = s.tool("entry_extra"),
            state = s.tool("entry_state")
        )
    }

    /** Each new question, hole and zone gets its id; one gone takes its answers, one changed its report. */
    override fun completeEntry(entry: ToolDataEntity, before: ToolDataEntity?): ToolDataEntity {
        val data = JSONObject(entry.data)
        if (!data.has(StudyQuestions.TYPE)) return entry
        val former = before?.let { JSONObject(it.data) }
        val completed = StudyQuestions.completed(data, former)
        if (former == null) return entry.copy(data = completed.toString())
        val (gone, corrected) = StudyQuestions.changes(former, completed)
        return entry.copy(data = completed.toString(), state = if (gone.isEmpty() && corrected.isEmpty()) entry.state else StudyJournal.after(entry.state, gone, corrected))
    }

    /** What a question needs beyond what its schema says (StudyQuestions.problem). */
    override suspend fun refuseEntry(config: JSONObject, data: Map<String, Any?>, state: Map<String, Any?>, context: Context): String? =
        if (data.containsKey(StudyQuestions.TYPE)) StudyQuestions.problem(JsonUtils.toJSONObject(data), context) else null

    /** Answering, and what goes with it, for the screen and the AI alike. */
    override fun getOperations(context: Context): List<ToolOperation> {
        val s = s(context)
        fun text(name: String, label: String = name, length: TextLength = TextLength.SHORT) =
            SettingNode.Field(field(name, s.tool("param_$label"), FieldType.TEXT, s.tool("schema_param_$label"), mapOf("length" to length.name)))
        val scope = listOf(
            SettingNode.RowValues(StudyDeck.VALUES, s.tool("field_shortcut_values"), s.tool("schema_shortcut_values")),
            SettingNode.ListOf(StudyDeck.DIRECTIONS, s.tool("field_directions"), SettingNode.Item.Value(field("direction", s.tool("field_direction"), FieldType.TEXT, s.tool("schema_param_direction"), short())),
                distinct = true, description = s.tool("schema_shortcut_directions")),
            text("shortcut")
        )
        val card = listOf(text(StudyService.ENTRY), text(StudyJournal.ITEM), text(StudyJournal.SOURCE_ENTRY), text(StudyJournal.DIRECTION))
        val ratings = options(Fsrs.Rating.entries.map { it.name }) { s.tool("rating_${it.lowercase()}") }
        return listOf(
            ToolOperation("due", s.tool("operation_due"), scope + listOf(
                SettingNode.Field(field("rule", s.tool("param_rule"), FieldType.CHOICE, s.tool("schema_param_rule"), options(StudyDue.Rule.entries.map { it.name }) { s.tool("rule_${it.lowercase()}") }), default = StudyDue.Rule.DUE.name),
                SettingNode.Field(field("count", s.tool("param_count"), FieldType.NUMERIC, s.tool("schema_param_count"), mapOf("min" to 1, "decimals" to 0)))
            )),
            ToolOperation("counts", s.tool("operation_counts"), scope),
            ToolOperation("review", s.tool("operation_review"), card + listOf(
                SettingNode.Field(field(StudyJournal.ANSWER, s.tool("param_answer"), FieldType.TEXT, s.tool("schema_param_answer")), anyValue = true),
                SettingNode.Field(field(StudyJournal.RATING, s.tool("field_rating"), FieldType.CHOICE, s.tool("schema_rating"), ratings)),
                SettingNode.Field(field("was_right", s.tool("param_was_right"), FieldType.BOOLEAN, s.tool("schema_param_was_right")))
            )),
            ToolOperation("undo", s.tool("operation_undo"), card),
            ToolOperation("report", s.tool("operation_report"), card + text(StudyJournal.NOTE, length = TextLength.LONG)),
            ToolOperation("resolve", s.tool("operation_resolve"), card),
            ToolOperation("accept", s.tool("operation_accept"), listOf(text(StudyService.ENTRY), text(StudyJournal.ITEM), text(StudyJournal.ANSWER, "accepted", TextLength.MEDIUM)))
        )
    }

    /** The cards due today wait: the tool counts them itself, a due card being no entry. None is ever due in the manual rhythm. */
    override suspend fun countWaiting(tool: ToolInstance, context: Context): Int? {
        val s = s(context)
        val deck = try { StudyDeck.of(JSONObject(tool.config_json), s::shared, s::tool) } catch (e: IllegalArgumentException) {
            throw IllegalStateException(e.message)
        }
        if (deck.manual) return 0
        return StudyService.read(context, tool.id, deck, System.currentTimeMillis()).offer(StudyDeck.Scope()).due
    }

    override fun getService(context: Context): ExecutableService = StudyService(context)

    override fun getDatabaseEntities(): List<Class<*>> = listOf(ToolDataEntity::class.java)

    /** Opened on an entry written here, or on a new one, its editor; on a shortcut (StudyShortcuts), its page with the shortcut's tiles chosen; on its page otherwise. */
    @Composable
    override fun getUsageScreen(toolInstanceId: String, configJson: String, zoneName: String, onNavigateBack: () -> Unit, onLongClick: () -> Unit, openAt: OpenAt?) {
        StudyScreen(toolInstanceId = toolInstanceId, onNavigateBack = onNavigateBack, onConfigureClick = onLongClick, openAt = openAt)
    }

    override val tileButton = app.treelune.core.gestures.Gestures.START

    /** The day's cards reviewed, from the tile. */
    override fun gestures(config: JSONObject, context: Context) =
        listOf(app.treelune.core.gestures.Gestures.start(context, app.treelune.core.ui.ButtonAction.START, opens = true))

    override fun holdsGesture(config: JSONObject, name: String) = name == app.treelune.core.gestures.Gestures.START

    override val tileValueWaits = true

    override val tileValue = true

    @Composable
    override fun rememberTile(tool: ToolInstance, open: (OpenAt) -> Unit): ToolTile = rememberStudyTile(tool)
}

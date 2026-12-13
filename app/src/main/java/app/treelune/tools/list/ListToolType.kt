package app.treelune.tools.list

import android.content.Context
import androidx.compose.runtime.Composable
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.StateField
import app.treelune.core.services.ExecutableService
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ManualOrder
import app.treelune.core.tools.ToolTypeContract
import app.treelune.tools.list.ui.ListScreen
import org.json.JSONObject

/**
 * A list: the present state of what is left to do — shopping, tasks, a checklist — without
 * a history of what was done, which is a tracking's role (docs/TOOLS.md, « List »).
 *
 * An item is a name, the list's own fields, and two things in its state: its place in the
 * manual order, kept by the service (ManualOrder), and when it was checked. Checked is having a
 * date; unchecking removes it.
 *
 * With due dates on, an item may also carry a due date in its
 * data; the scheduler notifies it once when it comes and marks it in the state, and an item so
 * marked and still unchecked waits for the user.
 */
object ListToolType : ToolTypeContract {

    override fun showsComputedFields(): Boolean = true

    /** The state key of the instant an item was checked, absent while it is not. */
    const val CHECKED_AT = "checked_at"

    /** The setting under which items may carry a due date, notified when it comes. */
    const val DUE_DATES = "due_dates"

    /** Whether a due date passed sends a notification */
    const val NOTIFY = "notify"

    /** The data key of an item's due date, declared only while the list has due dates. */
    const val DUE_AT = "due_at"

    /** The state key of the due date whose notification went out, written by the scheduler alone. */
    const val DUE_NOTIFIED = "due_notified"

    /**
     * Whether [config] gives its items due dates. An absent setting reads as its declared
     * default, off, which is what a list stored before the setting existed means.
     */
    fun hasDueDates(config: JSONObject): Boolean = config.optBoolean(DUE_DATES, false)

    override fun getDisplayName(context: Context): String =
        Strings.`for`(tool = "list", context = context).tool("display_name")

    override fun getGuideConfig(context: Context): String = Strings.`for`(tool = "list", context = context).tool("guide_config")
    override fun getGuideScreen(context: Context): String = Strings.`for`(tool = "list", context = context).tool("guide_screen")
    override fun getUsage(context: Context): String =
        Strings.`for`(tool = "list", context = context).tool("usage")

    override fun getFamily() = app.treelune.core.tools.ToolFamily.PLAN

    override fun getDefaultTileSize(): app.treelune.core.look.TileSize = app.treelune.core.look.TileSize.of(4, 2)
    override fun getItemSpec(): app.treelune.core.look.ItemSpec? = app.treelune.core.look.ItemSpec(listOf(app.treelune.core.look.ItemWidth.HALVES, app.treelune.core.look.ItemWidth.FULL), app.treelune.core.look.ItemWidth.HALVES, 1..app.treelune.core.look.ItemLayout.MAX_LINES, 2)


    override fun getDefaultShowFieldLabels(): Boolean = false

    /** The setting under which checking an item deletes it, for a list whose done items have nothing left to say. */
    const val REMOVE_WHEN_CHECKED = "remove_when_checked"

    /**
     * Whether checking an item deletes it at once (shopping: what is bought goes), whether
     * items may carry a due date, and whether the tile gives each item a single line (short items:
     * twice as many shown). What an item carries beyond its name and its due date is the user's
     * fields, not a setting.
     */
    override fun getConfigSettings(context: Context): List<app.treelune.core.fields.settings.SettingNode> {
        val s = Strings.`for`(tool = "list", context = context)
        fun switch(name: String) = app.treelune.core.fields.settings.SettingNode.Field(
            FieldDefinition(name, s.tool("field_$name"), s.tool("schema_config_$name"), FieldType.BOOLEAN, false, null),
            required = true,
            default = false
        )
        // A due date passed notifies, emits an event, or both
        val notify = app.treelune.core.fields.settings.SettingNode.Field(
            FieldDefinition(NOTIFY, s.tool("field_notify"), s.tool("schema_notify"), FieldType.BOOLEAN, false, null), required = true, default = true)
        return listOf(app.treelune.core.fields.NameLength.node(s.tool("field_name_length"), s.tool("schema_config_name_length"), context),
            app.treelune.core.tools.EntryGrouping.node(Strings.`for`(context = context)::shared),
            switch(REMOVE_WHEN_CHECKED), switch(DUE_DATES), notify, app.treelune.core.events.EventPoints.node(Strings.`for`(context = context)::shared))
    }

    /** The field its items are grouped by kept a choice of a single answer (EntryGrouping). */
    override suspend fun refuseConfig(config: JSONObject, toolId: String?, context: Context): String? =
        app.treelune.core.tools.EntryGrouping.refusal(config, Strings.`for`(context = context)::shared)

    /** Set to remove what is checked, a list removes the items checked before it was. */
    override fun entriesRemovedByConfig(previous: JSONObject, config: JSONObject, entries: List<ToolDataEntity>, context: Context): List<app.treelune.core.tools.RemovedByConfig> =
        if (!app.treelune.core.tools.ToolConfigSettings.read(this, config, context).boolean(REMOVE_WHEN_CHECKED)) emptyList()
        else {
            val s = Strings.`for`(tool = "list", context = context)
            listOf(app.treelune.core.tools.RemovedByConfig(entries.filter { ListItems.isChecked(it.state) }) { s.tool("removed_checked").format(it) })
        }

    /**
     * An item: its name, required; the moment it was added, as any entry; in data its due date,
     * optional, when the list has due dates, and nothing otherwise. Its state holds its position,
     * which is no filter, when it was checked, which is one: "present" reads the checked items,
     * "absent" the ones left, and the due date notified, which the waiting reads.
     */
    override fun getEntryFields(config: JSONObject, context: Context): EntryFields {
        val s = Strings.`for`(tool = "list", context = context)
        return EntryFields(
            name = CoreFieldUsage.REQUIRED,
            nameLength = app.treelune.core.fields.NameLength.read(this, config, context),
            timestamp = CoreFieldUsage.OPTIONAL,
            data = if (hasDueDates(config)) listOf(app.treelune.core.fields.FixedField(dueAtField(context))) else emptyList(),
            state = listOf(
                StateField(
                    FieldDefinition(
                        name = ManualOrder.POSITION,
                        displayName = s.tool("field_position"),
                        description = s.tool("schema_data_position"),
                        type = FieldType.NUMERIC,
                        alwaysVisible = false,
                        config = mapOf("min" to 0, "decimals" to 0)
                    ),
                    filterable = false,
                    sortable = true
                ),
                StateField(
                    FieldDefinition(
                        name = CHECKED_AT,
                        displayName = s.tool("field_checked_at"),
                        description = s.tool("schema_data_checked_at"),
                        type = FieldType.DATETIME,
                        alwaysVisible = false,
                        config = null
                    ),
                    filterable = true
                ),
                // Declared whatever the setting: a list whose due dates are turned off keeps the
                // marks already written, which nothing reads any more and the next write clears
                StateField(
                    FieldDefinition(
                        name = DUE_NOTIFIED,
                        displayName = s.tool("field_due_notified"),
                        description = s.tool("schema_data_due_notified"),
                        type = FieldType.DATETIME,
                        alwaysVisible = false,
                        config = null
                    ),
                    filterable = true,
                    bookkeeping = true
                )
            )
        )
    }

    override fun getEntryMeanings(context: Context): app.treelune.core.fields.EntryMeanings {
        val s = Strings.`for`(tool = "list", context = context)
        return app.treelune.core.fields.EntryMeanings(
            name = s.tool("entry_name"),
            timestamp = s.tool("entry_timestamp"),
            extra = s.tool("entry_extra"),
            state = s.tool("entry_state")
        )
    }

    /** An item's due date, as its data declares it and its form enters it. */
    fun dueAtField(context: Context) = FieldDefinition(
        name = DUE_AT,
        displayName = Strings.`for`(tool = "list", context = context).tool("field_due_at"),
        description = Strings.`for`(tool = "list", context = context).tool("schema_data_due_at"),
        type = FieldType.DATETIME,
        alwaysVisible = false,
        config = null
    )

    /** An item whose due date was notified and that is still not checked waits. */
    override fun getWaiting(config: JSONObject): List<JSONObject> =
        if (!hasDueDates(config)) emptyList()
        else listOf(
            app.treelune.core.conditions.Conditions.onField("state.$DUE_NOTIFIED", "present", null),
            app.treelune.core.conditions.Conditions.onField("state.$CHECKED_AT", "absent", null)
        )

    override fun getDefaultIconName(): String = "list-checks"

    override fun getSuggestedIcons(): List<String> =
        listOf("list-checks", "list-todo", "shopping-cart", "clipboard-list")

    override fun getService(context: Context): ExecutableService = ListService(context)

    override fun getOperations(context: Context): List<app.treelune.core.tools.ToolOperation> {
        val s = Strings.`for`(tool = "list", context = context)
        val id = app.treelune.core.fields.settings.SettingNode.Field(FieldDefinition("id", s.tool("field_item"), app.treelune.core.strings.Strings.`for`(context = context).shared("tool_operation_entry_id"), FieldType.TEXT, false,
            mapOf("length" to app.treelune.core.fields.TextLength.SHORT.name)), required = true)
        return listOf(
            app.treelune.core.tools.ToolOperation("check", s.tool("operation_check"), listOf(id)),
            app.treelune.core.tools.ToolOperation("uncheck", s.tool("operation_uncheck"), listOf(id))
        )
    }

    /** The manual order, then the due notice of the item written (DueNotice). */
    override suspend fun settleEntries(entries: suspend () -> List<ToolDataEntity>, writtenId: String?): List<ToolDataEntity> {
        val all = entries()
        val ordered = ManualOrder.settle(all, writtenId).associateBy { it.id }
        val written = writtenId?.let { id -> ordered[id] ?: all.find { it.id == id } } ?: return ordered.values.toList()
        val cleared = DueNotice.settle(written) ?: return ordered.values.toList()
        return (ordered + (cleared.id to cleared)).values.toList()
    }

    override fun getScheduler(): app.treelune.core.tools.ToolScheduler = ListDueScheduler

    override fun getDatabaseEntities(): List<Class<*>> = listOf(ToolDataEntity::class.java)

    @Composable
    override fun getUsageScreen(
        toolInstanceId: String,
        configJson: String,
        zoneName: String,
        onNavigateBack: () -> Unit,
        onLongClick: () -> Unit,
        openAt: app.treelune.core.tools.OpenAt?
    ) {
        ListScreen(
            toolInstanceId = toolInstanceId,
            onNavigateBack = onNavigateBack,
            onConfigureClick = onLongClick
        )
    }

    override val tileSecond = app.treelune.core.tools.IconSecond.GESTURE

    override val tileValue = true

    override fun gestures(config: JSONObject, context: Context) = listOf(app.treelune.core.gestures.Gestures.add(context))

    override fun holdsGesture(config: JSONObject, name: String) = name == app.treelune.core.gestures.Gestures.ADD

    @Composable
    override fun rememberTile(tool: ToolInstance, open: (app.treelune.core.tools.OpenAt) -> Unit): app.treelune.core.tools.ToolTile =
        app.treelune.tools.list.ui.rememberListTile(tool)
}

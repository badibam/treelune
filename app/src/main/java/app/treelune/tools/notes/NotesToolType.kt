package app.treelune.tools.notes

import android.content.Context
import androidx.compose.runtime.Composable
import app.treelune.core.tools.ToolTypeContract
import app.treelune.core.services.ExecutableService
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.strings.Strings
import app.treelune.core.validation.Schema
import app.treelune.core.validation.SchemaCategory
import app.treelune.core.validation.FieldLimits
import app.treelune.tools.notes.ui.NotesScreen
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FixedField
import app.treelune.core.fields.StateField
import app.treelune.core.fields.TextLength
import org.json.JSONObject

/**
 * Notes Tool Type implementation
 * Provides static metadata for notes tool instances
 */
object NotesToolType : ToolTypeContract {

    override fun showsComputedFields(): Boolean = true

    override fun getDisplayName(context: Context): String {
        val s = Strings.`for`(tool = "notes", context = context)
        return s.tool("display_name")
    }

    override fun getGuideConfig(context: Context): String = Strings.`for`(tool = "notes", context = context).tool("guide_config")
    override fun getGuideScreen(context: Context): String = Strings.`for`(tool = "notes", context = context).tool("guide_screen")
    override fun getUsage(context: Context): String {
        val s = Strings.`for`(tool = "notes", context = context)
        return s.tool("usage")
    }

    override fun getFamily() = app.treelune.core.tools.ToolFamily.NOTE

    override fun getDefaultTileSize(): app.treelune.core.look.TileSize = app.treelune.core.look.TileSize.of(4, 2)
    override fun getItemSpec(): app.treelune.core.look.ItemSpec? = app.treelune.core.look.ItemSpec(listOf(app.treelune.core.look.ItemWidth.HALVES, app.treelune.core.look.ItemWidth.FULL), app.treelune.core.look.ItemWidth.HALVES, 1..app.treelune.core.look.ItemLayout.MAX_LINES, 4)


    override fun getDefaultShowFieldLabels(): Boolean = true

    /** The config key of whether notes take a title. */
    const val TITLES = "titles"

    /** Whether notes take a title, off unless the user turns it on. */
    override fun getConfigSettings(context: Context): List<app.treelune.core.fields.settings.SettingNode> {
        val s = Strings.`for`(tool = "notes", context = context)
        return listOf(
            app.treelune.core.fields.settings.SettingNode.Field(
                FieldDefinition(TITLES, s.tool("field_titles"), s.tool("schema_config_titles"), FieldType.BOOLEAN, false, null),
                default = false
            ),
            app.treelune.core.tools.EntryGrouping.node(Strings.`for`(context = context)::shared)
        )
    }

    /** The field its notes are grouped by kept a choice of a single answer (EntryGrouping). */
    override suspend fun refuseConfig(config: JSONObject, toolId: String?, context: Context): String? =
        app.treelune.core.tools.EntryGrouping.refusal(config, Strings.`for`(context = context)::shared)

    /** Whether the notes of a tool whose config is [config] take a title. */
    fun hasTitles(config: JSONObject, context: Context): Boolean =
        app.treelune.core.tools.ToolConfigSettings.read(this, config, context).boolean(TITLES)

    /**
     * A note: a text, kept in a manual order, with a title when the config says so -- the
     * entry's name, optional. Without titles the name is absent: the titles written while they
     * were on stay stored, unseen, and show again when they are turned back on. Its position is
     * state: the app writes it when a note is moved, and the service keeps the order
     * (ManualOrder).
     */
    override fun getEntryFields(config: JSONObject, context: Context): EntryFields {
        val s = Strings.`for`(tool = "notes", context = context)
        return EntryFields(
            name = if (hasTitles(config, context)) CoreFieldUsage.OPTIONAL else CoreFieldUsage.ABSENT,
            nameLabel = app.treelune.core.fields.CoreFields.TITLE_LABEL,
            timestamp = CoreFieldUsage.OPTIONAL,
            data = listOf(
                FixedField(
                    FieldDefinition(
                        name = "content",
                        displayName = s.tool("field_content"),
                        description = s.tool("schema_data_content"),
                        type = FieldType.TEXT,
                        alwaysVisible = false,
                        config = mapOf("length" to TextLength.UNLIMITED.name)
                    ),
                    required = true
                )
            ),
            state = listOf(
                StateField(
                    FieldDefinition(
                        name = "position",
                        displayName = s.tool("field_position"),
                        description = s.tool("schema_data_position"),
                        type = FieldType.NUMERIC,
                        alwaysVisible = false,
                        config = mapOf("min" to 0, "decimals" to 0)
                    ),
                    filterable = false,
                    sortable = true
                )
            )
        )
    }

    override fun getEntryMeanings(context: Context): app.treelune.core.fields.EntryMeanings {
        val s = Strings.`for`(tool = "notes", context = context)
        return app.treelune.core.fields.EntryMeanings(
            name = s.tool("entry_name"),
            timestamp = s.tool("entry_timestamp"),
            extra = s.tool("entry_extra"),
            state = s.tool("entry_state")
        )
    }

    override fun getDefaultIconName(): String {
        return "sticky-note"
    }

    override fun getSuggestedIcons(): List<String> {
        return listOf("sticky-note", "notepad-text", "notebook-pen")
    }

    override fun getService(context: Context): ExecutableService {
        return app.treelune.core.services.ToolDataService(context)
    }

    override suspend fun settleEntries(entries: suspend () -> List<ToolDataEntity>, writtenId: String?): List<ToolDataEntity> =
        app.treelune.core.tools.ManualOrder.settle(entries(), writtenId)

    override fun getDatabaseEntities(): List<Class<*>> {
        return listOf(ToolDataEntity::class.java)
    }

    override val tileSecond = app.treelune.core.tools.IconSecond.GESTURE

    override fun gestures(config: JSONObject, context: Context) = listOf(app.treelune.core.gestures.Gestures.add(context))

    override fun holdsGesture(config: JSONObject, name: String) = name == app.treelune.core.gestures.Gestures.ADD

    @Composable
    override fun rememberTile(tool: app.treelune.core.database.entities.ToolInstance, open: (app.treelune.core.tools.OpenAt) -> Unit): app.treelune.core.tools.ToolTile =
        app.treelune.tools.notes.ui.rememberNotesTile(tool, open)

    @Composable
    override fun getUsageScreen(
        toolInstanceId: String,
        configJson: String,
        zoneName: String,
        onNavigateBack: () -> Unit,
        onLongClick: () -> Unit,
        openAt: app.treelune.core.tools.OpenAt?
    ) {
        NotesScreen(
            toolInstanceId = toolInstanceId,
            zoneName = zoneName,
            onNavigateBack = onNavigateBack,
            onConfigureClick = onLongClick,
            openAt = openAt
        )
    }

}
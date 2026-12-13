package app.treelune.tools.journal

import android.content.Context
import androidx.compose.runtime.Composable
import app.treelune.core.tools.ToolTypeContract
import app.treelune.core.services.ExecutableService
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.strings.Strings
import app.treelune.core.validation.Schema
import app.treelune.core.validation.SchemaCategory
import app.treelune.core.validation.FieldLimits
import app.treelune.tools.journal.ui.JournalScreen
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FixedField
import app.treelune.core.fields.TextLength
import org.json.JSONObject

/**
 * Journal Tool Type implementation
 * Provides static metadata for journal tool instances
 *
 * Journal entries are timestamped entries with title and content,
 * sorted chronologically.
 */
object JournalToolType : ToolTypeContract {

    override fun showsComputedFields(): Boolean = true

    override fun getDisplayName(context: Context): String {
        val s = Strings.`for`(tool = "journal", context = context)
        return s.tool("display_name")
    }

    override fun getGuideConfig(context: Context): String = Strings.`for`(tool = "journal", context = context).tool("guide_config")
    override fun getGuideScreen(context: Context): String = Strings.`for`(tool = "journal", context = context).tool("guide_screen")
    override fun getUsage(context: Context): String {
        val s = Strings.`for`(tool = "journal", context = context)
        return s.tool("usage")
    }

    override fun getFamily() = app.treelune.core.tools.ToolFamily.NOTE

    override fun getDefaultTileSize(): app.treelune.core.look.TileSize = app.treelune.core.look.TileSize.of(4, 2)
    override fun getItemSpec(): app.treelune.core.look.ItemSpec? = app.treelune.core.look.ItemSpec.LINES


    override fun getDefaultShowFieldLabels(): Boolean = true

    /** A journal's own setting: in which order its entries are shown. */
    override fun getConfigSettings(context: Context): List<app.treelune.core.fields.settings.SettingNode> {
        val s = Strings.`for`(tool = "journal", context = context)
        val orders = listOf("ascending", "descending")
        return listOf(app.treelune.core.fields.settings.SettingNode.Field(
            app.treelune.core.fields.FieldDefinition("sort_order", s.tool("field_sort_order"), s.tool("schema_config_sort_order"),
                app.treelune.core.fields.FieldType.CHOICE, false,
                mapOf("options" to app.treelune.core.fields.ChoiceSettings.storedOptions(orders, orders.associateWith { s.tool("sort_order_$it") }))),
            required = true,
            default = "descending"
        ))
    }

    /**
     * A journal entry: a titled, dated text. Its date is required, since the journal is read in
     * date order.
     */
    override fun getEntryFields(config: JSONObject, context: Context): EntryFields {
        val s = Strings.`for`(tool = "journal", context = context)
        return EntryFields(
            name = CoreFieldUsage.REQUIRED,
            nameLabel = app.treelune.core.fields.CoreFields.TITLE_LABEL,
            timestamp = CoreFieldUsage.REQUIRED,
            data = listOf(
                FixedField(
                    FieldDefinition(
                        name = "content",
                        displayName = s.tool("field_content"),
                        description = s.tool("schema_data_content"),
                        type = FieldType.TEXT,
                        alwaysVisible = false,
                        config = mapOf("length" to TextLength.UNLIMITED.name)
                    )
                )
            )
        )
    }

    override fun getEntryMeanings(context: Context): app.treelune.core.fields.EntryMeanings {
        val s = Strings.`for`(tool = "journal", context = context)
        return app.treelune.core.fields.EntryMeanings(
            name = s.tool("entry_name"),
            timestamp = s.tool("entry_timestamp"),
            extra = s.tool("entry_extra")
        )
    }

    override fun getDefaultIconName(): String {
        return "book-open"
    }

    override fun getSuggestedIcons(): List<String> {
        return listOf(
            "book-open",
            "notebook",
            "pen-line",
            "calendar-days",
            "heart",
            "sparkles",
            "moon"
        )
    }

    override fun getService(context: Context): ExecutableService {
        return app.treelune.core.services.ToolDataService(context)
    }

    override fun getDatabaseEntities(): List<Class<*>> {
        return listOf(ToolDataEntity::class.java)
    }

    override val tileSecond = app.treelune.core.tools.IconSecond.GESTURE

    override fun gestures(config: JSONObject, context: Context) = listOf(app.treelune.core.gestures.Gestures.add(context))

    override fun holdsGesture(config: JSONObject, name: String) = name == app.treelune.core.gestures.Gestures.ADD

    @Composable
    override fun rememberTile(tool: app.treelune.core.database.entities.ToolInstance, open: (app.treelune.core.tools.OpenAt) -> Unit): app.treelune.core.tools.ToolTile =
        app.treelune.tools.journal.ui.rememberJournalTile(tool, open)

    @Composable
    override fun getUsageScreen(
        toolInstanceId: String,
        configJson: String,
        zoneName: String,
        onNavigateBack: () -> Unit,
        onLongClick: () -> Unit,
        openAt: app.treelune.core.tools.OpenAt?
    ) {
        JournalScreen(
            toolInstanceId = toolInstanceId,
            zoneName = zoneName,
            onNavigateBack = onNavigateBack,
            onConfigureClick = onLongClick,
            openAt = openAt
        )
    }

}

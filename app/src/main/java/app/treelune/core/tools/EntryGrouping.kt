package app.treelune.core.tools

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.fields.draftFieldDefinitions
import app.treelune.core.fields.toFieldDefinitions
import org.json.JSONObject

/**
 * The entries of a tool grouped by one of its user's fields, a choice of a single answer
 * ([KEY], « Group by »), none by default: a section per option, in the order of the options, an
 * empty one hidden, the entries without a value in « Without [field] », last. Offered to a tool
 * type that orders its entries by hand (Notes, List): within a section the manual order holds,
 * the position staying one for the whole tool (ManualOrder), so nothing changes to the storage
 * nor for the AI; an entry moves by hand within its section only, and changes section by
 * changing its field. The tile shows the entries in the page's order, without headers.
 */
object EntryGrouping {

    /** The setting: the name of the field the entries are grouped by. */
    const val KEY = "group_by"

    /** The setting, edited by [editor]: a field of the tool, chosen among those it groups by. */
    fun node(text: (String) -> String): SettingNode.Field = SettingNode.Field(
        FieldDefinition(KEY, text("group_by_label"), text("group_by_description"), FieldType.TEXT, false, mapOf("length" to TextLength.SHORT.name))
    )

    /** The fields of [config], stored or being edited, the entries can be grouped by: its user's fields that take a single choice. */
    fun fields(config: JSONObject): List<FieldDefinition> =
        (config.optJSONArray(ToolConfigSettings.EXTRA_FIELDS)?.draftFieldDefinitions() ?: emptyList())
            .filter { it.type == FieldType.CHOICE && !ChoiceSettings.fromConfig(it.config).shape.isList }

    /** The field [config] groups its entries by; null for none. */
    fun field(config: JSONObject): FieldDefinition? =
        config.optString(KEY).takeIf { it.isNotEmpty() && !config.isNull(KEY) }?.let { name -> fields(config).firstOrNull { it.name == name } }

    /**
     * Why [config] cannot be saved for its grouping: the field it groups by removed, or no longer
     * a choice of a single answer; null when it can.
     */
    fun refusal(config: JSONObject, text: (String) -> String): String? {
        val name = config.optString(KEY).takeIf { it.isNotEmpty() && !config.isNull(KEY) } ?: return null
        val all = config.optJSONArray(ToolConfigSettings.EXTRA_FIELDS)?.toFieldDefinitions() ?: emptyList()
        val field = all.firstOrNull { it.name == name } ?: return text("group_by_error_missing").format(name)
        if (fields(config).none { it.name == name }) return text("group_by_error_shape").format(field.displayName)
        return null
    }

    /** One section: the option it holds, null for the entries without a value, its title, its entries. */
    class Section<T>(val option: String?, val title: String, val items: List<T>)

    /**
     * [items], in their order, in the sections of [field]: one per option holding some, in the
     * order of the options, then those without a value (or with an option no longer listed).
     */
    fun <T> sections(field: FieldDefinition, items: List<T>, valueOf: (T) -> Any?, text: (String) -> String): List<Section<T>> {
        val choice = ChoiceSettings.fromConfig(field.config)
        val byOption = items.groupBy { item -> valueOf(item)?.toString()?.takeIf { it in choice.options } }
        return choice.options.mapNotNull { option -> byOption[option]?.let { Section(option, choice.labelOf(option), it) } } +
            listOfNotNull(byOption[null]?.let { Section(null, text("group_by_without").format(field.displayName), it) })
    }

    /** [items] in the order of the page: section after section, without headers; as they are without grouping. */
    fun <T> ordered(config: JSONObject, items: List<T>, valueOf: (T) -> Any?, text: (String) -> String): List<T> =
        field(config)?.let { field -> sections(field, items, valueOf, text).flatMap { it.items } } ?: items

    /**
     * The editor of [KEY] over [config] being edited: a choice among its fields of a single
     * answer, or none; nothing shown while it has none.
     */
    fun editor(config: JSONObject, text: (String) -> String): app.treelune.core.fields.settings.SettingEditor = object : app.treelune.core.fields.settings.SettingEditor {
        @androidx.compose.runtime.Composable
        override fun Edit(value: Any?, onChange: (Any?) -> Unit) {
            val offered = fields(config)
            if (offered.isEmpty()) return
            val none = text("group_by_none")
            val labels = listOf(none to null) + offered.map { it.displayName to it.name }
            app.treelune.core.ui.UI.FormSelection(
                label = text("group_by_label"),
                options = labels.map { it.first },
                selected = labels.firstOrNull { it.second == value }?.first ?: none,
                onSelect = { label -> onChange(labels.first { it.first == label }.second) },
                required = false
            )
        }
    }
}

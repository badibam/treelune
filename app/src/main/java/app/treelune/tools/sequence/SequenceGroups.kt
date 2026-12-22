package app.treelune.tools.sequence

import android.content.Context
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.ChoiceShape
import app.treelune.core.fields.EntrySort
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.formatValue
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.selectors.PointerDescription
import org.json.JSONArray
import org.json.JSONObject

/**
 * The lists « Start » opens (a medium's entries, the programs) grouped by the first field of
 * their sort ([KEY]), off by default: a title where its value changes. The sort already puts
 * those of one value side by side, so the groups come in its order and need no field of their
 * own, which could contradict it — where Notes and Lists, ordered by hand, choose one
 * (EntryGrouping). Without a sort, or its first field of a type that makes no groups, the list
 * shows ungrouped and the config says why ([refusal]); the config is saved all the same.
 */
object SequenceGroups {

    /** The setting: whether the list is grouped by the first field of its sort. */
    const val KEY = "group_by_sort"

    /** What the first field of the sort gives. */
    sealed interface By {
        data class Field(val path: String, val field: FieldDefinition) : By
        /** No sort */
        data object NoSort : By
        /** A field that makes no groups, by its name; its path when its tool no longer has it */
        data class Unfit(val name: String) : By
    }

    /** Whether [field] makes groups: one option of a choice, a yes/no, a number. */
    fun groups(field: FieldDefinition): Boolean = when (field.type) {
        FieldType.CHOICE -> ChoiceSettings.fromConfig(field.config).shape == ChoiceShape.SINGLE
        FieldType.BOOLEAN, FieldType.NUMERIC, FieldType.SCALE -> true
        else -> false
    }

    /** The sort of what [config] offers, as stored; null for a variant that offers nothing to choose. */
    private fun sort(config: JSONObject): JSONArray? = when (SequenceVariants.of(config)) {
        SequenceVariants.MEDIA -> config.optJSONObject(SequenceVariants.MEDIA_SOURCE)?.optJSONArray("sort")
        SequenceVariants.PROGRAMS -> config.optJSONArray(SequenceVariants.PROGRAM_SORT)
        else -> null
    }

    /**
     * What [config] groups its list by; null when it does not ask to.
     *
     * @throws IllegalStateException when the fields of a medium's source cannot be read
     */
    suspend fun of(context: Context, config: JSONObject, s: StringsContext): By? {
        if (!config.optBoolean(KEY, false)) return null
        val path = sort(config)?.let { json -> EntrySort.read(json) { s.shared(it) } }?.firstOrNull()?.field ?: return By.NoSort
        val fields = if (SequenceVariants.of(config) == SequenceVariants.PROGRAMS) SequencePlayable.fields(context, config, s) else {
            val toolId = config.optJSONObject(SequenceVariants.MEDIA_SOURCE)?.optJSONObject("target")?.optString("id")?.takeIf { it.isNotEmpty() } ?: return By.NoSort
            ToolFields.filterable(toolId, context, s, sortKeys = true)
        }
        val field = fields[path] ?: return By.Unfit(path)
        return if (groups(field)) By.Field(path, field) else By.Unfit(field.displayName)
    }

    /** Why the list shows ungrouped though asked to be; null when it is grouped, or not asked to. */
    fun refusal(by: By?, s: StringsContext): String? = when (by) {
        null, is By.Field -> null
        By.NoSort -> s.tool("group_by_sort_none")
        is By.Unfit -> s.tool("group_by_sort_unfit").format(by.name)
    }

    /**
     * The title over each of [items], in their order: an option as it reads, a number or a yes/no
     * after the field's name (« Cycle 2 »), « Without [field] » for one without a value; null
     * when they are not grouped.
     *
     * @param valueOf An item's value at the path of the field
     */
    fun <T> titles(by: By?, items: List<T>, context: Context, s: StringsContext, valueOf: (T, String) -> Any?): List<String>? {
        val (path, field) = by as? By.Field ?: return null
        return items.map { item ->
            val value = valueOf(item, path)
            when {
                field.type == FieldType.CHOICE && value is String -> ChoiceSettings.fromConfig(field.config).labelOf(value)
                field.type == FieldType.BOOLEAN && value is Boolean -> s.tool("group_by_sort_yes_no").format(field.displayName, field.formatValue(value, context))
                field.type == FieldType.SCALE && value is Number -> "${field.displayName} ${PointerDescription.value(field, value, s)}"
                field.type == FieldType.NUMERIC && value is Number -> "${field.displayName} ${field.formatValue(value, context)}"
                // No value, or a computed one that could not be: what the sort puts last
                else -> s.shared("group_by_without").format(field.displayName)
            }
        }
    }
}

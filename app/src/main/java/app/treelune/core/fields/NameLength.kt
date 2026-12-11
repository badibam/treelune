package app.treelune.core.fields

import android.content.Context
import org.json.JSONObject

/**
 * How long the name of an entry may be, set in its tool's config under [KEY]: a text field's
 * lengths, those a name can hold (short, medium, long), short by default. Offered to a tool
 * type that declares it: it puts [node] among its config settings, under its own label, and
 * gives [read] to its entry fields (EntryFields.nameLength), which the schema, the AI and a
 * change of config read; a change to a shorter length cuts the names longer than it
 * (EntryMigration, `names_cut`), agreed to like a removed value. A Records tool's names and a
 * List's items take it.
 */
object NameLength {

    /** The key of the setting, the same in every tool type that declares it. */
    const val KEY = "name_length"

    /** The lengths a name may take. */
    val LENGTHS = listOf(TextLength.SHORT, TextLength.MEDIUM, TextLength.LONG)

    /** The setting under [label], [description] saying what the tool's names are, the lengths named by the core. */
    fun node(label: String, description: String, context: Context): app.treelune.core.fields.settings.SettingNode.Field {
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        return app.treelune.core.fields.settings.SettingNode.Field(
            FieldDefinition(KEY, label, description, FieldType.CHOICE, false, mapOf("options" to ChoiceSettings.storedOptions(
                LENGTHS.map { it.name },
                LENGTHS.associate { it.name to s.shared("text_length_${it.name.lowercase()}_display_name") }))),
            required = true,
            default = TextLength.SHORT.name
        )
    }

    /** The length of a name in [config] of a tool of [toolType], its default when the config says none. */
    fun read(toolType: app.treelune.core.tools.ToolTypeContract, config: JSONObject, context: Context): TextLength =
        TextLength.valueOf(app.treelune.core.tools.ToolConfigSettings.read(toolType, config, context).string(KEY)!!)
}

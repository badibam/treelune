package app.treelune.tools.study

import android.content.Context
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.draftFieldDefinitions
import app.treelune.core.fields.settings.RowFields
import app.treelune.core.strings.Strings
import app.treelune.core.utils.LogManager
import org.json.JSONObject

/**
 * The fields a Study tool's form offers where a setting names one (RowFields): its tiles', its
 * order's and its directions' faces. Questions written here: the user's fields of the config, those
 * saved, whose names are given. Lines of another tool: the fields of its source; until one is
 * chosen there are none, and a source that does not read is logged and offers none, the config's
 * check (StudyToolType.refuseConfig) naming it at the save.
 */
object StudyRowFields : RowFields {

    /** The user's fields [root] defines, by path, those without a name yet left out. */
    fun own(root: JSONObject): Map<String, FieldDefinition> =
        root.optJSONArray("extra_fields")?.draftFieldDefinitions().orEmpty().filter { it.name.isNotEmpty() }.associateBy { "extra.${it.name}" }

    override suspend fun at(root: JSONObject, path: List<Any>, context: Context): Map<String, FieldDefinition> {
        if (!StudyDeck.readsLines(root)) return own(root)
        val source = sourceId(root) ?: return emptyMap()
        return try {
            ToolFields.filterable(source, context, Strings.`for`(tool = "study", context = context))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            LogManager.ui("StudyRowFields: fields of $source not read: ${e.message}", "WARN")
            emptyMap()
        }
    }

    override fun dependsOn(root: JSONObject, path: List<Any>): Any =
        if (StudyDeck.readsLines(root)) sourceId(root) ?: "" else root.optJSONArray("extra_fields")?.toString() ?: ""

    private fun sourceId(root: JSONObject): String? =
        root.optJSONObject(StudyDeck.SOURCE)?.optJSONObject("target")?.optString("id")?.takeIf { it.isNotEmpty() }
}

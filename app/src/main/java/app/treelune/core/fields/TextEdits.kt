package app.treelune.core.fields

import org.json.JSONArray
import org.json.JSONObject

/**
 * A passage of a text field changed without sending the field whole: `edits`, beside `data` and
 * `extra` in an update of an entry, a list of `{field, old_text, new_text}` applied in order, all
 * or none, in the one write of the update. The field is a TEXT field of data or of extra, named by
 * its path (`data.body`, `extra.note`); each `old_text` occurs exactly once in the field as it
 * stands when its edit comes, otherwise the whole is refused, saying absent or present N times;
 * matched exactly, spaces and line ends included. A field both sent whole and edited is refused.
 *
 * Offered to the AI alone (the app's AI and the connector, through UPDATE_DATA): a Task's step
 * never sends it, its `append` covering what a Task does. It spares sending a long note whole to
 * change three sentences of it, and the slips of copying the rest.
 */
object TextEdits {

    /** The parameter of an update, and of each entry of a batch update. */
    const val PARAM = "edits"

    /** What applying the edits gives: the values of the fields edited, by container, or a refusal in words. */
    sealed interface Result {
        class Applied(val data: Map<String, String>, val extra: Map<String, String>) : Result
        class Refused(val error: String) : Result
    }

    /**
     * Applies [edits] to the entry whose stored values are [data] and [extra], its fields
     * [dataFields] and [extraFields]; [sentData] and [sentExtra], what the same update sends whole.
     *
     * @param text The text of a string key of the shared strings
     */
    fun apply(
        edits: JSONArray,
        data: JSONObject,
        extra: JSONObject?,
        dataFields: List<FieldDefinition>,
        extraFields: List<FieldDefinition>,
        sentData: JSONObject?,
        sentExtra: JSONObject?,
        text: (String) -> String
    ): Result {
        val values = mapOf(FieldContainer.DATA to mutableMapOf<String, String>(), FieldContainer.EXTRA to mutableMapOf<String, String>())
        for (i in 0 until edits.length()) {
            val number = i + 1
            val edit = edits.optJSONObject(i)
            val path = edit?.optString("field").orEmpty()
            val oldText = edit?.opt("old_text") as? String
            val newText = edit?.opt("new_text") as? String
            if (edit == null || oldText.isNullOrEmpty() || newText == null) return Result.Refused(text("text_edits_error_shape").format(number))
            val container = FieldContainer.entries.firstOrNull { path.startsWith(it.key + ".") }
            val name = container?.let { path.removePrefix(it.key + ".") }
            val field = when (container) {
                FieldContainer.DATA -> dataFields
                FieldContainer.EXTRA -> extraFields
                null -> emptyList()
            }.firstOrNull { it.name == name }
            if (container == null || name == null || field?.type != FieldType.TEXT) return Result.Refused(text("text_edits_error_field").format(number, path))
            val sent = if (container == FieldContainer.DATA) sentData else sentExtra
            if (sent?.has(name) == true) return Result.Refused(text("text_edits_error_sent_whole").format(path))
            val stored = if (container == FieldContainer.DATA) data else extra
            val current = values.getValue(container)[name] ?: stored?.opt(name)?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
            when (val count = occurrences(current, oldText)) {
                0 -> return Result.Refused(text("text_edits_error_absent").format(number, path))
                1 -> values.getValue(container)[name] = current.replace(oldText, newText)
                else -> return Result.Refused(text("text_edits_error_many").format(number, path, count))
            }
        }
        return Result.Applied(values.getValue(FieldContainer.DATA), values.getValue(FieldContainer.EXTRA))
    }

    /** How many times [part] occurs in [text], overlapping ones counted: one alone is unambiguous. */
    private fun occurrences(text: String, part: String): Int {
        var count = 0
        var from = text.indexOf(part)
        while (from >= 0) {
            count++
            from = text.indexOf(part, from + 1)
        }
        return count
    }
}

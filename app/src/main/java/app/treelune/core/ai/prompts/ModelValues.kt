package app.treelune.core.ai.prompts

import app.treelune.core.fields.FieldValueSchema
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.selection.Reference
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.DateTimeConverter
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeParseException

/**
 * The values of an entry in the form the model speaks, and back.
 *
 * The app stores instants and durations as milliseconds; the model reads and writes them in
 * ISO 8601 (2025-03-15T14:30:00+01:00, PT1H25M). SchemaModelView turns the schema; this turns
 * the values the schema describes, so both read the same marks (FieldValueSchema.EPOCH_MILLIS
 * and DURATION_MILLIS) and cannot disagree on where a date or a duration sits.
 *
 * A variant (oneOf, a generated config's shape per option) is followed by the branch whose
 * selector the value holds.
 *
 * The schema says where to convert, never the look of a value: a TEXT field holding
 * "2026-09-25T10:00:00" or "PT1H" stays text. A property the schema does not describe is left
 * as it is, and the validation downstream decides what it is worth.
 */
object ModelValues {

    /**
     * [value] with every stored instant and duration the [schema] marks written in ISO 8601.
     * A marked value that is not a number is left as it is: there is nothing stored to convert.
     */
    fun toModel(value: Any?, schema: JSONObject, zone: ZoneId): Any? =
        walk(value, schema) { format, leaf ->
            if (leaf !is Number) return@walk leaf
            when (format) {
                FieldValueSchema.EPOCH_MILLIS -> DateTimeConverter.timestampToISO(leaf.toLong(), zone)
                FieldValueSchema.DURATION_MILLIS -> Duration.ofMillis(leaf.toLong()).toString()
                else -> leaf
            }
        }

    /**
     * [value] with every ISO 8601 instant and duration the model wrote, where the [schema]
     * marks one, turned into milliseconds. A number there is kept, being already the stored form.
     *
     * @throws IllegalArgumentException on a marked string that does not read, naming it: left
     *   as text, it would only be refused later as a string where a number was expected
     */
    fun fromModel(value: Any?, schema: JSONObject, zone: ZoneId): Any? =
        walk(value, schema) { format, leaf ->
            // A reference sent back as it was read carries the name it was shown with: only
            // what designates the thing is stored
            if (format == FieldValueSchema.REFERENCE) return@walk withoutName(leaf)
            // Files sent back as they were read, each with its description: only the ids are stored
            if (format == FieldValueSchema.FILES) return@walk idsOf(leaf).let { if (leaf is JSONArray) JSONArray(it) else it }
            if (leaf !is String) return@walk leaf
            when (format) {
                FieldValueSchema.EPOCH_MILLIS -> DateTimeConverter.isoToTimestamp(leaf, zone)
                FieldValueSchema.DURATION_MILLIS -> parseDuration(leaf)
                else -> leaf
            }
        }

    /** The references [value] holds where [schema] marks one (FieldValueSchema.REFERENCE). */
    fun references(value: Any?, schema: JSONObject): List<Reference> {
        val found = mutableListOf<Reference>()
        walk(value, schema) { format, node ->
            if (format == FieldValueSchema.REFERENCE) ReferenceTarget.referenceOf(node)?.let { found.add(it) }
            node
        }
        return found
    }

    /**
     * [value] with each reference the [schema] marks given the current name of what it designates
     * ([names]), or `"deleted": true` when that no longer exists: the model reads a reference as
     * the screen shows it.
     */
    fun withReferenceNames(value: Any?, schema: JSONObject, names: Map<Reference, String?>): Any? =
        walk(value, schema) { format, node ->
            val reference = ReferenceTarget.referenceOf(node).takeIf { format == FieldValueSchema.REFERENCE } ?: return@walk node
            // Whole, a row with its view and its row
            val shown = LinkedHashMap<String, Any?>(JsonUtils.toMap(reference.toJson()))
            names[reference]?.let { shown["name"] = it } ?: run { shown["deleted"] = true }
            shown
        }

    /** The file ids [value] holds where [schema] marks a list of files (FieldValueSchema.FILES). */
    fun fileIds(value: Any?, schema: JSONObject): List<String> {
        val found = mutableListOf<String>()
        walk(value, schema) { format, node ->
            if (format == FieldValueSchema.FILES) found.addAll(idsOf(node).filterIsInstance<String>())
            node
        }
        return found
    }

    /**
     * [value] with each list of files the [schema] marks written as the model reads it: each id
     * with its kind, its size and what goes with its kind ([files], by id) — an image's width
     * and height, a medium's length, a text's name and lines —, never the file itself; an id no file has is written alone, `"missing": true`.
     */
    fun withFileDescriptions(value: Any?, schema: JSONObject, files: Map<String, app.treelune.core.files.FileEntity>): Any? =
        walk(value, schema) { format, node ->
            if (format != FieldValueSchema.FILES) return@walk node
            val shown = idsOf(node).map { id ->
                val file = files[id]
                if (file == null) linkedMapOf("id" to id, "missing" to true)
                else linkedMapOf<String, Any?>("id" to id, "kind" to file.kind, "size_bytes" to file.sizeBytes).apply {
                    file.width?.let { put("width", it) }
                    file.height?.let { put("height", it) }
                    // A length faces the AI in ISO 8601, as every duration does
                    file.durationMs?.let { put("duration", Duration.ofMillis(it).toString()) }
                    file.name?.let { put("name", it) }
                    file.lineCount?.let { put("line_count", it) }
                }
            }
            if (node is JSONArray) JSONArray(shown.map { JSONObject(it as Map<*, *>) }) else shown
        }

    /**
     * The ids of a list of files, each written as its id or as the object it was read as
     * (`{"id", "kind", …}`); anything else is left for the validation to refuse.
     */
    private fun idsOf(node: Any): List<Any?> {
        val items: List<Any?> = when (node) {
            is JSONArray -> (0 until node.length()).map { node.get(it) }
            is List<*> -> node
            else -> return listOf(node)
        }
        return items.map { item ->
            when (item) {
                is JSONObject -> item.opt("id")
                is Map<*, *> -> item["id"]
                else -> item
            }
        }
    }

    private fun withoutName(node: Any): Any = when (node) {
        is JSONObject -> JSONObject(node.toString()).apply { remove("name"); remove("deleted") }
        is Map<*, *> -> node.filterKeys { it != "name" && it != "deleted" }
        else -> node
    }

    /**
     * Rebuild [value] along [schema]: objects by their properties, lists by their items, and a
     * leaf through [convert] with the format its schema carries. An object whose schema is marked
     * as a reference goes through [convert] whole.
     */
    private fun walk(value: Any?, schema: JSONObject, convert: (String, Any) -> Any): Any? {
        if (schema.optString("format") == FieldValueSchema.REFERENCE && value != null && value != JSONObject.NULL) {
            return convert(FieldValueSchema.REFERENCE, value)
        }
        // A list of files goes through [convert] whole, being read with more than its ids
        if (schema.optString("format") == FieldValueSchema.FILES && value != null && value != JSONObject.NULL) {
            return convert(FieldValueSchema.FILES, value)
        }
        // A variant: the branch whose selector the value holds. None or several leave the value
        // as it is, for the validation to name what is wrong with it.
        schema.optJSONArray("oneOf")?.let { branches ->
            val branch = (0 until branches.length()).map { branches.getJSONObject(it) }
                .filter { holdsSelectors(value, it) }
                .singleOrNull()
            return if (branch != null) walk(value, branch, convert) else value
        }
        return when (value) {
            null, JSONObject.NULL -> value
            is JSONObject -> {
                val properties = schema.optJSONObject("properties")
                val result = JSONObject()
                value.keys().forEach { key ->
                    val child = properties?.optJSONObject(key)
                    val item = value.get(key)
                    result.put(key, if (child != null) walk(item, child, convert) else item)
                }
                result
            }
            is Map<*, *> -> {
                val properties = schema.optJSONObject("properties")
                value.entries.associate { (key, item) ->
                    val child = properties?.optJSONObject(key.toString())
                    key.toString() to (if (child != null) walk(item, child, convert) else item)
                }
            }
            is JSONArray -> {
                val items = schema.optJSONObject("items")
                val result = JSONArray()
                for (i in 0 until value.length()) {
                    val item = value.get(i)
                    result.put(if (items != null) walk(item, items, convert) else item)
                }
                result
            }
            is List<*> -> {
                val items = schema.optJSONObject("items")
                value.map { if (items != null) walk(it, items, convert) else it }
            }
            else -> {
                val format = schema.optString("format")
                if (format.isEmpty()) value else convert(format, value)
            }
        }
    }

    /**
     * Whether [value] holds every constant [branch] requires of its properties, a selector left
     * out holding its default, as the service reads it (ToolConfigSettings.withDefaults): a
     * Sequence's expiry, beside its variant. A branch that branches again (two variants in one
     * object) has no properties of its own: it holds when one of its branches does.
     */
    private fun holdsSelectors(value: Any?, branch: JSONObject): Boolean {
        branch.optJSONArray("oneOf")?.takeIf { !branch.has("properties") }?.let { nested ->
            return (0 until nested.length()).any { holdsSelectors(value, nested.getJSONObject(it)) }
        }
        val properties = branch.optJSONObject("properties") ?: return false
        return properties.keys().asSequence().all { key ->
            val property = properties.getJSONObject(key)
            if (!property.has("const")) return@all true
            val held = when (value) {
                is JSONObject -> value.opt(key)
                is Map<*, *> -> value[key]
                else -> null
            }?.takeIf { it != JSONObject.NULL } ?: property.opt("default")
            held == property.get("const")
        }
    }

    /** An ISO 8601 duration in milliseconds. Days are read as 24 hours, as java.time does. */
    private fun parseDuration(iso: String): Long =
        try {
            Duration.parse(iso).toMillis()
        } catch (e: DateTimeParseException) {
            throw IllegalArgumentException("Invalid ISO 8601 duration: $iso", e)
        }
}

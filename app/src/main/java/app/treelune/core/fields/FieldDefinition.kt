package app.treelune.core.fields

import android.content.Context
import app.treelune.core.markup.Markup
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Definition of a custom field that can be added to tool instances.
 *
 * Custom fields are user-defined fields that extend the data structure of tool entries.
 * Each field has a stable technical name (generated once, immutable) and a display name
 * that can be modified by the user.
 *
 * @property name Technical identifier in snake_case (generated once, immutable after creation)
 * @property displayName User-facing name (editable)
 * @property description Optional documentation for the field (visible in schema and config UI)
 * @property type Field type (immutable after creation)
 * @property alwaysVisible Whether to display the field in read mode even when empty
 * @property config Type-specific configuration (required for types like SCALE)
 * @property defaultValue A value of this field, in its stored form, suggested for a new entry:
 *   the form prefills it, a quick action applies it, the AI reads it in the schema. Never written
 *   by the service on its own: an absent value means "no answer" (docs/DATA.md)
 * @property aiReadOnly Whether the AI only reads it: a write of the AI, a routine or an AI come
 *   through the MCP server that holds it is refused (AiReadOnly); the rest of the app writes it
 * @property own The settings a tool type adds to its user's fields (ToolTypeContract.userFieldNodes),
 *   by key, as stored: a question's condition. Read and written back with the rest, so a list of
 *   fields rewritten keeps them; only the tool type that declares them reads them
 */
data class FieldDefinition(
    val name: String,
    val displayName: String,
    val description: String?,
    val type: FieldType,
    val alwaysVisible: Boolean,
    val config: Map<String, Any>?,
    val defaultValue: Any? = null,
    val aiReadOnly: Boolean = false,
    val own: Map<String, Any> = emptyMap()
)

/** The key of FieldDefinition.aiReadOnly, in a field's definition and in the schema of its value. */
const val AI_READ_ONLY = "ai_read_only"

/** The keys of a field's definition itself; any other key of its element is its tool type's (FieldDefinition.own). */
val FIELD_DEFINITION_KEYS = setOf("name", "display_name", "description", "type", "always_visible", "config", "default_value", AI_READ_ONLY)

/**
 * Converts this FieldDefinition to a JSONObject for storage/transmission.
 */
fun FieldDefinition.toJson(): JSONObject {
    return JSONObject().apply {
        // A field that has not been named yet leaves the key out: the schema allows an absent
        // name, since the service assigns it, but an empty one fails its pattern and minLength.
        if (name.isNotEmpty()) {
            put("name", name)
        }
        put("display_name", displayName)
        if (description != null) {
            put("description", description)
        }
        put("type", type.name)
        put("always_visible", alwaysVisible)
        if (config != null) {
            put("config", JSONObject(config))
        }
        defaultValue?.let { put("default_value", JSONObject.wrap(it)) }
        if (aiReadOnly) put(AI_READ_ONLY, true)
        own.forEach { (key, value) -> put(key, JSONObject.wrap(value)) }
    }
}

/**
 * Parses a FieldDefinition from a JSONObject.
 *
 * @throws ValidationException if the field type is not supported or parsing fails
 */
fun JSONObject.toFieldDefinition(): FieldDefinition {
    return try {
        FieldDefinition(
            name = optString("name"),
            displayName = getString("display_name"),
            description = optString("description").takeIf { it.isNotEmpty() },
            type = try {
                FieldType.valueOf(getString("type"))
            } catch (e: IllegalArgumentException) {
                throw ValidationException(
                    "Custom field type '${getString("type")}' not supported. Please update the app."
                )
            },
            alwaysVisible = optBoolean("always_visible", false),
            config = optJSONObject("config")?.toFieldConfig(),
            defaultValue = app.treelune.core.utils.JsonUtils.toValue(opt("default_value")?.takeIf { it != JSONObject.NULL }),
            aiReadOnly = optBoolean(AI_READ_ONLY, false),
            own = toFieldConfig().filterKeys { it !in FIELD_DEFINITION_KEYS }
        )
    } catch (e: ValidationException) {
        throw e
    } catch (e: Exception) {
        throw ValidationException("Failed to parse custom field: ${e.message}", e)
    }
}

/**
 * Converts a field's config JSONObject to the Map form FieldDefinition holds, all the way down:
 * JSONArrays become Lists and JSONObjects become Maps, inside a list too (a CHOICE's options are
 * a list of groups).
 */
fun JSONObject.toFieldConfig(): Map<String, Any> =
    // A setting set to null reads as one left out, by every reader of a config
    @Suppress("UNCHECKED_CAST") (app.treelune.core.utils.JsonUtils.toMap(this).filterValues { it != null } as Map<String, Any>)

/**
 * The fields of a config being edited, those that read: one just added has no name or no type
 * yet, and is left out until it has. For a screen over a draft alone; a config stored has only
 * fields that read (toFieldDefinitions), the service refusing one that does not, named.
 */
fun JSONArray.draftFieldDefinitions(): List<FieldDefinition> = (0 until length()).mapNotNull { i ->
    val field = optJSONObject(i)?.takeIf { it.optString("display_name").isNotBlank() && it.optString("type").isNotBlank() } ?: return@mapNotNull null
    try { field.toFieldDefinition() } catch (e: ValidationException) { null }
}

/**
 * Parses a list of FieldDefinitions from a JSONArray.
 */
fun JSONArray.toFieldDefinitions(): List<FieldDefinition> {
    val fields = mutableListOf<FieldDefinition>()
    for (i in 0 until length()) {
        fields.add(getJSONObject(i).toFieldDefinition())
    }
    return fields
}

/**
 * Converts a list of FieldDefinitions to a JSONArray.
 */
fun List<FieldDefinition>.toJsonArray(): JSONArray {
    return JSONArray().apply {
        forEach { field ->
            put(field.toJson())
        }
    }
}

/**
 * Formats a custom field value for display in the UI according to its type.
 *
 * This function provides consistent formatting across the entire UI for all field types.
 * Returns user-friendly, locale-aware formatted strings ready for display.
 *
 * @param value The raw value to format (can be null)
 * @param context Android context for accessing string resources
 * @param names For a REFERENCE field, the names of what it designates, read with the value
 *   (referenceValueTexts): a reference shown without them, or not among them, fails
 * @return Formatted string ready for display in UI
 */
fun FieldDefinition.formatValue(value: Any?, context: Context, names: Map<app.treelune.core.selection.Reference, String>? = null): String {
    val s = Strings.`for`(context = context)

    // Return "no value" for null/empty values
    if (value == null) return s.shared("label_no_value")

    return when (type) {
        // A long text on one line, its marks taken off (Markup.plain)
        FieldType.TEXT -> {
            val text = value.toString()
            if (text.isEmpty()) s.shared("label_no_value") else if (formatted()) Markup.plain(text) else text
        }

        FieldType.NUMERIC -> formatNumericValue(value, config, s)
        FieldType.SCALE -> formatScaleValue(value, config, s)
        FieldType.CHOICE, FieldType.IMAGE_ZONE -> formatChoiceValue(value, config, s)
        FieldType.BOOLEAN -> formatBooleanValue(value, config, s)
        FieldType.RANGE -> formatRangeValue(value, config, s)
        FieldType.DATE -> formatDateValue(value, s)
        FieldType.TIME -> formatTimeValue(value, config, s)
        FieldType.DATETIME -> formatDateTimeValue(value, config, s)
        FieldType.DURATION -> (value as? Number)?.let { Durations.format(it.toLong(), config, s) } ?: s.shared("label_no_value")
        // Its text is the name of what it designates, which only a read gives: the caller's, done
        // with the value (referenceValueTexts); each name of a list, joined by commas
        FieldType.REFERENCE -> {
            val read = names ?: throw IllegalStateException("field $name: a reference is shown by the names read with it, none given")
            val references = ReferenceTarget.referencesOf(value)
            if (references.isEmpty()) s.shared("label_no_value")
            else references.joinToString(", ") { read[it] ?: throw IllegalStateException("field $name: no name read for $it") }
        }
        // How many files, named by their kind when the field takes one; the files themselves shown by FieldValue
        FieldType.FILE -> FileField.ids(value).size.let { count ->
            val noun = FileField.kinds(config).singleOrNull()?.name?.lowercase() ?: "file"
            if (count == 1) s.shared("field_${noun}_count_one") else s.shared("field_${noun}_count").format(count)
        }
    }
}

/**
 * A value written out whole, to be read as text away from the app (an entry copied): what
 * [formatValue] writes, but a scale drawn as a gauge between its bounds and a choice among its
 * options. [formatValue] stays the short form, for a tile, a chart, a line.
 *
 * - a scale: `7 : (Bad) 0 [=======|---] 10 (Good)`, the gauge ten marks long;
 * - a choice of a few fixed options: every option, the chosen ones marked, `(x)` for one answer,
 *   `[x]` for several; past [DESCRIBED_OPTIONS] options, or for an open choice whose options grow
 *   without end, the answers alone;
 * - a ranking: the options in the order chosen, numbered;
 * - a long text: as it was written, its marks kept.
 */
fun FieldDefinition.describeValue(value: Any?, context: Context): String {
    val s = Strings.`for`(context = context)
    if (value == null) return s.shared("label_no_value")
    return when (type) {
        // Its marks kept: the text as it was written
        FieldType.TEXT -> value.toString().ifEmpty { s.shared("label_no_value") }
        FieldType.SCALE -> describeScale(value, config, s) ?: formatValue(value, context)
        FieldType.CHOICE, FieldType.IMAGE_ZONE -> describeChoice(value, config, s) ?: formatValue(value, context)
        else -> formatValue(value, context)
    }
}

/** A choice's options all written out up to this many; past it, the answers alone. */
const val DESCRIBED_OPTIONS = 8

/** The marks of the gauge: filled up to the value, the value, empty after it. */
private const val GAUGE_MARKS = 10

/** A scale's value with its gauge, null for a value or a config that cannot draw one. */
private fun describeScale(value: Any?, config: Map<String, Any>?, s: StringsContext): String? {
    val number = (value as? Number)?.toDouble() ?: return null
    val min = (config?.get("min") as? Number)?.toDouble() ?: return null
    val max = (config?.get("max") as? Number)?.toDouble() ?: return null
    if (max <= min) return null
    val step = (config["step"] as? Number)?.toDouble() ?: 1.0
    val decimals = app.treelune.core.ui.SliderSteps.decimals(min, step)
    fun shown(n: Double) = String.format(java.util.Locale.getDefault(), "%.${decimals}f", n)
    val line = listOfNotNull(
        (config["min_label"] as? String)?.let { "($it)" }, shown(min), scaleGauge(number, min, max), shown(max),
        (config["max_label"] as? String)?.let { "($it)" }
    ).joinToString(" ")
    return s.shared("field_scale_line").format(shown(number), line)
}

/**
 * The gauge of [number] between [min] and [max]: filled up to it, the value marked, empty after,
 * ten marks long whatever the scale, a value outside the bounds at the nearest end. A drawing,
 * not words: the same in every language.
 */
internal fun scaleGauge(number: Double, min: Double, max: Double): String {
    val filled = Math.round((number - min) / (max - min) * GAUGE_MARKS).toInt().coerceIn(0, GAUGE_MARKS)
    return "[" + "=".repeat(filled) + "|" + "-".repeat(GAUGE_MARKS - filled) + "]"
}

/** A choice among its options, null when its answers alone are written (formatValue). */
private fun describeChoice(value: Any?, config: Map<String, Any>?, s: StringsContext): String? {
    val settings = ChoiceSettings.fromConfig(config)
    if (settings.shape == ChoiceShape.ORDERED || settings.open || settings.options.size > DESCRIBED_OPTIONS) return null
    val chosen = if (settings.shape.isList) (value as? List<*>)?.map { it.toString() } ?: return null else listOf(value.toString())
    val (marked, unmarked) = if (settings.shape.isList) "field_choice_marked_many" to "field_choice_unmarked_many"
                             else "field_choice_marked_one" to "field_choice_unmarked_one"
    // An answer no longer among the options still shows, after them
    val options = settings.options + chosen.filter { it !in settings.options }
    return options.joinToString("  ") { option -> s.shared(if (option in chosen) marked else unmarked).format(settings.labelOf(option)) }
}

/**
 * Format NUMERIC value with exactly its decimals (72 with 2 decimals is 72.00) and its unit
 */
private fun formatNumericValue(value: Any?, config: Map<String, Any>?, s: StringsContext): String {
    val number = (value as? Number)?.toDouble() ?: return s.shared("label_no_value")

    val decimals = (config?.get("decimals") as? Number)?.toInt() ?: 0
    val unit = config?.get("unit") as? String

    val formatted = NumericPrecision.format(number, decimals)

    val unitSuffix = unit?.let { " $it" } ?: ""
    return "$formatted$unitSuffix"
}

/**
 * Format SCALE value with range and labels
 * Format: "value (min to max - "min_label" to "max_label")", worded by the strings
 */
private fun formatScaleValue(value: Any?, config: Map<String, Any>?, s: StringsContext): String {
    val number = (value as? Number)?.toDouble() ?: return s.shared("label_no_value")

    val min = (config?.get("min") as? Number)?.toDouble() ?: 0.0
    val max = (config?.get("max") as? Number)?.toDouble() ?: 10.0
    val step = (config?.get("step") as? Number)?.toDouble() ?: 1.0

    // As many decimals as the scale's stops carry: 7 on a scale of whole numbers, never 7.0
    val decimals = app.treelune.core.ui.SliderSteps.decimals(min, step)
    fun shown(n: Double) = String.format(java.util.Locale.getDefault(), "%.${decimals}f", n)

    val minLabel = config?.get("min_label") as? String
    val maxLabel = config?.get("max_label") as? String

    return if (minLabel != null && maxLabel != null) {
        s.shared("field_scale_value_with_labels").format(shown(number), shown(min), shown(max), minLabel, maxLabel)
    } else {
        s.shared("field_scale_value").format(shown(number), shown(min), shown(max))
    }
}

/**
 * Format CHOICE value (one option, or a list of them in the order stored; a ranking numbered in
 * the order chosen)
 */
private fun formatChoiceValue(value: Any?, config: Map<String, Any>?, s: StringsContext): String {
    val settings = ChoiceSettings.fromConfig(config)
    return if (settings.shape.isList) {
        val list = value as? List<*>
        if (list.isNullOrEmpty()) {
            s.shared("label_no_value")
        } else if (settings.shape == ChoiceShape.ORDERED) {
            list.mapIndexed { i, option -> s.shared("field_choice_rank").format((i + 1).toString(), settings.labelOf(option.toString())) }.joinToString(", ")
        } else {
            list.joinToString(", ") { settings.labelOf(it.toString()) }
        }
    } else {
        val str = value as? String
        when {
            str.isNullOrEmpty() -> s.shared("label_no_value")
            // A touch beside every zone of an image
            str == ImageZoneField.OUTSIDE && config?.containsKey(ImageZoneField.ZONES) == true -> s.shared("image_zone_outside")
            else -> settings.labelOf(str)
        }
    }
}

/**
 * Format BOOLEAN value with user labels or default translated labels
 */
private fun formatBooleanValue(value: Any?, config: Map<String, Any>?, s: StringsContext): String {
    return when (value) {
        true -> {
            // Use user-provided label if exists, otherwise use default translated label
            config?.get("true_label") as? String ?: s.shared("label_yes")
        }
        false -> {
            // Use user-provided label if exists, otherwise use default translated label
            config?.get("false_label") as? String ?: s.shared("label_no")
        }
        else -> s.shared("label_no_value")
    }
}

/**
 * Format RANGE value with unit
 * Format: "start - end unit"
 */
private fun formatRangeValue(value: Any?, config: Map<String, Any>?, s: StringsContext): String {
    val rangeMap = value as? Map<*, *> ?: return s.shared("label_no_value")

    val start = (rangeMap["start"] as? Number)?.toDouble() ?: return s.shared("label_no_value")
    val end = (rangeMap["end"] as? Number)?.toDouble() ?: return s.shared("label_no_value")

    val decimals = (config?.get("decimals") as? Number)?.toInt() ?: 0
    val unit = config?.get("unit") as? String

    val formattedStart = NumericPrecision.format(start, decimals)
    val formattedEnd = NumericPrecision.format(end, decimals)

    val unitSuffix = unit?.let { " $it" } ?: ""
    return "$formattedStart - $formattedEnd$unitSuffix"
}

/**
 * Format DATE value (ISO 8601 YYYY-MM-DD → short format dd/MM/yyyy)
 * Uses DateUtils for consistent formatting with rest of app
 */
private fun formatDateValue(value: Any?, s: StringsContext): String {
    val dateStr = value as? String ?: return s.shared("no_value")

    // A value that is not a date is shown as it was stored, rather than as some other
    // date: the reader sees what is actually recorded.
    return app.treelune.core.utils.DateUtils.formatIsoDate(dateStr) ?: dateStr
}

/**
 * Format TIME value (HH:MM) according to display format
 * Uses DateUtils for consistent formatting with rest of app
 */
private fun formatTimeValue(value: Any?, config: Map<String, Any>?, s: StringsContext): String {
    val timeStr = value as? String ?: return s.shared("no_value")

    val format = config?.get("format") as? String ?: "24h"

    return try {
        if (format == "12h") {
            // Convert 24h to 12h format
            val parts = timeStr.split(":")
            if (parts.size == 2) {
                val hour24 = parts[0].toInt()
                val minute = parts[1]

                val period = s.shared(if (hour24 < 12) "field_time_am" else "field_time_pm")
                val hour12 = when {
                    hour24 == 0 -> 12
                    hour24 <= 12 -> hour24
                    else -> hour24 - 12
                }

                "$hour12:$minute $period"
            } else {
                timeStr
            }
        } else {
            // 24h format - use DateUtils for consistency
            val timestamp = app.treelune.core.utils.DateUtils.parseIso8601Time(timeStr)
            if (timestamp == null) timeStr else app.treelune.core.utils.DateUtils.formatTimeForDisplay(timestamp)
        }
    } catch (e: Exception) {
        timeStr // Fallback to raw string if parsing fails
    }
}

/**
 * Format DATETIME value for display. The value is milliseconds, as the field's schema says.
 */
private fun formatDateTimeValue(value: Any?, config: Map<String, Any>?, s: StringsContext): String {
    val timestamp = (value as? Number)?.toLong() ?: return s.shared("no_value")

    val timeFormat = config?.get("time_format") as? String ?: "24h"
    if (timeFormat != "12h") {
        return app.treelune.core.utils.DateUtils.formatFullDateTime(timestamp)
    }

    // DateUtils only writes 24h, so the two halves are taken apart and the hour recast.
    val formattedDate = app.treelune.core.utils.DateUtils.formatDateForDisplay(timestamp)
    val timeParts = app.treelune.core.utils.DateUtils.formatTimeForDisplay(timestamp).split(":")
    if (timeParts.size != 2) {
        return app.treelune.core.utils.DateUtils.formatFullDateTime(timestamp)
    }

    val hour24 = timeParts[0].toInt()
    val minute = timeParts[1]
    val period = s.shared(if (hour24 < 12) "field_time_am" else "field_time_pm")
    val hour12 = when {
        hour24 == 0 -> 12
        hour24 <= 12 -> hour24
        else -> hour24 - 12
    }

    return "$formattedDate $hour12:$minute $period"
}

/**
 * Exception thrown when field definition validation fails.
 */
class ValidationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The default values of these fields, by name, those that have one: what a new entry starts
 * with when the one who creates it takes the suggestion (a form, a quick action).
 */
fun List<FieldDefinition>.defaultValues(): Map<String, Any?> =
    mapNotNull { field -> field.defaultValue?.let { field.name to it } }.toMap()

/**
 * The user's fields an update of an entry sends: the values [after] holds, and null for each
 * one [before] held that is now empty. The service keeps a key it is not sent and clears one sent
 * as null, so a value emptied in a form must be sent as null to be cleared.
 */
fun extraForUpdate(before: Map<String, Any?>, after: Map<String, Any?>): JSONObject {
    val kept = after.filterValues { it != null }
    return app.treelune.core.utils.JsonUtils.toJSONObject(kept + (before.keys - kept.keys).associateWith { null })
}

/** Whether [value] is what a JSON field holds: a text that reads whole as a JSON object or list. */
fun isJsonText(value: Any?): Boolean {
    val text = value as? String ?: return false
    val read = try {
        org.json.JSONTokener(text).let { tokener -> tokener.nextValue().takeIf { tokener.nextClean() == 0.toChar() } }
    } catch (e: org.json.JSONException) {
        null
    }
    return read is org.json.JSONObject || read is org.json.JSONArray
}

/** Whether this field holds JSON (TextLength.JSON), drawn by the JSON reader. */
fun FieldDefinition.json(): Boolean =
    type == FieldType.TEXT && TextLength.fromString(config?.get("length") as? String).json

/** Whether this field holds a long text, written in the app's markup (TextLength.formatted). */
fun FieldDefinition.formatted(): Boolean =
    type == FieldType.TEXT && TextLength.fromString(config?.get("length") as? String).formatted

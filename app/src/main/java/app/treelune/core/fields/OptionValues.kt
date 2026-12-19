package app.treelune.core.fields

import android.content.Context

/**
 * A field whose values are few enough to be chosen among, each one written as a text: a choice,
 * an image's zones, a yes/no, a scale, a short text. What filter tiles are made of, a tile per
 * value present (a Study tool's page).
 */
object OptionValues {

    /** Whether the values of [field] are chosen among so: a date, a free number or a long text would give one per entry. */
    fun offers(field: FieldDefinition): Boolean = when (field.type) {
        FieldType.CHOICE, FieldType.IMAGE_ZONE, FieldType.BOOLEAN, FieldType.SCALE -> true
        FieldType.TEXT -> TextLength.fromString(field.config?.get("length") as? String) == TextLength.SHORT
        else -> false
    }

    /** The values [value] holds, each as a text: each of a list's, a value alone otherwise, none when empty. */
    fun of(value: Any?): List<String> = when (value) {
        null -> emptyList()
        is List<*> -> value.flatMap { of(it) }.distinct()
        // 3 and 3.0 are one value, whichever way it was stored
        is Number -> listOf(java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString())
        else -> listOfNotNull(value.toString().takeIf { it.isNotBlank() })
    }

    /** [text], a value of [field] as [of] writes it, as the screen shows it: an option's label, « Yes ». */
    fun label(field: FieldDefinition, text: String, context: Context): String = when (field.type) {
        FieldType.BOOLEAN -> field.formatValue(text.toBoolean(), context)
        FieldType.SCALE, FieldType.NUMERIC -> text
        FieldType.CHOICE -> ChoiceSettings.fromConfig(field.config).labelOf(text)
        else -> field.formatValue(text, context)
    }

    /** [values] of [field] in the order its tiles stand: a choice's options in theirs, numbers by size, texts by the alphabet. */
    fun ordered(field: FieldDefinition, values: Collection<String>): List<String> = when {
        field.type.hasOptions -> ChoiceSettings.fromConfig(field.config).options.let { options -> values.sortedBy { v -> options.indexOf(v).let { if (it < 0) options.size else it } } }
        field.type == FieldType.SCALE || field.type == FieldType.NUMERIC -> values.sortedBy { it.toDoubleOrNull() ?: Double.MAX_VALUE }
        field.type == FieldType.BOOLEAN -> values.sortedByDescending { it }
        else -> values.sortedWith(java.text.Collator.getInstance())
    }
}

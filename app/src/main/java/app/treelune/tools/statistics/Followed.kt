package app.treelune.tools.statistics

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.settings.ElementKeys
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.TimeResolver
import app.treelune.core.terms.Term
import org.json.JSONObject

/**
 * One of the data a Statistics tool follows: where its values come from, a term (a field of a
 * tool reduced over a step, or a variable), and what a step without any value is worth.
 *
 * @property key Its key, given by the app at its creation, which the questions name it by
 * @property limit For [Empty.LAST], how many days the last value holds; null for ever
 * @property normal For [Empty.VALUE], the value of a step nothing was noted on, as stored
 */
data class Followed(val key: String, val name: String, val term: Term, val empty: Empty, val limit: Int?, val normal: Any?) {

    /** What a step without a value is worth. */
    enum class Empty(val key: String) {
        /** Not noted: the step is left out */
        UNKNOWN("unknown"),
        /** Nothing took place: zero */
        ZERO("zero"),
        /** The last value still holds */
        LAST("last"),
        /** A usual value, only what departs from it being noted */
        VALUE("value")
    }

    companion object {
        const val LIST = "followed"
        const val KEY = "key"
        const val NAME = "name"
        const val TERM = "term"
        const val WHEN_EMPTY = "when_empty"
        const val LIMIT = "limit_days"
        const val NORMAL = "normal_value"

        /** The period the steps are read over, in the config. */
        const val PERIOD = "period"
        const val NOTIFY = "notify"

        /**
         * The data [config] follows, in their order.
         *
         * @throws IllegalArgumentException naming the one whose term does not read
         */
        fun all(config: JSONObject, text: (String) -> String): List<Followed> = ElementKeys.objects(config.optJSONArray(LIST)).map { json ->
            val name = json.optString(NAME)
            Followed(
                json.optString(KEY), name, Term.fromJson(json.optJSONObject(TERM) ?: JSONObject(), name, text),
                Empty.entries.firstOrNull { it.key == json.optString(WHEN_EMPTY) } ?: Empty.UNKNOWN,
                (json.opt(LIMIT) as? Number)?.toInt(), json.opt(NORMAL)?.takeIf { it != JSONObject.NULL }
            )
        }

        /** The period the steps of [config] are read over. */
        fun period(config: JSONObject, text: (String) -> String): EntryPeriod =
            config.optJSONObject(PERIOD)?.let { EntryPeriod.fromJson(it, text) } ?: EntryPeriod()
    }
}

/** What the values of a field are for a question: numbers, or groups. */
object Kinds {

    private val NUMBERS = setOf(FieldType.NUMERIC, FieldType.SCALE, FieldType.DURATION, FieldType.TIME)

    /** Whether its values are numbers: a time of day too, in the order of the user's day. */
    fun isNumber(field: FieldDefinition): Boolean = field.type in NUMBERS

    /** Whether its values make groups by themselves: a yes or no, one option of a choice. */
    fun isGroups(field: FieldDefinition): Boolean =
        field.type == FieldType.BOOLEAN || (field.type == FieldType.CHOICE && !ChoiceSettings.fromConfig(field.config).shape.isList)

    /** Whether it can be what is looked at: a mean is made of it, a yes or no giving the share of yes. */
    fun isMeasured(field: FieldDefinition): Boolean = isNumber(field) || field.type == FieldType.BOOLEAN

    /** Whether a question reads it at all. */
    fun isRead(field: FieldDefinition): Boolean = isNumber(field) || isGroups(field)

    /**
     * [value] of [field] as the number computed on: a duration in milliseconds, a time of day in
     * minutes of the user's day, a yes 1 and a no 0; null for none. A duration may come written as
     * a model writes it (`PT1H30M`).
     */
    fun number(value: Any?, field: FieldDefinition, calendar: TimeResolver): Double? = when (field.type) {
        FieldType.BOOLEAN -> (value as? Boolean)?.let { if (it) 1.0 else 0.0 }
        FieldType.TIME -> (value as? String)?.let { calendar.minuteOfDay(it)?.toDouble() }
        FieldType.DURATION -> (value as? Number)?.toDouble()
            ?: (value as? String)?.let { try { java.time.Duration.parse(it).toMillis().toDouble() } catch (e: java.time.format.DateTimeParseException) { null } }
        else -> (value as? Number)?.toDouble()
    }
}

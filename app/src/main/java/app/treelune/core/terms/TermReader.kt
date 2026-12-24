package app.treelune.core.terms

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.toFieldDefinition
import app.treelune.core.reading.FailureReason
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * A term read once, at the context's reference: a constant as it is written, a variable through
 * `variables.evaluate`, a reading through `readings.read`. What a condition judged once compares.
 */
class TermReader(private val context: Context) {

    /** What reading a term gives. */
    sealed interface Read {
        /** A value, and the field it is a value of; none for a constant, which has no type of its own. */
        data class Value(val value: Any?, val field: FieldDefinition?) : Read
        /**
         * No value, and why in words: a reading without entries, a variable that failed.
         * [broken] when a cause is not the data's — what it reads gone (a tool, a variable), a
         * loop, a name unknown —, which the data filling in will not mend. [noEntry] when nothing but
         * the absence of entries caused it: nothing is wrong, there is nothing to say.
         */
        data class Failed(val message: String, val broken: Boolean = false, val noEntry: Boolean = false) : Read
    }

    /**
     * [term] read at [at].
     *
     * @throws IllegalStateException when a read cannot run: an unknown tool or variable, a field
     *   the tool has no more, a formula per entry (read in a variable only)
     */
    suspend fun read(term: Term, at: Long): Read = when (term) {
        is Term.Constant -> Read.Value(term.value, null)
        // Read by the thing judged alone, which puts its value in its place first
        is Term.Self -> throw IllegalStateException(app.treelune.core.strings.Strings.`for`(context = context).shared("term_error_self").format(term.key))
        // Drawn by the place that takes it, in the type of what receives it (a Task's step): never read here
        is Term.Drawn -> throw IllegalStateException(app.treelune.core.strings.Strings.`for`(context = context).shared("term_error_draw").format(term.toJson().toString()))
        is Term.Variable -> {
            val result = Coordinator(context).processUserAction("variables.evaluate", mapOf("variable_id" to term.id, "value" to term.value, "at" to listOf(at)))
            if (!result.isSuccess) throw IllegalStateException(result.error ?: "")
            val asked = (result.data?.get("results") as? List<*>)?.singleOrNull() as? Map<*, *>
            val row = (asked?.get("values") as? List<*>)?.firstOrNull() as? Map<*, *>
            val field = (asked?.get("field") as? Map<*, *>)?.let { fieldOf(it, result.data?.get("name") as? String ?: term.id) }
            (row?.get("failure") as? Map<*, *>)?.let { failure ->
                val reasons = (failure["causes"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("reason")?.toString() }
                Read.Failed(failure["message"] as? String ?: "", reasons.any { it !in DATA_REASONS }, reasons.isNotEmpty() && reasons.all { it == FailureReason.NO_ENTRY.name })
            } ?: Read.Value(row?.get("value"), field)
        }
        is Term.Reading -> {
            if (term.perEntry != null) throw IllegalStateException("a formula per entry is read in a variable")
            val result = Coordinator(context).processUserAction("readings.read", term.params() + ("reference" to at))
            if (!result.isSuccess) throw IllegalStateException(result.error ?: "")
            (result.data?.get("failure") as? Map<*, *>)?.let {
                val reason = it["reason"]?.toString()
                Read.Failed(it["message"] as? String ?: "", reason != null && reason !in DATA_REASONS, reason == FailureReason.NO_ENTRY.name)
            }
                // A count has no field: it is a number
                ?: Read.Value(result.data?.get("value"), (result.data?.get("field") as? Map<*, *>)?.let { fieldOf(it, term.field ?: "") }
                    ?: app.treelune.core.reading.FieldReading.COUNT_FIELD)
        }
    }

    private fun fieldOf(json: Map<*, *>, name: String): FieldDefinition {
        val obj = JsonUtils.toJSONObject(json.entries.associate { it.key.toString() to it.value })
        if (!obj.has("name")) obj.put("name", name)
        if (!obj.has("display_name")) obj.put("display_name", name)
        return obj.toFieldDefinition()
    }

    private companion object {
        /** The causes of a failure the data make, which entries written later may mend (FailureReason, a variable's causes). */
        val DATA_REASONS = setOf("NO_ENTRY", "MISSING_VALUE", "DIVISION_BY_ZERO")
    }
}

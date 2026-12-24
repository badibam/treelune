package app.treelune.core.terms

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.selection.TimePoint
import org.json.JSONArray
import org.json.JSONObject

/**
 * `self`, the Terme brick's fourth kind (docs/BRICKS.md, « What the context supplies »): a value of
 * the element a context computes for (the stage a Path's rule judges, the one whose kind shows a
 * readout). The core knows no element: the context declares what `self` reaches (SelfKeys), reads
 * its values, and the core puts them in their place before anything reads a term (substituted).
 */
object SelfTerms {

    /**
     * What `self` reaches where a term stands: the element named as the screen says it (« Cette
     * étape »), and each value it has, the term that reads it and the field it is a value of, its
     * display name the one the screen shows after the element's (« Cette étape › Plafond »).
     */
    data class SelfKeys(val name: String, val keys: List<Pair<Term.Self, FieldDefinition>>) {
        /** The field [self] reads; null for a value the element does not have. */
        fun fieldOf(self: Term.Self): FieldDefinition? = keys.firstOrNull { it.first == self }?.second
    }

    /**
     * The field the term [self], standing where [keys] are declared, is a value of: what a
     * config's check holds it to.
     *
     * @param label Where the term stands, for the error
     * @throws IllegalArgumentException where no element is declared ([keys] null), or on a value it does not have, its values named
     */
    fun field(keys: SelfKeys?, self: Term.Self, label: String, text: (String) -> String): FieldDefinition {
        keys ?: throw IllegalArgumentException(text("term_error_self").format(label))
        return keys.fieldOf(self) ?: throw IllegalArgumentException(text("term_error_self_unknown").format(label,
            self.toJson().toString(), keys.keys.joinToString(", ") { it.first.toJson().toString() }))
    }

    /** The key of a relative date's offset, which may read the element. */
    private const val OFFSET = "offset"

    /**
     * A date's `from` or `offset` the element has no value for (a stage without a move yet): what
     * reads it is not known, as a value missing is, rather than wrong.
     */
    class Missing(message: String) : IllegalArgumentException(message)

    /**
     * [json] with each `self` it holds, at any depth, put in its place as a written value, read
     * once by [value]: under a relative date's `from` as the instant itself, under its `offset` as
     * the number itself (« the last injection plus its validity », the validity a field of the
     * element), anywhere else as `{"constant": …}`. A value that is empty stays empty: a filter
     * against nothing keeps nothing, which is what an absent previous stage means.
     *
     * @param value The value of the `self` a JSON object names, on the element
     * @param instant The instant of a `from`'s value: itself, or for a day without a time (a DATE field) its start in the user's calendar
     * @param missing The words of [Missing] for the key of a `from` without a value, or of an `offset` (true), as the context names its element
     * @throws IllegalArgumentException from [value], or [Missing] for a `from` or an `offset` the element has no value for
     */
    fun substituted(json: Any?, value: (JSONObject) -> Any?, instant: (Any) -> Any, missing: (String, Boolean) -> String): Any? = when (json) {
        is JSONObject -> if (json.has(Term.SELF)) JSONObject().put(Term.Kind.CONSTANT.key, written(value(json)))
            else JSONObject().also { out ->
                json.keys().forEach { key ->
                    val inner = json.opt(key)
                    out.put(key, when {
                        inner !is JSONObject || !inner.has(Term.SELF) -> substituted(inner, value, instant, missing)
                        key == TimePoint.FROM -> value(inner)?.let(instant)
                            ?: throw Missing(missing(inner.optString(Term.SELF), false))
                        key == OFFSET -> value(inner)
                            ?: throw Missing(missing(inner.optString(Term.SELF), true))
                        else -> substituted(inner, value, instant, missing)
                    })
                }
            }
        is JSONArray -> JSONArray((0 until json.length()).map { substituted(json.opt(it), value, instant, missing) })
        else -> json
    }

    /** A value as a filter's written side: nothing as an empty list, against which no row is kept. */
    private fun written(value: Any?): Any = when (value) {
        null -> JSONArray()
        is List<*> -> JSONArray(value)
        else -> value
    }
}

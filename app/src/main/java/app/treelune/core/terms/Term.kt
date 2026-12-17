package app.treelune.core.terms

import app.treelune.core.reading.ReadingGroup
import app.treelune.core.reading.Reduction
import app.treelune.core.selection.EntrySelection
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * The Terme brick (docs/BRICKS.md): a value a formula or a condition reads, written once, taken
 * from a variable's value, read from entries, or read on the element the context computes for.
 * Stored as `{"constant": …}`, `{"variable": "<id>", "value": "<key>"}`, `{"reading": {…}}` or
 * `{"self": "<key>"}`.
 */
sealed interface Term {

    /**
     * The kind of a term, which a setting offers among (SettingNode.Term): its stored form's key.
     * [SELF] is offered only where the context declares an element (SelfTerms.SelfKeys).
     */
    enum class Kind(val key: String) { CONSTANT("constant"), VARIABLE("variable"), READING("reading"), SELF("self"), DRAW("draw") }


    /**
     * A reading of the core without a test: a field reduced across the selected entries, or,
     * with [perEntry], a formula computed in each entry then reduced ("quantité × aliment.kcal_100g
     * / 100", summed over the meals). The selection's period is relative to the instant the
     * term is read at. With [group], each group of entries is reduced, then the groups kept are
     * (ReadingGroup). With [ifNone], set by hand, what it is worth when no entry is selected
     * (IfNone): never implied.
     */
    data class Reading(val selection: EntrySelection, val field: String?, val reduction: Reduction, val perEntry: String? = null, val group: ReadingGroup? = null, val ifNone: IfNone? = null, val streakWhile: JSONObject? = null) : Term {

        /** What readings.read takes to read it, but the instant: its stored form's keys. */
        fun params(): Map<String, Any> = buildMap {
            put("selection", JsonUtils.toMap(selection.toJson()))
            field?.let { put("field", it) }
            put("reduction", reduction.name)
            group?.let { put("group", JsonUtils.toMap(it.toJson())) }
            ifNone?.let { put(IF_NONE, it.name) }
            streakWhile?.let { put(app.treelune.core.reading.Streaks.WHILE, JsonUtils.toMap(it)) }
        }

        /**
         * The terms its groups are compared with (ReadingGroup.keep), and theirs in turn: what it
         * reads beside its own entries. None when the keep does not read, which its check names.
         */
        fun keepTerms(): List<Term> {
            val keep = group?.keepCondition() ?: return emptyList()
            val terms = try {
                app.treelune.core.conditions.Condition.fromJson(keep, "", { it }).right
                    .mapNotNull { (it as? app.treelune.core.conditions.Condition.Side.Of)?.term }
            } catch (e: IllegalArgumentException) {
                emptyList()
            }
            return terms + terms.filterIsInstance<Reading>().flatMap { it.keepTerms() }
        }
    }

    /**
     * A value written once, in the stored form of what it is read as, in its Kotlin form (a list
     * for several options). It has no type of its own: a formula reads it as a number, a condition
     * as the field on its other side.
     */
    data class Constant(val value: Any) : Term

    /** A value of a variable: the variable by its id, the value by its key, always named (VariableDefinition.Value). */
    data class Variable(val id: String, val value: String) : Term

    /**
     * A value of the element the context computes for, read on it each time (`{"self": "since"}`,
     * `{"self": "links", "type": "required"}`): a Path's stage, in its rules and its kinds'
     * readouts. Its [key] and its [type] (a link type) are what the element reaches; the field it
     * is a value of comes from whoever declares the element (ConfigConditions.Sources.selfKeys),
     * and it is read by that context alone, which puts its value in its place before anything of
     * the core reads the term (SelfTerms.substituted). Anywhere no element is, it is refused in words.
     */
    data class Self(val key: String, val type: String? = null) : Term

    /**
     * A value drawn at random (Draw), in the type of what receives it: two bounds and a step, or one
     * option among several. A fact made once, when the place that holds it says (a Task step's
     * input, at each run, which its result keeps): only a place that declares DRAW among the kinds
     * it takes accepts it, every other refusing it in words. `{"draw": {"between": [1, 6], "step": 1}}`.
     */
    data class Drawn(val draw: Draw) : Term

    /**
     * What a reading of an instant is worth when no entry is selected, set by hand on the term:
     * [NOW], the instant it is read at — the first meal of today not taken yet is at the
     * earliest now. Only a date and time reduced to one of its entries' takes it (checkIfNone);
     * an entry without its value stays a failure, never filled.
     */
    enum class IfNone { NOW }

    fun toJson(): JSONObject = when (this) {
        is Reading -> JSONObject().put("reading", JSONObject().apply {
            put("selection", selection.toJson())
            field?.let { put("field", it) }
            perEntry?.let { put("per_entry", it) }
            put("reduction", reduction.name)
            group?.let { put("group", it.toJson()) }
            ifNone?.let { put(IF_NONE, it.name) }
            streakWhile?.let { put(app.treelune.core.reading.Streaks.WHILE, it) }
        })
        is Constant -> JSONObject().put("constant", when (value) {
            is List<*> -> JsonUtils.toJSONArray(value)
            is Map<*, *> -> JsonUtils.toJSONObject(value.entries.associate { it.key.toString() to it.value })
            else -> value
        })
        is Variable -> JSONObject().put("variable", id).put(VARIABLE_VALUE, value)
        is Self -> JSONObject().put(SELF, key).apply { type?.let { put(SELF_TYPE, it) } }
        is Drawn -> JSONObject().put(DRAW, when (val d = draw) { is Draw.Between -> d.toJson(); is Draw.OneOf -> d.toJson() })
    }

    companion object {
        /** The key of a reading's IfNone, in its stored form and in readings.read. */
        const val IF_NONE = "if_none"

        /** The key of the value of a variable a term reads, beside `variable`. */
        const val VARIABLE_VALUE = "value"

        /** The key of a value drawn at random (Drawn). */
        const val DRAW = "draw"

        /** The key of a value read on the thing judged (Self), and of the link type it reads. */
        const val SELF = "self"
        const val SELF_TYPE = "type"

        /**
         * The id a reading gives its target to read the thing judged's own tool (`{"kind":
         * "TOOL_INSTANCE", "id": "self"}`, a Path's views in its rules), known before the tool is
         * created; put in its place, as [Self] is, before the reading goes anywhere.
         */
        const val SELF_TOOL = "self"

        /**
         * The problem with [ifNone] on a reading of [field] reduced by [reduction] (grouped when
         * [grouped]), in words; null when it takes it: a date and time, one of its entries' kept
         * (MIN, MAX, FIRST), not grouped.
         */
        fun ifNoneProblem(ifNone: IfNone?, field: app.treelune.core.fields.FieldDefinition?, reduction: Reduction, grouped: Boolean, text: (String) -> String): String? =
            if (ifNone == null || (field?.type == app.treelune.core.fields.FieldType.DATETIME &&
                    reduction in setOf(Reduction.MIN, Reduction.MAX, Reduction.FIRST) && !grouped)) null
            else text("reading_error_if_none")

        /**
         * @param name What the term is called where it is used, for the error
         * @throws IllegalArgumentException naming what does not read
         */
        fun fromJson(json: JSONObject, name: String, text: (String) -> String): Term = when {
            json.has("reading") -> json.getJSONObject("reading").let { reading ->
                Reading(
                    selection = EntrySelection.fromJson(reading.optJSONObject("selection")
                        ?: throw IllegalArgumentException(text("variable_error_term").format(name)), text),
                    field = reading.optString("field").takeIf { it.isNotEmpty() },
                    reduction = Reduction.entries.firstOrNull { it.name == reading.optString("reduction") }
                        ?: throw IllegalArgumentException(text("service_error_reading_reduction").format(reading.optString("reduction"), Reduction.entries.joinToString(", ") { it.name })),
                    perEntry = reading.optString("per_entry").takeIf { it.isNotBlank() },
                    group = reading.optJSONObject("group")?.let { ReadingGroup.fromJson(it, text) },
                    ifNone = reading.optString(IF_NONE).takeIf { it.isNotEmpty() }?.let { value ->
                        IfNone.entries.firstOrNull { it.name == value }
                            ?: throw IllegalArgumentException(text("reading_error_if_none_value").format(value, IfNone.entries.joinToString(", ") { it.name }))
                    },
                    streakWhile = reading.optJSONObject(app.treelune.core.reading.Streaks.WHILE)
                )
            }
            json.has("constant") && !json.isNull("constant") -> Constant(JsonUtils.toValue(json.get("constant"))!!)
            json.optString("variable").isNotEmpty() -> Variable(json.getString("variable"),
                json.optString(VARIABLE_VALUE).takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException(text("term_error_variable_value").format(name)))
            json.optString(SELF).isNotEmpty() -> Self(json.getString(SELF), json.optString(SELF_TYPE).takeIf { it.isNotEmpty() })
            // Its form alone here: what receives it checks its bounds against its own type (TaskSteps)
            json.optJSONObject(DRAW) != null -> json.getJSONObject(DRAW).let { draw ->
                Drawn(when {
                    draw.has(Draw.BETWEEN) -> try { Draw.between(draw, 0.0, text) } catch (e: Draw.Refused) { throw IllegalArgumentException("$name › ${e.message}") }
                    draw.has(Draw.ONE_OF) -> Draw.OneOf(draw.optJSONArray(Draw.ONE_OF)?.let { a -> (0 until a.length()).map { a.optString(it) } }?.takeIf { it.isNotEmpty() }
                        ?: throw IllegalArgumentException(text("draw_error_options").format(draw.toString())))
                    else -> throw IllegalArgumentException(text("draw_error_bounds").format(draw.toString()))
                })
            }
            // A relative date stands only inside a constant: say how it is written
            json.has("relative") -> throw IllegalArgumentException(text("term_error_relative").format(name, JSONObject().put("constant", json).toString()))
            else -> throw IllegalArgumentException(text("variable_error_term").format(name) + " " + text("term_error_forms"))
        }
    }
}

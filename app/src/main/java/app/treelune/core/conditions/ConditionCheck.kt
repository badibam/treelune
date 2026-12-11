package app.treelune.core.conditions

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.EntryFilters
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FilterOperator
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.selection.TimePoint
import app.treelune.core.terms.Term
import app.treelune.core.terms.TermFields
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * The check every config holding conditions passes when it is written, whoever writes it
 * (docs/BRICKS.md, « Condition »): each condition found (ConfigConditions) has sides of known
 * types, read from declarations and never from data, and is refused, named, when
 * 1. its operator is not one the type takes (EntryFilters.operatorsFor);
 * 2. a written value does not read in the type it faces (a number facing a number, milliseconds
 *    facing a duration, a relative date or its stored form facing a date);
 * 3. two sides that are not written are not of one type (a variable in kcal facing a duration);
 * 4. a value it cites for a choice is not among the field's options, open choice included: it
 *    would never find anything, and it is almost always a typo.
 * What a side may be at all follows how the condition is judged (ConfigConditions.Kind).
 */
class ConditionCheck(private val sources: ConfigConditions.Sources, private val text: (String) -> String) {

    /** Why the conditions of [config], declared by [nodes], cannot be stored; null when they can. */
    suspend fun refuse(nodes: List<SettingNode>, config: JSONObject): String? {
        var refusal: String? = null
        try {
            ConfigConditions(sources, text).each(nodes, config) { found ->
                if (refusal == null) refusal = refuse(found)
            }
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        return refusal
    }

    /** Why [found] cannot be stored; null when it can. */
    suspend fun refuse(found: ConfigConditions.Found): String? {
        val label = found.label
        val condition = try {
            Condition.fromJson(found.condition, label, text)
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        val sides = listOf(condition.left) + condition.right
        val (fields, written) = try {
            sides.mapIndexed { i, side -> fieldOf(found, i, side) } to
                sides.mapNotNull { ((it as? Condition.Side.Of)?.term as? Term.Constant)?.value?.let { value -> placed(value, found) } }
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        return refuseTyped(label, condition.op, fields, written)
    }

    /**
     * [value] with the values of the thing judged its relative date reads (`"from": {"self": …}`,
     * `"offset": {"self": …}`, docs/BRICKS.md « What the context supplies ») checked and put in
     * their place as a value of their kind would be, for the date to be read as written: they are
     * read on the element only when the condition is judged (SelfTerms.substituted). Any other
     * value as it is.
     *
     * @throws IllegalArgumentException where nothing is judged, for a value the element has not,
     *   and for a `from` that is no date or an `offset` that is no number
     */
    private suspend fun placed(value: Any, found: ConfigConditions.Found): Any {
        val date = value as? Map<*, *> ?: return value
        val relative = date[TimePoint.RELATIVE] as? Map<*, *>
        val from = selfOf(date[TimePoint.FROM])
        val offset = selfOf(relative?.get(OFFSET))
        if (from == null && offset == null) return value
        suspend fun checked(self: Term.Self, types: Set<FieldType>, key: String) {
            val field = app.treelune.core.terms.SelfTerms.field(sources.selfKeys(found.root, found.path), self, found.label, text)
            if (field.type !in types) throw IllegalArgumentException(text("condition_error_self_in_date").format(found.label, field.displayName, key))
        }
        from?.let { checked(it, setOf(FieldType.DATE, FieldType.DATETIME), TimePoint.FROM) }
        offset?.let { checked(it, NUMBERS, OFFSET) }
        return date.toMutableMap().apply {
            if (from != null) put(TimePoint.FROM, 0L)
            if (offset != null) put(TimePoint.RELATIVE, relative!!.toMutableMap().apply { put(OFFSET, 0) })
        }
    }

    /** The value of the thing judged [raw] names, `{"self": …}` in its Kotlin form; null for any other. */
    private fun selfOf(raw: Any?): Term.Self? = (raw as? Map<*, *>)?.takeIf { it.containsKey(Term.SELF) }?.let {
        Term.Self(it[Term.SELF].toString(), it[Term.SELF_TYPE]?.toString())
    }

    /**
     * Why condition [label] cannot be stored, its sides being values of [fields] in order (null
     * for a written value), [written] its written values, compared with [op]; null when it can.
     * Rules 1 to 4, whatever its sides are: a Task step's are its inputs (StepConditions).
     */
    fun refuseTyped(label: String, op: FilterOperator, fields: List<FieldDefinition?>, written: List<Any>): String? {
        // The type compared is the first side's that has one
        val compared = fields.firstNotNullOfOrNull { it } ?: return text("condition_error_untyped").format(label)
        val operators = EntryFilters.operatorsFor(compared)
        if (op !in operators) {
            return text("condition_error_operator").format(label, op.key, compared.displayName, compared.type.name, operators.joinToString(", ") { it.key })
        }
        fields.filterNotNull().firstOrNull { !comparable(it, compared) }?.let { other ->
            return text("condition_error_types").format(label, compared.displayName, compared.type.name, other.displayName, other.type.name)
        }
        written.forEach { value -> refuseValue(label, compared, op, value)?.let { return it } }
        return null
    }

    /**
     * The field the written values of [found] are read as: its first side's that has one; null
     * when none has, or when a side does not read, which [refuse] names.
     */
    suspend fun compared(found: ConfigConditions.Found): FieldDefinition? = try {
        val condition = Condition.fromJson(found.condition, found.label, text)
        (listOf(condition.left) + condition.right).withIndex().firstNotNullOfOrNull { (i, side) -> fieldOf(found, i, side) }
    } catch (e: IllegalArgumentException) {
        null
    }

    /**
     * The field side [index] of [found] is a value of; null for a written value.
     *
     * @throws IllegalArgumentException naming a side that may not stand there, or does not read
     */
    private suspend fun fieldOf(found: ConfigConditions.Found, index: Int, side: Condition.Side): FieldDefinition? {
        val label = found.label
        return when (found.kind) {
            ConfigConditions.Kind.ONCE -> when {
                // The field a streak or a group's keep compares stands on the left, whatever is stored there
                index == 0 && found.entered != null -> found.entered
                // Judged on an entry being filled (SettingNode.Condition.entry): a field of it where the condition stands
                side is Condition.Side.Field && found.fields.isNotEmpty() -> namedField(found, side)
                side is Condition.Side.Field -> throw IllegalArgumentException(text("condition_error_field_side").format(label, side.path))
                else -> termField((side as Condition.Side.Of).term, found)
            }
            ConfigConditions.Kind.ON_ENTRY -> when {
                index == 0 -> (side as? Condition.Side.Field)?.let { namedField(found, it) }
                    ?: throw IllegalArgumentException(text("condition_error_left_field").format(label))
                side is Condition.Side.Of && side.term is Term.Constant -> null
                // A variable, a reading or the thing judged, read once where the entries are read (FilterTerms)
                side is Condition.Side.Of -> termField(side.term, found)
                else -> throw IllegalArgumentException(text("service_error_filter_not_written").format(label, raw(side)))
            }
            ConfigConditions.Kind.ON_ROW -> when {
                // A row's columns are compared whole: a part is read where entries are filtered
                side is Condition.Side.Field && side.part != null -> throw IllegalArgumentException(text("condition_error_part_row").format(label, side.path))
                side is Condition.Side.Field -> namedField(found, side)
                index == 0 -> throw IllegalArgumentException(text("condition_error_left_field").format(label))
                (side as Condition.Side.Of).term is Term.Constant -> null
                else -> throw IllegalArgumentException(text("condition_error_row_written").format(label))
            }
        }
    }

    /** The field [side] reads among those of [found]: the field at its path, or the part it reads of it (FieldPart). */
    private fun namedField(found: ConfigConditions.Found, side: Condition.Side.Field): FieldDefinition {
        val field = found.fields[side.path]
            ?: throw IllegalArgumentException(text("condition_error_field").format(found.label, side.path, found.fields.keys.joinToString(", ")))
        return side.part?.let { app.treelune.core.fields.FieldPart.read(it, field, side.path, text).second } ?: field
    }

    /**
     * The field a term judged once gives values of: a formula per entry is a variable's alone; a
     * value of the thing judged, the one its declarer gives, refused where nothing is judged.
     */
    private suspend fun termField(term: Term, found: ConfigConditions.Found): FieldDefinition? {
        val label = found.label
        if (term is Term.Reading && term.perEntry != null) throw IllegalArgumentException(text("condition_error_per_entry").format(label))
        if (term is Term.Self) return app.treelune.core.terms.SelfTerms.field(sources.selfKeys(found.root, found.path), term, label, text)
        val field = TermFields.of(term, label, text, sources::targetFields, sources::variableField)
        return if (term is Term.Variable) TermFields.notATime(field, label, text) else field
    }

    /** Two sides compare when they are of one type, a number and a scale both being numbers. */
    private fun comparable(a: FieldDefinition, b: FieldDefinition): Boolean =
        a.type == b.type || (a.type in NUMBERS && b.type in NUMBERS)

    /** Why the written [value] does not read facing [field] with [op]; null when it does. */
    private fun refuseValue(label: String, field: FieldDefinition, op: FilterOperator, value: Any): String? {
        val values = list(value)
        val reads = when (op) {
            FilterOperator.ABSENT, FilterOperator.PRESENT -> false
            FilterOperator.IN -> values != null && values.isNotEmpty() &&
                values.all { if (field.type == FieldType.REFERENCE) EntryFilters.single(field.type, it) != null else it is String }
            FilterOperator.CONTAINS -> value is String && value.isNotEmpty()
            // A relative date is resolved when the condition is judged: it only has to read
            else -> if ((field.type == FieldType.DATE || field.type == FieldType.DATETIME) && TimePoint.isRelative(value)) {
                try { TimePoint.read(value, text); true } catch (e: IllegalArgumentException) { false }
            } else EntryFilters.single(field.type, value) != null
        }
        if (!reads) {
            return text("condition_error_value").format(label, shown(value), field.displayName, text(EntryFilters.expectedValueKey(field.type, op)))
        }
        if (field.type == FieldType.CHOICE) {
            val options = ChoiceSettings.fromConfig(field.config).options
            values?.firstOrNull { it !in options }?.let { absent ->
                return text("condition_error_option").format(label, absent, field.displayName, options.joinToString(", "))
            }
        }
        return null
    }

    /** The values of a list, as JSON or Kotlin holds it; null for a single value. */
    private fun list(value: Any): List<Any?>? = when (value) {
        is List<*> -> value
        is JSONArray -> (0 until value.length()).map { value.opt(it) }
        else -> null
    }

    /** A written value as JSON writes it, a list included. */
    private fun shown(value: Any): String = when (value) {
        is List<*> -> JsonUtils.toJSONArray(value).toString()
        is Map<*, *> -> JsonUtils.toJSONObject(value.entries.associate { it.key.toString() to it.value }).toString()
        is String -> "\"$value\""
        else -> value.toString()
    }

    private fun raw(side: Condition.Side): String = when (side) {
        is Condition.Side.Field -> JSONObject().put(Conditions.FIELD, side.path).apply { side.part?.let { put(app.treelune.core.fields.FieldPart.KEY, it) } }.toString()
        is Condition.Side.Of -> side.term.toJson().toString()
    }

    private companion object {
        val NUMBERS = setOf(FieldType.NUMERIC, FieldType.SCALE)

        /** The key of a relative date's offset, which a value of the thing judged may give. */
        const val OFFSET = "offset"
    }
}

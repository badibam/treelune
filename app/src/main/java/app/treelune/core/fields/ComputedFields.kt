package app.treelune.core.fields

import android.content.Context
import app.treelune.core.access.AccessLevel
import app.treelune.core.access.AccessRules
import app.treelune.core.access.AccessScope
import app.treelune.core.access.DatabaseAccessLookups
import app.treelune.core.access.Reach
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.VariableEntity
import app.treelune.core.reading.FailureReason
import app.treelune.core.selection.TimeResolver
import app.treelune.core.services.ToolDataEntries
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.tools.ToolTypeContract
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.variables.Cause
import app.treelune.core.variables.EntryFormula
import app.treelune.core.variables.Formula
import app.treelune.core.variables.FormulaProblems
import app.treelune.core.variables.FormulaType
import app.treelune.core.variables.Outcome
import app.treelune.core.variables.VariableDefinition
import org.json.JSONObject

/**
 * The fields of an entry nobody fills in (docs/DATA.md, « Computed fields »): each a formula on the
 * entry's other fields, through a reference too, computed at each read and never stored
 * (`years(birth, now())`, `quantity × food.kcal_100_g ÷ 100`). They stand in a list of the config
 * of their own, beside the user's fields, so that nothing that fills, checks, migrates or writes a
 * field ever meets one, and are read in an entry under `computed.<name>`.
 *
 * A value missing for the formula leaves the field without a value, never 0 nor a partial one, and
 * the entry says which under [MISSING].
 */
object ComputedFields {

    /** The list of the config, and the object of an entry read that holds the values. */
    const val LIST = "computed_fields"
    const val KEY = "computed"

    /** In an entry read whole, what each field without a value lacks: its name to the field missing. */
    const val MISSING = "computed_missing"

    const val FORMULA = "formula"

    /**
     * When the variables of a formula are read: at the entry's own moment, the default (a meal keeps
     * the share of that day's target), or [NOW], as it is looked at (a person's sheet, whose date is
     * only the day it was made).
     */
    const val VARIABLES_AT = "variables_at"
    const val ENTRY = "ENTRY"
    const val NOW = "NOW"

    /** What a formula gives: a number, or a time. */
    val TYPES = listOf(FieldType.NUMERIC, FieldType.DURATION)

    /** What a formula computes on. */
    private val READ = setOf(FieldType.NUMERIC, FieldType.SCALE, FieldType.DURATION, FieldType.DATE, FieldType.DATETIME)

    /** A value that could not be computed, for lack of the field [field], as a screen is given it. */
    data class Missing(val field: String)

    /** The computed fields of [config], described as any field; none for a config without any. */
    fun definitions(config: JSONObject): List<FieldDefinition> = config.optJSONArray(LIST)?.toFieldDefinitions().orEmpty()

    /** [definitions] by the path an entry's field is read by. */
    fun byPath(config: JSONObject): Map<String, FieldDefinition> = definitions(config).associateBy { "$KEY.${it.name}" }

    /** What a screen shows of [entry], as the service gives it: each computed field's value, or [Missing]. */
    fun shown(entry: Map<*, *>): Map<String, Any?> {
        fun part(key: String) = (entry[key] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }.orEmpty()
        return part(KEY) + part(MISSING).mapValues { Missing(it.value.toString()) }
    }

    /** The formula of each computed field of [config] that reads, with its field, those of [wanted] alone when given. */
    private fun formulas(config: JSONObject, wanted: Set<String>? = null): List<Pair<FieldDefinition, Formula>> = definitions(config)
        .filter { wanted == null || it.name in wanted }
        .mapNotNull { field -> (Formula.parse(field.own[FORMULA] as? String ?: "") as? Formula.Parsed.Read)?.let { field to it.formula } }

    /** The variables the computed fields of [config] read, by id, those of [wanted] alone when given. */
    fun variables(config: JSONObject, wanted: Set<String>? = null): Set<String> = formulas(config, wanted).flatMap { it.second.variableIds() }.toSet()

    /** The names of the computed fields among [paths], as an entry's fields are asked for (`computed.age`). */
    fun named(paths: Collection<String?>): Set<String> = paths.mapNotNull { it?.takeIf { path -> path.startsWith("$KEY.") }?.removePrefix("$KEY.") }.toSet()

    /**
     * Whether the value of one of [wanted] follows the instant it is read at (an age, a share of
     * today's target): read at several, it is computed at each.
     */
    fun moves(config: JSONObject, wanted: Set<String>): Boolean = formulas(config, wanted).any { (field, formula) ->
        formula.calls(Formula.Function.NOW) || (formula.variableIds().isNotEmpty() && field.own[VARIABLES_AT] == NOW)
    }

    /** Whether [sort], an order of the entries of the tool [toolId], follows the instant they are read at: by a computed field that does. */
    suspend fun orderMoves(sort: List<SortKey>, toolId: String, context: Context): Boolean {
        val wanted = named(sort.map { it.field }).ifEmpty { return false }
        val tool = app.treelune.core.database.AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(toolId) ?: return false
        return moves(JSONObject(tool.config_json), wanted)
    }

    /**
     * [entries] of a tool of [config], as the service gives them, with their computed fields, those
     * of [wanted] alone when given, at [at]. The entries their references lead to are read once
     * each, and a variable once per instant; what the reader may not read counts as missing.
     */
    suspend fun add(entries: List<Map<String, Any?>>, config: JSONObject, wanted: Set<String>?, context: Context, at: Long = System.currentTimeMillis()): List<Map<String, Any?>> {
        val computed = formulas(config, wanted)
        if (computed.isEmpty() || entries.isEmpty()) return entries
        val read = mutableMapOf<String, Map<String, Any?>?>()
        val calendar = TimeResolver.at(at)
        fun instantOf(field: FieldDefinition, entry: Map<String, Any?>): Long = if (field.own[VARIABLES_AT] == NOW) at else (entry["timestamp"] as? Number)?.toLong() ?: at
        // Each variable's values at every instant the entries ask for, in one call
        val instants = mutableMapOf<String, MutableSet<Long>>()
        for ((field, formula) in computed) for (id in formula.variableIds()) instants.getOrPut(id) { mutableSetOf() } += entries.map { instantOf(field, it) }
        val values = instants.mapValues { (id, asked) -> variableValues(id, asked.toList(), context) }
        return entries.map { entry ->
            val found = mutableMapOf<String, Any?>()
            val missing = mutableMapOf<String, String>()
            for ((field, parsed) in computed) {
                val formula = EntryFormula({ id -> if (id in read) read[id] else referenced(id, context).also { read[id] = it } }, { calendar },
                    { ref, row -> values.getValue(ref.id)(ref.key, instantOf(field, row)) })
                when (val outcome = formula.evaluate(parsed, entry, at, field.name)) {
                    // In full, its decimals kept for showing it: a sum of rounded values would not be the sum
                    is Outcome.Value -> found[field.name] = if (field.type == FieldType.DURATION) Math.round(outcome.number) else exact(outcome.number)
                    // A division by zero lacks no field: no value, nothing to fill in
                    is Outcome.Failed -> outcome.causes.firstNotNullOfOrNull { it.field }?.let { missing[field.name] = it }
                }
            }
            entry + (KEY to found) + (if (missing.isEmpty()) emptyMap() else mapOf(MISSING to missing))
        }
    }

    /** [number] without the noise of its binary form (0.1 + 0.2), twelve digits kept. */
    private fun exact(number: Double): Double = if (number.isFinite()) java.math.BigDecimal(number).round(java.math.MathContext(12)).toDouble() else number

    /**
     * The values of the variable [id] at [at], by value and instant; each one that fails, or all
     * when it cannot be read (deleted, out of the reader's mask), named as what is missing.
     */
    private suspend fun variableValues(id: String, at: List<Long>, context: Context): (String, Long) -> Outcome {
        val result = Coordinator(context).processUserAction("variables.evaluate", mapOf("variable_id" to id, "at" to at))
        val name = result.data?.get("name") as? String ?: AppDatabase.getDatabase(context).variableDao().getById(id)?.name ?: Strings.`for`(context = context).shared("pointer_target_deleted")
        val found = (result.data?.get("results") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().flatMap { value ->
            (value["values"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().mapNotNull { read ->
                (read["value"] as? Number)?.let { (value["key"].toString() to (read["at"] as Number).toLong()) to it.toDouble() }
            }
        }.toMap()
        return { key, instant -> found[key to instant]?.let { Outcome.Value(it) } ?: Outcome.Failed(listOf(Cause(FailureReason.MISSING_VALUE.name, field = name))) }
    }

    private suspend fun referenced(id: String, context: Context): Map<String, Any?>? {
        val entity = AppDatabase.getDatabase(context).toolDataDao().getById(id) ?: return null
        val scope = kotlin.coroutines.coroutineContext[AccessScope]
        if (scope != null && AccessRules.refusal(scope.mask, scope.holder, listOf(Reach.Entry(id, AccessLevel.READ)), DatabaseAccessLookups(context), Strings.`for`(context = context)::shared) != null) return null
        return ToolDataEntries.toMap(entity)
    }

    // ---------------------------------------------------------------------------------------------
    // The config
    // ---------------------------------------------------------------------------------------------

    /**
     * The names a formula of a tool of [toolType] and [config] may read, each with its field: its
     * entries' own, and through each reference to entries of tools it names, theirs.
     */
    suspend fun readable(toolType: ToolTypeContract, config: JSONObject, context: Context): Map<String, FieldDefinition> {
        val own = fields(toolType, config, context)
        return own.filterValues { it.type in READ } + own.values.filter { it.type == FieldType.REFERENCE && !ReferenceTarget.isMultiple(it.config) }.flatMap { reference ->
            ReferenceTarget.fromConfig(reference.config).toolInstances.flatMap { id ->
                val tool = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(id)
                val type = tool?.let { ToolTypeManager.getToolType(it.tooltype) } ?: return@flatMap emptyList()
                fields(type, JSONObject(tool.config_json), context).filterValues { it.type in READ }.map { "${reference.name}.${it.key}" to it.value }
            }
        }
    }

    /** The fields of an entry by the name a formula gives them: the user's, over which its tool type's own win. */
    private fun fields(toolType: ToolTypeContract, config: JSONObject, context: Context): Map<String, FieldDefinition> =
        config.optJSONArray("extra_fields")?.draftFieldDefinitions().orEmpty().filter { it.name.isNotEmpty() }.associateBy { it.name } +
            toolType.getEntryFields(config, context).data.map { it.definition }.associateBy { it.name }

    /**
     * [config] as it is stored: each computed field named when it comes without a name, its formula
     * written with its functions' English names. A field the config's schema refuses is left to it.
     *
     * @throws IllegalArgumentException naming the field whose formula does not read or compute
     */
    suspend fun checked(toolType: ToolTypeContract, config: JSONObject, context: Context): JSONObject {
        val list = config.optJSONArray(LIST) ?: return config
        val elements = (0 until list.length()).map { list.optJSONObject(it) }
        val readsAsDeclared = elements.all { it != null && it.optString("display_name").isNotBlank() && it.optString(FORMULA).isNotBlank() && TYPES.any { type -> type.name == it.optString("type") } }
        if (elements.isEmpty() || !readsAsDeclared) return config
        val s = Strings.`for`(context = context)
        val readable = readable(toolType, config, context)
        val open = openReferences(toolType, config, context)
        val taken = fields(toolType, config, context).keys.toMutableList()
        val stored = JSONObject(config.toString())
        val aliases = Formula.Function.localized { s.shared(it) }
        val names = mutableSetOf<String>()
        val variables = Variables.read(context)
        for (i in elements.indices) {
            val element = stored.getJSONArray(LIST).getJSONObject(i)
            val label = element.getString("display_name")
            // Its values are stored nowhere: a name missing, taken or that does not read is made again
            val name = element.optString("name").takeIf { NAME.matches(it) && it !in taken && it !in names }
                ?: FieldNameGenerator.generateName(label, taken + names + elements.mapNotNull { it?.optString("name")?.takeIf { n -> n.isNotEmpty() } })
            names += name
            element.put("name", name)
            val written = when (val parsed = Formula.parse(element.getString(FORMULA), aliases)) {
                is Formula.Parsed.Unreadable -> throw IllegalArgumentException(s.shared("computed_error_formula").format(label, parsed.position + 1, s.shared("formula_problem_${parsed.problem.name.lowercase()}"), parsed.detail))
                is Formula.Parsed.Read -> parsed.formula
            }
            // A name that is no field of the entry, read as a variable's value
            val formula = written.mapNames { if (it in readable || it.substringBefore('.') in open) null else variables.ref(it) }
            val unknown = formula.names().filter { it !in readable && it.substringBefore('.') !in open }.distinct() + formula.variableRefs().filter { variables.field(it) == null }.map { Formula.stored(it) }
            if (unknown.isNotEmpty()) throw IllegalArgumentException(s.shared("computed_error_names").format(label, unknown.joinToString(", "), readable.keys.joinToString(", ").ifEmpty { "-" }))
            if (formula.calls(Formula.Function.DAY_AT)) throw IllegalArgumentException(s.shared("variable_error_day_at_per_entry").format(label, s.shared("formula_function_day_at")))
            val leaf = { node: Formula -> if (node is Formula.VariableRef) variables.field(node) else (node as? Formula.Name)?.let { readable[it.name] } }
            FormulaType.problem(formula, leaf)?.let { problem ->
                throw IllegalArgumentException(s.shared("computed_error_computes").format(label, FormulaProblems.text(problem, s) { part -> part.text({ variables.name(it) }, { f -> s.shared("formula_function_${f.canonical}") }) }))
            }
            // A time kept as a number would show its milliseconds; a number shown as a time is the author's choice (a pace)
            if (FormulaType.deduce(formula, leaf).type == FieldType.DURATION && element.getString("type") != FieldType.DURATION.name) {
                throw IllegalArgumentException(s.shared("computed_error_duration").format(label, s.shared("formula_function_hours"), s.shared("formula_function_minutes")))
            }
            element.put(FORMULA, formula.text({ Formula.stored(it) }))
        }
        return stored
    }

    /** The references that may lead to any tool's entry: what is read through them is known only with the entry. */
    private fun openReferences(toolType: ToolTypeContract, config: JSONObject, context: Context): Set<String> = fields(toolType, config, context).values
        .filter { it.type == FieldType.REFERENCE && !ReferenceTarget.isMultiple(it.config) && ReferenceTarget.fromConfig(it.config).toolInstances.isEmpty() }.map { it.name }.toSet()

    /** [config] with its formulas as the screen writes them, their functions in the app's language, their variables by name. */
    suspend fun localized(config: JSONObject, s: StringsContext, context: Context): JSONObject {
        val list = config.optJSONArray(LIST) ?: return config
        val variables = Variables.read(context)
        for (i in 0 until list.length()) list.optJSONObject(i)?.let { element ->
            (Formula.parse(element.optString(FORMULA)) as? Formula.Parsed.Read)?.let { read ->
                element.put(FORMULA, read.formula.text({ variables.name(it) }, { f -> s.shared("formula_function_${f.canonical}") }))
            }
        }
        return config
    }

    /** The app's variables, as a formula names them: by name for one of one value, `name.key` otherwise. */
    class Variables private constructor(private val all: List<VariableEntity>) {
        private val byId = all.associateBy { it.id }
        private val byName = all.associateBy { it.name }

        private fun values(variable: VariableEntity): List<JSONObject> = JSONObject(variable.definitionJson).optJSONArray(VariableDefinition.VALUES)
            ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

        private fun keys(variable: VariableEntity): List<String> = values(variable).mapNotNull { it.optString(VariableDefinition.KEY).takeIf { key -> key.isNotEmpty() } }

        /** The value [written] names; null when it names none, a variable of several values named without one included. */
        fun ref(written: String): Formula.VariableRef? {
            byName[written]?.let { variable -> return keys(variable).singleOrNull()?.let { Formula.VariableRef(variable.id, it) } }
            val variable = byName[written.substringBeforeLast('.', "")] ?: return null
            return written.substringAfterLast('.').takeIf { it in keys(variable) }?.let { Formula.VariableRef(variable.id, it) }
        }

        /** The field [ref] gives values of; null when there is no such value. */
        fun field(ref: Formula.VariableRef): FieldDefinition? = byId[ref.id]?.let { variable ->
            VariableDefinition.fromJson(JSONObject(variable.definitionJson), variable.name) { it }.value(ref.key)?.field
        }

        fun name(ref: Formula.VariableRef): String = byId[ref.id]?.let { if (keys(it).size == 1) it.name else "${it.name}.${ref.key}" } ?: Formula.stored(ref)

        companion object {
            suspend fun read(context: Context) = Variables(AppDatabase.getDatabase(context).variableDao().getAll())
        }
    }

    private val NAME = Regex("^[a-z][a-z0-9_]*$")
}

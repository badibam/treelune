package app.treelune.core.fields

import android.content.Context
import app.treelune.core.access.AccessLevel
import app.treelune.core.access.AccessRules
import app.treelune.core.access.AccessScope
import app.treelune.core.access.DatabaseAccessLookups
import app.treelune.core.access.Reach
import app.treelune.core.database.AppDatabase
import app.treelune.core.selection.TimeResolver
import app.treelune.core.services.ToolDataEntries
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.tools.ToolTypeContract
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.variables.EntryFormula
import app.treelune.core.variables.Formula
import app.treelune.core.variables.FormulaProblems
import app.treelune.core.variables.FormulaType
import app.treelune.core.variables.Outcome
import org.json.JSONObject

/**
 * The fields of an entry nobody fills in (docs/design/computed-field.md): each a formula on the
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

    /** What a formula gives: a number, or a time. */
    val TYPES = listOf(FieldType.NUMERIC, FieldType.DURATION)

    /** What a formula computes on. */
    private val READ = setOf(FieldType.NUMERIC, FieldType.SCALE, FieldType.DURATION, FieldType.DATE, FieldType.DATETIME)

    /** A value that could not be computed, for lack of the field [field], as a screen is given it. */
    data class Missing(val field: String)

    /** The computed fields of [config], described as any field; none for a config without any. */
    fun definitions(config: JSONObject): List<FieldDefinition> = config.optJSONArray(LIST)?.toFieldDefinitions().orEmpty()

    /** What a screen shows of [entry], as the service gives it: each computed field's value, or [Missing]. */
    fun shown(entry: Map<*, *>): Map<String, Any?> {
        fun part(key: String) = (entry[key] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }.orEmpty()
        return part(KEY) + part(MISSING).mapValues { Missing(it.value.toString()) }
    }

    /**
     * [entries] of a tool of [config], as the service gives them, with their computed fields, those
     * of [wanted] alone when given, at [at]. The entries their references lead to are read once
     * each; one the reader may not read counts as none.
     */
    suspend fun add(entries: List<Map<String, Any?>>, config: JSONObject, wanted: Set<String>?, context: Context, at: Long = System.currentTimeMillis()): List<Map<String, Any?>> {
        val computed = definitions(config).filter { wanted == null || it.name in wanted }
            .mapNotNull { field -> (Formula.parse(field.own[FORMULA] as? String ?: "") as? Formula.Parsed.Read)?.let { field to it.formula } }
        if (computed.isEmpty() || entries.isEmpty()) return entries
        val read = mutableMapOf<String, Map<String, Any?>?>()
        val calendar = TimeResolver.at(at)
        val formula = EntryFormula({ id -> if (id in read) read[id] else referenced(id, context).also { read[id] = it } }, { calendar })
        return entries.map { entry ->
            val values = mutableMapOf<String, Any?>()
            val missing = mutableMapOf<String, String>()
            for ((field, parsed) in computed) when (val outcome = formula.evaluate(parsed, entry, at, field.name)) {
                is Outcome.Value -> values[field.name] = if (field.type == FieldType.DURATION) Math.round(outcome.number) else NumericPrecision.round(outcome.number, field)
                // A division by zero lacks no field: no value, nothing to fill in
                is Outcome.Failed -> outcome.causes.firstNotNullOfOrNull { it.field }?.let { missing[field.name] = it }
            }
            entry + (KEY to values) + (if (missing.isEmpty()) emptyMap() else mapOf(MISSING to missing))
        }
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
        config.optJSONArray("extra_fields")?.toFieldDefinitions().orEmpty().filter { it.name.isNotEmpty() }.associateBy { it.name } +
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
        for (i in elements.indices) {
            val element = stored.getJSONArray(LIST).getJSONObject(i)
            val label = element.getString("display_name")
            // Its values are stored nowhere: a name missing, taken or that does not read is made again
            val name = element.optString("name").takeIf { NAME.matches(it) && it !in taken && it !in names }
                ?: FieldNameGenerator.generateName(label, taken + names + elements.mapNotNull { it?.optString("name")?.takeIf { n -> n.isNotEmpty() } })
            names += name
            element.put("name", name)
            val formula = when (val parsed = Formula.parse(element.getString(FORMULA), aliases)) {
                is Formula.Parsed.Unreadable -> throw IllegalArgumentException(s.shared("computed_error_formula").format(label, parsed.position + 1, s.shared("formula_problem_${parsed.problem.name.lowercase()}"), parsed.detail))
                is Formula.Parsed.Read -> parsed.formula
            }
            val unknown = formula.names().filter { it !in readable && it.substringBefore('.') !in open }.distinct() + formula.variableRefs().map { Formula.stored(it) }
            if (unknown.isNotEmpty()) throw IllegalArgumentException(s.shared("computed_error_names").format(label, unknown.joinToString(", "), readable.keys.joinToString(", ").ifEmpty { "-" }))
            if (formula.calls(Formula.Function.DAY_AT)) throw IllegalArgumentException(s.shared("variable_error_day_at_per_entry").format(label, s.shared("formula_function_day_at")))
            val leaf = { node: Formula -> (node as? Formula.Name)?.let { readable[it.name] } }
            FormulaType.problem(formula, leaf)?.let { problem ->
                throw IllegalArgumentException(s.shared("computed_error_computes").format(label, FormulaProblems.text(problem, s) { part -> part.text({ Formula.stored(it) }, { f -> s.shared("formula_function_${f.canonical}") }) }))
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

    /** [config] with its formulas as the screen writes them, their functions in the app's language. */
    fun localized(config: JSONObject, s: StringsContext): JSONObject {
        val list = config.optJSONArray(LIST) ?: return config
        for (i in 0 until list.length()) list.optJSONObject(i)?.let { element ->
            (Formula.parse(element.optString(FORMULA)) as? Formula.Parsed.Read)?.let { read ->
                element.put(FORMULA, read.formula.text({ Formula.stored(it) }, { f -> s.shared("formula_function_${f.canonical}") }))
            }
        }
        return config
    }

    private val NAME = Regex("^[a-z][a-z0-9_]*$")
}

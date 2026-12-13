package app.treelune.core.views

import android.content.Context
import app.treelune.core.database.AppDatabase
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.StringsContext
import app.treelune.core.terms.Term
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.variables.Formula
import app.treelune.core.variables.VariableDefinition
import org.json.JSONArray
import org.json.JSONObject

/**
 * What is computed from itself, refused where it is written: a variable through other variables,
 * through a view whose rows depend on it (a Path's bricks, whose states its rules give), or two
 * Paths whose rules read each other. Followed on what is stored, never on the data: the variables
 * a variable reads, the views it reads, and what computes a view (ToolTypeContract.viewReads). A
 * tool's entries are no computation: reading them leads nowhere, but for a field computed on them
 * (ComputedFields), whose formula may read variables.
 */
object ReadLoops {

    /** A thing computed: a variable, or a tool's views and computed fields. */
    data class Computed(val kind: ReferenceKind, val id: String)

    /** The things computed that [value] reads, a term, a condition or any JSON holding some, however deep. */
    fun readBy(value: Any?): Set<Computed> = when (value) {
        is JSONObject -> {
            val target = value.optJSONObject("target")
            val id = target?.optString("id").orEmpty()
            val direct = when {
                id.isEmpty() -> null
                target?.optString("kind") == ReferenceKind.VARIABLE.name -> Computed(ReferenceKind.VARIABLE, id)
                // Its entries otherwise
                value.optString("view").isNotEmpty() -> Computed(ReferenceKind.TOOL_INSTANCE, id)
                else -> null
            }
            val variable = (value.opt(Term.Kind.VARIABLE.key) as? String)?.takeIf { it.isNotEmpty() }?.let { Computed(ReferenceKind.VARIABLE, it) }
            // A reading of a computed field, as its value or as what its groups stand on
            val source = value.optJSONObject("selection")?.optJSONObject("target")?.takeIf { it.optString("kind") == ReferenceKind.TOOL_INSTANCE.name }?.optString("id")?.takeIf { it.isNotEmpty() }
            val computed = source?.takeIf { app.treelune.core.fields.ComputedFields.named(listOf(value.optString("field"), value.optJSONObject("group")?.optString("field"))).isNotEmpty() }
                ?.let { Computed(ReferenceKind.TOOL_INSTANCE, it) }
            listOfNotNull(direct, variable, computed).toSet() + value.keys().asSequence().toList().flatMap { readBy(value.opt(it)) }
        }
        is JSONArray -> (0 until value.length()).flatMap { readBy(value.opt(it)) }.toSet()
        else -> emptySet()
    }

    /** The things computed a variable's stored [definition] reads: by its terms, and by its formulas. */
    fun ofVariable(definition: JSONObject): Set<Computed> {
        val values = definition.optJSONArray(VariableDefinition.VALUES)
        val formulas = (0 until (values?.length() ?: 0)).mapNotNull { values!!.optJSONObject(it)?.optString(VariableDefinition.FORMULA)?.takeIf { f -> f.isNotEmpty() } }
        return readBy(definition.optJSONObject(VariableDefinition.TERMS)) +
            formulas.mapNotNull { (Formula.parse(it) as? Formula.Parsed.Read)?.formula }.flatMap { it.variableIds() }.map { Computed(ReferenceKind.VARIABLE, it) }
    }

    /** The variables the computed fields of a tool's [config] read. */
    fun ofComputedFields(config: JSONObject): Set<Computed> = app.treelune.core.fields.ComputedFields.variables(config).map { Computed(ReferenceKind.VARIABLE, it) }.toSet()

    /**
     * Why [written], named [name], cannot be stored when it reads [reads]: the loop it would
     * close, each thing on it by its name; null when there is none.
     */
    suspend fun refusal(context: Context, written: Computed, name: String, reads: Set<Computed>, s: StringsContext): String? {
        val database = AppDatabase.getDatabase(context)
        val variables = database.variableDao().getAll().associateBy { it.id }
        val tools = database.toolInstanceDao().getAllToolInstances().associateBy { it.id }
        val seen = mutableSetOf<Computed>()

        fun readsOf(thing: Computed): Set<Computed> = when (thing.kind) {
            ReferenceKind.VARIABLE -> variables[thing.id]?.let { ofVariable(JSONObject(it.definitionJson)) }
            else -> tools[thing.id]?.let { tool -> JSONObject(tool.config_json).let { ToolTypeManager.getToolType(tool.tooltype)?.viewReads(it).orEmpty() + ofComputedFields(it) } }?.minus(thing)
        }.orEmpty()

        /** The things from [from] back to [written], in order; null when none leads there. */
        fun back(from: Set<Computed>): List<Computed>? {
            for (next in from) {
                if (next == written) return emptyList()
                if (!seen.add(next)) continue
                back(readsOf(next))?.let { return listOf(next) + it }
            }
            return null
        }

        // A tool reading its own views reads them in the computation under way: no loop
        val loop = back(if (written.kind == ReferenceKind.VARIABLE) reads else reads - written) ?: return null
        val names = loop.map { thing ->
            if (thing.kind == ReferenceKind.VARIABLE) variables.getValue(thing.id).name
            else JSONObject(tools.getValue(thing.id).config_json).optString("name")
        }
        return s.shared("read_loop_error").format((listOf(name) + names + name).joinToString(" → "))
    }
}

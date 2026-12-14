package app.treelune.core.variables

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import java.util.concurrent.ConcurrentHashMap

/**
 * The tools each variable reads (`tools_read`), kept from one write to the next: every write asks
 * which Paths and conditions read its tool, through their variables. What is kept holds for the
 * variables' definitions and the tools' configs it was found with, compared at each [now], so
 * that no write, undo or import has to say it changed them.
 */
object VariableTools {

    /** The tools read, for one state of the variables and the tools. */
    class Known internal constructor(private val variables: Map<String, String>, private val tools: Map<String, String>) {
        private val read = ConcurrentHashMap<String, Set<String>>()

        /** The ids of the variables there are. */
        val ids: Set<String> get() = variables.keys

        internal fun holds(variables: Map<String, String>, tools: Map<String, String>) = this.variables == variables && this.tools == tools

        /** The tools the variable [id] reads, VariableService.ANY_TOOL among them when it may read any; null when it cannot be read. */
        suspend fun of(context: Context, id: String): Set<String>? = read[id] ?: run {
            val result = Coordinator(context).processUserAction("variables.get", mapOf("variable_id" to id))
            val variable = result.data?.get("variable") as? Map<*, *>
            if (!result.isSuccess || variable == null) null
            else (variable["tools_read"] as? List<*>).orEmpty().map { it.toString() }.toSet().also { read[id] = it }
        }
    }

    @Volatile
    private var known: Known? = null

    /** What is known of the variables and the tools as they are now. */
    suspend fun now(context: Context): Known {
        val database = AppDatabase.getDatabase(context)
        val variables = database.variableDao().getAll().associate { it.id to it.definitionJson }
        val tools = database.toolInstanceDao().getAllToolInstances().associate { it.id to it.config_json }
        return known?.takeIf { it.holds(variables, tools) } ?: Known(variables, tools).also { known = it }
    }
}

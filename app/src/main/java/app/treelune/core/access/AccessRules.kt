package app.treelune.core.access

import android.content.Context
import app.treelune.core.database.AppDatabase
import app.treelune.core.selection.ReferenceKind

/** What an operation reaches, and how far it goes there. */
sealed class Reach {
    /** Nothing a mask holds: the lists of the zones, the tools and the variables, the schemas, the icons, the date */
    object Free : Reach()
    /** The app itself: a zone created, the home screen's settings */
    object App : Reach()
    data class Zone(val id: String, val level: AccessLevel) : Reach()
    data class Tool(val id: String, val level: AccessLevel) : Reach()
    /** A variable, by its id or by its name, held by its zone */
    data class Variable(val idOrName: String, val byName: Boolean, val level: AccessLevel) : Reach()
    /** A routine, held by its zone */
    data class Routine(val id: String, val level: AccessLevel) : Reach()
    /** A Task, held by its zone */
    data class Task(val id: String, val level: AccessLevel) : Reach()
    /** An event, held by its zone (docs/CORE.md, « Events ») */
    data class Event(val id: String, val level: AccessLevel) : Reach()
    /** A readout, held by its zone (docs/DATA.md, « Readouts ») */
    data class Readout(val id: String, val level: AccessLevel) : Reach()
    /** A routine's run, held by the zone of its routine */
    data class Run(val id: String, val level: AccessLevel) : Reach()
    /** A Task's run, held by the zone of its Task */
    data class TaskRun(val id: String, val level: AccessLevel) : Reach()
    /** An entry, held as its tool */
    data class Entry(val id: String, val level: AccessLevel) : Reach()
    /** A kept file: an entry's or a tool's held as that tool, a message's free as its conversation is */
    data class File(val id: String, val level: AccessLevel) : Reach()
    /** An operation these rules do not know: refused under a mask, rather than let through */
    data class Unknown(val action: String) : Reach()
}

/** Who holds a kept file, for the mask: a conversation, or the tool of the entry or of the config. */
sealed interface FileHolder {
    object Conversation : FileHolder
    data class Tool(val id: String) : FileHolder
}

/** What the rules read to place what an operation names. */
interface AccessLookups {
    suspend fun toolZone(toolId: String): String?
    suspend fun variableZone(idOrName: String, byName: Boolean): String?
    suspend fun routineZone(routineId: String): String?
    suspend fun taskZone(taskId: String): String?
    suspend fun eventZone(eventId: String): String?
    suspend fun readoutZone(readoutId: String): String?
    /** The routine run [runId] belongs to. */
    suspend fun runRoutine(runId: String): String?
    /** The Task run [runId] belongs to. */
    suspend fun taskRunTask(runId: String): String?
    /** The tool entry [entryId] belongs to, null when there is no such entry. */
    suspend fun entryTool(entryId: String): String?
    /** Who holds the kept file [fileId], null when there is no such file. */
    suspend fun fileHolder(fileId: String): FileHolder?
    suspend fun zoneName(zoneId: String): String?
    suspend fun toolName(toolId: String): String?
    /** Whether [resource] is a tool type, whose service runs the type's own operations on a tool. */
    fun isToolType(resource: String): Boolean
}

/**
 * Where each operation of the services goes, and the refusal of one beyond a mask (AccessMask).
 * The coordinator asks it for every command the app itself does not make, under an AccessScope.
 */
object AccessRules {

    private val TOOL_DATA_READS = setOf("get", "values", "get_single", "writable")
    private val TOOL_DATA_WRITES = setOf("create", "update", "delete", "batch_create", "batch_update", "batch_delete", "start_duration", "stop_duration")

    /**
     * What the pointers among [blocks] (a routine's message blocks, RoutineMessage) name, read:
     * a zone, a tool, an entry, a variable, an event; the app as a whole, which a mask never reaches.
     */
    private fun pointed(blocks: Any?): List<Reach> = (blocks as? List<*>).orEmpty().mapNotNull { block ->
        val target = (((block as? Map<*, *>)?.get("pointer") as? Map<*, *>)?.get("selection") as? Map<*, *>)?.get("target") as? Map<*, *>
            ?: return@mapNotNull null
        targetRead(target, "routines.execute_manual")
    }

    /** The thing [target] (a Reference as a map) names, read; [action] says what asks, for one that does not read. */
    private fun targetRead(target: Map<*, *>, action: String): Reach {
        val id = target["id"] as? String
        return when (target["kind"]) {
            "APP" -> Reach.App
            "ZONE" -> id?.let { Reach.Zone(it, AccessLevel.READ) }
            "TOOL_INSTANCE" -> id?.let { Reach.Tool(it, AccessLevel.READ) }
            "ENTRY" -> id?.let { Reach.Entry(it, AccessLevel.READ) }
            "VARIABLE" -> id?.let { Reach.Variable(it, false, AccessLevel.READ) }
            "EVENT" -> id?.let { Reach.Event(it, AccessLevel.READ) }
            else -> null
        } ?: Reach.Unknown(action)
    }

    /**
     * What the right sides of [filters] read (FilterTerms): a variable, or a reading's target and
     * what its own filters read.
     */
    private fun filterTerms(filters: Any?, action: String): List<Reach> = (filters as? List<*>).orEmpty().flatMap { filter ->
        val right = (filter as? Map<*, *>)?.get("right") as? Map<*, *> ?: return@flatMap emptyList()
        (right["variable"] as? String)?.let { return@flatMap listOf(Reach.Variable(it, false, AccessLevel.READ)) }
        val selection = (right["reading"] as? Map<*, *>)?.get("selection") as? Map<*, *> ?: return@flatMap emptyList()
        listOfNotNull((selection["target"] as? Map<*, *>)?.let { targetRead(it, action) }) + filterTerms(selection["filters"], action)
    }

    /** What [resource].[operation] reaches with [params]. */
    fun reach(resource: String, operation: String, params: Map<String, Any?>, isToolType: (String) -> Boolean): List<Reach> {
        fun text(key: String) = params[key] as? String
        val tool = text("tool_instance_id") ?: text("id")
        fun toolAt(level: AccessLevel) = tool?.let { Reach.Tool(it, level) } ?: Reach.Unknown("$resource.$operation")
        fun zoneAt(key: String, level: AccessLevel) = text(key)?.let { Reach.Zone(it, level) } ?: Reach.Unknown("$resource.$operation")
        fun variableAt(level: AccessLevel) = text("variable_id")?.let { Reach.Variable(it, false, level) } ?: Reach.Unknown("$resource.$operation")
        fun routineAt(level: AccessLevel) = text("routine_id")?.let { Reach.Routine(it, level) } ?: Reach.Unknown("$resource.$operation")
        return when (resource) {
            "tool_data" -> when (operation) {
                in TOOL_DATA_READS -> listOf(toolAt(AccessLevel.READ)) + filterTerms(params["filters"], "$resource.$operation")
                in TOOL_DATA_WRITES -> listOf(toolAt(AccessLevel.USE))
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            "tools" -> when (operation) {
                "list", "list_all", "waiting" -> listOf(Reach.Free)
                "get" -> listOf(toolAt(AccessLevel.READ))
                "create" -> listOf(zoneAt("zone_id", AccessLevel.USE))
                // A tool moved goes into the zone it is moved to
                "update" -> listOfNotNull(toolAt(AccessLevel.FULL), text("zone_id")?.let { Reach.Zone(it, AccessLevel.USE) })
                "delete" -> listOf(toolAt(AccessLevel.FULL))
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            "zones" -> when (operation) {
                "list" -> listOf(Reach.Free)
                "get" -> listOf(zoneAt("zone_id", AccessLevel.READ))
                // A zone's contents read with it; every zone's, free, as the lists of tools and variables
                "contents" -> listOf(if (text("zone_id").isNullOrEmpty()) Reach.Free else zoneAt("zone_id", AccessLevel.READ))
                // A page's plan reads as its contents; arranged, it is written as the zone or the home screen is
                "page_plan" -> listOf(if (text("zone_id").isNullOrEmpty()) Reach.Free else zoneAt("zone_id", AccessLevel.READ))
                "arrange" -> listOf(if (text("zone_id").isNullOrEmpty()) Reach.App else zoneAt("zone_id", AccessLevel.FULL))
                "create" -> listOf(Reach.App)
                "update", "delete" -> listOf(zoneAt("zone_id", AccessLevel.FULL))
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            "variables" -> when (operation) {
                "list", "list_all" -> listOf(Reach.Free)
                // Several evaluated at once (a chart's columns): each read as if asked alone
                "get", "evaluate" -> (params["variable_ids"] as? List<*>)?.map { Reach.Variable(it.toString(), false, AccessLevel.READ) }
                    ?: listOf(variableAt(AccessLevel.READ))
                "create" -> listOf(zoneAt("zone_id", AccessLevel.USE))
                "update" -> listOfNotNull(variableAt(AccessLevel.USE), text("zone_id")?.let { Reach.Zone(it, AccessLevel.USE) })
                "delete" -> listOf(variableAt(AccessLevel.USE))
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            // A zone's routines are written by who reaches the zone in full, as its own settings are
            "routines" -> when (operation) {
                "list", "list_all", "waiting" -> listOf(Reach.Free)
                "get", "config", "next_execution" -> listOf(routineAt(AccessLevel.READ))
                // Run now, as a Task is: a use of its zone; what its joined pointers name, read
                "execute_manual" -> listOf(routineAt(AccessLevel.USE)) + pointed(params["joined"])
                "invitation_opened", "invitation_ignored" -> listOf(routineAt(AccessLevel.USE))
                "create" -> listOf(zoneAt("zone_id", AccessLevel.FULL))
                // A routine moved goes into the zone it is moved to
                "update" -> listOfNotNull(routineAt(AccessLevel.FULL), text("zone_id")?.let { Reach.Zone(it, AccessLevel.FULL) })
                "delete" -> listOf(routineAt(AccessLevel.FULL))
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            // A zone's Tasks, as its routines: read with the zone, run as a use of it, written in full;
            // what their steps reach is checked when an AI writes them (TaskSteps.reachRefusal)
            // An event is wiring of its zone: read with it, made, changed and emitted by who may use it
            "events" -> {
                fun eventAt(level: AccessLevel) = text("event_id")?.let { Reach.Event(it, level) } ?: Reach.Unknown("$resource.$operation")
                when (operation) {
                    "list" -> listOf(Reach.Free)
                    "get" -> listOf(eventAt(AccessLevel.READ))
                    "create" -> listOf(zoneAt("zone_id", AccessLevel.USE))
                    "update", "delete", "emit" -> listOf(eventAt(AccessLevel.USE))
                    else -> listOf(Reach.Unknown("$resource.$operation"))
                }
            }
            // A readout, as a variable: read with its zone, made and changed by who may use it; what
            // its values read is read under the mask each time it is read
            "readouts" -> {
                fun readoutAt(level: AccessLevel) = text("readout_id")?.let { Reach.Readout(it, level) } ?: Reach.Unknown("$resource.$operation")
                when (operation) {
                    "list", "list_all" -> listOf(Reach.Free)
                    "get", "read" -> listOf(readoutAt(AccessLevel.READ))
                    "create" -> listOf(zoneAt("zone_id", AccessLevel.USE))
                    "update" -> listOfNotNull(readoutAt(AccessLevel.USE), text("zone_id")?.let { Reach.Zone(it, AccessLevel.USE) })
                    "delete" -> listOf(readoutAt(AccessLevel.USE))
                    else -> listOf(Reach.Unknown("$resource.$operation"))
                }
            }
            "tasks" -> {
                fun taskAt(level: AccessLevel) = text("task_id")?.let { Reach.Task(it, level) } ?: Reach.Unknown("$resource.$operation")
                when (operation) {
                    "list", "list_all", "outputs", "waiting" -> listOf(Reach.Free)
                    "get", "runs", "next_execution" -> listOf(taskAt(AccessLevel.READ))
                    "run" -> listOf(taskAt(AccessLevel.USE))
                    "get_run" -> listOf(text("run_id")?.let { Reach.TaskRun(it, AccessLevel.READ) } ?: Reach.Unknown("$resource.$operation"))
                    "resume", "cancel" -> listOf(text("run_id")?.let { Reach.TaskRun(it, AccessLevel.USE) } ?: Reach.Unknown("$resource.$operation"))
                    "create" -> listOf(zoneAt("zone_id", AccessLevel.FULL))
                    "update" -> listOfNotNull(taskAt(AccessLevel.FULL), text("zone_id")?.let { Reach.Zone(it, AccessLevel.FULL) })
                    "delete" -> listOf(taskAt(AccessLevel.FULL))
                    else -> listOf(Reach.Unknown("$resource.$operation"))
                }
            }
            // An API reaches no data of the app: what it is given was read under the mask first
            "apis" -> when (operation) {
                "list", "configs", "call", "status" -> listOf(Reach.Free)
                else -> listOf(Reach.App)
            }
            // A routine's runs, read as the routine is; the conversations, in no zone, as the app;
            // every other session is the screens'
            "ai_sessions" -> when (operation) {
                "list_sessions_for_routine" -> listOf(routineAt(AccessLevel.READ))
                "run_history" -> listOf(text("session_id")?.let { Reach.Run(it, AccessLevel.READ) } ?: Reach.Unknown("$resource.$operation"))
                "list", "conversation_history" -> listOf(Reach.App)
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            // A reading of a variable by its name, or of a selection's target: a tool, a zone, one
            // entry, a variable's series (read as the variable is, by its own zone alone: what it reads is not asked)
            "readings" -> listOf(text("variable")?.let { Reach.Variable(it, true, AccessLevel.READ) }
                ?: ((params["selection"] as? Map<*, *>)?.get("target") as? Map<*, *>)?.let { target ->
                    if (target["kind"] in setOf("TOOL_INSTANCE", "ZONE", "ENTRY", "VARIABLE")) targetRead(target, "$resource.$operation") else null
                }
                ?: Reach.Unknown("$resource.$operation")) +
                // What its filters compare with, read too
                filterTerms((params["selection"] as? Map<*, *>)?.get("filters"), "$resource.$operation") +
                filterTerms(params["filters"], "$resource.$operation")
            "app_config" -> if (operation == "get_current_datetime" || operation == "design_guide") listOf(Reach.Free) else listOf(Reach.App)
            "imports" -> when (operation) {
                "detect" -> listOf(toolAt(AccessLevel.READ))
                "apply" -> listOf(toolAt(AccessLevel.USE))
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            // A tool's entries read, written out of the app
            "exports" -> if (operation == "csv") listOf(toolAt(AccessLevel.READ)) else listOf(Reach.Unknown("$resource.$operation"))
            "schemas", "icons" -> listOf(Reach.Free)
            // An identity is read by whoever speaks as it, a routine under a mask included; it is written as the app is
            "identities" -> when (operation) {
                "list", "read", "read_resource" -> listOf(Reach.Free)
                "create", "update", "delete", "import", "export" -> listOf(Reach.App)
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            "files" -> when (operation) {
                "read" -> listOf(text("id")?.let { Reach.File(it, AccessLevel.READ) } ?: Reach.Unknown("$resource.$operation"))
                // Each image of the list, by the tool whose entry holds it
                "show_images" -> (params["ids"] as? List<*>)?.map { Reach.File(it.toString(), AccessLevel.READ) } ?: listOf(Reach.Unknown("$resource.$operation"))
                // The phone's folders opened to the app, outside any zone: as the app
                "folders", "link", "relink", "expect" -> listOf(Reach.App)
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            // The history of one tool or zone is read as it is; the whole of it, and an undo, whose rows may be anywhere, as the app
            "history" -> when (operation) {
                "list" -> listOf(text("tool_instance_id")?.let { toolAt(AccessLevel.READ) } ?: text("zone_id")?.let { zoneAt("zone_id", AccessLevel.READ) } ?: Reach.App)
                "undo", "redo", "summary", "rows" -> listOf(Reach.App)
                else -> listOf(Reach.Unknown("$resource.$operation"))
            }
            // A zone's or a tool's background as its look is: read with it, written with its config; any other's, and the library's changes, as the app
            "backgrounds" -> {
                val level = if (operation == "get") AccessLevel.READ else AccessLevel.FULL
                val owner = app.treelune.core.background.BackgroundOwner.parts(text("owner").orEmpty())
                when {
                    operation == "library" -> listOf(Reach.Free)
                    operation in setOf("import", "delete_scene", "delete_lot") -> listOf(Reach.App)
                    owner?.first == "zone" -> listOf(Reach.Zone(owner.second, level))
                    owner?.first == "tool" -> listOf(Reach.Tool(owner.second, level))
                    else -> listOf(Reach.App)
                }
            }
            // A tool type's own operation writes the tool's entries
            else -> if (isToolType(resource)) listOf(toolAt(AccessLevel.USE)) else listOf(Reach.Unknown("$resource.$operation"))
        }
    }

    /**
     * Why [reaches] go beyond [mask], naming [holder] and the first thing out of reach; null when
     * they do not. Something these rules cannot place is out of reach.
     */
    suspend fun refusal(mask: AccessMask, holder: String, reaches: List<Reach>, lookups: AccessLookups, text: (String) -> String): String? {
        if (mask.open) return null
        fun level(level: AccessLevel) = text("access_level_${level.key}")
        fun refused(what: String, level: AccessLevel?) =
            if (level == null) text("access_refused_unknown").format(holder, what)
            else text("access_refused").format(holder, what, level(level))
        // A routine, or a run by [what], held by the zone of [routineId]
        suspend fun routineRefusal(what: String, routineId: String?, level: AccessLevel): String? {
            val zoneId = routineId?.let { lookups.routineZone(it) } ?: return refused(what, level)
            val held = mask.zone(zoneId)
            return if (held == null || held < level) refused(zone(zoneId, lookups, text), level) else null
        }
        for (reach in reaches) {
            when (reach) {
                Reach.Free -> Unit
                Reach.App -> return refused(text("access_target_app"), null)
                is Reach.Unknown -> return refused(reach.action, null)
                is Reach.Zone -> if ((mask.zone(reach.id) ?: return refused(zone(reach.id, lookups, text), reach.level)) < reach.level)
                    return refused(zone(reach.id, lookups, text), reach.level)
                is Reach.Tool -> {
                    val zoneId = lookups.toolZone(reach.id) ?: return refused(tool(reach.id, lookups, text), reach.level)
                    if ((mask.tool(reach.id, zoneId) ?: return refused(tool(reach.id, lookups, text), reach.level)) < reach.level)
                        return refused(tool(reach.id, lookups, text), reach.level)
                }
                is Reach.Variable -> {
                    val zoneId = lookups.variableZone(reach.idOrName, reach.byName) ?: return refused(reach.idOrName, reach.level)
                    if ((mask.zone(zoneId) ?: return refused(zone(zoneId, lookups, text), reach.level)) < reach.level)
                        return refused(zone(zoneId, lookups, text), reach.level)
                }
                is Reach.Entry -> {
                    val toolId = lookups.entryTool(reach.id) ?: return refused(reach.id, reach.level)
                    val zoneId = lookups.toolZone(toolId) ?: return refused(tool(toolId, lookups, text), reach.level)
                    if ((mask.tool(toolId, zoneId) ?: return refused(tool(toolId, lookups, text), reach.level)) < reach.level)
                        return refused(tool(toolId, lookups, text), reach.level)
                }
                is Reach.Routine -> routineRefusal(reach.id, reach.id, reach.level)?.let { return it }
                is Reach.Event -> {
                    val zoneId = lookups.eventZone(reach.id) ?: return refused(reach.id, reach.level)
                    val held = mask.zone(zoneId)
                    if (held == null || held < reach.level) return refused(zone(zoneId, lookups, text), reach.level)
                }
                is Reach.Task -> {
                    val zoneId = lookups.taskZone(reach.id) ?: return refused(reach.id, reach.level)
                    val held = mask.zone(zoneId)
                    if (held == null || held < reach.level) return refused(zone(zoneId, lookups, text), reach.level)
                }
                is Reach.Readout -> {
                    val zoneId = lookups.readoutZone(reach.id) ?: return refused(reach.id, reach.level)
                    val held = mask.zone(zoneId)
                    if (held == null || held < reach.level) return refused(zone(zoneId, lookups, text), reach.level)
                }
                is Reach.Run -> routineRefusal(reach.id, lookups.runRoutine(reach.id), reach.level)?.let { return it }
                is Reach.TaskRun -> {
                    val zoneId = lookups.taskRunTask(reach.id)?.let { lookups.taskZone(it) } ?: return refused(reach.id, reach.level)
                    val held = mask.zone(zoneId)
                    if (held == null || held < reach.level) return refused(zone(zoneId, lookups, text), reach.level)
                }
                is Reach.File -> when (val holder = lookups.fileHolder(reach.id)) {
                    // An unknown id is the service's to refuse, naming it
                    null, FileHolder.Conversation -> Unit
                    is FileHolder.Tool -> {
                        val zoneId = lookups.toolZone(holder.id) ?: return refused(tool(holder.id, lookups, text), reach.level)
                        if ((mask.tool(holder.id, zoneId) ?: return refused(tool(holder.id, lookups, text), reach.level)) < reach.level)
                            return refused(tool(holder.id, lookups, text), reach.level)
                    }
                }
            }
        }
        return null
    }

    /**
     * Why [given], the access an AI writes for a routine, is wider than [holder], the mask of the
     * AI writing it; null when it is not or when [holder] reaches everything. Each grant is held
     * to what [holder] gives its target, a tool's zone included; a [given] that lists nothing
     * reaches everything, wider than any mask with limits.
     */
    suspend fun widening(given: AccessMask, holder: AccessMask, holderName: String, lookups: AccessLookups, text: (String) -> String): String? {
        if (holder.open) return null
        if (given.open) return text("access_widening_open").format(holderName)
        for (grant in given.grants) {
            val id = grant.target.id!!
            val held = when (grant.target.kind) {
                ReferenceKind.ZONE -> holder.zone(id)
                else -> lookups.toolZone(id)?.let { holder.tool(id, it) }
            }
            if (held == null || held < grant.level) {
                val what = if (grant.target.kind == ReferenceKind.ZONE) zone(id, lookups, text) else tool(id, lookups, text)
                return text("access_widening").format(holderName, what, text("access_level_${grant.level.key}"))
            }
        }
        return null
    }

    private suspend fun zone(id: String, lookups: AccessLookups, text: (String) -> String) =
        text("access_target_zone").format(lookups.zoneName(id) ?: id)

    private suspend fun tool(id: String, lookups: AccessLookups, text: (String) -> String) =
        text("access_target_tool").format(lookups.toolName(id) ?: id)
}

/** The lookups read from the database. */
class DatabaseAccessLookups(context: Context) : AccessLookups {
    private val database = AppDatabase.getDatabase(context)

    override suspend fun toolZone(toolId: String) = database.toolInstanceDao().getToolInstanceById(toolId)?.zone_id

    override suspend fun variableZone(idOrName: String, byName: Boolean) =
        // `name.key` names one of its values
        if (byName) database.variableDao().getAll().firstOrNull { it.name == idOrName.substringBefore('.') }?.zoneId
        else database.variableDao().getById(idOrName)?.zoneId

    override suspend fun routineZone(routineId: String) = database.aiDao().getRoutineById(routineId)?.zoneId

    override suspend fun taskZone(taskId: String) = database.taskDao().get(taskId)?.zoneId
    override suspend fun eventZone(eventId: String) = database.eventDao().get(eventId)?.zoneId
    override suspend fun readoutZone(readoutId: String) = database.readoutDao().get(readoutId)?.zoneId

    override suspend fun runRoutine(runId: String) = database.aiDao().getSession(runId)?.routineId
    override suspend fun taskRunTask(runId: String) = database.taskDao().getRun(runId)?.taskId

    override suspend fun entryTool(entryId: String) = database.toolDataDao().getById(entryId)?.toolInstanceId

    override suspend fun fileHolder(fileId: String): FileHolder? {
        val file = database.fileDao().getById(fileId) ?: return null
        return when {
            file.toolInstanceId != null -> FileHolder.Tool(file.toolInstanceId)
            file.entryId != null -> database.toolDataDao().getById(file.entryId)?.let { FileHolder.Tool(it.toolInstanceId) }
            else -> FileHolder.Conversation
        }
    }

    override suspend fun zoneName(zoneId: String) = database.zoneDao().getZoneById(zoneId)?.name

    override suspend fun toolName(toolId: String) =
        database.toolInstanceDao().getToolInstanceById(toolId)?.let { org.json.JSONObject(it.config_json).optString("name").ifEmpty { null } }

    override fun isToolType(resource: String) = app.treelune.core.tools.ToolTypeManager.getToolType(resource) != null
}

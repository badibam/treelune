package app.treelune.core.access

import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A routine's access mask (docs/AI.md, « Levels »): what each level gives, what a zone
 * gives its tools, what each operation needs, and the refusal of what goes beyond.
 */
class AccessTest {

    private fun zone(id: String, level: AccessLevel) = AccessGrant(Reference(ReferenceKind.ZONE, id), level)
    private fun tool(id: String, level: AccessLevel) = AccessGrant(Reference(ReferenceKind.TOOL_INSTANCE, id), level)

    /**
     * Health holds weight and meals, the variable kcal, the routine weekly, whose run is r1, and
     * the Task nightly, whose run is n1;
     * garden is elsewhere, with seeds. The file scan is an entry's of weight, plot one of seeds,
     * joined a conversation's.
     */
    private val lookups = object : AccessLookups {
        override suspend fun toolZone(toolId: String) = mapOf("weight" to "health", "meals" to "health", "seeds" to "garden")[toolId]
        override suspend fun variableZone(idOrName: String, byName: Boolean) = if (idOrName in setOf("kcal", "v-kcal")) "health" else "garden"
        override suspend fun routineZone(routineId: String) = mapOf("weekly" to "health", "watering" to "garden")[routineId]
        override suspend fun taskZone(taskId: String) = mapOf("nightly" to "health")[taskId]
        override suspend fun readoutZone(readoutId: String): String? = null
        override suspend fun eventZone(eventId: String) = mapOf("ready" to "health")[eventId]
        override suspend fun runRoutine(runId: String) = mapOf("r1" to "weekly")[runId]
        override suspend fun taskRunTask(runId: String) = mapOf("n1" to "nightly")[runId]
        override suspend fun entryTool(entryId: String) = mapOf("w1" to "weight", "s1" to "seeds")[entryId]
        override suspend fun fileHolder(fileId: String) = mapOf("scan" to FileHolder.Tool("weight"), "plot" to FileHolder.Tool("seeds"), "joined" to FileHolder.Conversation)[fileId]
        override suspend fun zoneName(zoneId: String) = zoneId
        override suspend fun toolName(toolId: String) = toolId
        override fun isToolType(resource: String) = resource == "sequence"
    }

    /** The texts a refusal is made of, each with the arguments its format takes. */
    private fun text(key: String) = when (key) {
        "access_refused" -> "%1\$s %2\$s %3\$s"
        "access_refused_unknown" -> "%1\$s %2\$s"
        "access_target_zone", "access_target_tool" -> "%1\$s"
        "access_widening" -> "%1\$s %2\$s %3\$s"
        "access_widening_open" -> "%1\$s everything"
        else -> key
    }

    private fun refusal(mask: AccessMask, resource: String, operation: String, params: Map<String, Any?>) = runBlocking {
        AccessRules.refusal(mask, "Weekly", AccessRules.reach(resource, operation, params, lookups::isToolType), lookups, ::text)
    }

    @Test
    fun anEmptyMaskReachesEverything() {
        val open = AccessMask()
        assertEquals(AccessLevel.FULL, open.zone("anything"))
        assertNull(refusal(open, "zones", "create", mapOf("name" to "New")))
        assertNull(refusal(open, "app_config", "set", mapOf("category" to "main_screen")))
    }

    @Test
    fun aZoneReadGivesItsToolsToReadAndAZoneUsedGivesThemFull() {
        assertEquals(AccessLevel.READ, AccessMask(listOf(zone("health", AccessLevel.READ))).tool("weight", "health"))
        assertEquals(AccessLevel.FULL, AccessMask(listOf(zone("health", AccessLevel.USE))).tool("weight", "health"))
        // A tool's own grant counts when it is higher
        assertEquals(AccessLevel.USE, AccessMask(listOf(zone("health", AccessLevel.READ), tool("weight", AccessLevel.USE))).tool("weight", "health"))
        assertNull(AccessMask(listOf(zone("health", AccessLevel.FULL))).tool("seeds", "garden"))
    }

    @Test
    fun aToolReadMayBeReadButNotWritten() {
        val mask = AccessMask(listOf(tool("weight", AccessLevel.READ)))
        assertNull(refusal(mask, "tool_data", "get", mapOf("id" to "weight")))
        assertNotNull(refusal(mask, "tool_data", "batch_create", mapOf("tool_instance_id" to "weight")))
        assertNotNull(refusal(mask, "tool_data", "get", mapOf("id" to "meals")))
        // A tool type's own operation writes the tool's entries
        assertNotNull(refusal(mask, "sequence", "plan", mapOf("tool_instance_id" to "weight")))
    }

    @Test
    fun aKeptFileIsReadAsTheToolHoldingItAJoinedOneFreely() {
        val mask = AccessMask(listOf(tool("weight", AccessLevel.READ)))
        assertNull(refusal(mask, "files", "read", mapOf("id" to "scan")))
        assertNotNull(refusal(mask, "files", "read", mapOf("id" to "plot")))
        assertNull(refusal(mask, "files", "read", mapOf("id" to "joined")))
        // Images shown, each held as it would be alone
        assertNull(refusal(mask, "files", "show_images", mapOf("ids" to listOf("scan"))))
        assertNotNull(refusal(mask, "files", "show_images", mapOf("ids" to listOf("scan", "plot"))))
    }

    @Test
    fun aZoneUsedTakesNewToolsAndChangesItsToolsButNotItsOwnSettings() {
        val mask = AccessMask(listOf(zone("health", AccessLevel.USE)))
        assertNull(refusal(mask, "tools", "create", mapOf("zone_id" to "health")))
        assertNull(refusal(mask, "tools", "update", mapOf("tool_instance_id" to "weight")))
        assertNull(refusal(mask, "variables", "update", mapOf("variable_id" to "v-kcal")))
        assertNull(refusal(mask, "readings", "read", mapOf("variable" to "kcal", "value" to "value")))
        assertNotNull(refusal(mask, "zones", "update", mapOf("zone_id" to "health")))
        // A tool moved into a zone out of reach
        assertNotNull(refusal(mask, "tools", "update", mapOf("tool_instance_id" to "weight", "zone_id" to "garden")))
    }

    @Test
    fun aFilledMaskKeepsTheAppAndWhatItCannotPlaceOutOfReach() {
        val mask = AccessMask(listOf(zone("health", AccessLevel.FULL)))
        assertNotNull(refusal(mask, "zones", "create", mapOf("name" to "New")))
        assertNotNull(refusal(mask, "app_config", "set", mapOf("category" to "main_screen")))
        assertNotNull(refusal(mask, "routines", "create", emptyMap()))
        // The lists, the schemas and the date stay free
        assertNull(refusal(mask, "zones", "list", emptyMap()))
        assertNull(refusal(mask, "schemas", "get", mapOf("id" to "x")))
        assertNull(refusal(mask, "app_config", "get_current_datetime", emptyMap()))
    }

    @Test
    fun aZoneReadGivesItsRoutinesAndTheirRunsToReadAndAZoneFullGivesThemToWrite() {
        val read = AccessMask(listOf(zone("health", AccessLevel.READ)))
        assertNull(refusal(read, "routines", "get", mapOf("routine_id" to "weekly")))
        assertNull(refusal(read, "routines", "config", mapOf("routine_id" to "weekly")))
        assertNotNull(refusal(read, "routines", "config", mapOf("routine_id" to "watering")))
        assertNull(refusal(read, "ai_sessions", "run_history", mapOf("session_id" to "r1")))
        assertNull(refusal(read, "routines", "list_all", emptyMap()))
        assertNotNull(refusal(read, "ai_sessions", "list_sessions_for_routine", mapOf("routine_id" to "watering")))
        // Any other session
        assertNotNull(refusal(read, "ai_sessions", "get_session", mapOf("session_id" to "r1")))
        // A zone used writes its tools, not its routines
        val used = AccessMask(listOf(zone("health", AccessLevel.USE)))
        assertNotNull(refusal(used, "routines", "create", mapOf("zone_id" to "health")))
        assertNotNull(refusal(used, "routines", "update", mapOf("routine_id" to "weekly")))
        val full = AccessMask(listOf(zone("health", AccessLevel.FULL)))
        assertNull(refusal(full, "routines", "create", mapOf("zone_id" to "health")))
        assertNull(refusal(full, "routines", "delete", mapOf("routine_id" to "weekly")))
        // A routine moved into a zone out of reach, a run of an unknown routine
        assertNotNull(refusal(full, "routines", "update", mapOf("routine_id" to "weekly", "zone_id" to "garden")))
        assertNotNull(refusal(full, "ai_sessions", "run_history", mapOf("session_id" to "r9")))
        // A routine run now, as a Task: a use of its zone
        assertNull(refusal(used, "routines", "execute_manual", mapOf("routine_id" to "weekly")))
        assertNotNull(refusal(read, "routines", "execute_manual", mapOf("routine_id" to "weekly")))
        assertNotNull(refusal(full, "routines", "execute_manual", mapOf("routine_id" to "watering")))
        // What its joined pointers name is read: an entry of its zone, not one of the garden's
        fun pointing(kind: String, id: String) = listOf(mapOf("type" to "pointer", "pointer" to mapOf("selection" to mapOf("target" to mapOf("kind" to kind, "id" to id)))))
        assertNull(refusal(used, "routines", "execute_manual", mapOf("routine_id" to "weekly", "joined" to pointing("ENTRY", "w1"))))
        assertNotNull(refusal(used, "routines", "execute_manual", mapOf("routine_id" to "weekly", "joined" to pointing("ENTRY", "s1"))))
        assertNotNull(refusal(used, "routines", "execute_manual", mapOf("routine_id" to "weekly", "joined" to pointing("ZONE", "garden"))))
        assertNull(refusal(used, "routines", "execute_manual", mapOf("routine_id" to "weekly", "joined" to listOf(mapOf("type" to "text", "text" to "Hello")))))
    }

    @Test
    fun aFilterComparedWithAVariable_readsIt() {
        val read = AccessMask(listOf(zone("health", AccessLevel.READ)))
        fun over(variable: String) = listOf(mapOf("left" to mapOf("field" to "data.value"), "op" to ">", "right" to mapOf("variable" to variable, "value" to "value")))
        // A variable of its zone, not one of the garden's
        assertNull(refusal(read, "tool_data", "get", mapOf("tool_instance_id" to "weight", "filters" to over("kcal"))))
        assertNotNull(refusal(read, "tool_data", "get", mapOf("tool_instance_id" to "weight", "filters" to over("sowing"))))
        // A reading's filters too, a reading opposite reaching its own target
        assertNotNull(refusal(read, "readings", "read", mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to "weight"), "filters" to over("sowing")))))
        val seeds = listOf(mapOf("left" to mapOf("field" to "data.value"), "op" to ">", "right" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to "seeds"))))))
        assertNotNull(refusal(read, "tool_data", "get", mapOf("tool_instance_id" to "weight", "filters" to seeds)))
    }

    private fun widening(given: AccessMask, holder: AccessMask) = runBlocking { AccessRules.widening(given, holder, "Weekly", lookups, ::text) }

    @Test
    fun anAccessWrittenForARoutineIsNoWiderThanTheWritersOwn() {
        val holder = AccessMask(listOf(zone("health", AccessLevel.USE), tool("seeds", AccessLevel.READ)))
        assertNull(widening(AccessMask(listOf(zone("health", AccessLevel.READ), tool("seeds", AccessLevel.READ))), holder))
        // A tool of a zone used is reached in full
        assertNull(widening(AccessMask(listOf(tool("weight", AccessLevel.FULL))), holder))
        assertNotNull(widening(AccessMask(listOf(zone("health", AccessLevel.FULL))), holder))
        assertNotNull(widening(AccessMask(listOf(tool("seeds", AccessLevel.USE))), holder))
        assertNotNull(widening(AccessMask(listOf(zone("garden", AccessLevel.READ))), holder))
        // Listing nothing reaches everything
        assertNotNull(widening(AccessMask(), holder))
        // Without limits, anything goes
        assertNull(widening(AccessMask(), AccessMask()))
    }

    @Test
    fun aMaskThatReachesNothingRefusesEverythingButWhatIsFree() {
        assertNotNull(refusal(AccessMask.NOTHING, "tool_data", "get", mapOf("id" to "weight")))
        assertNull(refusal(AccessMask.NOTHING, "zones", "list", emptyMap()))
    }

    @Test
    fun theStoredFormReadsBack() {
        val mask = AccessMask(listOf(zone("health", AccessLevel.USE), tool("seeds", AccessLevel.READ)))
        assertEquals(mask, AccessMask.fromJson(mask.toJson().toString()))
        val stored = AccessMask(listOf(zone("health", AccessLevel.USE))).toJson().getJSONObject(0)
        assertEquals("use", stored.getString("level"))
        assertEquals("ZONE", stored.getJSONObject("target").getString("kind"))
        assertEquals("health", stored.getJSONObject("target").getString("id"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun anAccessIsGivenOnAZoneOrAToolAlone() {
        AccessGrant(Reference(ReferenceKind.VARIABLE, "kcal"), AccessLevel.READ)
    }

    @Test
    fun aReadingOfASelection_isHeldAsItsTarget() {
        val mask = AccessMask(listOf(zone("health", AccessLevel.READ)))
        fun reading(kind: String, id: String) = refusal(mask, "readings", "read", mapOf("selection" to mapOf("target" to mapOf("kind" to kind, "id" to id))))
        assertNull(reading("TOOL_INSTANCE", "weight"))
        assertNull(reading("ENTRY", "w1"))
        assertNotNull(reading("ENTRY", "s1"))
        assertNotNull(reading("ZONE", "garden"))
    }

    @Test
    fun aTask_isRunAsAUseOfItsZone() {
        assertNull(refusal(AccessMask(listOf(zone("health", AccessLevel.USE))), "tasks", "run", mapOf("task_id" to "nightly")))
        assertNotNull(refusal(AccessMask(listOf(zone("health", AccessLevel.READ))), "tasks", "run", mapOf("task_id" to "nightly")))
    }

    @Test
    fun aTaskWrittenUnderAMask_reachesNoFurtherThanIt() {
        val mask = AccessMask(listOf(zone("health", AccessLevel.USE)))
        fun step(json: String) = org.json.JSONObject(json)
        fun reaches(json: String) = runBlocking {
            AccessRules.refusal(mask, "Weekly", app.treelune.core.tasks.TaskSteps.reaches(step(json), { null }, lookups::isToolType), lookups, ::text)
        }
        assertNull(reaches("""{"kind": "create_entry", "tool_instance_id": "weight", "values": {"data.kg": {"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "meals"}}, "reduction": "FIRST"}}}}"""))
        assertNotNull(reaches("""{"kind": "create_entry", "tool_instance_id": "seeds"}"""))
        assertNotNull(reaches("""{"kind": "call_api", "api_id": "a", "inputs": {"q": {"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "seeds"}}, "reduction": "FIRST"}}}}"""))
        assertNull(reaches("""{"kind": "call_api", "api_id": "a", "inputs": {"q": {"constant": "x"}}}"""))
    }

    /** A Task's run is held by its Task's zone: read with it, resumed and cancelled by using it. */
    @Test
    fun aTaskRunIsHeldByItsTasksZone() {
        val read = AccessMask(listOf(zone("health", AccessLevel.READ)))
        assertNull(refusal(read, "tasks", "get_run", mapOf("run_id" to "n1")))
        assertNotNull(refusal(read, "tasks", "resume", mapOf("run_id" to "n1")))
        assertNotNull(refusal(read, "tasks", "cancel", mapOf("run_id" to "n1")))
        val use = AccessMask(listOf(zone("health", AccessLevel.USE)))
        assertNull(refusal(use, "tasks", "resume", mapOf("run_id" to "n1")))
        assertNotNull(refusal(AccessMask(listOf(zone("garden", AccessLevel.FULL))), "tasks", "get_run", mapOf("run_id" to "n1")))
    }

    /** A conversation is in no zone: under a mask, it is not read, whatever the zones given. */
    @Test
    fun theConversationsAreReadWithTheWholeAppAlone() {
        val full = AccessMask(listOf(zone("health", AccessLevel.FULL)))
        assertNotNull(refusal(full, "ai_sessions", "list", emptyMap()))
        assertNotNull(refusal(full, "ai_sessions", "conversation_history", mapOf("session_id" to "c1")))
        assertNull(refusal(AccessMask(), "ai_sessions", "list", emptyMap()))
    }
}

package app.treelune.tools.path

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.scheduling.SchedulersHeld
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A Path through the dispatcher, as a screen or the AI calls it (docs/TOOLS.md, « Path »): its
 * grammar's rules checked when written, `self` typed by their kind and the Path's own views read
 * through "self"; its stages written by its operations alone, an ordinary write refused; a level
 * passed by the judge once another tool's entries reach its threshold, after their write; a
 * manual state noted and its step undone, `note_if` holding; a run stopped, its states frozen, then a new
 * one prepared with the plan copied and started; the view `stages` read by the core's reading.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PathServiceTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        @Suppress("UNCHECKED_CAST")
        return result.data as Map<String, Any?>
    }

    /** A run prepared with [params], then started: its root's id. */
    private suspend fun begin(params: Map<String, Any?>): String {
        val run = ok("path.prepare", params)["run"] as String
        ok("path.start", mapOf("tool_instance_id" to params["tool_instance_id"], "run" to run))
        return run
    }

    private fun json(text: String): Map<String, Any?> = app.treelune.core.utils.JsonUtils.toMap(JSONObject(text))

    @Test
    fun `a sequence of levels, each passed by the judge at its threshold of practice, its runs closed and copied`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Konnakol"))["zone_id"] as String
        val practice = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking",
            "config" to mapOf("name" to "Practice", "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to emptyList<String>())))["tool_instance_id"] as String
        val previous = """{"left": {"field": "id"}, "op": "in", "right": {"self": "previous"}}"""
        val passed = """{"left": {"field": "data.state"}, "op": "in", "right": {"constant": ["passed"]}}"""
        fun stages(filters: String) = """{"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [$filters]}, "reduction": "COUNT"}}"""
        val config = json("""{"name": "Konnakol", "root_kind": "course", "kinds": [
            {"name": "Course", "key": "course", "contains": ["level"], "states": [{"key": "ongoing", "name": "Ongoing"}], "default_state": "ongoing"},
            {"name": "Level", "key": "level", "plan_fields": [{"name": "threshold", "display_name": "Threshold", "type": "NUMERIC", "config": {"decimals": 0}}], "states": [
                {"key": "mastered", "name": "Mastered", "manual": true, "note_if": {"left": {"self": "state"}, "op": "in", "right": {"constant": ["passed"]}}},
                {"key": "passed", "name": "Passed", "record": true, "when": {"all": [
                    {"left": {"self": "state"}, "op": "in", "right": {"constant": ["current"]}},
                    {"left": {"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "$practice"}}, "reduction": "COUNT"}}, "op": ">=", "right": {"self": "threshold"}}]}},
                {"key": "current", "name": "Current", "when": {"left": ${stages("$previous, $passed")}, "op": "=", "right": ${stages(previous)}}},
                {"key": "locked", "name": "Locked"}], "default_state": "locked"}]}""")
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config))["tool_instance_id"] as String

        // The fields of its views are named in words, read from another place than the Path's screens
        for (view in listOf(PathRows.STAGES, PathRows.MOVES)) {
            val target = app.treelune.core.selection.Reference(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, path)
            val fields = app.treelune.core.views.Views.of(target, view, context, app.treelune.core.strings.Strings.`for`(context = context)).fields
            fields.filterKeys { it != "data.threshold" }.forEach { (key, field) ->
                assertFalse("$view, $key: ${field.displayName}", field.displayName == field.name || field.displayName.startsWith("["))
            }
        }

        // A rule reading `self` where the kind has no such field is refused when written
        val wrong = JSONObject(JSONObject(config).toString())
        wrong.getJSONArray("kinds").getJSONObject(1).getJSONArray("states").getJSONObject(1).getJSONObject("when").getJSONArray("all")
            .getJSONObject(1).put("right", JSONObject().put("self", "limit"))
        assertFalse(coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to path, "config" to app.treelune.core.utils.JsonUtils.toMap(wrong))).isSuccess)

        val run = begin(mapOf("tool_instance_id" to path, "name" to "Spring"))
        val ids = ok("path.write_plan", mapOf("tool_instance_id" to path, "stages" to listOf(
            mapOf("key" to "n1", "kind" to "level", "name" to "Level 1", "fields" to mapOf("threshold" to 2)),
            mapOf("key" to "n2", "kind" to "level", "name" to "Level 2", "fields" to mapOf("threshold" to 4))
        )))["ids"] as Map<*, *>
        val n1 = ids["n1"] as String
        val n2 = ids["n2"] as String

        suspend fun states(): Map<String, Any?> = (ok("path.state", mapOf("tool_instance_id" to path))["stages"] as List<*>)
            .map { it as Map<*, *> }.associate { it["id"] as String to (it["data"] as Map<*, *>)["state"] }
        assertEquals("current", states()[n1])
        assertEquals("locked", states()[n2])

        // An ordinary write of a stage is refused, saying what to do
        val written = coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to path, "name" to "Level 3"))
        assertFalse(written.isSuccess)
        assertTrue(written.error, written.error!!.contains("write_plan"))

        // Two sessions of practice, written by the user: the judge writes the first level passed, the second opens
        repeat(2) { ok("tool_data.create", mapOf("tool_instance_id" to practice, "name" to "Session", "data" to mapOf("value" to 1))) }
        assertEquals("passed", states()[n1])
        assertEquals("current", states()[n2])

        // A manual state its note_if allows, noted then undone by the history; refused where it does not hold
        assertFalse(coordinator.processUserAction("path.note", mapOf("tool_instance_id" to path, "stage" to n2, "state" to "mastered")).isSuccess)
        val step = ok("path.note", mapOf("tool_instance_id" to path, "stage" to n1, "state" to "mastered"))["step_id"]
        assertEquals("mastered", states()[n1])
        ok("history.undo", mapOf("id" to step))
        assertEquals("passed", states()[n1])

        // The view read by the core: one level passed
        val count = ok("readings.read", mapOf("selection" to json("""{"target": {"kind": "TOOL_INSTANCE", "id": "$path"}, "view": "stages",
            "filters": [$passed], "sort": [{"field": "data.position", "direction": "asc"}]}"""), "reduction" to "COUNT", "reference" to System.currentTimeMillis()))
        assertEquals(1, (count["value"] as Number).toInt())

        // Stopped: its states frozen; a new run copies the plan, its thresholds, without the moves
        ok("path.stop", mapOf("tool_instance_id" to path))
        val next = begin(mapOf("tool_instance_id" to path, "copy" to run))
        val read = PathRead.of(context, path)!!
        assertEquals("passed", read.stage(n1)!!.finalState)
        val copied = read.stages.filter { it.run == next && !it.isRoot }.sortedBy { it.position }
        assertEquals(listOf("Level 1", "Level 2"), copied.map { it.name })
        assertEquals(listOf(2, 4), copied.map { (it.fields["threshold"] as Number).toInt() })
        assertTrue(read.isDone(read.stage(run)!!))
        // No move copied; the practice already counting 2, the judge wrote the copy's first level passed at once
        assertEquals(listOf("passed"), copied[0].moves.map { it.state })
        assertTrue(copied[1].moves.isEmpty())
        assertEquals("passed", states()[copied[0].id])
        assertEquals("current", states()[copied[1].id])
    }

    @Test
    fun `a run opened on its schedule by the judge, once, ending at the next start or its length, a chained run opened as soon as the one before closes, its states told once`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Habits"))["zone_id"] as String
        val done = """{"left": {"field": "data.state"}, "op": "in", "right": {"constant": ["done"]}}"""
        val children = """{"left": {"field": "data.parent"}, "op": "in", "right": {"self": "id"}}"""
        fun count(filters: String) = """{"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [$filters]}, "reduction": "COUNT"}}"""
        fun config(opens: String, lasts: Long? = null) = json("""{"name": "Day", "root_kind": "day", "run_opens": "$opens", ${lasts?.let { "\"run_lasts\": $it," } ?: ""}
            "schedule": {"pattern": {"type": "DailyMultiple", "times": ["06:00"]}}, "kinds": [
            {"name": "Day", "key": "day", "contains": ["task"], "states": [
                {"key": "finished", "name": "Finished", "closes_run": true, "when": {"all": [
                    {"left": ${count("$children, $done")}, "op": "=", "right": ${count(children)}},
                    {"left": ${count(children)}, "op": ">", "right": {"constant": 0}}]}},
                {"key": "ongoing", "name": "Ongoing"}], "default_state": "ongoing"},
            {"name": "Task", "key": "task", "states": [{"key": "done", "name": "Done", "manual": true, "notify": true}, {"key": "todo", "name": "To do"}], "default_state": "todo"}]}""")

        // Each day at 06:00: the judge opens the run of the last start come since the Path was
        // made (two days ago here), ending at the next start, and opens no second one
        val now = System.currentTimeMillis()
        val pattern = app.treelune.core.utils.SchedulePattern.DailyMultiple(listOf("06:00"))
        val lastStart = app.treelune.core.utils.ScheduleCalculator.calculateNextExecution(pattern, now - 24 * 3600_000L)!!
        val nextStart = app.treelune.core.utils.ScheduleCalculator.calculateNextExecution(pattern, lastStart)!!
        suspend fun scheduledPath(lasts: Long?): String {
            val id = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config("scheduled", lasts)))["tool_instance_id"] as String
            val dao = app.treelune.core.database.AppDatabase.getDatabase(context).toolInstanceDao()
            dao.updateToolInstance(dao.getToolInstanceById(id)!!.copy(created_at = now - 2 * 24 * 3600_000L))
            ok("path.judge", mapOf("tool_instance_id" to id))
            ok("path.judge", mapOf("tool_instance_id" to id))
            return id
        }
        val daily = PathRead.of(context, scheduledPath(null))!!.runs()
        assertEquals(1, daily.size)
        assertEquals(lastStart, daily.single().moves.first().at)
        assertEquals(nextStart, daily.single().plannedEnd)
        // A length beyond the next start: the next start closes the run all the same
        assertEquals(nextStart, PathRead.of(context, scheduledPath(3 * 24 * 3600_000L))!!.runs().single().plannedEnd)
        // A length short of it: the run closes at its end
        assertEquals(lastStart + 3600_000L, PathRead.of(context, scheduledPath(3600_000L))!!.runs().single().plannedEnd)

        // A run opened on a schedule without one: refused
        val refused = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE,
            "config" to config("scheduled") - "schedule"))
        assertFalse(refused.isSuccess)

        // Chained: the root finished closes the run, and the next opens at once with the plan copied
        val chained = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config("chained")))["tool_instance_id"] as String
        val first = begin(mapOf("tool_instance_id" to chained, "name" to "Lap"))
        val task = (ok("path.write_plan", mapOf("tool_instance_id" to chained, "stages" to listOf(mapOf("key" to "t", "kind" to "task", "name" to "Stretch"))))["ids"] as Map<*, *>)["t"] as String
        // A stage seen for the first time tells the state it is in, once
        assertEquals("todo", PathRead.of(context, chained)!!.entity(task)!!.state!!.let { JSONObject(it).optString(PathStages.TOLD) })
        ok("path.note", mapOf("tool_instance_id" to chained, "stage" to task, "state" to "done"))
        val read = PathRead.of(context, chained)!!
        assertEquals("done", read.entity(task)!!.state!!.let { JSONObject(it).optString(PathStages.TOLD) })
        assertTrue(read.isDone(read.stage(first)!!))
        assertEquals("finished", read.stage(first)!!.finalState)
        val next = read.running()!!
        assertTrue(next.id != first)
        assertEquals(listOf("Stretch"), read.stages.filter { it.run == next.id && !it.isRoot }.map { it.name })
    }

    @Test
    fun `links looping freely while no rule reads their type, a config coming to read it refused, the loop named`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Guitar"))["zone_id"] as String
        fun config(rule: String?) = json("""{"name": "Guitar", "root_kind": "tree", "link_types": [{"key": "see", "name": "See also"}], "kinds": [
            {"name": "Tree", "key": "tree", "contains": ["skill"], "states": [{"key": "open", "name": "Open"}], "default_state": "open"},
            {"name": "Skill", "key": "skill", "states": [{"key": "done", "name": "Done", "manual": true}, ${rule?.let { "{\"key\": \"ready\", \"name\": \"Ready\", \"when\": $it}," } ?: ""} {"key": "todo", "name": "To do"}], "default_state": "todo"}]}""")
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config(null)))["tool_instance_id"] as String
        begin(mapOf("tool_instance_id" to path, "name" to "Spring"))
        // Each waits for the other through « See also », which no rule reads: drawn, never computed
        ok("path.write_plan", mapOf("tool_instance_id" to path, "stages" to listOf(
            mapOf("key" to "a", "kind" to "skill", "name" to "Chords", "links" to listOf(mapOf("from" to "b", "type" to "see"))),
            mapOf("key" to "b", "kind" to "skill", "name" to "Scales", "links" to listOf(mapOf("from" to "a", "type" to "see")))
        )))
        val linked = """{"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [
            {"left": {"field": "id"}, "op": "in", "right": {"self": "links", "type": "see"}},
            {"left": {"field": "data.state"}, "op": "in", "right": {"constant": ["done"]}}]}, "reduction": "COUNT"}}"""
        val refused = coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to path,
            "config" to config("""{"left": $linked, "op": ">", "right": {"constant": 0}}""")))
        assertFalse(refused.isSuccess)
        assertTrue(refused.error, refused.error!!.contains("Chords") && refused.error!!.contains("Scales"))
    }

    @Test
    fun `a plan or a change that would loop through links a rule reads is refused before it writes anything`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Italian"))["zone_id"] as String
        val after = """{"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [
            {"left": {"field": "id"}, "op": "in", "right": {"self": "links", "type": "after"}},
            {"left": {"field": "data.state"}, "op": "in", "right": {"constant": ["done"]}}]}, "reduction": "COUNT"}}"""
        val config = json("""{"name": "Italian", "root_kind": "tree", "link_types": [{"key": "after", "name": "After"}], "kinds": [
            {"name": "Tree", "key": "tree", "contains": ["place", "skill"], "states": [{"key": "open", "name": "Open"}], "default_state": "open"},
            {"name": "Place", "key": "place", "contains": ["skill"], "states": [{"key": "open", "name": "Open"}], "default_state": "open"},
            {"name": "Skill", "key": "skill", "states": [{"key": "done", "name": "Done", "manual": true},
                {"key": "ready", "name": "Ready", "when": {"left": $after, "op": ">", "right": {"constant": 0}}}, {"key": "todo", "name": "To do"}], "default_state": "todo"}]}""")
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config))["tool_instance_id"] as String
        begin(mapOf("tool_instance_id" to path, "name" to "Spring"))
        suspend fun count() = PathRead.of(context, path)!!.stages.size
        val before = count()

        // Skills held in their place and linked from it: the place waits for them, they for it
        val refused = coordinator.processUserAction("path.write_plan", mapOf("tool_instance_id" to path, "stages" to listOf(
            mapOf("key" to "p", "kind" to "place", "name" to "Verbs"),
            mapOf("key" to "a", "under" to "p", "kind" to "skill", "name" to "Present", "links" to listOf(mapOf("from" to "p", "type" to "after"))),
            mapOf("key" to "b", "under" to "p", "kind" to "skill", "name" to "Past", "links" to listOf(mapOf("from" to "a", "type" to "after")))
        )))
        assertFalse(refused.isSuccess)
        assertEquals("nothing written", before, count())

        // A change that would loop is refused just as whole: the links stay as they were
        val ids = ok("path.write_plan", mapOf("tool_instance_id" to path, "stages" to listOf(
            mapOf("key" to "a", "kind" to "skill", "name" to "Present"),
            mapOf("key" to "b", "kind" to "skill", "name" to "Past", "links" to listOf(mapOf("from" to "a", "type" to "after")))
        )))["ids"] as Map<*, *>
        val a = ids["a"] as String
        val b = ids["b"] as String
        assertFalse(coordinator.processUserAction("path.update_stage", mapOf("tool_instance_id" to path, "stage" to a,
            "links" to listOf(mapOf("from" to b, "type" to "after")))).isSuccess)
        val read = PathRead.of(context, path)!!
        assertTrue(read.stage(a)!!.links.isEmpty())
        assertEquals(listOf(Link(a, "after")), read.stage(b)!!.links)
    }

    @Test
    fun `a run reaching its end with confirm awaits its validation, the tile marked, until validated`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Running"))["zone_id"] as String
        val config = json("""{"name": "Week", "root_kind": "week", "confirm": true, "notify_validation": true, "run_lasts": 1, "kinds": [
            {"name": "Week", "key": "week", "contains": ["run"], "states": [{"key": "ongoing", "name": "Ongoing"}], "default_state": "ongoing"},
            {"name": "Run", "key": "run", "states": [{"key": "done", "name": "Done", "manual": true}, {"key": "todo", "name": "To do"}], "default_state": "todo"}]}""")
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config))["tool_instance_id"] as String
        val run = begin(mapOf("tool_instance_id" to path, "name" to "Week 1"))
        Thread.sleep(5)
        // Its end past: the judge leaves it open, awaiting, rather than freezing it
        ok("path.judge", mapOf("tool_instance_id" to path))
        val read = PathRead.of(context, path)!!
        assertFalse(read.isDone(read.stage(run)!!))
        assertEquals(listOf(run), read.awaiting().map { it.id })
        val waiting = coordinator.processUserAction("tools.waiting", emptyMap())
        assertEquals("the tile's dot", 1, (waiting.data!!["tools"] as Map<*, *>)[path])

        ok("path.validate", mapOf("tool_instance_id" to path, "run" to run))
        val validated = PathRead.of(context, path)!!
        assertTrue(validated.isDone(validated.stage(run)!!))
        assertTrue(validated.awaiting().isEmpty())
        assertEquals("ongoing", validated.stage(run)!!.finalState)
        val after = coordinator.processUserAction("tools.waiting", emptyMap())
        assertEquals("no dot once validated", 0, (after.data!!["tools"] as Map<*, *>)[path])
    }

    @Test
    fun `a kind's readout computed on each stage with self, a field of the plan among its values, its short form and its gauge, a name no value has refused`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Drawing"))["zone_id"] as String
        fun count(filters: String) = """{"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [$filters]}, "reduction": "COUNT"}}"""
        val content = """{"left": {"field": "data.parent"}, "op": "in", "right": {"self": "id"}}"""
        val done = """{"left": {"field": "data.state"}, "op": "in", "right": {"constant": ["done"]}}"""
        fun config(core: String, cap: String = "cap") = json("""{"name": "Cycle", "root_kind": "cycle", "kinds": [
            {"name": "Cycle", "key": "cycle", "contains": ["week"], "states": [{"key": "ongoing", "name": "Ongoing"}], "default_state": "ongoing"},
            {"name": "Week", "key": "week", "contains": ["session"], "states": [{"key": "open", "name": "Open"}], "default_state": "open",
             "plan_fields": [{"name": "cap", "display_name": "Cap", "type": "NUMERIC", "config": {"decimals": 0}}],
             "readout": {"values": [{"name": "done", "value": ${count("$content, $done")}}, {"name": "total", "value": ${count(content)}},
                                    {"name": "cap", "value": {"self": "$cap"}}],
                         "core": "$core", "gauge": "done / cap"}},
            {"name": "Session", "key": "session", "states": [{"key": "done", "name": "Done", "manual": true}, {"key": "todo", "name": "To do"}], "default_state": "todo"}]}""")
        // A short form naming no value of the readout is refused when written
        assertFalse(coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config("{done} / {all}"))).isSuccess)
        // A value self does not reach on the kind is refused when written, its values named
        val unknown = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE,
            "config" to config("{done} / {total}", cap = "ceiling")))
        assertFalse(unknown.isSuccess)
        assertTrue(unknown.error!!, unknown.error!!.contains("ceiling"))
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config("{done} / {total} ({cap})")))["tool_instance_id"] as String
        begin(mapOf("tool_instance_id" to path, "name" to "July"))
        // The plan sent flat, a session before the week it goes under: the week written first
        val plan = mapOf("tool_instance_id" to path, "stages" to listOf(
            mapOf("key" to "a", "under" to "w", "kind" to "session", "name" to "Session 1"),
            mapOf("key" to "w", "kind" to "week", "name" to "Week 1", "fields" to mapOf("cap" to 4)),
            mapOf("key" to "b", "under" to "w", "kind" to "session", "name" to "Session 2")))
        // As the AI and the connector send it, held to the operation's schema: a list passes, a text does not
        val operation = app.treelune.core.tools.ToolOperations.find(app.treelune.core.tools.ToolTypeManager.getToolType(PathRows.TOOLTYPE)!!, "write_plan", context)!!
        val schema = app.treelune.core.tools.ToolOperations.schema(PathRows.TOOLTYPE, operation, context)
        val check = app.treelune.core.validation.SchemaValidator.validate(schema, plan - "tool_instance_id", context)
        assertTrue(check.errorMessage, check.isValid)
        assertFalse(app.treelune.core.validation.SchemaValidator.validate(schema, mapOf("stages" to "Week 1"), context).isValid)
        // A stage under a key the send does not have, refused
        val lost = coordinator.processUserAction("path.write_plan", mapOf("tool_instance_id" to path, "stages" to listOf(
            mapOf("under" to "x", "kind" to "week", "name" to "Week 0"))))
        assertFalse(lost.isSuccess)
        assertTrue(lost.error, lost.error!!.contains("Week 0"))
        val ids = ok("path.write_plan", plan)["ids"] as Map<*, *>
        ok("path.note", mapOf("tool_instance_id" to path, "stage" to ids["a"], "state" to "done"))
        val read = PathRead.of(context, path)!!
        val now = System.currentTimeMillis()
        val outcome = read.replay(now)
        val readouts = read.readouts(read.stages, outcome, now)
        val week = readouts.getValue(ids["w"] as String)
        // A field of the plan read through self, beside the readings
        assertEquals("1 / 2 (4)", week.core)
        assertEquals(0.25, week.gauge!!, 1e-9)
        // A kind without a readout has none
        assertFalse(readouts.containsKey(ids["a"]))
    }

    /** The schedulers held off: the tick each tool's creation starts in the background would act in the middle of it. */
    @Test
    fun `a write judges the Paths whose rules read its tool, through a variable too, and no other`() = runBlocking<Unit> { SchedulersHeld.during {
        val zone = ok("zones.create", mapOf("name" to "Reading"))["zone_id"] as String
        suspend fun tracking(name: String) = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking",
            "config" to mapOf("name" to name, "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to emptyList<String>())))["tool_instance_id"] as String
        suspend fun note(tool: String) = ok("tool_data.create", mapOf("tool_instance_id" to tool, "name" to "Page", "data" to mapOf("value" to 1)))
        val pages = tracking("Pages")
        val other = tracking("Other")
        val variable = ok("variables.create", mapOf("zone_id" to zone, "name" to "pages_read", "label" to "Pages read", "definition" to json("""{
            "terms": {"n": {"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "$pages"}}, "reduction": "COUNT"}}},
            "values": [{"key": "value", "formula": "n", "field": {"name": "value", "display_name": "Value", "type": "NUMERIC", "config": {"decimals": 0}}}]}""")))["variable_id"] as String
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to json("""{"name": "Book", "root_kind": "book", "kinds": [
            {"name": "Book", "key": "book", "states": [
                {"key": "begun", "name": "Begun", "record": true, "when": {"left": {"variable": "$variable", "value": "value"}, "op": ">=", "right": {"constant": 1}}},
                {"key": "closed", "name": "Closed"}], "default_state": "closed"}]}""")))["tool_instance_id"] as String
        val run = begin(mapOf("tool_instance_id" to path, "name" to "Spring"))
        suspend fun records() = PathRead.of(context, path)!!.stage(run)!!.moves.map { it.state }.filter { it == "begun" }

        // The rule already holds, by an entry no step wrote: a write elsewhere does not bring the judge
        val dao = app.treelune.core.database.AppDatabase.getDatabase(context).toolDataDao()
        val read = dao.getById(note(other)["id"] as String)!!
        dao.insert(read.copy(id = "page-0", toolInstanceId = pages))
        note(other)
        assertTrue(records().isEmpty())
        // One in the tool the variable reads does
        note(pages)
        assertEquals(listOf("begun"), records())
    } }

    @Test
    fun `fields written without their name in two kinds are named by the app, the same label the same key`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Cellar"))["zone_id"] as String
        val created = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to json("""{"name": "Cellar", "root_kind": "season", "kinds": [
            {"name": "Season", "key": "season", "contains": ["cask", "bottle"]},
            {"name": "Cask", "key": "cask", "plan_fields": [{"display_name": "Grape", "type": "TEXT"}, {"display_name": "Position", "type": "TEXT"}]},
            {"name": "Bottle", "key": "bottle", "plan_fields": [{"display_name": "Litres", "type": "NUMERIC", "config": {"decimals": 1}}],
             "fill_fields": [{"display_name": "Grape", "type": "TEXT"}]}]}""")))
        val config = (ok("tools.get", mapOf("tool_instance_id" to created["tool_instance_id"]))["tool_instance"] as Map<*, *>)["config"] as Map<*, *>
        val kinds = config["kinds"] as List<*>
        fun names(kind: Int, list: String) = ((kinds[kind] as Map<*, *>)[list] as? List<*>).orEmpty().map { (it as Map<*, *>)["name"] as String }
        assertEquals("grape", names(1, "plan_fields")[0])
        assertTrue(names(1, "plan_fields")[1].let { it.isNotEmpty() && it != "position" })
        assertEquals(1, names(2, "plan_fields").size)
        assertTrue(names(2, "plan_fields")[0].isNotEmpty())
        assertEquals(listOf("grape"), names(2, "fill_fields"))
    }

    @Test
    fun `a brick's own icon drawn in place of its kind's, kept by a copy, taken away for its kind's again`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Garden"))["zone_id"] as String
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to json("""{"name": "Garden", "root_kind": "year", "kinds": [
            {"name": "Year", "key": "year", "contains": ["bed"]},
            {"name": "Bed", "key": "bed", "icon": "leaf"}]}""")))["tool_instance_id"] as String
        val run = begin(mapOf("tool_instance_id" to path, "name" to "This year"))
        val ids = ok("path.write_plan", mapOf("tool_instance_id" to path, "stages" to listOf(
            mapOf("key" to "roses", "kind" to "bed", "name" to "Roses", "icon" to "flower"),
            mapOf("key" to "herbs", "kind" to "bed", "name" to "Herbs")
        )))["ids"] as Map<*, *>
        suspend fun icons(of: String): Map<String, String?> {
            val read = PathRead.of(context, path)!!
            val stages = read.stages.filter { it.run == of }
            return PathDiagram.of(read.grammar, stages, { null }, { emptyList() }).nodes.associate { it.label!! to it.icon }
        }
        assertEquals(mapOf("Roses" to "flower", "Herbs" to "leaf"), icons(run))
        val copy = ok("path.prepare", mapOf("tool_instance_id" to path, "copy" to run))["run"] as String
        assertEquals(mapOf("Roses" to "flower", "Herbs" to "leaf"), icons(copy))
        ok("path.update_stage", mapOf("tool_instance_id" to path, "stage" to ids["roses"], "icon" to null))
        assertEquals(mapOf("Roses" to "leaf", "Herbs" to "leaf"), icons(run))
    }

    @Test
    fun `a brick is folded by its state alone, never by the app to fit, and a tile reads every level as a graph`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Seasons"))["zone_id"] as String
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to json("""{"name": "Seasons", "root_kind": "year", "kinds": [
            {"name": "Year", "key": "year", "contains": ["season"], "layout": "parts"},
            {"name": "Season", "key": "season", "contains": ["week"], "layout": "parts", "states": [{"key": "past", "name": "Past", "paint": {"folded": true}}], "default_state": "past"},
            {"name": "Week", "key": "week"}]}""")))["tool_instance_id"] as String
        val run = begin(mapOf("tool_instance_id" to path, "name" to "This year"))
        ok("path.write_plan", mapOf("tool_instance_id" to path, "stages" to listOf(
            mapOf("key" to "winter", "kind" to "season", "name" to "Winter"),
            mapOf("key" to "w1", "kind" to "week", "name" to "Week 1", "under" to "winter")
        )))
        val read = PathRead.of(context, path)!!
        val stages = read.stages.filter { it.run == run }
        val spec = PathDiagram.of(read.grammar, stages, { stage -> if (stage.kind == "season") "past" else null }, { emptyList() })
        val winter = stages.first { it.name == "Winter" }.id
        assertEquals(setOf(winter), spec.foldedAtFirst)
        assertTrue(spec.nodes.filter { it.id != winter }.all { it.fold == app.treelune.core.drawing.diagram.DiagramFold.OPEN })
        assertTrue(spec.parts && spec.nodes.any { it.parts })
        val graph = spec.inGraph()
        assertTrue(!graph.parts && graph.nodes.none { it.parts })
    }

    @Test
    fun `a state entered emits its event once, however many judges pass at the same time`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Contacts"))["zone_id"] as String
        val event = ok("events.create", mapOf("zone_id" to zone, "name" to "Contacted"))["event_id"] as String
        val task = ok("tasks.create", mapOf("zone_id" to zone, "name" to "Listener",
            "triggers" to listOf(mapOf("kind" to app.treelune.core.triggers.Triggers.EVENT, "event" to mapOf("kind" to "EVENT", "id" to event)))))["task_id"] as String
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to json("""{"name": "People", "root_kind": "circle", "kinds": [
            {"name": "Circle", "key": "circle", "contains": ["person"], "states": [{"key": "ongoing", "name": "Ongoing"}], "default_state": "ongoing"},
            {"name": "Person", "key": "person", "states": [
                {"key": "contacted", "name": "Contacted", "manual": true, "emit_event": {"kind": "EVENT", "id": "$event"}},
                {"key": "waiting", "name": "Waiting"}], "default_state": "waiting"}]}""")))["tool_instance_id"] as String
        begin(mapOf("tool_instance_id" to path, "name" to "Autumn"))
        val person = (ok("path.write_plan", mapOf("tool_instance_id" to path, "stages" to listOf(mapOf("key" to "p", "kind" to "person", "name" to "Someone"))))["ids"] as Map<*, *>)["p"] as String
        val database = app.treelune.core.database.AppDatabase.getDatabase(context)
        suspend fun runs() = database.taskDao().getRuns(task, 100).size

        ok("path.note", mapOf("tool_instance_id" to path, "stage" to person, "state" to "contacted"))
        assertEquals(1, runs())

        // The state untold again, several judges passing at once, each from its own dispatcher as the
        // screen's and the scheduler's are (one dispatcher runs its calls in turn): one of them tells it
        repeat(5) { round ->
            val row = database.toolDataDao().getById(person)!!
            database.toolDataDao().update(row.copy(state = JSONObject(row.state!!).put(PathStages.TOLD, "waiting").toString()))
            kotlinx.coroutines.coroutineScope {
                repeat(6) { launch(kotlinx.coroutines.Dispatchers.IO) { assertTrue(Coordinator(context).processScheduledTask("path.judge", mapOf("tool_instance_id" to path)).isSuccess) } }
            }
            assertEquals("round $round", round + 2, runs())
        }
    }
}

package app.treelune.tools.statistics

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.Origin
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.scheduling.SchedulersHeld
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * What docs/TOOLS.md, « Statistics » promises, through the dispatcher as a screen and the AI call
 * it: what a day without a value is worth, the lines a question is put over, an answer kept,
 * frozen and protected, an experiment from its first draw to its verdict, its following draws told
 * to nobody.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatisticsServiceTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()

    private suspend fun act(operation: String, params: Map<String, Any?>) = Coordinator(context).processUserAction(operation, params)
    private suspend fun ok(operation: String, params: Map<String, Any?>): Map<String, Any?> = act(operation, params).let { assertTrue("$operation: ${it.error}", it.isSuccess); it.data.orEmpty() }
    private suspend fun refused(operation: String, params: Map<String, Any?>): String = act(operation, params).let { assertFalse("$operation passed: $params", it.isSuccess); it.error!! }

    /** [time] of the app's day [days] before today. */
    private fun at(days: Int, time: String = "12:00") = TimeResolver.at(now).instant(TimePoint.DayTime(-days, LocalTime.parse(time)))

    private fun field(name: String, type: String, config: Map<String, Any?>? = null) = mapOf("display_name" to name, "type" to type) + (config?.let { mapOf("config" to it) } ?: emptyMap())
    private fun leading(tool: String) = mapOf("target" to mapOf("kinds" to listOf("ENTRY"), "tool_instances" to listOf(mapOf("kind" to "TOOL_INSTANCE", "id" to tool))))

    private lateinit var zone: String
    private suspend fun zone() { zone = ok("zones.create", mapOf("name" to "Body ${System.nanoTime()}"))["zone_id"] as String }

    private suspend fun tracking(name: String, fields: List<Map<String, Any?>> = emptyList()) = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking", "config" to mapOf(
        "name" to name, "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to emptyList<String>(), "extra_fields" to fields)))["tool_instance_id"] as String

    private suspend fun note(tool: String, at: Long, value: Int, extra: Map<String, Any?> = emptyMap()) =
        ok("tool_data.create", mapOf("tool_instance_id" to tool, "name" to "x", "timestamp" to at, "data" to mapOf("value" to value), "extra" to extra))["id"] as String

    private fun reads(tool: String, field: String?, reduction: String) = mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool)), "reduction" to reduction) + (field?.let { mapOf("field" to it) } ?: emptyMap()))
    private fun data(name: String, term: Map<String, Any?>, empty: String = "unknown", more: Map<String, Any?> = emptyMap()) = mapOf("name" to name, "term" to term, "when_empty" to empty) + more

    private fun config(vararg followed: Map<String, Any?>) = mapOf("name" to "What goes with what", "notify" to false, "followed" to followed.toList(),
        "period" to mapOf("start" to mapOf("relative" to mapOf("unit" to "DAY", "offset" to -60, "edge" to "START"))))
    private suspend fun statistics(vararg followed: Map<String, Any?>) = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "statistics", "config" to config(*followed)))["tool_instance_id"] as String

    private suspend fun ask(tool: String, vararg question: Pair<String, Any?>) = ok("statistics.ask", mapOf("tool_instance_id" to tool, "drawn" to true) + question)
    private val byDay = "lines" to mapOf("unit" to "day")
    private fun maps(value: Any?) = (value as List<*>).map { it as Map<*, *> }

    /** Forty days: sport every other pair of days, the mood 2 higher with it, the coffees noted when drunk. */
    private suspend fun days(): Triple<String, String, String> {
        zone()
        val mood = tracking("Mood")
        val sport = tracking("Sport")
        val coffee = tracking("Coffee")
        (1..40).forEach { day ->
            val active = (day * 7 + day / 3) % 5 < 2
            note(mood, at(day), (if (active) 7 else 5) + day % 2)
            if (active) note(sport, at(day, "09:00"), 30)
            if (day % 4 == 0) note(coffee, at(day, "10:00"), 1)
        }
        return Triple(mood, sport, coffee)
    }

    @Test
    fun `a day without a value is worth what its data says, from its first entry on`() = runBlocking<Unit> {
        val (mood, sport, _) = days()
        val tool = statistics(data("Mood", reads(mood, "data.value", "AVERAGE")), data("Sport", reads(sport, null, "COUNT"), "zero"), data("Sport noted", reads(sport, null, "COUNT")),
            data("Usual", reads(sport, "data.value", "SUM"), "value", mapOf("normal_value" to 10)))
        val read = maps(ok("statistics.overview", mapOf("tool_instance_id" to tool))["followed"])
        assertEquals(listOf("d_mood", "d_sport", "d_sport_noted", "d_usual"), read.map { it["key"] })
        val first = (1..40).filter { (it * 7 + it / 3) % 5 < 2 }.max()
        assertEquals("a mood forgotten does not count", 40, (read[0]["lines"] as Number).toInt())
        assertEquals("zero from the first sport on, never before it", first, (read[1]["lines"] as Number).toInt())
        assertEquals((1..40).count { (it * 7 + it / 3) % 5 < 2 }, (read[2]["lines"] as Number).toInt())

        // Cut at one sport, two groups and a clear gap
        val link = ask(tool, "type" to "link", "varies" to "d_sport", "threshold" to 1, "measured" to "d_mood", byDay)
        assertEquals(2, maps(link["groups"]).size)
        assertEquals(true, link["clear"])
        assertTrue(link["title"].toString(), "Mood" in link["title"].toString() && "Sport" in link["title"].toString())
        assertNotNull((link["drawing"] as Map<*, *>)["columns"])
        // Facing the calendar, shown without a word
        val calendar = ask(tool, "type" to "link", "varies" to "weekday", "measured" to "d_mood", byDay)
        assertEquals(7, maps(calendar["groups"]).size)
        assertNull(calendar["clear"] ?: calendar["word"] ?: calendar["gap"])
        assertNotNull(ask(tool, "type" to "link", "varies" to "date", "measured" to "d_mood", byDay)["slope"])
        val equal = ask(tool, "type" to "link", "varies" to "d_sport", "measured" to "d_mood", "context" to "weekday", "lag" to 1, byDay)
        assertNotNull(equal["at_equal"])
        val since = ask(tool, "type" to "link", "varies" to "since", "since_date" to TimeResolver.at(at(20)).today().toString(), "measured" to "d_mood", byDay)
        assertEquals("before_after", since["proof"])

        // What goes with it, the strongest first; its link opened keeps the stricter word
        val around = ask(tool, "type" to "around", "measured" to "d_mood", byDay)
        val links = maps(around["links"])
        assertEquals(6, (around["links_tried"] as Number).toInt())
        assertEquals(links.map { (it["strength"] as Number).toDouble() }.sortedDescending(), links.map { (it["strength"] as Number).toDouble() })
        val opened = ask(tool, "type" to "link", "varies" to links[0]["varies"], "lag" to links[0]["lag"], "measured" to "d_mood", "found_among" to around["found_among"], byDay)
        assertEquals(links[0]["chance_share"], opened["chance_share"])
        assertEquals(6, (opened["found_among_links"] as Number).toInt())

        // Its table, read as entries
        val rows = ok("readings.read", mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool), "view" to "days", "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc")),
            "period" to mapOf("start" to at(10))), "field" to "data.d_sport", "reduction" to "SUM", "reference" to now))
        assertEquals((1..10).count { (it * 7 + it / 3) % 5 < 2 }.toDouble(), (rows["value"] as Number).toDouble(), 0.0)
    }

    @Test
    fun `lines are moments, entries, and the entries they designate`() = runBlocking<Unit> {
        zone()
        val shoes = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "structured", "config" to mapOf("name" to "Shoes", "extra_fields" to listOf(field("Weight", "NUMERIC", mapOf("decimals" to 0))))))["tool_instance_id"] as String
        val pairs = listOf(200, 300).map { w -> ok("tool_data.create", mapOf("tool_instance_id" to shoes, "name" to "Pair $w", "data" to emptyMap<String, Any>(), "extra" to mapOf("weight" to w)))["id"] as String }
        val runs = tracking("Runs", listOf(field("Shoes", "REFERENCE", leading(shoes)), field("Pain", "BOOLEAN")))
        val coffee = tracking("Coffee")
        (1..30).forEach { day ->
            note(runs, at(day, "15:00"), 10 + day % 2, mapOf("shoes" to mapOf("kind" to "ENTRY", "id" to pairs[day % 2]), "pain" to (day % 2 == 0)))
            if (day % 3 == 0) note(coffee, at(day, "14:00"), 1)
            if (day % 3 == 1) note(coffee, at(day, "09:00"), 1)
        }
        val tool = statistics(data("Distance", reads(runs, "data.value", "SUM")), data("Pain", reads(runs, "extra.pain", "FIRST")), data("Weight", reads(shoes, "extra.weight", "FIRST")), data("Coffees", reads(coffee, null, "COUNT"), "zero"))

        val entry = ask(tool, "type" to "link", "varies" to "d_pain", "measured" to "d_distance", "lines" to mapOf("unit" to "entry", "of" to "d_distance"))
        assertEquals(30, (entry["lines"] as Number).toInt())
        // The shoes' own field, through the runs' Reference field
        assertEquals(listOf(15, 15), maps(ask(tool, "type" to "link", "varies" to "d_weight", "threshold" to 250, "measured" to "d_distance", "lines" to mapOf("unit" to "entry", "of" to "d_distance"))["groups"]).map { (it["lines"] as Number).toInt() })
        // One line a pair, whatever the runs that designate it
        val designated = ask(tool, "type" to "summary", "measured" to "d_distance", "lines" to mapOf("unit" to "designated", "of" to "d_distance", "reference" to "extra.shoes"))
        assertEquals(2, (designated["lines"] as Number).toInt())
        assertTrue(designated["largest"].toString(), "165" in designated["largest"].toString())

        // A run and the coffees of the four hours before it
        fun hours(offset: Int) = mapOf("relative" to mapOf("unit" to "HOUR", "offset" to offset, "edge" to "SAME"))
        val window = ask(tool, "type" to "link", "varies" to "d_coffees", "threshold" to 1, "measured" to "d_distance", "lines" to mapOf("unit" to "window", "of" to "d_distance", "from" to hours(-4), "until" to hours(0)))
        val with = maps(window["groups"]).first()
        assertEquals("the coffees of the morning are too early", 10, (with["lines"] as Number).toInt())

        // Offered by the tools' own names
        val offered = maps(ok("statistics.overview", mapOf("tool_instance_id" to tool))["lines_offered"]).map { it["unit"] to it["label"] }
        assertTrue("$offered", ("entry" to "Runs") in offered && ("designated" to "Shoes") in offered)
    }

    @Test
    fun `a question is kept, frozen, and holds its data`() = runBlocking<Unit> {
        val (mood, sport, _) = days()
        val tool = statistics(data("Mood", reads(mood, "data.value", "AVERAGE")), data("Sport", reads(sport, null, "COUNT"), "zero"))
        val question = mapOf("type" to "link", "varies" to "d_sport", "measured" to "d_mood", "lines" to mapOf("unit" to "day"))
        val id = ok("tool_data.create", mapOf("tool_instance_id" to tool, "data" to question))["id"] as String
        val on = mapOf("tool_instance_id" to tool, "id" to id)
        val before = ok("statistics.answer", on)
        ok("statistics.freeze", on)
        note(mood, at(1, "18:00"), 100)
        assertEquals(before["slope"], ok("statistics.answer", on)["slope"])
        refused("tool_data.update", mapOf("id" to id, "data" to mapOf("lag" to 1)))
        ok("tool_data.update", mapOf("id" to id, "data" to mapOf("on_tile" to true)))
        ok("statistics.unfreeze", on)
        assertTrue(before["slope"] != ok("statistics.answer", on)["slope"])

        suspend fun no(vararg changes: Pair<String, Any?>) = refused("tool_data.create", mapOf("tool_instance_id" to tool, "data" to (question + changes).filterValues { it != null }))
        no("varies" to "d_unknown")
        no("varies" to "d_mood")
        no("varies" to "weekday", "lag" to 1)
        no("varies" to "since")
        no("measured" to "weekday")
        no("context" to "d_sport")
        no("lines" to mapOf("unit" to "window", "of" to "d_mood", "from" to mapOf("relative" to "NOW"), "until" to mapOf("relative" to "NOW")))
        refused("tool_data.create", mapOf("tool_instance_id" to tool, "data" to question, "state" to mapOf("status" to "done")))
        // A data a question names does not leave the config
        assertTrue("d_sport" in refused("tools.update", mapOf("tool_instance_id" to tool, "config" to config(data("Mood", reads(mood, "data.value", "AVERAGE")) + ("key" to "d_mood")))))
        refused("tools.create", mapOf("zone_id" to zone, "tooltype" to "statistics", "config" to config(data("When", reads(mood, "timestamp", "MAX")))))
    }

    /** The tick of the app at [time], as the scheduler runs it. */
    private suspend fun tick(tool: String, time: Long) {
        val config = JSONObject(AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(tool)!!.config_json)
        withContext(Origin(app.treelune.core.coordinator.Source.SCHEDULER)) { Experiments(context, tool, config).settle(time) }
    }

    /** The schedulers held off: the tick each tool's creation starts in the background would act in the middle of it. */
    @Test
    fun `an experiment draws a side a day, says nothing of its result, then gives its verdict once`() = runBlocking<Unit> { SchedulersHeld.during {
        zone()
        val mood = tracking("Mood")
        val sport = tracking("Sport")
        val tool = statistics(data("Mood", reads(mood, "data.value", "AVERAGE")), data("Sport", reads(sport, null, "COUNT"), "zero"))
        // Sport noted before the experiment: a day drawn « rest » is then worth zero, whatever the first draws are
        note(sport, at(30), 1)
        fun follows(op: String) = mapOf("left" to mapOf("field" to "d_sport"), "op" to op, "right" to mapOf("constant" to 0))
        val experiment = mapOf("type" to "experiment", "label_a" to "sport", "label_b" to "rest", "followed_a" to follows(">"), "followed_b" to follows("="), "measured" to "d_mood", "draw_by" to "day", "draws" to 10, "time" to "08:00")
        refused("tool_data.create", mapOf("tool_instance_id" to tool, "data" to experiment + ("draws" to 4)))
        val id = ok("tool_data.create", mapOf("tool_instance_id" to tool, "data" to experiment))["id"] as String
        // Created twenty days ago: its past is what the test lives through
        val dao = AppDatabase.getDatabase(context).toolDataDao()
        dao.update(dao.getById(id)!!.copy(createdAt = at(20)))
        val on = mapOf("tool_instance_id" to tool, "id" to id)
        assertEquals("waiting", ok("statistics.answer", on)["status"])

        tick(tool, at(19, "07:00"))
        assertNull("before its hour", dao.getById(id)!!.state)
        (19 downTo 10).forEach { day ->
            tick(tool, at(day, "09:00"))
            tick(tool, at(day, "10:00"))
            val state = JSONObject(dao.getById(id)!!.state!!)
            assertEquals("one a day", 20 - day, state.getJSONArray("draws").length())
            val drawn = state.getJSONArray("draws").getJSONObject(19 - day).getString("side") == "a"
            if (drawn) note(sport, at(day, "11:00"), 1)
            note(mood, at(day, "20:00"), if (drawn) 8 + day % 2 else 3 + day % 2)
        }
        val going = ok("statistics.answer", on)
        assertEquals(listOf("going: $going", null, null), listOf("going: $going", going["gap"], going["groups"]))
        assertEquals(10, ((going["followed"] as Map<*, *>)["count"] as Number).toInt())
        refused("tool_data.update", mapOf("id" to id, "data" to mapOf("draws" to 20)))

        tick(tool, at(10, "23:00"))
        assertEquals("its last day is not over", "running", ok("statistics.answer", on)["status"])
        tick(tool, at(9, "09:00"))
        val done = ok("statistics.answer", on)
        assertEquals("done", done["status"])
        assertEquals(listOf(5, 5), maps(done["groups"]).map { (it["lines"] as Number).toInt() })
        assertEquals(true, done["clear"])
        // Once: what is noted afterwards changes nothing
        note(mood, at(19, "21:00"), 1000)
        tick(tool, at(1))
        assertEquals(done["gap"], ok("statistics.answer", on)["gap"])
        refused("statistics.abandon", on)

        val draws = ok("readings.read", mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool), "view" to "draws", "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc")),
            "filters" to listOf(mapOf("left" to mapOf("field" to "data.label"), "op" to "contains", "right" to mapOf("constant" to "sport")))), "reduction" to "COUNT", "reference" to now))
        assertEquals(5, (draws["value"] as Number).toInt())
    } }

    @Test
    fun `an occasion is drawn when asked, elements all at once`() = runBlocking<Unit> {
        zone()
        val energy = tracking("Energy")
        val words = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "structured", "config" to mapOf("name" to "Words", "extra_fields" to listOf(field("Score", "NUMERIC", mapOf("decimals" to 0))))))["tool_instance_id"] as String
        val tool = statistics(data("Energy", reads(energy, "data.value", "AVERAGE")), data("Score", reads(words, "extra.score", "FIRST")))
        refused("statistics.draw", mapOf("tool_instance_id" to tool))
        val occasion = mapOf("type" to "experiment", "label_a" to "coffee", "label_b" to "decaf", "measured" to "d_energy", "draw_by" to "occasion", "draws" to 8,
            "from" to mapOf("relative" to "NOW"), "until" to mapOf("relative" to mapOf("unit" to "HOUR", "offset" to 4, "edge" to "SAME")))
        val id = ok("tool_data.create", mapOf("tool_instance_id" to tool, "data" to occasion))["id"] as String
        tick(tool, now)
        assertEquals("nothing without being asked", "waiting", ok("statistics.answer", mapOf("tool_instance_id" to tool, "id" to id))["status"])
        val sides = (1..8).map { ok("statistics.draw", mapOf("tool_instance_id" to tool)).also { d -> assertEquals(it, (d["number"] as Number).toInt()) }["label"] }
        assertEquals(mapOf("coffee" to 4, "decaf" to 4), sides.groupingBy { it }.eachCount())
        refused("statistics.draw", mapOf("tool_instance_id" to tool))
        ok("statistics.abandon", mapOf("tool_instance_id" to tool, "id" to id))
        assertEquals("abandoned", ok("statistics.answer", mapOf("tool_instance_id" to tool, "id" to id))["status"])

        val element = mapOf("type" to "experiment", "label_a" to "image", "label_b" to "text", "measured" to "d_score", "draw_by" to "element", "lines" to mapOf("unit" to "entry", "of" to "d_score"),
            "ends_on" to TimeResolver.at(now).today().plusDays(10).toString())
        refused("tool_data.create", mapOf("tool_instance_id" to tool, "data" to element))
        (1..9).forEach { ok("tool_data.create", mapOf("tool_instance_id" to words, "name" to "word $it", "data" to emptyMap<String, Any>(), "extra" to mapOf("score" to it))) }
        val all = ok("tool_data.create", mapOf("tool_instance_id" to tool, "data" to element))["id"] as String
        tick(tool, now)
        val elements = maps(ok("statistics.answer", mapOf("tool_instance_id" to tool, "id" to all))["elements"])
        assertEquals((1..9).map { "word $it" }.toSet(), elements.map { it["name"] }.toSet())
        assertTrue(elements.count { it["label"] == "image" } in 4..5)
    }
}

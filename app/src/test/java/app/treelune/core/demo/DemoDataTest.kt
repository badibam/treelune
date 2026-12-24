package app.treelune.core.demo

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.treelune.core.selection.TimeResolver
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Covers the demo's entries, generated at fixed moments: the same demo from
 * the same moment, nothing dated after the install but due dates and the trip, every
 * text given in both languages and every text used, every reference landing on a card, the rush
 * week showing across the zones, and what the free models' bench reads (docs/AI.md, « Free models and the bench »).
 */
class DemoDataTest {

    private val zone = ZoneId.of("Europe/Paris")
    private fun asset(name: String) = JSONObject(File("src/main/assets/demo/$name").readText(Charsets.UTF_8))
    private val hand = asset("entries.json")

    /** A Wednesday afternoon, a Monday at dawn and a Sunday night: the week's edges. */
    private val moments = listOf("2026-10-01T15:30", "2026-10-05T06:10", "2026-10-04T23:50")
        .map { ZonedDateTime.of(java.time.LocalDateTime.parse(it), zone).toInstant().toEpochMilli() }

    private fun data(now: Long, weekStart: String = "monday") = DemoData(TimeResolver(now, zone, 4, weekStart), hand)
    private fun at(moment: String) = ZonedDateTime.of(java.time.LocalDateTime.parse(moment), zone).toInstant().toEpochMilli()
    private fun all(now: Long) = data(now).entries().values.flatten()

    @Test
    fun `the same moment gives the same demo`() {
        val now = moments[0]
        assertEquals(data(now).entries().mapValues { (_, e) -> e.map { it.toString() } },
            data(now).entries().mapValues { (_, e) -> e.map { it.toString() } })
    }

    @Test
    fun `nothing is dated after the install but the trip, no stopwatch running`() {
        for (now in moments) {
            data(now).entries().filterKeys { it != "demo-italian-agenda" }.values.flatten()
                .forEach { e -> if (e.has("timestamp")) assertTrue(e.toString(), e.getLong("timestamp") <= now) }
            assertTrue(all(now).none { it.optJSONObject("state")?.has("running") == true })
        }
    }

    @Test
    fun `whatever the day of the install, 18 km and 43 hours over its last 7 days, and no week but the rush one past 45 hours`() {
        for (weekStart in listOf("monday", "sunday")) for (offset in 0L..6L) for (hour in listOf("05:00", "15:30")) {
            val now = at("2026-10-05T$hour") + offset * 24 * 3_600_000
            val time = TimeResolver(now, zone, 4, weekStart)
            val entries = data(now, weekStart).entries()
            fun sum(tool: String, from: Long, to: Long) = entries.getValue(tool).filter { it.getLong("timestamp") in from until to }.sumOf { it.getJSONObject("data").getLong("value") }
            val today = time.dateOf(now)
            val last7 = time.startOf(today.minusDays(6))
            val said = "$weekStart, $today $hour"
            assertEquals(said, 18L, sum("demo-course-runs", last7, now + 1))
            assertEquals(said, 43 * 3_600_000L, sum("demo-work-hours", last7, now + 1))
            val week = time.dateOf(time.instant(app.treelune.core.selection.TimePoint.Relative(app.treelune.core.selection.PeriodType.WEEK, 0, app.treelune.core.selection.Edge.START)))
            fun ofWeek(tool: String, back: Int) = sum(tool, time.startOf(week.minusWeeks(back.toLong())), time.startOf(week.minusWeeks(back - 1L)))
            for (back in 0..11) {
                val hours = ofWeek("demo-work-hours", back) / 3_600_000.0
                assertEquals("$said, $back weeks back: $hours h", back == DemoData.RUSH, hours > 45)
            }
            // The plan's weeks behind: each run whole but the rush week's and the one Camille was ill
            for (back in 1..DemoData.PLAN_BEHIND) {
                val km = ofWeek("demo-course-runs", back)
                val planned = DemoData.PLAN[DemoData.PLAN_BEHIND - back]
                assertEquals("$said, $back weeks back: $km of $planned km", back != DemoData.RUSH && back != DemoData.ILL, km >= planned)
            }
        }
    }

    @Test
    fun `every id is prefixed and unique`() {
        val ids = all(moments[0]).map { it.getString("id") }
        assertTrue(ids.all { it.startsWith(DemoContent.PREFIX) })
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `every text is given in both languages, and every text is used`() {
        val used = mutableSetOf<String>()
        fun collect(value: Any?) {
            when (value) {
                is JSONObject -> { value.optString("@").takeIf { it.isNotEmpty() }?.let(used::add); value.keys().forEach { collect(it.takeUnless { key -> key == "@" }); collect(value.get(it)) } }
                is JSONArray -> (0 until value.length()).forEach { collect(value.get(it)) }
                is String -> if (value.startsWith("@")) used.add(value.substring(1))
            }
        }
        collect(asset("structure.json"))
        collect(hand)
        moments.forEach { now -> all(now).forEach(::collect) }
        for (language in listOf("texts-en.json", "texts-fr.json")) {
            val texts = asset(language)
            assertEquals(language, emptySet<String>(), used - texts.keys().asSequence().toSet())
            assertEquals(language, emptySet<String>(), texts.keys().asSequence().toSet() - used)
            // Every entry resolves whole, values put in
            all(moments[0]).forEach { DemoContent.resolve(it, texts) }
        }
    }

    @Test
    fun `every reference lands on a card of the demo`() {
        val entries = data(moments[0]).entries()
        val cards = (entries.getValue("demo-kitchen-foods") + entries.getValue("demo-balcony-plants")).map { it.getString("id") }.toSet()
        entries.values.flatten().mapNotNull { it.optJSONObject("extra") }.forEach { extra ->
            extra.keys().forEach { key -> extra.optJSONObject(key)?.takeIf { it.optString("kind") == "ENTRY" }?.let { assertTrue(it.getString("id") in cards) } }
        }
    }

    @Test
    fun `the rush week shows, one short run, the town hall's hours`() {
        val now = moments[0]
        val d = data(now)
        val entries = d.entries()
        val rushStart = d.at(d.day(DemoData.RUSH, 1), 0, 0)
        val rushEnd = d.at(d.day(DemoData.RUSH - 1, 1), 0, 0)
        fun inRush(e: JSONObject) = e.optLong("timestamp") in rushStart until rushEnd
        assertEquals(1, entries.getValue("demo-course-runs").count(::inRush))
        assertTrue(entries.getValue("demo-work-hours").filter(::inRush).all { it.getString("name") == "Mairie de Villeurbanne" })
    }

    @Test
    fun `the trip leads to the race, on the plan's last day, some five weeks away`() {
        for (now in moments) {
            val entries = data(now).entries()
            val trip = entries.getValue("demo-italian-agenda").map { it.getLong("timestamp") }
            assertTrue(trip.all { it > now })
            val days = (entries.getValue("demo-italian-agenda").single { it.getString("id") == "demo-e-trip-race" }.getLong("timestamp") - now) / 86_400_000.0
            assertTrue("$days days", days in 34.0..42.0)
        }
    }

    @Test
    fun `one evening waits to be filled, yesterday's, and an experiment's evening is lived as it was drawn`() {
        for (now in moments) {
            val time = TimeResolver(now, zone, 4, "monday")
            val entries = data(now).entries()
            val waiting = entries.getValue("demo-me-evening").single { it.getJSONObject("state").getString("status") == "to_fill" }
            assertEquals(time.dateOf(now).minusDays(1), time.dateOf(waiting.getLong("timestamp")))
            val draws = entries.getValue("demo-me-links").single { it.getString("id") == "demo-e-link-try" }.getJSONObject("state").getJSONArray("draws")
            val screens = entries.getValue("demo-me-nights").associate { time.dateOf(it.getLong("timestamp")) to it.getJSONObject("extra").getString("screen") }
            (0 until draws.length()).map { draws.getJSONObject(it) }.forEach { draw ->
                screens[time.dateOf(draw.getLong("at"))]?.let { assertEquals(draw.toString(), draw.getString("side") == "a", it < "22:00") }
            }
        }
    }

    @Test
    fun `afloat, a task late and already told, milk unchecked`() {
        val now = moments[0]
        val entries = data(now).entries()
        val late = entries.getValue("demo-work-tasks").single { it.getString("id") == "demo-task-chase_rameau" }
        assertTrue(late.getJSONObject("data").getLong("due_at") < now)
        assertEquals(late.getJSONObject("data").getLong("due_at"), late.getJSONObject("state").getLong("due_notified"))
        assertTrue(!entries.getValue("demo-kitchen-shopping").single { it.getString("id") == "demo-shop-milk" }.getJSONObject("state").has("checked_at"))
    }

    @Test
    fun `a session keeps its steps, their counts following them`() {
        val sessions = data(moments[0]).entries().getValue("demo-course-intervals")
        assertTrue(sessions.isNotEmpty())
        sessions.forEach { session ->
            val data = session.getJSONObject("data")
            val steps = data.getJSONArray("steps").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("status") } }
            assertEquals(17, steps.size)
            assertEquals(data.getInt("steps_done"), steps.count { it == "done" })
            assertEquals(data.getInt("steps_skipped"), steps.count { it == "skipped" })
            assertEquals(data.getInt("steps_not_done"), steps.count { it == "not_done" })
        }
    }

    @Test
    fun `the deck's reviews end before the app's today, which past midnight is still yesterday`() {
        for (moment in listOf("2026-10-20T00:30", "2026-10-20T15:30")) {
            val now = at(moment)
            val time = TimeResolver(now, zone, 4, "monday")
            val reviews = data(now).entries().getValue("demo-italian-deck")
            assertTrue(reviews.isNotEmpty())
            reviews.map { it.getJSONObject("state").getJSONArray("reviews") }.flatMap { r -> (0 until r.length()).map { r.getJSONObject(it) } }
                .forEach { assertTrue("$moment: $it", it.getLong("at") < time.startOf(time.dateOf(now))) }
        }
    }

    @Test
    fun `with weeks starting on Sunday, nothing but due dates and the trip is dated ahead`() {
        // A Sunday afternoon, the week's first day; a Monday just past midnight, still Sunday for the app
        for (now in listOf(at("2026-10-04T15:30"), at("2026-10-05T00:30"))) {
            data(now, weekStart = "sunday").entries().filterKeys { it != "demo-italian-agenda" }.values.flatten()
                .forEach { e -> if (e.has("timestamp")) assertTrue(e.toString(), e.getLong("timestamp") <= now) }
        }
    }

    @Test
    fun `the foods the bench names exist`() {
        val foods = data(moments[0]).entries().getValue("demo-kitchen-foods").map { it.getString("id") }
        assertTrue("demo-food-rice" in foods && "demo-food-chicken" in foods)
        assertEquals("Riz", asset("texts-fr.json").getString("food_rice"))
        assertEquals("Poulet", asset("texts-fr.json").getString("food_chicken"))
    }
}

package app.treelune.core.demo

import app.treelune.core.selection.Edge
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.selection.PeriodType
import app.treelune.tools.study.StudyDeck
import app.treelune.tools.study.StudyDue
import app.treelune.tools.study.StudyJournal
import app.treelune.tools.study.StudySession
import app.treelune.tools.study.Fsrs
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The demo's entries, afloat at the reference of [time]: twelve weeks of Camille's life up to
 * this moment, in the app's calendar (its time zone, the hour its days start at, the first day of
 * its weeks). Pure, and the same at every install but for the dates, which slide with the
 * reference: the numbers come from one seed.
 *
 * The days and weeks are the app's: today is the day of the app now is in, and the weeks are
 * counted back from the current one: week 0 is this one, the rush week is [RUSH] weeks back. Nothing is dated after [now] but what is to come by nature
 * (a due date, a week of the plan to come).
 *
 * Texts stay keys (`"@key"`, or `{"@": key, "args": […]}` for a text with values), which the
 * service resolves in the phone's language as it does the structure's.
 *
 * @param hand The entries written by hand (`assets/demo/entries.json`), by tool, each placed in
 *        time as `[weeks back, ISO weekday, "HH:MM"]`, the weekday within that week of the app
 */
class DemoData(private val time: TimeResolver, private val hand: JSONObject) {

    companion object {
        /** How many weeks back the rush week is, the plan's second: Studio, Running and Italian all show it. */
        const val RUSH = 5
        /** The weeks of history, the current one included. */
        const val WEEKS = 12
        /**
         * The plan's twelve weeks, the kilometres of each: this one is its seventh, the race at the
         * end of its last (docs/design/demo.md).
         */
        val PLAN = listOf(14, 17, 20, 22, 20, 23, 25, 28, 30, 33, 24, 26)
        /** How many of the plan's weeks are behind. */
        const val PLAN_BEHIND = 6
        /** The plan's week Camille was ill, counted back from this one. */
        const val ILL = 3
        /** The app's days the readouts add up: today and the six before. */
        private const val WINDOW = 7
        /** What Camille has worked over those days at the install, in minutes: 43 hours, 2 below the limit. */
        const val WORKED = 43 * 60
        private const val SEED = 2026L
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE

        val CLIENTS = listOf("Studio Brume", "Librairie Le Rameau", "Mairie de Villeurbanne")
    }

    private val random = java.util.Random(SEED)
    private val sessionRandom = java.util.Random(SEED + 1)
    /** The forecasts' own draws, so that adding them moved none of the other numbers. */
    private val weatherRandom = java.util.Random(SEED + 2)
    private val now = time.reference
    private val zone = time.zone
    private val today: LocalDate = time.dateOf(now)
    private val weekStart: LocalDate = time.dateOf(time.instant(TimePoint.Relative(PeriodType.WEEK, 0, Edge.START)))

    // ------------------------------------------------------------------ time

    /** The day [weekday] (1 = Monday) of the week [weeksBack] weeks before the current one. */
    fun day(weeksBack: Int, weekday: Int): LocalDate = weekFirst(weeksBack).with(TemporalAdjusters.nextOrSame(DayOfWeek.of(weekday)))

    /** The first day of the week [weeksBack] weeks before the current one. */
    private fun weekFirst(weeksBack: Int): LocalDate = weekStart.minusWeeks(weeksBack.toLong())

    fun at(date: LocalDate, hour: Int, minute: Int): Long = date.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private fun at(date: LocalDate, time: String): Long = time.split(":").let { at(date, it[0].toInt(), it[1].toInt()) }

    /** A place `[weeks back, weekday, "HH:MM"]` as an instant. */
    fun place(place: JSONArray): Long = at(day(place.getInt(0), place.getInt(1)), place.getString(2))

    /** Every day of the history up to today, oldest first. */
    private val days: List<LocalDate> = generateSequence(weekFirst(WEEKS - 1)) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()

    private fun weeksBack(date: LocalDate): Int = Math.floorDiv(weekStart.toEpochDay() - date.toEpochDay() + 6, 7).toInt()
    private fun isRush(date: LocalDate) = weeksBack(date) == RUSH
    private fun past(instant: Long) = instant <= now

    // ------------------------------------------------------------------ randomness

    private fun between(from: Double, to: Double) = from + random.nextDouble() * (to - from)
    private fun between(from: Int, to: Int) = from + random.nextInt(to - from + 1)
    private fun chance(p: Double) = random.nextDouble() < p
    private fun round1(value: Double) = (value * 10).roundToInt() / 10.0

    // ------------------------------------------------------------------ entries

    private fun text(key: String) = "@$key"
    /** A text with its values put in; a value that is a text itself is resolved in the same language. */
    private fun text(key: String, vararg args: Any) = JSONObject().put("@", key).put("args", JSONArray(args.map { if (it is JSONObject) it else it.toString() }))

    private fun entry(id: String, name: Any? = null, timestamp: Long? = null, data: JSONObject? = null, extra: JSONObject? = null, state: JSONObject? = null) =
        JSONObject().apply {
            put("id", id)
            name?.let { put("name", it) }
            timestamp?.let { put("timestamp", it) }
            put("data", data ?: JSONObject())
            extra?.let { put("extra", it) }
            state?.let { put("state", it) }
        }

    private fun json(vararg pairs: Pair<String, Any?>) = JSONObject().apply { pairs.forEach { (k, v) -> if (v != null) put(k, v) } }

    private fun ref(id: String) = json("kind" to "ENTRY", "id" to id)

    /** The entries of each tool, in the order the tools take them: a card before the entries pointing to it. */
    fun entries(): Map<String, List<JSONObject>> = linkedMapOf<String, List<JSONObject>>().apply {
        put("demo-kitchen-foods", cards("demo-kitchen-foods"))
        put("demo-balcony-plants", cards("demo-balcony-plants"))
        put("demo-balcony-state", plantStates())
        putAll(running())
        put("demo-course-pace", pace())
        put("demo-course-plan", plan())
        put("demo-kitchen-meals", meals())
        put("demo-work-hours", hours())
        put("demo-balcony-harvests", harvests())
        put("demo-balcony-weather", weather())
        put("demo-italian-lexicon", cards("demo-italian-lexicon"))
        put("demo-italian-deck", deckReviews())
        put("demo-balcony-watering", sends("demo-balcony-watering", "watering", weekdays = setOf(1, 3, 5, 7), hour = 19, weeks = 3, unreadLast = false))
        for (tool in listOf("demo-kitchen-shopping", "demo-work-tasks", "demo-italian-suitcase")) put(tool, listItems(tool))
        for (zone in listOf("course", "work", "kitchen", "balcony", "italian", "me")) put("demo-$zone-how", notes("demo-$zone-how"))
        put("demo-italian-lessons", placed("demo-italian-lessons"))
        put("demo-italian-agenda", trip())
        putAll(evenings())
        put("demo-me-links", questions())
    }

    private fun handOf(tool: String): List<JSONObject> = hand.optJSONArray(tool)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()

    private fun cards(tool: String) = handOf(tool).map { entry(it.getString("id"), it.getString("name"), extra = it.getJSONObject("extra")) }

    /**
     * What Camille last said of each plant, how many days ago: a run of the Path, its plants on the
     * two sides of the balcony. Two were said too long ago, more than the five days after which a plant fades.
     */
    private fun plantStates(): List<JSONObject> {
        val root = "demo-e-balcony"
        fun state(kind: String, position: Int, parent: String?, move: JSONObject?) =
            json("kind" to kind, "parent" to parent, "position" to position, "links" to JSONArray(), "moves" to JSONArray().apply { move?.let(::put) })
        val sides = linkedMapOf(
            "sun" to listOf(Triple("tomato", "fine", 1), Triple("basil", "fine", 2), Triple("chilli", "rest", 3), Triple("strawberry", "fine", 9)),
            "shade" to listOf(Triple("mint", "watch", 1), Triple("parsley", "fine", 12)))
        return listOf(entry(root, text("state_run"), state = state("balcony", 0, null, json("at" to at(today.minusDays(60), 10, 0), "state" to "start")))) +
            sides.keys.mapIndexed { i, side -> entry("demo-e-balcony-$side", text("state_side_$side"), state = state("side", i, root, null)) } +
            sides.flatMap { (side, plants) ->
                plants.mapIndexed { i, (plant, how, days) ->
                    entry("demo-e-balcony-$plant", text("plant_$plant"), data = json("card" to ref("demo-plant-$plant")),
                        state = state("plant", i, "demo-e-balcony-$side", json("at" to at(today.minusDays(days.toLong()), 9, 30), "state" to how)))
                }
            }
    }

    private enum class Run(val key: String, val weekday: Int) { FOOTING("footing", 2), INTERVALS("intervals", 4), LONG("long", 7) }

    /**
     * The runs of each week before this one, by how many weeks back: before the plan as they came,
     * then what the plan asks, but for the rush week's single one and the week Camille was ill.
     */
    private val pastRuns: Map<Int, List<Pair<Run, Int>>> = mapOf(
        11 to listOf(Run.FOOTING to 6, Run.INTERVALS to 5),
        10 to listOf(Run.FOOTING to 6),
        9 to listOf(Run.FOOTING to 6, Run.LONG to 7),
        8 to listOf(Run.FOOTING to 6, Run.LONG to 8),
        7 to listOf(Run.FOOTING to 6, Run.INTERVALS to 5),
        6 to listOf(Run.FOOTING to 6, Run.LONG to 8),
        RUSH to listOf(Run.FOOTING to 6),
        4 to listOf(Run.FOOTING to 6, Run.INTERVALS to 5, Run.LONG to 9),
        ILL to emptyList(),
        2 to listOf(Run.FOOTING to 6, Run.INTERVALS to 5, Run.LONG to 10),
        1 to listOf(Run.FOOTING to 6, Run.INTERVALS to 5, Run.LONG to 12)
    )

    /**
     * Every run with its day. Over the last 7 days, two, whatever the day of the install: 6 km
     * yesterday, 12 km four days ago, 18 of the 25 the plan expects. The rest of last week's stand
     * on its days before those, so that it holds what the plan asked.
     */
    private fun runDays(): List<Triple<LocalDate, Run, Int>> {
        val recent = listOf(Triple(today.minusDays(4), Run.LONG, 12), Triple(today.minusDays(1), Run.FOOTING, 6))
        val last = weekFirst(1)
        val free = (0L..6L).map { last.plusDays(it) }.filter { it < today.minusDays(WINDOW - 1L) }
        val counted = recent.filter { it.first >= last && it.first < weekStart }.map { it.second }
        val left = pastRuns.getValue(1).filter { it.first !in counted }
        val lastWeek = left.mapIndexed { i, (run, km) -> Triple(free[i * free.size / left.size], run, km) }
        val before = pastRuns.filterKeys { it > 1 }.flatMap { (back, runs) -> runs.map { (run, km) -> Triple(day(back, run.weekday), run, km) } }
        return (before + lastWeek + recent).sortedBy { it.first }
    }

    private fun running(): Map<String, List<JSONObject>> {
        val runs = mutableListOf<JSONObject>()
        val sessions = mutableListOf<JSONObject>()
        runDays().forEachIndexed { i, (date, run, km) ->
            val time = at(date, 7, 0)
            val feeling = when (run) { Run.INTERVALS -> between(2, 3); Run.LONG -> between(3, 4); Run.FOOTING -> 4 }
            runs.add(entry("demo-e-run-$i", text("runs_item_${run.key}"), time, json("value" to km, "unit" to "km"), json("feeling" to feeling)))
            if (run == Run.INTERVALS) sessions.add(intervalSession("demo-e-intervals-$i", time, weeksBack(date)))
        }
        return mapOf("demo-course-runs" to runs, "demo-course-intervals" to sessions)
    }

    /** The pace chosen: full when the plan began, paused the week Camille was ill, full again since. */
    private fun pace(): List<JSONObject> = listOf(Triple(PLAN_BEHIND, "full", 100), Triple(ILL, "pause", 0), Triple(ILL - 1, "full", 100))
        .mapIndexed { i, (back, key, share) -> entry("demo-e-pace-$i", text("pace_$key"), at(weekFirst(back), 8, 0), json("value" to share, "unit" to "%")) }

    /** The plan, a run of the Path under way since its first week: three blocks one after another, of four weeks each, a week's state left to the rules. */
    private fun plan(): List<JSONObject> {
        val root = "demo-e-plan"
        fun state(kind: String, position: Int, parent: String?, moves: JSONArray = JSONArray(), links: JSONArray = JSONArray()) =
            json("kind" to kind, "parent" to parent, "position" to position, "links" to links, "moves" to moves)
        val started = JSONArray().put(json("at" to time.startOf(weekFirst(PLAN_BEHIND)), "state" to "start"))
        val blocks = (1..PLAN.size / 4).map { block ->
            val after = JSONArray().apply { if (block > 1) put(json("from" to "demo-e-plan-block-${block - 1}", "type" to "next")) }
            entry("demo-e-plan-block-$block", text("plan_block_$block"), state = state("block", block - 1, root, links = after))
        }
        return listOf(entry(root, text("plan_run"), state = state("plan", 0, null, started))) + blocks + PLAN.mapIndexed { i, km ->
            entry("demo-e-plan-${i + 1}", if (i == PLAN.lastIndex) text("plan_race") else text("plan_week", i + 1),
                data = json("start" to weekFirst(PLAN_BEHIND - i).toString(), "km" to km, "light_km" to (km * 0.6).roundToInt()),
                state = state("week", i % 4, "demo-e-plan-block-${i / 4 + 1}"))
        }
    }

    /**
     * An Intervals session, done at [time]: its 17 steps (warm-up, 8 fast, 7
     * recoveries, cool-down), 38 min 30 of timers and the cool-down's overtime, each step kept with
     * its time. Two weeks differ: stopped at the 6th fast one, and a recovery skipped.
     */
    private fun intervalSession(id: String, time: Long, back: Int): JSONObject {
        val steps = 17
        val stopped = back == 7
        val skipped = if (back == 4) 1 else 0
        val notDone = if (stopped) 6 else 0
        // Drawn apart, so the sessions leave the other tools' numbers as they were
        fun between(from: Int, to: Int) = from + sessionRandom.nextInt(to - from + 1)
        val length = if (stopped) between(24, 27) * MINUTE else (38 * MINUTE + 30_000 + between(1, 6) * MINUTE - skipped * 90_000)
        val paused = if (sessionRandom.nextDouble() < 0.3) between(1, 3) * MINUTE else 0L
        return entry(id, timestamp = time,
            data = json("duration" to length, "paused" to paused, "steps_done" to steps - skipped - notDone, "steps_skipped" to skipped, "steps_not_done" to notDone,
                "steps" to keptSteps(length, stopped, skipped > 0)),
            state = json("status" to if (stopped) "stopped" else "done", "started_at" to time, "ended_at" to time + length + paused))
    }

    /**
     * The steps a session keeps (SequenceSteps), names as text keys: a list here, the JSON text
     * the session stores once the installer has put the texts in. Stopped, the steps from the 6th
     * fast one are not done; with [skipping], the 3rd recovery is skipped at once; the cool-down
     * takes what [length] leaves.
     */
    private fun keptSteps(length: Long, stopped: Boolean, skipping: Boolean): JSONArray {
        val kept = JSONArray()
        fun step(name: String, status: String, time: Long?, round: Int? = null) = kept.put(json("name" to "@$name", "status" to status, "time" to time,
            "rounds" to round?.let { text("intervals_rounds", "@intervals_block", it, 8) }))
        var used = 10 * MINUTE
        step("intervals_step_warmup", "done", 10 * MINUTE)
        for (round in 1..8) {
            val reached = !stopped || round < 6
            step("intervals_step_run", if (reached) "done" else "not_done", if (reached) MINUTE else null, round)
            if (reached) used += MINUTE
            if (round == 8) continue
            val skipped = skipping && round == 3
            step("intervals_step_recovery", if (!reached) "not_done" else if (skipped) "skipped" else "done",
                if (!reached) null else if (skipped) 0L else 90_000L, round)
            if (reached && !skipped) used += 90_000L
        }
        step("intervals_step_cooldown", if (stopped) "not_done" else "done", if (stopped) null else length - used)
        return kept
    }

    private val breakfasts = listOf(listOf("oats" to 60, "milk" to 200, "banana" to 120), listOf("skyr" to 150, "berries" to 100, "honey" to 15), listOf("bread" to 80, "eggs" to 100))
    private val lunches = listOf(listOf("rice" to 150, "chicken" to 120, "broccoli" to 150), listOf("brown_rice" to 150, "lentils" to 150, "carrots" to 100),
        listOf("pasta" to 180, "tomatoes" to 150, "comte" to 30), listOf("chickpeas" to 150, "spinach" to 100, "olive_oil" to 10))
    private val dinners = listOf(listOf("salmon" to 130, "sweet_potato" to 200, "zucchini" to 150), listOf("tofu" to 150, "rice" to 150, "carrots" to 100),
        listOf("eggs" to 120, "spinach" to 100, "bread" to 60), listOf("pasta" to 160, "tomatoes" to 120, "avocado" to 70))
    private val snacks = listOf(listOf("apple" to 150), listOf("almonds" to 25), listOf("yogurt" to 125, "honey" to 10), listOf("dark_chocolate" to 20), listOf("orange" to 130))

    private fun meals(): List<JSONObject> {
        val meals = mutableListOf<JSONObject>()
        var n = 0
        for (date in days) {
            val moments = listOfNotNull(
                at(date, 7, 30) to breakfasts.random(),
                at(date, 12, 30) to lunches.random(),
                if (chance(if (isRush(date)) 0.9 else 0.5)) at(date, 16, 30) to snacks.random() else null,
                at(date, 19, 45) to dinners.random()
            )
            for ((time, foods) in moments) {
                if (!past(time)) continue
                // One entry per food, named by it, its weight the value
                foods.forEachIndexed { i, (food, grams) ->
                    meals.add(entry("demo-e-meal-${n++}", text("food_$food"), time + i * MINUTE, json("value" to (grams * between(0.85, 1.15)).roundToInt(), "unit" to "g"),
                        json("food" to ref("demo-food-$food"))))
                }
            }
        }
        return meals
    }

    private fun <T> List<T>.random(): T = this[random.nextInt(size)]

    /** The client of a week: Studio Brume throughout, the bookshop on its website weeks, the town hall in the rush. */
    private fun clientsOf(back: Int): List<String> = when {
        back == RUSH -> listOf(CLIENTS[2])
        back in 7..10 || back in 0..2 -> listOf(CLIENTS[0], CLIENTS[1])
        else -> listOf(CLIENTS[0])
    }

    /**
     * The hours worked, on weekdays from 9:00. Over the last 7 days they make [WORKED], whatever
     * the day of the install, today left out: the visitor's three hours pass the limit. No other
     * week passes it but the rush week, 51 hours for the town hall.
     */
    private fun hours(): List<JSONObject> {
        fun weekday(date: LocalDate) = date.dayOfWeek.value <= 5
        val windowStart = today.minusDays(WINDOW - 1L)
        val window = generateSequence(windowStart) { it.plusDays(1) }.takeWhile { it < today }.toList()
        val weekdays = window.filter(::weekday)
        // Five weekdays make the window at a weekend; four otherwise, and a Saturday of six hours
        val recent = if (weekdays.size == 5) weekdays.associateWith { WORKED / 5 }
            else weekdays.associateWith { (WORKED - 6 * 60) / 4 } + (window.first { !weekday(it) } to 6 * 60)
        fun minutesOf(date: LocalDate): Int {
            recent[date]?.let { return it }
            if (date >= windowStart || !weekday(date)) return 0
            if (isRush(date)) return 51 * 60 / 5
            // The days before the window, in the week it begins in, leave that week under the limit
            val week = weekFirst(weeksBack(date))
            val days = (0L..6L).map { week.plusDays(it) }
            val counted = days.sumOf { recent[it] ?: 0 }
            if (counted == 0) return between(78, 94) * 5
            val each = (44 * 60 - counted) / days.count { weekday(it) && it < windowStart }
            return if (each < 60) 0 else minOf(each, 420)
        }
        val sessions = mutableListOf<JSONObject>()
        for (date in days) {
            val total = minutesOf(date)
            if (total == 0) continue
            val clients = clientsOf(weeksBack(date))
            var start = at(date, 9, 0)
            val morning = total * 2 / 5
            listOf(morning, total * 7 / 20, total - morning - total * 7 / 20).forEachIndexed { i, minutes ->
                sessions.add(entry("demo-e-hours-${sessions.size}", clients[i % clients.size], start, json("value" to minutes * MINUTE)))
                start += (minutes + if (i == 0) 60 else 15) * MINUTE
            }
        }
        return sessions
    }

    private fun harvests(): List<JSONObject> {
        val picked = mutableListOf<JSONObject>()
        var n = 0
        for (date in days) {
            val back = weeksBack(date)
            if (back > 7) continue
            val weekday = date.dayOfWeek.value
            val picks = listOfNotNull(
                if (weekday == 3 || weekday == 6) "tomato" to between(120, 220) else null,
                if (weekday == 6) "basil" to between(15, 30) else null,
                if (weekday == 7 && back >= 3) "strawberry" to between(60, 100) else null,
                if (weekday == 7 && back <= 2) "chilli" to between(20, 40) else null
            )
            for ((plant, grams) in picks) {
                val time = at(date, 18, 30)
                if (past(time)) picked.add(entry("demo-e-harvest-${n++}", text("harvests_entry_name"), time, json("value" to grams, "unit" to "g"),
                    json("plant" to ref("demo-plant-$plant"))))
            }
        }
        return picked
    }

    /**
     * The forecast of each morning at 7:00, as the Morning weather Task would have written it:
     * Lyon's highest temperature for the season of its date (about 6 °C mid-January, 29 °C
     * mid-July) give or take 4 °C, so that a summer's demo crosses 30 °C some days; rain one day
     * in three, rarer on a hot day.
     */
    private fun weather(): List<JSONObject> = days.mapIndexedNotNull { i, date ->
        val time = at(date, 7, 0)
        if (!past(time)) return@mapIndexedNotNull null
        val season = 17.5 - 11.5 * kotlin.math.cos(2 * Math.PI * (date.dayOfYear - 15) / 365.0)
        val max = round1(season + (weatherRandom.nextDouble() * 8 - 4))
        val chance = if (max > 27) 0.15 else 0.33
        val rains = weatherRandom.nextDouble() < chance
        val rain = if (rains) round1(0.2 + weatherRandom.nextDouble() * 11.8) else 0.0
        entry("demo-e-weather-$i", text("weather_entry_name"), time, json("value" to max, "unit" to "°C"), json("rain" to rain))
    }

    /** The evenings' own draws, so that they move none of the other numbers. */
    private val eveningRandom = java.util.Random(SEED + 3)

    /** How many evenings of the experiment are drawn, up to yesterday's. */
    private val drawn = listOf("a", "b", "b", "a", "b", "a")

    /** The side drawn for the evening of [date] in the experiment; null before it. */
    private fun sideOf(date: LocalDate): String? = drawn.getOrNull(drawn.size - (today.toEpochDay() - date.toEpochDay()).toInt()).takeIf { date < today }

    /**
     * The evenings, a line per day: the mood at 21:00, and the night begun that evening, dated 23:00 on it, with the time the last
     * screen went off. A screen off before 22:00 makes a better night, clearly; a run that day changes nothing. The questionnaire
     * asks each evening about the night before: filled over the last 30 days, but for yesterday's, which waits for the visitor and
     * leaves yesterday's mood and the last night unrecorded.
     */
    private fun evenings(): Map<String, List<JSONObject>> {
        fun between(from: Int, to: Int) = from + eveningRandom.nextInt(to - from + 1)
        val moods = linkedMapOf<LocalDate, Int>()
        val nights = linkedMapOf<LocalDate, Pair<Int, String>>()
        for (date in days.filter { it < today.minusDays(1) }) {
            // The experiment's evenings follow what was drawn
            val early = when (sideOf(date)) { "a" -> true; "b" -> false; else -> eveningRandom.nextInt(100) < 45 }
            val minute = if (early) between(20 * 60 + 45, 21 * 60 + 50) else between(22 * 60 + 15, 23 * 60 + 45)
            val rush = isRush(date)
            val night = (if (early) between(3, 5) else between(2, 4)) - if (rush) 1 else 0
            nights[date] = night to "%02d:%02d".format(minute / 60, minute % 60)
            val before = nights[date.minusDays(1)]?.first ?: 3
            moods[date] = (between(2, 4) + (if (before >= 4) 1 else 0) - (if (rush) 1 else 0)).coerceIn(1, 5)
        }
        val filled = (30 downTo 1).map { today.minusDays(it.toLong()) }.mapNotNull { date ->
            val planned = at(date, 21, 0)
            val before = nights[date.minusDays(1)] ?: return@mapNotNull null
            val mood = moods[date] ?: return@mapNotNull entry("demo-e-evening-waiting", timestamp = planned, state = json("status" to "to_fill"))
            entry("demo-e-evening-${date.toEpochDay() - today.toEpochDay() + 30}", timestamp = planned,
                extra = json("night" to before.first, "screen" to before.second, "mood" to mood,
                    "line" to if (date.toEpochDay() % 3 == 0L) text("evening_line_${date.toEpochDay() / 3 % 5}") else null),
                state = json("status" to "filled", "filled_at" to planned + between(5, 40) * MINUTE))
        }
        return linkedMapOf(
            "demo-me-mood" to moods.entries.mapIndexed { i, (date, mood) -> entry("demo-e-mood-$i", text("mood_name"), at(date, 21, 0), json("value" to mood)) },
            "demo-me-nights" to nights.entries.mapIndexed { i, (date, night) -> entry("demo-e-night-$i", text("nights_name"), at(date, 23, 0), json("value" to night.first), json("screen" to night.second)) },
            "demo-me-evening" to filled)
    }

    /** The three questions kept: a clear link, one that is not, and the experiment under way, six evenings drawn of twenty. */
    private fun questions(): List<JSONObject> {
        val byDay = json("unit" to "day")
        fun link(id: String, name: String, varies: String, threshold: Any) =
            entry(id, text(name), data = json("type" to "link", "varies" to varies, "threshold" to threshold, "measured" to "d_night", "lines" to byDay, "on_tile" to true))
        fun screen(op: String) = json("left" to json("field" to "d_screen"), "op" to op, "right" to json("constant" to "22:00"))
        val draws = JSONArray(drawn.mapIndexed { i, side -> json("number" to i + 1, "at" to at(today.minusDays((drawn.size - i).toLong()), 18, 0), "side" to side) })
        return listOf(
            link("demo-e-link-screen", "links_q_screen", "d_screen", "22:00"),
            link("demo-e-link-run", "links_q_run", "d_km", 1),
            entry("demo-e-link-try", text("links_q_try"), data = json("type" to "experiment", "label_a" to text("links_side_a"), "label_b" to text("links_side_b"),
                "followed_a" to screen("<"), "followed_b" to screen(">="), "measured" to "d_night", "draw_by" to "day", "draws" to 20, "time" to "18:00"),
                state = json("status" to "running", "draws" to draws)))
    }

    /** The trip: the night train two days before the race, which is the plan's last day. */
    private fun trip(): List<JSONObject> {
        val race = weekFirst(PLAN_BEHIND + 1 - PLAN.size).plusDays(6)
        fun event(key: String, daysBefore: Long, hour: Int, minute: Int, minutes: Int) =
            entry("demo-e-trip-$key", text("agenda_$key"), at(race.minusDays(daysBefore), hour, minute), json("duration" to minutes * MINUTE), state = json("status" to "planned"))
        return listOf(event("train", 2, 20, 10, 14 * 60), event("room", 1, 11, 0, 60), event("bib", 1, 15, 0, 60), event("race", 0, 9, 0, 150), event("dinner", 0, 20, 0, 120))
    }

    private val reviewRandom = java.util.Random(SEED + 2)

    /**
     * Giulia's cards of the tool Ripasso over its lexicon, three weeks of answers up to yesterday: an
     * evening session most days at 21:00, over the cards the tool offers that day (StudyDue), each
     * rating drawn from the seed, a failed card asked again in the same session (StudySession), every
     * state computed by FSRS; an entry per card, its answers in its journal. Today's cards are left
     * to review.
     */
    private fun deckReviews(): List<JSONObject> {
        val words = handOf("demo-italian-lexicon")
        val directions = listOf("d_it", "d_back")
        val deck = StudyDeck(
            source = EntrySelection(Reference(ReferenceKind.TOOL_INSTANCE, "demo-italian-lexicon")),
            filterFields = listOf("extra.theme"),
            directions = directions.map { StudyDeck.Direction(it, it, emptyList(), emptyList()) },
            afterAnother = false, newOrder = emptyList(), newPerDay = 6, reviewsPerDay = 200, desiredRetention = 0.9
        )
        val lines = words.map { StudyDue.Thing(it.getString("id"), mapOf("extra.theme" to setOf(it.getJSONObject("extra").getString("theme"))), directions) }
        val cards = mutableMapOf<StudyDue.CardKey, StudyDue.Card>()
        val journals = linkedMapOf<StudyDue.CardKey, MutableList<JSONObject>>()
        fun rating(again: Boolean): Fsrs.Rating {
            val r = reviewRandom.nextDouble()
            return when {
                again -> if (r < 0.8) Fsrs.Rating.GOOD else Fsrs.Rating.AGAIN
                r < 0.14 -> Fsrs.Rating.AGAIN
                r < 0.24 -> Fsrs.Rating.HARD
                r < 0.92 -> Fsrs.Rating.GOOD
                else -> Fsrs.Rating.EASY
            }
        }
        for (date in days.dropLast(1).takeLast(21)) {
            if (isRush(date) || reviewRandom.nextDouble() < 0.15) continue
            val offer = StudyDue.offer(deck, lines, cards, emptySet(), time.startOf(date), time.startOf(date.plusDays(1)))
            var session = StudySession.of(offer.cards.map { it.key })
            var time = at(date, 21, 0)
            val failed = mutableSetOf<StudyDue.CardKey>()
            while (!session.over) {
                val key = session.next(time)!!
                val rated = rating(key in failed)
                val previous = cards[key]
                val state = Fsrs.review(previous?.last, rated, time, deck.desiredRetention)
                cards[key] = StudyDue.Card(previous?.first ?: time, state, rated)
                if (rated == Fsrs.Rating.AGAIN) failed += key
                journals.getOrPut(key) { mutableListOf() } += StudyJournal.reviewJson(null, time, null, rated, state)
                session = session.rated(key, rated, time)
                time += (8 + reviewRandom.nextInt(20)) * 1000L
            }
        }
        return journals.entries.mapIndexed { i, (key, reviews) ->
            entry("demo-e-deck-card-$i", data = json("source_entry" to ref(key.thing), "direction" to key.part), state = json("reviews" to JSONArray(reviews),
                "last_rating" to cards.getValue(key).lastRating.name))
        }
    }

    /** The past sends of a message: [weekdays] at [hour], over the last [weeks]; read, but for the last when [unreadLast]. */
    private fun sends(tool: String, key: String, weekdays: Set<Int>, hour: Int, weeks: Int, unreadLast: Boolean): List<JSONObject> {
        val times = days.filter { it.dayOfWeek.value in weekdays && weeksBack(it) < weeks }.map { at(it, hour, 0) }.filter(::past)
        return times.mapIndexed { i, time -> sent("$tool-$i", key, time, read = !(unreadLast && i == times.lastIndex)) }
    }

    private fun sent(id: String, key: String, time: Long, read: Boolean) = entry("demo-e-$id", text("${key}_sent"), time,
        json("common_title" to text("${key}_title"), "common_content" to text("${key}_content"), "priority" to "default"),
        state = json("status" to "sent", "notification_sent" to true, "read" to read, "archived" to false, "triggered_by" to "SCHEDULE"))

    private fun listItems(tool: String) = handOf(tool).mapNotNull { item ->
        val state = json("position" to item.getInt("position"))
        item.optJSONArray("checked")?.let(::place)?.takeIf(::past)?.let { state.put("checked_at", it) }
        val data = JSONObject()
        when (val due = item.opt("due")) {
            "this_morning" -> at(today, 9, 0).let { if (it < now) it else now - 30 * MINUTE }.also { data.put("due_at", it); state.put("due_notified", it) }
            is JSONArray -> place(due).also { data.put("due_at", it); if (it <= now && !state.has("checked_at")) state.put("due_notified", it) }
        }
        entry(item.getString("id"), item.getString("name"), data = data, state = state)
    }

    /** A tool's notes, each with its title when it has one (the tool's titles on). */
    private fun notes(tool: String) = handOf(tool).map { note ->
        entry(note.getString("id"), note.optString("name").takeIf { it.isNotEmpty() }, data = note.getJSONObject("data"), state = json("position" to note.getInt("position")))
    }

    private fun placed(tool: String) = handOf(tool).mapNotNull { e ->
        val time = place(e.getJSONArray("at")).takeIf(::past) ?: return@mapNotNull null
        entry(e.getString("id"), e.getString("name"), time, e.getJSONObject("data"))
    }
}

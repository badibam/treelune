package app.treelune.tools.path

import app.treelune.core.reading.FieldReading
import app.treelune.core.selection.TimeResolver
import app.treelune.core.terms.Term
import app.treelune.core.terms.TermReader
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * The replay of a Path on the setups of its design (docs/TOOLS.md, « Path »):
 * each state computed from the moves, in the order of computation; the judge writing a `record`
 * once; effects going off on a move, their loop stopped by the ceiling; marks read top-down; a
 * closed run computing nothing. The setups stand for the checks on the phone the engine alone
 * could not have.
 */
class PathReplayTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val day = 86_400_000L
    private val t0 = 1_767_225_600_000L // 2026-01-01 01:00 in Paris

    /** What the core's terms read: a count, by the level their filter names (`data.level`), the stage judged put in its place. */
    private val counts = mutableMapOf<String, Int>()

    private val rules = PathRules(
        pathId = PATH,
        external = { term, _ ->
            val filters = (term as Term.Reading).selection.filters
            val level = (0 until filters.length()).map { filters.getJSONObject(it) }
                .first { it.getJSONObject("left").getString("field") == "data.level" }.getJSONObject("right").getString("constant")
            TermReader.Read.Value(counts[level] ?: 0, FieldReading.COUNT_FIELD)
        },
        calendar = { TimeResolver(it, zone, 4, "MONDAY") },
        text = { it },
        own = { it }
    )

    private fun replay(config: String, stages: List<Stage>, now: Long, judge: Boolean = false, rules: PathRules = this.rules) = runBlocking {
        PathReplay(PathGrammar.fromJson(JSONObject(config)), PATH, rules, { TimeResolver(it, zone, 4, "MONDAY") }, { it }, { it }).replay(stages, now, judge)
    }

    private fun stage(id: String, kind: String, parent: String?, position: Int = 0, moves: List<Move> = emptyList(), links: List<Link> = emptyList(), run: String = "root", plannedEnd: Long? = null, finalState: String? = null) =
        Stage(id, run, kind, parent, position, id, links, emptyMap(), moves, finalState, plannedEnd)

    private fun root(kind: String = "cycle", moves: List<Move> = emptyList(), id: String = "root", plannedEnd: Long? = null, finalState: String? = null) =
        stage(id, kind, null, 0, listOf(Move(t0, Move.START)) + moves, run = id, plannedEnd = plannedEnd, finalState = finalState)

    private fun Map<String, PathReplay.StageState>.of(id: String) = getValue(id).state

    @Test
    fun `a plan noted by hand, a group done when its whole content is`() {
        val stages = listOf(
            root(),
            stage("july", "month", "root", 0),
            stage("s1", "session", "july", 0, listOf(Move(t0 + day, "done"))),
            stage("s2", "session", "july", 1)
        )
        val before = replay(PLAN, stages, t0 + 2 * day)
        assertEquals("done", before.states.of("s1"))
        assertEquals("todo", before.states.of("s2"))
        assertEquals("todo", before.states.of("july"))
        // The second session noted: the month follows; its move removed, it falls back
        val noted = stages.map { if (it.id == "s2") it.copy(moves = listOf(Move(t0 + 2 * day, "done"))) else it }
        val after = replay(PLAN, noted, t0 + 3 * day)
        assertEquals("done", after.states.of("july"))
        assertEquals("noted, its date the note's", t0 + 2 * day, after.states.getValue("s2").since)
        assertNull("computed, it has none", after.states.getValue("july").since)
        assertTrue(after.problems.isEmpty())
    }

    @Test
    fun `a sequence, each level opens when the one before has passed, the first at once, a pass written once by the judge`() {
        val stages = listOf(root(kind = "suite"), stage("n1", "level", "root", 0), stage("n2", "level", "root", 1), stage("n3", "level", "root", 2))
        val start = replay(LEVELS, stages, t0 + day)
        assertEquals(listOf("current", "locked", "locked"), listOf("n1", "n2", "n3").map { start.states.of(it) })

        // Five sessions of the practice name the first level: the judge writes it passed, the second opens in the same pass
        counts["n1"] = 5
        val judged = replay(LEVELS, stages, t0 + 2 * day, judge = true)
        assertEquals(listOf("n1" to Move(t0 + 2 * day, "passed")), judged.records.filter { it.first == "n1" })
        assertEquals("passed", judged.states.of("n1"))
        assertEquals("current", judged.states.of("n2"))

        // Written, the pass stays: the count falling back changes nothing, and nothing is written twice
        counts["n1"] = 0
        val written = stages.map { stage -> judged.records.firstOrNull { it.first == stage.id }?.let { stage.copy(moves = stage.moves + it.second) } ?: stage }
        val again = replay(LEVELS, written, t0 + 3 * day, judge = true)
        assertEquals("passed", again.states.of("n1"))
        assertTrue(again.records.isEmpty())
    }

    @Test
    fun `a recorded state hidden by a computed one is written once, dated the first time, and again when its rule becomes true anew`() {
        var stages = listOf(root(kind = "run"), stage("n1", "level", "root"))
        /** The judge's pass at [at], what it writes stored as PathService does. */
        fun judge(at: Long): PathReplay.Outcome = replay(HELD, stages, at, judge = true).also { outcome ->
            stages = stages.map { stage -> stage.copy(moves = stage.moves + outcome.records.filter { it.first == stage.id }.map { it.second }, held = outcome.held[stage.id] ?: stage.held) }
        }
        fun moves() = stages.last().moves

        // Held through three passes: shown held, reached written at the first alone
        counts["n1"] = 5
        (1..3).forEach { assertEquals("held", judge(t0 + it * day).states.of("n1")) }
        assertEquals(listOf(Move(t0 + day, "reached")), moves())

        // No longer held: reached shows, since the first time
        counts["n1"] = 0
        val lost = judge(t0 + 4 * day).states.getValue("n1")
        assertEquals("reached" to t0 + day, lost.state to lost.since)

        // Another state noted since, then held again: reached is written anew, once
        stages = stages.map { if (it.id == "n1") it.copy(moves = it.moves + Move(t0 + 5 * day, "dropped")) else it }
        assertEquals("dropped", judge(t0 + 6 * day).states.of("n1"))
        counts["n1"] = 5
        (7..8).forEach { judge(t0 + it * day) }
        assertEquals(listOf(Move(t0 + day, "reached"), Move(t0 + 5 * day, "dropped"), Move(t0 + 7 * day, "reached")), moves())
    }

    @Test
    fun `a state noted by hand stays while a recorded rule merely goes on holding, and two recorded states true together do not take turns`() {
        fun judged(config: String, start: List<Stage>, from: Int): (Int) -> List<Stage> {
            var stages = start
            return { days ->
                val outcome = replay(config, stages, t0 + (from + days) * day, judge = true)
                stages = stages.map { stage -> stage.copy(moves = stage.moves + outcome.records.filter { it.first == stage.id }.map { it.second }, held = outcome.held[stage.id] ?: stage.held) }
                stages
            }
        }
        counts["n1"] = 5
        val reached = judged(HELD, listOf(root(kind = "run"), stage("n1", "level", "root")), 1)(0)
        val dropped = reached.map { if (it.id == "n1") it.copy(moves = it.moves + Move(t0 + 2 * day, "dropped")) else it }
        val pass = judged(HELD, dropped, 3)
        (0..2).forEach { pass(it) }
        assertEquals(listOf("reached", "dropped"), pass(3).last().moves.map { it.state })

        // Two rules alike: the first alone is written, however many passes
        val both = JSONObject(HELD).also { config ->
            config.getJSONArray("kinds").getJSONObject(1).getJSONArray("states").put(JSONObject("{\"key\": \"known\", \"record\": true, \"when\": $PRACTISED}"))
        }.toString()
        val twice = judged(both, listOf(root(kind = "run"), stage("n1", "level", "root")), 1)
        (0..2).forEach { twice(it) }
        assertEquals(listOf("reached"), twice(3).last().moves.map { it.state })
    }

    @Test
    fun `a tree, available when every stage required is done, none required being available at once`() {
        val stages = listOf(
            root(kind = "tree"),
            stage("scales", "skill", "root", 0, listOf(Move(t0 + day, "done"))),
            stage("chords", "skill", "root", 1),
            stage("songs", "skill", "root", 2, links = listOf(Link("scales", "required"), Link("chords", "required")))
        )
        val one = replay(TREE, stages, t0 + 2 * day)
        assertEquals("available", one.states.of("chords"))
        assertEquals("locked", one.states.of("songs"))
        val both = replay(TREE, stages.map { if (it.id == "chords") it.copy(moves = listOf(Move(t0 + 2 * day, "done"))) else it }, t0 + 3 * day)
        assertEquals("available", both.states.of("songs"))
    }

    @Test
    fun `links of a type a rule reads that loop leave no state, and say which stages wait for one another`() {
        val stages = listOf(
            root(kind = "tree"),
            stage("a", "skill", "root", 0, links = listOf(Link("b", "required"))),
            stage("b", "skill", "root", 1, links = listOf(Link("a", "required")))
        )
        val outcome = replay(TREE, stages, t0 + day)
        assertEquals(1, outcome.problems.size)
        assertTrue(outcome.problems.single().message.startsWith("path_problem_loop"))
        // A type no rule reads loops freely
        val seeAlso = stages.map { it.copy(links = it.links.map { l -> l.copy(type = "see_also") }) }
        assertTrue(replay(TREE, seeAlso, t0 + day).problems.isEmpty())
    }

    @Test
    fun `an effect gives the next stage its state when a stage passes, and removing the move removes what it gave`() {
        val stages = listOf(
            root(kind = "rehab"),
            stage("p1", "step", "root", 0, listOf(Move(t0 + day, "passed"))),
            stage("p2", "step", "root", 1)
        )
        val outcome = replay(REHAB, stages, t0 + 2 * day)
        assertEquals("current", outcome.states.of("p2"))
        assertTrue(outcome.states.getValue("p2").byEffect)
        assertEquals(listOf(Move(t0 + day, "current")), outcome.virtual["p2"])
        val undone = replay(REHAB, stages.map { if (it.id == "p1") it.copy(moves = emptyList()) else it }, t0 + 2 * day)
        assertEquals("waiting", undone.states.of("p2"))
    }

    @Test
    fun `the states are judged once, today, unless an effect or a rule on the stage's own state follows the history`() {
        val instants = mutableListOf<Long>()
        val told = PathRules(PATH, { _, at -> instants += at; TermReader.Read.Value(if (at >= t0 + 3 * day) 9 else 0, FieldReading.COUNT_FIELD) },
            { TimeResolver(it, zone, 4, "MONDAY") }, { it }, { it })
        val practised = """{"left": {"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "practice"}}, "reduction": "COUNT"}}, "op": ">", "right": {"constant": 5}}"""
        fun config(ready: String, effects: String = "[]") = """{"root_kind": "run", "kinds": [{"key": "run", "contains": ["skill"]}, {"key": "skill", "default_state": "todo", "effects": $effects, "states": [
            {"key": "done", "manual": true}, {"key": "ready", "when": $ready}, {"key": "todo"}]}]}"""
        val stages = listOf(root(kind = "run"), stage("a", "skill", "root", 0, listOf(Move(t0 + day, "done"))), stage("b", "skill", "root", 1))
        val now = t0 + 5 * day

        val once = replay(config(practised), stages, now, rules = told)
        assertEquals(listOf("done", "ready"), listOf("a", "b").map { once.states.of(it) })
        assertEquals("the past is not judged", setOf(now), instants.toSet())

        // Ready once, ready as long as it was: the rule reads the state the stage had
        val stays = """{"any": [$practised, {"left": {"self": "state"}, "op": "in", "right": {"constant": ["ready"]}}]}"""
        assertTrue(PathGrammar.fromJson(JSONObject(config(stays))).followsHistory)
        val effect = """[{"on": {"left": {"self": "state"}, "op": "in", "right": {"constant": ["done"]}}, "set": {"filters": [], "state": "done"}}]"""
        assertTrue(PathGrammar.fromJson(JSONObject(config(practised, effect))).followsHistory)
        assertTrue(!PathGrammar.fromJson(JSONObject(config(practised))).followsHistory)
    }

    @Test
    fun `the date of a state is refused to a kind whose states are all computed`() {
        fun config(manual: Boolean) = JSONObject("""{"root_kind": "run", "kinds": [{"key": "run", "name": "Run", "contains": ["skill"]}, {"key": "skill", "name": "Skill", "default_state": "todo", "states": [
            {"key": "ready", "manual": $manual ${if (manual) "" else ", \"when\": {\"left\": {\"self\": \"position\"}, \"op\": \">\", \"right\": {\"constant\": 0}}"}}, {"key": "todo"}],
            "marks": [{"key": "old", "when": {"left": {"self": "since"}, "op": "<", "right": {"self": "run_end"}}}]}]}""")
        assertEquals("path_check_since", PathCheck.refuse(config(manual = false)) { it })
        assertNull(PathCheck.refuse(config(manual = true)) { it })
    }

    @Test
    fun `effects that give each other go off until the ceiling, which the replay names`() {
        val stages = listOf(root(kind = "loop"), stage("x", "ping", "root", 0, listOf(Move(t0 + day, "a"))))
        val outcome = replay(PING_PONG, stages, t0 + 2 * day)
        assertTrue(outcome.problems.any { it.message.startsWith("path_problem_ceiling") })
        assertTrue(outcome.virtual.getValue("x").size <= PathReplay.CEILING)
    }

    @Test
    fun `a mark reads its parent's state, computed after every state`() {
        val stages = listOf(
            root(kind = "career"),
            stage("law", "way", "root", 0, listOf(Move(t0 + day, "dropped"))),
            stage("visit", "task", "law", 0, listOf(Move(t0 + day, "done")))
        )
        val outcome = replay(CAREER, stages, t0 + 2 * day)
        assertEquals("done", outcome.states.of("visit"))
        assertEquals(listOf("in_dropped_way"), outcome.states.getValue("visit").marks)
    }

    @Test
    fun `the root's state closes its run when it says so, and failing is the end date passed`() {
        val week = t0 + 7 * day
        val stages = listOf(root(kind = "attempt", plannedEnd = week), stage("run1", "criterion", "root", 0))
        assertEquals("ongoing", replay(ATTEMPT, stages, t0 + day).states.of("root"))
        val late = replay(ATTEMPT, stages, week + day)
        assertEquals("failed", late.states.of("root"))
        assertEquals(setOf("root"), late.closes)
    }

    @Test
    fun `a closed run computes nothing, its stages frozen as they were`() {
        val stages = listOf(
            root(moves = listOf(Move(t0 + 5 * day, Move.END)), finalState = "todo"),
            stage("july", "month", "root", 0, finalState = "todo"),
            stage("s1", "session", "july", 0, listOf(Move(t0 + day, "done")), finalState = "todo")
        )
        val outcome = replay(PLAN, stages, t0 + 6 * day)
        // The journal says done, the frozen state is what counts
        assertEquals("todo", outcome.states.of("s1"))
        assertTrue(outcome.rows.all { (it["data"] as Map<*, *>)[PathRows.STATUS] == "done" })
    }

    @Test
    fun `the default state is a stage's while no other is, whatever its place, noted as any other, never in the way of a rule`() {
        // Written first, it would win were it active by its place; late is a rule under it
        val config = """{"root_kind": "run", "kinds": [{"key": "run", "contains": ["brick"]}, {"key": "brick", "default_state": "todo", "states": [
            {"key": "todo", "manual": true}, {"key": "done", "manual": true},
            {"key": "late", "when": {"left": {"self": "position"}, "op": ">", "right": {"constant": 0}}}]}]}"""
        fun brick(moves: List<Move>, position: Int = 0) = replay(config, listOf(root(kind = "run"), stage("b", "brick", "root", position, moves)), t0 + 5 * day).states.getValue("b")
        assertEquals("todo" to PathReplay.ActiveBy.DEFAULT, brick(emptyList()).let { it.state to it.by })
        assertEquals("late" to PathReplay.ActiveBy.RULE, brick(emptyList(), position = 1).let { it.state to it.by })
        val done = Move(t0 + day, "done")
        assertEquals("done" to PathReplay.ActiveBy.MOVE, brick(listOf(done)).let { it.state to it.by })
        // Noted, it is a note like another, its date the note's
        val back = brick(listOf(done, Move(t0 + 2 * day, "todo")), position = 1)
        assertEquals("todo" to PathReplay.ActiveBy.MOVE, back.state to back.by)
        assertEquals(t0 + 2 * day, back.since)
        // Noted again, the date moves
        assertEquals(t0 + 3 * day, brick(listOf(done, Move(t0 + 3 * day, "done"))).since)
    }

    @Test
    fun `a run prepared has a status and no state yet, its rows telling it`() {
        val stages = listOf(stage("root", "cycle", null), stage("s", "session", "root"))
        val outcome = replay(PLAN, stages, t0 + day)
        assertNull(outcome.states.of("s"))
        assertEquals(listOf("prepared", "prepared"), outcome.rows.map { (it["data"] as Map<*, *>)["run_status"] })
        assertEquals(RunStatus.PREPARED, stages[0].status())
        assertEquals(RunStatus.RUNNING, root().status())
        // Read before its end, a run since done is the run that was running
        val done = root(moves = listOf(Move(t0 + 5 * day, Move.END)))
        assertEquals(RunStatus.DONE, done.status())
        assertEquals(RunStatus.RUNNING, done.status(t0 + day))
    }

    @Test
    fun `a vaccine expired once its last injection plus its own validity is past`() {
        fun vaccine(id: String, years: Int, moves: List<Move> = listOf(Move(t0, "injected"))) =
            stage(id, "vaccine", "root", 0, moves).copy(fields = mapOf("validity" to years))
        val book = listOf(root(kind = "book"), vaccine("tetanus", 10), vaccine("flu", 1))
        val later = replay(VACCINES, book, t0 + 400 * day)
        assertEquals("injected", later.states.of("tetanus"))
        assertEquals("expired", later.states.of("flu"))
        assertEquals("expired", replay(VACCINES, book, t0 + 3700 * day).states.of("tetanus"))
        assertEquals("to_do", replay(VACCINES, listOf(root(kind = "book"), vaccine("tetanus", 10, emptyList())), t0).states.of("tetanus"))
        assertEquals(emptyList<PathReplay.Problem>(), later.problems)
    }

    @Test
    fun `a vaccine soon to expire once now plus its alert delay reaches its last injection plus its validity`() {
        // « last injection + validity − alert ≤ now », written with one offset on each side:
        // « last injection + validity ≤ now + alert », each offset read on the stage
        fun vaccine(id: String, years: Int, alertDays: Int) =
            stage(id, "vaccine", "root", 0, listOf(Move(t0, "injected"))).copy(fields = mapOf("validity" to years, "alert" to alertDays))
        val book = listOf(root(kind = "book"), vaccine("flu", 1, 30), vaccine("tetanus", 10, 60))
        val year = 365 * day
        assertEquals("injected", replay(VACCINES, book, t0 + year - 31 * day).states.of("flu"))
        val soon = replay(VACCINES, book, t0 + year - 29 * day)
        assertEquals("soon", soon.states.of("flu"))
        assertEquals("injected", soon.states.of("tetanus"))
        assertEquals("expired", replay(VACCINES, book, t0 + year + day).states.of("flu"))
        assertEquals(emptyList<PathReplay.Problem>(), soon.problems)
    }

    @Test
    fun `a day of the stage, a DATE field, starts a relative date at that day's start in the user's calendar`() {
        val grammar = PathGrammar.fromJson(JSONObject("""{"root_kind": "plan", "kinds": [{"key": "plan", "contains": ["week"]},
            {"key": "week", "plan_fields": [{"name": "start", "display_name": "Start", "type": "DATE"}], "states": [], "default_state": ""}]}"""))
        val of = object : PathSelf.Of {
            override val stage = stage("w1", "week", "root", 0, emptyList()).copy(fields = mapOf("start" to "2026-12-14"))
            override val kind = grammar.kind("week")!!
            override fun previous() = null
            override fun siblings() = emptyList<Stage>()
            override fun content() = emptyList<Stage>()
            override fun lastMove() = null
            override fun state() = null
            override fun runStart() = t0
            override fun runEnd() = null
        }
        val calendar = app.treelune.core.selection.TimeResolver(t0, java.time.ZoneId.of("Europe/Paris"), 4, "monday")
        val written = PathSelf.substituted(JSONObject("""{"constant": {"relative": {"unit": "DAY", "offset": 7, "edge": "START"}, "from": {"self": "start"}}}"""), of, calendar) { it } as JSONObject
        assertEquals(java.time.ZonedDateTime.parse("2026-12-14T04:00+01:00[Europe/Paris]").toInstant().toEpochMilli(), written.getJSONObject("constant").getLong("from"))
    }

    @Test
    fun `a date of the stage judged becomes the instant a relative date starts from, and its id a filter's written value`() {
        val of = object : PathSelf.Of {
            override val stage = stage("p2", "step", "root", 1, listOf(Move(t0 + day, "current")))
            override val kind = PathGrammar.fromJson(JSONObject(REHAB)).kind("step")!!
            override fun previous() = null
            override fun siblings() = emptyList<Stage>()
            override fun content() = emptyList<Stage>()
            override fun lastMove() = stage.moves.last()
            override fun state() = null
            override fun runStart() = t0
            override fun runEnd() = null
        }
        val filters = org.json.JSONArray("""[
            {"left": {"field": "timestamp"}, "op": ">=", "right": {"constant": {"relative": {"unit": "DAY", "offset": 0, "edge": "START"}, "from": {"self": "last_move_at"}}}},
            {"left": {"field": "data.level"}, "op": "=", "right": {"self": "id"}},
            {"left": {"field": "id"}, "op": "in", "right": {"self": "previous"}},
            {"left": {"field": "timestamp"}, "op": ">=", "right": {"self": "run_start"}}]""")
        val written = PathSelf.substituted(filters, of, app.treelune.core.selection.TimeResolver(t0, java.time.ZoneId.of("Europe/Paris"), 4, "monday")) { it } as org.json.JSONArray
        assertEquals(t0 + day, written.getJSONObject(0).getJSONObject("right").getJSONObject("constant").getLong("from"))
        assertEquals("p2", written.getJSONObject(1).getJSONObject("right").getString("constant"))
        // No stage before: a list of nothing, against which no row is kept
        assertEquals(0, written.getJSONObject(2).getJSONObject("right").getJSONArray("constant").length())
        // Since the run began: the run's start written as an instant
        assertEquals(t0, written.getJSONObject(3).getJSONObject("right").getLong("constant"))
    }

    @Test
    fun `a goal, its criteria read over the attempt or entered, a sub-goal of at least one, an essential criterion`() {
        // The entries of the tools the criteria read, by tool: what the core would read, its period the run's own dates written in place of self
        val entries = mutableMapOf("runs" to listOf(t0 - day, t0 + day, t0 + 2 * day), "yoga" to emptyList<Long>(), "stretching" to emptyList())
        val goalRules = PathRules(
            pathId = PATH,
            external = { term, _ ->
                val selection = (term as Term.Reading).selection
                val bounds = (0 until selection.filters.length()).map { selection.filters.getJSONObject(it) }
                    .filter { it.getJSONObject("left").getString("field") == "timestamp" }
                    .map { it.getString("op") to it.getJSONObject("right").getLong("constant") }
                val kept = entries.getValue(selection.target.id!!).filter { at -> bounds.all { (op, bound) -> if (op == ">=") at >= bound else at < bound } }
                TermReader.Read.Value(kept.size, FieldReading.COUNT_FIELD)
            },
            calendar = { TimeResolver(it, zone, 4, "MONDAY") },
            text = { it },
            own = { it }
        )
        val end = t0 + 7 * day
        fun week(mood: Int? = null) = listOf(
            root(kind = "week", plannedEnd = end),
            stage("runs", "runs", "root", 0).copy(fields = mapOf("essential" to true)),
            stage("mood", "mood", "root", 1).copy(fields = if (mood != null) mapOf("mood" to mood) else emptyMap()),
            stage("flexibility", "flexibility", "root", 2),
            stage("yoga", "yoga", "flexibility", 0),
            stage("stretching", "stretching", "flexibility", 1)
        )
        fun judged(mood: Int?, now: Long) = replay(GOAL, week(mood), now, rules = goalRules)
        // The setup is one a save accepts: each reading of the Path's own stages anchored on self
        assertEquals(null, PathCheck.refuse(JSONObject(GOAL)) { it })

        // Two runs in the week, the one before it not counted; the mood not entered yet: not known, so not met
        val start = judged(null, t0 + 3 * day)
        assertEquals(listOf("not_met", "not_met", "not_met", "ongoing"), listOf("runs", "mood", "flexibility", "root").map { start.states.of(it) })
        assertEquals(emptyList<PathReplay.Problem>(), start.problems)

        // A yoga session meets the sub-goal, one of two being enough; the mood entered meets its criterion: two of three, but the essential runs still short
        entries["yoga"] = listOf(t0 + 3 * day)
        val essentialShort = judged(4, t0 + 4 * day)
        assertEquals(listOf("met", "met", "not_met"), listOf("flexibility", "mood", "runs").map { essentialShort.states.of(it) })
        assertEquals("ongoing", essentialShort.states.of("root"))
        // The attempt over, still short: failed
        assertEquals("failed", judged(4, end + day).states.of("root"))

        // A third run in the week: succeeded for now, before the end, as the attempt will be offered for validation
        entries["runs"] = entries.getValue("runs") + (t0 + 5 * day)
        assertEquals("succeeded", judged(4, t0 + 6 * day).states.of("root"))
        // An entered value below its threshold, with the runs met: two of three again, enough
        val lowMood = judged(2, t0 + 6 * day)
        assertEquals("not_met", lowMood.states.of("mood"))
        assertEquals("succeeded", lowMood.states.of("root"))
    }

    private companion object {
        const val PATH = "path"
        const val PRACTICE = "practice"

        /** A count of the Path's own stages, its tool named "self" as a rule written before its tool exists names it. */
        fun stages(filters: String) = """{"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [$filters]}, "reduction": "COUNT"}}"""
        fun filter(field: String, op: String, right: String) = """{"left": {"field": "$field"}, "op": "$op", "right": $right}"""

        val CHILDREN = filter("data.parent", "in", """{"self": "id"}""")
        val CHILDREN_DONE = "$CHILDREN, ${filter("data.state", "in", """{"constant": ["done"]}""")}"

        /** Plan: sessions noted by hand, a month done when its whole content is, and it has one. */
        val PLAN = """{"root_kind": "cycle", "kinds": [
            {"key": "cycle", "contains": ["month"], "states": [{"key": "todo"}], "default_state": "todo"},
            {"key": "month", "contains": ["session"], "states": [
                {"key": "done", "when": {"all": [
                    {"left": ${stages(CHILDREN_DONE)}, "op": "=", "right": ${stages(CHILDREN)}},
                    {"left": ${stages(CHILDREN)}, "op": ">", "right": {"constant": 0}}]}},
                {"key": "todo"}], "default_state": "todo"},
            {"key": "session", "states": [{"key": "done", "manual": true}, {"key": "todo"}], "default_state": "todo"}]}"""

        val PREVIOUS = filter("id", "in", """{"self": "previous"}""")

        /** Levels: passed when five sessions of the practice name it (record), current when the one before has passed. */
        val LEVELS = """{"root_kind": "suite", "kinds": [
            {"key": "suite", "contains": ["level"], "states": [{"key": "ongoing"}], "default_state": "ongoing"},
            {"key": "level", "states": [
                {"key": "passed", "record": true, "when": {"left": {"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "$PRACTICE"},
                    "filters": [${filter("data.level", "=", """{"self": "id"}""")}]}, "reduction": "COUNT"}}, "op": ">=", "right": {"constant": 5}}},
                {"key": "current", "when": {"left": ${stages("$PREVIOUS, ${filter("data.state", "in", """{"constant": ["passed"]}""")}")}, "op": "=", "right": ${stages(PREVIOUS)}}},
                {"key": "locked"}], "default_state": "locked"}]}"""

        /** The practice names the level five times. */
        val PRACTISED = """{"left": {"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "$PRACTICE"},
            "filters": [${filter("data.level", "=", """{"self": "id"}""")}]}, "reduction": "COUNT"}}, "op": ">=", "right": {"constant": 5}}"""

        /** Levels held as long as they are practised, reached for good (record) by the same rule, or dropped by hand. */
        val HELD = """{"root_kind": "run", "kinds": [
            {"key": "run", "contains": ["level"], "states": [{"key": "ongoing"}], "default_state": "ongoing"},
            {"key": "level", "states": [
                {"key": "held", "when": $PRACTISED},
                {"key": "reached", "record": true, "when": $PRACTISED},
                {"key": "dropped", "manual": true},
                {"key": "coming"}], "default_state": "coming"}]}"""

        val REQUIRED = filter("id", "in", """{"self": "links", "type": "required"}""")

        /** Tree: available when all the stages required are done. */
        val TREE = """{"root_kind": "tree", "link_types": [{"key": "required", "name": "Required", "stroke": "normal"}, {"key": "see_also", "name": "See also", "stroke": "dotted"}],
            "kinds": [
            {"key": "tree", "contains": ["skill"], "states": [{"key": "ongoing"}], "default_state": "ongoing"},
            {"key": "skill", "states": [
                {"key": "done", "manual": true},
                {"key": "available", "when": {"left": ${stages("$REQUIRED, ${filter("data.state", "in", """{"constant": ["done"]}""")}")}, "op": "=", "right": ${stages(REQUIRED)}}},
                {"key": "locked"}], "default_state": "locked"}]}"""

        /** Rehabilitation: a step passed gives the next one « current » by an effect. */
        val REHAB = """{"root_kind": "rehab", "kinds": [
            {"key": "rehab", "contains": ["step"], "states": [{"key": "ongoing"}], "default_state": "ongoing"},
            {"key": "step", "states": [{"key": "passed", "manual": true}, {"key": "current", "manual": true}, {"key": "waiting"}], "default_state": "waiting",
             "effects": [{"on": {"left": {"self": "last_move"}, "op": "in", "right": {"constant": ["passed"]}},
                          "set": {"stages": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [${filter("data.previous", "in", """{"self": "id"}""")}]}, "state": "current"}}]}]}"""

        /** One criterion read: met when the tool [tool] has at least [n] entries over the attempt, its run. */
        fun readCriterion(key: String, tool: String, n: Int, plan: String = "") = """{"key": "$key", "plan_fields": [$plan], "states": [
            {"key": "met", "when": {"left": {"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "$tool"}, "filters": [
                ${filter("timestamp", ">=", """{"self": "run_start"}""")}, ${filter("timestamp", "<", """{"self": "run_end"}""")}]}, "reduction": "COUNT"}},
                "op": ">=", "right": {"constant": $n}}},
            {"key": "not_met"}], "default_state": "not_met"}"""

        val ESSENTIAL = """{"name": "essential", "display_name": "Essential", "type": "BOOLEAN"}"""
        val MET = filter("data.state", "in", """{"constant": ["met"]}""")
        val ESSENTIALS = "$CHILDREN, ${filter("data.essential", "=", """{"constant": true}""")}"

        /** At least [n] of a stage's content met, and every essential one among it. */
        fun atLeast(n: Int) = """{"all": [
            {"left": ${stages("$CHILDREN, $MET")}, "op": ">=", "right": {"constant": $n}},
            {"left": ${stages("$ESSENTIALS, $MET")}, "op": "=", "right": ${stages(ESSENTIALS)}}]}"""

        /**
         * Goal (docs/TOOLS.md, « Path »): a week's attempt, at least 2 of its 3 criteria, the runs essential;
         * a criterion read is a kind of its own, its rule reading its tool over the run; one entered,
         * a field to fill compared with its threshold; a sub-goal, a kind whose content is its criteria.
         */
        val GOAL = """{"root_kind": "week", "confirm": true, "run_opens": "scheduled", "schedule": {"pattern": {"type": "WeeklySimple", "days_of_week": [1], "time": "06:00"}}, "kinds": [
            {"key": "week", "contains": ["runs", "mood", "flexibility"], "states": [
                {"key": "succeeded", "when": ${atLeast(2)}},
                {"key": "failed", "when": {"left": {"self": "run_end"}, "op": "<=", "right": {"constant": {"relative": "NOW"}}}},
                {"key": "ongoing"}], "default_state": "ongoing"},
            ${readCriterion("runs", "runs", 3, ESSENTIAL)},
            {"key": "mood", "plan_fields": [$ESSENTIAL], "fill_fields": [{"name": "mood", "display_name": "Mood", "type": "SCALE", "config": {"min": 1, "max": 5}}], "states": [
                {"key": "met", "when": {"left": {"self": "mood"}, "op": ">=", "right": {"constant": 3}}},
                {"key": "not_met"}], "default_state": "not_met"},
            {"key": "flexibility", "contains": ["yoga", "stretching"], "plan_fields": [$ESSENTIAL], "states": [
                {"key": "met", "when": ${atLeast(1)}},
                {"key": "not_met"}], "default_state": "not_met"},
            ${readCriterion("yoga", "yoga", 1, ESSENTIAL)},
            ${readCriterion("stretching", "stretching", 3, ESSENTIAL)}]}"""

        /** Two effects that give each other, without end. */
        val PING_PONG = """{"root_kind": "loop", "kinds": [
            {"key": "loop", "contains": ["ping"], "states": [{"key": "ongoing"}], "default_state": "ongoing"},
            {"key": "ping", "states": [{"key": "a", "manual": true}, {"key": "b", "manual": true}, {"key": "none"}], "default_state": "none",
             "effects": [
                {"on": {"left": {"self": "last_move"}, "op": "in", "right": {"constant": ["a"]}}, "set": {"stages": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [${filter("id", "in", """{"self": "id"}""")}]}, "state": "b"}},
                {"on": {"left": {"self": "last_move"}, "op": "in", "right": {"constant": ["b"]}}, "set": {"stages": {"target": {"kind": "TOOL_INSTANCE", "id": "self"}, "view": "stages", "filters": [${filter("id", "in", """{"self": "id"}""")}]}, "state": "a"}}]}]}"""

        /** Career change: what lies in a dropped way bears a mark, read from its parent. */
        val CAREER = """{"root_kind": "career", "kinds": [
            {"key": "career", "contains": ["way"], "states": [{"key": "ongoing"}], "default_state": "ongoing"},
            {"key": "way", "contains": ["task"], "states": [{"key": "dropped", "manual": true}, {"key": "to_explore"}], "default_state": "to_explore"},
            {"key": "task", "states": [{"key": "done", "manual": true}, {"key": "todo"}], "default_state": "todo",
             "marks": [{"key": "in_dropped_way", "when": {"left": ${stages("${filter("id", "in", """{"self": "parent"}""")}, ${filter("data.state", "in", """{"constant": ["dropped"]}""")}")}, "op": ">", "right": {"constant": 0}}}]}]}"""

        /** An attempt: failed once its end date has passed, which closes its run. */
        val ATTEMPT = """{"root_kind": "attempt", "kinds": [
            {"key": "attempt", "contains": ["criterion"], "states": [
                {"key": "failed", "closes_run": true, "when": {"left": {"self": "run_end"}, "op": "<=", "right": {"constant": {"relative": "NOW"}}}},
                {"key": "ongoing"}], "default_state": "ongoing"},
            {"key": "criterion", "states": [{"key": "done", "manual": true}, {"key": "todo"}], "default_state": "todo"}]}"""

        /** Vaccines: expired when the last injection plus the vaccine's validity, in years, is past; soon when it is within its alert delay, in days. */
        val VACCINES = """{"root_kind": "book", "kinds": [
            {"key": "book", "contains": ["vaccine"], "states": [{"key": "ongoing"}], "default_state": "ongoing"},
            {"key": "vaccine", "plan_fields": [{"name": "validity", "display_name": "Validity", "type": "NUMERIC"}, {"name": "alert", "display_name": "Alert", "type": "NUMERIC"}], "states": [
                {"key": "expired", "when": {"all": [
                    {"left": {"self": "last_move"}, "op": "in", "right": {"constant": ["injected"]}},
                    {"left": {"constant": {"relative": {"unit": "YEAR", "offset": {"self": "validity"}, "edge": "SAME"}, "from": {"self": "last_move_at"}}},
                     "op": "<=", "right": {"constant": {"relative": "NOW"}}}]}},
                {"key": "soon", "when": {"all": [
                    {"left": {"self": "last_move"}, "op": "in", "right": {"constant": ["injected"]}},
                    {"left": {"constant": {"relative": {"unit": "YEAR", "offset": {"self": "validity"}, "edge": "SAME"}, "from": {"self": "last_move_at"}}},
                     "op": "<=", "right": {"constant": {"relative": {"unit": "DAY", "offset": {"self": "alert"}, "edge": "SAME"}}}}]}},
                {"key": "injected", "manual": true},
                {"key": "to_do"}], "default_state": "to_do"}]}"""
    }
}

package app.treelune.core.background

import app.treelune.core.terms.Draw
import org.json.JSONArray
import org.json.JSONObject

/**
 * What changes in a background ten times a day (docs/design/tile-background.md, « Qui règle les
 * dimensions »), kept apart from its look and out of the history: the base values, its lasting
 * state, and the programs launched, running or waiting. The value of a setting at an instant is
 * computed from them ([Playback]), never stored.
 *
 * @property base The base values set, by setting; a setting not here is at its default
 * @property runs The programs launched, in the order they were launched
 * @property settledAt Up to when what the runs did (a base set, an end) is applied
 */
data class BackgroundState(val base: Map<String, Setting>, val runs: List<Run>, val settledAt: Long) {

    /** The run that holds [key] at this moment, null when none does. */
    fun holder(key: String): Run? = runs.lastOrNull { !it.waiting && key in it.program.held }

    companion object {
        val EMPTY = BackgroundState(emptyMap(), emptyList(), 0L)

        fun read(json: JSONObject): BackgroundState {
            val base = json.optJSONObject("base")?.let { o -> o.keys().asSequence().associateWith { BackgroundJson.storedSetting(o.get(it)) } }.orEmpty()
            val runs = (json.optJSONArray("runs") ?: JSONArray()).let { a -> (0 until a.length()).map { Run.read(a.getJSONObject(it)) } }
            return BackgroundState(base, runs, json.optLong("settled_at", 0L))
        }
    }

    fun write(): JSONObject = JSONObject()
        .put("base", JSONObject().apply { base.forEach { (k, v) -> put(k, BackgroundJson.setting(v)) } })
        .put("runs", JSONArray(runs.map { it.write() }))
        .put("settled_at", settledAt)
}

/**
 * A program launched on a background.
 *
 * @property program The program as it was launched: a copy of a kept one, or one written on the
 *   moment ([Program.transient])
 * @property startedAt When it started, or resumed after waiting
 * @property from The value each setting it holds showed when it started: where its first moves start from
 * @property seed What its draws are made from, so that one read again gives the same value
 * @property resumed Whether it resumed after waiting: it starts again at its first step, without its start values
 * @property waiting Whether another took one of its settings since it started
 * @property waitingOrder When it was put waiting, as a growing number: the last put waiting resumes first
 * @property launchedBy Who launched it, in words for the screen (« the Task Evening »), none when unknown
 * @property doneUntil Up to which instant, included, what it does (a base set, its end) is applied
 */
data class Run(
    val program: Program,
    val startedAt: Long,
    val from: Map<String, Setting>,
    val seed: Long,
    val resumed: Boolean = false,
    val waiting: Boolean = false,
    val waitingOrder: Long = 0L,
    val launchedBy: String? = null,
    val doneUntil: Long = startedAt - 1
) {
    fun write(): JSONObject = JSONObject()
        .put("program", BackgroundJson.program(program))
        .put("started_at", startedAt)
        .put("from", JSONObject().apply { from.forEach { (k, v) -> put(k, BackgroundJson.setting(v)) } })
        .put("seed", seed)
        .put("resumed", resumed)
        .put("waiting", waiting)
        .put("waiting_order", waitingOrder)
        .apply { launchedBy?.let { put("launched_by", it) } }
        .put("done_until", doneUntil)

    companion object {
        fun read(json: JSONObject): Run = Run(
            program = BackgroundJson.storedProgram(json.getJSONObject("program")),
            startedAt = json.getLong("started_at"),
            from = json.optJSONObject("from")?.let { o -> o.keys().asSequence().associateWith { BackgroundJson.storedSetting(o.get(it)) } }.orEmpty(),
            seed = json.getLong("seed"),
            resumed = json.optBoolean("resumed", false),
            waiting = json.optBoolean("waiting", false),
            waitingOrder = json.optLong("waiting_order", 0L),
            launchedBy = json.optString("launched_by").takeIf { it.isNotEmpty() },
            doneUntil = json.optLong("done_until", json.getLong("started_at") - 1)
        )
    }
}

/** A setting on its way: from a value to another, [progress] of the way between 0 and 1. A setting at rest is at [to], 1 of the way. */
data class Moving(val from: Setting, val to: Setting, val progress: Double) {
    companion object {
        fun still(setting: Setting) = Moving(setting, setting, 1.0)
    }
}

/**
 * A run played out (pure, no Android): where each setting it holds is at an instant, and what it
 * does on the way (a base set, its end). Its draws are made from its seed, the turn, the step and
 * the setting, so the same instant always gives the same answer. What is played is kept from one
 * call to the next, so that reading on at a later instant does not replay every turn since its start.
 *
 * @param baseAt The base value of a setting, read when a step that goes to it starts
 */
class Playback(private val run: Run, private val baseAt: (String) -> Setting) {

    /** Something a run does at an instant. */
    sealed interface Event {
        val at: Long

        /** Base values set by a step. */
        data class SetBase(override val at: Long, val values: Map<String, Setting>) : Event

        /** The program reached the end of its last step, and stops. */
        data class End(override val at: Long) : Event
    }

    /** Where a turn starts: its number, its instant, the value of each setting then. */
    private data class Mark(val turn: Int, val at: Long, val values: Map<String, Setting>)

    private var mark: Mark? = null

    /** The values once the start values are applied, at the run's start. */
    private fun first(): Mark {
        val values = run.from.toMutableMap()
        if (!run.resumed) run.program.start.forEach { (key, goal) -> values[key] = resolve(goal, key, -1, -1) }
        return Mark(0, run.startedAt, values)
    }

    private fun resolve(goal: Goal, key: String, turn: Int, step: Int): Setting = when (goal) {
        is Goal.Fixed -> goal.setting
        Goal.Base -> baseAt(key)
        is Goal.Drawn -> when (val d = goal.draw) {
            is Draw.Between -> Setting.Number(d.pick(Draw.source(run.seed, turn, step, key), BackgroundSettings.PLACE.precision))
            is Draw.OneOf -> Setting.Mix(mapOf(d.pick(Draw.source(run.seed, turn, step, key)) to 100.0))
        }
    }

    private fun millis(amount: Amount, turn: Int, step: Int): Long = when (amount) {
        is Amount.Fixed -> amount.millis
        is Amount.Drawn -> amount.draw.pick(Draw.source(run.seed, turn, step, "duration"), 1.0).toLong()
    }

    /**
     * Plays from the turn marked (the first one before [until] if the mark is later) up to [until],
     * calling [onStep] with each step's start, end and the settings it moves, and [onEvent] with
     * each event; stops at the first step that ends after [until]. Returns the values reached and
     * whether the program ended before [until].
     */
    private fun play(until: Long, onMove: (Long, Long, Map<String, Setting>, Map<String, Setting>) -> Boolean, onEvent: (Event) -> Unit): Boolean {
        var m = mark?.takeIf { it.at <= until } ?: first()
        val steps = run.program.steps
        while (true) {
            if (m.at > until) return false
            mark = m
            var at = m.at
            val values = m.values.toMutableMap()
            steps.forEachIndexed { i, step ->
                when (step) {
                    is Step.Go -> {
                        val goals = step.goals.mapValues { (k, g) -> resolve(g, k, m.turn, i) }
                        val d = step.duration?.let { millis(it, m.turn, i) } ?: 0L
                        val before = values.filterKeys { it in goals }
                        if (onMove(at, at + d, before, goals)) return false
                        values.putAll(goals)
                        at += d
                    }
                    is Step.Wait -> {
                        val d = millis(step.duration, m.turn, i)
                        if (onMove(at, at + d, emptyMap(), emptyMap())) return false
                        at += d
                    }
                    is Step.SetBase -> {
                        if (at > until) return false
                        onEvent(Event.SetBase(at, step.goals.mapValues { (k, g) -> resolve(g, k, m.turn, i) }))
                    }
                }
            }
            if (!run.program.repeat) {
                if (at <= until) { onEvent(Event.End(at)); return true }
                return false
            }
            // A turn that lasts nothing is refused at the writing; never loop on the spot
            if (at <= m.at) return true
            m = Mark(m.turn + 1, at, values)
        }
    }

    /** Where each setting the run holds is at [t]. */
    fun at(t: Long): Map<String, Moving> {
        val now = first().values.mapValues { Moving.still(it.value) }.toMutableMap()
        var found = false
        mark?.takeIf { it.at <= t }?.let { m -> m.values.forEach { (k, v) -> now[k] = Moving.still(v) } }
        play(t, onMove = { start, end, before, goals ->
            if (t < end) {
                goals.forEach { (k, goal) ->
                    val from = before[k] ?: now[k]?.to ?: baseAt(k)
                    now[k] = Moving(from, goal, if (end <= start) 1.0 else ((t - start).toDouble() / (end - start)).coerceIn(0.0, 1.0))
                }
                found = true
                true
            } else {
                goals.forEach { (k, goal) -> now[k] = Moving.still(goal) }
                false
            }
        }, onEvent = {})
        return now
    }

    /** What the run does after [after] up to [until], in order. */
    fun events(after: Long, until: Long): List<Event> {
        val out = mutableListOf<Event>()
        // Played again from a turn that starts no later than [after], so that nothing after it is missed
        if ((mark?.at ?: Long.MAX_VALUE) > after) mark = null
        play(until, onMove = { _, _, _, _ -> false }, onEvent = { if (it.at > after) out += it })
        return out
    }

    /** The instant of the next thing the run does after [after], null when it does nothing more within a year. */
    fun next(after: Long): Long? {
        // A loop that sets no base does nothing but move: nothing to apply, ever
        if (run.program.repeat && run.program.steps.none { it is Step.SetBase }) return null
        var window = MINUTE
        while (window <= YEAR) {
            events(after, after + window).firstOrNull()?.let { return it.at }
            window *= 16
        }
        return null
    }

    private companion object {
        const val MINUTE = 60_000L
        const val YEAR = 366L * 24 * 3600 * 1000
    }
}

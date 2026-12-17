package app.treelune.core.background

/**
 * The rules of the programs over a background's state (docs/design/tile-background.md, « Un
 * programme réserve les nombres qu'il déclare »), pure: each takes a state and gives the next.
 *
 * - The last launched takes the settings it holds; a run that held one of them waits, whole.
 * - Several waiting make a stack: the last put waiting resumes first, as soon as every setting it
 *   holds is free, never half of it; it resumes at its first step as it is written.
 * - A run that ends, is stopped or waits gives its settings back to their base values, at once:
 *   nothing moves that nobody wrote.
 *
 * [kinds] gives what each setting of the background is, null for one it no longer has: a line of a
 * program that sets one is left out when it is played.
 */
class BackgroundRuns(private val kinds: (String) -> BackgroundSettings.Kind?) {

    /** The base value of [key] in [state]: set, or its default. */
    fun base(state: BackgroundState, key: String): Setting =
        state.base[key] ?: kinds(key)?.let { BackgroundSettings.default(it) } ?: Setting.Number(0.0)

    /** The state the playbacks read base values from, the last one asked about. */
    private var current: BackgroundState = BackgroundState.EMPTY

    /** Each run played out, kept so that reading on later does not replay it from its start. */
    private val playbacks = HashMap<Run, Playback>()

    /** A run as what its playing depends on: not whether it waits, nor what of it is applied. */
    private fun played(run: Run) = run.copy(waiting = false, waitingOrder = 0L, launchedBy = null, doneUntil = 0L)

    private fun playback(state: BackgroundState, run: Run): Playback {
        current = state
        if (playbacks.size > 64) playbacks.keys.retainAll(state.runs.map { played(it) }.toSet())
        return playbacks.getOrPut(played(run)) { Playback(run) { base(current, it) } }
    }

    /** Where each setting of [keys] is at [t]: held by a run, where the run puts it; otherwise at its base value. */
    fun shown(state: BackgroundState, keys: Collection<String>, t: Long): Map<String, Moving> {
        val playing = state.runs.filter { !it.waiting }.associateWith { lazy { playback(state, it).at(t) } }
        return keys.associateWith { key ->
            val holder = state.holder(key)
            holder?.let { playing.getValue(it).value[key] } ?: Moving.still(base(state, key))
        }
    }

    /**
     * What the runs do up to [now] applied in order (base values set, runs ended, runs waiting
     * resumed), the events of one instant together: base values first, then the ends.
     */
    fun settle(state: BackgroundState, now: Long): BackgroundState {
        var s = state
        while (true) {
            val events = s.runs.filter { !it.waiting }.flatMap { run -> playback(s, run).events(run.doneUntil, now).map { run to it } }
            val at = events.minOfOrNull { it.second.at } ?: break
            val those = events.filter { it.second.at == at }
            those.forEach { (_, e) -> if (e is Playback.Event.SetBase) s = s.copy(base = s.base + e.values.filterKeys { kinds(it) != null }) }
            val ended = those.filter { it.second is Playback.Event.End }.map { it.first }.toSet()
            val done = those.map { it.first }.toSet()
            s = s.copy(runs = s.runs.filter { it !in ended }.map { if (it in done) it.copy(doneUntil = at) else it })
            if (ended.isNotEmpty()) s = resume(s, at)
        }
        return s.copy(settledAt = maxOf(s.settledAt, now))
    }

    /**
     * [given] launched at [now] (settled first): it takes its settings, starting from where they
     * show; a run of the same name stops first; a run that held one of them waits.
     */
    fun launch(state: BackgroundState, given: Program, now: Long, seed: Long, launchedBy: String?): BackgroundState {
        val settled = stop(settle(state, now), given.name, now, resumeOthers = false)
        // A line whose target the background does not have is left out, its waits and durations kept
        val program = given.keeping { kinds(it) != null }
        val held = program.held
        val from = shown(settled, held, now).mapValues { it.value.atProgress() }
        var order = (settled.runs.maxOfOrNull { it.waitingOrder } ?: 0L)
        val runs = settled.runs.map { run ->
            if (!run.waiting && run.program.held.any { it in held }) run.copy(waiting = true, waitingOrder = ++order) else run
        }
        return settled.copy(runs = runs + Run(program, now, from, seed, launchedBy = launchedBy))
    }

    /** The run named [name] stopped at [now], its settings back to their base values, those waiting resumed when they can. */
    fun stop(state: BackgroundState, name: String, now: Long, resumeOthers: Boolean = true): BackgroundState {
        val settled = settle(state, now)
        val left = settled.copy(runs = settled.runs.filter { it.program.name != name })
        return if (resumeOthers && left.runs.size != settled.runs.size) resume(left, now) else left
    }

    /** The runs waiting that can, resumed at [at], the last put waiting first. */
    private fun resume(state: BackgroundState, at: Long): BackgroundState {
        var s = state
        s.runs.filter { it.waiting }.sortedByDescending { it.waitingOrder }.forEach { waiting ->
            val busy = s.runs.filter { !it.waiting }.flatMap { it.program.held }.toSet()
            if (waiting.program.held.none { it in busy }) {
                val from = waiting.program.held.associateWith { base(s, it) }
                s = s.copy(runs = s.runs.map { if (it === waiting) it.copy(waiting = false, startedAt = at, from = from, resumed = true, doneUntil = at - 1) else it })
            }
        }
        return s
    }

    /** Base values set at once by hand, a Task or the AI. */
    fun setBase(state: BackgroundState, values: Map<String, Setting>, now: Long): BackgroundState =
        settle(state, now).let { it.copy(base = it.base + values) }

    /** The next instant something must be applied after [now], null when none: a base set, an end. */
    fun next(state: BackgroundState, now: Long): Long? =
        state.runs.filter { !it.waiting }.mapNotNull { playback(state, it).next(now) }.minOrNull()
}

/** Where a setting on its way stands, as a value; a place by its name stays the name at the end of the way. */
fun Moving.atProgress(): Setting = when {
    progress >= 1.0 -> to
    progress <= 0.0 -> from
    from is Setting.Number && to is Setting.Number -> Setting.Number(from.value + (to.value - from.value) * progress)
    from is Setting.Mix && to is Setting.Mix -> {
        val a = from.shares()
        val b = to.shares()
        Setting.Mix((a.keys + b.keys).associateWith { (a[it] ?: 0.0) + ((b[it] ?: 0.0) - (a[it] ?: 0.0)) * progress })
    }
    // A shortcut's worth depends on the surface: what stands between two is kept as the move, resolved where it is drawn
    else -> if (progress < 0.5) from else to
}

package app.treelune.tools.path

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.toFieldDefinition
import org.json.JSONArray
import org.json.JSONObject

/*
 * The Path's model (docs/TOOLS.md, « Path »): its grammar, which the config holds — the kinds
 * of stage, their states, marks and effects, the link types —, and its stages, which are entries,
 * each of its run, with its parent, its position, its links and its moves. Nothing computed is
 * stored: a stage's state comes from replaying its moves (PathReplay).
 */

/**
 * One move of a stage's journal: at [at], it went to [state]; fixed, without a field of its own.
 * The run's own moves are [START] and [END], on its root.
 */
data class Move(val at: Long, val state: String, val note: String? = null) {

    fun toJson(): JSONObject = JSONObject().put(AT, at).put(STATE, state).apply { note?.let { put(NOTE, it) } }

    companion object {
        const val AT = "at"
        const val STATE = "state"
        const val NOTE = "note"

        /** The move that opens a run, on its root. */
        const val START = "start"

        /** The move that closes a run, on its root. */
        const val END = "end"

        /** @throws IllegalArgumentException on a move without its instant or its state */
        fun fromJson(json: JSONObject): Move = Move(
            at = (json.opt(AT) as? Number)?.toLong() ?: throw IllegalArgumentException("a move without its instant: $json"),
            state = json.optString(STATE).takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException("a move without its state: $json"),
            note = json.optString(NOTE).takeIf { it.isNotEmpty() }
        )
    }
}

/** A link arriving on a stage, from the stage [from], of the Path's link type [type]. */
data class Link(val from: String, val type: String) {
    fun toJson(): JSONObject = JSONObject().put("from", from).put("type", type)
}

/**
 * A stage of a run, as the replay reads it.
 *
 * @property run The id of its run's root: a run is its root, the stage without a parent
 * @property parent The stage containing it; null for the root
 * @property position Its place among its parent's content, the order the rules read (`previous`)
 * @property fields Its values, of its kind's plan fields and fields to fill, by key
 * @property moves Its journal, in the order written
 * @property finalState The state it was frozen in when its run closed; null while it is open
 * @property plannedEnd On the root, the date its run closes at, which its rhythm set; null otherwise
 * @property awaiting On the root of an open run whose end came with `confirm`, since when it awaits
 *   validation; null otherwise
 * @property grammar On the root of a run done, what it keeps of the config it was judged with
 *   (PathGrammar.kept); null otherwise
 * @property frozen Whether its run is done: it changes no more, a config change leaving it as it is
 * @property icon Its own icon, drawn in place of its kind's; null for its kind's
 * @property createdAt When it was written
 * @property held The `record` states whose rule held when the judge last passed; none before its first pass
 */
data class Stage(
    val id: String,
    val run: String,
    val kind: String,
    val parent: String?,
    val position: Int,
    val name: String,
    val links: List<Link> = emptyList(),
    val fields: Map<String, Any?> = emptyMap(),
    val moves: List<Move> = emptyList(),
    val finalState: String? = null,
    val plannedEnd: Long? = null,
    val awaiting: Long? = null,
    val grammar: JSONObject? = null,
    val frozen: Boolean = false,
    val createdAt: Long = 0L,
    val icon: String? = null,
    val held: Set<String> = emptySet()
) {
    val isRoot: Boolean get() = parent == null

    /** On a root, the status of its run, as its journal says it at [now]. */
    fun status(now: Long = Long.MAX_VALUE): RunStatus = when {
        moves.any { it.state == Move.END && it.at <= now } -> RunStatus.DONE
        moves.none { it.state == Move.START && it.at <= now } -> RunStatus.PREPARED
        awaiting != null && awaiting <= now -> RunStatus.AWAITING
        else -> RunStatus.RUNNING
    }
}

/**
 * Where a run stands (docs/TOOLS.md, « Path »): prepared, its plan written and
 * nothing lived; running, one at most; awaiting its validation; done, its states frozen.
 */
enum class RunStatus(val key: String) { PREPARED("prepared"), RUNNING("running"), AWAITING("awaiting"), DONE("done") }

/** What a run that opens by itself starts from: a copy of the last one, an empty plan, or the next one prepared. */
enum class NextPlan(val key: String) { COPY("copy"), EMPTY("empty"), PREPARED("prepared") }

/**
 * How a state shows on a box: a colour of the icons' palette, filled or outlined, faded, and
 * [folded], a brick that holds others drawn as one box, on its tile and when its page opens, until
 * opened for the visit (`paint`, docs/TOOLS.md, « Path »).
 */
data class Paint(val color: String?, val fill: Boolean, val faded: Boolean, val folded: Boolean = false) {
    companion object {
        fun fromJson(json: JSONObject?): Paint? = json?.let {
            Paint(it.optString("color").takeIf { c -> c.isNotEmpty() }, it.optString("fill") == "full", it.optBoolean("faded", false), it.optBoolean("folded", false))
        }
    }
}

/**
 * A state of a kind (docs/TOOLS.md, « Path »). The state of a stage is the first of its kind's list that is
 * active: a [manual] or [record] state when the stage's last move bears its key; a state with a
 * rule ([whenRule], not [record]) when it holds; none of them, its kind's default ([Kind.defaultState]).
 *
 * @property noteIf When it may be noted, by anyone; noted always without it
 * @property record The rule is written once, by the Path's judge, as a real move, when it holds
 *   on a stage not in this state; never judged by the replay itself
 * @property closesRun On the root: the run closes when it is reached
 */
data class StateRule(
    val key: String,
    val name: String,
    val manual: Boolean,
    val whenRule: JSONObject?,
    val noteIf: JSONObject?,
    val record: Boolean,
    val closesRun: Boolean,
    val paint: Paint?,
    val notify: Boolean,
    val emitEvent: String?
) {
    /** Whether it is active through the stage's last move alone. */
    val byMove: Boolean get() = manual || record

    /** Whether the replay judges its rule: computed, not written by the judge. */
    val computed: Boolean get() = whenRule != null && !record
}

/** A mark of a kind: an indicator computed beside the state, top-down, never read by a state's rule. */
data class MarkRule(val key: String, val name: String, val whenRule: JSONObject, val paint: Paint?)

/**
 * An effect of a kind: when [on] becomes true on a stage of the kind, after a move, each stage of
 * the run [setFilters] keep (judged on `stages`, `self` being that stage) gets a virtual move to
 * [setState], at the same instant, never written.
 */
data class EffectRule(val on: JSONObject, val setFilters: JSONArray, val setState: String)

/**
 * A kind of stage (docs/TOOLS.md, « Path »): its fields in two lists, what it may contain, its states,
 * marks and effects.
 *
 * @property defaultState The key of the state a stage is in while no other is active; null for
 *   none. One of [states], noted or computed as any other
 */
data class Kind(
    val key: String,
    val name: String,
    val icon: String?,
    val contains: List<String>,
    val planFields: List<FieldDefinition>,
    val fillFields: List<FieldDefinition>,
    val states: List<StateRule>,
    val defaultState: String?,
    val marks: List<MarkRule>,
    val effects: List<EffectRule>,
    val readout: JSONObject?,
    val inParts: Boolean,
    val iconSize: app.treelune.core.drawing.diagram.DiagramIconSize = app.treelune.core.drawing.diagram.DiagramIconSize.DEFAULT,
    val showState: Boolean = false
) {
    val fields: List<FieldDefinition> get() = planFields + fillFields

    companion object {
        /** The setting by which its boxes write their state's name under their own. */
        const val SHOW_STATE = "show_state"
    }

    fun state(key: String): StateRule? = states.firstOrNull { it.key == key }
}

/** A link type: what its links mean comes only from the rules that read them; its arrows are drawn in its [stroke], a line of the diagram, and its [color], the theme's ink without one. */
data class LinkType(val key: String, val name: String, val stroke: app.treelune.core.drawing.diagram.DiagramLine, val color: app.treelune.core.themes.TagColor?)

/** How a run opens (the rhythm): by hand, at each unit of the calendar, or as soon as the one before closes. */
enum class Opens(val key: String) { MANUAL("manual"), SCHEDULED("scheduled"), CHAINED("chained") }

/**
 * A Path's grammar, its config read: the kinds, the root's among them, the link types, the rhythm.
 *
 * @property confirm At closing, the root's state is offered for validation rather than frozen
 * @property notifyValidation A notification is sent when a run starts awaiting its validation
 * @property opens How a run opens
 * @property schedule For runs opened on a schedule, its starts (the Schedule brick)
 * @property nextPlan What a run that opens by itself starts from
 * @property lasts How long a run lasts, in milliseconds; null for a run without a planned end.
 *   A run opened on a schedule lasts at most until the next start, which closes it
 */
data class PathGrammar(
    val kinds: List<Kind>,
    val rootKind: String,
    val linkTypes: List<LinkType>,
    val confirm: Boolean,
    val notifyValidation: Boolean = false,
    val opens: Opens = Opens.MANUAL,
    val schedule: app.treelune.core.utils.StoredSchedule = app.treelune.core.utils.StoredSchedule.None,
    val lasts: Long? = null,
    val nextPlan: NextPlan = NextPlan.COPY
) {
    fun kind(key: String): Kind? = kinds.firstOrNull { it.key == key }

    /**
     * Whether the states of today depend on those of before, so that a run's moves are replayed
     * one by one: an effect goes off when its condition becomes true, and a computed state's rule
     * that reads the stage's own state reads the one it had. Without either, the moves are all
     * there is to read, and the states are judged once.
     */
    val followsHistory: Boolean by lazy { kinds.any { kind -> kind.effects.isNotEmpty() || kind.states.any { it.computed && PathSelf.reads(it.whenRule, PathSelf.STATE) } } }

    /** For runs opened on a schedule, its first start after [after]; null otherwise, or when none is to come. */
    fun nextStart(after: Long): Long? = (schedule as? app.treelune.core.utils.StoredSchedule.Readable)?.takeIf { opens == Opens.SCHEDULED }
        ?.let { app.treelune.core.utils.ScheduleCalculator.calculateNextExecution(it.schedule.pattern, after) }

    /**
     * The planned end of a run opened at [at]: [at] plus its length, and for a run opened on a
     * schedule, the next start if it comes first; null when neither applies.
     */
    fun plannedEnd(at: Long): Long? = listOfNotNull(lasts?.let { at + it }, nextStart(at)).minOrNull()

    companion object {
        const val KINDS = "kinds"
        const val ROOT_KIND = "root_kind"
        const val LINK_TYPES = "link_types"
        const val CONFIRM = "confirm"
        const val NOTIFY_VALIDATION = "notify_validation"
        const val OPENS = "run_opens"
        const val LASTS = "run_lasts"
        const val NEXT_PLAN = "next_plan"

        /** On a kind, the key of its default state. */
        const val DEFAULT_STATE = "default_state"

        /** What a run done keeps of [config], which its stages are shown with from then on: its kinds, its root's kind, its link types. */
        fun kept(config: JSONObject): JSONObject = JSONObject().apply { listOf(KINDS, ROOT_KIND, LINK_TYPES).forEach { key -> config.opt(key)?.let { put(key, it) } } }

        /**
         * The grammar a config holds, read without judging it (PathCheck says what is wrong).
         *
         * @throws IllegalArgumentException on a part that does not read at all
         */
        fun fromJson(config: JSONObject): PathGrammar = PathGrammar(
            kinds = objects(config.optJSONArray(KINDS)).map { kind(it) },
            rootKind = config.optString(ROOT_KIND),
            linkTypes = objects(config.optJSONArray(LINK_TYPES)).map {
                LinkType(it.optString("key"), it.optString("name"),
                    app.treelune.core.drawing.diagram.DiagramLine.of(it.optString("stroke")) ?: app.treelune.core.drawing.diagram.DiagramLine.NORMAL,
                    app.treelune.core.themes.TagColor.entries.firstOrNull { c -> c.name == it.optString("color") })
            },
            confirm = config.optBoolean(CONFIRM, false),
            notifyValidation = config.optBoolean(NOTIFY_VALIDATION, false),
            opens = Opens.entries.firstOrNull { it.key == config.optString(OPENS) } ?: Opens.MANUAL,
            schedule = app.treelune.core.utils.StoredSchedule.of(config),
            lasts = (config.opt(LASTS) as? Number)?.toLong()?.takeIf { it > 0 },
            nextPlan = NextPlan.entries.firstOrNull { it.key == config.optString(NEXT_PLAN) } ?: NextPlan.COPY
        )

        private fun kind(json: JSONObject) = Kind(
            key = json.optString("key"),
            name = json.optString("name"),
            icon = json.optString("icon").takeIf { it.isNotEmpty() },
            contains = strings(json.optJSONArray("contains")),
            planFields = objects(json.optJSONArray("plan_fields")).map { it.toFieldDefinition() },
            fillFields = objects(json.optJSONArray("fill_fields")).map { it.toFieldDefinition() },
            states = objects(json.optJSONArray("states")).map { state ->
                StateRule(
                    key = state.optString("key"),
                    name = state.optString("name").ifEmpty { state.optString("key") },
                    manual = state.optBoolean("manual", false),
                    whenRule = state.optJSONObject("when"),
                    noteIf = state.optJSONObject("note_if"),
                    record = state.optBoolean("record", false),
                    closesRun = state.optBoolean("closes_run", false),
                    paint = Paint.fromJson(state.optJSONObject("paint")),
                    notify = state.optBoolean("notify", false),
                    emitEvent = app.treelune.core.fields.ReferenceTarget.referenceOf(state.opt("emit_event"))?.id
                )
            },
            defaultState = json.optString(DEFAULT_STATE).takeIf { it.isNotEmpty() },
            marks = objects(json.optJSONArray("marks")).map { mark ->
                MarkRule(mark.optString("key"), mark.optString("name").ifEmpty { mark.optString("key") }, mark.optJSONObject("when") ?: JSONObject(), Paint.fromJson(mark.optJSONObject("paint")))
            },
            effects = objects(json.optJSONArray("effects")).map { effect ->
                // The stages it gives a move to: a selection of the Path's own stages, its filters judged with self
                val set = effect.optJSONObject("set") ?: JSONObject()
                EffectRule(effect.optJSONObject("on") ?: JSONObject(), set.optJSONObject("stages")?.optJSONArray("filters") ?: JSONArray(), set.optString("state"))
            },
            readout = json.optJSONObject("readout"),
            inParts = json.optString("layout") == "parts",
            iconSize = app.treelune.core.drawing.diagram.DiagramIconSize.of(json.optString(app.treelune.core.drawing.diagram.DiagramIconSize.SETTING))
                ?: app.treelune.core.drawing.diagram.DiagramIconSize.DEFAULT,
            showState = json.optBoolean(Kind.SHOW_STATE, false)
        )

        private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array!!.optJSONObject(it) }
        private fun strings(array: JSONArray?): List<String> = (0 until (array?.length() ?: 0)).mapNotNull { array!!.optString(it).takeIf { s -> s.isNotEmpty() } }
    }
}

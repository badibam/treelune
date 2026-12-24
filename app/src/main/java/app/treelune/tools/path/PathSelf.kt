package app.treelune.tools.path

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.selection.TimeResolver
import app.treelune.core.terms.SelfTerms
import app.treelune.core.terms.Term
import org.json.JSONObject
import java.time.LocalDate

/**
 * What `self` reaches on the stage a rule judges (docs/TOOLS.md, « Path »): its facts (its id, name, kind,
 * parent, position, the stage before it, its siblings and content, its links of a type, its last
 * move and its date, its run's dates), its fields, and the state computed for it so far with its
 * `since`, the date of the move that gave it: none for a state its rule computes. A side `{"self": "…"}` of a comparison is read here with the type of what it is; met
 * inside a reading's filters or a date's `from`, it is put in its place as a written value before
 * the reading goes to the core, which never meets it (Term.SELF).
 */
object PathSelf {

    const val ID = "id"
    const val NAME = "name"
    const val KIND = "kind"
    const val PARENT = "parent"
    const val POSITION = "position"
    const val PREVIOUS = "previous"
    const val SIBLINGS = "siblings"
    const val CONTENT = "content"
    const val LINKS = "links"
    const val TYPE = "type"
    const val STATE = "state"
    const val SINCE = "since"
    const val LAST_MOVE = "last_move"
    const val LAST_MOVE_AT = "last_move_at"
    const val RUN_START = "run_start"
    const val RUN_END = "run_end"

    /** The keys of `self` that are not a field: a kind's field may not take one. */
    val RESERVED = setOf(ID, NAME, KIND, PARENT, POSITION, PREVIOUS, SIBLINGS, CONTENT, LINKS, STATE, SINCE, LAST_MOVE, LAST_MOVE_AT, RUN_START, RUN_END,
        PathRows.ANCESTORS, PathRows.MARKS, PathRows.RUN, PathRows.STATUS)

    /** A value of `self` and the field it is a value of, for the judge to compare it as. */
    data class Value(val value: Any?, val field: FieldDefinition)

    /** What `self` reads on one stage, the replay's state of it so far. */
    interface Of {
        val stage: Stage
        val kind: Kind
        fun previous(): Stage?
        fun siblings(): List<Stage>
        fun content(): List<Stage>
        /** Its last move, virtual ones included; null when it has none. */
        fun lastMove(): Move?
        /** Its state computed so far, with the date of the move that gave it, null without one; null before it is computed. */
        fun state(): Pair<String, Long?>?
        fun runStart(): Long?
        fun runEnd(): Long?
    }

    /**
     * The value of `self` [json] names on [of] (`{"self": "since"}`, `{"self": "links", "type": "required"}`).
     *
     * @throws IllegalArgumentException on a key `self` does not reach, in words
     */
    fun value(json: JSONObject, of: Of, text: (String) -> String): Value {
        val key = json.optString(Term.SELF)
        val raw: Any? = when (key) {
            ID -> of.stage.id
            NAME -> of.stage.name
            KIND -> of.stage.kind
            PARENT -> of.stage.parent
            POSITION -> of.stage.position
            PREVIOUS -> of.previous()?.id
            SIBLINGS -> of.siblings().map { it.id }
            CONTENT -> of.content().map { it.id }
            LINKS -> {
                val type = json.optString(TYPE).takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException(text("path_error_self_links_type"))
                of.stage.links.filter { it.type == type }.map { it.from }
            }
            STATE -> of.state()?.first
            SINCE -> of.state()?.second
            LAST_MOVE -> of.lastMove()?.state
            LAST_MOVE_AT -> of.lastMove()?.at
            RUN_START -> of.runStart()
            RUN_END -> of.runEnd()
            else -> of.stage.fields[key]
        }
        return Value(raw, fieldOf(key, of.kind, text))
    }

    /**
     * [json] with each `self` it holds put in its place, read on [of] (SelfTerms.substituted); a
     * relative date starting from a DATE field of the stage starts from that day's start in [calendar].
     *
     * @throws IllegalArgumentException on a key `self` does not reach, or a `from` or an `offset` the stage has no value for
     */
    fun substituted(json: Any?, of: Of, calendar: TimeResolver, text: (String) -> String): Any? =
        SelfTerms.substituted(json, { value(it, of, text).value }, { if (it is String) calendar.startOf(LocalDate.parse(it)) else it }) { key, offset -> text(if (offset) "path_error_self_offset" else "path_error_self_from").format(key) }

    /** Whether [json], a rule or any part of a kind, reads the fact [key] of `self`, anywhere in it. */
    fun reads(json: Any?, key: String): Boolean = when (json) {
        is JSONObject -> json.optString(Term.SELF) == key || json.keys().asSequence().any { reads(json.opt(it), key) }
        is org.json.JSONArray -> (0 until json.length()).any { reads(json.opt(it), key) }
        else -> false
    }

    /** The facts of a stage `self` reaches, in the order the screen offers them; links come once per link type. */
    private val FACTS = listOf(ID, NAME, KIND, PARENT, POSITION, PREVIOUS, SIBLINGS, CONTENT, STATE, SINCE, LAST_MOVE, LAST_MOVE_AT, RUN_START, RUN_END)

    /**
     * What `self` reaches on a stage of [kind], each value with its field named as the screen
     * shows it: the facts, the links of each of [linkTypes], the kind's fields. The declaration
     * of the core (SelfTerms.SelfKeys) the check, the phrase, the schema and the screen read.
     */
    fun keys(kind: Kind, linkTypes: List<LinkType>, text: (String) -> String): SelfTerms.SelfKeys = SelfTerms.SelfKeys(text("self_element"),
        FACTS.map { Term.Self(it) to fieldOf(it, kind, text) } +
            linkTypes.map { type -> Term.Self(LINKS, type.key) to choice(LINKS, emptyList(), label = text("phrase_links_of").format(text("self_$LINKS"), type.name)) } +
            kind.fields.map { Term.Self(it.name) to it })

    /**
     * The field the value of `self` [key] is a value of on a stage of [kind], known from the
     * grammar alone: what a rule is read against, named as the screen shows it.
     *
     * @throws IllegalArgumentException on a key `self` does not reach on that kind
     */
    fun fieldOf(key: String, kind: Kind, text: (String) -> String): FieldDefinition = when (key) {
        // A stage designates stages by their ids, compared as options: `id in self.links`
        ID, PARENT, PREVIOUS, SIBLINGS, CONTENT, LINKS -> choice(key, emptyList(), label = text("self_$key"))
        KIND -> choice(key, listOf(kind.key), labels = mapOf(kind.key to kind.name), label = text("self_$key"))
        STATE, LAST_MOVE -> choice(key, kind.states.map { it.key }, labels = kind.states.associate { it.key to it.name }, label = text("self_$key"))
        NAME -> field(key, FieldType.TEXT, text("self_$key"))
        POSITION -> field(key, FieldType.NUMERIC, text("self_$key"))
        SINCE, LAST_MOVE_AT, RUN_START, RUN_END -> field(key, FieldType.DATETIME, text("self_$key"))
        else -> kind.fields.firstOrNull { it.name == key } ?: throw IllegalArgumentException(text("path_error_self_unknown").format(key, kind.name))
    }

    /**
     * A choice among [options], named by [labels] (a state by its name), a key standing for its
     * own label without one; [multiple] for a list of them; the field called [label], its key by default.
     */
    fun choice(key: String, options: List<String>, multiple: Boolean = false, labels: Map<String, String> = emptyMap(), label: String = key) = FieldDefinition(key, label, null, FieldType.CHOICE, false,
        mapOf("options" to app.treelune.core.fields.ChoiceSettings.storedOptions(options, options.associateWith { labels[it] ?: it }, emptyMap())) + if (multiple) mapOf("multiple" to true) else emptyMap())

    private fun field(key: String, type: FieldType, label: String) = FieldDefinition(key, label, null, type, false, null)
}

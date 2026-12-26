package app.treelune.core.ai.enrichments

import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimePoint
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * A POINTER enrichment as stored in a message: a selection of the core (what it designates, and
 * what narrows its entries), and what of it goes to the AI. Stored as
 * `{"selection": …, "attach": {"config", "entries"}}`: the core reads the selection without
 * knowing the pointer.
 *
 * The two choices do not depend on each other. The selection's period and filters narrow the
 * entries whether they are attached or only mentioned: a mention of narrowed entries hands the
 * AI the query without running it. A relative date in them is resolved at each send, so an
 * routine's pointer rereads its period at every run.
 *
 * A variable is pointed at by its value at an instant (`at`, « now » when left out), the selection
 * then naming it alone, or by its series over a period, its view `series` in the selection.
 *
 * @property config Whether the target's config goes with the message, its schema with it; a variable's definition
 * @property entries Whether the designated entries go with the message, their schema with them; a variable's value, or its series'
 * @property at The instant a variable's value is read at, resolved at each send; null for anything else
 */
data class PointerConfig(
    val selection: EntrySelection,
    val config: Boolean = false,
    val entries: Boolean = false,
    val at: TimePoint? = null
) {
    val target: Reference get() = selection.target

    /** Neither config nor entries: the AI is told of the target and reads what it wants. */
    val isMention: Boolean get() = !config && !entries

    /** Whether what the target holds is narrowed: by a period, a value filter, or one of its views in place of its entries. */
    val narrowed: Boolean get() = selection.view != null || !selection.period.isEmpty || selection.filters.length() > 0

    /** Whether it points at a variable's value at an instant, not at its series. */
    val isValue: Boolean get() = target.kind == ReferenceKind.VARIABLE && selection.view == null

    /**
     * What the pointer cannot hold, in words ([text], the shared strings); null when it all fits: the
     * one check of whatever writes a pointer in a message, or sends it.
     */
    fun problem(text: (String) -> String): String? = when {
        target.kind !in TARGETS -> text("pointer_problem_target").format(target.kind.name)
        isValue -> if (target.field != null || !selection.period.isEmpty || selection.filters.length() > 0 || selection.fields != null || selection.ordered)
            text("pointer_problem_value") else null
        at != null -> text("pointer_problem_at")
        target.kind == ReferenceKind.VARIABLE && selection.period.start == null -> text("reading_error_series_start")
        else -> selection.problem(views = true, viewFields = true, text = text)
    }

    /** What READING takes to read the variable, called [name] now: its value at the instant, or its series as the selection narrows it, its dates as stored. */
    fun reading(name: String): Map<String, Any> = buildMap {
        put("variable", name)
        if (isValue) put("at", listOf(JsonUtils.toValue(at!!.toJson())!!))
        else {
            put("period", JsonUtils.toMap(selection.period.toJson()))
            if (selection.filters.length() > 0) put("filters", JsonUtils.toList(selection.filters))
            selection.fields?.let { put("fields", it) }
            putAll(selection.orderParams())
        }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("selection", selection.toJson())
        .apply { at?.let { put("at", it.toJson()) } }
        .put("attach", JSONObject().put("config", config).put("entries", entries))

    companion object {
        /** What a pointer of a message designates. */
        val TARGETS = setOf(ReferenceKind.ZONE, ReferenceKind.TOOL_INSTANCE, ReferenceKind.ENTRY, ReferenceKind.VARIABLE)

        /** @throws IllegalArgumentException on a period bound or an instant that does not read */
        fun fromJson(json: JSONObject, text: (String) -> String): PointerConfig {
            val attach = json.optJSONObject("attach") ?: JSONObject()
            val selection = EntrySelection.fromJson(json.getJSONObject("selection"), text)
            val value = selection.target.kind == ReferenceKind.VARIABLE && selection.view == null
            return PointerConfig(
                selection = selection,
                at = json.opt("at")?.takeIf { it != JSONObject.NULL }?.let { TimePoint.read(it, text) } ?: TimePoint.Now.takeIf { value },
                config = attach.optBoolean("config", false),
                entries = attach.optBoolean("entries", false)
            )
        }

        fun fromJson(json: String, text: (String) -> String): PointerConfig = fromJson(JSONObject(json), text)
    }
}

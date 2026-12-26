package app.treelune.core.ui.selectors

import app.treelune.core.ai.enrichments.PointerConfig
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimePoint
import org.json.JSONObject

/**
 * What the pointer selector holds while a pointer is built: the selection of entries (SelectionDraft)
 * and what is attached, a zone's or a tool's config and its entries. Narrowing the entries counts
 * whether they are attached or only mentioned.
 *
 * @property at The instant a variable's value is read at; null when its series is read over the draft's period
 */
data class PointerSelection(
    val draft: SelectionDraft = SelectionDraft(),
    val config: Boolean = false,
    val entries: Boolean = false,
    val at: TimePoint? = TimePoint.Now
) {
    /** A pointer can be made once a zone, a tool, one of its entries or a variable is reached; a variable's series needs a start. */
    val complete: Boolean get() = if (draft.level == ReferenceKind.VARIABLE) at != null || draft.period.start != null else draft.level in PointerConfig.TARGETS

    /** With [draft] in place of its own: another variable is read at its value now again. */
    fun with(draft: SelectionDraft): PointerSelection = copy(draft = draft, at = if (draft.variable?.id == this.draft.variable?.id) at else TimePoint.Now)

    /** The pointer to store: a selection of the core, its period apart from its conditions. */
    fun pointer(): PointerConfig =
        if (draft.level == ReferenceKind.VARIABLE && at != null) PointerConfig(EntrySelection(Reference(ReferenceKind.VARIABLE, draft.variable!!.id)), config, entries, at)
        else PointerConfig(selection = draft.selection(), config = config, entries = entries)

    fun toJson(): String = JSONObject()
        .put("draft", draft.toJson())
        .put("config", config)
        .put("entries", entries)
        .apply { at?.let { put("at", it.toJson()) } }
        .toString()

    companion object {
        fun fromJson(saved: String): PointerSelection {
            val json = JSONObject(saved)
            return PointerSelection(
                draft = SelectionDraft.fromJson(json.getJSONObject("draft")),
                config = json.getBoolean("config"),
                entries = json.getBoolean("entries"),
                // The selector's own state, written by toJson
                at = json.opt("at")?.let { TimePoint.read(it) { key -> key } }
            )
        }
    }
}

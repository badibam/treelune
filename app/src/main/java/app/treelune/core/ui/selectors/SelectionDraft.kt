package app.treelune.core.ui.selectors

import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import org.json.JSONArray
import org.json.JSONObject

/**
 * What SelectionPicker holds while a selection of entries is built: where the user went (a zone,
 * a tool in it), by name for the browser, and what narrows the entries.
 *
 * A zone takes a period, applied to each of its tools; a tool a period, conditions on its entries
 * and a choice of fields, which are a tool's own: they have no sense across the tools of a zone.
 * An entry, where its context takes one (a message's pointer), is that entry alone: nothing narrows it.
 * A variable, where its context takes one (a reading), stands for its series, its view
 * (Views.SERIES): a period and conditions, as a tool.
 *
 * @property view One of the tool's views read in place of its entries (core/views: a Study tool's
 *   cards), where its context reads views (a reading); null for its entries
 * @property filters Conditions put on each entry (Conditions), the period apart
 * @property fields The fields kept, all of them when null
 * @property sort The order of a tool's or a series' entries, empty until the picker writes its default
 * @property limit The first entries of that order kept, all of them when null
 */
data class SelectionDraft(
    val zone: Named? = null,
    val tool: Named? = null,
    val entry: Named? = null,
    val period: EntryPeriod = EntryPeriod(),
    val filters: JSONArray = JSONArray(),
    val fields: List<String>? = null,
    val variable: Named? = null,
    val sort: List<app.treelune.core.fields.SortKey> = emptyList(),
    val limit: Int? = null,
    val view: String? = null
) {
    /** The kind of the deepest place reached: the app until a zone is chosen. */
    val level: ReferenceKind get() = when {
        entry != null -> ReferenceKind.ENTRY
        variable != null -> ReferenceKind.VARIABLE
        tool != null -> ReferenceKind.TOOL_INSTANCE
        zone != null -> ReferenceKind.ZONE
        else -> ReferenceKind.APP
    }

    /** Where the picker stands, for its browser. */
    val path: ThingPath get() = if (isSelf) ThingPath() else ThingPath(zone, tool, entry, variable)

    /** Whether it reads the tool being configured itself (SelfTool), which no zone leads to. */
    val isSelf: Boolean get() = tool?.id == app.treelune.core.terms.Term.SELF_TOOL

    /** Whether the entries are narrowed, by a period or a condition. */
    val narrowed: Boolean get() = !period.isEmpty || filters.length() > 0

    /** Moved to [path] by the browser: going up or into another place leaves what they leave. */
    fun at(path: ThingPath): SelectionDraft = when {
        path.zone == null -> upTo(ReferenceKind.APP)
        // A variable's series: its conditions its own, kept only for the same variable
        path.variable != null -> if (path.variable == variable) this else SelectionDraft(zone = path.zone, variable = path.variable, period = period)
        path.tool == null -> if (path.zone == zone) upTo(ReferenceKind.ZONE) else intoZone(path.zone)
        path.tool == tool -> if (path.entry == null) copy(entry = null) else copy(entry = path.entry)
        else -> (if (path.zone == zone) this else intoZone(path.zone)).intoTool(path.tool).copy(entry = path.entry)
    }

    /** Into [zone]: the period stays, which a zone takes as well. */
    fun intoZone(zone: Named): SelectionDraft = SelectionDraft(zone = zone, period = period)

    /** Into [tool]: the period stays; its conditions, fields, order and view, a tool's own, start empty. */
    fun intoTool(tool: Named): SelectionDraft = copy(tool = tool, filters = JSONArray(), fields = null, sort = emptyList(), limit = null, view = null)

    /** Reading [view] of its tool, or its entries: its conditions and order, on other fields, start empty, as its period, which a view may refuse. */
    fun reading(view: String?): SelectionDraft = copy(view = view, filters = JSONArray(), fields = null, sort = emptyList(), limit = null, period = app.treelune.core.selection.EntryPeriod())

    /** Back up to the app, or to the zone: what the level left offered goes with it. */
    fun upTo(level: ReferenceKind): SelectionDraft = when (level) {
        ReferenceKind.APP -> SelectionDraft()
        ReferenceKind.ZONE -> SelectionDraft(zone = zone, period = period)
        ReferenceKind.TOOL_INSTANCE -> copy(entry = null)
        else -> this
    }

    /**
     * The selection of the core it stands for, on the zone or the tool reached.
     *
     * @throws IllegalStateException before a zone is reached
     */
    fun selection(): EntrySelection {
        val isTool = level == ReferenceKind.TOOL_INSTANCE
        if (level == ReferenceKind.VARIABLE) return EntrySelection(Reference(ReferenceKind.VARIABLE, variable!!.id), period, filters, fields = fields, sort = sort, limit = limit, view = app.treelune.core.views.Views.SERIES)
        // One entry is that entry: no period, no condition, all its fields
        if (level == ReferenceKind.ENTRY) return EntrySelection(Reference(ReferenceKind.ENTRY, entry!!.id))
        return EntrySelection(
            target = when (level) {
                ReferenceKind.TOOL_INSTANCE -> Reference(ReferenceKind.TOOL_INSTANCE, tool!!.id)
                ReferenceKind.ZONE -> Reference(ReferenceKind.ZONE, zone!!.id)
                else -> throw IllegalStateException("a selection needs a zone or a tool")
            },
            period = period,
            filters = if (isTool) filters else JSONArray(),
            fields = fields.takeIf { isTool },
            // A zone is narrowed by its period alone
            sort = if (isTool) sort else emptyList(),
            limit = limit.takeIf { isTool },
            view = view.takeIf { isTool }
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        zone?.let { put("zone", it.toJson()) }
        tool?.let { put("tool", it.toJson()) }
        entry?.let { put("entry", it.toJson()) }
        variable?.let { put("variable", it.toJson()) }
        put("period", period.toJson())
        put("filters", filters)
        fields?.let { put("fields", JSONArray(it)) }
        put("sort", app.treelune.core.fields.EntrySort.toJson(sort))
        limit?.let { put("limit", it) }
        view?.let { put("view", it) }
    }

    companion object {
        fun fromJson(json: JSONObject) = SelectionDraft(
            zone = json.optJSONObject("zone")?.let { Named.fromJson(it) },
            tool = json.optJSONObject("tool")?.let { Named.fromJson(it) },
            entry = json.optJSONObject("entry")?.let { Named.fromJson(it) },
            // The picker's own state, written by toJson: its dates read
            period = EntryPeriod.fromJson(json.getJSONObject("period")) { it },
            filters = json.getJSONArray("filters"),
            fields = json.optJSONArray("fields")?.let { a -> (0 until a.length()).map { a.getString(it) } },
            variable = json.optJSONObject("variable")?.let { Named.fromJson(it) },
            sort = json.optJSONArray("sort")?.let { app.treelune.core.fields.EntrySort.read(it) { key -> key } } ?: emptyList(),
            limit = json.optInt("limit", 0).takeIf { it > 0 },
            view = json.optString("view").takeIf { it.isNotEmpty() }
        )

        /** The tool being configured itself, by its [view]; a stored [selection] of it to edit again. */
        fun ofSelf(view: String?, label: String, selection: EntrySelection? = null) = SelectionDraft(
            tool = Named(app.treelune.core.terms.Term.SELF_TOOL, label),
            period = selection?.period ?: EntryPeriod(),
            filters = selection?.filters ?: JSONArray(),
            fields = selection?.fields,
            sort = selection?.sort ?: emptyList(),
            limit = selection?.limit,
            view = view
        )

        /** A stored [selection] to edit again, the places of [path] named as they are now. */
        fun of(selection: EntrySelection, path: ThingPath) = SelectionDraft(
            zone = path.zone,
            tool = path.tool,
            entry = path.entry,
            period = selection.period,
            filters = selection.filters,
            fields = selection.fields,
            variable = path.variable,
            sort = selection.sort,
            limit = selection.limit,
            // A variable's series is its only view, said by the variable chosen
            view = selection.view.takeIf { path.tool != null }
        )
    }
}

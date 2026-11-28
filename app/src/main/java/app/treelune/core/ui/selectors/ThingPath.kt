package app.treelune.core.ui.selectors

import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import org.json.JSONObject

/** A zone, a tool, a variable or an entry the browser went through: its id, its name as shown, a tool's type. */
data class Named(val id: String, val name: String, val tooltype: String? = null) {

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).apply { tooltype?.let { put("tooltype", it) } }

    companion object {
        fun fromJson(json: JSONObject) = Named(json.getString("id"), json.getString("name"), json.optString("tooltype").takeIf { it.isNotEmpty() })
    }
}

/**
 * Where the input of a thing stands (ThingBrowser): the app, a zone, a tool or a variable in it, an
 * entry of that tool, one of that entry's fields (its path as id, its label as name); or beside its
 * tools an event, a Task, a routine, a readout ([beside], of [besideKind]). The thing designated is
 * the deepest one reached.
 */
data class ThingPath(val zone: Named? = null, val tool: Named? = null, val entry: Named? = null, val variable: Named? = null, val field: Named? = null,
                     val event: Named? = null, val beside: Named? = null, val besideKind: ReferenceKind? = null) {

    init {
        require(tool == null || zone != null) { "a tool is reached through its zone" }
        require(entry == null || tool != null) { "an entry is reached through its tool" }
        require(field == null || entry != null) { "a field is reached through its entry" }
        require(variable == null || (zone != null && tool == null)) { "a variable is reached through its zone, beside its tools" }
        require(event == null || (zone != null && tool == null && variable == null)) { "an event is reached through its zone, beside its tools" }
        require(beside == null || (zone != null && tool == null && variable == null && event == null && besideKind in setOf(ReferenceKind.TASK, ReferenceKind.ROUTINE, ReferenceKind.READOUT))) {
            "a Task, a routine or a readout is reached through its zone, beside its tools"
        }
    }

    /** The kind of the deepest thing reached. */
    val kind: ReferenceKind get() = when {
        entry != null -> ReferenceKind.ENTRY
        beside != null -> besideKind!!
        variable != null -> ReferenceKind.VARIABLE
        event != null -> ReferenceKind.EVENT
        tool != null -> ReferenceKind.TOOL_INSTANCE
        zone != null -> ReferenceKind.ZONE
        else -> ReferenceKind.APP
    }

    /** The deepest thing reached, as a reference stores it. */
    val reference: Reference get() = when (kind) {
        ReferenceKind.APP -> Reference(ReferenceKind.APP, null)
        ReferenceKind.ZONE -> Reference(ReferenceKind.ZONE, zone!!.id)
        ReferenceKind.TOOL_INSTANCE -> Reference(ReferenceKind.TOOL_INSTANCE, tool!!.id)
        ReferenceKind.ENTRY -> Reference(ReferenceKind.ENTRY, entry!!.id, this.field?.id)
        ReferenceKind.VARIABLE -> Reference(ReferenceKind.VARIABLE, variable!!.id)
        ReferenceKind.EVENT -> Reference(ReferenceKind.EVENT, event!!.id)
        ReferenceKind.TASK, ReferenceKind.ROUTINE, ReferenceKind.READOUT -> Reference(kind, beside!!.id)
        // A view's row is never browsed to
        ReferenceKind.ROW -> throw IllegalStateException("a browser never stands on a row")
    }

    /** Back up to [kind]: what lies below it is left. */
    fun upTo(kind: ReferenceKind): ThingPath = when (kind) {
        ReferenceKind.APP -> ThingPath()
        ReferenceKind.ZONE -> ThingPath(zone)
        ReferenceKind.TOOL_INSTANCE -> ThingPath(zone, tool)
        ReferenceKind.ENTRY -> copy(field = null)
        ReferenceKind.VARIABLE, ReferenceKind.EVENT, ReferenceKind.ROW, ReferenceKind.TASK, ReferenceKind.ROUTINE, ReferenceKind.READOUT -> this
    }

    fun toJson(): String = JSONObject().apply {
        zone?.let { put("zone", it.toJson()) }
        tool?.let { put("tool", it.toJson()) }
        entry?.let { put("entry", it.toJson()) }
        variable?.let { put("variable", it.toJson()) }
        event?.let { put("event", it.toJson()) }
        field?.let { put("field", it.toJson()) }
        beside?.let { put("beside", it.toJson()); put("beside_kind", besideKind!!.name) }
    }.toString()

    companion object {
        fun fromJson(saved: String): ThingPath {
            val json = JSONObject(saved)
            fun named(key: String) = json.optJSONObject(key)?.let { Named.fromJson(it) }
            return ThingPath(named("zone"), named("tool"), named("entry"), named("variable"), named("field"), named("event"),
                named("beside"), json.optString("beside_kind").takeIf { it.isNotEmpty() }?.let { ReferenceKind.valueOf(it) })
        }
    }
}

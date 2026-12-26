package app.treelune.core.navigation

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolRequests
import app.treelune.core.ui.UI

/**
 * Opens what [thing] designates, over the place on display, so that one back returns to it (a
 * schema's box, a brick's reference); says why when it cannot. An event and a readout have no page
 * of their own: the zone that holds them. The app itself opens nothing.
 */
suspend fun openThing(thing: Reference, context: Context) {
    val id = thing.id ?: return

    /** Reads the thing by [operation] and hands [open] the id [key] names in its [result]: the zone, or the tool, that holds it. */
    suspend fun through(operation: String, param: String, result: String, key: String = "zone_id", open: (String) -> Unit) {
        val read = Coordinator(context).processUserAction(operation, mapOf(param to id))
        val holder = (read.data?.get(result) as? Map<*, *>)?.get(key) as? String
        if (holder != null) open(holder) else UI.Toast(read.error ?: Strings.`for`(context = context).shared("pointer_target_deleted"))
    }
    when (thing.kind) {
        ReferenceKind.APP -> Unit
        ReferenceKind.ZONE -> Navigator.open(Place.Zone(id))
        ReferenceKind.TOOL_INSTANCE -> ToolRequests.open(id)
        ReferenceKind.ENTRY -> through("tool_data.get_single", "entry_id", "entry", "tool_instance_id") { ToolRequests.open(it, id) }
        // A view's row: the tool whose view gives it, opened there as its type understands it
        ReferenceKind.ROW -> ToolRequests.open(id, OpenAt.Row(thing.view!!, thing.row!!))
        ReferenceKind.VARIABLE -> through("variables.get", "variable_id", "variable") { Navigator.open(Place.Variable(it, id)) }
        ReferenceKind.TASK -> through("tasks.get", "task_id", "task") { Navigator.open(Place.Task(id, it)) }
        ReferenceKind.ROUTINE -> through("routines.get", "routine_id", "routine") { Navigator.open(Place.Routine(id, it)) }
        ReferenceKind.EVENT -> through("events.get", "event_id", "event") { Navigator.open(Place.Zone(it)) }
        ReferenceKind.READOUT -> through("readouts.get", "readout_id", "readout") { Navigator.open(Place.Zone(it)) }
    }
}

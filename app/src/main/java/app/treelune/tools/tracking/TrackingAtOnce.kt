package app.treelune.tools.tracking

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction
import org.json.JSONObject

/**
 * A tracking's gestures outside the app's screens (ToolTypeContract.gestureNow, playAtOnce): its
 * first shortcut's « + » when it opens nothing (TrackingGestures.addOpens) — a number of a fixed
 * value or an occurrence saved at once, a stopwatch started, or stopped when it runs —, written
 * as the tile writes it (TrackingActions.shortcutAdd).
 */
object TrackingAtOnce {

    /** The « + » of the first shortcut as it shows now: « stop » while its stopwatch runs. */
    suspend fun now(tool: ToolInstance, name: String, context: Context): ButtonAction? {
        val config = JSONObject(tool.config_json)
        val gesture = TrackingGestures.of(config, context).firstOrNull { it.name == name } ?: return null
        if (name != TrackingGestures.SHORTCUT_ADD || TrackingKind.of(config) != TrackingKind.TIMER) return gesture.action
        val first = TrackingConfig.shortcuts(config).first()
        return if (running(tool.id, first.name, context) != null) ButtonAction.STOP else ButtonAction.START
    }

    /** The first shortcut's « + » played, which opens nothing; what it did said in a sentence. */
    suspend fun play(tool: ToolInstance, name: String, context: Context): String {
        val config = JSONObject(tool.config_json)
        val s = Strings.`for`(tool = "tracking", context = context)
        val kind = TrackingKind.of(config)
        val first = TrackingConfig.shortcuts(config).firstOrNull()
        check(name == TrackingGestures.SHORTCUT_ADD && first != null && TrackingGestures.addOpens(kind, first) == false) { s.tool("gesture_gone") }
        val coordinator = Coordinator(context)
        val extra = TrackingConfig.extraOf(config, first)
        suspend fun create(value: Any?, unit: String?): String {
            val result = coordinator.processUserAction("tool_data.create",
                TrackingConfig.createParams(tool.id, first.name, System.currentTimeMillis(), value, unit, extra))
            check(result.isSuccess) { result.error ?: s.tool("error_entry_saving") }
            return result.data?.get("id") as String
        }
        return when (kind) {
            TrackingKind.NUMERIC, TrackingKind.OCCURRENCE -> {
                create(first.value.takeIf { kind == TrackingKind.NUMERIC }, first.unit.takeIf { kind == TrackingKind.NUMERIC })
                s.tool("gesture_noted").format(first.name)
            }
            TrackingKind.TIMER -> {
                val going = running(tool.id, first.name, context)
                // Starting one stops the one running: the service keeps that rule (TrackingStopwatch)
                val id = going ?: create(null, null)
                val result = coordinator.processUserAction(if (going != null) "tool_data.stop_duration" else "tool_data.start_duration",
                    mapOf("id" to id, "container" to "data", "field" to "value"))
                check(result.isSuccess) { result.error ?: s.tool(if (going != null) "error_entry_update_failed" else "error_entry_saving") }
                s.tool(if (going != null) "gesture_timer_stopped" else "gesture_timer_started").format(first.name)
            }
            else -> error(s.tool("gesture_gone"))
        }
    }

    /** The id of [tool]'s entry named [name] whose stopwatch runs, null for none. */
    private suspend fun running(toolId: String, name: String, context: Context): String? {
        val result = Coordinator(context).processUserAction("tool_data.get", mapOf("tool_instance_id" to toolId, "running" to true))
        check(result.isSuccess) { result.error ?: "tool_data.get" }
        return (result.data?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().firstOrNull { it["name"] == name }?.get("id") as? String
    }
}

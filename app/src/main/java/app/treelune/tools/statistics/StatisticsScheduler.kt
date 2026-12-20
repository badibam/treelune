package app.treelune.tools.statistics

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.tools.ToolScheduler
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.LogManager
import org.json.JSONObject

/**
 * The experiments of every Statistics tool, at each tick of the app: the draw of the day made and
 * told at its hour, at the waking the same day when the phone was off, never for a day gone; the
 * verdicts of those over.
 */
object StatisticsScheduler : ToolScheduler {

    override suspend fun checkScheduled(context: Context) = each(context) { it.settle(System.currentTimeMillis()) }

    /** The next draw of a day, which a Task may listen to: told on time. */
    override suspend fun nextAction(context: Context): Long? {
        val next = mutableListOf<Long>()
        each(context) { experiments -> experiments.nextDraw(System.currentTimeMillis())?.let { next += it } }
        return next.minOrNull()
    }

    private suspend fun each(context: Context, act: suspend (Experiments) -> Unit) {
        val tools = Coordinator(context).processUserAction("tools.list_all", mapOf("include_config" to true))
        if (!tools.isSuccess) {
            LogManager.service("StatisticsScheduler: tools not read: ${tools.error}", "ERROR")
            return
        }
        (tools.data?.get("tool_instances") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().filter { it["tooltype"] == "statistics" }.forEach { tool ->
            try {
                @Suppress("UNCHECKED_CAST")
                val config: JSONObject = JsonUtils.toJSONObject(tool["config"] as Map<String, Any?>)
                act(Experiments(context, tool["id"] as String, config))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogManager.service("StatisticsScheduler: tool ${tool["id"]} not handled: ${e.message}", "ERROR", e)
            }
        }
    }
}

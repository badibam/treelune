package app.treelune.core.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.treelune.core.ai.orchestration.AIOrchestrator
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.utils.LogManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The widget of pieces as Android sees it (res/xml/widget_info.xml): drawn when the launcher asks,
 * when it gives a new size, at the start of the app's day (Widgets.ACTION_DAY); its row deleted
 * when it leaves the home screen.
 */
class WidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Widgets.ACTION_DAY) async { Widgets.drawAll(context) } else super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = async { Widgets.draw(context, ids.toList()) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = async { Widgets.draw(context, listOf(id)) }

    override fun onDeleted(context: Context, ids: IntArray) = async {
        val coordinator = Coordinator(context)
        ids.forEach { id ->
            val result = coordinator.processUserAction("widgets.delete", mapOf(WidgetService.ID to id))
            if (!result.isSuccess) LogManager.ui("Widget $id: its row not deleted: ${result.error}", "ERROR")
        }
    }

    /** [work] run while the broadcast holds the process. */
    private fun async(work: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                work()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogManager.ui("Widget: ${e.message}", "ERROR", e)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * A gesture of a widget's piece that opens nothing (Gesture.opens false), played without opening
 * the app, through the dispatcher: a Tracking's « + » that notes at once, a Task run, a routine run.
 * What it did, or why it failed, is said in a toast; the widgets are drawn again after.
 */
class WidgetGestureReceiver : android.content.BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val thingId = intent.getStringExtra(EXTRA_THING) ?: return
        val gesture = intent.getStringExtra(EXTRA_GESTURE) ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            val said = try {
                play(context, thingId, gesture)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                e.message ?: Strings.`for`(context = context).shared("error_operation_failed")
            }
            Handler(Looper.getMainLooper()).post { Toast.makeText(context, said, Toast.LENGTH_SHORT).show() }
            try {
                Widgets.drawAll(context)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogManager.ui("Widgets not drawn after a gesture: ${e.message}", "ERROR", e)
            } finally {
                pending.finish()
            }
        }
    }

    /** [gesture] of [thingId] played: what it did in a sentence; a failure throws, its message the one said. */
    private suspend fun play(context: Context, thingId: String, gesture: String): String {
        val s = Strings.`for`(context = context)
        val database = AppDatabase.getDatabase(context)
        database.toolInstanceDao().getToolInstanceById(thingId)?.let { tool ->
            val type = checkNotNull(ToolTypeManager.getToolType(tool.tooltype)) { "No tool type '${tool.tooltype}'" }
            return type.playAtOnce(tool, gesture, context)
        }
        val coordinator = Coordinator(context)
        if (database.taskDao().get(thingId) != null) {
            val result = coordinator.processUserAction("tasks.run", mapOf("task_id" to thingId))
            check(result.isSuccess) { result.error ?: s.shared("error_operation_failed") }
            return s.shared("task_run_started")
        }
        if (database.aiDao().getRoutineById(thingId) != null) {
            // Set up here when no screen did, as the scheduler's alarm does (CoreScheduler.tick)
            AIOrchestrator.initialize(context)
            val result = coordinator.processUserAction("routines.execute_manual", mapOf("routine_id" to thingId))
            check(result.isSuccess) { result.error ?: s.shared("error_operation_failed") }
            return s.shared("routine_execution_triggered")
        }
        error(s.shared("widget_piece_gone"))
    }

    companion object {
        const val EXTRA_THING = "thing_id"
        const val EXTRA_GESTURE = "gesture"
    }
}

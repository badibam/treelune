package app.treelune.core.tasks.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import app.treelune.core.commands.CommandStatus
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.navigation.Navigator
import app.treelune.core.navigation.Place
import app.treelune.core.strings.Strings
import app.treelune.core.tasks.TaskRun
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.pageScroll
import app.treelune.core.utils.FormatUtils
import kotlinx.coroutines.launch

/**
 * One run of a Task (Place.TaskRun): when and why it started, where it stands, then each step
 * reached — what it did, the values an API gave, the entry it created, why it failed, the start
 * of the raw answer. Opening it reads its end; a run going on or waiting can be cancelled, a
 * failed one resumed at the step that failed.
 *
 * @param onTaskName Names its Task in the breadcrumb, opened from a notification with nothing under it
 */
@Composable
fun TaskRunScreen(place: Place.TaskRun, onTaskName: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    var run by remember { mutableStateOf<Map<*, *>?>(null) }

    suspend fun load() {
        val result = coordinator.processUserAction("tasks.get_run", mapOf("run_id" to place.runId))
        if (result.status != CommandStatus.SUCCESS) {
            UI.Toast(result.error ?: s.shared("error_unknown"), Duration.LONG)
            Navigator.drop(place)
            return
        }
        run = result.data?.get("run") as Map<*, *>
    }
    LaunchedEffect(place.runId) {
        coordinator.processUserAction("tasks.seen", mapOf("run_id" to place.runId))
        (coordinator.processUserAction("tasks.get", mapOf("task_id" to place.taskId)).data?.get("task") as? Map<*, *>)
            ?.let { onTaskName(app.treelune.core.tasks.Task.fromResult(it).name) }
        load()
        // Its start and end say ZonesChanged, each step and each asking of its job TaskRunChanged
        app.treelune.core.utils.DataChangeNotifier.changes.collect {
            if (it is app.treelune.core.utils.DataChangeEvent.ZonesChanged
                || (it is app.treelune.core.utils.DataChangeEvent.TaskRunChanged && it.runId == place.runId)) load()
        }
    }
    // The clock the relative times are read on, each second while the run goes on: the next
    // asking of its job counts down
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ended = (run?.get("state") as? String)?.let { TaskRun.State.of(it).ended } ?: false
    LaunchedEffect(ended) {
        while (!ended) {
            kotlinx.coroutines.delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val shown = run ?: run {
        UI.Text(s.shared("message_loading"), TextType.BODY, fillMaxWidth = true, textAlign = TextAlign.Center)
        return
    }
    val state = TaskRun.State.of(shown["state"] as String)

    Column(
        modifier = Modifier.fillMaxWidth().pageScroll().padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(
            title = stateLabel(state, s),
            subtitle = listOf(
                FormatUtils.formatRelativeTime((shown["started_at"] as Number).toLong(), context),
                s.shared("task_trigger_${shown["trigger"]}")
            ).joinToString(" · "),
            icon = null,
            leftButton = app.treelune.core.ui.ButtonAction.BACK,
            rightButton = null,
            onLeftClick = onBack,
            onRightClick = { }
        )
        (shown["condition_said"] as? String)?.let { UI.Text(s.shared("task_run_end_condition").format(it), TextType.BODY) }
        key(now) {
            (shown["next_poll_at"] as? Number)?.let { UI.Text(s.shared("task_run_next_poll").format(FormatUtils.formatRelativeTime(it.toLong(), context)), TextType.CAPTION) }
            (shown["last_poll_at"] as? Number)?.let { UI.Text(s.shared("task_run_last_poll").format(FormatUtils.formatRelativeTimePast(it.toLong(), context)), TextType.CAPTION) }
        }
        (shown["last_poll_error"] as? String)?.let { UI.Text(s.shared("task_run_last_poll_error").format(it), TextType.CAPTION) }
        if (!state.ended) UI.Button(type = ButtonType.DANGER, onClick = {
            scope.launch { coordinator.processUserAction("tasks.cancel", mapOf("run_id" to place.runId)); load() }
        }) { UI.Text(s.shared("task_run_cancel"), TextType.BODY) }
        // Failed: it goes on from the step that failed, with what the steps before it gave (TaskRunner.resume)
        if (state == app.treelune.core.tasks.TaskRun.State.FAILED) UI.Button(type = ButtonType.PRIMARY, onClick = {
            scope.launch {
                val resumed = coordinator.processUserAction("tasks.resume", mapOf("run_id" to place.runId))
                if (!resumed.isSuccess) UI.Toast(resumed.error ?: s.shared("error_unknown"))
                load()
            }
        }) { UI.Text(s.shared("task_run_resume"), TextType.BODY) }

        (shown["results"] as List<*>).filterIsInstance<Map<*, *>>().forEachIndexed { index, result ->
            UI.Card(type = CardType.DEFAULT, size = Size.M) {
                Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    UI.Text(s.shared("task_step_line").format(index + 1, result["summary"]), TextType.STRONG)
                    (result["values"] as? Map<*, *>)?.forEach { (name, value) ->
                        // An object made (its type said by the step's result), read through the JSON reader
                        if ((result["types"] as? Map<*, *>)?.get(name) == app.treelune.core.apis.ApiSettings.OBJECT && value is Map<*, *>) {
                            UI.Text(name.toString(), TextType.LABEL)
                            app.treelune.core.ui.components.JsonReader(org.json.JSONObject(value), open = false)
                        } else UI.Text(s.shared("label_value").format(name, value), TextType.BODY)
                    }
                    // What was drawn at random, which the run keeps
                    (result["drawn"] as? Map<*, *>)?.forEach { (name, value) -> UI.Text(s.shared("task_run_drawn").format(name, value), TextType.CAPTION) }
                    (result["entry_id"] as? String)?.let { UI.Text(s.shared("task_run_entry_created"), TextType.CAPTION) }
                    (result["skipped"] as? String)?.let { UI.Text(it, TextType.CAPTION) }
                    (result["stopped"] as? String)?.let { UI.Text(it, TextType.CAPTION) }
                    (result["repeated"] as? Number)?.let { UI.Text(s.shared("task_run_repeated").format(it.toInt()), TextType.CAPTION) }
                    (result["error"] as? String)?.let { UI.Text(it, TextType.ERROR) }
                    (result["raw"] as? String)?.let { raw ->
                        UI.Text(s.shared("api_try_raw"), TextType.LABEL)
                        // An empty answer is said, not left as a blank under its label; an API
                        // answers JSON, read through the JSON reader (one that does not read shows as it is)
                        if (raw.isEmpty()) UI.Text(s.shared("api_raw_empty"), TextType.CAPTION)
                        else app.treelune.core.ui.components.JsonReader(raw, open = false)
                    }
                }
            }
        }
    }
}

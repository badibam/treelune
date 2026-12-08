package app.treelune.tools.questionnaire.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.fields.formatValue
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolTile
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.TileLine
import app.treelune.core.ui.components.TileGrid
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.DateTimeFormatter
import app.treelune.core.utils.FormatUtils
import app.treelune.core.utils.LogManager
import app.treelune.core.utils.ScheduleCalculator
import app.treelune.core.utils.StoredSchedule
import app.treelune.tools.questionnaire.QuestionnaireToolType
import org.json.JSONObject

/** What the tile reads of the entries: those to fill, from the oldest ([oldestToFill] the first's id), and the last one filled. */
private data class Passings(val toFill: List<Long>, val oldestToFill: String?, val lastFilled: QuestionnaireEntry?)

/**
 * A questionnaire's tile. The summary counts the entries to fill and says when the oldest was
 * planned, which a touch on the tile opens; with none to fill it is up to date, and gives the next
 * one when it is planned, else the last one filled. The body is the answers of the last entry
 * filled, one per line, each question and its answer in the questions' order: all of them in FULL.
 */
@Composable
fun rememberQuestionnaireTile(tool: ToolInstance, open: (app.treelune.core.tools.OpenAt) -> Unit): ToolTile {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "questionnaire", context = context) }
    val config = remember(tool.config_json) { JSONObject(tool.config_json) }
    val questions = remember(config) { config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList() }

    var passings by app.treelune.core.ui.rememberShown<Passings?>("tile:${tool.id}:passings") { null }
    var version by remember { mutableIntStateOf(0) }

    LaunchedEffect(tool.id, version) {
        val result = coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to tool.id))
        if (!result.isSuccess) {
            LogManager.ui("Questionnaire tile ${tool.id}: entries not read: ${result.error}", "ERROR")
            return@LaunchedEffect
        }
        val entries = (result.data?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { e ->
            QuestionnaireEntry(
                id = e["id"] as String,
                timestamp = (e["timestamp"] as Number).toLong(),
                status = (e["state"] as? Map<*, *>)?.get(QuestionnaireToolType.STATUS) as? String ?: "",
                answers = (e["extra"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
            )
        }
        val toFill = entries.filter { it.status == QuestionnaireToolType.Status.TO_FILL }.sortedBy { it.timestamp }
        passings = Passings(
            toFill = toFill.map { it.timestamp },
            oldestToFill = toFill.firstOrNull()?.id,
            lastFilled = entries.filter { it.status == QuestionnaireToolType.Status.FILLED }.maxByOrNull { it.timestamp }
        )
    }
    LaunchedEffect(tool.id) {
        DataChangeNotifier.changes.collect { event -> if (event is DataChangeEvent.ToolDataChanged && event.toolInstanceId == tool.id) version++ }
    }

    return remember(tool.id, config.toString()) {
        object : ToolTile {
            // Under its icon: the passings to fill, none when it is up to date
            @Composable
            override fun Value(): String? = passings?.toFill?.size?.takeIf { it > 0 }?.toString()

            @Composable
            override fun Summary() {
                val loaded = passings ?: return
                val (first, second) = if (loaded.toFill.isNotEmpty()) {
                    s.tool("tile_to_fill").format(loaded.toFill.size.toString()) to FormatUtils.formatRelativeTimeShort(loaded.toFill.first(), context)
                } else {
                    val next = (StoredSchedule.of(config) as? StoredSchedule.Readable)
                        ?.takeIf { config.optBoolean("enabled", true) }
                        ?.let { ScheduleCalculator.calculateNextExecution(it.schedule.pattern, System.currentTimeMillis()) }
                    s.tool("tile_up_to_date") to when {
                        next != null -> s.tool("tile_next").format(DateTimeFormatter.formatForDisplay(next, context))
                        loaded.lastFilled != null -> s.tool("tile_last").format(FormatUtils.formatRelativeTimeShort(loaded.lastFilled.timestamp, context))
                        else -> s.tool("history_empty")
                    }
                }
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                    UI.Text(first, TextType.BODY, maxLines = 1)
                    UI.Text(second, TextType.CAPTION, maxLines = 1)
                }
            }

            // Its one gesture, fill: the oldest entry waiting, else a passing on demand

            @Composable
            override fun Gesture(name: String): app.treelune.core.gestures.GesturePlay? {
                val loaded = passings ?: return null
                return app.treelune.core.gestures.GesturePlay(app.treelune.core.ui.ButtonAction.FILL) {
                    open(loaded.oldestToFill?.let { app.treelune.core.tools.OpenAt.Entry(it) } ?: app.treelune.core.tools.OpenAt.New)
                }
            }

            @Composable
            override fun Body(room: app.treelune.core.look.TileSize.Room) {
                val answers = passings?.lastFilled?.answers ?: return
                TileGrid(room, questions) { question ->
                    // The answer under its question: on the right, a long one would leave the question no room
                    TileLine(
                        question.displayName,
                        secondary = answers[question.name]?.let { question.formatValue(it, context) } ?: s.shared("label_no_value")
                    )
                }
            }
        }
    }
}

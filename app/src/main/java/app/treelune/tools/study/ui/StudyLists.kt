package app.treelune.tools.study.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import app.treelune.core.ui.pageScroll
import app.treelune.core.utils.DateUtils
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.study.StudyDeck
import app.treelune.tools.study.StudyJournal
import app.treelune.tools.study.StudyQuestions
import app.treelune.tools.study.StudyService
import app.treelune.tools.study.StudySource
import kotlinx.coroutines.launch
import org.json.JSONObject

/** How many entries a page of the list shows. */
private const val PAGE = 30

/** An entry as the list shows it, with what a search looks in. */
private data class Listed(val id: String, val title: String, val type: String, val items: Int, val searched: String)

/** The questions written in a Study tool, the newest first, a search in their title and their whole text; a touch opens one. */
@Composable
internal fun StudyQuestionsList(toolInstanceId: String, version: Int, onOpen: (String) -> Unit, onNew: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = "study", context = context) }
    var entries by remember { mutableStateOf<List<Listed>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(1) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    LaunchedEffect(toolInstanceId, version) {
        val read = Coordinator(context).processUserAction("tool_data.get", mapOf("tool_instance_id" to toolInstanceId, "sort" to listOf(mapOf("field" to "created_at", "direction" to "desc"))))
        if (!read.isSuccess) { problem = read.error; return@LaunchedEffect }
        entries = (read.data?.get("entries") as? List<*>).orEmpty().map { it as Map<*, *> }.map { entry ->
            val data = JsonUtils.toJSONObject((entry["data"] as Map<*, *>).entries.associate { it.key.toString() to it.value })
            val title = (entry["name"] as? String) ?: StudyQuestions.title(data) ?: s.shared("content_unnamed")
            Listed(entry["id"] as String, title, data.optString(StudyQuestions.TYPE), StudyQuestions.items(data).size, (title + " " + data).lowercase())
        }
    }
    Column(modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        UI.PageHeader(title = s.tool("page_questions"), leftButton = ButtonAction.BACK, rightButton = ButtonAction.ADD, onLeftClick = onBack, onRightClick = onNew)
        problem?.let { UI.Text(it, TextType.ERROR) }
        val all = entries ?: return@Column run { if (problem == null) UI.LoadingIndicator() }
        UI.FormField(s.tool("session_search"), search, { search = it; page = 1 }, app.treelune.core.ui.FieldType.SEARCH, required = false)
        val found = all.filter { search.isBlank() || search.trim().lowercase() in it.searched }
        val pages = ((found.size - 1).coerceAtLeast(0) / PAGE) + 1
        found.drop((page.coerceAtMost(pages) - 1) * PAGE).take(PAGE).forEach { entry ->
            key(entry.id) {
                UI.Card(type = CardType.DEFAULT) {
                    Column(modifier = Modifier.fillMaxWidth().clickable { onOpen(entry.id) }.padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                        UI.Text(entry.title, TextType.BODY, maxLines = 3)
                        UI.Text(s.tool("type_${entry.type}") + (if (entry.items > 1) " · " + s.tool("list_items").format(entry.items) else ""), TextType.CAPTION)
                    }
                }
            }
        }
        if (found.isEmpty()) UI.Text(s.tool(if (all.isEmpty()) "page_empty_written" else "list_none"), TextType.CAPTION)
        if (pages > 1) UI.Pagination(page.coerceAtMost(pages), pages, { page = it })
    }
}

/** A card reported, as its line shows it: what designates it, its question, the note. */
private data class Reported(val designated: Map<String, String>, val entryId: String, val question: String, val at: Long, val note: String?)

/**
 * The cards reported, out of the review until they are corrected: a question written here opens to
 * be corrected, which puts it back by itself; a line of another tool is corrected there, then put
 * back by its button, as a question found right after all.
 */
@Composable
internal fun StudyReports(toolInstanceId: String, config: JSONObject, version: Int, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = remember { Strings.`for`(tool = "study", context = context) }
    val lines = StudyDeck.readsLines(config)
    var reports by remember { mutableStateOf<List<Reported>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    LaunchedEffect(toolInstanceId, version) {
        try {
            val deck = StudyDeck.of(config, s::shared, s::tool)
            val read = StudyService.read(context, toolInstanceId, deck, System.currentTimeMillis())
            val there = read.present(read.journal.reports.map { it.key }).toSet()
            reports = read.journal.reports.filter { it.key in there }.sortedByDescending { it.at }.map { report ->
                Reported(
                    if (lines) mapOf(StudyJournal.SOURCE_ENTRY to report.key.thing, StudyJournal.DIRECTION to report.key.part) else mapOf(StudyService.ENTRY to report.key.thing, StudyJournal.ITEM to report.key.part),
                    report.entryId, question(deck, read.source, report), report.at, report.note
                )
            }
            problem = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            problem = e.message
        }
    }
    Column(modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        UI.PageHeader(title = s.tool("page_reported"), leftButton = ButtonAction.BACK, onLeftClick = onBack)
        UI.Text(s.tool(if (lines) "reports_explained_lines" else "reports_explained"), TextType.CAPTION)
        problem?.let { UI.Text(it, TextType.ERROR) }
        val all = reports ?: return@Column run { if (problem == null) UI.LoadingIndicator() }
        if (all.isEmpty()) UI.Text(s.tool("reports_none"), TextType.BODY)
        all.forEach { report ->
            UI.Card(type = CardType.DEFAULT) {
                Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    UI.Text(report.question, TextType.BODY, maxLines = 4)
                    report.note?.let { UI.Text(it, TextType.STRONG) }
                    UI.Text(DateUtils.formatFullDateTime(report.at), TextType.CAPTION)
                    ButtonRow {
                        if (!lines) UI.Button(type = ButtonType.PRIMARY, onClick = { onOpen(report.entryId) }) { UI.Text(s.tool("reports_correct"), TextType.LABEL) }
                        UI.Button(type = ButtonType.DEFAULT, onClick = {
                            scope.launch {
                                val result = Coordinator(context).processUserAction("study.resolve", mapOf("tool_instance_id" to toolInstanceId) + report.designated)
                                if (!result.isSuccess) UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG)
                            }
                        }) { UI.Text(s.tool("reports_put_back"), TextType.LABEL) }
                    }
                }
            }
        }
    }
}

/** What a card reported asks, in one text: its question, or its line's. */
private fun question(deck: StudyDeck, source: StudySource, report: StudyJournal.Report): String {
    deck.direction(report.key.part)?.let { direction ->
        return listOfNotNull(source.values(report.key.thing, direction.front.take(1)).firstOrNull()?.second?.toString(), direction.name).joinToString(" · ")
    }
    val data = source.data(report.key.thing) ?: return ""
    val item = StudyQuestions.items(data).firstOrNull { it.id == report.key.part }
    val text = item?.json?.optString(StudyQuestions.TEXT)?.takeIf { it.isNotBlank() }?.let { app.treelune.core.markup.Markup.plain(it) }
    return text ?: listOfNotNull(source.entries[report.key.thing]?.get("name") as? String ?: StudyQuestions.title(data), item?.json?.optString(StudyQuestions.ANSWER)).joinToString(" · ")
}

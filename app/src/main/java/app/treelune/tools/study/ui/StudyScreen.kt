package app.treelune.tools.study.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import app.treelune.core.ui.pageScroll
import app.treelune.core.ui.rememberShown
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.study.StudyDeck
import app.treelune.tools.study.StudyDue
import app.treelune.tools.study.StudyShortcuts
import app.treelune.tools.study.StudyToolType
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** The new entry's editor, where an entry's id stands for its own. */
private const val NEW = "new"

/**
 * A Study tool's page (docs/TOOLS.md, « Study »): its shortcuts, each starting its session at a
 * touch, then a series of filter tiles per field, then « Review N cards » for what is chosen. Nothing
 * is chosen when it opens, but on a shortcut, its tiles then. Under them the cards reported and, for questions written here, the list
 * where they are written. The session takes the page's place until it ends or is left.
 *
 * Read again when any tool's entries change, the source's among them, and when the tools do.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyScreen(toolInstanceId: String, onNavigateBack: () -> Unit, onConfigureClick: () -> Unit, openAt: OpenAt?) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    val s = remember { Strings.`for`(tool = "study", context = context) }

    var config by rememberShown<JSONObject?>("page:${toolInstanceId}:config") { null }
    var counts by remember { mutableStateOf<StudyCounts?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    // The tiles chosen, in the stored form of a shortcut, across a rotation
    var chosenJson by rememberSaveable { mutableStateOf("{}") }
    val chosen = remember(chosenJson) { StudyDeck.Scope.of(JSONObject(chosenJson), s::tool) }
    // The shortcut the page was opened on (StudyShortcuts), its tiles chosen once
    var openShortcut by rememberSaveable { mutableStateOf((openAt as? OpenAt.Row)?.takeIf { it.view == StudyShortcuts.NAME }?.row) }
    var launching by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var listing by rememberSaveable { mutableStateOf(false) }
    var reports by rememberSaveable { mutableStateOf(false) }
    // The entry being written, or a new one; the place it was opened at first, once
    var editing by rememberSaveable { mutableStateOf(when (openAt) { is OpenAt.Entry -> openAt.id; OpenAt.New -> NEW; else -> null }) }

    LaunchedEffect(toolInstanceId, version, chosenJson) {
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        config = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
        if (config == null) { problem = tool.error ?: s.shared("tools_loading_config"); return@LaunchedEffect }
        openShortcut?.let { id ->
            openShortcut = null
            val shortcut = StudyDeck.objects(config?.optJSONArray(StudyDeck.SHORTCUTS)).firstOrNull { it.optString(StudyDeck.ID) == id }
            if (shortcut == null) UI.Toast(s.tool("shortcut_gone"), Duration.LONG)
            else {
                val tiles = StudyDeck.Scope.of(shortcut, s::tool).toJson().toString()
                // The choice changed starts this reading again
                if (tiles != chosenJson) { chosenJson = tiles; return@LaunchedEffect }
            }
        }
        val result = coordinator.processUserAction("study.counts", mapOf("tool_instance_id" to toolInstanceId) + JsonUtils.toMap(JSONObject(chosenJson)))
        when {
            result.isSuccess -> { counts = StudyCounts.of(result.data); problem = null }
            // A tile chosen whose field left the config meanwhile: the choice starts again
            !chosen.empty -> chosenJson = "{}"
            else -> problem = result.error
        }
    }
    LaunchedEffect(toolInstanceId) {
        DataChangeNotifier.changes.collect { event -> if (event.mayChangeReadings()) version++ }
    }

    /** A session over [choice], its cards read now by [rule]. */
    fun start(choice: StudyDeck.Scope, rule: StudyDue.Rule = StudyDue.Rule.DUE, count: Int? = null, options: SessionState.Options = SessionState.Options()) {
        launching = false
        scope.launch {
            StudySessions.start(context, toolInstanceId, choice, rule, count, options)?.let { UI.Toast(it, Duration.LONG) }
        }
    }

    /** The shortcuts of the config become [next]. */
    fun keepShortcuts(next: (List<JSONObject>) -> List<JSONObject>) {
        val current = config ?: return
        scope.launch {
            val changed = JSONObject(current.toString()).put(StudyDeck.SHORTCUTS, JSONArray(next(StudyDeck.objects(current.optJSONArray(StudyDeck.SHORTCUTS)))))
            val result = coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to toolInstanceId, "config" to JsonUtils.toMap(changed)))
            if (result.isSuccess) version++ else UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG)
        }
    }

    val loaded = config
    val settings = loaded?.let { ToolConfigSettings.read(StudyToolType, it, context) }
    val name = settings?.string("name") ?: StudyToolType.getDisplayName(context)
    val written = loaded != null && !StudyDeck.readsLines(loaded)

    val running = StudySessions.running[toolInstanceId]
    if (running != null && loaded != null) {
        StudySessionView(toolInstanceId, name, loaded, running, onChange = { StudySessions.running[toolInstanceId] = it }, onLeave = { StudySessions.running.remove(toolInstanceId) })
        return
    }
    val edited = editing
    if (edited != null && loaded != null && written) {
        StudyEntryEditor(toolInstanceId, loaded, entryId = edited.takeIf { it != NEW }) { editing = null }
        return
    }
    if (reports && loaded != null) {
        StudyReports(toolInstanceId, loaded, version, onOpen = { editing = it }) { reports = false }
        return
    }
    if (listing && loaded != null) {
        StudyQuestionsList(toolInstanceId, version, onOpen = { editing = it }, onNew = { editing = NEW }) { listing = false }
        return
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(
            title = name,
            subtitle = StudyToolType.pageSubtitle(context, settings?.string("description")),
            icon = settings?.string("icon_name"),
            iconColor = app.treelune.core.themes.IconColor.of(settings?.string(app.treelune.core.themes.IconColor.KEY)),
            leftButton = ButtonAction.BACK,
            rightButton = ButtonAction.CONFIGURE,
            onLeftClick = onNavigateBack,
            onRightClick = onConfigureClick
        )
        problem?.let { UI.Text(it, TextType.ERROR) }
        val read = counts ?: return@Column run { if (problem == null) UI.LoadingIndicator() }

        // Nothing written yet: where to begin
        if (read.total == 0) UI.Text(s.tool(if (written) "page_empty_written" else "page_empty_lines"), TextType.BODY)

        if (read.shortcuts.isNotEmpty() && loaded != null) {
            val scopes = StudyDeck.objects(loaded.optJSONArray(StudyDeck.SHORTCUTS)).associate { it.optString(StudyDeck.NAME) to StudyDeck.Scope.of(it, s::tool) }
            UI.Text(s.tool("page_shortcuts"), TextType.SUBTITLE)
            read.shortcuts.forEach { shortcut ->
                ShortcutLine(shortcut.name, read.textOf(shortcut, s), onTouch = { scopes[shortcut.name]?.let { start(it) } }, onLong = { removing = shortcut.name })
            }
            UI.Text(s.tool("page_shortcuts_note"), TextType.CAPTION)
        }

        read.series.forEach { series ->
            UI.Text(series.label ?: s.tool("field_directions"), TextType.SUBTITLE)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                val some = series.tiles.any { it.chosen }
                series.tiles.forEach { tile ->
                    // Added to those chosen, what it adds; otherwise what would be left to review
                    val number = if (some && !tile.chosen) "+${(tile.with - read.offered).coerceAtLeast(0)}" else tile.with.toString()
                    UI.Button(type = if (tile.chosen) ButtonType.PRIMARY else ButtonType.DEFAULT, size = Size.S, onClick = { chosenJson = chosen.touched(series, tile).toJson().toString() }) {
                        UI.Text("${tile.label} · $number", TextType.LABEL)
                    }
                }
            }
        }

        if (read.total > 0) {
            UI.Text(read.text(s), TextType.BODY)
            ButtonRow {
                UI.Button(type = ButtonType.PRIMARY, state = if (read.offered > 0) ComponentState.NORMAL else ComponentState.DISABLED, refusal = s.tool(if (read.manual) "session_nothing_manual" else "session_nothing"), onClick = { start(chosen) }) {
                    UI.Text(s.tool(if (read.offered == 1) "page_review_one" else "page_review").format(read.offered), TextType.LABEL)
                }
                UI.Button(type = ButtonType.DEFAULT, onClick = { launching = true }) { UI.Text(s.tool("page_other_session"), TextType.LABEL) }
                if (!chosen.empty) UI.Button(type = ButtonType.DEFAULT, onClick = { naming = true }) { UI.Text(s.tool("page_keep_shortcut"), TextType.LABEL) }
            }
        }

        if (read.reported > 0) PageLine(s.tool("page_reported"), read.reported.toString()) { reports = true }
        if (written) {
            PageLine(s.tool("page_questions"), read.total.toString()) { listing = true }
            UI.Button(type = ButtonType.SECONDARY, onClick = { editing = NEW }) { UI.Text(s.tool("page_new"), TextType.LABEL) }
        }
    }

    val read = counts
    if (launching && read != null) LaunchDialog(read.offered, read.cards, read.manual, s, onCancel = { launching = false }) { rule, count, options -> start(chosen, rule, count, options) }
    if (naming) {
        var label by rememberSaveable { mutableStateOf("") }
        UI.Dialog(type = DialogType.CREATE, confirmEnabled = label.isNotBlank(), onCancel = { naming = false }, onConfirm = {
            naming = false
            keepShortcuts { it + chosen.toJson().put(StudyDeck.NAME, label.trim()) }
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.Text(s.tool("page_keep_shortcut"), TextType.SUBTITLE)
                UI.Text(s.tool("shortcut_explained"), TextType.BODY)
                UI.FormField(s.tool("field_shortcut_name"), label, { label = it }, required = true)
            }
        }
    }
    removing?.let { gone ->
        UI.Dialog(type = DialogType.DANGER, onCancel = { removing = null }, onConfirm = {
            removing = null
            keepShortcuts { list -> list.filter { it.optString(StudyDeck.NAME) != gone } }
        }) { UI.Text(s.tool("shortcut_delete").format(gone), TextType.BODY) }
    }
}

/** A shortcut and what it has for today: a touch starts it, a long press offers to delete it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortcutLine(label: String, numbers: String, onTouch: () -> Unit, onLong: () -> Unit) {
    UI.Card(type = CardType.DEFAULT) {
        Row(
            modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onTouch, onLongClick = onLong).padding(UI.Space.M),
            horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) { UI.Text(label, TextType.STRONG) }
            UI.Text(numbers, TextType.CAPTION)
        }
    }
}

/** A line leading to another page of the tool, its count at its end. */
@Composable
internal fun PageLine(label: String, count: String, onTouch: () -> Unit) {
    UI.Card(type = CardType.DEFAULT) {
        Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onTouch).padding(UI.Space.M), horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) { UI.Text(label, TextType.BODY) }
            UI.Text(count, TextType.CAPTION)
        }
    }
}

/** A session set up otherwise than « Review »: which cards of those chosen, its time shown, its correction after each or at the end. In the [manual] rhythm no card is due: all, or some at random. */
@Composable
private fun LaunchDialog(due: Int, all: Int, manual: Boolean, s: StringsContext, onCancel: () -> Unit, onStart: (StudyDue.Rule, Int?, SessionState.Options) -> Unit) {
    var rule by rememberSaveable { mutableStateOf(if (manual) StudyDue.Rule.ALL else StudyDue.Rule.DUE) }
    var count by rememberSaveable { mutableStateOf("20") }
    var timed by rememberSaveable { mutableStateOf(false) }
    var atEnd by rememberSaveable { mutableStateOf(false) }
    val number = count.toIntOrNull()?.takeIf { it > 0 }
    val labels = mapOf(StudyDue.Rule.DUE to s.tool("rule_due_count").format(due), StudyDue.Rule.ALL to s.tool("rule_all_count").format(all), StudyDue.Rule.RANDOM to s.tool("rule_random")).filterKeys { !manual || it != StudyDue.Rule.DUE }
    UI.Dialog(type = DialogType.CONFIRM, confirmEnabled = rule != StudyDue.Rule.RANDOM || number != null, onCancel = onCancel, onConfirm = {
        onStart(rule, number.takeIf { rule == StudyDue.Rule.RANDOM }, SessionState.Options(atEnd = atEnd, timed = timed))
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.tool("page_other_session"), TextType.SUBTITLE)
            UI.FormSelection(s.tool("param_rule"), labels.values.toList(), labels.getValue(rule), { label -> rule = labels.entries.first { it.value == label }.key }, required = true)
            if (rule == StudyDue.Rule.RANDOM) UI.FormField(s.tool("param_count"), count, { count = it }, app.treelune.core.ui.FieldType.NUMERIC, required = true)
            UI.Checkbox(timed, { timed = it }, s.tool("launch_timed"))
            UI.Checkbox(atEnd, { atEnd = it }, s.tool("launch_at_end"))
            if (!manual) UI.Text(s.tool("launch_note"), TextType.CAPTION)
        }
    }
}

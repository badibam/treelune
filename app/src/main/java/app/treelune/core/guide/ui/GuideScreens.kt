package app.treelune.core.guide.ui

import app.treelune.core.ui.pageScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.guide.Guide
import app.treelune.core.guide.GuideChapter
import app.treelune.core.guide.GuideChapters
import app.treelune.core.guide.GuidePart
import app.treelune.core.guide.GuidePath
import app.treelune.core.markup.ui.MarkupText
import app.treelune.core.navigation.Navigator
import app.treelune.core.navigation.Place
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.Duration
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import kotlinx.coroutines.launch

/**
 * The Guide's page: one scroll, the visit's episodes numbered, then the wishes, the manual and the tools. Every
 * chapter has the same line in each part, so that all read as the same kind of thing: its
 * icon, its title, its length, where it stands. Nothing is locked.
 */
@Composable
fun GuideScreen() {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val chapters = remember { GuideChapters.all(context) }
    val scroll = rememberScrollState()
    // Where the journey ends: the first part read in any order
    val afterJourney = GuidePart.WISHES
    var afterJourneyAt by remember { mutableStateOf<Int?>(null) }
    // Opened there once, after the journey
    LaunchedEffect(afterJourneyAt) {
        val at = afterJourneyAt ?: return@LaunchedEffect
        if (Guide.openAfterJourney) {
            Guide.openAfterJourney = false
            scroll.scrollTo(at)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().pageScroll(scroll).padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.M)
    ) {
        UI.PageHeader(title = s.shared("guide_title"), subtitle = s.shared("guide_description"), leftButton = ButtonAction.BACK, onLeftClick = { Navigator.pop() })
        // A part with no chapter yet is not shown
        GuidePart.entries.filter { part -> chapters.any { it.part == part } }.forEach { part ->
            val key = part.key
            Column(
                modifier = Modifier.fillMaxWidth().let { m -> if (part == afterJourney) m.onGloballyPositioned { afterJourneyAt = it.positionInParent().y.toInt() } else m },
                verticalArrangement = Arrangement.spacedBy(UI.Space.S)
            ) {
                // A part's title and its presentation are read: selectable, nothing else answering their touch
                UI.Card(type = CardType.SECTION_HEADER) {
                    UI.Selectable { Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M)) {
                        UI.Text(s.shared("guide_part_$key"), TextType.HEADING)
                        UI.Text(s.shared("guide_part_${key}_help"), TextType.CAPTION)
                    } }
                }
                chapters.filter { it.part == part }.forEachIndexed { i, chapter ->
                    ChapterLine(chapter, number = if (part.ordered) i + 1 else null)
                }
            }
        }
    }
}

/** A chapter's line: the same in every part, numbered in the ordered ones; a tool's gives the tool's line where the others give their length. */
@Composable
private fun ChapterLine(chapter: GuideChapter, number: Int?) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    Box(modifier = Modifier) {
        UI.Card(type = CardType.DEFAULT) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { Navigator.push(Place.Chapter(chapter.id)) }.padding(UI.Space.M),
                horizontalArrangement = Arrangement.spacedBy(UI.Space.M),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UI.Icon(chapter.icon)
                Column(modifier = Modifier.weight(1f)) {
                    UI.Text((number?.let { s.shared("guide_step_number").format(it) + " " } ?: "") + chapter.title(context), TextType.STRONG, maxLines = 2)
                    // A tool's chapter says what the tool is for, which makes its part the tools at a glance
                    UI.Text(if (chapter.toolType != null) chapter.intro(context) else s.shared("guide_minutes").format(chapter.minutes), TextType.CAPTION)
                }
                UI.Text(state(chapter), TextType.CAPTION, maxLines = 1)
            }
        }
    }
}

/** Where a chapter stands, said on its line. */
@Composable
private fun state(chapter: GuideChapter): String {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val at = Guide.progress?.of(chapter.id)
    return when {
        // A chapter without steps nor text is still to be written (docs/GUIDE.md)
        chapter.isStub -> s.shared("guide_state_stub")
        !chapter.isTutorial -> s.shared(if (at?.done == true) "guide_state_was_read" else "guide_state_read")
        at?.done == true -> s.shared("guide_state_done")
        at != null && chapter.isTutorial -> s.shared("guide_state_progress").format(at.step + 1, chapter.steps.size)
        else -> s.shared("guide_state_todo")
    }
}

/**
 * A chapter read in full: its introduction, each step with its explanation and its way from the
 * home screen, its end; doing it on the app, resuming it, starting it again.
 */
@Composable
fun ChapterScreen(id: String, demoInstalled: Boolean) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val chapter = remember(id) { GuideChapters.byId(context, id) }
    val title = chapter.title(context)
    SideEffect { Navigator.name(Place.Chapter(id), title) }
    val at = Guide.progress?.of(chapter.id)
    val inProgress = Guide.progress?.current == chapter.id

    Column(
        modifier = Modifier.fillMaxSize().pageScroll().padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.M)
    ) {
        UI.PageHeader(title = title, icon = chapter.icon, leftButton = ButtonAction.BACK, onLeftClick = { Navigator.pop() })
        Column(modifier = Modifier, verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.Text(chapter.intro(context), TextType.BODY, selectable = true)
            if (chapter.isStub) {
                UI.Text(s.shared("guide_stub"), TextType.CAPTION)
                return@Column
            }
            if (!chapter.isTutorial) {
                chapter.see?.let { see ->
                    // Its example in the demo; without the demo, the page still reads and offers to put it back
                    if (chapter.usesDemo && !demoInstalled) DemoMissingLine()
                    else app.treelune.core.ui.components.ButtonRow {
                        UI.Button(type = ButtonType.PRIMARY, onClick = { Navigator.open(Place.of(see)) }) { UI.Text(s.shared("guide_see"), TextType.LABEL) }
                    }
                }
                chapter.body(context)?.let { MarkupText(it, icons = true) }
                // Read is a mark the user sets, and takes back
                val read = at?.done == true
                app.treelune.core.ui.components.ButtonRow {
                    UI.Button(type = if (read) ButtonType.DEFAULT else ButtonType.PRIMARY, onClick = { Guide.markRead(chapter, !read) }) {
                        UI.Text(s.shared(if (read) "guide_mark_unread" else "guide_mark_read"), TextType.LABEL)
                    }
                }
                return@Column
            }
            if (chapter.usesDemo && !demoInstalled) DemoMissingLine()
            // Doing it: from where it stands, or again once done
            app.treelune.core.ui.components.ButtonRow {
                if (at?.done != true) {
                    UI.Button(type = ButtonType.PRIMARY, state = if (inProgress && Guide.progress?.bandHidden != true) ComponentState.DISABLED else ComponentState.NORMAL,
                        onClick = { leave(chapter); Guide.begin(chapter, demoInstalled) }) {
                        UI.Text(s.shared(if (at != null) "guide_resume" else "guide_do_interactive"), TextType.LABEL)
                    }
                }
                if (at != null) {
                    UI.Button(type = ButtonType.DEFAULT, onClick = { leave(chapter); Guide.restart(chapter, demoInstalled) }) {
                        UI.Text(s.shared("guide_restart"), TextType.LABEL)
                    }
                }
            }
            Part("list-ordered", s.shared("guide_steps"))
            chapter.steps.forEach { step ->
                Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                    UI.Text(s.shared("guide_step_number").format(step.number) + " " + chapter.goal(context, step), TextType.STRONG, selectable = true)
                    MarkupText(chapter.text(context, step), icons = true)
                    // The way from the home screen, for a place known without the steps before
                    Guide.target(chapter, step)?.let { place ->
                        LaunchedEffect(place) { names(context, place) }
                        val gestures = GuidePath.gestures(listOf(Place.Home), false, place, { Navigator.names[it.address] }) { key, args -> s.shared(key).format(*args) }
                        if (gestures.isNotEmpty()) UI.Text(s.shared("guide_path_from_home").format(GuidePath.sentence(gestures, s.shared("guide_path_then"))), TextType.CAPTION)
                    }
                }
            }
            chapter.outro(context)?.let { MarkupText(it, icons = true) }
        }
    }
}

/**
 * The tile titling a part of a chapter, behind its icon: its steps.
 * Set apart from the chapter's column spacing, more from what ends the part before than from
 * what it opens.
 */
@Composable
private fun Part(icon: String, title: String) {
    Box(modifier = Modifier.padding(top = UI.Space.L, bottom = UI.Space.XS)) { PartTile(icon, title) }
}

@Composable
private fun PartTile(icon: String, title: String) {
    UI.Card(type = CardType.DEFAULT) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(UI.Space.M),
            horizontalArrangement = Arrangement.spacedBy(UI.Space.M),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UI.Icon(icon)
            UI.Text(title, TextType.HEADING)
        }
    }
}

/** Off to do [chapter]: an episode of the visit starts from the home screen, where its first step begins; another tutorial, from where the Guide was opened. */
private fun leave(chapter: GuideChapter) {
    if (chapter.part.ordered) Navigator.popTo(0) else Navigator.pop()
}

/** A tutorial that uses the demo, while it is not installed: said, with its reinstall. */
@Composable
private fun DemoMissingLine() {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    UI.Text(s.shared("guide_needs_demo"), TextType.WARNING)
    UI.Button(type = ButtonType.DEFAULT, state = if (working) ComponentState.DISABLED else ComponentState.NORMAL, onClick = {
        if (working) return@Button
        working = true
        scope.launch {
            val result = Coordinator(context).processUserAction("demo.install", emptyMap())
            working = false
            UI.Toast(if (result.isSuccess) s.shared("demo_installed") else result.error ?: s.shared("error_operation_failed"), Duration.LONG)
        }
    }) {
        UI.Text(s.shared("guide_reinstall_demo"), TextType.LABEL)
    }
}

/**
 * The first-launch screen, once: the app's promise, the demo waiting, and two ways in — the
 * visit's first episode, or the app empty: the demo taken away and no longer installed at each
 * update, Settings › Demo putting it back.
 */
@Composable
fun WelcomeScreen(demoInstalled: Boolean) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val first = remember { GuideChapters.journey(context).first() }
    val scope = rememberCoroutineScope()
    var emptying by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = UI.Space.EDGE, vertical = UI.Space.XL),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        UI.Icon("trees", size = androidx.compose.ui.unit.Dp(64f))
        UI.Text(s.shared("app_name"), TextType.TITLE)
        UI.Text(s.shared("guide_welcome_promise"), TextType.BODY, fillMaxWidth = true, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (demoInstalled) UI.Text(s.shared("guide_welcome_demo"), TextType.CAPTION, fillMaxWidth = true, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        UI.Button(type = ButtonType.PRIMARY, onClick = {
            Guide.welcomeDone()
            Guide.begin(first, demoInstalled)
        }) {
            UI.Text(s.shared("guide_welcome_start"), TextType.LABEL)
        }
        UI.Button(type = ButtonType.DEFAULT, state = if (emptying) ComponentState.DISABLED else ComponentState.NORMAL, onClick = {
            if (emptying) return@Button
            emptying = true
            scope.launch {
                val error = if (demoInstalled) withoutDemo(Coordinator(context)) else null
                emptying = false
                if (error != null) UI.Toast(error, Duration.LONG)
                else {
                    Guide.welcomeDone()
                    UI.Toast(s.shared("guide_welcome_where"), Duration.LONG)
                }
            }
        }) {
            UI.Text(s.shared("guide_welcome_empty"), TextType.LABEL)
        }
    }
}

/** The demo removed, and no longer installed at each update; the error to show when one is refused. */
private suspend fun withoutDemo(coordinator: Coordinator): String? {
    val category = app.treelune.core.database.entities.AppSettingCategories.DEMO
    val settings = coordinator.processUserAction("app_config.get", mapOf("category" to category))
    if (!settings.isSuccess) return settings.error
    val kept = (settings.data?.get("settings") as? Map<*, *>).orEmpty().entries.associate { it.key.toString() to it.value }
    val set = coordinator.processUserAction("app_config.set", mapOf("category" to category,
        "settings" to kept + (app.treelune.core.demo.DemoStartup.INSTALL_ON_UPDATE to false)))
    if (!set.isSuccess) return set.error
    return coordinator.processUserAction("demo.remove", emptyMap()).let { if (it.isSuccess) null else it.error }
}

/**
 * What comes after a tutorial: at an episode of the visit, what the reader has just done, then
 * the next one and how long it lasts; at the last, the wishes. « Later » says where the rest
 * waits. A tutorial of the manual ends on its own.
 */
@Composable
fun GuideEndDialog(chapter: GuideChapter, demoInstalled: Boolean) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val visiting = chapter.part.ordered
    val next = if (visiting) Guide.nextOfJourney() else null
    val close = { Guide.ended = null }
    UI.ConfirmDialog(
        title = s.shared(if (visiting) "guide_end_title" else "guide_end_title_manual"),
        // What was done, then what comes: a blank line between them
        message = listOfNotNull(chapter.outro(context),
            if (next != null) s.shared("guide_end_next").format(next.title(context), next.minutes) else s.shared("guide_end_journey_done").takeIf { visiting }).joinToString("\n\n"),
        confirmText = s.shared(if (next != null) "guide_end_continue" else "guide_end_open"),
        cancelText = s.shared("guide_end_later"),
        onConfirm = {
            close()
            if (next != null) { leave(next); Guide.begin(next, demoInstalled) }
            else {
                Guide.openAfterJourney = true
                if (Navigator.top != Place.Guide) Navigator.push(Place.Guide)
            }
        },
        onDismiss = {
            close()
            UI.Toast(s.shared("guide_end_where"), Duration.LONG)
        }
    )
}

/**
 * A tutorial's start: what it is about, and where it goes on — the band at the bottom of the
 * screen, which says the step to do and unfolds to explain it. Later hides it, saying where it waits.
 */
@Composable
fun GuideStartDialog(chapter: GuideChapter) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    UI.ConfirmDialog(
        title = chapter.title(context),
        message = chapter.intro(context) + "\n\n" + s.shared("guide_start_band"),
        confirmText = s.shared("guide_start_go"),
        cancelText = s.shared("guide_end_later"),
        onConfirm = { Guide.introducing = null },
        onDismiss = {
            Guide.introducing = null
            Guide.hide()
            UI.Toast(s.shared("guide_band_hidden"), Duration.LONG)
        }
    )
}

/**
 * A tutorial asked for while the demo it begins in is not installed: reinstall it, or skip those
 * steps. Closed without a choice, nothing begins.
 */
@Composable
fun GuideDemoMissingDialog(chapter: GuideChapter) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val scope = rememberCoroutineScope()
    UI.ConfirmDialog(
        title = s.shared("guide_demo_missing_title"),
        message = s.shared("guide_demo_missing_message"),
        confirmText = s.shared("guide_reinstall_demo"),
        cancelText = s.shared("guide_demo_skip"),
        onConfirm = {
            Guide.demoMissingFor = null
            scope.launch {
                val result = Coordinator(context).processUserAction("demo.install", emptyMap())
                if (result.isSuccess) Guide.begin(chapter, demoInstalled = true)
                else UI.Toast(result.error ?: s.shared("error_operation_failed"), Duration.LONG)
            }
        },
        onCancel = { Guide.skipDemo(chapter) },
        onDismiss = { Guide.demoMissingFor = null }
    )
}

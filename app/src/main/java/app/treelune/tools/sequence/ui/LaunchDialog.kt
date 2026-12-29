package app.treelune.tools.sequence.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.DateTimeFormatter
import app.treelune.core.utils.LogManager
import app.treelune.tools.sequence.SequenceGroups
import app.treelune.tools.sequence.SequenceToolType
import app.treelune.tools.sequence.SequenceVariants
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import app.treelune.core.fields.FieldValue
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * What a session's variant asks before it starts (SequenceVariants), as the params of the
 * operation it opens for: a timer's `duration`, a medium's `entry`, a program's `program`; nothing for steps, which
 * starts at once unless it offers a background. [onAnswer] gets those params, [onCancel] closes
 * without starting.
 *
 * @param history The tool's sessions, which tell the entry played last
 * @param withBackground Whether the window offers the config's background, `background` in the
 *   answer: for a session starting, not for one marked done without the app
 * @param opened A row of what it plays (SequencePlayable) the window opens on: a program's, or an
 *   entry's of a medium, its window shown at once, back leading to the list; one no longer offered
 *   is said, and the list shown
 */
@Composable
internal fun LaunchDialog(config: JSONObject, history: List<SequenceEntry>, s: StringsContext, withBackground: Boolean = true, opened: String? = null,
                          onAnswer: (Map<String, Any?>) -> Unit, onCancel: () -> Unit) {
    val offers = withBackground && SequenceVariants.offersBackground(config)
    var chosen by rememberSaveable(stateSaver = app.treelune.core.ui.FieldValuesSaver) {
        mutableStateOf(app.treelune.tools.sequence.BackgroundChoice.ofConfig(config).toValues())
    }
    val answer: (Map<String, Any?>) -> Unit = { given -> onAnswer(if (offers) given + ("background" to chosen) else given) }
    val background: @Composable () -> Unit = { if (offers) BackgroundInput(chosen, { chosen = it }, s) }
    when (SequenceVariants.of(config)) {
        SequenceVariants.TIMER -> TimerDialog(config, s, background, answer, onCancel)
        SequenceVariants.MEDIA -> MediaDialog(config, history, s, background, opened, answer, onCancel)
        SequenceVariants.PROGRAMS -> ProgramsDialog(config, history, s, background, opened, answer, onCancel)
        else -> if (offers) UI.Dialog(type = DialogType.CONFIRM, onConfirm = { answer(emptyMap()) }, onCancel = onCancel) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { background() }
        } else LaunchedEffect(Unit) { onAnswer(emptyMap()) }
    }
}

/** How long: the config's length proposed. */
@Composable
private fun TimerDialog(config: JSONObject, s: StringsContext, background: @Composable () -> Unit, onAnswer: (Map<String, Any?>) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var length by rememberSaveable { mutableStateOf<Any?>(config.optLong(SequenceVariants.TIMER_DURATION, SequenceVariants.DEFAULT_TIMER)) }
    val field = FieldDefinition(SequenceToolType.DURATION, s.tool("launch_timer"), null, FieldType.DURATION, false, SequenceToolType.SESSION_UNITS)
    UI.Dialog(type = DialogType.CONFIRM, onConfirm = { onAnswer(mapOf(SequenceToolType.DURATION to length)) }, onCancel = onCancel,
        confirmEnabled = ((length as? Number)?.toLong() ?: 0L) > 0L) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            FieldInput(field, length, { length = it }, context, required = true)
            background()
        }
    }
}

/**
 * Which entry: those of the selection that hold a file in the field, in the sort's order, each
 * with its medium's length, the fields the config shows there (SequenceVariants.MEDIA_LIST_SHOWN) and when this tool last played it; the one it played last marked so, and the list opened at it.
 * When some have their medium missing from the phone, a box keeps the others alone, unticked each time the window opens.
 * A touch never starts: it opens the entry's window ([MediaPreview]), whose « Start » answers.
 */
@Composable
private fun MediaDialog(config: JSONObject, history: List<SequenceEntry>, s: StringsContext, background: @Composable () -> Unit, opened: String?, onAnswer: (Map<String, Any?>) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var offered by remember { mutableStateOf<List<Map<String, Any?>>?>(null) }
    // The title of each one's group, null when they are not grouped
    var titles by remember { mutableStateOf<List<String>?>(null) }
    // What the config shows under each, by the entry's id
    var details by remember { mutableStateOf(emptyMap<String, String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(config.toString()) {
        offered = try {
            SequenceVariants.offered(context, config).also { entries ->
                details = SequenceVariants.mediaDetails(context, config, entries, s)
                titles = SequenceGroups.titles(SequenceGroups.of(context, config, s), entries, context, s, app.treelune.core.reading.FieldReading::valueAt)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            LogManager.ui("Sequence: the entries to play not read: ${e.message}", "ERROR")
            error = e.message
            emptyList()
        }
    }
    // When each entry was played last, by its id: the latest session that read its file
    val playedAt = remember(history) {
        history.sortedByDescending { it.timestamp }.flatMap { session ->
            session.steps.orEmpty().mapNotNull { it.sourceEntry?.id }.distinct().map { it to session.timestamp }
        }.distinctBy { it.first }.toMap()
    }
    // The entry played last of all
    val lastPlayed = remember(playedAt) { playedAt.maxByOrNull { it.value }?.key }
    // How many sessions played each entry
    val playCounts = remember(history) {
        history.flatMap { session -> session.steps.orEmpty().mapNotNull { it.sourceEntry?.id }.distinct() }.groupingBy { it }.eachCount()
    }
    // Only what is on the phone listed: a choice of the moment
    var presentOnly by rememberSaveable { mutableStateOf(false) }
    // The entry touched, shown before it starts: the one the window was opened on, once the entries are read
    var previewed by remember { mutableStateOf<Map<String, Any?>?>(null) }
    LaunchedEffect(offered) {
        val entries = offered ?: return@LaunchedEffect
        if (opened == null) return@LaunchedEffect
        previewed = entries.firstOrNull { it["id"] == opened }
        if (previewed == null) UI.Toast(s.tool("launch_row_gone"), app.treelune.core.ui.Duration.LONG)
    }

    UI.Dialog(type = DialogType.SELECTION, onConfirm = {}, onCancel = onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.tool("launch_media"), TextType.SUBTITLE)
            val entries = offered ?: return@Column UI.LoadingIndicator()
            error?.let { UI.Text(it, TextType.ERROR) }
            if (entries.isEmpty() && error == null) UI.Text(s.tool("launch_media_none"), TextType.CAPTION)
            val lines = remember(entries, titles) { launchLines(entries.size, titles) }
            val list = rememberLazyListState(initialFirstVisibleItemIndex = lines.openedAt(entries.indexOfFirst { it["id"] == lastPlayed }))
            // What the box leaves in the list, by its place among the entries, and the lines they make
            var kept by remember(entries) { mutableStateOf(entries.indices.toList()) }
            val shownLines = remember(kept, titles) { if (kept.size == entries.size) lines else launchLines(kept.size, titles?.let { all -> kept.map { all[it] } }) }
            val presence = rememberMediaPresence(entries, config.optString(SequenceVariants.MEDIA_FIELD), list) { line -> if (kept.isEmpty()) 0 else kept[shownLines.rowAt(line)] }
            if (!presence.ready) return@Column UI.LoadingIndicator()
            LaunchedEffect(entries, presence.absent, presentOnly) { kept = launchKept(entries.map { it["id"] as String }, presence.absent, presentOnly) }
            if (presence.absent.isNotEmpty()) UI.Checkbox(presentOnly, { presentOnly = it }, s.tool("launch_media_present_only"))
            if (kept.isEmpty() && entries.isNotEmpty()) UI.Text(s.tool("launch_media_none_present"), TextType.CAPTION)
            LaunchList(kept.map { entries[it] }.map { entry ->
                val id = entry["id"] as String
                // An entry without a name says its date
                val name = (entry["name"] as? String)?.takeIf { it.isNotBlank() } ?: DateTimeFormatter.formatForDisplay((entry["timestamp"] as Number).toLong(), context)
                val detail = listOfNotNull(presence.lengths[id]?.let { app.treelune.core.files.clock(it) }, details[id]).takeIf { it.isNotEmpty() }?.joinToString(" · ")
                LaunchRow(id, name, detail, playedAt[id], missing = id in presence.absent)
            }, shownLines, lastPlayed, list, s) { id -> previewed = entries.first { it["id"] == id } }
        }
    }

    previewed?.let { entry ->
        MediaPreview(config, entry, playedAt[entry["id"]], playCounts[entry["id"]] ?: 0, s, background,
            onStart = { onAnswer(mapOf("entry" to entry["id"] as String)) }, onBack = { previewed = null })
    }
}

/**
 * The entry [entry] touched in « What to play? », before it starts: its name, how long its media
 * last together, when it was played last and how many times, then the fields the config shows
 * (SequenceVariants.MEDIA_SHOWN), each with its label. « Start » answers; back returns to the list.
 * A linked medium the phone no longer has is said, and nothing starts.
 */
@Composable
private fun MediaPreview(config: JSONObject, entry: Map<String, Any?>, lastAt: Long?, count: Int, s: StringsContext, background: @Composable () -> Unit, onStart: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val toolId = config.optJSONObject(SequenceVariants.MEDIA_SOURCE)?.optJSONObject("target")?.optString("id").orEmpty()
    val shown = config.optJSONArray(SequenceVariants.MEDIA_SHOWN)?.let { list -> (0 until list.length()).mapNotNull { list.optString(it).takeIf { p -> p.isNotEmpty() } } }.orEmpty()
    // The fields of the source, to show each value as its field says
    val fields by produceState<Map<String, FieldDefinition>?>(initialValue = null, toolId) {
        value = try {
            app.treelune.core.fields.ToolFields.filterable(toolId, context, s)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            LogManager.ui("Sequence: the fields of $toolId not read: ${e.message}", "WARN")
            emptyMap()
        }
    }
    // Its media: how long they last together, or that the phone no longer has one
    val fileIds = app.treelune.core.fields.FileField.ids(app.treelune.core.reading.FieldReading.valueAt(entry, config.optString(SequenceVariants.MEDIA_FIELD)))
    val medium by produceState<Pair<Long?, Boolean>?>(initialValue = null, fileIds) {
        value = withContext(Dispatchers.IO) {
            val media = app.treelune.tools.sequence.SequenceMedia.playable(context, fileIds)
            totalLength(media.map { it.durationMs }) to media.any { app.treelune.core.files.Files.inspect(context, it.id) == null && app.treelune.core.files.Files.isLink(context, it.id) }
        }
    }
    val unreachable = medium?.second == true

    UI.Dialog(type = DialogType.SELECTION, onConfirm = onBack, onCancel = onBack) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text((entry["name"] as? String)?.takeIf { it.isNotBlank() }
                ?: DateTimeFormatter.formatForDisplay((entry["timestamp"] as Number).toLong(), context), TextType.TITLE)
            medium?.first?.let { UI.Text(app.treelune.core.files.clock(it), TextType.CAPTION) }
            UI.Text(if (lastAt == null) s.tool("launch_media_never")
                else s.tool("launch_media_last").format(DateTimeFormatter.formatForDisplay(lastAt, context)) + " · " + s.tool("launch_media_count").format(count), TextType.CAPTION)
            if (unreachable) UI.Text(s.shared("file_link_unreachable"), TextType.ERROR)
            val known = fields
            if (known == null) UI.LoadingIndicator()
            else shown.forEach { path ->
                val definition = known[path] ?: return@forEach
                val value = app.treelune.core.reading.FieldReading.valueAt(entry, path)
                if (value != null) {
                    UI.Text(definition.displayName, TextType.LABEL)
                    FieldValue(definition, value, context)
                }
            }
            background()
            Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                UI.ActionButton(action = ButtonAction.BACK, onClick = onBack)
                UI.Button(type = ButtonType.PRIMARY, size = Size.M,
                    state = if (unreachable || medium == null) ComponentState.DISABLED else ComponentState.NORMAL, onClick = onStart) {
                    UI.Text(s.tool("launch_media_start"), TextType.BODY)
                }
            }
        }
    }
}

/** The programs offered, in their order, the columns each shows, the title of each one's group, null when they are not grouped. */
private data class OfferedPrograms(val programs: List<JSONObject>, val shown: List<FieldDefinition>, val titles: List<String>?)

/**
 * Which program: the config's, in the order it offers them (SequenceVariants.offeredPrograms), each
 * with the program fields it shows and when this tool last played it; the list opened at the one
 * played last. A touch never starts: it opens the program ([ProgramPreview]),
 * whose « Start » answers.
 */
@Composable
private fun ProgramsDialog(config: JSONObject, history: List<SequenceEntry>, s: StringsContext, background: @Composable () -> Unit, opened: String?, onAnswer: (Map<String, Any?>) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    // Offered in the order the config sets by their rows' columns, each with the columns it shows
    val offered by produceState<OfferedPrograms?>(null, config.toString()) {
        val programs = SequenceVariants.offeredPrograms(context, config, s)
        value = OfferedPrograms(programs, SequenceVariants.shownFields(context, config, s),
            SequenceGroups.titles(SequenceGroups.of(context, config, s), programs, context, s, SequenceVariants::programValue))
    }
    // When each program was played last, and how many times, by its id
    val played = remember(history) { history.filter { it.program != null && it.status != SequenceToolType.Status.PLANNED }.groupBy { it.program!! } }
    val lastPlayed = remember(played) { played.maxByOrNull { (_, sessions) -> sessions.maxOf { it.timestamp } }?.key }
    // The program touched, or the one the window was opened on
    var previewed by rememberSaveable { mutableStateOf(opened) }
    LaunchedEffect(Unit) {
        if (opened != null && SequenceVariants.program(config, opened) == null) {
            previewed = null
            UI.Toast(s.tool("launch_row_gone"), app.treelune.core.ui.Duration.LONG)
        }
    }

    UI.Dialog(type = DialogType.SELECTION, onConfirm = {}, onCancel = onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.tool("launch_program"), TextType.SUBTITLE)
            val (programs, shown, titles) = offered ?: return@Column UI.LoadingIndicator()
            val lines = remember(programs, titles) { launchLines(programs.size, titles) }
            val list = rememberLazyListState(initialFirstVisibleItemIndex = lines.openedAt(programs.indexOfFirst { it.optString(SequenceVariants.PROGRAM_ID) == lastPlayed }))
            LaunchList(programs.map { program ->
                val id = program.optString(SequenceVariants.PROGRAM_ID)
                LaunchRow(id, program.optString(SequenceVariants.PROGRAM_NAME), shownLine(program, shown, s), played[id]?.maxOf { it.timestamp })
            }, lines, lastPlayed, list, s) { previewed = it }
        }
    }

    previewed?.let { id -> SequenceVariants.program(config, id) }?.let { program ->
        val sessions = played[program.optString(SequenceVariants.PROGRAM_ID)].orEmpty()
        ProgramPreview(program, offered?.shown.orEmpty(), sessions.maxOfOrNull { it.timestamp }, sessions.size, s, background,
            onStart = { onAnswer(mapOf(SequenceToolType.PROGRAM to program.optString(SequenceVariants.PROGRAM_ID))) }, onBack = { previewed = null })
    }
}

/**
 * The program [program] touched, before it starts: its name, its description, when it was played
 * last and how many times, its values of the fields [shown], each with its label, then
 * its steps as they will run, blocks unrolled, each with its rounds and its length.
 * « Start » answers; back returns to the list.
 */
@Composable
private fun ProgramPreview(program: JSONObject, shown: List<app.treelune.core.fields.FieldDefinition>, lastAt: Long?, count: Int, s: StringsContext, background: @Composable () -> Unit, onStart: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val steps = remember(program.toString()) { app.treelune.tools.sequence.SequencePlan.unroll(program) }
    UI.Dialog(type = DialogType.SELECTION, onConfirm = onBack, onCancel = onBack) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(program.optString(SequenceVariants.PROGRAM_NAME), TextType.TITLE)
            UI.Text(if (lastAt == null) s.tool("launch_media_never")
                else s.tool("launch_media_last").format(DateTimeFormatter.formatForDisplay(lastAt, context)) + " · " + s.tool("launch_media_count").format(count), TextType.CAPTION)
            program.optString(SequenceVariants.PROGRAM_DESCRIPTION).takeIf { it.isNotBlank() }?.let { UI.Text(it, TextType.BODY) }
            val values = program.optJSONObject(SequenceVariants.PROGRAM_VALUES)
            shown.forEach { field ->
                values?.opt(field.name)?.takeIf { it != JSONObject.NULL }?.let { value ->
                    UI.Text(field.displayName, TextType.LABEL)
                    FieldValue(field, app.treelune.core.utils.JsonUtils.toValue(value), context)
                }
            }
            UI.Text(s.tool("launch_program_steps").format(steps.size), TextType.LABEL)
            // A step with more than its line unfolds under it when touched (StepDetail)
            steps.forEachIndexed { i, step ->
                var open by rememberSaveable(program.toString(), i) { mutableStateOf(false) }
                val unfolds = hasDetail(step)
                Row(modifier = Modifier.fillMaxWidth().then(if (unfolds) Modifier.clickable { open = !open } else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(modifier = Modifier.weight(1f)) { UI.Text(app.treelune.tools.sequence.SequenceSteps.lineOf(step), TextType.BODY) }
                    step.duration?.let { UI.Text(clockText(it), TextType.CAPTION) }
                    if (unfolds) UI.Icon(if (open) "chevron-up" else "chevron-down")
                }
                if (open) StepDetail(step, s)
            }
            background()
            Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                UI.ActionButton(action = ButtonAction.BACK, onClick = onBack)
                UI.Button(type = ButtonType.PRIMARY, size = Size.M, onClick = onStart) {
                    UI.Text(s.tool("launch_media_start"), TextType.BODY)
                }
            }
        }
    }
}

/** The values [program] has of the fields [shown], on one line: « 2 · 20 min »; null when it has none. */
private fun shownLine(program: JSONObject, shown: List<app.treelune.core.fields.FieldDefinition>, s: StringsContext): String? {
    val values = program.optJSONObject(SequenceVariants.PROGRAM_VALUES) ?: return null
    return shown.mapNotNull { field ->
        val value = values.opt(field.name)?.takeIf { it != JSONObject.NULL }?.let { app.treelune.core.utils.JsonUtils.toValue(it) } ?: return@mapNotNull null
        // A text as it is, every other value as a filter's says it
        if (field.type == FieldType.TEXT) value.toString() else app.treelune.core.ui.selectors.PointerDescription.value(field, value, s)
    }.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

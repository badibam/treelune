package app.treelune.core.background.ui

import app.treelune.core.ui.components.Beside
import app.treelune.core.ui.components.Removable
import app.treelune.core.ui.components.RemoveMark
import app.treelune.core.ui.components.SideBySide
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.treelune.core.background.BackgroundJson
import app.treelune.core.background.BackgroundSettings
import app.treelune.core.background.Shortcut
import app.treelune.core.ui.FieldType
import app.treelune.core.strings.StringsContext
import app.treelune.core.terms.Draw
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import org.json.JSONArray
import org.json.JSONObject

/** A program being written, in the form `backgrounds.set` takes it, pieces by their names. */
internal object ProgramEditing {
    fun blank(s: StringsContext, name: String = s.shared("background_program_new")): JSONObject = JSONObject().put("name", name).put("start", JSONObject()).put("steps", JSONArray()).put("then", "repeat")
}

/**
 * A program's editor (docs/BACKGROUNDS.md, « The settings screen »): its name; its
 * start values, in a frame of their own, given once when it is launched; its steps in the order
 * they are played, each « go to », « wait » or « set the base to »; at the foot of the list, what
 * it does after the last: « Then starts again » or « Then stops », the app then putting each
 * setting back to its base value. A line chooses what it sets, then its value: written, drawn at
 * random (two bounds and a step, or values ticked), or, in a « go to », its base value.
 *
 * @param keys The settings the background has, pieces by their names
 * @param dimensions Its dimensions, each with its values
 */
@Composable
internal fun ProgramEditor(given: JSONObject, keys: List<String>, dimensions: List<Map<*, *>>, s: StringsContext, onSave: (JSONObject) -> Unit, onCancel: () -> Unit) {
    val program = remember { JSONObject(given.toString()) }
    var version by remember { mutableIntStateOf(0) }
    val changed: () -> Unit = { version++ }
    val steps = program.optJSONArray("steps") ?: JSONArray().also { program.put("steps", it) }
    val start = program.optJSONObject("start") ?: JSONObject().also { program.put("start", it) }
    val values = dimensions.associate { d -> d["name"].toString() to (d["values"] as? List<*>).orEmpty().map { it.toString() } }
    // The steps unfolded, by their place: those written before come folded, a step added unfolded
    val unfolded = remember { androidx.compose.runtime.mutableStateListOf<Int>() }

    UI.Dialog(type = DialogType.EDIT, onConfirm = { onSave(program) }, onCancel = onCancel) {
        // Read so that each change draws the editor again
        version.let { }
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.FormField(label = s.shared("background_program_name"), value = program.optString("name"), onChange = { t: String -> program.put("name", t); changed() }, required = given.optString("name").isNotEmpty())
            UI.Card(type = CardType.DEFAULT, size = Size.S) {
                Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    UI.Text(s.shared("background_program_start"), TextType.SUBTITLE)
                    UI.Text(s.shared("background_program_start_help"), TextType.CAPTION)
                    Lines(start, keys, values, s, allowBase = false, changed)
                }
            }
            (0 until steps.length()).forEach { i ->
                val step = steps.getJSONObject(i)
                Removable({ steps.remove(i); unfolded.clear(); changed() }, top = true) {
                    UI.Card(type = CardType.DEFAULT, size = Size.S) {
                        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.weight(1f)) { UI.Text(s.shared("background_step_n").format(i + 1), TextType.LABEL) }
                                if (i > 0) UI.ActionButton(ButtonAction.UP, display = ButtonDisplay.ICON, onClick = { swap(steps, i, i - 1); unfolded.clear(); changed() })
                                if (i < steps.length() - 1) UI.ActionButton(ButtonAction.DOWN, display = ButtonDisplay.ICON, onClick = { swap(steps, i, i + 1); unfolded.clear(); changed() })
                            }
                            // Folded: one line saying the step, the dice before it when a value is drawn; touched, it unfolds
                            if (i !in unfolded) {
                                UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { unfolded.add(i) }) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                                        if (drawn(step)) UI.Icon(iconName = "dices", size = androidx.compose.ui.unit.Dp(16f))
                                        UI.Text(summary(step, s), TextType.BODY)
                                    }
                                }
                                return@Column
                            }
                            val kinds = listOf("go", "wait", BackgroundJson.BASE)
                            val kind = kinds.firstOrNull { step.has(it) } ?: "go"
                            UI.Tabs(kinds.map { s.shared("background_step_$it") }, kinds.indexOf(kind)) { k ->
                                if (kinds[k] != kind) {
                                    steps.put(i, when (kinds[k]) { "wait" -> JSONObject().put("wait", 60_000); else -> JSONObject().put(kinds[k], JSONObject()) })
                                    changed()
                                }
                            }
                            when (kind) {
                                "go" -> {
                                    Lines(step.getJSONObject("go"), keys, values, s, allowBase = true, changed)
                                    Duration(s.shared("background_step_duration"), step.opt("duration"), optional = true, s) { d -> if (d == null) step.remove("duration") else step.put("duration", d); changed() }
                                }
                                "wait" -> Duration(s.shared("background_step_wait_for"), step.opt("wait"), optional = false, s) { d -> step.put("wait", d ?: 60_000); changed() }
                                else -> Lines(step.getJSONObject(BackgroundJson.BASE), keys, values, s, allowBase = false, changed)
                            }
                        }
                    }
                }
            }
            UI.ActionButton(ButtonAction.ADD, onClick = { steps.put(JSONObject().put("go", JSONObject())); unfolded.add(steps.length() - 1); changed() })
            // The program's end, at the foot of its steps
            val repeat = program.optString("then", "repeat") == "repeat"
            UI.Tabs(listOf(s.shared("background_then_repeat"), s.shared("background_then_stop")), if (repeat) 0 else 1) { program.put("then", if (it == 0) "repeat" else "stop"); changed() }
            if (!repeat) UI.Text(s.shared("background_then_stop_help"), TextType.CAPTION)
        }
    }
}

private fun swap(array: JSONArray, a: Int, b: Int) {
    val first = array.get(a)
    array.put(a, array.get(b))
    array.put(b, first)
}

/** What a setting is, by its key: a dimension, a piece's place along x or y, another number. */
private enum class LineKind { DIMENSION, PLACE, NUMBER }

private fun kindOf(key: String, dimensions: Map<String, List<String>>): LineKind = when {
    key in dimensions -> LineKind.DIMENSION
    key.substringBeforeLast('.', "").let { it != BackgroundSettings.TILE && it != BackgroundSettings.PAGE && it.isNotEmpty() } &&
        key.substringAfterLast('.') in setOf(BackgroundSettings.X, BackgroundSettings.Y) -> LineKind.PLACE
    else -> LineKind.NUMBER
}

/** A setting's name on screen: the tile's, the page's, a piece's, or a dimension's. */
private fun label(key: String, s: StringsContext): String {
    val owner = key.substringBeforeLast('.', "")
    if (owner.isEmpty()) return key
    val number = key.substringAfterLast('.')
    val whose = when (owner) { BackgroundSettings.TILE -> s.shared("background_tile"); BackgroundSettings.PAGE -> s.shared("background_page"); else -> owner }
    return "$whose › ${s.shared("background_setting_$number")}"
}

/** The lines of a step or of the start values: each a setting and its value; « Add a line ». */
@Composable
private fun Lines(goals: JSONObject, keys: List<String>, dimensions: Map<String, List<String>>, s: StringsContext, allowBase: Boolean, changed: () -> Unit) {
    goals.keys().asSequence().toList().forEach { key ->
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    UI.FormSelection(label = s.shared("background_line_setting"), options = keys.map { label(it, s) }, selected = label(key, s), onSelect = { picked ->
                        val next = keys.firstOrNull { label(it, s) == picked } ?: return@FormSelection
                        if (next != key) { goals.remove(key); goals.put(next, defaultGoal(next, dimensions)); changed() }
                    }, required = true)
                }
                RemoveMark { goals.remove(key); changed() }
            }
            Goal(key, goals.opt(key), kindOf(key, dimensions), dimensions[key].orEmpty(), allowBase, s) { goals.put(key, it); changed() }
        }
    }
    val free = keys.filter { !goals.has(it) }
    if (free.isNotEmpty()) UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { goals.put(free.first(), defaultGoal(free.first(), dimensions)); changed() }) {
        UI.Text(s.shared("background_line_add"), TextType.LABEL)
    }
}

private fun defaultGoal(key: String, dimensions: Map<String, List<String>>): Any = dimensions[key]?.firstOrNull() ?: when {
    key.endsWith(".${BackgroundSettings.ZOOM}") -> 1
    key.endsWith(".${BackgroundSettings.STRENGTH}") || key.endsWith(".${BackgroundSettings.BRIGHTNESS}") || key.endsWith(".${BackgroundSettings.SATURATION}") -> 100
    else -> 50
}

/** A line's value: written, drawn at random, or its base value. */
@Composable
private fun Goal(key: String, value: Any?, kind: LineKind, choices: List<String>, allowBase: Boolean, s: StringsContext, onValue: (Any) -> Unit) {
    val modes = listOfNotNull("value", "random", if (allowBase) "base" else null)
    val mode = when {
        value == BackgroundJson.BASE -> "base"
        Draw.isDraw(value) -> "random"
        else -> "value"
    }
    UI.Tabs(modes.map { s.shared("background_goal_$it") }, modes.indexOf(mode)) { m ->
        when (modes[m]) {
            "base" -> onValue(BackgroundJson.BASE)
            "random" -> onValue(if (kind == LineKind.DIMENSION) JSONObject().put(Draw.ONE_OF, JSONArray(choices)) else JSONObject().put(Draw.BETWEEN, JSONArray().put(0).put(100)))
            else -> onValue(defaultGoalFor(kind, choices))
        }
    }
    when (mode) {
        "base" -> UI.Text(s.shared("background_goal_base_help"), TextType.CAPTION)
        "random" -> {
            val draw = value as JSONObject
            if (kind == LineKind.DIMENSION) {
                val picked = draw.optJSONArray(Draw.ONE_OF)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                choices.forEach { choice ->
                    UI.Checkbox(checked = choice in picked, onCheckedChange = { on ->
                        val next = if (on) picked + choice else picked - choice
                        if (next.isNotEmpty()) onValue(JSONObject().put(Draw.ONE_OF, JSONArray(next)))
                    }, label = choice)
                }
            } else Bounds(draw, 1.0, s, onValue)
            UI.Text(s.shared("background_goal_random_help"), TextType.CAPTION)
        }
        else -> when (kind) {
            LineKind.DIMENSION -> ButtonRow {
                choices.forEach { choice ->
                    UI.Button(type = if (value == choice) ButtonType.PRIMARY else ButtonType.DEFAULT, size = Size.S, onClick = { onValue(choice) }) { UI.Text(choice, TextType.LABEL) }
                }
            }
            LineKind.PLACE -> {
                Number(s.shared("background_goal_percent"), (value as? Number)?.toDouble()) { onValue(it) }
                val across = key.endsWith(".${BackgroundSettings.X}")
                ButtonRow {
                    Shortcut.entries.forEach { shortcut ->
                        val stored = if (across) shortcut.x else shortcut.y
                        UI.Button(type = if (value == stored) ButtonType.PRIMARY else ButtonType.DEFAULT, size = Size.XS, onClick = { onValue(stored) }) {
                            UI.Text(s.shared("background_shortcut_$stored"), TextType.CAPTION)
                        }
                    }
                }
            }
            LineKind.NUMBER -> Number(s.shared("background_goal_value"), (value as? Number)?.toDouble()) { onValue(it) }
        }
    }
}

private fun defaultGoalFor(kind: LineKind, choices: List<String>): Any = if (kind == LineKind.DIMENSION) choices.firstOrNull() ?: "" else 50

/** A number written; [onValue] once it reads. */
@Composable
private fun Number(label: String, value: Double?, onValue: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(value?.let { format(it) }.orEmpty()) }
    UI.FormField(label = label, value = text, onChange = { t: String -> text = t; t.replace(',', '.').toDoubleOrNull()?.let(onValue) }, fieldType = FieldType.NUMERIC, required = true)
}

/** A draw's two bounds and its step, each as written times [unit] (1 for a number, 1000 for seconds). */
@Composable
private fun Bounds(draw: JSONObject, unit: Double, s: StringsContext, onValue: (JSONObject) -> Unit) {
    val bounds = draw.optJSONArray(Draw.BETWEEN)
    val min = bounds?.optDouble(0) ?: 0.0
    val max = bounds?.optDouble(1) ?: 0.0
    val step = if (draw.has(Draw.STEP)) draw.optDouble(Draw.STEP) else null
    fun write(a: Double, b: Double, st: Double?) = onValue(JSONObject().put(Draw.BETWEEN, JSONArray().put(a * unit).put(b * unit)).apply { st?.let { put(Draw.STEP, it * unit) } })
    SideBySide(listOf(
        Beside(listOf(s.shared("background_draw_from"))) { Number(s.shared("background_draw_from"), min / unit) { write(it, max / unit, step?.div(unit)) } },
        Beside(listOf(s.shared("background_draw_to"))) { Number(s.shared("background_draw_to"), max / unit) { write(min / unit, it, step?.div(unit)) } }
    ))
    var stepText by remember(step) { mutableStateOf(step?.let { format(it / unit) }.orEmpty()) }
    UI.FormField(label = s.shared("background_draw_step"), value = stepText, onChange = { t: String ->
        stepText = t
        if (t.isBlank()) write(min / unit, max / unit, null) else t.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { write(min / unit, max / unit, it) }
    }, fieldType = FieldType.NUMERIC, required = false)
}

/** A duration in seconds, written or drawn; none for a step that goes at once, when [optional]. */
@Composable
private fun Duration(label: String, value: Any?, optional: Boolean, s: StringsContext, onValue: (Any?) -> Unit) {
    val drawn = Draw.isDraw(value)
    UI.Text(label, TextType.LABEL)
    UI.Tabs(listOf(s.shared("background_goal_value"), s.shared("background_goal_random")), if (drawn) 1 else 0) { m ->
        if (m == 1 && !drawn) onValue(JSONObject().put(Draw.BETWEEN, JSONArray().put(10_000).put(30_000)))
        if (m == 0 && drawn) onValue(if (optional) null else 60_000)
    }
    if (drawn) {
        Bounds(value as JSONObject, 1000.0, s) { onValue(it) }
        UI.Text(s.shared("background_goal_random_help"), TextType.CAPTION)
    } else {
        var text by remember(value) { mutableStateOf((value as? Number)?.let { format(it.toDouble() / 1000.0) }.orEmpty()) }
        UI.FormField(label = s.shared("background_seconds"), value = text, onChange = { t: String ->
            text = t
            if (t.isBlank() && optional) onValue(null) else t.replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }?.let { onValue((it * 1000).toLong()) }
        }, fieldType = FieldType.NUMERIC, required = !optional)
        if (optional && text.isBlank()) UI.Text(s.shared("background_step_at_once"), TextType.CAPTION)
    }
}

/** Whether a value of [step], or its duration, is drawn at random. */
private fun drawn(step: JSONObject): Boolean = listOf("go", BackgroundJson.BASE).mapNotNull { step.optJSONObject(it) }.any { goals ->
    goals.keys().asSequence().any { Draw.isDraw(goals.opt(it)) }
} || Draw.isDraw(step.opt("duration")) || Draw.isDraw(step.opt("wait"))

/** [millis] as a person says it: « 20 s », « 40 min », « 1 h 30 min ». */
private fun spoken(millis: Double, s: StringsContext): String {
    val seconds = Math.round(millis / 1000.0)
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val sec = seconds % 60
    return listOfNotNull(h.takeIf { it > 0 }?.let { s.shared("background_hours").format(it) }, m.takeIf { it > 0 }?.let { s.shared("background_minutes").format(it) },
        sec.takeIf { it > 0 || seconds == 0L }?.let { s.shared("background_seconds_short").format(it) }).joinToString(" ")
}

/** A duration written or drawn, in words. */
private fun duration(value: Any?, s: StringsContext): String? = when {
    value is Number -> spoken(value.toDouble(), s)
    Draw.isDraw(value) -> (value as JSONObject).optJSONArray(Draw.BETWEEN)?.let { s.shared("background_draw_between").format(spoken(it.optDouble(0), s), spoken(it.optDouble(1), s)) }
    else -> null
}

/** A line's value, in words. */
private fun valueWords(value: Any?, s: StringsContext): String = when {
    value == BackgroundJson.BASE -> s.shared("background_goal_base").lowercase()
    value is Number -> format(value.toDouble())
    value is String -> Shortcut.any(value)?.let { s.shared("background_shortcut_$value").lowercase() } ?: value
    value is JSONObject && value.has(Draw.BETWEEN) -> value.getJSONArray(Draw.BETWEEN).let { s.shared("background_draw_between").format(format(it.optDouble(0)), format(it.optDouble(1))) }
    value is JSONObject && value.has(Draw.ONE_OF) -> value.getJSONArray(Draw.ONE_OF).let { a -> s.shared("background_draw_one_of").format((0 until a.length()).joinToString(", ") { a.getString(it) }) }
    value is JSONObject -> value.keys().asSequence().joinToString(", ") { "$it ${format(value.optDouble(it))}" }
    else -> value.toString()
}

/** A step in one line: « Go to: ghost › x → out on the right, in 20 s », « Wait 1 min ». */
private fun summary(step: JSONObject, s: StringsContext): String {
    fun lines(goals: JSONObject?) = goals?.keys()?.asSequence()?.joinToString(", ") { "${label(it, s)} → ${valueWords(goals.opt(it), s)}" }.orEmpty()
    return when {
        step.has("go") -> s.shared("background_step_go_line").format(lines(step.optJSONObject("go"))) +
            (duration(step.opt("duration"), s)?.let { " " + s.shared("background_step_in").format(it) } ?: "")
        step.has("wait") -> s.shared("background_step_wait_line").format(duration(step.opt("wait"), s).orEmpty())
        else -> s.shared("background_step_base_line").format(lines(step.optJSONObject(BackgroundJson.BASE)))
    }
}

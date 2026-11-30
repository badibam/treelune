package app.treelune.core.ui.selectors

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.reading.FieldReading
import app.treelune.core.reading.ReadingGroup
import app.treelune.core.reading.Reduction
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.UI
import org.json.JSONObject

/** The reading choices beside the fields: count the entries, or reduce a formula per entry. */
private const val COUNT = "count"
private const val PER_ENTRY = "per_entry"

/** What a reading reads: the entries of a tool, or a variable's series (VariableSeries). */
private val READ = ReferenceTarget(setOf(ReferenceKind.TOOL_INSTANCE, ReferenceKind.VARIABLE), emptyList())

/** The selection being edited across a rotation, null before the stored one is named. */
private val DraftSaver: Saver<SelectionDraft?, String> = Saver(
    save = { it?.toJson()?.toString() ?: "" },
    restore = { saved -> saved.takeIf { it.isNotEmpty() }?.let { SelectionDraft.fromJson(JSONObject(it)) } }
)

/**
 * Where a reading is made, as its picker says it.
 *
 * @property reference The name of the instant its relative dates resolve against
 * @property emptyPeriod What no period means there, said under the period; null for none: the
 *   whole history
 * @property perEntry Whether a formula computed in each entry is offered (a variable's term)
 * @property self What `self` reaches there, the element the context computes for (a Path's stage
 *   in its rules and readouts); null where there is none, and `self` is not offered
 */
data class ReadingContext(val reference: String, val emptyPeriod: String? = null, val perEntry: Boolean = true,
                          val self: app.treelune.core.terms.SelfTerms.SelfKeys? = null)

/**
 * The Lecture brick's selector (docs/BRICKS.md): a selection of a tool's entries (SelectionPicker),
 * its period relative to the instant the reading is made, then what is reduced (a field, a formula
 * per entry, or the entries counted) and how (ReductionPicker), then its grouping
 * (ReadingGroupPicker). [reading] is its stored form, `{"selection", "field" | "per_entry",
 * "reduction", "group"?}`.
 */
@Composable
fun ReadingPicker(reading: JSONObject, s: StringsContext, where: ReadingContext, onChange: (JSONObject) -> Unit) {
    val context = LocalContext.current
    fun edit(change: JSONObject.() -> Unit) = onChange(JSONObject(reading.toString()).apply(change))
    /** What each group is worth changes: its keep and the reduction of the groups start over. */
    fun JSONObject.regroup() {
        optJSONObject("group")?.apply { remove(ReadingGroup.KEEP); remove(app.treelune.core.reading.Streaks.WHILE); put(ReadingGroup.REDUCTION, Reduction.COUNT.name) }
    }

    // The stored selection, its tool and zone named as they are now; a tool deleted since starts over
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf<SelectionDraft?>(null) }
    val own = LocalSelfTool.current
    LaunchedEffect(Unit) {
        if (draft != null) return@LaunchedEffect
        val stored = reading.optJSONObject("selection")?.takeIf { it.has("target") }?.let { EntrySelection.fromJson(it) { key -> s.shared(key) } }
        draft = stored?.takeIf { it.target.id == app.treelune.core.terms.Term.SELF_TOOL }?.let { SelectionDraft.ofSelf(it.view, own?.view(it.view)?.label ?: "", it) } ?: stored?.target?.id?.let { id -> if (stored.target.kind == ReferenceKind.VARIABLE) variablePath(id, context) else toolPath(id, context) }
            ?.let { SelectionDraft.of(stored, it) } ?: SelectionDraft()
    }
    val current = draft ?: return UI.LoadingIndicator()
    val read = current.takeIf { it.level in READ.kinds }?.selection()
    val fields = rememberSourceFields(read?.target, read?.view)

    SelectionPicker(current, { next ->
        draft = next
        edit {
            put("selection", if (next.level in READ.kinds) next.selection().toJson() else JSONObject())
            // Another source's fields are not this one's, nor what no entry of them is worth
            if (next.tool?.id != current.tool?.id || next.view != current.view || next.variable != current.variable) { remove("field"); remove(app.treelune.core.terms.Term.IF_NONE) }
        }
    }, READ, fields, where.reference, offerFields = false, emptyPeriod = where.emptyPeriod, offerOrder = true)

    // What is reduced: a field, a formula per entry, or the entries themselves counted
    val perEntry = reading.has("per_entry")
    FieldPicker(
        label = s.shared("variable_reading_what"),
        fields = fields,
        selected = when {
            perEntry -> FieldPick.Other(PER_ENTRY)
            reading.has("field") -> FieldPick.Path(reading.getString("field"))
            else -> FieldPick.Other(COUNT)
        },
        onSelect = { pick ->
            edit {
                remove("field"); remove("per_entry"); remove(app.treelune.core.terms.Term.IF_NONE); remove(app.treelune.core.reading.Streaks.WHILE)
                regroup()
                when (pick) {
                    FieldPick.Other(COUNT) -> put("reduction", Reduction.COUNT.name)
                    FieldPick.Other(PER_ENTRY) -> { put("per_entry", ""); put("reduction", Reduction.SUM.name) }
                    is FieldPick.Path -> {
                        put("field", pick.path)
                        put("reduction", Reduction.forField(fields.getValue(pick.path)).first().name)
                    }
                    is FieldPick.Other -> error("No reading choice '${pick.key}'")
                }
            }
        },
        accepts = { Reduction.forField(it).isNotEmpty() },
        others = mapOf(COUNT to s.shared("variable_reading_count")) + (if (where.perEntry && current.variable == null) mapOf(PER_ENTRY to s.shared("variable_reading_per_entry")) else emptyMap())
    )
    if (perEntry) {
        UI.FormField(label = s.shared("variable_reading_per_entry"), value = reading.optString("per_entry"), onChange = { v -> edit { put("per_entry", v) } }, required = true)
    }
    val readField = reading.optString("field").takeIf { it.isNotEmpty() }?.let { fields[it] }
    val reductions = when {
        perEntry -> listOf(Reduction.SUM, Reduction.AVERAGE, Reduction.MIN, Reduction.MAX, Reduction.FIRST, Reduction.COUNT)
        // Nothing to offer until the field is read
        reading.has("field") -> readField?.let { Reduction.forField(it).toList() } ?: emptyList()
        else -> listOf(Reduction.COUNT)
    }
    ReductionPicker(
        label = s.shared("variable_reading_reduction"),
        reductions = reductions,
        selected = reductions.firstOrNull { it.name == reading.optString("reduction") },
        onSelect = { reduction -> edit {
            put("reduction", reduction.name); regroup(); remove(app.treelune.core.terms.Term.IF_NONE)
            // A streak of rows comes with its condition, and is not grouped: its rows follow one another
            if (reduction == Reduction.STREAK) { if (!has(app.treelune.core.reading.Streaks.WHILE)) put(app.treelune.core.reading.Streaks.WHILE, JSONObject()); remove("group") } else remove(app.treelune.core.reading.Streaks.WHILE)
        } },
        s = s,
        type = readField?.type
    )
    val streak = reading.optString("reduction") == Reduction.STREAK.name
    if (streak && readField != null) {
        ConditionSetting(s.shared("reading_streak_while"), reading.optJSONObject(app.treelune.core.reading.Streaks.WHILE), readField,
            { condition -> edit { put(app.treelune.core.reading.Streaks.WHILE, condition) } }, s, where)
        UI.Text(s.shared("reading_streak_rows_note"), app.treelune.core.ui.TextType.CAPTION)
    }

    // A date and time kept from one entry: what no entry is worth, set by hand, never implied
    val ifNoneApplies = Reduction.entries.firstOrNull { it.name == reading.optString("reduction") }?.let { reduction ->
        app.treelune.core.terms.Term.ifNoneProblem(app.treelune.core.terms.Term.IfNone.NOW, readField, reduction, reading.has("group")) { it } == null
    } ?: false
    if (ifNoneApplies) {
        UI.Checkbox(
            checked = reading.optString(app.treelune.core.terms.Term.IF_NONE) == app.treelune.core.terms.Term.IfNone.NOW.name,
            onCheckedChange = { on -> edit { if (on) put(app.treelune.core.terms.Term.IF_NONE, app.treelune.core.terms.Term.IfNone.NOW.name) else remove(app.treelune.core.terms.Term.IF_NONE) } },
            label = s.shared("reading_if_none_now")
        )
    }

    // Grouped: each group reduced as above, then the groups; a formula per entry is not grouped
    val value = if (reading.has("field")) readField?.takeIf { reading.optString("reduction") != Reduction.COUNT.name } else FieldReading.COUNT_FIELD
    if (!perEntry && value != null && !streak) {
        ReadingGroupPicker(reading.optJSONObject("group"), fields, value, current.period, s, where) { group ->
            edit { if (group == null) remove("group") else { put("group", group); remove(app.treelune.core.terms.Term.IF_NONE) } }
        }
    }
}

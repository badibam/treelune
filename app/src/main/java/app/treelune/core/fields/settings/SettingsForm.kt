package app.treelune.core.fields.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.toFieldConfig
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.treelune.core.fields.FieldValue
import app.treelune.core.fields.formatValue
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import org.json.JSONArray
import org.json.JSONObject

/**
 * A part of a form drawn by its owner rather than by SettingsForm: an icon picker, a zone's tool
 * groups, a schedule editor with its summary. It is attached by the name of the setting it edits,
 * so the declaration stays free of screens.
 */
interface SettingEditor {
    /**
     * @param value The stored value: a value, a JSONObject for a group, a JSONArray for a list;
     *   null when absent
     * @param onChange The new value, or null to remove the setting
     */
    @Composable
    fun Edit(value: Any?, onChange: (Any?) -> Unit)

    /** What its owner shows right under the setting on its form, though no setting of it: a background's line under the texture. */
    @Composable
    fun Under() = Unit
}

/**
 * A setting edited on a page of its own (docs/DATA.md, « Fields and entries »): a choice of one value among
 * many (an icon's colour, a texture). The form draws its line, its [label] over its [Summary], and
 * touched, opens its page under the path, where [Edit] draws the choices; a value taken there
 * closes the page, back on the one it was opened from.
 */
interface SettingPageEditor : SettingEditor {
    /** The setting's name, on its line and in the path. */
    val label: String

    /** What is chosen, under [label] on its line; [value] null for none. */
    @Composable
    fun Summary(value: Any?)
}

/**
 * A section drawn by its owner (SettingNode.Section.drawn), wherever it stands in the config: in a
 * list's element too, where an editor (SettingEditor) does not reach.
 */
interface SectionDrawing {
    @Composable
    fun Draw(form: SectionForm)
}

/**
 * What the form gives a section its owner draws.
 *
 * @property config The object the section's settings are stored in
 * @property root The whole config, and [path] the keys and positions leading from it to [config]
 */
abstract class SectionForm(val config: JSONObject, val root: JSONObject, val path: List<Any>, val context: Context) {
    /** Writes [config] anew. */
    abstract fun change(config: JSONObject)

    /** Writes the whole config anew, for what reaches beyond this object. */
    abstract fun changeRoot(root: JSONObject)

    /** Opens the page of the element [index] of the list [list] of this object. */
    abstract fun open(list: String, index: Int)

    /** Leaves this page, an element of a list, for the page of another element of that list. */
    abstract fun openBeside(index: Int)

    /** [nodes] drawn as the form draws them, over [config]. */
    @Composable
    abstract fun Nodes(nodes: List<SettingNode>)

    /** [content] in a card titled [label], as a section's. */
    @Composable
    abstract fun Card(label: String, content: @Composable () -> Unit)

    /** The fields of the rows where the section stands (RowFields), null until read. */
    @Composable
    abstract fun rowFields(): Map<String, app.treelune.core.fields.FieldDefinition>?
}

/**
 * The fields of the rows a config describes, by where a setting stands in it: what a setting
 * marked SettingNode.Field.rowField chooses among, and a condition put on each row
 * (SettingNode.Condition.onRow) compares. A chart's columns differ from one layer to another, so
 * the config's owner, who knows what a row is, answers for each place — to the form, and to the
 * service checking those conditions (ConfigConditions).
 */
interface RowFields {
    /**
     * @param root The whole config
     * @param path The keys and positions leading from [root] to the object holding the setting
     * @return The fields by name; what does not read yet is left out, for the config's check to name
     */
    suspend fun at(root: JSONObject, path: List<Any>, context: Context): Map<String, app.treelune.core.fields.FieldDefinition>

    /** What the fields at [path] depend on: the form reads them again only when it changes. */
    fun dependsOn(root: JSONObject, path: List<Any>): Any = root.toString()
}

/**
 * Where a form stands in the config it edits, for the settings that depend on it: the rows' fields
 * (RowFields), the fields a config defines at its root (SettingNode.FieldValues); where its
 * conditions read what they name, by the whole config ([conditions]), and the tool type it is a
 * config of ([tooltype]), whose views a condition reads of the tool itself (ConditionPhrase).
 */
private data class Place(
    val root: JSONObject,
    val path: List<Any>,
    val rows: RowFields?,
    val conditions: ((JSONObject) -> app.treelune.core.conditions.ConfigConditions.Sources)? = null,
    val tooltype: String? = null
) {
    fun into(vararg steps: Any) = copy(path = path + steps)
}

/** How a section its owner draws writes the whole config (SectionForm.changeRoot). */
private val LocalRootWrite = androidx.compose.runtime.compositionLocalOf<((JSONObject) -> Unit)?> { null }

private val LocalPlace = androidx.compose.runtime.compositionLocalOf<Place?> { null }

/**
 * What `self` reaches where the form stands (ConfigConditions.Sources.selfKeys), read in the
 * background; null where the config computes for no element, or until read.
 */
@Composable
private fun rememberSelfKeys(): app.treelune.core.terms.SelfTerms.SelfKeys? {
    val place = LocalPlace.current ?: return null
    val conditions = place.conditions ?: return null
    var keys by remember { mutableStateOf<app.treelune.core.terms.SelfTerms.SelfKeys?>(null) }
    androidx.compose.runtime.LaunchedEffect(place.root.toString(), place.path) { keys = conditions(place.root).selfKeys(place.root, place.path) }
    return keys
}

/**
 * [content] with what its readings may read of the tool being configured itself (SelfTool), where
 * the config computes for an element of its own: its views, their fields from the config as it is
 * being written.
 */
@Composable
private fun WithSelf(content: @Composable () -> Unit) {
    val place = LocalPlace.current
    val keys = rememberSelfKeys()
    val tooltype = place?.tooltype
    val context = androidx.compose.ui.platform.LocalContext.current
    var own by remember { mutableStateOf<app.treelune.core.ui.selectors.SelfTool?>(null) }
    androidx.compose.runtime.LaunchedEffect(keys, tooltype, place?.root?.toString()) {
        val sources = place?.conditions?.invoke(place.root)
        own = if (keys == null || tooltype == null || sources == null) null else {
            val text = Strings.`for`(tool = tooltype, context = context)
            val target = app.treelune.core.selection.Reference(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, app.treelune.core.terms.Term.SELF_TOOL)
            app.treelune.core.ui.selectors.SelfTool(keys, app.treelune.core.views.Views.namesOf(tooltype).map { view ->
                app.treelune.core.ui.selectors.SelfTool.View(view, text.tool("self_view_$view"), try { sources.targetFields(target, view) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { emptyMap() })
            })
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.selectors.LocalSelfTool provides own) { content() }
}

/** Whether [formula], as it is being typed, names a variable of the app; a name that is also a field of the entry reads the field. */
@Composable
private fun readsVariable(formula: String): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    val place = LocalPlace.current
    val s = remember { Strings.`for`(context = context) }
    var variables by remember { mutableStateOf<app.treelune.core.fields.ComputedFields.Variables?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) { variables = app.treelune.core.fields.ComputedFields.Variables.read(context) }
    val known = variables ?: return false
    return remember(formula, known) {
        val own = place?.root?.optJSONArray("extra_fields")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") } }.orEmpty().toSet()
        val read = app.treelune.core.variables.Formula.parse(formula, app.treelune.core.variables.Formula.Function.localized { s.shared(it) })
        (read as? app.treelune.core.variables.Formula.Parsed.Read)?.formula?.let { f -> f.variableRefs().isNotEmpty() || f.names().any { it.substringBefore('.') !in own && known.ref(it) != null } } == true
    }
}

/**
 * A formula on the fields of an entry of the tool configured (ComputedFields): typed, the names it
 * may read and its functions under it, each a button that adds it at the end.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EntryFormulaInput(label: String, value: String, required: Boolean, onChange: (String) -> Unit) {
    val place = LocalPlace.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var names by remember { mutableStateOf<Map<String, app.treelune.core.fields.FieldDefinition>>(emptyMap()) }
    androidx.compose.runtime.LaunchedEffect(place?.tooltype, place?.root?.optJSONArray("extra_fields")?.toString()) {
        val type = place?.tooltype?.let { app.treelune.core.tools.ToolTypeManager.getToolType(it) } ?: return@LaunchedEffect
        names = try {
            app.treelune.core.fields.ComputedFields.readable(type, place.root, context)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A field still being written does not read yet: the names come once it does
            app.treelune.core.utils.LogManager.ui("EntryFormulaInput: ${e.message}", "DEBUG")
            emptyMap()
        }
    }
    UI.FormField(label = label, value = value, onChange = onChange, fieldType = app.treelune.core.ui.FieldType.TEXT, required = required)
    val functions = listOf(app.treelune.core.variables.Formula.Function.YEARS, app.treelune.core.variables.Formula.Function.DAYS, app.treelune.core.variables.Formula.Function.HOURS,
        app.treelune.core.variables.Formula.Function.MINUTES, app.treelune.core.variables.Formula.Function.NOW)
        .map { s.shared("formula_function_${it.canonical}") + if (it == app.treelune.core.variables.Formula.Function.NOW) "()" else "(" }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(UI.Space.XS), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        (names.keys.toList() + functions + listOf("+", "-", "×", "÷", "(", ")", ",")).forEach { piece ->
            UI.Button(type = app.treelune.core.ui.ButtonType.DEFAULT, size = Size.S, onClick = { onChange((value.trimEnd() + " " + piece).trim()) }) { UI.Text(piece, TextType.CAPTION) }
        }
    }
}

/** [content] drawn one step further into the config: a group's name, a list's name and a position. */
@Composable
private fun Into(vararg steps: Any, content: @Composable () -> Unit) {
    val place = LocalPlace.current
    if (place == null) content()
    else androidx.compose.runtime.CompositionLocalProvider(LocalPlace provides place.into(*steps)) { content() }
}

/**
 * The fields of the rows where the form stands, null until first read; a declaration that asks
 * for them without an owner giving them is a mistake. Read again in the background when what they
 * depend on changes, the last ones kept meanwhile.
 */
@Composable
private fun rowFields(): Map<String, app.treelune.core.fields.FieldDefinition>? {
    val place = LocalPlace.current
    val rows = place?.rows ?: error("A setting chooses among the fields of rows, and the form was given none (RowFields)")
    val context = androidx.compose.ui.platform.LocalContext.current
    val key = rows.dependsOn(place.root, place.path)
    var fields by remember { mutableStateOf<Map<String, app.treelune.core.fields.FieldDefinition>?>(null) }
    androidx.compose.runtime.LaunchedEffect(key) { fields = rows.at(place.root, place.path, context) }
    return fields
}

/**
 * One step from a page of the form to a page it opens: a group by its name, or an element of a
 * list by the list's name and its position.
 */
internal sealed class Step {
    data class Group(val name: String) : Step()
    data class Element(val list: String, val index: Int) : Step()
    /** A setting edited on its own page (SettingPageEditor), by its name. */
    data class Setting(val name: String) : Step()
    /** A section that is a page (SettingNode.Section.page), by its name: its settings are stored beside it. */
    data class Section(val page: String) : Step()

    /** The keys and positions it goes through in the stored config. */
    val keys: List<Any> get() = when (this) {
        is Group -> listOf(name)
        is Element -> listOf(list, index)
        is Setting -> listOf(name)
        is Section -> emptyList()
    }
}

/** The pages open, from the root, kept across a recreation of the screen. */
private val TrailSaver: androidx.compose.runtime.saveable.Saver<List<Step>, String> = androidx.compose.runtime.saveable.Saver(
    save = { trail ->
        JSONArray(trail.map { step ->
            when (step) {
                is Step.Group -> JSONObject().put("group", step.name)
                is Step.Element -> JSONObject().put("list", step.list).put("index", step.index)
                is Step.Setting -> JSONObject().put("setting", step.name)
                is Step.Section -> JSONObject().put("section", step.page)
            }
        }).toString()
    },
    restore = { saved ->
        val array = JSONArray(saved)
        (0 until array.length()).map { i ->
            val step = array.getJSONObject(i)
            when {
                step.has("group") -> Step.Group(step.getString("group"))
                step.has("setting") -> Step.Setting(step.getString("setting"))
                step.has("section") -> Step.Section(step.getString("section"))
                else -> Step.Element(step.getString("list"), step.getInt("index"))
            }
        }
    }
)

/**
 * Which page of a SettingsForm is open, held by the form's owner: its actions (save, create,
 * cancel, delete) show on the root page alone. Under it, the page's back arrow or the phone's goes
 * up, the draft kept — never a save made from a page that does not show the whole config.
 */
class SettingsPages internal constructor(private val state: androidx.compose.runtime.MutableState<List<Step>>) {
    internal var trail: List<Step>
        get() = state.value
        set(value) { state.value = value }

    /** Whether the root page is the one open. */
    val atRoot: Boolean get() = state.value.isEmpty()
}

/** The open page of a form, kept across a recreation of the screen. */
@Composable
fun rememberSettingsPages(): SettingsPages {
    val state = rememberSaveable(stateSaver = TrailSaver) { mutableStateOf(emptyList<Step>()) }
    return remember(state) { SettingsPages(state) }
}

/** The page being drawn, [trail] from the root, and how a line on it opens the page under it. */
private class Pages(val trail: List<Step>, private val go: (List<Step>) -> Unit) {
    fun open(step: Step) = go(trail + step)

    /** The page of another element of the list the page open is an element of. */
    fun openBeside(index: Int) {
        val here = trail.lastOrNull() as? Step.Element ?: error("The page open is no element of a list")
        go(trail.dropLast(1) + here.copy(index = index))
    }
}

private val LocalPages = androidx.compose.runtime.compositionLocalOf<Pages?> { null }

/** The names the elements of the form's lists of values came with, when its screen follows them. */
private val LocalListOrigins = androidx.compose.runtime.compositionLocalOf<ListOrigins?> { null }

/**
 * Whether settings hold more than values — a group, a list, or a brick drawn by its selector —
 * which makes the object holding them a page of its own (docs/DATA.md, « Fields and entries »). A
 * variant counts by all its options, so that an object does not turn from a page into a card
 * when another one is chosen.
 */
private fun List<SettingNode>.isPage(): Boolean = any { node ->
    when (node) {
        is SettingNode.Group, is SettingNode.ListOf, is SettingNode.Term,
        is SettingNode.Selection, is SettingNode.Condition -> true
        is SettingNode.Section -> node.nodes.isPage()
        is SettingNode.Variant -> node.cases.values.any { it.isPage() }
        is SettingNode.Field, is SettingNode.Sort, is SettingNode.Period, is SettingNode.Instant, is SettingNode.Instants,
        is SettingNode.FieldValues, is SettingNode.RowValues -> false
    }
}

/**
 * The nodes stored in the object these nodes describe, as the form shows them over [config]: a
 * section's, and the case of a variant that [config] chooses.
 */
internal fun List<SettingNode>.shown(config: JSONObject): List<SettingNode> = flatMap { node ->
    when (node) {
        is SettingNode.Section -> if (node.shownWith?.isChosenIn(config) == false) emptyList() else node.nodes.shown(config)
        is SettingNode.Field -> if (node.shownWith?.isChosenIn(config) == false) emptyList() else listOf(node)
        is SettingNode.Variant -> {
            val chosen = config.optString(node.selector.definition.name).ifEmpty { node.selector.default?.toString() }
            listOf(node) + (node.cases[chosen] ?: emptyList()).shown(config)
        }
        else -> listOf(node)
    }
}

/**
 * A page reached by a trail: its settings, the object they are stored in, its title, and what
 * the button of the page under it says to come back to it ("Back to the field “Tags”"); for a
 * setting's own page, that setting's name and editor, [nodes] then empty.
 */
private data class Page(val nodes: List<SettingNode>, val config: JSONObject, val label: String, val back: String, val setting: Pair<String, SettingPageEditor>? = null)

/**
 * The pages [trail] goes through from [nodes] over [config], as far as they still exist: an
 * element removed, a group whose variant was switched away, end it there.
 */
private fun pagesOf(nodes: List<SettingNode>, config: JSONObject, trail: List<Step>, editors: Map<String, SettingEditor>, context: Context): List<Page> {
    val s = Strings.`for`(context = context)
    fun backTo(label: String) = s.shared("settings_back_to").format(label)
    val pages = mutableListOf<Page>()
    var level = nodes
    var current = config
    for (step in trail) {
        val page = when (step) {
            is Step.Group -> level.shown(current).filterIsInstance<SettingNode.Group>().firstOrNull { it.name == step.name }
                ?.let { Page(it.nodes, current.optJSONObject(it.name) ?: JSONObject(), it.label, backTo(it.label)) }
            is Step.Element -> level.shown(current).filterIsInstance<SettingNode.ListOf>().firstOrNull { it.name == step.list }?.let { list ->
                val element = current.optJSONArray(list.name)?.opt(step.index) as? JSONObject
                val shape = list.item as? SettingNode.Item.Of
                val designated = if (pages.isEmpty()) level.filterIsInstance<SettingNode.Section>().firstOrNull { it.element?.list == step.list && it.element.indexIn(current) == step.index } else null
                if (element == null || shape == null) null
                else if (designated != null) Page(designated.element!!.nodes, element, designated.label, backTo(designated.label))
                else if (list.fieldDefinitions) fieldPage(shape.nodes, element, context)
                else summaryText(list, shape.nodes, element, step.index, context).let { Page(shape.onScreen, element, it, backTo(it)) }
            }
            is Step.Section -> level.filterIsInstance<SettingNode.Section>().firstOrNull { it.page == step.page }
                ?.let { Page(it.nodes, current, it.label, backTo(it.label)) }
            // Owners attach editors at the top level only, so a setting's page is opened from the root
            is Step.Setting -> (editors[step.name] as? SettingPageEditor)?.takeIf { pages.isEmpty() }
                ?.let { Page(emptyList(), current, it.label, backTo(it.label), step.name to it) }
        } ?: break
        pages += page
        level = page.nodes
        current = page.config
    }
    return pages
}

/**
 * The page of a field's definition, named as a field rather than by its list's summary: its name
 * and its type, which the page under it is about (Field “Tags” (Choice type)); a field just
 * added, with neither yet, is a new field.
 */
private fun fieldPage(nodes: List<SettingNode>, element: JSONObject, context: Context): Page {
    val s = Strings.`for`(context = context)
    val name = element.optString("display_name").takeIf { it.isNotBlank() }
    val type = element.optString("type").takeIf { it.isNotBlank() }?.let { s.shared("field_type_${it.lowercase()}_display_name") }
    val title = when {
        name != null && type != null -> s.shared("settings_field_title").format(name, type)
        name != null -> s.shared("settings_field_title_untyped").format(name)
        type != null -> s.shared("settings_field_title_new_typed").format(type)
        else -> s.shared("settings_field_title_new")
    }
    val back = if (name != null) s.shared("settings_back_to_field").format(name) else s.shared("settings_back_to_new_field")
    return Page(nodes, element, title, back)
}

/** [container] with [value] put where [keys] lead, every object and list on the way copied. */
private fun replaced(container: Any, keys: List<Any>, value: Any): Any {
    if (keys.isEmpty()) return value
    val key = keys.first()
    return when (container) {
        is JSONObject -> JSONObject(container.toString()).apply {
            put(key as String, replaced(container.opt(key)?.takeIf { it != JSONObject.NULL } ?: JSONObject(), keys.drop(1), value))
        }
        is JSONArray -> JSONArray(container.toString()).apply { put(key as Int, replaced(container.get(key), keys.drop(1), value)) }
        else -> error("Nothing to step into at '$key'")
    }
}

/**
 * The form of any settings declaration (docs/DATA.md): a field by the
 * input of its field type, a group as a card, a list with add, remove and reorder, a variant with
 * the settings of the option chosen, a section as a titled card over settings stored beside it.
 * A setting the app writes itself (SettingNode.Field.systemWritten) is not shown; a secret one
 * is entered masked; a schedule (ScheduleSettings.group) opens its own editor.
 *
 * A group, or an element of a list, holding more than values is a page of its own
 * (docs/DATA.md, « Fields and entries »): one line in its parent's page, which opens it full width under
 * the path from the root; the phone's back goes up one page. Every page edits the same [config].
 *
 * Stateless: [config] is the object being edited, and every change hands a new one to [onChange];
 * the form keeps only which page is open.
 *
 * @param editors Parts drawn by their owner, by setting name (SettingEditor), at the top level of
 *   the declaration only: a name inside a group or a list element may mean something else there
 * @param rows The fields of the rows [config] describes, for the settings that choose among them;
 *   given where [config] is the whole config, never inside it
 * @param scroll The scrolling of the screen around the form, brought back to its top when
 *   another page opens
 * @param pages The page open, which an owner with actions of its own holds to show them on the
 *   root page alone (SettingsPages)
 * @param root What its owner shows with the settings of the root page and no other, above them:
 *   what is not a setting of [config] (a tool's zone)
 * @param rootBack What the button of a page under the root says to come back to it; "Back to the
 *   configuration" when the root is the whole config of what the screen edits
 */
@Composable
fun SettingsForm(
    nodes: List<SettingNode>,
    config: JSONObject,
    onChange: (JSONObject) -> Unit,
    context: Context,
    editors: Map<String, SettingEditor> = emptyMap(),
    rows: RowFields? = null,
    scroll: androidx.compose.foundation.ScrollState? = null,
    origins: ListOrigins? = null,
    pages: SettingsPages = rememberSettingsPages(),
    rootBack: String? = null,
    conditions: ((JSONObject) -> app.treelune.core.conditions.ConfigConditions.Sources)? = null,
    tooltype: String? = null,
    root: (@Composable () -> Unit)? = null
) {
    var trail by pages::trail
    val reached = pagesOf(nodes, config, trail, editors, context)
    // A page that no longer exists (its element removed by the AI, its variant switched) gives
    // way to the deepest one still there
    if (reached.size < trail.size) androidx.compose.runtime.SideEffect { trail = trail.take(reached.size) }
    val shown = trail.take(reached.size)
    androidx.activity.compose.BackHandler(enabled = shown.isNotEmpty()) { trail = shown.dropLast(1) }

    // A page opened, or left for another, shows from the top of the screen; not when it opens
    var drawn by remember { mutableStateOf<List<Step>?>(null) }
    androidx.compose.runtime.LaunchedEffect(shown) {
        if (drawn != null && drawn != shown) scroll?.scrollTo(0)
        drawn = shown
    }

    val keys = shown.flatMap { it.keys }
    val page = reached.lastOrNull()
    androidx.compose.runtime.CompositionLocalProvider(
        LocalPages provides Pages(shown) { trail = it },
        LocalPlace provides Place(config, keys, rows, conditions, tooltype),
        LocalListOrigins provides origins,
        LocalRootWrite provides onChange
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            if (page == null) {
                root?.invoke()
                NodesForm(nodes, nodes, config, onChange, context, editors)
            } else {
                val back = if (reached.size == 1) rootBack ?: Strings.`for`(context = context).shared("settings_back_to_configuration")
                    else reached[reached.size - 2].back
                PageHeader(page.label, back) { trail = shown.dropLast(1) }
                val setting = page.setting
                // A value taken on a setting's page closes it, back on the root
                if (setting != null) setting.second.Edit(config.opt(setting.first)?.takeIf { it != JSONObject.NULL }) { value ->
                    onChange(withSetting(config, setting.first, value))
                    trail = shown.dropLast(1)
                }
                // Owners attach editors at the top level only
                else NodesForm(page.nodes, page.nodes, page.config, { changed -> onChange(replaced(config, keys, changed) as JSONObject) }, context, emptyMap())
            }
        }
    }
}

/**
 * The head of a page under the root: a button up one page, saying which page it goes back to,
 * over the page's title. One page at a time: leaving the whole form is the screen's own header.
 *
 * @param title The page open
 * @param back What the button says: the page above, "Back to the configuration" for the root
 */
@Composable
internal fun PageHeader(title: String, back: String, onBack: () -> Unit) {
    UI.Card(type = CardType.DEFAULT, highlight = true) {
        Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.S), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            Row(modifier = Modifier.clickable(onClick = onBack), horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                UI.ActionButton(action = ButtonAction.BACK, display = ButtonDisplay.ICON, size = Size.S, onClick = onBack)
                UI.Text(back, TextType.CAPTION)
            }
            Box(modifier = Modifier.padding(horizontal = UI.Space.S)) { UI.Text(title, TextType.SUBTITLE) }
        }
    }
}

/**
 * The line of a page in its parent's: its [title], [summary] under it, then what the page holds
 * where [nodes] describe [config] — the phrase of each brick, the count of each list; touched, it
 * opens the page. [trailing] keeps its own gestures.
 */
@Composable
internal fun PageLine(
    title: (@Composable () -> Unit)?,
    summary: @Composable () -> Unit,
    nodes: List<SettingNode>,
    config: JSONObject,
    context: Context,
    onOpen: () -> Unit,
    onChange: ((JSONObject) -> Unit)? = null,
    trailing: @Composable () -> Unit
) {
    val counts = counts(nodes, config, context)
    val phrases = brickPhrases(nodes, config, context)
    // Each condition judged once, as its phrase, its constants written over in place when the line may write
    val conditions = nodes.shown(config).filterIsInstance<SettingNode.Condition>().filter { !it.onRow }
        .mapNotNull { node -> config.optJSONObject(node.name)?.let { node to it } }
    val place = LocalPlace.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpen)
                .padding(start = UI.Space.M, top = UI.Space.S, bottom = UI.Space.S),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                title?.invoke()
                summary()
                conditions.forEach { (node, condition) ->
                    val root = place?.root ?: config
                    val at = (place?.path ?: emptyList()) + node.name
                    val phrase = remember(root.toString(), at) {
                        val base = app.treelune.core.conditions.AppConditionSources(context, place?.rows)
                        app.treelune.core.conditions.ConditionPhrase(context, place?.conditions?.invoke(root) ?: base, root, at, place?.tooltype)
                    }
                    app.treelune.core.ui.selectors.ConditionPhraseLine(node.label, condition, phrase,
                        onChange?.let { write -> { next: JSONObject -> write(JSONObject(config.toString()).put(node.name, next)) } })
                }
                phrases.forEach { UI.Text(it, TextType.CAPTION, maxLines = 2) }
                if (counts.isNotEmpty()) UI.Text(counts.joinToString(" ${Strings.`for`(context = context).shared("list_item_summary_separator")} "), TextType.CAPTION, maxLines = 2)
                // A problem on the page or one under it, followed down line by line to its setting
                if (SettingProblems.any(nodes, config)) UI.Text(Strings.`for`(context = context).shared("settings_page_problem"), TextType.ERROR)
            }
            UI.Icon("chevron-right", size = 20.dp)
        }
        trailing()
    }
}

/**
 * A condition put on each row (SettingNode.Condition.onRow), alone or combined: a field of the row
 * on the left, among [fields], loading while null; a field of the same type or a written value on
 * the right.
 */
@Composable
fun RowConditionSetting(label: String, condition: JSONObject?, fields: Map<String, app.treelune.core.fields.FieldDefinition>?, context: Context, reference: String = "", onChange: (JSONObject) -> Unit) {
    if (fields == null) { UI.LoadingIndicator(); return }
    val s = Strings.`for`(context = context)
    app.treelune.core.ui.selectors.CombinedConditionSetting(label, condition, onChange, s) { partLabel, part, onPart ->
        app.treelune.core.ui.selectors.ConditionSetting(
            label = partLabel,
            condition = part,
            entered = null,
            onChange = onPart,
            s = s,
            where = app.treelune.core.ui.selectors.ReadingContext(reference),
            kinds = setOf(app.treelune.core.terms.Term.Kind.CONSTANT),
            row = fields
        )
    }
}

/**
 * What each term and selection of entries [config] holds where [nodes] describe it says, in one
 * line: "Meals › Kcal · Sum · Filters: 2", a variable's name, a constant. The names are read, so
 * the lines come once read; a read that fails says so in its line.
 */
@Composable
private fun brickPhrases(nodes: List<SettingNode>, config: JSONObject, context: Context): List<String> {
    val bricks = nodes.shown(config).mapNotNull { node ->
        when (node) {
            is SettingNode.Term -> config.optJSONObject(node.name)?.let { node.label to it }
            is SettingNode.Selection -> config.optJSONObject(node.name)?.let { node.label to JSONObject().put("selection", it) }
            // Put on each row; one judged once is its phrase (ConditionPhraseLine)
            is SettingNode.Condition -> if (!node.onRow) null else config.optJSONObject(node.name)?.let { node.label to JSONObject().put("condition", it) }
            else -> null
        }
    }
    val key = bricks.joinToString { it.second.toString() }
    val phrases by androidx.compose.runtime.produceState(emptyList<String>(), key) {
        val s = Strings.`for`(context = context)
        value = bricks.map { (label, brick) ->
            s.shared("settings_count").format(label, try { brickPhrase(brick, context) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { e.message ?: "" })
        }
    }
    return phrases
}

/**
 * The phrase of one brick as stored: `{"constant"}`, `{"variable"}`, `{"reading"}`, or a selection
 * wrapped as `{"selection"}`.
 *
 * @throws IllegalStateException when a name cannot be read, or when the brick has none of these
 *   forms: its keys go to the logs, its line says it is not readable
 */
private suspend fun brickPhrase(brick: JSONObject, context: Context): String {
    val s = Strings.`for`(context = context)
    val separator = " ${s.shared("list_item_summary_separator")} "
    suspend fun name(kind: app.treelune.core.selection.ReferenceKind, id: String): String =
        when (val named = app.treelune.core.fields.loadReferenceNames(listOf(app.treelune.core.selection.Reference(kind, id)), context).values.firstOrNull()) {
            is app.treelune.core.fields.ReferenceName.Named -> named.name
            else -> s.shared("pointer_target_deleted")
        }
    // The tool a selection reads, its field by its label, and the number of its filters
    suspend fun selection(selection: JSONObject, field: String?): List<String> {
        val target = app.treelune.core.fields.ReferenceTarget.referenceOf(selection.opt("target")) ?: return emptyList()
        val toolId = target.id ?: return emptyList()
        val tool = name(target.kind, toolId)
        val fieldLabel = field?.let { path -> app.treelune.core.fields.ToolFields.filterable(toolId, context, s)[path]?.displayName ?: path }
        val filters = selection.optJSONArray("filters")?.length() ?: 0
        return listOfNotNull(
            listOfNotNull(tool, fieldLabel).joinToString(" ${s.shared("settings_path_separator")} "),
            s.shared("settings_phrase_filters").format(filters).takeIf { filters > 0 }
        )
    }
    fun unreadable(): Nothing {
        app.treelune.core.utils.LogManager.ui("Settings form: brick not readable, keys ${brick.keys().asSequence().toList()}", "ERROR")
        throw IllegalStateException(s.shared("settings_phrase_unreadable"))
    }
    return when {
        // Its two sides around its operator, "kcal > 2100"; a left the entry gives is not written
        brick.has("condition") -> {
            val condition = brick.optJSONObject("condition") ?: unreadable()
            suspend fun side(side: Any?): String? = when (side) {
                is JSONObject -> brickPhrase(side, context)
                is JSONArray -> (0 until side.length()).map { brickPhrase(side.optJSONObject(it) ?: unreadable(), context) }
                    .joinToString(" ${s.shared("settings_phrase_between")} ")
                else -> null
            }
            val op = app.treelune.core.fields.FilterOperator.of(condition.optString(app.treelune.core.conditions.Conditions.OP))
                ?.let { app.treelune.core.ui.selectors.PointerDescription.operator(it, s) }
            listOfNotNull(side(condition.opt(app.treelune.core.conditions.Conditions.LEFT)) ?: brick.optString("entered").takeIf { it.isNotEmpty() }, op,
                side(condition.opt(app.treelune.core.conditions.Conditions.RIGHT))).joinToString(" ")
        }
        // A field of the entry or the row, by its path
        brick.has("field") -> brick.optString("field")
        brick.has("constant") -> JsonUtils.toValue(brick.opt("constant").takeIf { it != JSONObject.NULL })?.toString() ?: ""
        brick.has("variable") -> brick.optString("variable").takeIf { it.isNotEmpty() }
            ?.let { name(app.treelune.core.selection.ReferenceKind.VARIABLE, it) } ?: ""
        brick.has("reading") -> {
            val reading = brick.optJSONObject("reading") ?: unreadable()
            val parts = selection(reading.optJSONObject("selection") ?: JSONObject(), reading.optString("field").takeIf { it.isNotEmpty() }).toMutableList()
            reading.optString("reduction").takeIf { it.isNotEmpty() }?.let { reduction ->
                // A date's minimum is its earliest: the label follows the type of the field read
                val type = reading.optString("field").takeIf { it.isNotEmpty() }?.let { path ->
                    reading.optJSONObject("selection")?.optJSONObject("target")?.optString("id")?.takeIf { it.isNotEmpty() }
                        ?.let { app.treelune.core.fields.ToolFields.filterable(it, context, s)[path]?.type }
                }
                val known = app.treelune.core.reading.Reduction.entries.firstOrNull { it.name == reduction }
                parts.add(minOf(1, parts.size), known?.let { s.shared(app.treelune.core.reading.Reduction.labelKey(it, type)) } ?: reduction)
            }
            // Grouped: by what, the groups kept ("its value ≥ 30 min"), and how they are reduced
            reading.optJSONObject("group")?.let { group ->
                val by = group.optString("unit").takeIf { it.isNotEmpty() }?.let { s.shared("period_type_${it.lowercase()}").lowercase() }
                    ?: group.optString("field").let { path ->
                        val toolId = reading.optJSONObject("selection")?.optJSONObject("target")?.optString("id")?.takeIf { it.isNotEmpty() }
                        toolId?.let { app.treelune.core.fields.ToolFields.filterable(it, context, s)[path]?.displayName } ?: path
                    }
                parts.add(s.shared("reading_group_phrase").format(by))
                group.optJSONObject("keep")?.let { keep -> parts.add(brickPhrase(JSONObject().put("condition", keep).put("entered", s.shared("reading_group_value")), context)) }
                group.optString("reduction").takeIf { it.isNotEmpty() }?.let { parts.add(s.shared("reduction_${it.lowercase()}")) }
            }
            parts.joinToString(separator)
        }
        brick.has("selection") -> selection(brick.optJSONObject("selection") ?: unreadable(), null).joinToString(separator)
        else -> unreadable()
    }
}

/** Whether [element] of this list is shown elsewhere (SettingNode.ListOf.hides), as the config's [root] says. */
private fun SettingNode.ListOf.hidden(element: Any?, root: JSONObject): Boolean =
    hides != null && (element as? JSONObject)?.optString("key")?.takeIf { it.isNotEmpty() }?.let { it == root.optString(hides) } == true

/** The lists [config] holds where [nodes] describe it, those not empty, each with its number of elements. */
private fun counts(nodes: List<SettingNode>, config: JSONObject, context: Context): List<String> {
    val s = Strings.`for`(context = context)
    return nodes.shown(config).filterIsInstance<SettingNode.ListOf>().mapNotNull { list ->
        config.optJSONArray(list.name)?.let { a -> (0 until a.length()).count { !list.hidden(a.opt(it), config) } }?.takeIf { it > 0 }?.let { s.shared("settings_count").format(list.label, it) }
    }
}

/**
 * [nodes] drawn over [config], the object stored under [level]: the whole object, which a section
 * shares with its parent and a variant needs to switch.
 */
@Composable
private fun NodesForm(
    nodes: List<SettingNode>,
    level: List<SettingNode>,
    config: JSONObject,
    onChange: (JSONObject) -> Unit,
    context: Context,
    editors: Map<String, SettingEditor>
) {
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        nodes.forEach { node ->
            NodeForm(node, level, config, onChange, context, editors)
            (node as? SettingNode.Field)?.let { editors[it.definition.name] }?.Under()
        }
    }
}

/**
 * [config] with [value] under [name], in its JSON form: an input hands a list (a multiple
 * choice's options) or a map as Kotlin objects, which read back from the store as a JSONArray or
 * a JSONObject; stored as given, what reads the config before it is saved (ShownWith) would not
 * see them as such. Null, NULL or an empty object removes the setting.
 */
internal fun withSetting(config: JSONObject, name: String, value: Any?): JSONObject = JSONObject(config.toString()).apply {
    if (value == null || value == JSONObject.NULL || (value is JSONObject && value.length() == 0)) remove(name) else put(name, JSONObject.wrap(value))
}

@Composable
private fun NodeForm(
    node: SettingNode,
    level: List<SettingNode>,
    config: JSONObject,
    onChange: (JSONObject) -> Unit,
    context: Context,
    editors: Map<String, SettingEditor>
) {
    fun set(name: String, value: Any?) = onChange(withSetting(config, name, value))

    when (node) {
        is SettingNode.Field -> {
            if (node.systemWritten) return
            if (node.shownWith?.isChosenIn(config) == false) return
            val name = node.definition.name
            val stored = config.opt(name)?.takeIf { it != JSONObject.NULL }
            val editor = editors[name]
            app.treelune.core.ui.components.WithHelp(node.help) {
                when {
                    // A setting with its own page: its line here, which opens it
                    editor is SettingPageEditor -> UI.Card(type = CardType.DEFAULT) {
                        val pages = requireNotNull(LocalPages.current) { "A setting's page is opened from a SettingsForm" }
                        PageLine(
                            title = { app.treelune.core.ui.components.HelpBeside { UI.Text(editor.label, TextType.LABEL) } },
                            summary = { editor.Summary(stored) },
                            nodes = emptyList(),
                            config = JSONObject(),
                            context = context,
                            onOpen = { pages.open(Step.Setting(name)) },
                            trailing = {}
                        )
                    }
                    editor != null -> editor.Edit(stored) { set(name, it) }
                    // A field of the rows where the setting stands, chosen among them
                    node.rowField -> RowFieldChoice(node.definition.displayName, stored as? String, node.required) { set(name, it) }
                    // An element of a list of the config, chosen by its name among those there now
                    node.keyOf != null -> KeyChoice(node.definition.displayName, node.keyOf, config, stored as? String, node.required) { set(name, it) }
                    // A field of the tool the setting beside it designates, chosen among its fields
                    node.fieldOf != null -> ToolFieldChoice(node, config.opt(node.fieldOf), stored as? String, context) { set(name, it) }
                    // A value of the field this object defines, entered as that field: its type, and
                    // the options or bounds set above it, read from the object as it is being edited
                    node.valueOfDefined -> {
                        val defined = node.definition.copy(
                            description = null,
                            config = config.optJSONObject("config")?.toFieldConfig()
                        )
                        // A choice without options yet has nothing to offer
                        val hasValues = defined.type != app.treelune.core.fields.FieldType.CHOICE ||
                            app.treelune.core.fields.ChoiceSettings.fromConfig(defined.config).options.isNotEmpty()
                        if (hasValues) FieldInput(defined, JsonUtils.toValue(stored), { set(name, it) }, context, required = false)
                    }
                    // A secret is entered masked, whatever its field type says of its length
                    node.secret -> UI.FormField(
                        label = node.definition.displayName,
                        value = stored?.toString() ?: "",
                        onChange = { set(name, it.ifEmpty { null }) },
                        fieldType = app.treelune.core.ui.FieldType.PASSWORD,
                        required = node.required
                    )
                    node.icon -> (stored as? String)?.takeIf { it.isNotBlank() }.let { current ->
                        app.treelune.core.ui.components.IconSelector(current = current, label = node.definition.displayName,
                            onChange = { set(name, it) }, onClear = current?.let { { set(name, null) } })
                    }
                    node.withVariable && !readsVariable(config.optString(app.treelune.core.fields.ComputedFields.FORMULA)) -> Unit
                    node.entryFormula -> EntryFormulaInput(node.definition.displayName, stored?.toString() ?: "", node.required) { set(name, it.ifEmpty { null }) }
                    node.address -> UI.FormField(
                        label = node.definition.displayName,
                        value = stored?.toString() ?: "",
                        onChange = { set(name, it.ifEmpty { null }) },
                        fieldType = app.treelune.core.ui.FieldType.URL,
                        required = node.required
                    )
                    // A typed setting (a number, a text) with a default shows it until the user types in
                    // it; from then on it shows what is typed, empty included, the label saying what
                    // empty means. Shown again once emptied, the default would come back at once, and
                    // the input could never be emptied to type another value.
                    node.default != null &&
                        (node.definition.type == app.treelune.core.fields.FieldType.NUMERIC || node.definition.type == app.treelune.core.fields.FieldType.TEXT) -> {
                        var typed by rememberSaveable { mutableStateOf(false) }
                        val shown = if (stored == null && !typed) node.default else JsonUtils.toValue(stored)
                        val definition = if (stored == null && typed) {
                            val shownDefault = (node.default as? Number)?.let { java.math.BigDecimal(it.toString()).stripTrailingZeros().toPlainString() } ?: node.default.toString()
                            node.definition.copy(displayName = Strings.`for`(context = context).shared("label_with_default").format(node.definition.displayName, shownDefault))
                        } else node.definition
                        FieldInput(definition, shown, { typed = true; set(name, it) }, context, required = node.required)
                    }
                    // An absent setting shows the value its absence means. The input takes the Kotlin
                    // form of a value: a list of options, not the JSONArray they are stored as. A choice
                    // with a default offers no « None »: emptied, it would stand for its default anyway
                    else -> FieldInput(node.definition, JsonUtils.toValue(stored) ?: node.default, { set(name, it) }, context,
                        required = node.required || (node.default != null && node.definition.type == app.treelune.core.fields.FieldType.CHOICE))
                }
            }
        }

        is SettingNode.Group -> {
            // A schedule is drawn by its editor on every screen, without its owner attaching it
            val editor = editors[node.name]
                ?: if (node.name == ScheduleSettings.NAME) ScheduleSettingEditor(node.label, Strings.`for`(context = context)) else null
            // An optional group set can be removed whole: left out, it is none
            val onRemove = if (!node.required && config.has(node.name)) {{ set(node.name, null) }} else null
            val pages = LocalPages.current
            if (editor != null) editor.Edit(config.optJSONObject(node.name)) { set(node.name, it) }
            else if (pages != null && node.nodes.isPage()) UI.Card(type = CardType.DEFAULT) {
                Into(node.name) {
                    PageLine(
                        title = { UI.Text(node.label, TextType.SUBTITLE) },
                        summary = {},
                        nodes = node.nodes,
                        config = config.optJSONObject(node.name) ?: JSONObject(),
                        context = context,
                        onOpen = { pages.open(Step.Group(node.name)) },
                        onChange = { set(node.name, it) }
                    ) { onRemove?.let { UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = it) } }
                }
            }
            else Titled(node.label, onRemove = onRemove) {
                Into(node.name) {
                    NodesForm(node.nodes, node.nodes, config.optJSONObject(node.name) ?: JSONObject(), { set(node.name, it) }, context, emptyMap())
                }
            }
        }

        is SettingNode.ListOf -> if (node.shownWith == null || node.shownWith.isChosenIn(config) ||
            (config.optJSONArray(node.name)?.length() ?: 0) > 0) {
            val editor = editors[node.name]
            if (editor != null) editor.Edit(config.optJSONArray(node.name)) { set(node.name, it) }
            else if (node.drawnOn != null) Titled(node.label) {
                Into(node.name) { DrawnZones(node, config, context) { set(node.name, it.takeIf { a -> a.length() > 0 }) } }
            }
            // Every element while absent, the switch on; off, the list stored, empty included
            else if (node.allWhenAbsent != null) Titled(node.label) {
                val all = !config.has(node.name) || config.isNull(node.name)
                UI.Checkbox(checked = all, onCheckedChange = { on -> set(node.name, if (on) null else JSONArray()) }, label = node.allWhenAbsent)
                if (!all) Into(node.name) {
                    ListForm(node, config.optJSONArray(node.name) ?: JSONArray(), { set(node.name, it) }, context, config)
                }
            }
            else Titled(node.label, help = node.help) {
                Into(node.name) {
                    ListForm(node, config.optJSONArray(node.name) ?: JSONArray(), { set(node.name, it.takeIf { a -> a.length() > 0 }) }, context, config)
                }
            }
        }

        is SettingNode.Variant -> {
            val selector = node.selector.definition.name
            val chosen = config.optString(selector).ifEmpty { node.selector.default?.toString() }
            app.treelune.core.ui.components.WithHelp(node.selector.help) {
                FieldInput(node.selector.definition, chosen, { option ->
                    if (option != null && option != chosen) onChange(SettingVariants.switched(config, level, node, option.toString()))
                }, context, required = true)
            }
            // What the option chosen is, where its name does not say it whole
            node.caseHelps[chosen]?.let { UI.Text(it, TextType.CAPTION) }
            node.cases[chosen]?.let { NodesForm(it, level, config, onChange, context, editors) }
        }

        is SettingNode.Section -> if (node.shownWith == null || node.shownWith.isChosenIn(config)) {
            val pages = LocalPages.current
            val element = node.element
            when {
                node.drawn != null -> {
                    val place = requireNotNull(LocalPlace.current) { "A section its owner draws stands in a SettingsForm" }
                    val writeRoot = requireNotNull(LocalRootWrite.current)
                    node.drawn.Draw(object : SectionForm(config, place.root, place.path, context) {
                        override fun change(config: JSONObject) = onChange(config)
                        override fun changeRoot(root: JSONObject) = writeRoot(root)
                        override fun open(list: String, index: Int) = requireNotNull(pages).open(Step.Element(list, index))
                        override fun openBeside(index: Int) = requireNotNull(pages).openBeside(index)
                        @Composable override fun Nodes(nodes: List<SettingNode>) = NodesForm(nodes, level, config, onChange, context, editors)
                        @Composable override fun Card(label: String, content: @Composable () -> Unit) = Titled(label) { content() }
                        @Composable override fun rowFields() = app.treelune.core.fields.settings.rowFields()
                    })
                }
                element != null -> element.indexIn(config)?.let { index ->
                    requireNotNull(pages) { "An element's page is opened from a SettingsForm" }
                    val held = config.getJSONArray(element.list).getJSONObject(index)
                    UI.Card(type = CardType.DEFAULT) {
                        Into(element.list, index) {
                            PageLine(
                                title = { UI.Text(node.label, TextType.SUBTITLE) },
                                summary = { held.optString("name").takeIf { it.isNotBlank() }?.let { UI.Text(it, TextType.BODY) } },
                                nodes = element.nodes, config = held, context = context,
                                onOpen = { pages.open(Step.Element(element.list, index)) }, trailing = {}
                            )
                        }
                    }
                }
                node.page != null && pages != null -> UI.Card(type = CardType.DEFAULT) {
                    PageLine(title = { UI.Text(node.label, TextType.SUBTITLE) }, summary = {}, nodes = node.nodes, config = config, context = context,
                        onOpen = { pages.open(Step.Section(node.page)) }, trailing = {})
                }
                node.folded -> Folded(node.label) { NodesForm(node.nodes, level, config, onChange, context, editors) }
                else -> Titled(node.label) { NodesForm(node.nodes, level, config, onChange, context, editors) }
            }
        }

        // Put on each row: its sides are the row's fields or written values
        is SettingNode.Condition -> if (node.onRow) {
            RowConditionSetting(node.label, config.optJSONObject(node.name), rowFields(), context, node.reference) { set(node.name, it) }
        } else WithSelf {
            val self = rememberSelfKeys()
            // Judged on an entry being filled: its fields where it stands beside the terms, a date read by a part
            val entryFields = if (node.entry) rowFields() else null
            if (node.entry && entryFields == null) UI.LoadingIndicator()
            else app.treelune.core.ui.selectors.CombinedConditionSetting(node.label, config.optJSONObject(node.name), { set(node.name, it) },
                Strings.`for`(context = context)) { label, part, onPart ->
                app.treelune.core.ui.selectors.ConditionSetting(
                    label = label,
                    condition = part,
                    entered = null,
                    onChange = onPart,
                    s = Strings.`for`(context = context),
                    where = app.treelune.core.ui.selectors.ReadingContext(node.reference, node.emptyPeriod, perEntry = false, self = self),
                    row = entryFields,
                    parts = node.entry
                )
            }
        }

        is SettingNode.Term -> WithSelf {
            val s = Strings.`for`(context = context)
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.Text(text = node.label, type = TextType.SUBTITLE)
                app.treelune.core.ui.selectors.TermPicker(
                    term = config.optJSONObject(node.name) ?: JSONObject(),
                    // A constant here has no other side to take its type from: what the term declares, a number by default
                    constantField = node.value ?: app.treelune.core.fields.FieldDefinition(node.name, node.label, null, app.treelune.core.fields.FieldType.NUMERIC, false, null),
                    onChange = { set(node.name, it) },
                    s = s,
                    where = app.treelune.core.ui.selectors.ReadingContext(node.reference, node.emptyPeriod, perEntry = false, self = rememberSelfKeys()),
                    kinds = node.kinds
                )
            }
        }

        // Its fields are the tool's being configured, which the config's screen knows: it gives the editor
        is SettingNode.Sort -> requireNotNull(editors[node.name]) { "The sort '${node.name}' is edited by the editor its screen gives (ToolConfigScreen)" }
            .Edit(config.optJSONArray(node.name)) { set(node.name, it) }

        is SettingNode.Selection -> WithSelf {
            app.treelune.core.ui.selectors.SelectionSetting(
                label = node.label,
                selection = config.optJSONObject(node.name),
                reference = node.reference,
                onChange = { set(node.name, it) },
                ordered = node.ordered,
                offerViews = node.views
            )
        }

        is SettingNode.Period -> {
            val s = Strings.`for`(context = context)
            val period = config.optJSONObject(node.name)?.let { app.treelune.core.selection.EntryPeriod.fromJson(it) { key -> s.shared(key) } }
                ?: app.treelune.core.selection.EntryPeriod()
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.FieldLabel(node.label, node.required)
                app.treelune.core.ui.components.PeriodPicker(period, { set(node.name, it.toJson()) },
                    app.treelune.core.fields.FieldType.DATETIME, node.reference)
            }
        }

        is SettingNode.Instant -> {
            val s = Strings.`for`(context = context)
            val point = config.opt(node.name)?.takeIf { it != JSONObject.NULL }?.let { raw ->
                try { app.treelune.core.selection.TimePoint.read(raw) { key -> s.shared(key) } } catch (e: IllegalArgumentException) { null }
            }
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                app.treelune.core.ui.components.InstantPicker(label = node.label, value = point, onChange = { set(node.name, it?.toJson()) },
                    precision = app.treelune.core.fields.FieldType.DATETIME, hasReference = true, required = node.required, shifts = true)
                UI.Text(text = s.shared("instant_reference").format(node.reference), type = TextType.CAPTION)
            }
        }

        is SettingNode.Instants -> InstantsForm(node, config.optJSONArray(node.name) ?: JSONArray(), { set(node.name, it) }, context)

        is SettingNode.RowValues -> {
            val values = config.optJSONObject(node.name) ?: JSONObject()
            val fields = rowFields()
            if (fields != null) values.keys().forEach { path ->
                val field = fields[path]
                val chosen = JsonUtils.toList(values.optJSONArray(path) ?: JSONArray())
                UI.Text(Strings.`for`(context = context).shared("settings_count").format(field?.displayName ?: path,
                    chosen.joinToString(", ") { v -> field?.let { app.treelune.core.fields.OptionValues.label(it, v.toString(), context) } ?: v.toString() }), TextType.CAPTION)
            }
        }

        is SettingNode.FieldValues -> {
            val root = requireNotNull(LocalPlace.current) { "A setting's values of fields are drawn inside a SettingsForm" }.root
            val fields = definedFields(node, root)
            if (fields.isNotEmpty()) Titled(node.label, help = node.help) {
                val values = config.optJSONObject(node.name) ?: JSONObject()
                fields.forEach { field ->
                    // Each left empty by default: the entry then takes the field's default value
                    FieldInput(field, JsonUtils.toValue(values.opt(field.name)), { value ->
                        val next = JSONObject(values.toString())
                        if (value == null) next.remove(field.name) else next.put(field.name, JSONObject.wrap(value))
                        set(node.name, next.takeIf { it.length() > 0 })
                    }, context, required = false)
                }
            }
        }
    }
}

/**
 * The fields [node] takes values of, as the config being edited defines them: a field being
 * added, not named yet by the service or still without its label or type, is offered once saved
 * (ConfigFieldValues.fieldsOf says which fields take one).
 */
private fun definedFields(node: SettingNode.FieldValues, root: JSONObject): List<app.treelune.core.fields.FieldDefinition> {
    val defined = root.optJSONArray(node.fields) ?: return emptyList()
    val complete = JSONArray((0 until defined.length()).mapNotNull { defined.optJSONObject(it) }.filter { field ->
        field.optString("name").isNotEmpty() && field.optString("display_name").isNotEmpty() &&
            app.treelune.core.fields.FieldType.entries.any { it.name == field.optString("type") }
    })
    return app.treelune.core.fields.ConfigFieldValues.fieldsOf(node, JSONObject().put(node.fields, complete))
}

/**
 * A list of instants relative to the reference the node names, named once above them: one
 * InstantPicker per element, each with its removal, and the addition of one more, an hour before
 * at first. An element that does not read shows as it is, for the service to name it.
 */
@Composable
private fun InstantsForm(node: SettingNode.Instants, items: JSONArray, onChange: (JSONArray) -> Unit, context: Context) {
    val s = Strings.`for`(context = context)
    val values = (0 until items.length()).map { items.get(it) }
    fun publish(next: List<Any>) = onChange(JSONArray(next))
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        UI.FieldLabel(node.label, node.required)
        UI.Text(text = s.shared("instant_reference").format(node.reference), type = TextType.CAPTION)
        values.forEachIndexed { index, raw ->
            val point = try { app.treelune.core.selection.TimePoint.read(raw) { key -> s.shared(key) } } catch (e: IllegalArgumentException) { null }
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                Box(modifier = Modifier.weight(1f)) {
                    if (point == null) UI.Text(text = raw.toString(), type = TextType.BODY)
                    // Keyed by position and content: a removal above gives the picker below its own value back
                    else key(index, raw.toString()) {
                        app.treelune.core.ui.components.InstantPicker(
                            label = "",
                            value = point,
                            onChange = { changed -> changed?.let { publish(values.toMutableList().also { it[index] = changed.toJson() }) } },
                            precision = app.treelune.core.fields.FieldType.DATETIME,
                            hasReference = true,
                            required = true,
                            shifts = true,
                            relativeOnly = true
                        )
                    }
                }
                UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S,
                    onClick = { publish(values.filterIndexed { i, _ -> i != index }) })
            }
        }
        UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.LABEL, onClick = {
            publish(values + app.treelune.core.selection.TimePoint.Shift(app.treelune.core.selection.ShiftUnit.HOUR, -1).toJson())
        })
    }
}

/**
 * The choice of a field of the rows where the form stands (SettingNode.Field.rowField), by
 * FieldPicker; a name no longer among them shows as it is, for the service to name it.
 */
@Composable
private fun RowFieldChoice(label: String, stored: String?, required: Boolean, onChange: (String?) -> Unit) {
    val fields = rowFields() ?: return UI.LoadingIndicator()
    app.treelune.core.ui.selectors.FieldPicker(
        label = label,
        fields = fields,
        selected = stored?.let { app.treelune.core.ui.selectors.FieldPick.Path(it) },
        onSelect = { pick -> onChange((pick as app.treelune.core.ui.selectors.FieldPick.Path).path) },
        required = required
    )
}

/**
 * A list of zones drawn on the image beside it (SettingNode.ListOf.drawnOn): the image and its
 * zones, then what each zone holds besides its place, under its number on the image.
 */
@Composable
private fun DrawnZones(list: SettingNode.ListOf, config: JSONObject, context: Context, onChange: (JSONArray) -> Unit) {
    val s = Strings.`for`(context = context)
    val image = app.treelune.core.fields.FileField.ids(config.opt(list.drawnOn!!)).firstOrNull()
        ?: return UI.Text(s.shared("image_zone_no_image_yet"), TextType.CAPTION)
    val zones = ElementKeys.objects(config.optJSONArray(list.name))
    app.treelune.core.files.ZonesEditor(image, zones) { onChange(JSONArray(it)) }
    val nodes = (list.item as SettingNode.Item.Of).onScreen
    zones.forEachIndexed { index, zone ->
        UI.Card(type = CardType.DEFAULT) {
            Column(modifier = Modifier.padding(UI.Space.S)) {
                UI.Text(s.shared("image_zone_number").format(index + 1), TextType.CAPTION)
                Into(index) {
                    NodesForm(nodes, nodes, zone, { changed -> onChange(JSONArray(zones.toMutableList().also { it[index] = changed })) }, context, emptyMap())
                }
            }
        }
    }
}

@Composable
private fun ListForm(
    list: SettingNode.ListOf,
    items: JSONArray,
    onChange: (JSONArray) -> Unit,
    context: Context,
    // The object holding the list, where a value's fieldOf finds the tool it names
    holder: JSONObject = JSONObject()
) {
    val values = (0 until items.length()).map { items.get(it) }
    fun publish(next: List<Any>) = onChange(JSONArray(next))
    // The name each value came with, followed through moves, removals and additions
    val origins = LocalListOrigins.current?.takeIf { list.item is SettingNode.Item.Value }
    origins?.start(list.name, values)

    // The elements open, by position: every one starts closed, a new one opens, and several may
    // be open at once. Screen state only, never stored.
    var open by rememberSaveable { mutableStateOf(intArrayOf()) }

    // Positions, not elements, key the column: an edited element is a new object, and keying the
    // items by it would rebuild the field being typed in at every keystroke. Each position comes
    // with its element, so a move taken into account is a list of other content
    val place = LocalPlace.current
    val shown = values.withIndex().filter { !list.hidden(it.value, place?.root ?: holder) }
    UI.ReorderableColumn(
        items = shown,
        key = { it.index },
        onMove = { from, to ->
            // An element keeps its open state where it lands
            val order = values.indices.toMutableList().apply { add(shown[to].index, removeAt(shown[from].index)) }
            open = order.indices.filter { order[it] in open }.toIntArray()
            origins?.moved(list.name, order)
            publish(order.map { values[it] })
        },
        spacing = UI.Space.S
    ) { _, (index, item) ->
        fun remove() {
            open = open.filter { it != index }.map { if (it > index) it - 1 else it }.toIntArray()
            origins?.removed(list.name, index)
            publish(values.toMutableList().also { it.removeAt(index) })
        }
        when (val shape = list.item) {
            is SettingNode.Item.Value -> Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    if (shape.rowField) RowFieldChoice(shape.definition.displayName, item.takeIf { it != JSONObject.NULL } as? String, required = true) { value ->
                        publish(values.toMutableList().also { it[index] = value ?: JSONObject.NULL })
                    }
                    else if (shape.fieldOf != null) ToolFieldChoice(SettingNode.Field(shape.definition, required = true, fieldOf = shape.fieldOf),
                        holder.opt(shape.fieldOf), item.takeIf { it != JSONObject.NULL } as? String, context) { value ->
                        publish(values.toMutableList().also { it[index] = value ?: JSONObject.NULL })
                    }
                    else if (shape.keyOf != null) KeyChoice(shape.definition.displayName, shape.keyOf, holder, item.takeIf { it != JSONObject.NULL } as? String, required = true) { value ->
                        publish(values.toMutableList().also { it[index] = value ?: JSONObject.NULL })
                    }
                    else FieldInput(shape.definition, item.takeIf { it != JSONObject.NULL }, { value ->
                        publish(values.toMutableList().also { it[index] = value ?: JSONObject.NULL })
                    }, context)
                }
                DragHandle()
                UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = { remove() })
            }
            is SettingNode.Item.Of -> UI.Card(type = CardType.DEFAULT) {
                val element = item as? JSONObject ?: JSONObject()
                val pages = LocalPages.current
                // An element holding more than values is a line opening its page
                if (pages != null && shape.nodes.isPage()) {
                    Into(index) {
                        PageLine(
                            title = null,
                            summary = { Summary(list.summary, shape.nodes, element, context) },
                            nodes = shape.onScreen,
                            config = element,
                            context = context,
                            onOpen = { pages.open(Step.Element(list.name, index)) },
                            onChange = { changed -> publish(values.toMutableList().also { it[index] = changed }) }
                        ) {
                            DragHandle()
                            UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = { remove() })
                        }
                    }
                    return@Card
                }
                val isOpen = index in open
                Column {
                    // The summary line opens and closes the element; the handle and the delete button keep
                    // their own gestures
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { open = if (isOpen) open.filter { it != index }.toIntArray() else open + index }
                                .padding(start = UI.Space.M, top = UI.Space.S, bottom = UI.Space.S),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) { Summary(list.summary, shape.nodes, element, context) }
                            UI.Icon(if (isOpen) "chevron-up" else "chevron-down", size = 20.dp)
                        }
                        DragHandle()
                        UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = { remove() })
                    }
                    if (isOpen) {
                        Column(modifier = Modifier.padding(start = UI.Space.M, end = UI.Space.M, bottom = UI.Space.M)) {
                            Into(index) {
                                NodesForm(shape.onScreen, shape.onScreen, element, { changed ->
                                    publish(values.toMutableList().also { it[index] = changed })
                                }, context, emptyMap())
                            }
                        }
                    }
                }
            }
        }
    }
    val pages = LocalPages.current
    UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, size = Size.S, onClick = {
        // A new element starts from its defaults, open to be filled in — on its page when it has
        // one; a value starts empty
        val shape = list.item
        val fresh: Any = when (shape) {
            is SettingNode.Item.Of -> SettingDefaults.of(shape.nodes)
            is SettingNode.Item.Value -> JSONObject.NULL
        }
        origins?.added(list.name)
        publish(values + fresh)
        if (pages != null && shape is SettingNode.Item.Of && shape.nodes.isPage()) pages.open(Step.Element(list.name, values.size))
        else open = open + values.size
    })
}

/**
 * The line that stands for a closed element: the values of its [summary] settings, each shown by
 * its field type and parted by a separator, those without a value left out; an element with none of them says it is
 * untitled.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Summary(summary: List<String>, nodes: List<SettingNode>, element: JSONObject, context: Context) {
    val shown = summary.mapNotNull { key ->
        val value = JsonUtils.toValue(element.opt(key)?.takeIf { it != JSONObject.NULL })
            ?.takeIf { it.toString().isNotEmpty() && it != emptyList<Any>() } ?: return@mapNotNull null
        // A list of values shows them one after the other, each as its field shows it
        Triple(nodes.storedField(key) ?: requireNotNull(nodes.storedValues(key)), value, nodes.storedField(key) == null)
    }
    if (shown.isEmpty()) {
        UI.Text(Strings.`for`(context = context).shared("list_item_untitled"), TextType.CAPTION)
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(UI.Space.S),
        verticalArrangement = Arrangement.spacedBy(UI.Space.XS)
    ) {
        shown.forEachIndexed { i, (definition, value, isList) ->
            // Values side by side would read as one phrase ("Weighed on Date and time")
            if (i > 0) UI.Text(Strings.`for`(context = context).shared("list_item_summary_separator"), TextType.BODY)
            if (isList && value is List<*>) value.forEach { FieldValue(definition, it, context) }
            // A closed line stays a line: a long text is read by opening the element
            else if (definition.type == app.treelune.core.fields.FieldType.TEXT) UI.Text(value.toString(), TextType.BODY, maxLines = 2, fillMaxWidth = false)
            else FieldValue(definition, value, context)
        }
    }
}

/**
 * The name of an element in the path: its [SettingNode.ListOf.summary] values as text, each written
 * by its field (a choice by its option's label, not its stored value), or its position when they
 * are empty.
 */
private fun summaryText(list: SettingNode.ListOf, nodes: List<SettingNode>, element: JSONObject, index: Int, context: Context): String {
    val shown = list.summary.mapNotNull { key ->
        // A reference's name needs a read, which a path written at once does not have: the element's other values name it
        if (nodes.storedField(key)?.type == app.treelune.core.fields.FieldType.REFERENCE) return@mapNotNull null
        when (val value = JsonUtils.toValue(element.opt(key)?.takeIf { it != JSONObject.NULL })) {
            null -> null
            // A list of values is written one element at a time by the field its elements share
            is List<*> -> value.joinToString(", ") { requireNotNull(nodes.storedValues(key)).formatValue(it, context) }.takeIf { it.isNotEmpty() }
            else -> value.toString().takeIf { it.isNotEmpty() }?.let { requireNotNull(nodes.storedField(key)).formatValue(value, context) }
        }
    }
    // Empty, it is named by its place: « Item 1 », the list's label read badly before a number (« Also starts when… 1 »)
    return shown.joinToString(" · ").ifEmpty { Strings.`for`(context = context).shared("settings_list_element").format(index + 1) }
}

/** A card with [label] as its title, closed until it is touched, over [content]. */
@Composable
private fun Folded(label: String, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.padding(UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            Row(modifier = Modifier.clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) { UI.Text(label, TextType.SUBTITLE) }
                UI.Icon(if (open) "chevron-up" else "chevron-down", size = 20.dp)
            }
            if (open) content()
        }
    }
}

/** The choice of an element of a list of the config (SettingNode.KeyOf) by its name; one gone since shows its key. */
@Composable
private fun KeyChoice(label: String, keyOf: SettingNode.KeyOf, holder: JSONObject, stored: String?, required: Boolean, onChange: (String?) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val root = requireNotNull(LocalPlace.current) { "An element of a list is chosen inside a SettingsForm" }.root
    val offered = keyOf.offered(if (keyOf.beside) holder else root)
    // Two elements of one name are told apart by their keys
    fun shown(key: String, name: String) = if (offered.count { it.second == name } > 1) "$name ($key)" else name
    if (offered.isEmpty()) return UI.Text("$label — ${Strings.`for`(context = context).shared("setting_key_none")}", TextType.CAPTION)
    UI.FormSelection(
        label = label,
        options = offered.map { (key, name) -> shown(key, name) },
        selected = stored?.let { key -> offered.firstOrNull { it.first == key }?.let { shown(it.first, it.second) } ?: key } ?: "",
        onSelect = { picked -> onChange(offered.firstOrNull { shown(it.first, it.second) == picked }?.first) },
        required = required
    )
}

/** A card with [label] as its title, over [content]; with [onRemove], a button removing what it holds; with [help], a « ? » beside its title. */
@Composable
private fun Titled(label: String, onRemove: (() -> Unit)? = null, help: SettingNode.Help? = null, content: @Composable () -> Unit) {
    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.padding(UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            // Without a help of its own, its title takes the one it stands in
            val head: @Composable () -> Unit = { Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) { app.treelune.core.ui.components.HelpBeside { UI.Text(label, TextType.SUBTITLE) } }
                onRemove?.let { UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = it) }
            } }
            if (help == null) head() else app.treelune.core.ui.components.WithHelp(help, head)
            content()
        }
    }
}

/**
 * The choice of a field of the tool [tool] designates (SettingNode.Field.fieldOf), a reference or
 * a selection's target, by FieldPicker, the file fields of its kinds alone when it names some;
 * nothing to choose before the tool is. The fields not read are said, never left out in silence.
 */
@Composable
private fun ToolFieldChoice(node: SettingNode.Field, tool: Any?, stored: String?, context: Context, onChange: (String?) -> Unit) {
    val s = remember { Strings.`for`(context = context) }
    val toolId = app.treelune.core.fields.ReferenceTarget.referenceOf((tool as? JSONObject)?.optJSONObject("target") ?: tool)?.id
    var fields by remember { mutableStateOf<Map<String, app.treelune.core.fields.FieldDefinition>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(toolId) {
        error = null
        fields = if (toolId == null) null else try {
            app.treelune.core.fields.ToolFields.filterable(toolId, context, s)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) { error = e.message; null }
    }
    val loaded = fields
    when {
        error != null -> UI.Text(error!!, TextType.ERROR)
        loaded == null -> UI.Text(node.definition.displayName + " — " + s.shared("setting_field_of_tool_first"), TextType.CAPTION)
        else -> app.treelune.core.ui.selectors.FieldPicker(
            label = node.definition.displayName,
            fields = loaded,
            selected = stored?.let { app.treelune.core.ui.selectors.FieldPick.Path(it) },
            onSelect = { pick -> onChange((pick as app.treelune.core.ui.selectors.FieldPick.Path).path) },
            accepts = { field -> node.fieldOfKinds.isEmpty() || (field.type == app.treelune.core.fields.FieldType.FILE &&
                app.treelune.core.fields.FileField.kinds(field.config).any { it in node.fieldOfKinds }) },
            required = node.required
        )
    }
}

package app.treelune.core.background.ui

import app.treelune.core.ui.components.Beside
import app.treelune.core.ui.components.SideBySide
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.treelune.core.background.BackgroundOwner
import app.treelune.core.background.BackgroundSettings
import app.treelune.core.background.PieceKind
import app.treelune.core.background.Shortcut
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.look.TileSize
import app.treelune.core.navigation.Place
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.pageScroll
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The background of a tile and its page (docs/BACKGROUNDS.md, « The settings screen »):
 * from the top, a preview of the tile or of the page, chosen by a switch, fixed while the settings
 * scroll under it; what belongs to the tile or to the page (shown or not, its framing, its
 * strength, brightness and saturation); the dimensions and their weights, common to both; the
 * composition from the back to the front, the scene's block, the pieces and the tile's content,
 * a piece chosen showing its settings under its line; the programs, kept and passengers.
 *
 * Every change is written at once: what is there through `backgrounds.set`, the base values
 * through `backgrounds.set_base`, the programs launched and stopped as they are touched. A number
 * has a slider over its usual values and a field that takes any other; the preview follows the
 * finger (Live), the value written once it rests.
 */
@Composable
fun BackgroundScreen(place: Place.Background) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    val owner = place.owner
    val home = owner == BackgroundOwner.HOME

    var data by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var library by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf(home) }
    var selected by remember { mutableStateOf<String?>(null) }
    var choosingScene by remember { mutableStateOf(false) }
    var addingPiece by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(owner, version) {
        val got = coordinator.processUserAction("backgrounds.get", mapOf("owner" to owner))
        if (got.isSuccess) data = got.data else UI.Toast(got.error ?: s.shared("error_operation_failed"), Duration.LONG)
        val lib = coordinator.processUserAction("backgrounds.library")
        if (lib.isSuccess) library = lib.data
    }
    // Read again when a program, a Task or the AI changes it
    LaunchedEffect(owner) {
        DataChangeNotifier.changes.collect { event -> if (event is DataChangeEvent.BackgroundsChanged && (event.owner == null || event.owner == owner)) version++ }
    }

    /** [action] run with [params]; its refusal said. */
    suspend fun run(action: String, params: Map<String, Any?>): Boolean {
        val result = coordinator.processUserAction("backgrounds.$action", params + ("owner" to owner))
        version++
        if (!result.isSuccess) UI.Toast(result.error ?: s.shared("error_operation_failed"), Duration.LONG)
        // A scene changed: the dimensions it no longer has, which a Task or a program may still set
        (result.data?.get("dimensions_gone") as? List<*>)?.takeIf { it.isNotEmpty() }?.let { gone ->
            val tasks = (result.data?.get("tasks_touched") as? List<*>).orEmpty()
            UI.Toast(if (tasks.isEmpty()) s.shared("background_dimensions_gone").format(gone.joinToString(", "))
                else s.shared("background_dimensions_gone_tasks").format(gone.joinToString(", "), tasks.joinToString(", ")), Duration.LONG)
        }
        return result.isSuccess
    }

    val scroll = rememberScrollState()
    // The height of what stands over the preview, past which the preview stays at the top
    var above by remember { mutableIntStateOf(0) }
    val live = remember { Live() }
    // What was moved is written and read again: the preview goes back to what is there, unless moved again since
    LaunchedEffect(data) {
        val seen = live.moves
        delay(SETTLED_AFTER)
        if (live.moves == seen) live.values.clear()
    }
    val current = data ?: return Column(modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L)) { Head(owner, s) }
    val background = JsonUtils.toJSONObject(current["background"] as Map<String, Any?>)

    /** What is there written with [change] made to a copy of it. */
    fun set(change: (JSONObject) -> Unit) = scope.launch {
        val next = JSONObject(background.toString()).also(change)
        run("set", mapOf("background" to JsonUtils.toMap(next)))
    }

    /** Base values set at once. */
    fun base(values: Map<String, Any?>) = scope.launch { run("set_base", mapOf("values" to values)) }

    val settings = (current["settings"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }.associateBy { it["key"].toString() }
    val dimensions = (current["dimensions"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
    val runs = (current["runs"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
    val scenes = (library?.get("scenes") as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
    val lots = (library?.get("lots") as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
    val tileSize = (current["tile_size"] as? String)?.let { TileSize.ofStored(it) }
    val pieces = background.optJSONArray("pieces")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()

    Column(modifier = Modifier.fillMaxSize().pageScroll(scroll, chatSpace = false).padding(vertical = UI.Space.L)) {
        Box(modifier = Modifier.onGloballyPositioned { above = it.boundsInParent().bottom.roundToInt() }) { Head(owner, s) }
        // The piece chosen, outlined in the preview, which stays at the top while the settings pass under it
        Box(modifier = Modifier.zIndex(1f).offset { androidx.compose.ui.unit.IntOffset(0, (scroll.value - above).coerceAtLeast(0)) }
            .fillMaxWidth().background(CurrentTheme.getCurrentColorScheme().background)) {
            Preview(owner, page, tileSize, selected?.let { it to CurrentTheme.getCurrentColorScheme().primary }, live, app.treelune.core.themes.IconColor.of(current["icon_color"] as? String))
        }
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            if (!home) UI.Tabs(listOf(s.shared("background_tile"), s.shared("background_page")), if (page) 1 else 0) { page = it == 1 }
            // A layer or a piece left empty for want of memory, said with what helps
            val missing by androidx.compose.runtime.produceState(emptyList<String>(), version) {
                value = app.treelune.core.background.Backgrounds.load(context, owner)?.let { GroundImages.missing(context, it) }.orEmpty()
            }
            if (missing.isNotEmpty()) UI.Text(s.shared("background_memory_missing").format(missing.joinToString(", ")), TextType.WARNING)
            SurfaceSettings(if (page) BackgroundSettings.PAGE else BackgroundSettings.TILE, background, settings, s, live,
                onShown = { shown -> set { it.put(if (page) "page" else "tile", shown) } }, onBase = ::base, onHalo = { halo -> set { it.put("halo", halo) } },
                onRows = { key, rows -> set { it.put(key, rows) } })
            if (dimensions.isNotEmpty()) DimensionSettings(dimensions, settings, s, live, onBase = ::base)
            Composition(background, scenes, s, selected, onScene = { choosingScene = true }, onSelect = { selected = it }, onAdd = { addingPiece = true },
                onRemove = { name ->
                    selected = null
                    set { b ->
                        b.put("pieces", JSONArray((0 until b.getJSONArray("pieces").length()).map { b.getJSONArray("pieces").getJSONObject(it) }.filter { it.optString("name") != name }))
                        b.remove("items")
                    }
                },
                pieceSettings = { name ->
                    pieces.firstOrNull { it.optString("name") == name }?.let { piece ->
                        val kind = (lots.firstOrNull { it["id"] == piece.optString("lot") }?.get("pieces") as? List<*>).orEmpty()
                            .mapNotNull { it as? Map<*, *> }.firstOrNull { it["name"] == piece.optString("piece") }?.get("kind")
                        PieceSettings(piece, PieceKind.of(kind as? String), settings, s, live, onBase = ::base,
                            onOn = { on -> set { b -> b.getJSONArray("pieces").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.optString("name") == name }.put("on", on) } } })
                    }
                },
                onLayerOn = { layer, on -> set { b -> b.put("layers_on", (b.optJSONObject("layers_on") ?: JSONObject()).put(layer, on)) } },
                onItems = { items -> set { it.put("items", items) } })
            Programs(background, runs, (current["missing"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> },
                (current["launchers"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }, s,
                onLaunch = { name -> scope.launch { run("launch", mapOf("name" to name)) } },
                onStop = { name -> scope.launch { run("stop", mapOf("name" to name)) } },
                onKeep = { name -> scope.launch { run("keep", mapOf("name" to name)) } },
                onEdit = { index -> editingIndex = index; editing = index?.let { JSONObject(background.getJSONArray("programs").getJSONObject(it).toString()) } ?: ProgramEditing.blank(s) },
                onDelete = { index -> set { b -> b.put("programs", JSONArray((0 until b.getJSONArray("programs").length()).filter { it != index }.map { b.getJSONArray("programs").get(it) })) } })
        }
    }

    if (choosingScene) SceneChoice(scenes, background.optString("scene").takeIf { background.has("scene") }, s,
        onImport = { uri -> scope.launch { coordinator.processUserAction("backgrounds.import", mapOf("uris" to listOf(uri))).let { r -> if (!r.isSuccess) UI.Toast(r.error ?: s.shared("error_operation_failed"), Duration.LONG) }; version++ } },
        onChoose = { id -> choosingScene = false; set { b -> if (id == null) b.put("scene", JSONObject.NULL) else b.put("scene", id); b.remove("items") } },
        onDelete = { id -> scope.launch { coordinator.processUserAction("backgrounds.delete_scene", mapOf("scene" to id)).let { r -> if (!r.isSuccess) UI.Toast(r.error ?: s.shared("error_operation_failed"), Duration.LONG) }; version++ } },
        onDismiss = { choosingScene = false })
    if (addingPiece) PieceChoice(lots, s, onImport = { uri -> scope.launch { coordinator.processUserAction("backgrounds.import", mapOf("uris" to listOf(uri))).let { r -> if (!r.isSuccess) UI.Toast(r.error ?: s.shared("error_operation_failed"), Duration.LONG) }; version++ } },
        onChoose = { lot, piece, at ->
            addingPiece = false
            set { b -> b.put("pieces", (b.optJSONArray("pieces") ?: JSONArray()).put(JSONObject().put("lot", lot).put("piece", piece).apply { at?.let { put("at", it) } })); b.remove("items") }
        },
        onDismiss = { addingPiece = false })
    editing?.let { program ->
        ProgramEditor(program, settings.keys.toList(), dimensions, s,
            onSave = { saved ->
                editing = null
                set { b ->
                    val list = b.optJSONArray("programs") ?: JSONArray()
                    val index = editingIndex
                    if (index == null) list.put(saved) else list.put(index, saved)
                    b.put("programs", list)
                }
            },
            onCancel = { editing = null })
    }
}

/**
 * The head of the page, as a config's page under its root has (SettingsForm): whose background it
 * is, by its name and its kind, then the way back to its configuration over the page's title.
 */
@Composable
private fun Head(owner: String, s: app.treelune.core.strings.StringsContext) {
    val context = LocalContext.current
    val back = { app.treelune.core.navigation.Navigator.pop() }
    val named by androidx.compose.runtime.produceState<Pair<String, String?>?>(null, owner) { value = nameOf(owner, context, s) }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(UI.Space.L)) {
        UI.PageHeader(title = named?.first.orEmpty(), subtitle = named?.second, leftButton = ButtonAction.BACK, onLeftClick = { back() })
        app.treelune.core.fields.settings.PageHeader(s.shared("background_title"), s.shared("settings_back_to_configuration")) { back() }
    }
}

/** The name of the thing [owner] is, and its kind, a tool's its type; the home screen's name alone. */
private suspend fun nameOf(owner: String, context: android.content.Context, s: app.treelune.core.strings.StringsContext): Pair<String, String?> {
    val (kind, id) = BackgroundOwner.parts(owner) ?: return s.shared("nav_home") to null
    val reference = app.treelune.core.selection.Reference(when (kind) {
        "zone" -> ReferenceKind.ZONE
        "tool" -> ReferenceKind.TOOL_INSTANCE
        "variable" -> ReferenceKind.VARIABLE
        "routine" -> ReferenceKind.ROUTINE
        "task" -> ReferenceKind.TASK
        else -> ReferenceKind.READOUT
    }, id)
    val name = try {
        app.treelune.core.fields.referenceTexts(listOf(reference), context).values.single()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: IllegalStateException) {
        app.treelune.core.utils.LogManager.ui("BackgroundScreen: ${e.message}", "ERROR")
        ""
    }
    return name to when (kind) {
        "zone" -> s.shared("label_zone")
        "tool" -> app.treelune.core.database.AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(id)
            ?.let { app.treelune.core.tools.ToolTypeManager.getToolTypeName(it.tooltype, context) }
        else -> s.shared("${kind}_display_name")
    }
}

/** The tile or the page as they show, small, its background alone in its frame. */
@Composable
private fun Preview(owner: String, page: Boolean, size: TileSize?, highlight: Pair<String, androidx.compose.ui.graphics.Color>?, live: Live, color: app.treelune.core.themes.TagColor?) {
    fun Ground?.outlined() = this?.let { Ground(it.painter, it.surface, it.cellPx, it.time, it.scroll, it.missing, highlight, live = live.values) }
    val shown = size?.takeIf { !it.followsContent } ?: TileSize.ofStored("2x2")
    val width = if (page) 4 else shown?.width ?: 2
    val height = shown?.height ?: 2
    val ground = (if (page) rememberGround(owner, GroundSurface.PAGE, 4, color) else rememberGround(owner, GroundSurface.TILE, width, color, height)).outlined()
    // Drawn at its real size, so that it is framed as it is there, then brought down whole to the room it has
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(vertical = UI.Space.S), contentAlignment = Alignment.Center) {
        // A tile as wide and as high as the grid makes it (GridLayout), a page as the screen
        val theme = CurrentTheme.current
        val gap = theme.gridColumnGapPx()
        val cell = gridPitchPx().roundToInt() - gap
        val density = androidx.compose.ui.platform.LocalDensity.current
        val wide = if (page) maxWidth else with(density) { (width * cell + (width - 1) * gap).toDp() }
        val high = if (page) wide * 19 / 9 else (theme.gridRowPx(cell) * height + theme.gridRowGapPx() * (height - 1)).let { with(density) { it.toDp() } }
        val scale = (PREVIEW_HEIGHT.dp / high).coerceAtMost(1f)
        Box(modifier = Modifier.size(wide * scale, high * scale), contentAlignment = Alignment.Center) {
            Box(modifier = Modifier.requiredSize(wide, high).graphicsLayer { scaleX = scale; scaleY = scale }) {
                if (page) CurrentTheme.current.PageGround(null) {
                    CompositionLocalProvider(LocalTileGround provides ground) { Box(modifier = Modifier.fillMaxSize().tileGround()) }
                } else CompositionLocalProvider(LocalTileGround provides ground) {
                    if (owner.startsWith("zone:")) CurrentTheme.current.ZoneCardContainer(null, null, owner, {}, {}) {}
                    else CurrentTheme.current.ToolCardContainer(app.treelune.core.look.TileForm.TEXT, null, null, owner, {}, {}) {}
                }
            }
        }
    }
}

/** The preview's greatest height. */
private const val PREVIEW_HEIGHT = 240

/**
 * The settings being moved by a slider, by their keys (pieces by their names), which the preview
 * shows at once, before they are written. [moves] counts the moves, to tell a setting moved again.
 */
private class Live {
    val values = androidx.compose.runtime.mutableStateMapOf<String, app.treelune.core.background.Setting>()
    var moves = 0

    fun move(key: String, value: app.treelune.core.background.Setting) { values[key] = value; moves++ }
}

/** How long after what was written is read again the preview lets go of what a slider moved: the time to draw it. */
private const val SETTLED_AFTER = 200L

/** The usual values of a number, which its slider covers, by steps of [step]; its field takes any other. */
private class Usual(val min: Double, val max: Double, val step: Double)

/** The usual values of the setting [key]: all it accepts where that is bounded. */
private fun usual(key: String): Usual {
    val surface = key.substringBefore('.').let { it == BackgroundSettings.TILE || it == BackgroundSettings.PAGE }
    return when (key.substringAfterLast('.')) {
        BackgroundSettings.ZOOM -> if (surface) Usual(1.0, 5.0, 0.1) else Usual(0.25, 4.0, 0.05)
        BackgroundSettings.X, BackgroundSettings.Y -> if (surface) Usual(0.0, 100.0, 1.0) else Usual(-25.0, 125.0, 1.0)
        BackgroundSettings.STRENGTH -> Usual(0.0, 100.0, 1.0)
        else -> Usual(0.0, 200.0, 1.0)
    }
}

/**
 * A number written in a field, sent once it reads and the typing pauses; with a [key], a setting's,
 * on one line with a slider before it, its name over it, over its usual values, the preview following it ([live]) unless a program
 * holds the setting. A value past the slider leaves it at its end, untouched until it is moved.
 */
@Composable
private fun NumberSetting(label: String, value: Double?, held: String?, s: app.treelune.core.strings.StringsContext, key: String? = null, live: Live? = null, onValue: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(value?.let { format(it) }.orEmpty()) }
    var slid by remember { mutableStateOf(false) }
    val read = text.replace(',', '.').toDoubleOrNull()
    LaunchedEffect(text) {
        if (read == null || read == value) return@LaunchedEffect
        delay(if (slid) RESTS_AFTER else SEND_AFTER)
        onValue(read)
    }
    val write = { t: String -> slid = false; text = t }
    Column {
        if (key == null) UI.FormField(label = label, value = text, onChange = write, fieldType = app.treelune.core.ui.FieldType.NUMERIC, required = false)
        else Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            val usual = usual(key)
            Box(modifier = Modifier.weight(1f)) {
                UI.SliderField(label = label, value = (read ?: value)?.coerceIn(usual.min, usual.max), onValueChange = { v ->
                    if (v != null) {
                        slid = true
                        text = format(v)
                        if (held == null) live?.move(key, app.treelune.core.background.Setting.Number(v))
                    }
                }, min = usual.min, max = usual.max, step = usual.step, required = true, showValue = false)
            }
            Box(modifier = Modifier.width(NUMBER_WIDTH.dp)) {
                UI.FormField(label = "", value = text, onChange = write, fieldType = app.treelune.core.ui.FieldType.NUMERIC, required = true, contentDescription = label, labelAbove = false)
            }
        }
        held?.let { UI.Text(s.shared("background_held_by").format(it), TextType.CAPTION) }
    }
}

/** The width of a number's field beside its slider: four digits and a sign. */
private const val NUMBER_WIDTH = 84

/** How long a slider rests before its value is written. */
private const val RESTS_AFTER = 250L

/** How long the typing pauses before a number is sent. */
private const val SEND_AFTER = 600L

/** [v] without a trailing « .0 ». */
internal fun format(v: Double): String = if (v == Math.rint(v)) v.toLong().toString() else v.toString()

/** A setting's base value as a number, null for another. */
private fun baseNumber(settings: Map<String, Map<*, *>>, key: String): Double? = (settings[key]?.get("base") as? Number)?.toDouble()

private fun heldBy(settings: Map<String, Map<*, *>>, key: String): String? = settings[key]?.get("held_by") as? String

/** What belongs to the tile or to the page: shown or not, its framing, strength, brightness, saturation. */
@Composable
private fun SurfaceSettings(surface: String, background: JSONObject, settings: Map<String, Map<*, *>>, s: app.treelune.core.strings.StringsContext, live: Live,
                            onShown: (Boolean) -> Unit, onBase: (Map<String, Any?>) -> Unit, onHalo: (String) -> Unit, onRows: (String, Int) -> Unit) {
    UI.Card(type = CardType.DEFAULT, size = Size.M) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared(if (surface == BackgroundSettings.TILE) "background_tile" else "background_page"), TextType.SUBTITLE)
            UI.Switch(checked = background.optBoolean(surface, surface == BackgroundSettings.TILE), onCheckedChange = onShown,
                label = s.shared(if (surface == BackgroundSettings.TILE) "background_tile_shown" else "background_page_shown"))
            BackgroundSettings.surfaceKeys(surface).forEach { key ->
                NumberSetting(s.shared("background_setting_${key.substringAfter('.')}"), baseNumber(settings, key), heldBy(settings, key), s, key, live) { onBase(mapOf(key to it)) }
            }
            // The empty rows the page keeps at its top and its bottom, to show the landscape its tiles cover
            if (surface == BackgroundSettings.PAGE) listOf("rows_top", "rows_bottom").forEach { key ->
                NumberSetting(s.shared("background_$key"), background.optInt(key, 0).toDouble(), null, s) { onRows(key, it.toInt()) }
            }
            // What the theme adds around the icons and texts because of the background, the tile's and the page's alike
            val halos = app.treelune.core.background.Halo.entries
            UI.Text(s.shared("background_halo"), TextType.LABEL)
            UI.Tabs(halos.map { s.shared("background_halo_${it.stored}") }, halos.indexOfFirst { it.stored == background.optString("halo", "neutral") }.coerceAtLeast(0)) { onHalo(halos[it].stored) }
            UI.Text(s.shared("background_halo_help"), TextType.CAPTION)
        }
    }
}

/** Each dimension: a line per value, its name as a button giving it all the weight, its slider beside. */
@Composable
private fun DimensionSettings(dimensions: List<Map<*, *>>, settings: Map<String, Map<*, *>>, s: app.treelune.core.strings.StringsContext, live: Live, onBase: (Map<String, Any?>) -> Unit) {
    UI.Card(type = CardType.DEFAULT, size = Size.M) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared("background_dimensions"), TextType.SUBTITLE)
            dimensions.forEach { d ->
                val name = d["name"].toString()
                val values = (d["values"] as? List<*>).orEmpty().map { it.toString() }
                val weights = (settings[name]?.get("base") as? Map<*, *>).orEmpty().mapKeys { it.key.toString() }.mapValues { (it.value as? Number)?.toDouble() ?: 0.0 }
                // The weights as they are moved, written once the sliders rest
                var moved by remember(weights) { mutableStateOf(weights) }
                LaunchedEffect(moved) {
                    if (moved == weights) return@LaunchedEffect
                    delay(RESTS_AFTER)
                    onBase(mapOf(name to moved))
                }
                val held = heldBy(settings, name)
                UI.Text(name, TextType.LABEL)
                held?.let { UI.Text(s.shared("background_held_by").format(it), TextType.CAPTION) }
                values.forEach { value ->
                    SideBySide(listOf(
                        Beside(listOf(value), type = TextType.LABEL) {
                            UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { onBase(mapOf(name to value)) }) { UI.Text(value, TextType.LABEL) }
                        },
                        Beside(emptyList(), weight = 2f) {
                            UI.SliderField(label = "", value = moved[value] ?: 0.0, onValueChange = { w ->
                                if (w != null) {
                                    moved = values.associateWith { v -> if (v == value) w else moved[v] ?: 0.0 }
                                    if (held == null) live.move(name, app.treelune.core.background.Setting.Mix(moved))
                                }
                            }, min = 0.0, max = 100.0, step = 1.0, required = true)
                        }
                    ))
                }
            }
        }
    }
}

/**
 * The settings of the piece chosen, under its line in the pile: its place along the axes its
 * [kind] has (a corner's, a frieze's and an ambiance's is fixed), its zoom, where it shows.
 */
@Composable
private fun PieceSettings(piece: JSONObject, kind: PieceKind?, settings: Map<String, Map<*, *>>, s: app.treelune.core.strings.StringsContext, live: Live,
                          onBase: (Map<String, Any?>) -> Unit, onOn: (String) -> Unit) {
    val name = piece.optString("name")
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        val axes = when (kind) {
            PieceKind.FREE -> listOf(true, false)
            PieceKind.EDGE -> listOfNotNull(app.treelune.core.background.Spot.of(piece.optString("at"))?.across)
            else -> emptyList()
        }
        axes.forEach { across ->
            val key = "$name.${if (across) BackgroundSettings.X else BackgroundSettings.Y}"
            val base = settings[key]?.get("base")
            NumberSetting(s.shared(if (across) "background_piece_x" else "background_piece_y"), (base as? Number)?.toDouble(), heldBy(settings, key), s, key, live) { onBase(mapOf(key to it)) }
            // The places a number cannot say, in their order along the axis, on one line
            Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                Shortcut.entries.forEach { shortcut ->
                    val stored = if (across) shortcut.x else shortcut.y
                    val said = s.shared("background_shortcut_$stored")
                    Box(modifier = Modifier.weight(1f).semantics { contentDescription = said }) {
                        CompositionLocalProvider(app.treelune.core.ui.components.LocalButtonFill provides true) {
                            UI.Button(type = if (base == stored) ButtonType.PRIMARY else ButtonType.DEFAULT, size = Size.XS, onClick = { onBase(mapOf(key to stored)) }) {
                                UI.Text(s.shared("background_shortcut_short_$stored"), TextType.CAPTION)
                            }
                        }
                    }
                }
            }
        }
        val zoom = "$name.${BackgroundSettings.ZOOM}"
        NumberSetting(s.shared("background_setting_zoom"), baseNumber(settings, zoom), heldBy(settings, zoom), s, zoom, live) { onBase(mapOf(zoom to it)) }
        Surfaces(piece.optString("on", "both"), s, onOn)
    }
}

/** Where a layer or a piece shows: the tile, the page, or both. */
@Composable
private fun Surfaces(on: String, s: app.treelune.core.strings.StringsContext, onOn: (String) -> Unit) {
    val choices = listOf("tile", "page", "both")
    UI.Tabs(choices.map { s.shared("background_on_$it") }, choices.indexOf(on).coerceAtLeast(0)) { onOn(choices[it]) }
}

/**
 * The composition from the back to the front: the scene's name, which changes it, then one pile,
 * always whole, so that what stands between two things is seen. A layer of the scene is a small
 * line that says so, without a handle, its order being the scene's; touched, it opens where it
 * shows. The pieces and the tile's content slide by their handle anywhere, between two layers
 * too; the piece chosen ([selected]) has its button filled, what removes it at the end of its
 * line, and its settings under it ([pieceSettings]). « Add a piece » at its end.
 */
@Composable
private fun Composition(background: JSONObject, scenes: List<Map<*, *>>, s: app.treelune.core.strings.StringsContext, selected: String?, onScene: () -> Unit, onSelect: (String?) -> Unit,
                        onAdd: () -> Unit, onLayerOn: (String, String) -> Unit, onItems: (JSONArray) -> Unit,
                        onRemove: (String) -> Unit, pieceSettings: @Composable (String) -> Unit) {
    val items = background.optJSONArray("items")?.let { a -> (0 until a.length()).map { a.get(it) } }.orEmpty()
    val sceneId = background.optString("scene").takeIf { background.has("scene") && it.isNotEmpty() }
    val sceneName = sceneId?.let { id -> scenes.firstOrNull { it["id"] == id }?.get("name")?.toString() ?: id }
    val layersOn = background.optJSONObject("layers_on") ?: JSONObject()
    // The layer whose settings are open, in its place in the pile
    var layerOpen by remember(sceneId) { mutableStateOf<String?>(null) }
    UI.Card(type = CardType.DEFAULT, size = Size.M) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared("background_composition"), TextType.SUBTITLE)
            UI.Text(s.shared("background_composition_help"), TextType.CAPTION)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                Box(modifier = Modifier.weight(1f)) { UI.Text(sceneName?.let { s.shared("background_scene_named").format(it) } ?: s.shared("background_scene_none"), TextType.BODY) }
                UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = onScene) { UI.Text(s.shared("background_scene_change"), TextType.LABEL) }
            }
            val keyed = items.map { item -> when (item) { is JSONObject -> if (item.has("layer")) "layer:${item.getString("layer")}" else "piece:${item.getString("piece")}"; else -> "content" } }
            UI.ReorderableColumn(items = keyed, onMove = { from, to ->
                val moved = keyed.toMutableList().apply { add(to, removeAt(from)) }
                // The layers keep the scene's order: only a piece or the content moves
                if (moved.filter { it.startsWith("layer:") } == keyed.filter { it.startsWith("layer:") }) onItems(JSONArray(moved.map { k ->
                    when {
                        k == "content" -> "content"
                        k.startsWith("layer:") -> JSONObject().put("layer", k.removePrefix("layer:"))
                        else -> JSONObject().put("piece", k.removePrefix("piece:"))
                    }
                }))
            }) { _, key ->
                when {
                    key.startsWith("layer:") -> {
                        val layer = key.removePrefix("layer:")
                        val on = layersOn.optString(layer, "both")
                        Column {
                            Row(modifier = Modifier.fillMaxWidth().clickable { layerOpen = layer.takeIf { it != layerOpen } }.padding(horizontal = UI.Space.M, vertical = UI.Space.S),
                                horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.weight(1f)) { UI.Text(layer, TextType.CAPTION) }
                                UI.Text(s.shared("background_layer_on_$on"), TextType.CAPTION)
                            }
                            if (layerOpen == layer) Surfaces(on, s) { onLayerOn(layer, it) }
                        }
                    }
                    key == "content" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.weight(1f)) { UI.Text(s.shared("background_content"), TextType.STRONG) }
                        DragHandle()
                    }
                    else -> {
                        val piece = key.removePrefix("piece:")
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.weight(1f)) {
                                    UI.Button(type = if (piece == selected) ButtonType.PRIMARY else ButtonType.DEFAULT, size = Size.S, onClick = { onSelect(piece.takeIf { it != selected }) }) {
                                        UI.Text(piece, TextType.LABEL)
                                    }
                                }
                                DragHandle()
                                if (piece == selected) UI.ActionButton(ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, requireConfirmation = true,
                                    confirmMessage = s.shared("background_piece_remove_confirm").format(piece), onClick = { onRemove(piece) })
                            }
                            if (piece == selected) Box(modifier = Modifier.padding(start = UI.Space.M, top = UI.Space.S, bottom = UI.Space.M)) { pieceSettings(piece) }
                        }
                    }
                }
            }
            UI.ActionButton(ButtonAction.ADD, onClick = onAdd)
        }
    }
}

/** The scenes of the library, and none; « Import… » a `.zip`. */
@Composable
private fun SceneChoice(scenes: List<Map<*, *>>, current: String?, s: app.treelune.core.strings.StringsContext, onImport: (String) -> Unit, onChoose: (String?) -> Unit,
                        onDelete: (String) -> Unit, onDismiss: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { onImport(it.toString()) } }
    UI.Dialog(type = DialogType.SELECTION, onConfirm = onDismiss, onCancel = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared("background_scene_choose"), TextType.SUBTITLE)
            UI.Button(type = if (current == null) ButtonType.PRIMARY else ButtonType.DEFAULT, size = Size.M, onClick = { onChoose(null) }) { UI.Text(s.shared("background_scene_none"), TextType.LABEL) }
            scenes.forEach { scene ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        UI.Button(type = if (scene["id"] == current) ButtonType.PRIMARY else ButtonType.DEFAULT, size = Size.M, onClick = { onChoose(scene["id"].toString()) }) {
                            UI.Text(scene["name"].toString(), TextType.LABEL)
                        }
                    }
                    UI.ActionButton(ButtonAction.DELETE, display = ButtonDisplay.ICON, requireConfirmation = true,
                        confirmMessage = s.shared("background_scene_delete_confirm").format(scene["name"].toString()), onClick = { onDelete(scene["id"].toString()) })
                }
            }
            if (scenes.isEmpty()) UI.Text(s.shared("background_library_empty"), TextType.CAPTION)
            UI.Button(type = ButtonType.DEFAULT, size = Size.M, onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                UI.Text(s.shared("background_import"), TextType.LABEL)
            }
            app.treelune.core.ui.components.PackFormatButton(app.treelune.core.ui.components.PackFormat.BACKGROUNDS)
        }
    }
}

/** A piece from a lot of the library: the lot, its piece, its corner or its edge when it has some. */
@Composable
private fun PieceChoice(lots: List<Map<*, *>>, s: app.treelune.core.strings.StringsContext, onImport: (String) -> Unit, onChoose: (String, String, String?) -> Unit, onDismiss: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { onImport(it.toString()) } }
    var lot by remember { mutableStateOf<Map<*, *>?>(null) }
    var piece by remember { mutableStateOf<Map<*, *>?>(null) }
    UI.Dialog(type = DialogType.SELECTION, onConfirm = onDismiss, onCancel = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared("background_piece_add"), TextType.SUBTITLE)
            when {
                lot == null -> {
                    lots.forEach { l -> UI.Button(type = ButtonType.DEFAULT, size = Size.M, onClick = { lot = l }) { UI.Text(l["name"].toString(), TextType.LABEL) } }
                    if (lots.isEmpty()) UI.Text(s.shared("background_library_empty"), TextType.CAPTION)
                    UI.Button(type = ButtonType.DEFAULT, size = Size.M, onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                        UI.Text(s.shared("background_import"), TextType.LABEL)
                    }
                    app.treelune.core.ui.components.PackFormatButton(app.treelune.core.ui.components.PackFormat.BACKGROUNDS)
                }
                piece == null -> (lot!!["pieces"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }.forEach { p ->
                    UI.Button(type = ButtonType.DEFAULT, size = Size.M, onClick = {
                        val spots = (p["spots"] as? List<*>).orEmpty()
                        if (spots.isEmpty()) onChoose(lot!!["id"].toString(), p["name"].toString(), null) else piece = p
                    }) { UI.Text("${p["name"]} · ${s.shared("background_kind_${p["kind"]}")}", TextType.LABEL) }
                }
                else -> (piece!!["spots"] as? List<*>).orEmpty().forEach { spot ->
                    UI.Button(type = ButtonType.DEFAULT, size = Size.M, onClick = { onChoose(lot!!["id"].toString(), piece!!["name"].toString(), spot.toString()) }) {
                        UI.Text(s.shared("background_spot_$spot"), TextType.LABEL)
                    }
                }
            }
        }
    }
}

/**
 * The programs: those kept, each with its state, launched or stopped by a touch, changed or
 * deleted; the passengers running, stopped or kept; the lines whose target is missing, said.
 */
@Composable
private fun Programs(background: JSONObject, runs: List<Map<*, *>>, missing: List<Map<*, *>>, launchers: List<Map<*, *>>, s: app.treelune.core.strings.StringsContext,
                     onLaunch: (String) -> Unit, onStop: (String) -> Unit, onKeep: (String) -> Unit, onEdit: (Int?) -> Unit, onDelete: (Int) -> Unit) {
    val programs = background.optJSONArray("programs")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
    UI.Card(type = CardType.DEFAULT, size = Size.M) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared("background_programs"), TextType.SUBTITLE)
            programs.forEachIndexed { index, program ->
                val name = program.optString("name")
                val run = runs.firstOrNull { it["name"] == name && it["transient"] != true }
                val state = when (run?.get("state")) { "running" -> "background_state_running"; "waiting" -> "background_state_waiting"; else -> "background_state_stopped" }
                Column {
                    UI.Text(name, TextType.STRONG)
                    UI.Text(s.shared(state) + (run?.get("launched_by")?.let { " · " + s.shared("background_launched_by").format(it) } ?: ""), TextType.CAPTION)
                    missing.filter { it["program"] == name }.forEach { UI.Text(s.shared("background_line_missing").format(it["setting"]), TextType.WARNING) }
                    app.treelune.core.ui.components.ButtonRow {
                        if (run == null) UI.Button(type = ButtonType.PRIMARY, size = Size.S, onClick = { onLaunch(name) }) { UI.Text(s.shared("background_launch"), TextType.LABEL) }
                        else UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { onStop(name) }) { UI.Text(s.shared("background_stop"), TextType.LABEL) }
                        UI.ActionButton(ButtonAction.EDIT, display = ButtonDisplay.ICON, onClick = { onEdit(index) })
                        UI.ActionButton(ButtonAction.DELETE, display = ButtonDisplay.ICON, requireConfirmation = true, onClick = { onDelete(index) })
                    }
                }
            }
            if (programs.isEmpty()) UI.Text(s.shared("background_programs_none"), TextType.CAPTION)
            UI.ActionButton(ButtonAction.ADD, onClick = { onEdit(null) })
            // Who else launches programs here, and on what
            if (launchers.isNotEmpty()) {
                UI.Text(s.shared("background_launchers"), TextType.LABEL)
                launchers.forEach { l ->
                    val on = (l["settings"] as? List<*>).orEmpty().joinToString(", ")
                    UI.Text(s.shared(if (l["all"] == true) "background_launcher_all" else "background_launcher").format(l["task"], l["program"], on), TextType.CAPTION)
                }
            }
            val passengers = runs.filter { it["transient"] == true }
            if (passengers.isNotEmpty()) {
                UI.Text(s.shared("background_passengers"), TextType.LABEL)
                passengers.forEach { run ->
                    val name = run["name"].toString()
                    Column {
                        UI.Text(name, TextType.STRONG)
                        UI.Text(s.shared(if (run["state"] == "waiting") "background_state_waiting" else "background_state_running") +
                            (run["launched_by"]?.let { " · " + s.shared("background_launched_by").format(it) } ?: ""), TextType.CAPTION)
                        app.treelune.core.ui.components.ButtonRow {
                            UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { onStop(name) }) { UI.Text(s.shared("background_stop"), TextType.LABEL) }
                            UI.Button(type = ButtonType.PRIMARY, size = Size.S, onClick = { onKeep(name) }) { UI.Text(s.shared("background_keep"), TextType.LABEL) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The line of a config that opens the background of its thing (Place.Background): its label and
 * what it shows now, a scene's name or none. Absent for a thing not created yet, which has no
 * background to hold.
 */
@Composable
fun BackgroundLine(owner: String?, zoneId: String?) {
    if (owner == null) return
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val version by app.treelune.core.background.Backgrounds.version.collectAsState()
    val loaded by androidx.compose.runtime.produceState<app.treelune.core.background.Backgrounds.Loaded?>(null, owner, version) {
        value = app.treelune.core.background.Backgrounds.load(context, owner)
    }
    val summary = loaded?.takeIf { !it.background.empty }?.let { l ->
        listOfNotNull(l.scene?.name, l.background.pieces.size.takeIf { it > 0 }?.let { s.shared("background_pieces_count").format(it) }).joinToString(" · ")
    } ?: s.shared("background_none")
    UI.Card(type = CardType.DEFAULT) {
        app.treelune.core.fields.settings.PageLine(
            title = { UI.Text(s.shared("background_title"), TextType.LABEL) },
            summary = { UI.Text(summary, TextType.BODY) },
            nodes = emptyList(),
            config = JSONObject(),
            context = context,
            onOpen = { app.treelune.core.navigation.Navigator.push(Place.Background(owner, zoneId)) },
            trailing = {}
        )
    }
}

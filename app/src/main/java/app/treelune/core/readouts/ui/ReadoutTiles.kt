package app.treelune.core.readouts.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.grid.Grid
import app.treelune.core.look.Look
import app.treelune.core.look.Looks
import app.treelune.core.navigation.Navigator
import app.treelune.core.navigation.Place
import app.treelune.core.readouts.ReadoutSettings
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.services.VariableService
import app.treelune.core.strings.Strings
import app.treelune.core.themes.IconColor
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.CardType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/** A readout as readouts.list gives it: its look, its place among its section's tools, its settings, what it reads. */
data class ReadoutRow(
    val id: String,
    val zoneId: String,
    val group: String?,
    val look: Look,
    val gridX: Int,
    val gridY: Int,
    val settings: JSONObject,
    val toolsRead: Set<String>,
    /** The zone of the tool or the zone it opens; null for the app */
    val targetZoneId: String?,
    /** Hidden from its page, in its section's hidden part (docs/UI.md, « Hidden tiles ») */
    val hidden: Boolean = false
) {
    val tile: Grid.Tile get() = look.tileSize.cells.let { Grid.Tile(id, gridX, gridY, it.width, it.height) }

    /** The places it rises to besides its own tile. */
    val places: Set<ReadoutSettings.Place> get() = ReadoutSettings.places(settings)

    companion object {
        fun of(map: Map<*, *>): ReadoutRow {
            val settings = JsonUtils.toJSONObject((map["settings"] as Map<*, *>).entries.associate { it.key.toString() to it.value })
            return ReadoutRow(
                id = map["id"] as String,
                zoneId = map["zone_id"] as String,
                group = settings.optString("group").takeIf { it.isNotEmpty() },
                look = Looks.read(ReadoutSettings.LOOK, settings),
                gridX = (map["grid_x"] as Number).toInt(),
                gridY = (map["grid_y"] as Number).toInt(),
                settings = settings,
                toolsRead = (map["tools_read"] as? List<*>)?.map { it.toString() }?.toSet() ?: emptySet(),
                targetZoneId = map["target_zone_id"] as? String,
                hidden = map["hidden"] as Boolean
            )
        }

        /** Every readout of the app, or the error that kept them from being read. */
        suspend fun all(coordinator: Coordinator): Result<List<ReadoutRow>> {
            val result = coordinator.processUserAction("readouts.list_all", emptyMap())
            if (!result.isSuccess) return Result.failure(IllegalStateException(result.error ?: ""))
            return Result.success((result.data?.get("readouts") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { of(it) })
        }
    }
}

/**
 * What a readout says now: its core, its sentence, its colour, whether it signals, its gauge (0
 * to 1, null without one) or why its gauge computes nothing.
 */
data class ReadoutShown(val core: String, val text: String, val color: TagColor?, val signal: Boolean,
                        val gauge: Float? = null, val gaugeFailure: String? = null)

/**
 * What [readout] says now, null while it is first read; read again when an entry of a tool it
 * reads changes, or a variable, or the readouts themselves. A read that fails says why in its place.
 */
@Composable
fun rememberReadoutShown(readout: ReadoutRow): ReadoutShown? {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var shown by app.treelune.core.ui.rememberShown<ReadoutShown?>("readout:${readout.id}") { null }
    var version by remember { mutableStateOf(0) }
    LaunchedEffect(readout.toolsRead) {
        DataChangeNotifier.changes.collect { event ->
            val read = event is DataChangeEvent.ToolDataChanged &&
                (event.toolInstanceId in readout.toolsRead || VariableService.ANY_TOOL in readout.toolsRead)
            if (read || event is DataChangeEvent.VariablesChanged) version++
        }
    }
    LaunchedEffect(readout, version) { shown = readoutShown(readout.id, context) }
    return shown
}

/** What the readout [readoutId] says now (rememberReadoutShown), read once: a widget reads it so. A read that fails says why in its place. */
suspend fun readoutShown(readoutId: String, context: android.content.Context): ReadoutShown {
    val s = Strings.`for`(context = context)
    val result = Coordinator(context).processUserAction("readouts.read", mapOf("readout_id" to readoutId))
    return if (!result.isSuccess) (result.error ?: s.shared("field_reference_unreadable")).let { ReadoutShown(it, it, null, false) }
    else ReadoutShown(result.data?.get("core") as? String ?: "", result.data?.get("text") as? String ?: "",
        IconColor.of(result.data?.get("color") as? String), result.data?.get("signal") == true,
        (result.data?.get("gauge") as? Number)?.toFloat(), result.data?.get("gauge_failure") as? String)
}

/** Opens what [readout] leads to: the home screen, a zone, a tool. */
fun openTarget(readout: ReadoutRow) {
    when (val place = targetPlace(readout)) {
        null -> {}
        Place.Home -> Navigator.popTo(0)
        else -> Navigator.push(place)
    }
}

/** The place [readout] leads to: the home screen, a zone, a tool; null for none. */
fun targetPlace(readout: ReadoutRow): Place? {
    val target = ReferenceTarget.referenceOf(readout.settings.opt(ReadoutSettings.TARGET)) ?: return null
    return when (target.kind) {
        ReferenceKind.APP -> Place.Home
        ReferenceKind.ZONE -> target.id?.let { Place.Zone(it) }
        ReferenceKind.TOOL_INSTANCE -> readout.targetZoneId?.let { zoneId -> target.id?.let { Place.Tool(it, zoneId) } }
        else -> null
    }
}

/** Opens [readout]'s config. */
fun configure(readout: ReadoutRow) = Navigator.push(Place.ReadoutConfig(readout.zoneId, readout.id))

/**
 * A readout's sentence, or its core when [short], in its colour (UI.Tag), or plain without one
 * (nothing for a readout that is its gauge alone);
 * under it, its gauge across the width in the same colour (UI.Gauge), or « ? » where a gauge
 * computes nothing, as a value that gave nothing shows in the sentence. [centred] centres the
 * sentence over its gauge, as a second cell in icons shows it.
 */
@Composable
fun ReadoutSentence(shown: ReadoutShown?, maxLines: Int = 2, short: Boolean = false, centred: Boolean = false) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    if (shown == null) {
        UI.Text(s.shared("tools_loading"), TextType.BODY, maxLines = maxLines)
        return
    }
    val written = if (short) shown.core else shown.text
    // A readout without a core is its gauge alone
    val sentence: @Composable () -> Unit = {
        if (written.isBlank()) Unit
        else if (shown.color != null) UI.Tag(written, shown.color, maxLines) else UI.Text(written, TextType.BODY, maxLines = maxLines)
    }
    if (shown.gauge == null && shown.gaugeFailure == null) {
        sentence()
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS),
        horizontalAlignment = if (centred) androidx.compose.ui.Alignment.CenterHorizontally else androidx.compose.ui.Alignment.Start) {
        sentence()
        if (shown.gauge != null) UI.Gauge(shown.gauge, shown.color)
        else UI.Text(s.shared("readout_value_missing"), TextType.CAPTION, maxLines = 1)
    }
}

/**
 * A readout's own tile among its section's tools (UI.LookCard): its look, its core as its
 * summary, its whole sentence where its tile shows neither its header nor its name; its core
 * beside or under its icon. Touching it
 * opens its target, a long touch its config.
 */
@Composable
fun ReadoutCard(readout: ReadoutRow) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val shown = rememberReadoutShown(readout)
    UI.LookCard(
        look = readout.look,
        subtitle = s.shared("readout_display_name"),
        seed = readout.id,
        // Never the mark of an entry waiting: its colour says it, where its sentence shows
        waiting = false,
        running = false,
        onClick = { openTarget(readout) },
        onLongClick = { configure(readout) },
        // Its name in sight, its core says the rest; without it, its whole sentence, which says what it speaks of;
        // on as many lines as its part holds, the last cut by « … »
        summary = { ReadoutSentence(shown, maxLines = Int.MAX_VALUE, short = app.treelune.core.ui.components.LocalTileNamed.current) },
        glance = { ReadoutSentence(shown, maxLines = Int.MAX_VALUE, short = app.treelune.core.ui.components.LocalTileNamed.current) },
        body = { },
        // Beside its icon in a pair, or under it: its core in the colour of its state; a touch opens its target
        second = { ReadoutSentence(shown, maxLines = 1, short = true, centred = true) },
        value = { ReadoutSentence(shown, maxLines = 1, short = true, centred = true) }
    )
}

/**
 * The readouts that rise to one place, gathered in one card: each its icon and its sentence in
 * its colour, in the order given (the tree's), a line each or two side by side in [columns]
 * (ReadoutColumns), read along the rows. A line touched opens its target, held its config.
 * Nothing when there are none.
 */
@Composable
fun ReadoutLines(readouts: List<ReadoutRow>, maxLines: Int? = null, columns: Int = LocalReadoutColumns.current) {
    if (readouts.isEmpty()) return
    val shownOnes = if (maxLines != null) readouts.take(maxLines) else readouts
    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            shownOnes.chunked(columns.coerceAtLeast(1)).forEach { row ->
                if (columns <= 1) row.forEach { readout -> ReadoutLine(readout) }
                else androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.M)) {
                    // Each its share of the width, a row short of one keeping the empty share
                    row.forEach { readout -> androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { ReadoutLine(readout) } }
                    repeat(columns - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** One readout on a line of a gathered card, its sentence, or its core when [short], wrapping over [maxLines] lines at most. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ReadoutLine(readout: ReadoutRow, maxLines: Int = 2, short: Boolean = false) {
    val shown = rememberReadoutShown(readout)
    Row(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = { openTarget(readout) }, onLongClick = { configure(readout) }),
        horizontalArrangement = Arrangement.spacedBy(UI.Space.S),
        verticalAlignment = Alignment.CenterVertically
    ) {
        readout.look.iconName?.let { UI.ItemIcon(it, IconColor.of(readout.look.iconColor), UI.ReadoutIcon, app.treelune.core.themes.SmallIcon.READOUT) }
        ReadoutSentence(shown, maxLines, short)
    }
}

/** The readouts among [readouts] that rise to [place], in the order of the tree given by [zoneOrder] (zone ids) and each zone's [groupsOf]. */
fun risingTo(readouts: List<ReadoutRow>, place: ReadoutSettings.Place, zoneOrder: List<String>, groupsOf: (String) -> List<String>): List<ReadoutRow> =
    readouts.filter { place in it.places }.sortedWith(compareBy<ReadoutRow>(
        { zoneOrder.indexOf(it.zoneId).let { i -> if (i < 0) Int.MAX_VALUE else i } },
        { groupsOf(it.zoneId).indexOf(it.group).let { i -> if (i < 0) Int.MAX_VALUE else i } },
        { it.gridY }, { it.gridX }
    ))

/** The columns of the cards gathering readouts on the screen being drawn (ReadoutColumns), one by default. */
val LocalReadoutColumns = androidx.compose.runtime.compositionLocalOf { 1 }

/**
 * [content] with the columns of its gathered readouts: [zone]'s setting (null for the home
 * screen), else the home screen's, read from its settings and again when they change; one in one
 * column.
 */
@Composable
fun ProvideReadoutColumns(zone: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var home by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        suspend fun read() {
            val result = Coordinator(context).processUserAction("app_config.get", mapOf("category" to app.treelune.core.database.entities.AppSettingCategories.MAIN_SCREEN))
            if (result.isSuccess) home = (result.data?.get("settings") as? Map<*, *>)?.get(app.treelune.core.readouts.ReadoutColumns.KEY) as? String
        }
        read()
        app.treelune.core.utils.DataChangeNotifier.changes.collect { if (it is app.treelune.core.utils.DataChangeEvent.AppConfigChanged) read() }
    }
    val columns = app.treelune.core.readouts.ReadoutColumns.of(zone, home, app.treelune.core.themes.CurrentTheme.oneColumn)
    androidx.compose.runtime.CompositionLocalProvider(LocalReadoutColumns provides columns, content = content)
}

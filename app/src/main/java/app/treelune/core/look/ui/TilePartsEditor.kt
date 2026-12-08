package app.treelune.core.look.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import app.treelune.core.gestures.PieceGestures
import app.treelune.core.grid.Grid
import app.treelune.core.look.LookSpec
import app.treelune.core.look.TileLayouts
import app.treelune.core.look.TileOffer
import app.treelune.core.look.TileParts
import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Part
import app.treelune.core.look.TileSize
import app.treelune.core.strings.StringsContext
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.GridTileState
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.SectionTile

/**
 * The editor of a tile's parts in its config (docs/design/tile-display.md, « Le cadre dans la
 * config »), the same for every owner: for a thing, the presets that fill its frame in one touch
 * (TileLayouts.Preset); its own parts, each checked or not, with its size and its options; for a
 * zone, its pieces too, parts of its things, added through the thing browser; then the grid of
 * four columns where the frame of [size] stands out, every part a block named by what it is — a
 * body that grows a block of fixed height marked so —, one touched chosen and moved by the
 * arrows, never sized there. A part goes wholly in the frame or wholly outside it, where it is not
 * shown: what does not hold says so under the grid (TileLayouts.check), as saving would.
 *
 * [gestures], the owner's own (a tool's, a routine's, a Task's), for a gesture on its icon or its
 * pair; [zoneId], a zone's, whose things are read for its pieces (null while it is created).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TilePartsEditor(spec: LookSpec, size: TileSize, parts: List<Part>, gestures: PieceGestures, zoneId: String?, s: StringsContext, onChange: (List<Part>) -> Unit) {
    val context = LocalContext.current
    // A zone's things, by id, with what each can show and its gestures
    var things by remember { mutableStateOf<Map<String, SectionTile>>(emptyMap()) }
    LaunchedEffect(zoneId) {
        if (!spec.zone || zoneId == null) return@LaunchedEffect
        val coordinator = app.treelune.core.coordinator.Coordinator(context)
        app.treelune.core.ui.components.zonePieceTiles(coordinator, zoneId).onSuccess { tiles -> things = tiles.associateBy { it.id } }
            .onFailure { UI.Toast(it.message ?: s.shared("error_operation_failed"), app.treelune.core.ui.Duration.LONG) }
    }
    val offers = things.mapValues { it.value.offer }
    var chosen by remember { mutableStateOf<Int?>(null) }
    fun set(next: List<Part>) = onChange(next)
    fun gesturesOf(part: Part): PieceGestures = part.thing?.let { id -> things[id]?.let { app.treelune.core.ui.components.gesturesOf(it, context) } ?: PieceGestures.NONE } ?: gestures
    fun offerOf(part: Part): TileOffer? = if (part.thing == null) spec.offer else offers[part.thing]

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        // The presets, a thing's
        if (!spec.zone) {
            UI.Text(s.shared("tile_presets_label"), TextType.LABEL)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                TileLayouts.Preset.entries.forEach { preset ->
                    val laid = TileLayouts.preset(preset, size, spec.offer)
                    if (laid != null) UI.Button(type = ButtonType.DEFAULT, onClick = { chosen = null; set(laid) }) {
                        UI.Text(s.shared("tile_preset_${preset.key}"), TextType.LABEL)
                    }
                }
            }
        }

        // Its own parts, one of each kind it offers
        UI.Text(s.shared(if (spec.zone) "tile_parts_zone_own" else "tile_parts_own"), TextType.LABEL)
        Kind.entries.filter { spec.offer.offers(it) }.forEach { kind ->
            val index = parts.indexOfFirst { it.thing == null && it.kind == kind }
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                UI.Checkbox(checked = index >= 0, label = s.shared("tile_part_${kind.key}"), onCheckedChange = { on ->
                    chosen = null
                    if (on) set(parts + placed(parts, size, Part(kind, 0, 0, startWidth(kind, size), startHeight(kind))))
                    else set(parts.filterIndexed { i, _ -> i != index })
                })
                if (index >= 0) PartSettings(parts[index], size, spec.offer, gestures, s) { next -> set(parts.mapIndexed { i, p -> if (i == index) next else p }) }
            }
        }

        // A zone's pieces, parts of its things
        if (spec.zone && zoneId != null) {
            UI.Text(s.shared("tile_parts_pieces"), TextType.LABEL)
            parts.forEachIndexed { index, part ->
                val id = part.thing ?: return@forEachIndexed
                val tile = things[id]
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                        UI.Text("${tile?.look?.name ?: s.shared("zone_tile_pieces_gone")} · ${s.shared("tile_part_${part.kind.key}")}", TextType.BODY, maxLines = 2)
                        offerOf(part)?.let { offer -> PartSettings(part, size, offer, gesturesOf(part), s) { next -> set(parts.mapIndexed { i, p -> if (i == index) next else p }) } }
                    }
                    UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S,
                        onClick = { chosen = null; set(parts.filterIndexed { i, _ -> i != index }) })
                }
            }
            var adding by remember { mutableStateOf(false) }
            var thing by remember { mutableStateOf<String?>(null) }
            UI.Button(type = ButtonType.DEFAULT, onClick = { adding = true }) { UI.Text(s.shared("zone_tile_pieces_add"), TextType.BODY) }
            if (adding) app.treelune.core.ui.components.PieceChoice(zoneId, null, emptySet(), s, onDismiss = { adding = false }) { id ->
                adding = false
                thing = id
            }
            thing?.let { id ->
                val offer = offers[id]
                if (offer != null) KindsChoice(offer, s, onDismiss = { thing = null }) { kinds ->
                    thing = null
                    var next = parts
                    kinds.forEach { kind -> next = next + placed(next, size, Part(kind, 0, 0, startWidth(kind, size), startHeight(kind), thing = id)) }
                    set(next)
                }
            }
        }

        // The grid, the frame standing out
        FrameGrid(size, parts, chosen, label = { part ->
            val name = part.thing?.let { things[it]?.look?.name }
            listOfNotNull(name, s.shared("tile_part_${part.kind.key}"), if (part.grows) s.shared("tile_part_grows_mark") else null).joinToString(" · ")
        }, onChoose = { chosen = it })
        chosen?.takeIf { it in parts.indices }?.let { index ->
            Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                listOf(ButtonAction.LEFT to (-1 to 0), ButtonAction.RIGHT to (1 to 0), ButtonAction.UP to (0 to -1), ButtonAction.DOWN to (0 to 1)).forEach { (action, step) ->
                    val moved = moved(parts, index, step.first, step.second)
                    UI.ActionButton(action = action, display = ButtonDisplay.ICON, size = Size.S, enabled = moved != null, onClick = { moved?.let { set(it) } })
                }
            }
        } ?: UI.Text(s.shared("tile_parts_grid_hint"), TextType.CAPTION)
        TileLayouts.check(parts, size, spec.offer, if (spec.zone) offers else null)?.let { problem ->
            UI.Text(s.shared(problem.key).format(*problem.args.toTypedArray()), TextType.CAPTION)
        }
    }
}

/** The width a part takes when it is checked: one cell for the icon, two for the others, a body the frame's width. */
private fun startWidth(kind: Kind, size: TileSize): Int = when (kind) {
    Kind.ICON -> 1
    Kind.BODY -> size.width.coerceAtLeast(2)
    else -> 2
}

/** The height a part takes when it is checked: one row. */
private fun startHeight(kind: Kind): Int = 1

/** [part] at the first place free for it in the frame of [size], in reading order; under the frame, on a row of its own, when none holds it. */
fun placed(parts: List<Part>, size: TileSize, part: Part): Part {
    val rows = size.height ?: ((parts.maxOfOrNull { it.y + it.height } ?: 0) + part.height)
    for (y in 0..rows - part.height) for (x in 0..size.width - part.width) {
        val here = part.copy(x = x, y = y)
        if (parts.none { it.tile("a").overlaps(here.tile("b")) }) return here
    }
    return part.copy(x = 0, y = maxOf(size.height ?: 0, parts.maxOfOrNull { it.y + it.height } ?: 0))
}

/** [parts] with the one at [index] moved by [dx], [dy] cells; null when it would leave the four columns, go above the first row or cover another. */
private fun moved(parts: List<Part>, index: Int, dx: Int, dy: Int): List<Part>? {
    val part = parts[index]
    val next = part.copy(x = part.x + dx, y = part.y + dy)
    if (next.x < 0 || next.y < 0 || next.x + next.width > TileSize.FULL) return null
    if (parts.withIndex().any { (i, other) -> i != index && other.tile("a").overlaps(next.tile("b")) }) return null
    return parts.mapIndexed { i, p -> if (i == index) next else p }
}

/**
 * The settings of one part, on its line: its size among those its kind takes; for a body in a
 * tile that follows its content, whether it grows; for an icon what stands under it, the value
 * where [offer] has one, and its gesture; for a pair its gesture where there are several.
 */
@Composable
private fun PartSettings(part: Part, size: TileSize, offer: TileOffer, gestures: PieceGestures, s: StringsContext, onChange: (Part) -> Unit) {
    val sizes = TileLayouts.sizes(part.kind)
    fun label(cells: Grid.Size) = s.shared("tile_size_cells").format(cells.width, cells.height)
    UI.FormSelection(label = s.shared("tile_part_size_label"), options = sizes.map { label(it) }, selected = label(part.size), required = true,
        onSelect = { chosen -> sizes.first { label(it) == chosen }.let { onChange(part.copy(width = it.width, height = it.height)) } })
    if (part.kind == Kind.BODY && size.followsContent) {
        UI.Checkbox(checked = part.grows, label = s.shared("tile_part_grows"), onCheckedChange = { onChange(part.copy(grows = it)) })
    }
    if (part.kind == Kind.ICON) {
        val belows = TileParts.Below.entries.filter { it != TileParts.Below.VALUE || offer.value }
        fun below(b: TileParts.Below) = s.shared("tile_part_below_${b.key}")
        UI.FormSelection(label = s.shared("label_tile_part_below"), options = belows.map { below(it) }, selected = below(part.below), required = true,
            onSelect = { chosen -> onChange(part.copy(below = belows.first { below(it) == chosen }, value = null)) })
    }
    if ((part.kind == Kind.ICON || part.kind == Kind.PAIR) && gestures.default != null) {
        val none = s.shared("tile_part_gesture_none")
        val options = (if (part.kind == Kind.ICON) listOf(none) else emptyList()) + gestures.offered.map { it.label }
        val selected = part.gesture?.let { name -> gestures.offered.firstOrNull { it.name == name }?.label } ?: if (part.kind == Kind.ICON) none else gestures.default.label
        if (options.size > 1) UI.FormSelection(label = s.shared("label_tile_part_gesture"), options = options, selected = selected, required = true,
            onSelect = { chosen -> onChange(part.copy(gesture = gestures.offered.firstOrNull { it.label == chosen }?.name)) })
    }
}

/** The parts of a thing to add as pieces, among those [offer] holds, checked in a window. */
@Composable
private fun KindsChoice(offer: TileOffer, s: StringsContext, onDismiss: () -> Unit, onPick: (List<Kind>) -> Unit) {
    var picked by remember { mutableStateOf(listOf(Kind.ICON)) }
    UI.Dialog(type = app.treelune.core.ui.DialogType.CONFIRM, confirmEnabled = picked.isNotEmpty(), onConfirm = { onPick(picked) }, onCancel = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared("tile_parts_choose_kinds"), TextType.SUBTITLE)
            Kind.entries.filter { offer.offers(it) }.forEach { kind ->
                UI.Checkbox(checked = kind in picked, label = s.shared("tile_part_${kind.key}"),
                    onCheckedChange = { on -> picked = if (on) Kind.entries.filter { it in picked || it == kind } else picked - kind })
            }
        }
    }
}

/**
 * The grid of four columns, as many rows as the frame and the parts take and two more: the frame's
 * cells drawn as a grid's in edit mode, those outside it faded; each part a block over its cells,
 * named by [label], the one [chosen] standing out; a touch on a block chooses it, a second one
 * lets it go.
 */
@Composable
private fun FrameGrid(size: TileSize, parts: List<Part>, chosen: Int?, label: (Part) -> String, onChoose: (Int?) -> Unit) {
    val frameRows = size.height ?: (parts.filter { TileLayouts.inFrame(it, size) }.maxOfOrNull { it.y + it.height } ?: 1)
    val rows = maxOf(frameRows, parts.maxOfOrNull { it.y + it.height } ?: 0) + 2
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cell = maxWidth / TileSize.FULL
        Box(modifier = Modifier.width(maxWidth).height(cell * rows)) {
            for (y in 0 until rows) for (x in 0 until TileSize.FULL) {
                val inFrame = x < size.width && (size.height == null || y < size.height)
                Box(modifier = Modifier.offset(cell * x, cell * y).size(cell).alpha(if (inFrame) 1f else 0.35f)) { CurrentTheme.current.GridCell() }
            }
            parts.forEachIndexed { index, part ->
                Box(modifier = Modifier.offset(cell * part.x, cell * part.y).width(cell * part.width).height(cell * part.height).padding(UI.Space.XS / 2)
                    .clickable { onChoose(if (chosen == index) null else index) }) {
                    CurrentTheme.current.GridTile(if (chosen == index) GridTileState.CHOSEN else if (chosen != null) GridTileState.ASIDE else GridTileState.PLAIN) {
                        UI.Card(type = CardType.DEFAULT) {
                            Box(modifier = Modifier.fillMaxSize().padding(UI.Space.XS), contentAlignment = Alignment.Center) {
                                UI.Text(label(part), TextType.CAPTION, maxLines = 3, fillMaxWidth = true, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

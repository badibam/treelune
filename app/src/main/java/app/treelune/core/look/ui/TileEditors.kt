package app.treelune.core.look.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import app.treelune.core.gestures.PieceGestures
import app.treelune.core.look.TileLayouts
import app.treelune.core.look.TileOffer
import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Part
import app.treelune.core.look.TileShow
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
 * What a thing's tile shows, in its config (docs/design/tile-settings.md, « La tuile d'une
 * chose »): its icon, what goes with it and where, its content, and the gesture of its button
 * when it has several. One cell wide, the tile shows its icon alone, or its icon and its button
 * on two rows: nothing to choose, which a line says.
 */
@Composable
fun ThingTileEditor(size: TileSize, show: TileShow.Show, offer: TileOffer, gestures: PieceGestures, s: StringsContext, onChange: (TileShow.Show) -> Unit) {
    if (size.width == 1) {
        UI.Text(s.shared("tile_show_quarter"), TextType.CAPTION)
        return
    }
    ShowSettings(show, offer, gestures, s, onChange)
}

/**
 * The choices of a thing's tile or of a piece, each in a list of what [offer] holds: its icon;
 * what goes with it, its place beside or under it when there is something; its content; the
 * gesture of its button among [gestures] when it has several.
 */
@Composable
private fun ShowSettings(show: TileShow.Show, offer: TileOffer, gestures: PieceGestures, s: StringsContext, onChange: (TileShow.Show) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        val icons = TileShow.iconOffered(offer)
        fun icon(i: TileShow.Icon) = s.shared("tile_show_icon_${i.key}")
        UI.FormSelection(label = s.shared("label_tile_show_icon"), options = icons.map { icon(it) }, selected = icon(show.icon), required = true, onSelect = { chosen ->
            val next = icons.first { icon(it) == chosen }
            // Without an icon, only its name can stand at the top
            val with = if (next == TileShow.Icon.NONE && show.with !in TileShow.withOffered(offer, false)) TileShow.With.NONE else show.with
            onChange(show.copy(icon = next, with = with))
        })
        val iconShown = show.icon != TileShow.Icon.NONE
        val withs = TileShow.withOffered(offer, iconShown)
        fun with(w: TileShow.With) = when (w) {
            TileShow.With.SECOND -> s.shared(if (offer.gesture) "tile_show_with_button" else "tile_show_with_state")
            else -> s.shared("tile_show_with_${w.key}")
        }
        UI.FormSelection(label = s.shared(if (iconShown) "label_tile_show_with" else "label_tile_show_top"), options = withs.map { with(it) },
            selected = with(show.with.takeIf { it in withs } ?: TileShow.With.NONE), required = true,
            onSelect = { chosen -> onChange(show.copy(with = withs.first { with(it) == chosen })) })
        if (iconShown && show.with != TileShow.With.NONE) {
            fun place(p: TileShow.Place) = s.shared("tile_show_with_place_${p.key}")
            UI.FormSelection(label = s.shared("label_tile_show_with_place"), options = TileShow.Place.entries.map { place(it) }, selected = place(show.place), required = true,
                onSelect = { chosen -> onChange(show.copy(place = TileShow.Place.entries.first { place(it) == chosen })) })
        }
        if (show.with == TileShow.With.SECOND && offer.gesture && gestures.offered.size > 1) {
            val selected = show.gesture?.let { name -> gestures.offered.firstOrNull { it.name == name } } ?: gestures.default ?: gestures.offered.first()
            UI.FormSelection(label = s.shared("label_tile_show_gesture"), options = gestures.offered.map { it.label }, selected = selected.label, required = true,
                onSelect = { chosen -> onChange(show.copy(gesture = gestures.offered.first { it.label == chosen }.name)) })
        }
        val contents = TileShow.contentOffered(offer)
        if (contents.size > 1) {
            fun content(c: TileShow.Content) = s.shared("tile_show_content_${c.key}")
            UI.FormSelection(label = s.shared("label_tile_show_content"), options = contents.map { content(it) },
                selected = content(show.content.takeIf { it in contents } ?: TileShow.Content.NONE), required = true,
                onSelect = { chosen -> onChange(show.copy(content = contents.first { content(it) == chosen })) })
        }
    }
}

/** A block's cells chosen in two lists side by side: its width, 1 to 4, and its height, 1 to 10. */
@Composable
private fun CellsSelector(part: Part, s: StringsContext, onChange: (Part) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        Box(modifier = Modifier.weight(1f)) {
            UI.FormSelection(label = s.shared("tile_width_label"), options = (1..TileSize.FULL).map { it.toString() }, selected = part.width.toString(), required = true,
                onSelect = { onChange(part.copy(width = it.toInt())) })
        }
        Box(modifier = Modifier.weight(1f)) {
            UI.FormSelection(label = s.shared("tile_height_label"), options = (1..TileSize.MAX_HEIGHT).map { it.toString() }, selected = part.height.toString(), required = true,
                onSelect = { onChange(part.copy(height = it.toInt())) })
        }
    }
}

/**
 * A zone's tile in its config (docs/design/tile-settings.md, « La tuile d'une zone »): a frame
 * « What the tile shows », one line per block — the zone's icon, name and description, then its
 * pieces, one per thing —, each its name and its cells, unfolded by a touch to set it, and
 * « Add a piece », which asks for the thing and lays its piece at once, its icon alone on one
 * cell; then the grid of four columns, the zone's tile drawn behind the cells of its frame
 * ([background]), each block named by what it is, a touch choosing it and the arrows moving it
 * (TileLayouts.moved). What does not hold is said under the grid (TileLayouts.check), as saving
 * would.
 */
@Composable
fun ZoneTileEditor(size: TileSize, parts: List<Part>, zoneId: String?, s: StringsContext, background: @Composable () -> Unit, onChange: (List<Part>) -> Unit) {
    val context = LocalContext.current
    // The zone's things, by id, with what each can show and its gestures
    var things by remember { mutableStateOf<Map<String, SectionTile>>(emptyMap()) }
    LaunchedEffect(zoneId) {
        if (zoneId == null) return@LaunchedEffect
        val coordinator = app.treelune.core.coordinator.Coordinator(context)
        app.treelune.core.ui.components.zonePieceTiles(coordinator, zoneId).onSuccess { tiles -> things = tiles.associateBy { it.id } }
            .onFailure { UI.Toast(it.message ?: s.shared("error_operation_failed"), app.treelune.core.ui.Duration.LONG) }
    }
    var chosen by remember { mutableStateOf<Int?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    fun set(next: List<Part>) = onChange(next)
    fun nameOf(part: Part): String = when (part.kind) {
        Kind.PIECE -> things[part.thing]?.look?.name ?: s.shared("zone_tile_pieces_gone")
        else -> s.shared("tile_zone_block_${part.kind.key}")
    }
    fun cells(part: Part) = s.shared("tile_size_cells").format(part.width, part.height)

    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.padding(UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.Text(s.shared("tile_zone_shows"), TextType.SUBTITLE)
            // The zone's own blocks, each shown or not
            listOf(Kind.ICON, Kind.NAME, Kind.DESCRIPTION).forEach { kind ->
                val index = parts.indexOfFirst { it.kind == kind }
                val key = kind.key
                BlockLine(nameOf(Part(kind, 0, 0, 1, 1)), if (index >= 0) cells(parts[index]) else s.shared("tile_block_not_shown"), open == key, onToggle = { open = if (open == key) null else key }) {
                    UI.Checkbox(checked = index >= 0, label = s.shared("tile_block_show"), onCheckedChange = { on ->
                        chosen = null
                        if (on) set(parts + TileLayouts.placed(parts, size, Part(kind, 0, 0, if (kind == Kind.ICON) 1 else minOf(2, size.width), 1)))
                        else set(parts.filterIndexed { i, _ -> i != index })
                    })
                    if (index >= 0) CellsSelector(parts[index], s) { next -> set(parts.mapIndexed { i, p -> if (i == index) next else p }) }
                }
            }
            // Its pieces, one per thing
            parts.forEachIndexed { index, part ->
                if (part.kind != Kind.PIECE) return@forEachIndexed
                val key = "piece:${part.thing}"
                val tile = part.thing?.let { things[it] }
                BlockLine(nameOf(part), cells(part), open == key, onToggle = { open = if (open == key) null else key }) {
                    CellsSelector(part, s) { next -> set(parts.mapIndexed { i, p -> if (i == index) next else p }) }
                    if (tile != null) ShowSettings(part.show ?: TileShow.PIECE, tile.offer, app.treelune.core.ui.components.gesturesOf(tile, context), s) { show ->
                        set(parts.mapIndexed { i, p -> if (i == index) p.copy(show = show) else p })
                    }
                    UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.LABEL, size = Size.S, onClick = {
                        chosen = null
                        open = null
                        set(parts.filterIndexed { i, _ -> i != index })
                    })
                }
            }
            if (zoneId != null) {
                var adding by remember { mutableStateOf(false) }
                UI.Button(type = ButtonType.DEFAULT, onClick = { adding = true }) { UI.Text(s.shared("zone_tile_pieces_add"), TextType.BODY) }
                if (adding) app.treelune.core.ui.components.PieceChoice(zoneId, null, parts.mapNotNull { it.thing }.toSet(), s, onDismiss = { adding = false }) { id ->
                    adding = false
                    chosen = null
                    open = "piece:$id"
                    set(parts + TileLayouts.placed(parts, size, Part(Kind.PIECE, 0, 0, 1, 1, thing = id, show = TileShow.PIECE)))
                }
            }
        }
    }

    FrameGrid(size, parts, chosen, s, background, label = { part -> nameOf(part) }, onChoose = { chosen = it })
    chosen?.takeIf { it in parts.indices }?.let { index ->
        Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
            listOf(ButtonAction.LEFT to (-1 to 0), ButtonAction.RIGHT to (1 to 0), ButtonAction.UP to (0 to -1), ButtonAction.DOWN to (0 to 1)).forEach { (action, step) ->
                val moved = TileLayouts.moved(parts, index, step.first, step.second)
                UI.ActionButton(action = action, display = ButtonDisplay.ICON, size = Size.S, enabled = moved != null, onClick = { moved?.let { set(it) } })
            }
        }
    } ?: UI.Text(s.shared("tile_parts_grid_hint"), TextType.CAPTION)
    TileLayouts.check(parts, size, things.mapValues { it.value.offer })?.let { problem ->
        UI.Text(s.shared(problem.key).format(*problem.args.toTypedArray()), TextType.CAPTION)
    }
}

/** One block of the list: its [name] and its [summary] on a line a touch unfolds, its [settings] under it while [open]. */
@Composable
private fun BlockLine(name: String, summary: String, open: Boolean, onToggle: () -> Unit, settings: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            Box(modifier = Modifier.weight(1f)) { UI.Text(name, TextType.BODY, maxLines = 2) }
            UI.Text(summary, TextType.CAPTION, maxLines = 1)
            UI.Icon(if (open) "chevron-up" else "chevron-down")
        }
        if (open) Column(modifier = Modifier.padding(start = UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) { settings() }
    }
}

/**
 * The grid of four columns, as many rows as the frame and the blocks take and two more, its
 * cells and gaps the theme's (as the grid of a page): the zone's tile drawn behind the cells of
 * the frame ([background]), the cells outside it bare; each block over its cells exactly, named by
 * [label], the one [chosen] standing out; a touch on a block chooses it, a second one lets it go.
 * A line under the grid says what lies outside the frame.
 */
@Composable
private fun FrameGrid(size: TileSize, parts: List<Part>, chosen: Int?, s: StringsContext, background: @Composable () -> Unit, label: (Part) -> String, onChoose: (Int?) -> Unit) {
    val frameRows = size.height ?: (parts.filter { TileLayouts.inFrame(it, size) }.maxOfOrNull { it.y + it.height } ?: 1)
    val rows = maxOf(frameRows, parts.maxOfOrNull { it.y + it.height } ?: 0) + 2
    val theme = CurrentTheme.current
    val density = LocalDensity.current
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val cellPx = theme.gridCellPx(constraints.maxWidth)
            val rowPx = theme.gridRowPx(cellPx)
            val gapPx = theme.gridColumnGapPx()
            val rowGapPx = theme.gridRowGapPx()
            fun left(column: Int) = with(density) { (column * (cellPx + gapPx)).toDp() }
            fun top(row: Int) = with(density) { (row * (rowPx + rowGapPx)).toDp() }
            fun spanX(count: Int) = with(density) { (count * cellPx + (count - 1).coerceAtLeast(0) * gapPx).toDp() }
            fun spanY(count: Int) = with(density) { (count * rowPx + (count - 1).coerceAtLeast(0) * rowGapPx).toDp() }
            Box(modifier = Modifier.width(spanX(TileSize.FULL)).height(spanY(rows))) {
                // The zone's tile behind its frame's cells
                Box(modifier = Modifier.width(spanX(size.width)).height(spanY(frameRows))) { background() }
                for (y in 0 until rows) for (x in 0 until TileSize.FULL) {
                    val inFrame = x < size.width && y < frameRows
                    Box(modifier = Modifier.offset(left(x), top(y)).width(spanX(1)).height(spanY(1)).alpha(if (inFrame) 0.6f else 1f)) { theme.GridCell() }
                }
                parts.forEachIndexed { index, part ->
                    Box(modifier = Modifier.offset(left(part.x), top(part.y)).width(spanX(part.width)).height(spanY(part.height))
                        .clickable { onChoose(if (chosen == index) null else index) }) {
                        theme.GridTile(if (chosen == index) GridTileState.CHOSEN else if (chosen != null) GridTileState.ASIDE else GridTileState.PLAIN) {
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
        UI.Text(s.shared("tile_reserve_hint"), TextType.CAPTION)
    }
}

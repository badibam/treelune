package app.treelune.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import app.treelune.core.look.TilePieces
import app.treelune.core.look.TileSize
import app.treelune.core.look.ZoneTileBody
import app.treelune.core.navigation.Navigator
import app.treelune.core.navigation.Place
import app.treelune.core.strings.Strings
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/** A piece listed on a zone's tile, found among the zone's pieces, in its form and with the gesture it shows. */
data class ListedPiece(val tile: SectionTile, val form: TilePieces.Form, val gesture: String?) {
    /** Whether it shows its summary on a tile in text. */
    val summary: Boolean get() = form != TilePieces.Form.ICON
}

/**
 * The pieces [zoneTilePieces] lists, found among [held] in its order; a piece no longer in the
 * zone is left out (TilePieces).
 */
fun listedPieces(zoneTilePieces: String?, held: List<SectionTile>): List<ListedPiece> {
    val byId = held.associateBy { it.id }
    return TilePieces.read(zoneTilePieces).mapNotNull { piece -> byId[piece.id]?.let { ListedPiece(it, piece.form, piece.gesture) } }
}

/**
 * Whether [piece] shows its summary under its icon, in its one cell: a readout and a variable,
 * whose summary is a value, the icon above saying what it measures (docs/design/icon-tiles.md).
 */
fun stacked(piece: ListedPiece): Boolean = piece.form == TilePieces.Form.PAIR && (piece.tile is SectionTile.Readout || piece.tile is SectionTile.Variable)

/** Whether [piece] takes two cells, its icon and its second cell: a pair, a second cell, and not [stacked]. One that acts keeps one cell. */
fun paired(piece: ListedPiece): Boolean = piece.form == TilePieces.Form.PAIR && hasSecond(piece.tile) && !stacked(piece)

/** The cells each of [pieces] takes in a strip of icons: two when [paired], one otherwise. */
fun stripCells(pieces: List<ListedPiece>): List<Int> = pieces.map { if (paired(it)) 2 else 1 }

/**
 * [zone]'s tile on the home screen's grid, with the cells it takes in one column when its row of
 * icons folds by its [pieces] (IconStrips.oneColumn).
 */
fun zoneGridTile(zone: app.treelune.core.database.entities.Zone, pieces: List<ListedPiece>): app.treelune.core.grid.Grid.Tile {
    val tile = app.treelune.core.grid.ZonePositions.tile(zone)
    val size = TileSize.ofStored(zone.tile_size)
    return if (size.inIcons && !size.vertical && size.length > IconStrips.ONE_COLUMN_ROW)
        tile.copy(inOneColumn = IconStrips.oneColumn(size, listOf(1) + stripCells(pieces))) else tile
}

/** Whether what is drawn here is a piece of a zone's tile: its icon is then the small one (UI.TileIcon), the zone's standing out. */
val LocalZonePiece = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Whether the piece drawn here in one cell shows its second cell under its icon ([stacked]). */
val LocalStackedPiece = androidx.compose.runtime.staticCompositionLocalOf { false }

/** The gesture the piece drawn here names (TilePieces.Piece.gesture), null outside a piece or for a piece without one. */
val LocalPieceGesture = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

/** Whether the piece drawn here is of the form `acts`: its icon plays its gesture (UI.LookCard). */
val LocalPieceActs = androidx.compose.runtime.staticCompositionLocalOf { false }

/** What a piece of a zone's tile does when touched, from the home screen: what its own tile does in its zone. */
@Composable
fun PieceContent(piece: ListedPiece, zoneId: String, stacked: Boolean = false) {
    val context = LocalContext.current
    val routineActions = app.treelune.core.ai.ui.routine.rememberRoutineActions { UI.Toast(it, app.treelune.core.ui.Duration.LONG) }
    CompositionLocalProvider(LocalZonePiece provides true, LocalStackedPiece provides stacked,
        LocalPieceGesture provides piece.gesture, LocalPieceActs provides (piece.form == TilePieces.Form.ACTS)) {
        SectionTileContent(
            tile = piece.tile,
            context = context,
            onToolClick = { Navigator.push(Place.Tool(it.id, zoneId)) },
            onToolLongClick = { Navigator.push(Place.ToolConfig(zoneId, it.tooltype, it.id)) },
            onOpenEntry = { tool, entry -> Navigator.push(Place.Tool(tool.id, zoneId), entry) },
            onOpenVariable = { Navigator.push(Place.Variable(zoneId, it)) },
            routineActions = routineActions
        )
    }
}

/**
 * [pieces] as the parts of a zone's strip of icons [size] (docs/design/icon-tiles.md): each its own
 * tile in icons, without its frame — its icon, which opens it or plays its gesture, and as a pair its second
 * cell, under it in a column, beside it in a row (a tool without a second cell keeping one cell,
 * a readout and a variable their summary under their icon in one cell).
 */
fun stripPieces(size: TileSize, pieces: List<ListedPiece>, zoneId: String): List<IconPiece> = pieces.map { piece ->
    val pair = paired(piece)
    val inner = if (pair) TileSize.icons(2, vertical = size.vertical) else TileSize.Icon
    IconPiece(piece.tile.id, if (pair) 2 else 1) {
        CompositionLocalProvider(LocalInnerTile provides inner) { PieceContent(piece, zoneId, stacked(piece)) }
    }
}

/**
 * The inside of a zone's tile with text, in [room] (ZoneTileBody): its [header] on its first row,
 * and each piece as its own tile without its frame — in text a line, a condensed tile or a minimal
 * one; in [icons] its icon, or its icon and its second cell side by side, around the header's place
 * when [besideHeader] —, on the grid of cells under it; « +N » at the last place when some do not fit.
 * The rows and the columns are bands of equal size between the tile's seen edges
 * (ZoneTileBody.bands, ThemeContract.zoneTileInsets): a fixed tile's height cut into as many rows,
 * a tile that follows its content as tall as its rows, each a row of the grid and the gap after it.
 * Without a piece, the header has the whole inside, its icon over its name when that is two rows
 * or more. Each piece is boxed: a rule across the whole inside (UI.TileRule) at the top of each row that
 * holds a piece and of the row after it, the first parting the header from the pieces; a rule
 * between columns (UI.TileColumnRule) after each piece, and the header beside the pieces, that
 * does not reach the tile's side.
 */
@Composable
fun ZonePiecesBody(room: TileSize.Room, pieces: List<ListedPiece>, zoneId: String, icons: Boolean, besideHeader: Boolean, header: @Composable (stacked: Boolean) -> Unit) {
    val pairs = pieces.map { paired(it) }
    val plan = remember(room, pieces.map { it.form }, pairs, icons, besideHeader) {
        if (icons) ZoneTileBody.icons(room, pairs, besideHeader) else ZoneTileBody.plan(room, pieces.map { it.summary })
    }
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val density = LocalDensity.current
    val theme = app.treelune.core.themes.CurrentTheme.current
    val pitch = with(density) { LocalGridRow.current.roundToPx() } + theme.gridRowGapPx()
    val insets = theme.zoneTileInsets()
    val ltr = androidx.compose.ui.unit.LayoutDirection.Ltr
    val top = with(density) { insets.calculateTopPadding().roundToPx() }
    val bottom = with(density) { insets.calculateBottomPadding().roundToPx() }
    val start = with(density) { insets.calculateStartPadding(ltr).roundToPx() }
    val end = with(density) { insets.calculateEndPadding(ltr).roundToPx() }
    // The header's band is the first; the pieces' rows start under it, or on it beside the header
    val shift = if (besideHeader) 0 else 1
    val count = (room.rows ?: plan.rows) + shift
    val places = plan.placed + listOfNotNull(plan.morePlace)
    // Without a piece, the header alone on the whole inside
    val alone = places.isEmpty()
    // The bands holding a piece; a rule at the top of each, the header's excepted, and of the one after each
    val held = places.flatMap { place -> (place.row + shift) until (place.row + shift + place.height) }.toSet()
    val ruled = (1 until count).filter { it in held || it - 1 in held }
    // What a rule between columns follows: each piece, and the header beside them, short of the tile's side
    val boxed = (listOfNotNull(if (besideHeader && !alone) app.treelune.core.grid.Grid.Tile(ZoneTileBody.HEADER, 0, 0, TileSize.HALF, 1) else null) + places)
        .filter { it.column + it.width < room.width }
    Layout(
        content = {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { header(alone && count >= 2) }
            plan.placed.forEach { place ->
                val piece = pieces[place.id.toInt()]
                key(piece.tile.id) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val inner = when {
                            !icons -> ZoneTileBody.size(room.width, piece.summary)
                            pairs[place.id.toInt()] -> TileSize.icons(2, vertical = false)
                            else -> TileSize.Icon
                        }
                        CompositionLocalProvider(LocalInnerTile provides inner) { PieceContent(piece, zoneId, icons && stacked(piece)) }
                    }
                }
            }
            plan.morePlace?.let {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    UI.Text(s.shared("tile_more").format(plan.more), TextType.CAPTION, maxLines = 1)
                }
            }
            // One rule across for its thickness, then those drawn; one between columns for its width, then those drawn
            repeat(1 + ruled.size) { UI.TileRule() }
            UI.TileColumnRule(endsOnFrame = false)
            boxed.forEach { box -> UI.TileColumnRule(endsOnFrame = box.row + shift + box.height == count) }
        }
    ) { measurables, constraints ->
        val fixed = room.rows != null && constraints.hasBoundedHeight
        var next = 1 + places.size
        val across = measurables.subList(next, next + 1 + ruled.size).map { it.measure(Constraints.fixedWidth(constraints.maxWidth)) }
        next += 1 + ruled.size
        val rule = across[0].height
        val columnRule = measurables[next].measure(Constraints(maxHeight = 0)).width
        val columnRules = measurables.subList(next + 1, measurables.size)
        val length = if (fixed) constraints.maxHeight else ZoneTileBody.followingLength(count, pitch, top, bottom, rule)
        val bands = ZoneTileBody.bands(length, count, top, bottom, rule)
        val columns = ZoneTileBody.bands(constraints.maxWidth, room.width, start, end, columnRule)
        // A place spans its bands and its columns, from the first's content to the last's
        fun x(tile: app.treelune.core.grid.Grid.Tile) = columns[tile.column].start
        fun width(tile: app.treelune.core.grid.Grid.Tile) = (columns[tile.column + tile.width - 1].end - columns[tile.column].start).coerceAtLeast(0)
        fun y(tile: app.treelune.core.grid.Grid.Tile) = bands[tile.row + shift].start
        fun height(tile: app.treelune.core.grid.Grid.Tile) = (bands[tile.row + shift + tile.height - 1].end - bands[tile.row + shift].start).coerceAtLeast(0)
        val headerTile = app.treelune.core.grid.Grid.Tile(ZoneTileBody.HEADER, 0, -shift, if (besideHeader && !alone) TileSize.HALF else room.width, if (alone) count else 1)
        val headerPlaceable = measurables[0].measure(Constraints.fixed(width(headerTile), height(headerTile)))
        val placeables = measurables.subList(1, 1 + places.size).mapIndexed { i, measurable -> measurable.measure(Constraints.fixed(width(places[i]), height(places[i]))) }
        // A rule between columns from the line above its box to the line under it: the frame's or a rule's
        val upright = columnRules.mapIndexed { i, measurable ->
            val box = boxed[i]
            val first = box.row + shift
            val last = first + box.height - 1
            val from = if (first == 0) 0 else bands[first].rule!! + rule
            val to = if (last == count - 1) length else bands[last + 1].rule!!
            measurable.measure(Constraints.fixedHeight((to - from).coerceAtLeast(0))) to from
        }
        layout(constraints.maxWidth, length) {
            headerPlaceable.place(x(headerTile), bands[0].start)
            placeables.forEachIndexed { i, placeable -> placeable.place(x(places[i]), y(places[i])) }
            ruled.forEachIndexed { i, band -> across[1 + i].place(0, bands[band].rule!!) }
            upright.forEachIndexed { i, (placeable, from) -> placeable.place(columns[boxed[i].column + boxed[i].width].rule!!, from) }
        }
    }
}

package app.treelune.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.navigation.Navigator
import app.treelune.core.navigation.Place
import app.treelune.core.ui.UI

/**
 * What a long touch on a piece of a zone's tile does: the zone's, its config (docs/design/tile-display.md,
 * « Toucher »); null outside a piece, where a tile's own long touch answers.
 */
val LocalPieceLongClick = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** Whether the tile drawn here shows its name (its header or its name in sight): a readout without it says its whole sentence. */
val LocalTileNamed = androidx.compose.runtime.staticCompositionLocalOf { true }

/**
 * A piece of a zone's tile, from the home screen: its thing's tile drawing the one part
 * LocalInnerPart gives, a touch doing what its own tile does in its zone.
 */
@Composable
fun PieceContent(tile: SectionTile, zoneId: String) {
    val context = LocalContext.current
    val routineActions = app.treelune.core.ai.ui.routine.rememberRoutineActions { UI.Toast(it, app.treelune.core.ui.Duration.LONG) }
    SectionTileContent(
        tile = tile,
        context = context,
        onToolClick = { Navigator.push(Place.Tool(it.id, zoneId)) },
        onToolLongClick = { Navigator.push(Place.ToolConfig(zoneId, it.tooltype, it.id)) },
        onOpenEntry = { tool, entry -> Navigator.push(Place.Tool(tool.id, zoneId), entry) },
        onOpenVariable = { Navigator.push(Place.Variable(zoneId, it)) },
        routineActions = routineActions
    )
}

/** [zone]'s tile on the home screen's grid, with the cells it takes in one column, its parts stacked there (TileLayouts.oneColumn). */
fun zoneGridTile(zone: app.treelune.core.database.entities.Zone): app.treelune.core.grid.Grid.Tile {
    val size = app.treelune.core.look.TileSize.ofStored(zone.tile_size)
    return app.treelune.core.grid.ZonePositions.tile(zone).copy(inOneColumn = app.treelune.core.look.TileLayouts.oneColumn(app.treelune.core.look.TileParts.read(zone.tile_parts), size).second)
}

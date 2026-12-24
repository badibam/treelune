package app.treelune.core.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import app.treelune.core.themes.TagColor

/** The ink of the tile being drawn: its thing's [color], null for the theme's own. */
class TileInk(val color: TagColor?)

/** The ink every button inside a tile takes (UI.TileButton); null outside a tile. */
val LocalTileInk = staticCompositionLocalOf<TileInk?> { null }

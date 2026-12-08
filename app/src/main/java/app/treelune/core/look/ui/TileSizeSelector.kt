package app.treelune.core.look.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.treelune.core.look.TileSize
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.UI

/**
 * A tile's size chosen in two lists side by side (docs/design/tile-display.md, « Les tailles »):
 * its width, 1 to 4 cells, and its height, 1 to 10 rows or as tall as its content, which only the
 * whole width takes. One value comes out (TileSize). A height kept across a change of width when
 * the new width takes it; « as tall as its content » puts the tile on the whole width.
 */
@Composable
fun TileSizeSelector(size: TileSize, s: StringsContext, onChange: (TileSize) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        Box(modifier = Modifier.weight(1f)) {
            val widths = (1..TileSize.FULL).map { it.toString() }
            UI.FormSelection(label = s.shared("tile_width_label"), options = widths, selected = size.width.toString(), required = true, onSelect = { chosen ->
                val width = chosen.toInt()
                onChange(if (size.followsContent && width == TileSize.FULL) size else TileSize.of(width, size.height ?: 1))
            })
        }
        Box(modifier = Modifier.weight(1f)) {
            val heights = (1..TileSize.MAX_HEIGHT).map { it.toString() } + s.shared("tile_height_content")
            UI.FormSelection(label = s.shared("tile_height_label"), options = heights, selected = size.height?.toString() ?: heights.last(), required = true, onSelect = { chosen ->
                onChange(chosen.toIntOrNull()?.let { TileSize.of(size.width, it) } ?: TileSize.Content)
            })
        }
    }
}

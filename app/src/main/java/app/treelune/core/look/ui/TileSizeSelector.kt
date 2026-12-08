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
 * A tile's size chosen in two lists side by side, among [sizes] (docs/design/tile-settings.md):
 * its width, and its height, 1 to 10 rows or as tall as its content, which only the whole width
 * takes. One value comes out (TileSize). A height kept across a change of width when the new
 * width takes it, its nearest otherwise; « as tall as its content » puts the tile on the whole width.
 */
@Composable
fun TileSizeSelector(size: TileSize, sizes: List<TileSize>, s: StringsContext, onChange: (TileSize) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        Box(modifier = Modifier.weight(1f)) {
            val widths = sizes.map { it.width }.distinct().sorted()
            UI.FormSelection(label = s.shared("tile_width_label"), options = widths.map { it.toString() }, selected = size.width.toString(), required = true, onSelect = { chosen ->
                val width = chosen.toInt()
                val taken = sizes.filter { it.width == width }
                onChange(taken.firstOrNull { it.height == size.height } ?: taken.minBy { kotlin.math.abs((it.height ?: TileSize.MAX_HEIGHT) - (size.height ?: TileSize.MAX_HEIGHT)) })
            })
        }
        Box(modifier = Modifier.weight(1f)) {
            val taken = sizes.filter { it.width == size.width }
            fun label(t: TileSize) = t.height?.toString() ?: s.shared("tile_height_content")
            val heights = taken.filter { !it.followsContent } + sizes.filter { it.followsContent }
            UI.FormSelection(label = s.shared("tile_height_label"), options = heights.map { label(it) }, selected = label(size), required = true, onSelect = { chosen ->
                onChange(heights.first { label(it) == chosen })
            })
        }
    }
}

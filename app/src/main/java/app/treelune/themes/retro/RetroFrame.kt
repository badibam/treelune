package app.treelune.themes.retro

import app.treelune.core.background.ui.drawGround
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints

/**
 * The pieces of a frame in Cartouche's private area: eight in the light layer from U+E000, the
 * same eight in the dark layer from U+E008 (cartouche-font). A frame is written twice, once per
 * layer, in the two tones of its border exactly on top of each other: the two outer pixels in one
 * tone, the two inner in the other, which gives the soft relief of a console border.
 */
private enum class Piece { TOP_LEFT, TOP, TOP_RIGHT, LEFT, RIGHT, BOTTOM_LEFT, BOTTOM, BOTTOM_RIGHT }

private fun piece(of: Piece, dark: Boolean): Char = (0xE000 + (if (dark) 8 else 0) + of.ordinal).toChar()

/** Row [row] of a frame [rows] tall and [columns] wide, in one layer. A middle row is hollow. */
private fun frameRow(columns: Int, row: Int, rows: Int, dark: Boolean): String {
    val (start, middle, end) = when (row) {
        0 -> Triple(Piece.TOP_LEFT, piece(Piece.TOP, dark), Piece.TOP_RIGHT)
        rows - 1 -> Triple(Piece.BOTTOM_LEFT, piece(Piece.BOTTOM, dark), Piece.BOTTOM_RIGHT)
        else -> Triple(Piece.LEFT, ' ', Piece.RIGHT)
    }
    return piece(start, dark) + middle.toString().repeat(columns - 2) + piece(end, dark)
}

/** A line of [columns] top pieces in one layer: a divider is the top edge of a frame, both tones. */
internal fun dividerRow(columns: Int, dark: Boolean): String = piece(Piece.TOP, dark).toString().repeat(columns)

/**
 * A rule across a frame's inside over the width it is given, in its cell, both layers, as a
 * console menu parts its rows: top pieces, as a divider is. At its start ([start]): in the cell
 * before it, the side with the rule leaving it inwards (U+E029 in Cartouche), the frame's or a
 * column's that passes; in its first cell, the top edge alone on a column ending there from above,
 * the top edge a column leaves (U+E02D) on one going down. At its end ([end]): in the cell after it, the
 * frame's other side (U+E02A), or a left piece on a column that passes; in its last cell, the column
 * it ends on, coming from above (U+E031) or going down (U+E032). Each laid over the pixels already
 * there, a piece being its own and theirs.
 */
@Composable
internal fun RowRule(start: app.treelune.core.themes.TileRuleEnd, end: app.treelune.core.themes.TileRuleEnd, outer: Color, inner: Color) {
    val grid = retroGrid()
    val measurer = rememberTextMeasurer()
    val tile = grid.cellPx
    Box(modifier = Modifier.fillMaxWidth().height(grid.cells(1)).drawWithCache {
        fun glyph(char: Char, dark: Boolean) = measurer.measure(char.toString(), grid.text.copy(color = if (dark) inner else outer), softWrap = false)
        val layers = listOf(false, true).map { dark ->
            val layer = if (dark) 2 else 0
            val first = when (start) {
                app.treelune.core.themes.TileRuleEnd.SIDE, app.treelune.core.themes.TileRuleEnd.THROUGH -> (0xE029 + layer).toChar()
                app.treelune.core.themes.TileRuleEnd.UP -> piece(Piece.TOP, dark)
                app.treelune.core.themes.TileRuleEnd.DOWN -> (0xE02D + layer).toChar()
            }
            val last = when (end) {
                app.treelune.core.themes.TileRuleEnd.SIDE -> (0xE02A + layer).toChar()
                app.treelune.core.themes.TileRuleEnd.UP -> (0xE031 + layer).toChar()
                app.treelune.core.themes.TileRuleEnd.DOWN -> (0xE032 + layer).toChar()
                app.treelune.core.themes.TileRuleEnd.THROUGH -> piece(Piece.LEFT, dark)
            }
            Triple(glyph(first, dark), glyph(piece(Piece.TOP, dark), dark), glyph(last, dark))
        }
        // The cells of the two ends: within the width on a column that ends there, beyond it otherwise
        fun within(at: app.treelune.core.themes.TileRuleEnd) = at == app.treelune.core.themes.TileRuleEnd.UP || at == app.treelune.core.themes.TileRuleEnd.DOWN
        val firstAt = if (within(start)) 0 else -tile
        val lastAt = size.width.toInt() - if (within(end)) tile else 0
        onDrawBehind {
            // A piece fills the eleven rows above its baseline: the cell ends there
            fun draw(layout: androidx.compose.ui.text.TextLayoutResult, left: Int) = drawText(layout, topLeft = Offset(left.toFloat(), (tile - layout.firstBaseline)))
            for ((side, top, last) in layers) {
                draw(side, firstAt)
                // Whole cells between the two ends, the last one ending at the end's over the one before
                var left = firstAt + tile
                while (left + tile < lastAt) { draw(top, left); left += tile }
                draw(top, (lastAt - tile).coerceAtLeast(firstAt + tile))
                draw(last, lastAt)
            }
        }
    })
}

/**
 * A rule parting the columns of a frame's inside over the height it is given, in its first
 * column's cell, both layers: a column of left pieces, as a frame's side is; in the cell above it,
 * when [joinsAbove], the top edge it leaves (U+E02D in Cartouche: the frame's top or a divider, both
 * a row of top pieces, laid over their own pixels), none where a rule ends on it (RowRule); in the cell under it, when [endsOnFrame], the frame's bottom
 * edge it reaches (U+E02E), and otherwise nothing, a divider's line standing at the top of its cell.
 */
@Composable
internal fun ColumnRule(joinsAbove: Boolean, endsOnFrame: Boolean, outer: Color, inner: Color) {
    val grid = retroGrid()
    val measurer = rememberTextMeasurer()
    val tile = grid.cellPx
    Box(modifier = Modifier.width(grid.cells(1)).fillMaxHeight().drawWithCache {
        fun glyph(char: Char, dark: Boolean) = measurer.measure(char.toString(), grid.text.copy(color = if (dark) inner else outer), softWrap = false)
        val layers = listOf(false, true).map { dark ->
            Triple(glyph((0xE02D + if (dark) 2 else 0).toChar(), dark), glyph(piece(Piece.LEFT, dark), dark), glyph((0xE02E + if (dark) 2 else 0).toChar(), dark))
        }
        val height = size.height.toInt()
        onDrawBehind {
            // A piece fills the eleven rows above its baseline: the cell ends there
            fun draw(layout: androidx.compose.ui.text.TextLayoutResult, bottom: Int) = drawText(layout, topLeft = Offset(0f, (bottom - layout.firstBaseline)))
            for ((leaves, side, reaches) in layers) {
                if (joinsAbove) draw(leaves, 0)
                // Whole cells down, the last one ending at the bottom over the one before
                var bottom = tile
                while (bottom < height) { draw(side, bottom); bottom += tile }
                if (height > 0) draw(side, height)
                if (endsOnFrame) draw(reaches, height + tile)
            }
        }
    })
}

/**
 * A frame around [content]: a panel on its own ground, its border written in the font's pieces.
 *
 * A frame says "object" (pixel-ui): a card, a tile, a dialog, a button, a message. Its content is
 * drawn on the panel's surface (LocalRetroSurface), its inks measured against the panel's ground.
 * An [input] is a place on the page rather than an object on it: it stays on the surface around
 * it, its fill that surface's ground.
 *
 * Its size falls on whole cells both ways. A size the caller imposes is rounded down to whole
 * cells, the frame centred in it; otherwise the content decides. A [fillContent] frame given its
 * height takes all of it, in whole drawing pixels: the grid's rows are free of the cells
 * (RetroTheme.gridRowGapPx), and a tile two rows high would otherwise lose most of a cell, half
 * above and half below. Its bottom row goes to the bottom, and one more hollow row drawn under
 * the others closes the gap: a side piece is the same all the way down, so nothing shows the joint. Across, the content is inset by a whole cell each side;
 * down, it is centred in what the frame leaves, the frame keeping [air] around it: the border
 * alone for a [compact] frame (a field, one line in two rows), a whole cell otherwise. A frame
 * takes at least [minRows] rows: a button's word keeps air above and below it in three.
 *
 * [pressed] swaps the border's two tones while a finger is down: no ripple in this register. A
 * frame inside an item being lifted (LocalRetroLifted) swaps them too.
 *
 * A [filled] frame is chosen: its inside takes the dim ink, a middle tone in every palette, its
 * content written in the ground's colour (4.5 contrast or more in the retro palettes). An [off] frame cannot be used: its border in the dim ink, its two tones one.
 *
 * A [fillContent] frame gives its content all its inside, a cell in from every edge, laid from the
 * top: a tile, whose content places itself.
 */
@Composable
internal fun Framed(
    modifier: Modifier = Modifier,
    input: Boolean = false,
    compact: Boolean = false,
    minRows: Int = 2,
    pressed: Boolean = false,
    fillContent: Boolean = false,
    filled: Boolean = false,
    off: Boolean = false,
    /** The inside's colour of a [filled] frame, in place of the dim ink: a gesture in its tool's colour. */
    fillColor: Color? = null,
    /** A motif laid inside the frame, over its fill, from the panel's corner (docs/THEMES.md, « What a theme is in the app »); none when null. */
    texture: androidx.compose.ui.graphics.Brush? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val grid = retroGrid()
    val surface = if (input) retroSurface else retroColors.panel
    val swapped = pressed || LocalRetroLifted.current
    val outer = (if (off) surface.dim else if (swapped) surface.borderInner else surface.borderOuter).srgb
    val inner = (if (off) surface.dim else if (swapped) surface.borderOuter else surface.borderInner).srgb
    val fill = if (filled) fillColor ?: surface.dim.srgb else surface.ground.srgb
    val measurer = rememberTextMeasurer()
    val style = grid.text
    val tile = grid.cellPx
    // A tile's background, laid inside the frame's line
    val ground = app.treelune.core.background.ui.currentGround()
    val border = grid.px(RetroGrid.BORDER)
    val air = if (compact) border else tile

    val drawn = modifier.drawWithCache {
        // Two cells at least each way, as the layout below asks: a parent that squeezes the frame
        // under them gets the frame overflowing its place, never a row of a negative count of pieces
        val columns = (size.width / tile).toInt().coerceAtLeast(2)
        val rows = (size.height / tile).toInt().coerceAtLeast(2)
        // A tile's frame stretched down to its whole height, in whole drawing pixels; another
        // frame whole cells high
        val height = if (fillContent) maxOf(size.height.toInt() / grid.scale * grid.scale, rows * tile) else rows * tile
        val extra = height - rows * tile
        // What is left past the whole cells, shared on both sides in whole drawing pixels
        val origin = Offset(centring(size.width.toInt(), columns * tile, grid.scale).toFloat(),
            centring(size.height.toInt(), height, grid.scale).toFloat())
        fun layersOf(row: Int, of: Int) = listOf(false, true).map { dark ->
            measurer.measure(frameRow(columns, row, of, dark), style.copy(color = if (dark) inner else outer), softWrap = false)
        }
        val layers = (0 until rows).map { row -> layersOf(row, rows) }
        // The hollow row closing a stretched frame's gap, just above its bottom row
        val joint = if (extra > 0) layersOf(1, 3) else null
        onDrawWithContent {
            drawRect(fill, topLeft = origin + Offset(border.toFloat(), border.toFloat()),
                size = Size(columns * tile - 2f * border, height - 2f * border))
            // The motif's cells counted from the panel's corner, on whole drawing pixels
            texture?.let { brush ->
                translate(left = origin.x + border, top = origin.y + border) {
                    drawRect(brush, size = Size(columns * tile - 2f * border, height - 2f * border))
                }
            }
            // A tile's background over its motif, inside the frame's line, which is drawn over it
            drawGround(ground, false, origin.x + border, origin.y + border, columns * tile - 2f * border, height - 2f * border)
            // A piece fills the eleven rows above its baseline: the row's cell ends there.
            fun draw(both: List<androidx.compose.ui.text.TextLayoutResult>, bottom: Int) {
                for (layout in both) drawText(layout, topLeft = origin + Offset(0f, bottom - layout.firstBaseline))
            }
            // Under the others, so that the corners stay on top of it
            joint?.let { draw(it, height - tile) }
            layers.forEachIndexed { row, both -> draw(both, if (row == rows - 1) height else (row + 1) * tile) }
            drawContent()
            // What the background lays in front of the content, inside the frame's line
            drawGround(ground, true, origin.x + border, origin.y + border, columns * tile - 2f * border, height - 2f * border)
        }
    }

    Layout(
        modifier = drawn,
        content = {
            CompositionLocalProvider(LocalRetroSurface provides if (input) LocalRetroSurface.current else RetroSurface.PANEL) {
                Box(content = content)
            }
        },
    ) { measurables, constraints ->
        val givenColumns = if (constraints.hasFixedWidth) (constraints.maxWidth / tile).coerceAtLeast(2) else null
        val givenRows = if (constraints.hasFixedHeight) (constraints.maxHeight / tile).coerceAtLeast(2) else null
        val room = when {
            givenColumns != null -> (givenColumns - 2) * tile
            constraints.hasBoundedWidth -> (constraints.maxWidth / tile - 2).coerceAtLeast(0) * tile
            else -> Constraints.Infinity
        }
        if (fillContent && givenColumns != null && givenRows != null) {
            // The frame's whole height, as it is drawn above
            val height = maxOf(constraints.maxHeight / grid.scale * grid.scale, givenRows * tile)
            val inside = Constraints.fixed(room, (height - 2 * tile).coerceAtLeast(0))
            val placeable = measurables.single().measure(inside)
            return@Layout layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.place(centring(constraints.maxWidth, givenColumns * tile, grid.scale) + tile,
                    centring(constraints.maxHeight, height, grid.scale) + tile)
            }
        }
        val placeable = measurables.single().measure(
            Constraints(
                minWidth = if (givenColumns != null) room else 0,
                maxWidth = room,
                maxHeight = when {
                    givenRows != null -> (givenRows * tile - 2 * border).coerceAtLeast(0)
                    constraints.hasBoundedHeight -> (constraints.maxHeight - 2 * border).coerceAtLeast(0)
                    else -> Constraints.Infinity
                },
            )
        )
        val columns = givenColumns ?: (cells(placeable.width, tile) + 2).coerceAtLeast(2)
        val rows = givenRows ?: cells(placeable.height + 2 * air, tile).coerceAtLeast(minRows)
        val width = columns * tile
        val height = rows * tile
        // An imposed size keeps its place, the frame centred in it (drawWithCache does the same)
        val outerWidth = if (givenColumns != null) constraints.maxWidth else width
        val outerHeight = if (givenRows != null) constraints.maxHeight else height
        layout(outerWidth, outerHeight) {
            val left = centring(outerWidth, width, grid.scale)
            val top = centring(outerHeight, height, grid.scale)
            // Centred down in whole drawing pixels: the vertical is free, as long as it is whole.
            val slack = (height - placeable.height) / 2 / grid.scale * grid.scale
            placeable.place(left + tile, top + slack)
        }
    }
}

/** Where a frame [inner] wide starts in a place [outer] wide: centred, in whole drawing pixels of [scale]. */
private fun centring(outer: Int, inner: Int, scale: Int): Int = (outer - inner) / 2 / scale * scale

/** How many whole cells [span] pixels take. */
private fun cells(span: Int, tile: Int): Int = (span + tile - 1) / tile

package app.treelune.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.treelune.core.look.TileBands
import app.treelune.core.look.TileParts
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.themes.TileRuleEnd
import app.treelune.core.ui.UI

/** A piece's block, [width] × [height] cells, and the parts its choices lay in it (TileShow.lay). */
data class InnerParts(val width: Int, val height: Int, val parts: List<TileParts.Part>)

/**
 * The parts a thing's tile draws in the block it is given, where it stands as a piece of a zone's
 * tile (UI.LookCard), without the tile's frame; null elsewhere.
 */
val LocalInnerParts = androidx.compose.runtime.staticCompositionLocalOf<InnerParts?> { null }

/** Whether what is drawn here is a piece of a zone's tile: its icon is then the small one (UI.TileIcon), the zone's standing out. */
val LocalZonePiece = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * [parts] laid on the cells of a tile's frame, [width] columns and [rows] rows ([rows] null for a
 * tile that follows its content, as many rows as its parts take), each drawn by [content] over
 * the cells it spans (docs/design/tile-display.md).
 *
 * The rows and the columns are bands of equal size (TileBands): a fixed tile's inside cut into as
 * many, a tile that follows its content as tall as its rows at the grid's pitch. Side by side, two
 * parts keep the smallest space between them, so that their texts never touch.
 *
 * On a zone's tile ([ruled]), the bands stand between the tile's seen edges
 * (ThemeContract.zoneTileInsets), and each piece is closed on its four sides (TileBands.rules) by
 * rules across (UI.TileRule) and between columns (UI.TileColumnRule), or by the tile's own frame;
 * its title stands free, and what no part takes stays open.
 *
 * A body that grows (TileParts.Part.grows) is as tall as its content, at least the rows it takes,
 * and what lies under it moves down by as much; a part beside it stays where it is.
 */
@Composable
fun TilePartsLayout(width: Int, rows: Int?, parts: List<TileParts.Part>, ruled: Boolean, content: @Composable (TileParts.Part) -> Unit) {
    val density = LocalDensity.current
    val theme = CurrentTheme.current
    val rowPx = with(density) { LocalGridRow.current.roundToPx() }
    val gapPx = theme.gridRowGapPx()
    val pitch = rowPx + gapPx
    val insets = if (ruled) theme.zoneTileInsets() else PaddingValues(0.dp)
    val ltr = androidx.compose.ui.unit.LayoutDirection.Ltr
    val top = with(density) { insets.calculateTopPadding().roundToPx() }
    val bottom = with(density) { insets.calculateBottomPadding().roundToPx() }
    val start = with(density) { insets.calculateStartPadding(ltr).roundToPx() }
    val end = with(density) { insets.calculateEndPadding(ltr).roundToPx() }
    val sideGap = if (ruled) 0 else with(density) { UI.Space.XS.roundToPx() }
    val count = rows ?: (parts.maxOfOrNull { it.y + it.height } ?: 1)
    // The boxes the rules go around: a zone's pieces; its title stands free, without a frame
    val boxes = parts.filter { it.kind != TileParts.Kind.TITLE }.map { TileBands.Box(it.x, it.width, it.y, it.y + it.height - 1) }
    val (ruledAcross, upright) = remember(boxes, width, count, ruled) {
        if (ruled) TileBands.rules(boxes, width, count) else emptyList<TileBands.Across>() to emptyList()
    }
    val growing = parts.indexOfFirst { it.grows }
    Layout(
        content = {
            parts.forEachIndexed { i, part -> key(i, part) { Box(modifier = Modifier.fillMaxSize()) { content(part) } } }
            if (ruled) {
                // One rule across for its thickness, then those drawn; one between columns for its width, then those drawn
                UI.TileRule()
                ruledAcross.forEach { UI.TileRule(it.start, it.end) }
                UI.TileColumnRule()
                upright.forEach { UI.TileColumnRule(it.joinsAbove, it.endsOnFrame) }
            }
        }
    ) { measurables, constraints ->
        val partMeasurables = measurables.subList(0, parts.size)
        val rule = if (ruled) measurables[parts.size].measure(Constraints.fixedWidth(constraints.maxWidth)).height else 0
        val columnRule = if (ruled) measurables[parts.size + 1 + ruledAcross.size].measure(Constraints(maxHeight = 0)).width else sideGap
        val columns = TileBands.bands(constraints.maxWidth, width, start, end, columnRule)
        fun x(part: TileParts.Part) = columns[part.x].start
        fun w(part: TileParts.Part) = (columns[part.x + part.width - 1].end - columns[part.x].start).coerceAtLeast(0)

        if (growing >= 0) {
            // Rows at the grid's pitch; the growing body as tall as its content, what lies under it moved down
            val grows = parts[growing]
            val nominal = grows.height * pitch - gapPx
            val grown = partMeasurables[growing].measure(Constraints(minWidth = w(grows), maxWidth = w(grows))).let { it to maxOf(it.height, nominal) }
            val extra = grown.second - nominal
            fun rowTop(r: Int) = TileBands.followingTop(r, pitch, grows.y + grows.height, extra)
            val placeables = partMeasurables.mapIndexed { i, measurable ->
                if (i == growing) grown.first else {
                    val part = parts[i]
                    measurable.measure(Constraints.fixed(w(part), (rowTop(part.y + part.height - 1) + rowPx - rowTop(part.y)).coerceAtLeast(0)))
                }
            }
            // To the row after the last: the body's growth counts when nothing lies under it too
            val length = rowTop(count) - gapPx
            layout(constraints.maxWidth, length) {
                placeables.forEachIndexed { i, placeable -> placeable.place(x(parts[i]), rowTop(parts[i].y)) }
            }
        } else {
            val fixed = rows != null && constraints.hasBoundedHeight
            val length = if (fixed) constraints.maxHeight else TileBands.followingLength(count, pitch, top, bottom, rule)
            val bands = TileBands.bands(length, count, top, bottom, rule)
            fun y(part: TileParts.Part) = bands[part.y].start
            fun h(part: TileParts.Part) = (bands[part.y + part.height - 1].end - bands[part.y].start).coerceAtLeast(0)
            val placeables = partMeasurables.mapIndexed { i, measurable -> measurable.measure(Constraints.fixed(w(parts[i]), h(parts[i]))) }
            // A rule across from side to side, or to the rule between columns it meets: over the place
            // where they meet when that one ends there, up to its edge when it passes
            val across = if (!ruled) emptyList() else measurables.subList(parts.size + 1, parts.size + 1 + ruledAcross.size).mapIndexed { i, measurable ->
                val line = ruledAcross[i]
                val from = if (line.from == 0) 0 else columns[line.from].rule!! + if (line.start == TileRuleEnd.THROUGH) columnRule else 0
                val to = if (line.until == width) constraints.maxWidth else columns[line.until].rule!! + if (line.end == TileRuleEnd.THROUGH) 0 else columnRule
                measurable.measure(Constraints.fixedWidth((to - from).coerceAtLeast(0))) to from
            }
            // A rule between columns from the line above its bands to the line under them: the frame's or a rule's
            val uprights = if (!ruled) emptyList() else measurables.subList(parts.size + 2 + ruledAcross.size, measurables.size).mapIndexed { i, measurable ->
                val line = upright[i]
                val from = if (line.first == 0) 0 else bands[line.first].rule!! + rule
                val to = if (line.last == count - 1) length else bands[line.last + 1].rule!!
                measurable.measure(Constraints.fixedHeight((to - from).coerceAtLeast(0))) to from
            }
            layout(constraints.maxWidth, length) {
                placeables.forEachIndexed { i, placeable -> placeable.place(x(parts[i]), y(parts[i])) }
                across.forEachIndexed { i, (placeable, from) -> placeable.place(from, bands[ruledAcross[i].band].rule!!) }
                uprights.forEachIndexed { i, (placeable, from) -> placeable.place(columns[upright[i].column].rule!!, from) }
            }
        }
    }
}

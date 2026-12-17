package app.treelune.core.background.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.background.Backgrounds
import app.treelune.core.background.GroundNeeds
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.themes.TagColor
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * A background ready to be drawn on one surface, a tile or a page: what draws it, the instant it
 * is drawn at (moving while something of it moves), how wide a cell of the grid is there.
 */
class Ground(
    val painter: GroundPainter,
    val surface: GroundSurface,
    /** How wide a cell of the tiles' grid is, gap included, in screen pixels: the same on every tile and page, so that a scene has one grain everywhere. */
    val cellPx: Float,
    val time: MutableLongState,
    /** Where the page is scrolled, from 0 at its top to 1 at its bottom; 0 on a tile. */
    val scroll: MutableFloatState,
    /** The layers and pieces left empty, the phone having had not the memory to read them. */
    val missing: List<String> = emptyList(),
    /** The piece chosen on the background's settings page, by its name, which its preview outlines in the colour given. */
    val highlight: Pair<String, androidx.compose.ui.graphics.Color>? = null,
    /** The colour laid over what comes behind the content, where something is to be read: the whole of it, or a part, in shares of the surface. */
    private val veil: Pair<androidx.compose.ui.graphics.Color, Rect>? = null,
    /** Settings shown at other values than theirs, by their keys, pieces by their names: those a slider is being moved to on its settings page. */
    private val live: Map<String, app.treelune.core.background.Setting> = emptyMap()
) {
    /** It with [veil] over what comes behind the content, on [part] of it, in shares of its width and height. */
    fun veiled(veil: androidx.compose.ui.graphics.Color, part: Rect = WHOLE) = Ground(painter, surface, cellPx, time, scroll, missing, highlight, veil to part, live)

    /** Its part behind the content ([front] false), its veil over it, or in front of it, on the whole of [scope]. */
    fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope, front: Boolean) {
        val t = time.longValue
        val moved = live.entries.associate { (key, value) ->
            app.treelune.core.background.BackgroundSettings.renamed(key, painter.loaded.background, toName = false) to app.treelune.core.background.Moving.still(value)
        }
        painter.draw(scope, surface, front, t, painter.values(t) + moved, cellPx, scroll.floatValue, highlight)
        if (!front) veil?.let { (color, part) ->
            val (w, h) = scope.size
            val from = Offset((part.left * w).roundToInt().toFloat(), (part.top * h).roundToInt().toFloat())
            scope.drawRect(color, from, Size((part.right * w).roundToInt() - from.x, (part.bottom * h).roundToInt() - from.y))
        }
    }

    private companion object {
        val WHOLE = Rect(0f, 0f, 1f, 1f)
    }
}

/**
 * The background of the tile or the page being drawn, which its theme lays inside its frame
 * ([tileGround]); none outside a tile's frame, so that a frame drawn inside the content draws none.
 */
val LocalTileGround = staticCompositionLocalOf<Ground?> { null }

/** Where the page being shown is scrolled, from 0 at its top to 1 at its bottom, which the page's scroll writes (pageScroll); none outside a page with a background. */
val LocalPageScroll = staticCompositionLocalOf<MutableFloatState?> { null }

/**
 * [content], a page, laid over [owner]'s background on its page: the scene running through its
 * height as the page scrolls, the pieces fixed on the screen, what comes in front over the content.
 */
@Composable
fun PageGround(owner: String?, color: TagColor?, content: @Composable () -> Unit) {
    val ground = rememberGround(owner, GroundSurface.PAGE, PAGE_CELLS, color)
    if (ground == null) return content()
    // Drawn over the window's whole width, past the margins a theme's frame leaves at its sides
    // (the retro's, which hold what its grid of cells does not)
    val width = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toFloat()
    val left = remember { mutableFloatStateOf(0f) }
    androidx.compose.runtime.CompositionLocalProvider(LocalTileGround provides null) {
        androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxSize().onGloballyPositioned { left.floatValue = it.positionInWindow().x }.drawWithContent {
            drawGround(ground, front = false, left = -left.floatValue, top = 0f, width = width, height = size.height)
            drawContent()
            drawGround(ground, front = true, left = -left.floatValue, top = 0f, width = width, height = size.height)
        }) {
            androidx.compose.runtime.CompositionLocalProvider(LocalDecor provides rememberDecor(ground, color), LocalPageScroll provides ground.scroll,
                LocalPageRows provides (ground.painter.rowsTop to ground.painter.rowsBottom)) { content() }
        }
    }
}

/**
 * What lies under the text being drawn, when it is a background: the colour the theme's plate
 * takes, or none of its own (null); none ([LocalDecor] null) on a plain ground, on a plate already,
 * or where the background asks for nothing around its content (Halo.NONE).
 */
class Decor(val color: androidx.compose.ui.graphics.Color?)

val LocalDecor = staticCompositionLocalOf<Decor?> { null }

/** What [ground] lays under its content, [color] being its thing's. */
@Composable
fun rememberDecor(ground: Ground?, color: TagColor?): Decor? = when (ground?.painter?.halo) {
    null, app.treelune.core.background.Halo.NONE -> null
    app.treelune.core.background.Halo.NEUTRAL -> Decor(null)
    app.treelune.core.background.Halo.COLOR -> Decor(color?.let { CurrentTheme.current.pictureTone(it, CurrentTheme.paletteMode) })
}

/** [text] as it is on a plain ground; laid straight on a background, set off from it by the theme, as a tile's parts are (ThemeContract.OnDecor). */
@Composable
fun OnGround(text: @Composable () -> Unit) {
    val decor = LocalDecor.current ?: return text()
    CurrentTheme.current.OnDecor(icon = false, color = decor.color) {
        androidx.compose.runtime.CompositionLocalProvider(LocalDecor provides null) {
            androidx.compose.foundation.layout.Box(modifier = Modifier.padding(horizontal = app.treelune.core.ui.UI.Space.S, vertical = app.treelune.core.ui.UI.Space.XS)) { text() }
        }
    }
}

/** [icon] as it is on a plain ground; laid straight on a background, set off from it the theme's way at its own size (ThemeContract.OnDecor). */
@Composable
fun OnIcon(icon: @Composable () -> Unit) {
    val decor = LocalDecor.current ?: return icon()
    CurrentTheme.current.OnDecor(icon = true, color = decor.color) {
        androidx.compose.runtime.CompositionLocalProvider(LocalDecor provides null) { icon() }
    }
}

/** The empty rows the page being shown keeps at its top and its bottom (Background.rowsTop, rowsBottom). */
val LocalPageRows = staticCompositionLocalOf { 0 to 0 }

/**
 * The empty rows the page keeps at its top ([top]) or its bottom, as tall as the grid's cells
 * there: under a page's header, and at its end. Nothing on a page without a background.
 */
@Composable
fun PageRows(top: Boolean) {
    val (above, below) = LocalPageRows.current
    val rows = if (top) above else below
    if (rows <= 0) return
    val density = androidx.compose.ui.platform.LocalDensity.current
    val width = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
    val cell = with(density) { CurrentTheme.current.gridCellPx(width).toDp() }
    androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(cell * rows))
}

/** How many cells of the grid a page is wide. */
private const val PAGE_CELLS = 4

/**
 * [owner]'s background on [surface], read and kept moving; null when it has none, or shows nothing
 * there. [color], its zone's or its tool's colour, which an image's tinted part takes. A tile is
 * [cells] wide and [rows] high, null when its height follows its content; [wide], alone on the page's width, its cells
 * drawn wider (one column).
 *
 * What draws it changes whole, once the images of its new state are read: until then the one before
 * stays, so that an hour set at once leaves no layer empty.
 */
@Composable
fun rememberGround(owner: String?, surface: GroundSurface, cells: Int, color: TagColor?, rows: Int? = null, wide: Boolean = false): Ground? {
    if (owner == null) return null
    val context = LocalContext.current
    val version by Backgrounds.version.collectAsState()
    val loaded by produceState<Backgrounds.Loaded?>(null, owner, version) { value = Backgrounds.settle(context, owner, System.currentTimeMillis()) }
    val current = loaded?.takeIf { it.owner == owner } ?: return null
    if (current.background.empty) return null
    if (surface == GroundSurface.TILE && !current.background.tile) return null
    if (surface == GroundSurface.PAGE && !current.background.page) return null
    val dark = CurrentTheme.isDark
    val tint = color?.let { CurrentTheme.current.pictureTone(it, CurrentTheme.paletteMode) }
    // The surfaces its scene covers, the page the screen, as high as it at most for a tile whose height is not known
    val screen = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val cellPx = gridPitchPx()
    // In one column, a tile of one or two cells is drawn twice as wide
    val tileCell = if (wide) cellPx * PAGE_CELLS / cells.coerceIn(2, PAGE_CELLS) else cellPx
    val tileSize = GroundNeeds.Surface(tileCell * cells, rows?.let { it * tileCell } ?: screen.height.toFloat(), tileCell)
    val pageSize = GroundNeeds.Surface(screen.width.toFloat(), screen.height.toFloat(), cellPx)
    val painted by produceState<GroundPainter?>(null, current, surface, dark, tint, screen, tileSize) {
        // Nothing of it read yet: what draws it is there at once, drawing nothing, its page laid only once
        if (value?.loaded?.owner != owner) value = GroundPainter(current, emptyMap())
        val sample = GroundNeeds(current).sample(
            // Drawn on its page, a tile is the smaller of the two: its zoom alone counts, its size unknown there
            if (!current.background.tile) null else if (surface == GroundSurface.TILE) tileSize else GroundNeeds.Surface(0f, 0f, cellPx),
            if (current.background.page) pageSize else null)
        value = GroundPainter(current, GroundImages.files(context, current, surface == GroundSurface.PAGE, dark, tint?.toArgb(), sample)
            .mapNotNull { (name, read) -> GroundImages.load(context, read.file, read.sample, read.tint)?.let { name to it } }.toMap())
    }
    val painter = painted?.takeIf { it.loaded.owner == owner } ?: return null
    val time = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val scroll = remember { mutableFloatStateOf(0f) }
    // Each frame while something moves, four times a second while a program only waits
    LaunchedEffect(painter) {
        while (painter.animated) {
            val now = System.currentTimeMillis()
            time.longValue = now
            if (painter.sheets || painter.moving(painter.values(now))) withFrameMillis { } else delay(250)
        }
        time.longValue = System.currentTimeMillis()
    }
    // What a program does next (a base set, its end) applied when it comes; the background then read again
    LaunchedEffect(current) {
        val next = current.runs.next(current.state, System.currentTimeMillis()) ?: return@LaunchedEffect
        delay((next - System.currentTimeMillis()).coerceAtLeast(0L) + 1)
        Backgrounds.settle(context, owner, System.currentTimeMillis())
    }
    val missing = remember(painter) { GroundImages.missing(context, painter.loaded) }
    val cell = if (surface == GroundSurface.TILE) tileCell else cellPx
    return remember(painter, surface, cell, missing) { Ground(painter, surface, cell, time, scroll, missing) }
}

/** How wide a cell of the tiles' grid is on a page of this screen, the gap after it included (GridLayout), in pixels. */
@Composable
internal fun gridPitchPx(): Float {
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { app.treelune.core.ui.UI.Space.EDGE.roundToPx() }
    val width = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width - 2 * edge
    return (CurrentTheme.current.gridCellPx(width) + CurrentTheme.current.gridColumnGapPx()).toFloat()
}

/**
 * The background of the tile or page being drawn ([LocalTileGround]), laid on the box of its frame
 * that holds its motif and its content: what comes behind the content drawn over the motif, what
 * comes in front over the content. A theme puts it right after its motif, before the padding of its
 * content: the background fills the whole frame. A touch goes through it.
 */
@Composable
fun Modifier.tileGround(shape: androidx.compose.ui.graphics.Shape? = null): Modifier {
    val ground = LocalTileGround.current ?: return this
    return this.then(Modifier.drawWithContent {
        // Cut to the frame's shape, its corners rounded where it has some
        val outline = shape?.createOutline(size, layoutDirection, this)
        fun part(front: Boolean) {
            if (outline == null) ground.draw(this, front)
            else clipPath(pathOf(outline)) { ground.draw(this, front) }
        }
        part(front = false)
        drawContent()
        part(front = true)
    })
}

/** The background of the tile being drawn, for a theme that draws its frame in one pass and lays the background itself ([drawGround]). */
@Composable
fun currentGround(): Ground? = LocalTileGround.current

/**
 * [ground]'s part behind the content ([front] false) or in front of it, drawn into the rectangle
 * [left], [top], [width] × [height] of the frame being drawn, cut to it: for a theme that draws its
 * frame in one pass, its border over the background.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGround(ground: Ground?, front: Boolean, left: Float, top: Float, width: Float, height: Float) {
    if (ground == null || width <= 0f || height <= 0f) return
    clipRect(left, top, left + width, top + height) {
        translate(left, top) {
            val inner = this
            // The painter reads the size of what it draws on: the rectangle, not the whole frame
            withSize(inner, width, height) { ground.draw(this, front) }
        }
    }
}

/** [block] drawn as if [scope] were [width] × [height]. */
private inline fun withSize(scope: androidx.compose.ui.graphics.drawscope.DrawScope, width: Float, height: Float, crossinline block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    val draw = androidx.compose.ui.graphics.drawscope.CanvasDrawScope()
    draw.draw(scope, scope.layoutDirection, scope.drawContext.canvas, androidx.compose.ui.geometry.Size(width, height)) { block() }
}

/** The background behind the content, laid on the box that draws a frame's motif, right after it: for a theme whose content is a sibling of its motif. */
@Composable
fun Modifier.tileGroundBack(): Modifier {
    val ground = LocalTileGround.current ?: return this
    return this.then(Modifier.drawBehind { ground.draw(this, front = false) })
}

/** The background in front of the content, laid on a box over it that fills the frame: for a theme whose content is a sibling of its motif. */
@Composable
fun Modifier.tileGroundFront(): Modifier {
    val ground = LocalTileGround.current ?: return this
    return this.then(Modifier.drawBehind { ground.draw(this, front = true) })
}

/** [outline] as a path to cut along. */
private fun pathOf(outline: androidx.compose.ui.graphics.Outline): androidx.compose.ui.graphics.Path = when (outline) {
    is androidx.compose.ui.graphics.Outline.Generic -> outline.path
    is androidx.compose.ui.graphics.Outline.Rounded -> androidx.compose.ui.graphics.Path().apply { addRoundRect(outline.roundRect) }
    is androidx.compose.ui.graphics.Outline.Rectangle -> androidx.compose.ui.graphics.Path().apply { addRect(outline.rect) }
}

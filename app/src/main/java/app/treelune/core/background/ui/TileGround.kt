package app.treelune.core.background.ui

import android.content.Context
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.background.Backgrounds
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.themes.TagColor
import kotlinx.coroutines.delay

/**
 * A background ready to be drawn on one surface, a tile or a page: what draws it, the instant it
 * is drawn at (moving while something of it moves), how many cells of the grid its surface is wide.
 */
class Ground(
    val painter: GroundPainter,
    val surface: GroundSurface,
    /** How many cells of the grid its surface is wide: a tile's width, four for a page. */
    val cells: Int,
    val time: MutableLongState,
    /** Where the page is scrolled, from 0 at its top to 1 at its bottom; 0 on a tile. */
    val scroll: MutableFloatState,
    /** The layers and pieces left empty, the phone having had not the memory to read them. */
    val missing: List<String> = emptyList(),
    /** The piece chosen on the background's settings page, by its name, which its preview outlines in the colour given. */
    val highlight: Pair<String, androidx.compose.ui.graphics.Color>? = null
)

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
    androidx.compose.runtime.CompositionLocalProvider(LocalTileGround provides ground) {
        androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxSize().tileGround()) {
            androidx.compose.runtime.CompositionLocalProvider(LocalTileGround provides null, LocalPageScroll provides ground.scroll,
                LocalPageRows provides (ground.painter.rowsTop to ground.painter.rowsBottom)) { content() }
        }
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
 * there. [color], its zone's or its tool's colour, which an image's tinted part takes.
 */
@Composable
fun rememberGround(owner: String?, surface: GroundSurface, cells: Int, color: TagColor?): Ground? {
    if (owner == null) return null
    val context = LocalContext.current
    val version by Backgrounds.version.collectAsState()
    val loaded by produceState<Backgrounds.Loaded?>(null, owner, version) { value = Backgrounds.settle(context, owner, System.currentTimeMillis()) }
    val current = loaded ?: return null
    if (current.background.empty) return null
    if (surface == GroundSurface.TILE && !current.background.tile) return null
    if (surface == GroundSurface.PAGE && !current.background.page) return null
    val images by produceState<Map<String, ImageBitmap>>(emptyMap(), current) { value = load(context, current) }
    val dark = CurrentTheme.isDark
    val tint = color?.let { CurrentTheme.current.pictureTone(it, CurrentTheme.paletteMode) }
    val painter = remember(current, images, dark, tint) { GroundPainter(current, images, dark, tint) }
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
    val missing = remember(images) { missing(context, current) }
    return remember(painter, surface, cells, missing) { Ground(painter, surface, cells, time, scroll, missing) }
}

/** Every image [loaded] draws, read, a smooth scene's reduced to what it shows; one the phone could not read is left out. */
private suspend fun load(context: Context, loaded: Backgrounds.Loaded): Map<String, ImageBitmap> {
    val sample = GroundImages.sceneSample(context, loaded)
    return GroundImages.files(context, loaded).mapNotNull { (key, file) ->
        GroundImages.load(context, file, if (key.startsWith("scene/")) sample else 1)?.let { key to it }
    }.toMap()
}

/** The layers and pieces of [loaded] the phone had not the memory to read an image of, by their names. */
fun missing(context: Context, loaded: Backgrounds.Loaded): List<String> {
    val files = GroundImages.files(context, loaded).filterValues { GroundImages.failed(it) }.keys
    if (files.isEmpty()) return emptyList()
    val layers = loaded.scene?.layers.orEmpty().filter { l -> l.images.any { "scene/${loaded.scene!!.id}/${it.file}" in files } }.map { it.name }
    val pieces = loaded.background.pieces.filter { p ->
        loaded.lots[p.lot]?.pieces?.firstOrNull { it.name == p.piece }?.images?.any { "lot/${p.lot}/${it.shown.file}" in files } == true
    }.map { it.name }
    return layers + pieces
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
    val highlight = ground.highlight
    return this.then(Modifier.drawWithContent {
        val t = ground.time.longValue
        val values = ground.painter.values(t)
        val cellPx = size.width / ground.cells.coerceAtLeast(1)
        // Cut to the frame's shape, its corners rounded where it has some
        val outline = shape?.createOutline(size, layoutDirection, this)
        fun part(front: Boolean) {
            if (outline == null) ground.painter.draw(this, ground.surface, front, t, values, cellPx, ground.scroll.floatValue, highlight)
            else clipPath(pathOf(outline)) { ground.painter.draw(this, ground.surface, front, t, values, cellPx, ground.scroll.floatValue, highlight) }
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
    val t = ground.time.longValue
    val values = ground.painter.values(t)
    clipRect(left, top, left + width, top + height) {
        translate(left, top) {
            val inner = this
            // The painter reads the size of what it draws on: the rectangle, not the whole frame
            withSize(inner, width, height) { ground.painter.draw(this, ground.surface, front, t, values, width / ground.cells.coerceAtLeast(1), ground.scroll.floatValue, ground.highlight) }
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
    val highlight = ground.highlight
    return this.then(Modifier.drawBehind {
        ground.painter.draw(this, ground.surface, front = false, t = ground.time.longValue, values = ground.painter.values(ground.time.longValue),
            cellPx = size.width / ground.cells.coerceAtLeast(1), scroll = ground.scroll.floatValue, highlight = highlight)
    })
}

/** The background in front of the content, laid on a box over it that fills the frame: for a theme whose content is a sibling of its motif. */
@Composable
fun Modifier.tileGroundFront(): Modifier {
    val ground = LocalTileGround.current ?: return this
    val highlight = ground.highlight
    return this.then(Modifier.drawBehind {
        ground.painter.draw(this, ground.surface, front = true, t = ground.time.longValue, values = ground.painter.values(ground.time.longValue),
            cellPx = size.width / ground.cells.coerceAtLeast(1), scroll = ground.scroll.floatValue, highlight = highlight)
    })
}

/** [outline] as a path to cut along. */
private fun pathOf(outline: androidx.compose.ui.graphics.Outline): androidx.compose.ui.graphics.Path = when (outline) {
    is androidx.compose.ui.graphics.Outline.Generic -> outline.path
    is androidx.compose.ui.graphics.Outline.Rounded -> androidx.compose.ui.graphics.Path().apply { addRoundRect(outline.roundRect) }
    is androidx.compose.ui.graphics.Outline.Rectangle -> androidx.compose.ui.graphics.Path().apply { addRect(outline.rect) }
}

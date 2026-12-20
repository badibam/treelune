package app.treelune.core.background.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.treelune.core.background.BackgroundSettings
import app.treelune.core.background.BackgroundSpecs
import app.treelune.core.background.Backgrounds
import app.treelune.core.background.FriezePart
import app.treelune.core.background.Item
import app.treelune.core.background.Moving
import app.treelune.core.background.PieceKind
import app.treelune.core.background.PieceSpec
import app.treelune.core.background.Placed
import app.treelune.core.background.Render
import app.treelune.core.background.Setting
import app.treelune.core.background.Shown
import app.treelune.core.background.Spot
import app.treelune.core.background.atProgress
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Where a background is drawn: on its tile, or across its page. */
enum class GroundSurface(val key: String) { TILE(BackgroundSettings.TILE), PAGE(BackgroundSettings.PAGE) }

/**
 * Draws a background at an instant (docs/BACKGROUNDS.md, « Layers and dimensions », « The
 * framing », « Pieces of decoration »): its composition from the back to the front, the part
 * behind the tile's content or the part in front of it.
 *
 * - The scene: its grain the same on every tile (its pixels per cell of the grid, times the zoom,
 *   a whole number of screen pixels in pixels), never less than covers the surface, placed by x
 *   and y as CSS's `background-position`; on the page, its height run through as the page scrolls.
 * - An image shows at the product of the shares of the values it names, its sheet's step by the
 *   time; its dark version in the dark mode, its part in the thing's colour over it. Images that
 *   share a place by their weights (an hour and the next) add up, each for its share, so that the
 *   one shown stays as plain halfway as at either end ([Frame.mixed]).
 * - A piece: its size its lot's, times its zoom; in its corner, along its edge at its place, at
 *   its place for a free one (its middle, in percent of the surface), repeated along an edge for a
 *   frieze, over the whole surface for an ambiance.
 * - The strength, the brightness and the saturation over the whole of it, never the content.
 *
 * @param images The images read for the mode shown, by their name in the background's terms (GroundImages.files)
 */
class GroundPainter(
    val loaded: Backgrounds.Loaded,
    private val images: Map<String, ImageBitmap>
) {
    private val contentAt = loaded.background.items.indexOf(Item.Content).let { if (it < 0) loaded.background.items.size else it }

    /** Whether something of it moves on its own: a sheet, or a program running. */
    val animated: Boolean = loaded.state.runs.any { !it.waiting } ||
        loaded.scene?.layers?.any { it.frames > 1 } == true ||
        loaded.background.pieces.any { p -> spec(p)?.let { it.frames > 1 } == true }

    /** The empty rows its page keeps at its top and its bottom. */
    val rowsTop: Int get() = loaded.background.rowsTop
    val rowsBottom: Int get() = loaded.background.rowsBottom

    /** What the theme adds around the tile's parts because of the background. */
    val halo: app.treelune.core.background.Halo get() = loaded.background.halo

    /** Whether a sheet moves in it: a frame must follow each frame. */
    val sheets: Boolean = loaded.scene?.layers?.any { it.frames > 1 } == true || loaded.background.pieces.any { p -> spec(p)?.let { it.frames > 1 } == true }

    private fun spec(placed: Placed): PieceSpec? = loaded.lots[placed.lot]?.pieces?.firstOrNull { it.name == placed.piece }

    /** The values of every setting at [t]. */
    fun values(t: Long): Map<String, Moving> = loaded.runs.shown(loaded.state, loaded.settings, t)

    /** Whether a setting is on its way at [t]: a frame must follow. */
    fun moving(values: Map<String, Moving>): Boolean = values.values.any { it.progress < 1.0 }

    /**
     * The part of the background on [surface] behind the content ([front] false) or in front of it,
     * at [t], on a surface of [cellPx] per cell of the grid; on the page, [scroll] from 0 at its top to 1 at its bottom.
     */
    fun draw(scope: DrawScope, surface: GroundSurface, front: Boolean, t: Long, values: Map<String, Moving>, cellPx: Float, scroll: Float = 0f,
             highlight: Pair<String, Color>? = null) = with(scope) {
        val items = loaded.background.items.let { if (front) it.drop(contentAt + 1) else it.take(contentAt) }.filter { shows(it, surface) }
        if (items.isEmpty() || size.width <= 0f || size.height <= 0f) return@with
        fun number(key: String, fallback: Double) = (values[key]?.atProgress() as? Setting.Number)?.value ?: fallback
        val prefix = surface.key
        val strength = (number("$prefix.${BackgroundSettings.STRENGTH}", 100.0) / 100.0).toFloat().coerceIn(0f, 1f)
        if (strength <= 0f) return@with
        val brightness = (number("$prefix.${BackgroundSettings.BRIGHTNESS}", 100.0) / 100.0).toFloat()
        val saturation = (number("$prefix.${BackgroundSettings.SATURATION}", 100.0) / 100.0).toFloat()
        val layered = strength < 1f || brightness != 1f || saturation != 1f
        if (layered) {
            val matrix = ColorMatrix().apply { setToSaturation(saturation) }
            matrix.timesAssign(ColorMatrix(floatArrayOf(brightness, 0f, 0f, 0f, 0f, 0f, brightness, 0f, 0f, 0f, 0f, 0f, brightness, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
            drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint().apply { alpha = strength; colorFilter = ColorFilter.colorMatrix(matrix) })
        }
        val frame = Frame(this, surface, values, cellPx, scroll, highlight)
        items.forEach { item ->
            when (item) {
                is Item.Layer -> frame.layer(item.name, t)
                is Item.Piece -> loaded.background.piece(item.id)?.let { frame.piece(it, t) }
                Item.Content -> Unit
            }
        }
        if (layered) drawContext.canvas.restore()
    }

    private fun shows(item: Item, surface: GroundSurface): Boolean = when (item) {
        is Item.Layer -> loaded.background.layerOn(item.name).let { if (surface == GroundSurface.TILE) it.onTile() else it.onPage() }
        is Item.Piece -> loaded.background.piece(item.id)?.on?.let { if (surface == GroundSurface.TILE) it.onTile() else it.onPage() } == true
        Item.Content -> false
    }

    /** How strongly [shown] shows: the product of the shares of the values it names, at [values]. */
    private fun weight(shown: Shown, values: Map<String, Moving>): Float = shown.conditions.entries.fold(1.0) { w, (dimension, value) ->
        val shares = (values[dimension]?.atProgress() as? Setting.Mix)?.shares() ?: return@fold 0.0
        w * (shares[value] ?: 0.0)
    }.toFloat()

    /** The image [file] under [prefix], and its tinted part. */
    private fun files(prefix: String, file: String): Pair<ImageBitmap?, ImageBitmap?> =
        images["$prefix$file"] to images["$prefix${BackgroundSpecs.companion(file, ".tint")}"]

    /** One drawing of the background on a surface. */
    private inner class Frame(val scope: DrawScope, val surface: GroundSurface, val values: Map<String, Moving>, val cellPx: Float, val scroll: Float,
                              /** The piece chosen on the settings page, by its name, outlined in the colour given. */
                              val highlight: Pair<String, Color>? = null) {

        private fun number(key: String, fallback: Double) = (values[key]?.atProgress() as? Setting.Number)?.value ?: fallback

        private fun step(frames: Int, fps: Float, t: Long): Int =
            if (frames <= 1 || fps <= 0f) 0 else (floor(t / (1000.0 / fps)).toLong() % frames).toInt()

        /** [picture] (and its tinted part) drawn from its step [step] of [frames] into [left], [top], [width] × [height]. */
        private fun put(pictures: Pair<ImageBitmap?, ImageBitmap?>, frames: Int, step: Int, left: Float, top: Float, width: Float, height: Float, alpha: Float, sharp: Boolean) {
            val (picture, tinted) = pictures
            if (alpha <= 0.001f || picture == null) return
            val w = picture.width / frames
            val quality = if (sharp) FilterQuality.None else FilterQuality.Low
            val dst = IntOffset(left.roundToInt(), top.roundToInt())
            val dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1))
            scope.drawImage(picture, IntOffset(step * w, 0), IntSize(w, picture.height), dst, dstSize, alpha = alpha.coerceAtMost(1f), filterQuality = quality)
            if (tinted != null) scope.drawImage(tinted, IntOffset(step * w, 0), IntSize(w, tinted.height), dst, dstSize, alpha = alpha.coerceAtMost(1f), filterQuality = quality)
        }

        /**
         * [images] drawn by [draw], each with how strongly it shows. Several that share one whole,
         * their weights 1 at most together, add up, each for its share: laid one over the other, two
         * halves would cover three quarters alone, and the tile would show through a nightfall.
         * Otherwise each over the one before: a night's addition over a picture always there.
         */
        private fun <T> mixed(images: List<T>, shown: (T) -> Shown, draw: (T, Float) -> Unit) {
            val showing = images.map { it to weight(shown(it), values) }.filter { it.second > 0.001f }
            if (showing.size < 2 || showing.sumOf { it.second.toDouble() } > 1.001) return showing.forEach { (image, weight) -> draw(image, weight) }
            val canvas = scope.drawContext.canvas
            val all = Rect(0f, 0f, scope.size.width, scope.size.height)
            canvas.saveLayer(all, Paint())
            showing.forEach { (image, weight) ->
                canvas.saveLayer(all, Paint().apply { alpha = weight; blendMode = BlendMode.Plus })
                draw(image, 1f)
                canvas.restore()
            }
            canvas.restore()
        }

        /** The scale of the scene's pixels: its grain times the zoom, never less than covers the surface, whole in pixels. */
        private val sceneScale: Float by lazy {
            val scene = loaded.scene ?: return@lazy 1f
            val zoom = number("${surface.key}.${BackgroundSettings.ZOOM}", 1.0).toFloat().coerceAtLeast(1f)
            val cover = max(scope.size.width / scene.width, scope.size.height / scene.height)
            val f = max(cellPx / scene.cell * zoom, cover)
            if (scene.render == Render.PIXELS) max(f.roundToInt().toFloat(), ceil(cover)).coerceAtLeast(1f) else f
        }

        /** Where the scene's top left corner falls on the surface. */
        private val sceneAt: Pair<Float, Float> by lazy {
            val scene = loaded.scene ?: return@lazy 0f to 0f
            val w = scene.width * sceneScale
            val h = scene.height * sceneScale
            val x = number("${surface.key}.${BackgroundSettings.X}", 50.0).toFloat() / 100f
            val y = if (surface == GroundSurface.TILE) number("${BackgroundSettings.TILE}.${BackgroundSettings.Y}", 50.0).toFloat() / 100f else scroll
            (scope.size.width - w) * x to (scope.size.height - h) * y
        }

        fun layer(name: String, t: Long) {
            val scene = loaded.scene ?: return
            val layer = scene.layers.firstOrNull { it.name == name } ?: return
            val f = sceneScale
            val (left, top) = sceneAt
            val place = layer.place
            val x = left + (place?.x ?: 0) * f
            val y = top + (place?.y ?: 0) * f
            val w = (place?.width ?: scene.width) * f
            val h = (place?.height ?: scene.height) * f
            val step = step(layer.frames, layer.fps, t)
            mixed(layer.images, { it }) { image, alpha -> put(files("scene/${scene.id}/", image.file), layer.frames, step, x, y, w, h, alpha, scene.render == Render.PIXELS) }
        }

        /** The outline's width. */
        private val stroke = 2f * scope.density

        /** What runs to the surface's edges, its outline brought whole inside them. */
        private fun inside(left: Float, top: Float, right: Float, bottom: Float) =
            Rect(left + stroke / 2, top + stroke / 2, right - stroke / 2, bottom - stroke / 2)

        /** [placed] outlined on [around] when it is the piece chosen. */
        private fun outline(placed: Placed, around: Rect) {
            if (highlight?.first == placed.name) scope.drawRect(highlight.second, around.topLeft, around.size, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
        }

        fun piece(placed: Placed, t: Long) {
            val lot = loaded.lots[placed.lot] ?: return
            val spec = lot.pieces.firstOrNull { it.name == placed.piece } ?: return
            val sharp = lot.render == Render.PIXELS
            val zoom = number("${placed.id}.${BackgroundSettings.ZOOM}", spec.zoom).toFloat().coerceAtLeast(0.01f)
            val raw = cellPx / lot.cell * zoom
            val s = if (sharp) raw.roundToInt().coerceAtLeast(1).toFloat() else raw
            val prefix = "lot/${lot.id}/"
            val step = step(spec.frames, spec.fps, t)
            val W = scope.size.width
            val H = scope.size.height
            val images = spec.images.filter { spec.kind == PieceKind.FREE || spec.kind == PieceKind.AMBIANCE || it.at == placed.at }
            /** The image's drawn size, one step of its sheet. */
            fun sizeOf(file: String): Pair<Float, Float>? = this@GroundPainter.images["$prefix$file"]?.let { it.width / spec.frames * s to it.height * s }
            /** The middle of a piece [length] long at its place along [key]'s axis, on a surface [surfaceLength] long. */
            fun along(key: String, length: Float, surfaceLength: Float, default: Double): Float {
                val moving = values[key]
                fun pct(v: Setting?) = when (v) {
                    is Setting.Number -> v.value
                    is Setting.At -> v.shortcut.percent(length.toDouble(), surfaceLength.toDouble())
                    else -> default
                }
                val p = if (moving == null) default else pct(moving.from) + (pct(moving.to) - pct(moving.from)) * moving.progress
                return (p / 100.0 * surfaceLength).toFloat()
            }
            when (spec.kind) {
                PieceKind.CORNER, PieceKind.EDGE, PieceKind.FREE -> mixed(images, { it.shown }) { image, alpha ->
                    val (w, h) = sizeOf(image.shown.file) ?: return@mixed
                    val (left, top) = when (spec.kind) {
                        PieceKind.CORNER -> when (placed.at) {
                            Spot.TOP_RIGHT -> W - w to 0f
                            Spot.BOTTOM_LEFT -> 0f to H - h
                            Spot.BOTTOM_RIGHT -> W - w to H - h
                            else -> 0f to 0f
                        }
                        PieceKind.EDGE -> when (placed.at) {
                            Spot.BOTTOM -> along("${placed.id}.x", w, W, spec.x) - w / 2 to H - h
                            Spot.LEFT -> 0f to along("${placed.id}.y", h, H, spec.y) - h / 2
                            Spot.RIGHT -> W - w to along("${placed.id}.y", h, H, spec.y) - h / 2
                            else -> along("${placed.id}.x", w, W, spec.x) - w / 2 to 0f
                        }
                        else -> along("${placed.id}.x", w, W, spec.x) - w / 2 to along("${placed.id}.y", h, H, spec.y) - h / 2
                    }
                    put(files(prefix, image.shown.file), spec.frames, step, left, top, w, h, alpha, sharp)
                    outline(placed, Rect(left, top, left + w, top + h))
                }
                PieceKind.AMBIANCE -> mixed(images, { it.shown }) { image, alpha ->
                    val (w, h) = sizeOf(image.shown.file) ?: return@mixed
                    var y = 0f
                    while (y < H) { var x = 0f; while (x < W) { put(files(prefix, image.shown.file), spec.frames, step, x, y, w, h, alpha, sharp); x += w }; y += h }
                }.also { outline(placed, inside(0f, 0f, W, H)) }
                PieceKind.FRIEZE -> {
                    val across = placed.at?.across ?: true
                    val total = if (across) W else H
                    fun at(offset: Float, w: Float, h: Float): Pair<Float, Float> = when (placed.at) {
                        Spot.BOTTOM -> offset to H - h
                        Spot.LEFT -> 0f to offset
                        Spot.RIGHT -> W - w to offset
                        else -> offset to 0f
                    }
                    images.groupBy { it.part }.let { byPart ->
                        val start = byPart[FriezePart.START].orEmpty()
                        val end = byPart[FriezePart.END].orEmpty()
                        val startLength = start.firstOrNull()?.let { sizeOf(it.shown.file) }?.let { if (across) it.first else it.second } ?: 0f
                        val endLength = end.firstOrNull()?.let { sizeOf(it.shown.file) }?.let { if (across) it.first else it.second } ?: 0f
                        mixed(byPart[FriezePart.MIDDLE].orEmpty(), { it.shown }) { image, alpha ->
                            val (w, h) = sizeOf(image.shown.file) ?: return@mixed
                            val length = if (across) w else h
                            if (length <= 0f) return@mixed
                            // The middle repeated from the start's end; the last one goes past, cut by the edge
                            var offset = startLength
                            while (offset < total - endLength) {
                                val (left, top) = at(offset, w, h)
                                put(files(prefix, image.shown.file), spec.frames, step, left, top, w, h, alpha, sharp)
                                offset += length
                            }
                        }
                        mixed(start, { it.shown }) { image, alpha -> sizeOf(image.shown.file)?.let { (w, h) -> at(0f, w, h).let { (l, t0) -> put(files(prefix, image.shown.file), spec.frames, step, l, t0, w, h, alpha, sharp) } } }
                        mixed(end, { it.shown }) { image, alpha -> sizeOf(image.shown.file)?.let { (w, h) -> at(total - (if (across) w else h), w, h).let { (l, t0) -> put(files(prefix, image.shown.file), spec.frames, step, l, t0, w, h, alpha, sharp) } } }
                    }
                    // Its whole edge, as deep as its deepest image
                    images.mapNotNull { sizeOf(it.shown.file) }.maxOfOrNull { (w, h) -> if (across) h else w }?.let { deep ->
                        outline(placed, when (placed.at) {
                            Spot.BOTTOM -> inside(0f, H - deep, W, H)
                            Spot.LEFT -> inside(0f, 0f, deep, H)
                            Spot.RIGHT -> inside(W - deep, 0f, W, H)
                            else -> inside(0f, 0f, W, deep)
                        })
                    }
                }
            }
        }
    }
}

package app.treelune.core.drawing.diagram

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The part of a diagram shown over the whole screen: how much closer than the whole of it, and the
 * point standing in the middle, as shares of its width and its height, so that it still means
 * the same once the screen has turned.
 */
data class DiagramWindow(val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f) {
    /** Whether the whole diagram is shown. */
    val whole: Boolean get() = zoom <= 1f
}

/**
 * A diagram of [width] by [height] placed in a room as [window] says: whole and centered at first,
 * never above its full size then; enlarged, no edge of it leaves the room's while it is larger than
 * the room. For a theme drawing in whole pixels ([unit] screen pixels to one of its own), it is
 * shown at a whole number of screen pixels to each.
 */
class DiagramPlacing(private val width: Float, private val height: Float, private val roomWidth: Float, private val roomHeight: Float, private val unit: Float, private val window: DiagramWindow) {

    /** The scale the whole of it holds at. */
    private val fitted = min(1f, min(roomWidth / width, roomHeight / height))

    /** The scale it is shown at. */
    val scale: Float = stepped(fitted * window.zoom)

    /** Where its left and its top stand in the room. */
    val left: Float = edge(width * scale, roomWidth, window.x)
    val top: Float = edge(height * scale, roomHeight, window.y)

    private fun stepped(wanted: Float): Float = if (unit > 1f) max(1f, floor(wanted * unit)) / unit else wanted

    private fun edge(size: Float, room: Float, middle: Float): Float =
        if (size <= room) (room - size) / 2 else (room / 2 - middle * size).coerceIn(room - size, 0f)

    /** The diagram's own point under the point ([x], [y]) of the room. */
    fun pointAt(x: Float, y: Float): Pair<Float, Float> = (x - left) / scale to (y - top) / scale

    /** The window [by] times closer, what stands under ([x], [y]) staying there. */
    fun zoomed(by: Float, x: Float, y: Float): DiagramWindow {
        val (px, py) = pointAt(x, y)
        return holding(window.zoom * by, px, py, x, y)
    }

    /** The window moved with the fingers by ([dx], [dy]) in the room. */
    fun moved(dx: Float, dy: Float): DiagramWindow {
        val (px, py) = pointAt(0f, 0f)
        return holding(window.zoom, px, py, dx, dy)
    }

    /** The window at [zoom] that brings the diagram's point ([px], [py]) under ([x], [y]), as far as its edges allow. */
    fun holding(zoom: Float, px: Float, py: Float, x: Float, y: Float): DiagramWindow {
        val kept = zoom.coerceIn(1f, max(1f, LARGEST / fitted))
        val shown = stepped(fitted * kept)
        fun middle(size: Float, room: Float, point: Float, at: Float): Float =
            if (size * shown <= room) 0.5f else (room / 2 - (at - point * shown).coerceIn(room - size * shown, 0f)) / (size * shown)
        return DiagramWindow(kept, middle(width, roomWidth, px, x), middle(height, roomHeight, py, y))
    }

    /** The zoom that shows this diagram at [scale]: what keeps the size of its boxes when it was laid out anew. */
    fun zoomFor(scale: Float): Float = scale / fitted

    private companion object {
        /** The largest a diagram is shown at, against its full size. */
        const val LARGEST = 3f
    }
}

package app.treelune.core.icons

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A picture as its pixels, [argb] row by row, not premultiplied, and what an icon in its own
 * colours needs computed on them (IconPicture): its tinted part laid, its size changed, its
 * drawing in pixels found, its silhouette. Holds no Android type, so it is tested as it runs.
 */
class Pixels(val width: Int, val height: Int, val argb: IntArray) {

    init { require(argb.size == width * height) { "${argb.size} pixels for $width x $height" } }

    /** The longest side. */
    val side: Int get() = max(width, height)

    operator fun get(x: Int, y: Int): Int = argb[y * width + x]

    /** Each pixel become what [change] makes of it. */
    inline fun map(change: (Int) -> Int): Pixels = Pixels(width, height, IntArray(argb.size) { change(argb[it]) })

    /** Whether nothing of it shows. */
    val empty: Boolean get() = argb.all { it ushr 24 == 0 }

    /** Centred in a square of [room] pixels, its own longest side by default, transparent around. */
    fun squared(room: Int = side): Pixels {
        if (width == room && height == room) return this
        val out = IntArray(room * room)
        val left = (room - width) / 2
        val top = (room - height) / 2
        for (y in 0 until height) System.arraycopy(argb, y * width, out, (top + y) * room + left, width)
        return Pixels(room, room, out)
    }

    /** Whether it is made of squares of [n] pixels, each of one colour: a drawing in pixels enlarged. */
    fun madeOf(n: Int): Boolean {
        if (width % n != 0 || height % n != 0) return false
        for (y in 0 until height) for (x in 0 until width) if (argb[y * width + x] != argb[y / n * n * width + x / n * n]) return false
        return true
    }

    /** One pixel kept of each square of [n] ([madeOf]). */
    fun oneOf(n: Int): Pixels = if (n == 1) this else Pixels(width / n, height / n, IntArray(width / n * (height / n)) { i -> this[i % (width / n) * n, i / (width / n) * n] })

    /** Each pixel a square of [n]. */
    fun enlarged(n: Int): Pixels = if (n == 1) this else Pixels(width * n, height * n, IntArray(width * n * height * n) { i -> this[i % (width * n) / n, i / (width * n) / n] })

    /**
     * Whether it is drawn pixel by pixel at its own size: small, its edges cut without half tones,
     * in few colours. An enlarged drawing is told by its squares ([madeOf]) instead.
     */
    val drawnInPixels: Boolean
        get() = side <= DRAWN_SIDE && argb.all { val a = it ushr 24; a == 0 || a == 255 } &&
            argb.asSequence().filter { it ushr 24 != 0 }.distinct().take(DRAWN_COLOURS + 1).count() <= DRAWN_COLOURS

    /** Smoothly brought to a longest side of [to], its proportions kept, larger or smaller. */
    fun resized(to: Int): Pixels {
        if (to == side) return this
        val w = (width.toFloat() * to / side).roundToInt().coerceAtLeast(1)
        val h = (height.toFloat() * to / side).roundToInt().coerceAtLeast(1)
        // Premultiplied while it is mixed: a transparent pixel gives none of its colour
        var from = FloatArray(argb.size * 4)
        argb.forEachIndexed { i, c ->
            val a = (c ushr 24) / 255f
            from[i * 4] = a
            for (k in 0..2) from[i * 4 + 1 + k] = (c shr (16 - 8 * k) and 255) * a
        }
        val across = weights(width, w)
        val wide = FloatArray(w * height * 4)
        for (y in 0 until height) for (x in 0 until w) {
            val (first, shares) = across[x]
            for (i in shares.indices) for (k in 0..3) wide[(y * w + x) * 4 + k] += from[(y * width + first + i) * 4 + k] * shares[i]
        }
        from = wide
        val down = weights(height, h)
        return Pixels(w, h, IntArray(w * h) { at ->
            val (first, shares) = down[at / w]
            var a = 0f; var r = 0f; var g = 0f; var b = 0f
            for (i in shares.indices) {
                val p = ((first + i) * w + at % w) * 4
                a += from[p] * shares[i]; r += from[p + 1] * shares[i]; g += from[p + 2] * shares[i]; b += from[p + 3] * shares[i]
            }
            if (a <= 0f) 0 else argbOf((a * 255).roundToInt(), (r / a).roundToInt(), (g / a).roundToInt(), (b / a).roundToInt())
        })
    }

    /**
     * Brought to a grid of [n] pixels square, each the mean colour of what it covers, opaque when
     * at least [threshold] of it is covered, left empty otherwise: the drawing a pixel theme makes
     * of any picture. It is square already ([squared]).
     */
    fun toGrid(n: Int, threshold: Float): Pixels = Pixels(n, n, IntArray(n * n) { cell ->
        fun from(i: Int) = (i.toLong() * side / n).toInt()
        val x0 = from(cell % n); val x1 = max(x0 + 1, from(cell % n + 1))
        val y0 = from(cell / n); val y1 = max(y0 + 1, from(cell / n + 1))
        var a = 0L; var r = 0L; var g = 0L; var b = 0L
        for (y in y0 until y1) for (x in x0 until x1) {
            val c = this[x, y]; val w = c ushr 24
            a += w; r += (c shr 16 and 255) * w; g += (c shr 8 and 255) * w; b += (c and 255) * w
        }
        if (a == 0L || a < threshold * 255 * (x1 - x0) * (y1 - y0)) 0 else argbOf(255, (r / a).toInt(), (g / a).toInt(), (b / a).toInt())
    })

    /**
     * [part] laid over it in [colour], pixel on pixel: the part's grey is the shade, the middle one
     * the colour itself, lighter towards white, darker towards black (the standard hard light of the
     * grey on the colour), then its opacity how much it covers.
     */
    fun tinted(part: Pixels, colour: Int): Pixels {
        require(part.width == width && part.height == height) { "A part of ${part.width} x ${part.height} on $width x $height" }
        return Pixels(width, height, IntArray(argb.size) { i ->
            val grey = luminance(part.argb[i])
            fun shade(channel: Int): Float {
                val c = channel / 255f
                return 255f * if (grey < 0.5f) 2 * grey * c else 1 - 2 * (1 - grey) * (1 - c)
            }
            val over = (part.argb[i] ushr 24) / 255f
            val under = (argb[i] ushr 24) / 255f * (1 - over)
            val a = over + under
            if (a <= 0f) return@IntArray 0
            fun mixed(shift: Int) = ((shade(colour shr shift and 255) * over + (argb[i] shr shift and 255) * under) / a).roundToInt()
            argbOf((a * 255).roundToInt(), mixed(16), mixed(8), mixed(0))
        })
    }

    /** Its silhouette in white, what is light in it kept opaque and what is dark faded, so that some of the drawing still reads. */
    fun silhouette(): Pixels = map { c -> argbOf(((c ushr 24) * (DARKEST + (1 - DARKEST) * luminance(c))).roundToInt(), 255, 255, 255) }

    /** Its shape alone in white, its opacity kept. */
    fun shape(): Pixels = map { c -> (c and 0xFFFFFF.inv()) or 0xFFFFFF }

    /**
     * In black and white alone, each shade a pattern of dots, one to a pixel, and no half
     * transparency: what a theme without colours nor greys shows of a picture.
     */
    fun dotted(): Pixels = Pixels(width, height, IntArray(argb.size) { i ->
        val c = argb[i]
        if (c ushr 24 < 128) return@IntArray 0
        // A little contrast first, so that light and dark areas stay plain
        val light = (luminance(c) - 0.5f) * CONTRAST + 0.5f
        if (light > (DOTS[i / width % 4][i % width % 4] + 0.5f) / 16f) WHITE else BLACK
    })

    /**
     * In a square of [room] pixels: a drawing [inPixels] at the largest whole number of screen
     * pixels to each of its own that holds, centred; any other, or one larger than the room, smoothly
     * brought to it.
     */
    fun laid(inPixels: Boolean, room: Int): Pixels = when {
        inPixels && side <= room -> enlarged(room / side).squared(room)
        else -> resized(room).squared(room)
    }

    /**
     * What goes around its shape, white on transparent, [unit] pixels thick, corners included: an
     * image [unit] larger on every side, to be laid under it, centred, where it stands over
     * something its own edge may be lost in.
     */
    fun contour(unit: Int): Pixels {
        val w = width + 2 * unit
        val h = height + 2 * unit
        // Spread along the rows, then down the columns
        val across = BooleanArray(w * height)
        for (y in 0 until height) for (x in 0 until width) if (argb[y * width + x] ushr 24 >= 128) for (i in 0..2 * unit) across[y * w + x + i] = true
        val out = IntArray(w * h)
        for (y in 0 until height) for (x in 0 until w) if (across[y * w + x]) for (j in 0..2 * unit) out[(y + j) * w + x] = WHITE
        return Pixels(w, h, out)
    }

    companion object {
        /** The largest side a drawing in pixels has at its own size. */
        private const val DRAWN_SIDE = 128
        /** The colours a drawing in pixels has at most. */
        private const val DRAWN_COLOURS = 64
        /** How opaque black is in a silhouette. */
        private const val DARKEST = 0.25f
        private const val CONTRAST = 1.25f
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val BLACK = 0xFF000000.toInt()
        /** The order in which the dots of a square of 4 light up (Bayer's). */
        private val DOTS = arrayOf(intArrayOf(0, 8, 2, 10), intArrayOf(12, 4, 14, 6), intArrayOf(3, 11, 1, 9), intArrayOf(15, 7, 13, 5))

        fun argbOf(a: Int, r: Int, g: Int, b: Int): Int =
            (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

        /** How light a colour is, 0 to 1, its opacity left aside. */
        fun luminance(c: Int): Float = (0.299f * (c shr 16 and 255) + 0.587f * (c shr 8 and 255) + 0.114f * (c and 255)) / 255f

        /** For each of [to] pixels along a side of [from], the first it reads and the share of each, their sum 1. */
        private fun weights(from: Int, to: Int): List<Pair<Int, FloatArray>> {
            val scale = from.toFloat() / to
            val reach = max(1f, scale)
            return List(to) { i ->
                val center = (i + 0.5f) * scale
                val first = floor(center - reach).toInt().coerceAtLeast(0)
                val last = ceil(center + reach).toInt().coerceAtMost(from)
                val shares = FloatArray(last - first) { (1 - abs(first + it + 0.5f - center) / reach).coerceAtLeast(0f) }
                val sum = shares.sum()
                first to FloatArray(shares.size) { shares[it] / sum }
            }
        }
    }
}

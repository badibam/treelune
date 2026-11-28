package app.treelune.core.icons

import java.io.StringReader
import kotlin.math.max
import kotlin.math.min

/**
 * An icon's drawing, read from a monochrome SVG (docs/reference.md, « Icons »): its layers, each a
 * path in the SVG's own units, stroked, filled or both, in the one ink every icon has, and the
 * box it is drawn in, [side] square from ([left], [top]), the SVG's view box centred in it.
 * Whatever its grid (24 for Lucide), a theme lays it in its own icon's room: the box maps to it.
 *
 * Holds no Android type but the path parser's text, so it is read as it runs in a test.
 */
class IconShape(val layers: List<Layer>, val left: Float, val top: Float, val side: Float) {

    /**
     * One shape of the icon as a path ([pathData], SVG path syntax, its numbers separated), and how
     * it is painted: its [stroke] width in the SVG's units (null when not stroked), [filled], their
     * [opacity] (a duotone's second layer), the [evenOdd] rule of its fill, its caps and joins.
     */
    data class Layer(
        val pathData: String,
        val stroke: Float?,
        val filled: Boolean,
        val opacity: Float,
        val evenOdd: Boolean,
        val cap: Cap,
        val join: Join
    )

    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }

    /** Why an SVG is not read as an icon, in words: what it holds that the app does not draw. */
    class Refused(message: String) : IllegalArgumentException(message)

    companion object {

        /** The SVG elements that are shapes the app draws. */
        private val SHAPES = setOf("path", "circle", "ellipse", "rect", "line", "polyline", "polygon")

        /** What holds no drawing, skipped whole: titles, descriptions, metadata, an empty `defs`. */
        private val SKIPPED = setOf("title", "desc", "metadata", "defs", "style", "sodipodi:namedview")

        /** What an icon may not hold: an image, a text, a gradient, a mask… named in the refusal. */
        private val REFUSED = setOf("image", "text", "use", "linearGradient", "radialGradient", "pattern", "mask", "clipPath", "filter", "foreignObject", "symbol")

        /**
         * The drawing [svg] holds.
         *
         * @param text The shared string of a key, for the refusals
         * @throws Refused naming what is not read: a second colour, an image, a gradient, a
         *   transform, an element that is no shape, an unreadable view box or path
         */
        fun parse(svg: String, text: (String) -> String): IconShape {
            val root = try {
                val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = false
                    isExpandEntityReferences = false
                }
                // An imported file is read as data only: no doctype, no entity fetched
                try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (e: javax.xml.parsers.ParserConfigurationException) { }
                factory.newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(svg))).documentElement
            } catch (e: org.xml.sax.SAXException) {
                throw Refused(text("icon_refused_not_svg"))
            } catch (e: java.io.IOException) {
                throw Refused(text("icon_refused_not_svg"))
            }
            if (root.tagName != "svg") throw Refused(text("icon_refused_not_svg"))
            val box = viewBox(attributes(root), text)
            val layers = mutableListOf<Layer>()
            val inks = mutableSetOf<String>()
            walk(root, Style.ROOT, layers, inks, text)
            if (layers.isEmpty()) throw Refused(text("icon_refused_empty"))
            // The view box centred in a square, whatever its proportions
            val side = max(box[2], box[3])
            return IconShape(layers, box[0] - (side - box[2]) / 2f, box[1] - (side - box[3]) / 2f, side)
        }

        /** [element]'s shapes and its children's, in the paint each inherits from [inherited]. */
        private fun walk(element: org.w3c.dom.Element, inherited: Style, layers: MutableList<Layer>, inks: MutableSet<String>, text: (String) -> String) {
            val tag = element.tagName
            if (tag in REFUSED) throw Refused(text("icon_refused_element").format(tag))
            val attributes = attributes(element)
            if ("transform" in attributes) throw Refused(text("icon_refused_transform").format(tag))
            val style = inherited.with(attributes, text)
            when {
                tag == "svg" || tag == "g" || tag == "a" -> {
                    val children = element.childNodes
                    for (i in 0 until children.length) {
                        val child = children.item(i) as? org.w3c.dom.Element ?: continue
                        if (child.tagName in SKIPPED) continue
                        walk(child, style, layers, inks, text)
                    }
                }
                tag in SHAPES -> {
                    val stroked = style.stroke != null && style.strokeWidth > 0f
                    val filled = style.fill != null
                    if (!stroked && !filled) return
                    style.stroke?.takeIf { stroked }?.let { inks += it }
                    style.fill?.let { inks += it }
                    if (inks.size > 1) throw Refused(text("icon_refused_colours").format(inks.joinToString(", ")))
                    val data = pathOf(tag, attributes, text)
                    if (data.isBlank()) return
                    // The opacity of a part of a duotone, kept: a theme without half tones screens it
                    val opacity = style.opacity * (if (filled) style.fillOpacity else style.strokeOpacity)
                    layers += Layer(data, if (stroked) style.strokeWidth else null, filled, opacity.coerceIn(0f, 1f), style.evenOdd, style.cap, style.join)
                }
                else -> throw Refused(text("icon_refused_element").format(tag))
            }
        }

        private fun attributes(element: org.w3c.dom.Element): Map<String, String> {
            val out = HashMap<String, String>()
            val all = element.attributes
            for (i in 0 until all.length) all.item(i).let { out[it.nodeName] = it.nodeValue.trim() }
            // A style attribute's declarations count as attributes, which they win over
            out["style"]?.split(';')?.forEach { declaration ->
                val (key, value) = declaration.split(':', limit = 2).takeIf { it.size == 2 } ?: return@forEach
                out[key.trim()] = value.trim()
            }
            return out
        }

        /** [x, y, width, height] of the root's view box, or of its width and height without one. */
        private fun viewBox(attributes: Map<String, String>, text: (String) -> String): FloatArray {
            attributes["viewBox"]?.let { box ->
                val numbers = box.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }.map { it.toFloatOrNull() }
                if (numbers.size == 4 && numbers.all { it != null } && numbers[2]!! > 0f && numbers[3]!! > 0f) return numbers.map { it!! }.toFloatArray()
                throw Refused(text("icon_refused_view_box").format(box))
            }
            val width = attributes["width"]?.let { length(it) }
            val height = attributes["height"]?.let { length(it) }
            if (width != null && height != null && width > 0f && height > 0f) return floatArrayOf(0f, 0f, width, height)
            throw Refused(text("icon_refused_view_box").format("-"))
        }

        /** A length without its unit, `24px` as 24; null for a percentage, relative to nothing here. */
        private fun length(value: String): Float? = if (value.endsWith("%")) null else value.removeSuffix("px").trim().toFloatOrNull()

        /** One shape as a path, its numbers separated (normalized). */
        private fun pathOf(tag: String, a: Map<String, String>, text: (String) -> String): String {
            fun n(key: String, default: Float? = null): Float = a[key]?.let { length(it) } ?: default
                ?: throw Refused(text("icon_refused_shape").format(tag, key))
            return when (tag) {
                "path" -> normalized(a["d"] ?: throw Refused(text("icon_refused_shape").format(tag, "d")), text)
                "circle" -> ellipse(n("cx", 0f), n("cy", 0f), n("r"), n("r"))
                "ellipse" -> ellipse(n("cx", 0f), n("cy", 0f), n("rx"), n("ry"))
                "rect" -> rect(n("x", 0f), n("y", 0f), n("width"), n("height"), a["rx"]?.let { length(it) }, a["ry"]?.let { length(it) })
                "line" -> "M${num(n("x1", 0f))},${num(n("y1", 0f))} L${num(n("x2", 0f))},${num(n("y2", 0f))}"
                else -> points(a["points"] ?: throw Refused(text("icon_refused_shape").format(tag, "points")), tag == "polygon", tag, text)
            }
        }

        /** An ellipse as two half arcs, drawn the way the SVG shape is; nothing for a radius of zero. */
        private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): String {
            if (rx <= 0f || ry <= 0f) return ""
            return "M${num(cx - rx)},${num(cy)} A${num(rx)},${num(ry)} 0 1 0 ${num(cx + rx)},${num(cy)} A${num(rx)},${num(ry)} 0 1 0 ${num(cx - rx)},${num(cy)} Z"
        }

        /** A rectangle, its corners rounded when it has a radius (SVG's rule: one radius sets both). */
        private fun rect(x: Float, y: Float, w: Float, h: Float, rx0: Float?, ry0: Float?): String {
            if (w <= 0f || h <= 0f) return ""
            if (rx0 == null && ry0 == null) return "M${num(x)},${num(y)} h${num(w)} v${num(h)} h${num(-w)} Z"
            val rx = min(rx0 ?: ry0!!, w / 2f)
            val ry = min(ry0 ?: rx0!!, h / 2f)
            val arc = "A${num(rx)},${num(ry)} 0 0 1"
            return "M${num(x + rx)},${num(y)} H${num(x + w - rx)} $arc ${num(x + w)},${num(y + ry)} " +
                "V${num(y + h - ry)} $arc ${num(x + w - rx)},${num(y + h)} " +
                "H${num(x + rx)} $arc ${num(x)},${num(y + h - ry)} " +
                "V${num(y + ry)} $arc ${num(x + rx)},${num(y)} Z"
        }

        private fun points(points: String, closed: Boolean, tag: String, text: (String) -> String): String {
            val values = points.trim().split(Regex("[\\s,]+")).filter { it.isNotEmpty() }.map { it.toFloatOrNull() ?: throw Refused(text("icon_refused_shape").format(tag, "points")) }
            if (values.size < 4) return ""
            return "M" + values.chunked(2).filter { it.size == 2 }.joinToString(" L") { "${num(it[0])},${num(it[1])}" } + if (closed) " Z" else ""
        }

        /** A coordinate as the shortest text that keeps its value. */
        private fun num(value: Float): String {
            val rounded = Math.round(value * 10_000.0) / 10_000.0
            return if (rounded == Math.rint(rounded)) rounded.toLong().toString() else rounded.toString()
        }

        /** The numbers each path command takes, per repetition. */
        private val ARITY = mapOf('m' to 2, 'l' to 2, 'h' to 1, 'v' to 1, 'c' to 6, 's' to 4, 'q' to 4, 't' to 2, 'a' to 7, 'z' to 0)
        private val NUMBER = Regex("[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?")

        /**
         * The same path, each command and number written out and separated by spaces. An arc's two
         * flags are one character each and may touch the next number (« a2 2 0 0022 17 »), which
         * not every path parser reads.
         */
        fun normalized(d: String, text: (String) -> String): String {
            val out = StringBuilder()
            var i = 0
            var command: Char? = null
            fun refused(): Nothing = throw Refused(text("icon_refused_path").format(d.substring(i, min(d.length, i + 20))))
            while (i < d.length) {
                val c = d[i]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == ',') { i++; continue }
                if (c.lowercaseChar() in ARITY) {
                    command = c
                    out.append(c).append(' ')
                    i++
                    if (c.lowercaseChar() == 'z') command = null
                    continue
                }
                val current = command ?: refused()
                val arity = ARITY.getValue(current.lowercaseChar())
                for (index in 0 until arity) {
                    while (i < d.length && d[i] in " \t\n\r,") i++
                    if (current.lowercaseChar() == 'a' && (index == 3 || index == 4)) {
                        if (i >= d.length || d[i] !in "01") refused()
                        out.append(d[i]).append(' ')
                        i++
                        continue
                    }
                    val match = NUMBER.find(d, i)?.takeIf { it.range.first == i } ?: refused()
                    out.append(num(match.value.toFloat())).append(' ')
                    i = match.range.last + 1
                }
                // The pairs after a moveto's first are implicit linetos, of the same case
                if (current == 'm') command = 'l' else if (current == 'M') command = 'L'
            }
            return out.toString().trim()
        }
    }

    /** The paint an element inherits and changes (SVG's presentation attributes). */
    private data class Style(
        val fill: String?,
        val stroke: String?,
        val strokeWidth: Float,
        val opacity: Float,
        val fillOpacity: Float,
        val strokeOpacity: Float,
        val evenOdd: Boolean,
        val cap: Cap,
        val join: Join
    ) {
        /** This style with what [attributes] set. */
        fun with(attributes: Map<String, String>, text: (String) -> String): Style = Style(
            fill = if ("fill" in attributes) ink(attributes.getValue("fill"), text) else fill,
            stroke = if ("stroke" in attributes) ink(attributes.getValue("stroke"), text) else stroke,
            strokeWidth = attributes["stroke-width"]?.let { length(it) } ?: strokeWidth,
            // Opacity multiplies down the tree; the paint's own replaces
            opacity = opacity * (attributes["opacity"]?.toFloatOrNull() ?: 1f),
            fillOpacity = attributes["fill-opacity"]?.toFloatOrNull() ?: fillOpacity,
            strokeOpacity = attributes["stroke-opacity"]?.toFloatOrNull() ?: strokeOpacity,
            evenOdd = attributes["fill-rule"]?.let { it == "evenodd" } ?: evenOdd,
            cap = when (attributes["stroke-linecap"]) { "round" -> Cap.ROUND; "square" -> Cap.SQUARE; "butt" -> Cap.BUTT; else -> cap },
            join = when (attributes["stroke-linejoin"]) { "round" -> Join.ROUND; "bevel" -> Join.BEVEL; "miter", "miter-clip", "arcs" -> Join.MITER; else -> join }
        )

        companion object {
            /** SVG's defaults: filled in black, not stroked, a stroke one unit wide. */
            val ROOT = Style("ink", null, 1f, 1f, 1f, 1f, false, Cap.BUTT, Join.MITER)

            /**
             * The colour [value] names, as one ink: `currentColor` and black are the same ink, any
             * other colour is its own; none and transparent are no ink (null).
             *
             * @throws Refused on a colour from a gradient or a pattern
             */
            private fun ink(value: String, text: (String) -> String): String? {
                val v = value.lowercase()
                if (v.startsWith("url(")) throw Refused(text("icon_refused_paint").format(value))
                return when (v) {
                    "none", "transparent" -> null
                    "currentcolor", "black", "#000", "#000000", "#000f", "#000000ff", "inherit" -> "ink"
                    else -> v
                }
            }

            private fun length(value: String): Float? = value.removeSuffix("px").trim().toFloatOrNull()
        }
    }
}

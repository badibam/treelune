package app.treelune.core.drawing.diagram

import app.treelune.core.selection.Reference
import app.treelune.core.themes.TagColor

/** Which way the arrows run; never sideways, which a phone held upright could not show. */
enum class DiagramDirection(val key: String) {
    TOP_DOWN("TD"), BOTTOM_UP("BT");

    companion object {
        fun of(key: String): DiagramDirection? = entries.firstOrNull { it.key == key }
    }
}

/**
 * How a box is painted, as a Path brick's state paints it (docs/design/progression.md, « L'apparence
 * d'une brique »): [OUTLINE], its colour as a pale fill under its border, as a box always was;
 * [FULL], a strong fill, the text still in the theme's ink.
 */
enum class DiagramFill(val key: String) {
    OUTLINE("outline"), FULL("full");

    companion object {
        fun of(key: String): DiagramFill? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Whether a box holding others is folded when the drawing opens: [FOLDED], a touch opening it;
 * [OPEN], a touch folding it. The app never folds a box for the drawing to fit its room: too wide,
 * the drawing shrinks, then scrolls sideways (docs/design/path-folding.md).
 */
enum class DiagramFold(val key: String) {
    FOLDED("folded"), OPEN("open");

    companion object {
        fun of(key: String): DiagramFold? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The size of a box's icon, whatever the way the drawing runs and its level of detail: [SMALL]
 * before its text, as tall as a line; [MEDIUM] and [LARGE] above it, as tall as two and three
 * lines; with no text, the icon alone keeps the same order of sizes. A Path's kind and a schema
 * choose it (`icon_size`), medium by default.
 */
enum class DiagramIconSize(val key: String, val lines: Int) {
    SMALL("small", 1), MEDIUM("medium", 2), LARGE("large", 3);

    companion object {
        val DEFAULT = MEDIUM

        /** The setting that chooses it, a Path's kind's and a schema's. */
        const val SETTING = "icon_size"
        fun of(key: String?): DiagramIconSize? = entries.firstOrNull { it.key == key }
    }
}

/** A box's shape, by its name in Mermaid 11's `@{ shape: … }`. */
enum class DiagramShape(val key: String) {
    RECT("rect"), ROUNDED("rounded"), STADIUM("stadium"), CIRCLE("circle"), DIAMOND("diamond");

    companion object {
        fun of(key: String): DiagramShape? = entries.firstOrNull { it.key == key }
    }
}

/** An arrow's line. Dashed is not Mermaid's, which a schema writes in: a Path's link types alone draw it. */
enum class DiagramLine(val key: String) {
    NORMAL("normal"), DOTTED("dotted"), DASHED("dashed"), THICK("thick");

    companion object {
        fun of(key: String): DiagramLine? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A box. It says something by its own [label], or by the current name of the [thing] of the app
 * it designates; with both, its label is shown. Its [icon], a name of the vocabulary, stands
 * before its text; without one, a linked box shows its thing's icon.
 *
 * A box may stand inside another, its [parent]. One that holds others is drawn as a frame, its
 * text as its title; its [shape] then serves only when it is folded, drawn as a box again, as it
 * is at first when its [fold] says so, and the app folds it to make room only when its [fold] lets it. In [parts], what it holds is read as parts stacked one under the
 * other rather than as one graph (docs/design/progression.md, « La linéarisation »). Its [fill]
 * and whether it is [faded] say how it is painted, set by hand (not this season, planned). A box
 * may carry a [state], the name of the state it is in, and a [readout], a short form, each on a
 * line under its text, and a [gauge] from 0 to 1, a bar at its bottom while it has text, its fill
 * rising from the bottom once it has none (a Path's stage, its kind's state name and readout). Its
 * icon is drawn at [iconSize] where its text is written in full.
 */
data class DiagramNode(
    val id: String,
    val label: String?,
    val shape: DiagramShape,
    val thing: Reference?,
    val color: TagColor?,
    val icon: String? = null,
    val parent: String? = null,
    val fold: DiagramFold = DiagramFold.OPEN,
    val parts: Boolean = false,
    val fill: DiagramFill = DiagramFill.OUTLINE,
    val faded: Boolean = false,
    val readout: String? = null,
    val gauge: Float? = null,
    val state: String? = null,
    val iconSize: DiagramIconSize = DiagramIconSize.DEFAULT
)

/** An arrow between two boxes; without [head], a plain line; in [color], a name of the palette, or the theme's ink without one. */
data class DiagramEdge(val from: String, val to: String, val label: String?, val line: DiagramLine, val head: Boolean, val color: TagColor? = null)

/**
 * A diagram (docs/design/schema.md): boxes, some inside others, and arrows between any two of
 * them; its top level in [parts], as a box's content can be. The drawing the Schema tool shows
 * (its config read by SchemaConfig) and a Path's run (docs/design/progression.md).
 */
data class DiagramSpec(
    val direction: DiagramDirection,
    val nodes: List<DiagramNode>,
    val edges: List<DiagramEdge>,
    val parts: Boolean = false
) {
    /** The same diagram read as one graph at every level, nothing in parts: no stack, no lettered reference. */
    fun inGraph(): DiagramSpec = copy(parts = false, nodes = nodes.map { if (it.parts) it.copy(parts = false) else it })

    /** The boxes that hold others and are folded at first, before any touch (DiagramFold.FOLDED). */
    val foldedAtFirst: Set<String> by lazy { nodes.filter { it.fold == DiagramFold.FOLDED && it.id in holders }.map { it.id }.toSet() }

    /** The boxes that hold others, drawn as frames unless folded. */
    val holders: Set<String> by lazy { nodes.mapNotNull { it.parent }.toSet() }

    /** The boxes holding [id], the nearest first. */
    fun ancestors(id: String): Sequence<String> {
        val parentOf = parents
        return generateSequence(parentOf[id]) { parentOf[it] }
    }

    private val parents: Map<String, String> by lazy { nodes.mapNotNull { node -> node.parent?.let { node.id to it } }.toMap() }
}

package app.treelune.core.look

import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Part
import app.treelune.core.look.TileParts.Words
import app.treelune.core.look.TileShow.Item
import app.treelune.core.tools.TileSummary

/**
 * The rule that lays what a thing's tile shows (TileShow) on its cells (docs/TOOLS.md « Tiles »),
 * pure.
 *
 * What each takes: the icon, a cell; the name, the value, or the one over the other, a cell; each
 * button, a cell; the summary, a cell at least; the body, two cells wide at least and a row.
 *
 * - On a row, from left to right: the icon, its text, the summary or the body, the buttons. The
 *   cells left go to the summary or the body, to the text without one; icons and buttons without
 *   any stand centred.
 * - Where a row is left under, the summary goes down to it with the buttons rather than shrink the
 *   name; where nothing else holds, the name (the value without one) stands small under the icon.
 * - The body takes the whole width under the rest.
 * - Under ([TileShow.Arrange.UNDER]): small under the icon on one row; on two or more, the icon and
 *   its text, or its first button without a text, in a column at the left, the rest on its right.
 * - Two cells wide without a body, the buttons stand beside a text only where no row is left for them.
 * - One cell wide, everything is stacked, a cell each.
 *
 * What does not hold is left out in a fixed order ([order]) and named.
 */
object TileLay {

    /** The parts drawn, each on whole cells, and what was ticked and does not hold: items by their key, buttons by their gesture. */
    data class Laid(val parts: List<Part>, val left: List<String>)

    /** What is ticked, as it is tried on the cells. */
    private data class Want(val items: Set<Item>, val buttons: List<String>) {
        val icon get() = Item.ICON in items
        val summary get() = Item.SUMMARY in items
        val body get() = Item.BODY in items
        /** What is written beside or under the icon. */
        val words: Words get() = when {
            Item.NAME in items && Item.VALUE in items -> Words.BOTH
            Item.NAME in items -> Words.NAME
            Item.VALUE in items -> Words.VALUE
            else -> Words.NONE
        }
    }

    /** Something ticked: an item, or a button by its gesture. */
    private data class Ticked(val item: Item?, val gesture: String?) {
        val key: String get() = item?.key ?: gesture!!
    }

    /** [show]'s, from what a tile keeps first to what it gives up first: a type whose body says more than its summary ([TileSummary.BODY_FIRST]) keeps its body before it. */
    private fun order(show: TileShow.Show, offer: TileOffer): List<Ticked> {
        val content = if (offer.summary == TileSummary.BODY_FIRST) listOf(Item.BODY, Item.SUMMARY) else listOf(Item.SUMMARY, Item.BODY)
        val held = TileShow.offered(offer)
        val buttons = if (offer.button == null) emptyList() else show.buttons.map { Ticked(null, it) }
        fun items(vararg items: Item) = items.filter { it in show.items && it in held }.map { Ticked(it, null) }
        return items(Item.ICON, Item.NAME) + buttons.take(1) + items(*content.toTypedArray()) + items(Item.VALUE) + buttons.drop(1)
    }

    /**
     * [show] laid on a tile [width] cells wide and [height] rows high (null: as tall as its
     * content) for a thing offering [offer]; [piece], in a zone's tile, where a body takes a block
     * one cell wide too. A tile where nothing ticked holds shows its icon: it is never empty.
     */
    fun lay(show: TileShow.Show, width: Int, height: Int?, offer: TileOffer, piece: Boolean): Laid {
        var kept = Want(emptySet(), emptyList())
        var parts: List<Part> = emptyList()
        val left = mutableListOf<String>()
        for (ticked in order(show, offer)) {
            val more = if (ticked.item != null) kept.copy(items = kept.items + ticked.item)
                // In the order they are given, which is the order they are tried in
                else kept.copy(buttons = kept.buttons + ticked.gesture!!)
            val laid = arrange(more, width, height, show.arrange == TileShow.Arrange.UNDER, piece)
            if (laid == null) left += ticked.key else { kept = more; parts = laid }
        }
        if (parts.isEmpty()) parts = listOf(Part(Kind.ICON, 0, 0, width, height ?: 1))
        return Laid(parts.map { if (it.words == Words.VALUE || it.words == Words.BOTH) it.copy(value = show.value) else it }, left)
    }

    /** One thing on a row: what it draws and the cells it needs. */
    private data class Cell(val kind: Kind, val min: Int = 1, val words: Words = Words.NONE, val gesture: String? = null)

    /** The parts of [want] on the cells; null when they do not hold. */
    private fun arrange(want: Want, width: Int, height: Int?, under: Boolean, piece: Boolean): List<Part>? {
        val rows = plans(want, width, height, under)
        if (width == 1) {
            if (want.body && !piece) return null
            return rows.firstNotNullOfOrNull { small ->
                stack((head(want, small) + summary(want) + buttons(want.buttons)).map { listOf(it) } + body(want, 1), 0, 0, 1, height)
            }?.let { joined(it) }
        }
        if (height == 1) {
            if (want.summary && want.body) return null
            return rows.firstNotNullOfOrNull { small -> stack(listOf(head(want, small) + summary(want) + body(want, 2).flatten() + buttons(want.buttons)), 0, 0, width, 1) }
        }
        if (under && want.icon) column(want, width, height)?.let { return it }
        return rows.firstNotNullOfOrNull { small -> lines(want, small, width, height, strict = true) }
            ?: rows.firstNotNullOfOrNull { small -> lines(want, small, width, height, strict = false) }
    }

    /** Whether the text stands small under the icon, in the order to try: never where there is no icon or no text, first where it is asked under it on a row. */
    private fun plans(want: Want, width: Int, height: Int?, under: Boolean): List<Boolean> = when {
        !want.icon || want.words == Words.NONE -> listOf(false)
        under && width > 1 -> listOf(true, false)
        else -> listOf(false, true)
    }

    /** The icon and its text, a cell each; [small], the name (the value without one) under the icon, the value then keeping its own cell beside a name. */
    private fun head(want: Want, small: Boolean): List<Cell> = buildList {
        val beneath = when { !small -> Words.NONE; want.words == Words.BOTH -> Words.NAME; else -> want.words }
        val beside = when { !small -> want.words; want.words == Words.BOTH -> Words.VALUE; else -> Words.NONE }
        if (want.icon) add(Cell(Kind.ICON, words = beneath))
        if (beside != Words.NONE) add(Cell(Kind.NAME, words = beside))
    }

    private fun summary(want: Want, min: Int = 1) = if (want.summary) listOf(Cell(Kind.SUMMARY, min)) else emptyList()
    private fun body(want: Want, min: Int) = if (want.body) listOf(listOf(Cell(Kind.BODY, min))) else emptyList()
    private fun buttons(gestures: List<String>) = gestures.map { Cell(Kind.BUTTON, gesture = it) }

    /**
     * [want] on rows across the whole width, from the fewest to the most, its body on the last:
     * all on one; the summary and the buttons under the head; the summary alone under it, or with
     * the buttons after the first; the summary, then the buttons. [strict], a summary beside a head only where two cells are left
     * for it, or on the whole width of four. Two cells wide without a body, a row of their own
     * comes first for the text, the summary and the buttons: a text beside a button is cut.
     */
    private fun lines(want: Want, small: Boolean, width: Int, height: Int?, strict: Boolean): List<Part>? {
        val head = head(want, small)
        val buttons = buttons(want.buttons)
        val beside = summary(want, if (strict && head.isNotEmpty() && width < TileSize.FULL) 2 else 1)
        val alone = summary(want)
        val written = want.summary || head.any { it.kind == Kind.NAME }
        val apart = if (rowsForButtons(want, width, height) && written) listOf(listOf(head, alone, buttons)) else emptyList()
        return (apart + listOf(
            listOf(head + beside + buttons),
            listOf(head, alone + buttons),
            listOf(head + buttons, alone),
            listOf(head + buttons.take(1), alone + buttons.drop(1)),
            listOf(head, alone, buttons)
        )).firstNotNullOfOrNull { stack(it + body(want, 2), 0, 0, width, height) }
    }

    /** Whether the buttons are tried on a row of their own first: two cells wide, of a height given, no body to keep the rows for. */
    private fun rowsForButtons(want: Want, width: Int, height: Int?) = width == 2 && height != null && !want.body && want.buttons.isNotEmpty()

    /**
     * [want] with its icon and its text in a column, two rows high, or its icon and its first
     * button without a text; the rest on its right, where the body needs two columns, under it
     * otherwise. Null when it does not hold, or when there is nothing to put under the icon.
     */
    private fun column(want: Want, width: Int, height: Int?): List<Part>? {
        val written = want.words != Words.NONE
        val rest = if (written) want.buttons else want.buttons.drop(1)
        if (!written && want.buttons.isEmpty()) return null
        /** The column, [w] cells wide and [h] rows high. */
        fun left(w: Int, h: Int): List<Part> =
            if (written) listOf(Part(Kind.HEADER, 0, 0, w, h, words = want.words, stacked = true))
            else listOf(Part(Kind.ICON, 0, 0, w, h - h / 2), Part(Kind.BUTTON, 0, h - h / 2, w, h / 2, gesture = want.buttons.first()))
        val summary = summary(want)
        val buttons = buttons(rest)
        if (summary.isEmpty() && buttons.isEmpty() && !want.body) return left(width, height ?: 2)
        val right = width - 1
        if (right >= 2) {
            return listOf(listOf(summary + buttons), listOf(summary, buttons))
                .firstNotNullOfOrNull { stack(it + body(want, 2), 1, 0, right, height) }
                ?.let { left(1, if (want.body || height == null) 2 else height) + it }
        }
        // Two cells wide: what is left goes under the column across the width, or on its right, a cell each, the body under both
        val apart = written && rowsForButtons(want, width, height)
        fun below(): List<Part>? = (if (apart) listOf(listOf(summary, buttons), listOf(summary + buttons)) else listOf(listOf(summary + buttons)))
            .firstNotNullOfOrNull { stack(it + body(want, 2), 0, 2, width, height?.minus(2)) }?.let { left(width, 2) + it }
        fun beside(): List<Part>? {
            if (summary.isEmpty() && buttons.isEmpty()) return null
            val tall = if (want.body || height == null) 2 else height
            val cells = stack((summary + buttons).map { listOf(it) }, 1, 0, 1, tall) ?: return null
            val under = if (want.body) stack(body(want, 2), 0, 2, width, height?.minus(2)) ?: return null else emptyList()
            return left(1, tall) + cells + under
        }
        return if (want.summary || apart) below() ?: beside() else beside() ?: below()
    }

    /**
     * [rows] one under the other from ([x], [y]) on [width] cells and [height] rows (null: a row
     * each, the body as tall as its content). The rows left go to the body, to the summary without
     * one, else to each in turn. Null when they do not hold.
     */
    private fun stack(rows: List<List<Cell>>, x: Int, y: Int, width: Int, height: Int?): List<Part>? {
        val held = rows.filter { it.isNotEmpty() }
        if (height != null && held.size > height || held.any { row -> row.sumOf { it.min } > width }) return null
        val heights = IntArray(held.size) { 1 }
        if (height != null && held.isNotEmpty()) {
            val grows = held.indexOfFirst { row -> row.any { it.kind == Kind.BODY } }.takeIf { it >= 0 } ?: held.indexOfFirst { row -> row.any { it.kind == Kind.SUMMARY } }
            repeat(height - held.size) { i -> heights[if (grows >= 0) grows else i % held.size]++ }
        }
        var top = y
        return held.flatMapIndexed { i, row -> row(row, x, top, width, heights[i], follows = height == null).also { top += heights[i] } }
    }

    /** One row of [cells], which hold on [width]: the cells left shared, an icon and the text beside it one header. */
    private fun row(cells: List<Cell>, x: Int, y: Int, width: Int, height: Int, follows: Boolean): List<Part> {
        val widths = IntArray(cells.size) { cells[it].min }
        var free = width - widths.sum()
        val content = cells.indexOfFirst { it.kind == Kind.SUMMARY || it.kind == Kind.BODY }
        val text = cells.indexOfFirst { it.kind == Kind.NAME }
        // A name without an icon keeps two cells beside a content where there is room
        if (content >= 0 && text >= 0 && cells.none { it.kind == Kind.ICON } && free > 0) { widths[text]++; free-- }
        val grows = when { cells.size == 1 -> 0; content >= 0 -> content; else -> text }
        var column = x
        if (grows >= 0) widths[grows] += free else column += free / 2
        val parts = mutableListOf<Part>()
        cells.forEachIndexed { i, cell ->
            val part = Part(cell.kind, column, y, widths[i], height, grows = follows && cell.kind == Kind.BODY, words = cell.words, gesture = cell.gesture)
            column += widths[i]
            val icon = parts.lastOrNull()
            if (cell.kind == Kind.NAME && icon?.kind == Kind.ICON && icon.words == Words.NONE) parts[parts.size - 1] = icon.copy(kind = Kind.HEADER, width = icon.width + part.width, words = cell.words)
            else parts += part
        }
        return parts
    }

    /** One cell wide, an icon and the text under it one header, stacked. */
    private fun joined(parts: List<Part>): List<Part> {
        val icon = parts.getOrNull(0)
        val text = parts.getOrNull(1)
        if (icon?.kind != Kind.ICON || icon.words != Words.NONE || text?.kind != Kind.NAME) return parts
        return listOf(Part(Kind.HEADER, 0, icon.y, 1, icon.height + text.height, words = text.words, stacked = true)) + parts.drop(2)
    }
}

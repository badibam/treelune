package app.treelune.tools.study.ui

import app.treelune.core.strings.StringsContext
import app.treelune.tools.study.StudyDeck

/**
 * What study.counts answers, read for the tile and the page: the cards of the tiles chosen, the
 * series of tiles with what each would give, the shortcuts.
 *
 * @property manual Whether the tool's rhythm is manual: every card chosen is then offered, and what is shown is how many were passed
 * @property cards Every card of the tiles chosen, whatever the day says; [total] those of the whole tool
 * @property passed How many of [cards] were passed at their last answer
 */
data class StudyCounts(
    val due: Int, val new: Int, val cards: Int, val total: Int, val reported: Int,
    val series: List<Series>, val shortcuts: List<Shortcut>, val manual: Boolean, val passed: Int
) {
    /** A series of tiles: a field's values, or the directions ([path] null). */
    data class Series(val path: String?, val label: String?, val tiles: List<Tile>)

    /** One tile; [with] how many cards the session would have once it is touched, [cards] and [passed] those then chosen. */
    data class Tile(val value: String, val label: String, val chosen: Boolean, val with: Int, val cards: Int, val passed: Int)

    data class Shortcut(val name: String, val due: Int, val new: Int, val cards: Int, val passed: Int)

    val offered: Int get() = if (manual) cards else due + new

    /** What the tool has: what is left for today, or, in the manual rhythm, « 7 passed out of 40 ». */
    internal fun text(s: StringsContext): String = if (manual) s.tool(if (passed < 2) "count_passed_singular" else "count_passed_plural").format(passed, cards) else countsText(due, new, s)

    /** What a shortcut has, in short: « 14 to review · 6 new », or « 7 / 10 » in the manual rhythm. */
    internal fun textOf(shortcut: Shortcut, s: StringsContext): String =
        if (manual) s.tool("count_passed_short").format(shortcut.passed, shortcut.cards) else countsText(shortcut.due, shortcut.new, s)

    /** What a tile alone would give, or, in the manual rhythm, how many of its cards were passed. */
    internal fun textOf(tile: Tile, s: StringsContext): String = if (manual) s.tool("count_passed_short").format(tile.passed, tile.cards) else tile.with.toString()

    companion object {
        /** @throws IllegalStateException on an answer not of study.counts */
        fun of(data: Map<String, Any?>?): StudyCounts {
            fun int(map: Map<*, *>, key: String) = (map[key] as? Number)?.toInt() ?: error("not the counts of a Study tool: $key")
            fun maps(value: Any?) = (value as? List<*>).orEmpty().map { it as Map<*, *> }
            val all = data ?: error("no counts")
            fun tile(map: Map<*, *>, value: String, label: String) = Tile(map[value] as String, map[label] as String, map["chosen"] == true, int(map, "with"), int(map, "cards"), int(map, "passed"))
            val fields = maps(all["series"]).map { s ->
                Series(s["field"] as String, s["label"] as String, maps(s["values"]).map { tile(it, "value", "label") })
            }
            // A single direction leaves nothing to choose
            val directions = maps(all["directions"]).takeIf { it.size > 1 }?.let { list ->
                listOf(Series(null, null, list.map { tile(it, "direction", "name") }))
            }.orEmpty()
            return StudyCounts(int(all, "due"), int(all, "new"), int(all, "cards"), int(all, "total"), int(all, "reported"),
                directions + fields.filter { it.tiles.isNotEmpty() }, maps(all["shortcuts"]).map { Shortcut(it["name"] as String, int(it, "due"), int(it, "new"), int(it, "cards"), int(it, "passed")) },
                manual = all[StudyDeck.RHYTHM] == StudyDeck.MANUAL, passed = int(all, "passed"))
        }
    }
}

/** The choice with [tile] of [series] touched. */
internal fun StudyDeck.Scope.touched(series: StudyCounts.Series, tile: StudyCounts.Tile): StudyDeck.Scope =
    if (series.path == null) toggledDirection(tile.value) else toggled(series.path, tile.value)

/** « 14 to review · 6 new », what is left alone when the other is none, « Nothing for today » when both are. */
private fun countsText(due: Int, new: Int, s: StringsContext): String = listOfNotNull(
    s.tool("count_due").format(due).takeIf { due > 0 },
    s.tool(if (new == 1) "count_new_singular" else "count_new_plural").format(new).takeIf { new > 0 }
).joinToString(" · ").ifEmpty { s.tool("count_nothing") }

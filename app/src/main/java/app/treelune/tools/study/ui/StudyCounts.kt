package app.treelune.tools.study.ui

import app.treelune.core.strings.StringsContext
import app.treelune.tools.study.StudyDeck

/**
 * What study.counts answers, read for the tile and the page: the cards of the tiles chosen, the
 * series of tiles with what each would give, the shortcuts.
 *
 * @property cards Every card of the tiles chosen, whatever the day says; [total] those of the whole tool
 */
data class StudyCounts(
    val due: Int, val new: Int, val cards: Int, val total: Int, val reported: Int,
    val series: List<Series>, val shortcuts: List<Shortcut>
) {
    /** A series of tiles: a field's values, or the directions ([path] null). */
    data class Series(val path: String?, val label: String?, val tiles: List<Tile>)

    /** One tile; [with] how many cards the session would have once it is touched. */
    data class Tile(val value: String, val label: String, val chosen: Boolean, val with: Int)

    data class Shortcut(val name: String, val due: Int, val new: Int)

    val offered: Int get() = due + new

    companion object {
        /** @throws IllegalStateException on an answer not of study.counts */
        fun of(data: Map<String, Any?>?): StudyCounts {
            fun int(map: Map<*, *>, key: String) = (map[key] as? Number)?.toInt() ?: error("not the counts of a Study tool: $key")
            fun maps(value: Any?) = (value as? List<*>).orEmpty().map { it as Map<*, *> }
            val all = data ?: error("no counts")
            val fields = maps(all["series"]).map { s ->
                Series(s["field"] as String, s["label"] as String, maps(s["values"]).map { Tile(it["value"] as String, it["label"] as String, it["chosen"] == true, int(it, "with")) })
            }
            // A single direction leaves nothing to choose
            val directions = maps(all["directions"]).takeIf { it.size > 1 }?.let { list ->
                listOf(Series(null, null, list.map { Tile(it["direction"] as String, it["name"] as String, it["chosen"] == true, int(it, "with")) }))
            }.orEmpty()
            return StudyCounts(int(all, "due"), int(all, "new"), int(all, "cards"), int(all, "total"), int(all, "reported"),
                directions + fields.filter { it.tiles.isNotEmpty() }, maps(all["shortcuts"]).map { Shortcut(it["name"] as String, int(it, "due"), int(it, "new")) })
        }
    }
}

/** The choice with [tile] of [series] touched. */
internal fun StudyDeck.Scope.touched(series: StudyCounts.Series, tile: StudyCounts.Tile): StudyDeck.Scope =
    if (series.path == null) toggledDirection(tile.value) else toggled(series.path, tile.value)

/** « 14 to review · 6 new », what is left alone when the other is none, « Nothing for today » when both are. */
internal fun countsText(due: Int, new: Int, s: StringsContext): String = listOfNotNull(
    s.tool("count_due").format(due).takeIf { due > 0 },
    s.tool(if (new == 1) "count_new_singular" else "count_new_plural").format(new).takeIf { new > 0 }
).joinToString(" · ").ifEmpty { s.tool("count_nothing") }

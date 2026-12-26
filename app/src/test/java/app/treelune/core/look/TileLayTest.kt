package app.treelune.core.look

import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Words
import app.treelune.core.look.TileShow.Arrange
import app.treelune.core.look.TileShow.Item
import app.treelune.core.look.TileShow.Show
import app.treelune.core.tools.TileSummary
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What docs/TOOLS.md « Tiles » promises of what a thing's tile shows: each thing ticked is laid on
 * its own cells or named as not holding, at every size; and where the app lays them.
 */
class TileLayTest {

    private val tool = TileOffer(TileSummary.SUMMARY_FIRST, body = true, value = true, button = "add")
    private val chart = TileOffer(TileSummary.BODY_FIRST, body = true, value = false, button = null)

    private fun show(items: String, vararg buttons: String, under: Boolean = false) =
        Show(items.split(" ").filter { it.isNotEmpty() }.map { Item.of(it)!! }.toSet(), buttons.toList(), if (under) Arrange.UNDER else Arrange.BESIDE)

    private fun lay(show: Show, size: String, offer: TileOffer = tool, piece: Boolean = false) =
        size.split("x").let { TileLay.lay(show, it[0].toInt(), it[1].toIntOrNull(), offer, piece) }

    /** The parts in words: what each shows, its place, its cells. */
    private fun said(laid: TileLay.Laid): List<String> = laid.parts.map { part ->
        val words = when (part.words) { Words.NONE -> ""; Words.NAME -> "+name"; Words.VALUE -> "+value"; Words.BOTH -> "+name+value" }
        "${part.gesture ?: part.kind.key}$words@${part.x},${part.y} ${part.width}x${part.height}" + (if (part.stacked) " stacked" else "") + (if (part.grows) " grows" else "")
    } + laid.left.map { "no $it" }

    private fun check(expected: String, laid: TileLay.Laid) = assertEquals(expected, said(laid).joinToString("; "))

    @Test
    fun everythingTicked_isLaidOnItsOwnCells_orNamed_atEverySize() {
        val sizes = TileSize.ALL.map { it.width to it.height }
        for (offer in listOf(tool, chart, tool.copy(summary = TileSummary.NONE))) for (piece in listOf(false, true)) for ((width, height) in sizes) {
            val held = TileShow.offered(offer).toList()
            for (mask in 0 until (1 shl held.size)) for (count in 0..(if (offer.button == null) 0 else 3)) for (arrange in Arrange.entries) {
                val show = Show(held.filterIndexed { i, _ -> mask shr i and 1 == 1 }.toSet(), listOf("a", "b", "c").take(count), arrange)
                if (TileShow.check(show, offer) != null) continue
                val laid = TileLay.lay(show, width, height, offer, piece)
                val at = "$width x $height ${TileShow.short(show)} piece=$piece: ${said(laid)}"
                val rows = height ?: laid.parts.maxOf { it.y + it.height }
                val taken = mutableSetOf<Pair<Int, Int>>()
                laid.parts.forEach { part ->
                    assertTrue(at, part.width >= 1 && part.height >= 1 && part.x >= 0 && part.y >= 0 && part.x + part.width <= width && part.y + part.height <= rows)
                    for (x in part.x until part.x + part.width) for (y in part.y until part.y + part.height) assertTrue(at, taken.add(x to y))
                }
                // Drawn once each
                val drawn = laid.parts.flatMap { part ->
                    listOfNotNull("icon".takeIf { part.kind == Kind.ICON || part.kind == Kind.HEADER }, "name".takeIf { part.words == Words.NAME || part.words == Words.BOTH },
                        "value".takeIf { part.words == Words.VALUE || part.words == Words.BOTH }, "summary".takeIf { part.kind == Kind.SUMMARY }, "body".takeIf { part.kind == Kind.BODY }, part.gesture)
                }
                val asked = show.items.map { it.key } + show.buttons
                if (laid.left.size == asked.size) assertEquals(at, listOf("icon"), drawn)
                else assertEquals(at, asked.sorted(), (drawn + laid.left).sorted())
                laid.parts.filter { it.kind == Kind.BODY }.forEach { assertTrue(at, it.width >= 2 || piece && width == 1) }
            }
        }
    }

    @Test
    fun theExamplesOfTheDesign() {
        check("icon+name@0,0 1x1; start@1,0 1x1", lay(show("icon name", "start"), "2x1"))
        check("summary@0,0 1x1; start@1,0 1x1", lay(show("summary", "start"), "2x1"))
        check("header+name@0,0 2x1; summary@2,0 1x1; add@3,0 1x1", lay(show("icon name summary", "add"), "4x1"))
        check("icon+name@0,0 1x1; summary@1,0 1x1; repeat@2,0 1x1; edit@3,0 1x1", lay(show("icon name summary", "repeat", "edit"), "4x1"))
        check("header+name@0,0 2x1; summary@0,1 1x1; add@1,1 1x1", lay(show("icon name summary", "add"), "2x2"))
        check("icon@0,0 1x1; add@1,0 1x1; summary@0,1 1x1; repeat@1,1 1x1", lay(show("icon summary", "add", "repeat"), "2x2"))
        check("icon+value@0,0 1x1; add@0,1 1x1", lay(show("icon value", "add"), "1x2"))
        check("header+name@0,0 2x1; no body", lay(show("icon name body"), "2x1"))
    }

    @Test
    fun aNewTile_showsWhatItsThingHas_itsFirstButton_andTheBodyOnTheRowsLeft() {
        val new = TileShow.default(tool)
        assertEquals(show("icon name summary body", "add"), new)
        assertEquals(show("icon name summary body"), TileShow.default(chart))
        check("header+name@0,0 2x1; summary@2,0 1x1; add@3,0 1x1; no body", lay(new, "4x1"))
        check("header+name@0,0 2x1; summary@2,0 1x1; add@3,0 1x1; body@0,1 4x2", lay(new, "4x3"))
        check("header+name@0,0 2x1; summary@2,0 1x1; add@3,0 1x1; body@0,1 4x1 grows", lay(new, "4xcontent"))
        check("header+name@0,0 2x1; summary@0,1 1x1; add@1,1 1x1; body@0,2 2x2", lay(new, "2x4"))
    }

    @Test
    fun whereOneOfThemHolds_aTypeKeepsItsSummaryOrItsBody_asItDeclares() {
        check("header+name@0,0 2x1; body@2,0 2x1; no summary", lay(TileShow.default(chart), "4x1", chart))
        check("summary@0,0 2x1; no body", lay(show("summary body"), "2x1"))
    }

    @Test
    fun under_isSmallOnOneRow_andAColumnOnTwo_theRestOnItsRight() {
        check("icon+name@0,0 1x1; summary@1,0 3x1", lay(show("icon name summary", under = true), "4x1"))
        check("header+name@0,0 1x2 stacked; summary@1,0 2x1; add@3,0 1x1; body@1,1 3x2", lay(show("icon name summary body", "add", under = true), "4x3"))
        check("icon@0,0 1x1; add@0,1 1x1; summary@1,0 3x1; body@1,1 3x1", lay(show("icon summary body", "add", under = true), "4x2"))
        check("header+name@0,0 2x2 stacked", lay(show("icon name", under = true), "2x2"))
        check("header+name@0,0 1x2 stacked; add@1,0 1x2", lay(show("icon name", "add", under = true), "2x2"))
    }

    @Test
    fun twoCellsWide_aButtonStandsBesideAText_onlyWhereNoRowIsLeft_orABodyTakesIt() {
        check("name+name@0,0 2x1; start@0,1 2x1", lay(show("name", "start"), "2x2"))
        check("name+name@0,0 1x1; start@1,0 1x1", lay(show("name", "start"), "2x1"))
        check("summary@0,0 2x1; add@0,1 2x1", lay(show("summary", "add"), "2x2"))
        check("header+name@0,0 2x1; summary@0,1 2x1; add@0,2 2x1", lay(show("icon name summary", "add"), "2x3"))
        check("header+name@0,0 2x2 stacked; add@0,2 2x1", lay(show("icon name", "add", under = true), "2x3"))
        check("name+name@0,0 1x1; add@1,0 1x1; body@0,1 2x2", lay(show("name body", "add"), "2x3"))
        // A drawing alone has nothing to cut
        check("icon@0,0 1x2; add@1,0 1x2", lay(show("icon", "add"), "2x2"))
    }

    @Test
    fun aSummary_takesTwoCellsUnderItsHead_whereARowIsLeft() {
        check("icon@0,0 2x1; summary@0,1 2x1", lay(show("icon summary"), "2x2"))
        check("icon@0,0 1x1; summary@1,0 1x1; body@0,1 2x1", lay(show("icon summary body"), "2x2"))
    }

    @Test
    fun aTileWhereNothingTickedHolds_showsItsIcon() {
        check("icon@0,0 1x1; no body", lay(show("body"), "1x1"))
        check("body@0,0 1x1", lay(show("body"), "1x1", piece = true))
    }

    @Test
    fun theChoices_readAsTheyAreWritten_andAWrongOneIsRefused() {
        val shown = show("icon value", "add", under = true).copy(value = "week")
        assertEquals(shown, TileShow.read(TileShow.json(shown).toString()))
        listOf("""{}""", """{"show": ["icon", "icon"]}""", """{"show": ["clock"]}""", """{"show": "icon"}""", """{"show": ["icon"], "with": "name"}""", """{"show": ["icon"], "arrange": "over"}""")
            .forEach { assertTrue(it, TileShow.of(JSONObject(it)) is TileShow.Given.Refused) }
        assertEquals("tile_error_show_nothing", TileShow.check(show(""), tool)?.key)
        assertEquals("tile_error_show_option", TileShow.check(show("icon", "add"), chart)?.key)
        assertEquals("tile_error_show_option", TileShow.check(show("value"), chart)?.key)
    }
}

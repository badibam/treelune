package app.treelune.core.tools

import androidx.compose.runtime.Composable
import app.treelune.core.look.TileSize

/**
 * What a tool type shows on a tool's tile, beside the icon, the header and the name the core
 * draws, each in the part its tile lays (TileParts, docs/TOOLS.md « Tiles »). Made once per tile
 * by ToolTypeContract.rememberTile, so that its parts share what the tile has loaded.
 *
 * Nothing in a tile scrolls: what does not fit is left out, and said (TileGrid's « +12 »).
 */
interface ToolTile {

    /**
     * Its summary part, two lines high, its actions included, where the tile shows a body; the
     * glance ([Glance]) stands in its place where it shows none.
     */
    @Composable
    fun Summary()

    /**
     * Its body part, in [room]: as many cells wide as the part, on its rows of cells, or as tall
     * as what it shows when [TileSize.Room.rows] is null (a body that grows). A fixed room is a
     * fixed box. Its elements are laid by TileGrid, which takes their width and lines from the
     * tool's config (ItemSpec); a body that is one drawing (a chart) fills the room.
     */
    @Composable
    fun Body(room: TileSize.Room)

    /**
     * What its summary part shows where the tile shows no body: the summary, unless the tool type
     * shows there what its body shows better in so little room.
     */
    @Composable
    fun Glance() = Summary()

    /**
     * The second cell of its pair (TileParts.Kind.PAIR), one cell, without a word, for a type whose second cell is a state ([IconSecond.STATE],
     * [IconSecond.WAITING], IconCount), which a touch passes to the tile, opening the tool.
     * Composed only for those: a gesture's cell is drawn by the core from [Gesture].
     */
    @Composable
    fun Second() {}

    /**
     * What the gesture [name] does on this tile now (docs/BRICKS.md, « Gesture »): its button and
     * its touch, which the core draws on the second cell or as the mark of an icon that acts, in
     * the tool's colour; null while the tile loads what it needs. A window the gesture opens (a
     * Session's launch window, an entry's form) is composed here. A name its type no longer
     * offers (a shortcut gone since) gives a touch that says so.
     */
    @Composable
    fun Gesture(name: String): app.treelune.core.gestures.GesturePlay? = null

    /**
     * Its short value, under its icon (ToolTypeContract.tileValue): a word or a number, cut by
     * « … » where it does not hold; null while it loads or when there is nothing to say now (the
     * place then stays empty, never the name in its place: the tile does not change shape).
     */
    @Composable
    fun Value(): String? = null
}

/**
 * A tool's summary on its tile (docs/design/tile-settings.md): kept before its body where a row is
 * left for one of them only ([SUMMARY_FIRST]), its body kept then ([BODY_FIRST]: a drawing that
 * says more than a line), or none.
 */
enum class TileSummary { SUMMARY_FIRST, BODY_FIRST, NONE }

/**
 * What a pair's second cell is (TileParts.Kind.PAIR): nothing, the pair not offered; a gesture (ToolTypeContract.gestures), which does something else than opening;
 * a state, which opens the tool as the icon does; or what waits, counted, which takes the place of
 * the icon's waiting mark — the same thing is not read twice.
 */
enum class IconSecond { NONE, GESTURE, STATE, WAITING }

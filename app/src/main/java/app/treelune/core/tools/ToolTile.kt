package app.treelune.core.tools

import androidx.compose.runtime.Composable
import app.treelune.core.look.TileSize

/**
 * What a tool type shows on a tool's tile, beside the header the core draws (icon and name,
 * 2×1 cells), as its size lays it out (TileSize, docs/design/tile-sizes.md). Made once per tile
 * by ToolTypeContract.rememberTile, so that its parts share what the tile has loaded.
 *
 * Nothing in a tile scrolls: what does not fit is left out, and said (TileGrid's « +12 »).
 */
interface ToolTile {

    /**
     * One component of 2×1 cells, two lines high, the same in every size that has it, its
     * actions included: beside the header 4 wide, under it 2 wide.
     */
    @Composable
    fun Summary()

    /**
     * The body under the header and the summary, in [room]: 2 or 4 cells wide, on its rows of
     * cells, or as tall as what it shows when [TileSize.Room.rows] is null. A fixed room is a
     * fixed box. Its elements are laid by TileGrid, which takes their width and lines from the
     * tool's config (ItemSpec); a body that is one drawing (a chart) fills the room.
     */
    @Composable
    fun Body(room: TileSize.Room)

    /**
     * What stands at the summary's place, 2×1, in the sizes without a body (4×1, 2×2): the
     * summary, unless the tool type shows there what its body shows better in so little room.
     */
    @Composable
    fun Glance() = Summary()

    /**
     * The second cell of the tile in icons (docs/design/icon-tiles.md, « La tuile d'un outil »),
     * one cell, without a word, for a type whose second cell is a state ([IconSecond.STATE],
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
}

/** Where a tool's tile has its summary: in every size that has room for it, only beside its header, where it costs the body none (4 wide), or nowhere. */
enum class TileSummary { ALWAYS, BESIDE, NONE }

/**
 * What a tile's second cell in icons is (docs/design/icon-tiles.md): nothing, the icon alone
 * centred; a gesture (ToolTypeContract.gestures), which does something else than opening;
 * a state, which opens the tool as the icon does; or what waits, counted, which takes the place of
 * the icon's waiting mark — the same thing is not read twice.
 */
enum class IconSecond { NONE, GESTURE, STATE, WAITING }

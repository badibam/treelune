package app.treelune.core.look

import app.treelune.core.look.TileParts.Kind

/**
 * How a tile is framed, which the theme reads to draw it (ThemeContract.tileFrame,
 * ToolCardContainer): in icons, when every part it shows is an icon or a button — a zone's pieces
 * included, when each shows its icon and at most its buttons —, cells without a word, a
 * tighter frame; minimal, a band 2 wide and one row high with words; a row, one row high of any
 * other width, with words, where a theme may leave less above and under them; or with text.
 */
enum class TileForm {
    ICONS, MINIMAL, ROW, TEXT;

    companion object {
        /** The form of a tile of [size] showing [parts] (those in its frame). */
        fun of(size: TileSize, parts: List<TileParts.Part>): TileForm = when {
            parts.isNotEmpty() && parts.all { inIcons(it) } -> ICONS
            size.width == 2 && size.height == 1 -> MINIMAL
            size.height == 1 -> ROW
            else -> TEXT
        }

        /** Whether [part] is drawn in icons: an icon (its name or its value small under it) or a button; a piece showing its icon, at most its buttons with it, a text only small under it. */
        private fun inIcons(part: TileParts.Part): Boolean = when (part.kind) {
            Kind.ICON, Kind.BUTTON -> true
            Kind.TITLE -> part.layout == TileParts.Layout.ICON
            Kind.PIECE -> part.show?.let { inIcons(it, part.height) } ?: false
            else -> false
        }

        /** Whether a piece [height] rows high set by [show] is its icon and its buttons alone, its text small under its icon. */
        private fun inIcons(show: TileShow.Show, height: Int): Boolean {
            val texts = show.items - TileShow.Item.ICON
            return TileShow.Item.ICON in show.items && (texts.isEmpty() || height == 1 && show.arrange == TileShow.Arrange.UNDER && (texts == setOf(TileShow.Item.NAME) || texts == setOf(TileShow.Item.VALUE)))
        }
    }
}

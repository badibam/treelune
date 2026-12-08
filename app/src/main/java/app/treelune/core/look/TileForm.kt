package app.treelune.core.look

import app.treelune.core.look.TileParts.Kind

/**
 * How a tile is framed, which the theme reads to draw it (ThemeContract.tileFrame,
 * ToolCardContainer): in icons, when every part it shows is an icon or a pair — a zone's pieces
 * included, when each shows its icon and at most its second cell —, cells without a word, a
 * tighter frame; minimal, a band 2 wide and one row high with words; or with text.
 */
enum class TileForm {
    ICONS, MINIMAL, TEXT;

    companion object {
        /** The form of a tile of [size] showing [parts] (those in its frame). */
        fun of(size: TileSize, parts: List<TileParts.Part>): TileForm = when {
            parts.isNotEmpty() && parts.all { inIcons(it) } -> ICONS
            size.width == 2 && size.height == 1 -> MINIMAL
            else -> TEXT
        }

        /** Whether [part] is drawn in icons: an icon (its name or its value small under it) or a pair; a piece showing its icon, at most its second cell with it, no content. */
        private fun inIcons(part: TileParts.Part): Boolean = when (part.kind) {
            Kind.ICON, Kind.PAIR -> true
            Kind.TITLE -> part.layout == TileParts.Layout.ICON
            Kind.PIECE -> part.show?.let { it.icon != TileShow.Icon.NONE && (it.with == TileShow.With.NONE || it.with == TileShow.With.SECOND) && it.content == TileShow.Content.NONE } ?: false
            else -> false
        }
    }
}

package app.treelune.core.look

import app.treelune.core.look.TileParts.Kind

/**
 * How a tile is framed, which the theme reads to draw it (ThemeContract.tileFrame,
 * ToolCardContainer): in icons, when every part it shows is an icon or a pair — cells without a
 * word, a tighter frame —; minimal, a band 2 wide and one row high with words; or with text.
 */
enum class TileForm {
    ICONS, MINIMAL, TEXT;

    companion object {
        /** The form of a tile of [size] showing [parts] (those in its frame). */
        fun of(size: TileSize, parts: List<TileParts.Part>): TileForm = when {
            parts.isNotEmpty() && parts.all { it.kind == Kind.ICON || it.kind == Kind.PAIR } -> ICONS
            size.width == 2 && size.height == 1 -> MINIMAL
            else -> TEXT
        }
    }
}

package app.treelune.core.look.ui

import androidx.compose.runtime.Composable
import app.treelune.core.fields.settings.SettingEditor
import app.treelune.core.look.LookSpec
import app.treelune.core.look.Looks
import app.treelune.core.strings.StringsContext
import app.treelune.core.themes.IconColor
import app.treelune.core.themes.Texture
import app.treelune.core.ui.components.IconSelector
import org.json.JSONObject

/**
 * The editors of a look's icon, colour, texture, tile size and tile parts in a settings form
 * (SettingsForm), the same for every owner (Looks): the icon picker, the owner's suggestions
 * first; the colour and the texture each on a page of the form, shown on the icon the owner will
 * have; the size by its width and its height (TileSizeSelector), the owner's default until one is
 * chosen; what the tile shows (TileEditors), [gestures] the owner's own, [tileValues] a variable's
 * values by their key and their name, [words] what a tool's type calls what its tile shows, [zoneId] a
 * zone's, whose things give its pieces; [background], whose background this is and the zone it
 * stands in, its line under the texture once the owner exists (BackgroundLine). [values] holds the form's settings, [onValues] replaces them.
 *
 * An owner with a default icon shows it while it has none of its own, and an icon chosen can be
 * taken away, bringing the default back. An owner whose icon is optional loses it, its tile its
 * name alone, and an ICON texture with it, having nothing left to repeat.
 */
fun lookEditors(spec: LookSpec, values: JSONObject, s: StringsContext, gestures: app.treelune.core.gestures.PieceGestures = app.treelune.core.gestures.PieceGestures.NONE,
                zoneId: String? = null, background: Pair<String?, String?> = null to null, tileValues: List<Pair<String, String>> = emptyList(), words: app.treelune.core.look.TileWords? = null, onValues: (JSONObject) -> Unit): Map<String, SettingEditor> {
    val shown = values.optString(Looks.ICON).ifBlank { spec.defaultIcon.orEmpty() }
    val color = values.optString(IconColor.KEY).ifBlank { null }
    val texture = values.optString(Texture.KEY).ifBlank { null }
    return mapOf(
        Looks.ICON to object : SettingEditor {
            @Composable
            override fun Edit(value: Any?, onChange: (Any?) -> Unit) {
                val own = (value as? String)?.takeIf { it.isNotBlank() && it != spec.defaultIcon }
                IconSelector(current = shown, color = IconColor.of(color), suggested = spec.suggestedIcons, onChange = { onChange(it) },
                    onClear = own?.let { {
                        if (spec.defaultIcon != null) onChange(null)
                        else onValues(JSONObject(values.toString()).apply {
                            remove(Looks.ICON)
                            if (Texture.of(optString(Texture.KEY)) == Texture.ICON) remove(Texture.KEY)
                        })
                    } })
            }
        },
        IconColor.KEY to app.treelune.core.ui.components.iconColorPage(s.shared("label_color"), shown, texture),
        Texture.KEY to app.treelune.core.ui.components.texturePage(s.shared("label_texture"), shown, color) {
            app.treelune.core.background.ui.BackgroundLine(background.first, background.second)
        },
        Looks.TILE_SIZE to object : SettingEditor {
            @Composable
            override fun Edit(value: Any?, onChange: (Any?) -> Unit) {
                val size = (value as? String)?.let { app.treelune.core.look.TileSize.ofStored(it) } ?: spec.defaultSize
                TileSizeSelector(size, spec.sizes, s) { onChange(it.stored) }
            }
        },
        spec.tileKey to object : SettingEditor {
            @Composable
            override fun Edit(value: Any?, onChange: (Any?) -> Unit) {
                val size = values.optString(Looks.TILE_SIZE).takeIf { it.isNotBlank() }?.let { app.treelune.core.look.TileSize.ofStored(it) } ?: spec.defaultSize
                if (spec.zone) {
                    val parts = Looks.parts(values) ?: app.treelune.core.look.TileLayouts.zoneDefault(size)
                    // The zone's tile as the home screen draws it, behind the cells of its frame
                    val background: @Composable () -> Unit = {
                        val tint = IconColor.of(color)
                        app.treelune.core.themes.CurrentTheme.current.ZoneCardContainer(
                            texture = app.treelune.core.themes.ItemTexture.of(texture, shown.ifBlank { null }, tint), color = tint, seed = zoneId.orEmpty(),
                            onClick = {}, onLongClick = {}) {}
                    }
                    ZoneTileEditor(size, parts, zoneId, s, background) { next -> onChange(org.json.JSONArray(app.treelune.core.look.TileParts.write(next))) }
                } else {
                    val show = Looks.show(values) ?: spec.defaultShow
                    ThingTileEditor(size, show, spec.offer, gestures, s, tileValues, words) { next -> onChange(app.treelune.core.look.TileShow.json(next)) }
                }
            }
        }
    )
}

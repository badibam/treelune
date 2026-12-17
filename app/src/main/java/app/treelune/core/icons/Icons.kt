package app.treelune.core.icons

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.core.graphics.drawable.IconCompat
import app.treelune.core.utils.LogManager

/**
 * The app's icons: the index of the vocabulary, and the drawing of each name (IconImage), which
 * every theme renders its own way (ThemeContract.Icon).
 *
 * The built-in pack, Lucide, lives in assets/icons/lucide/ (its SVGs and its pack.json, written by
 * scripts/generate_icons.py); the packs the user imports in the app's files (IconPacks). The
 * index, every pack merged, is read once, on first use, and again after a pack changes
 * ([changed]); an icon's SVG is read the first time it is shown, and its drawing kept.
 */
object Icons {

    /** Where the built-in pack lives in the assets. */
    private const val LUCIDE = "icons/lucide"

    /** Where the imported packs live in the app's files, a folder each. */
    const val PACKS = "icon_packs"

    @Volatile
    private var loaded: IconIndex? = null

    /** The icons read, by stored name: those a few screens show, and more. */
    private val images = LruCache<String, IconImage>(512)

    /** The packs the user imported, in the app's files. */
    fun packs(context: Context): IconPacks = IconPacks(java.io.File(context.applicationContext.filesDir, PACKS), AndroidPictureCodec)

    /** The icon vocabulary: Lucide, then each pack imported. */
    fun index(context: Context): IconIndex =
        loaded ?: synchronized(this) {
            loaded ?: IconIndex.merged(
                IconIndex.parse(context.applicationContext.assets.open("$LUCIDE/pack.json").bufferedReader().use { it.readText() }),
                packs(context).all()
            ).also { loaded = it }
        }

    /** A pack was imported, changed or deleted: the index and the drawings are read again. */
    fun changed() {
        synchronized(this) { loaded = null }
        images.evictAll()
        IconRenders.clear()
    }

    /**
     * What an icon name becomes when a zone or a tool stores it: itself when current, the
     * current name when it is a former one, null when it designates no icon -- which the
     * caller refuses. Stored names are therefore always current ones; but one of a pack awaited
     * ([awaiting]), kept as it is.
     */
    fun storedName(context: Context, iconName: String): String? =
        index(context).resolve(iconName) ?: iconName.takeIf { it.substringBefore('/', "") in awaited }

    @Volatile private var awaited: Set<String> = emptySet()

    /**
     * [block] run with the icons of [packs], by their ids, taken even where the app has them not:
     * what an import brings keeps the name of its icon, shown as two letters until its pack comes.
     */
    suspend fun <T> awaiting(packs: Set<String>, block: suspend () -> T): T {
        awaited = packs
        return try { block() } finally { awaited = emptySet() }
    }

    /**
     * The drawing of [iconName], or null when the name designates no icon -- the caller shows its
     * two first letters instead. A former Lucide name finds the icon it became. An SVG of the
     * built-in pack the reader refuses is a mistake of the build, said in the log. An icon in its
     * own colours (IconPicture) is found by its files.
     */
    fun image(context: Context, iconName: String): IconImage? {
        val index = index(context)
        val name = index.resolve(iconName) ?: return null
        images.get(name)?.let { return it }
        val pack = index.packOf(name) ?: return null
        val pictures = if (pack.id == IconIndex.LUCIDE) emptyMap() else packs(context).pictures(pack.id, name.substringAfter('/'))
        if (pictures.isNotEmpty()) {
            val picture = IconPicture(name, pictures, index.pixelOf(name) != null)
            return IconImage(name, null, pack.restyle, picture = picture).also { images.put(name, it) }
        }
        val svg = if (pack.id == IconIndex.LUCIDE) context.applicationContext.assets.open("$LUCIDE/$name.svg").bufferedReader().use { it.readText() }
            else packs(context).svg(pack.id, name.substringAfter('/')) ?: return null
        val shape = try {
            IconShape.parse(svg) { app.treelune.core.strings.Strings.`for`(context = context).shared(it) }
        } catch (e: IconShape.Refused) {
            // Checked when it was written: a file changed under the app
            LogManager.ui("Icons.image: the icon '$name' is refused: ${e.message}", "ERROR")
            return null
        }
        return IconImage(name, shape, pack.restyle, pack.pixel).also { images.put(name, it) }
    }

    /**
     * The drawing of [iconName], an icon the app's own code names (a button's, a grip's): every
     * one is in the index (IconNamesInCodeTest), so a missing one is a broken build, not a case
     * to draw around.
     */
    @Composable
    fun named(iconName: String): IconImage {
        val context = androidx.compose.ui.platform.LocalContext.current
        return androidx.compose.runtime.remember(iconName) { requireNotNull(image(context, iconName)) { "No icon '$iconName' in the vocabulary" } }
    }

    /**
     * [icon] as Compose draws a vector, tinted by whoever lays it; a pixel icon as its pixels,
     * scaled without smoothing (IconImage.pixel); an icon in its own colours as the theme renders
     * it, never tinted, the colour set for its thing on its tinted part (PicturePainter).
     */
    @Composable
    fun painter(icon: IconImage): Painter {
        icon.picture?.let { picture ->
            val theme = app.treelune.core.themes.CurrentTheme.current
            val mode = app.treelune.core.themes.CurrentTheme.paletteMode
            val tone = IconPicture.LocalItemColor.current?.let { theme.pictureTone(it, mode) }
            val themeId = app.treelune.core.themes.CurrentTheme.themeId
            return androidx.compose.runtime.remember(icon, themeId, mode, tone) { PicturePainter(icon, picture, theme, themeId, mode, tone) }
        }
        val grid = icon.pixel ?: return rememberVectorPainter(icon.vector)
        return androidx.compose.runtime.remember(icon) {
            androidx.compose.ui.graphics.painter.BitmapPainter(pixels(icon, grid), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
        }
    }

    /** A pixel icon's own pixels, [grid] square, its ink white on transparent. */
    fun pixels(icon: IconImage, grid: Int): androidx.compose.ui.graphics.ImageBitmap =
        IconRenders.of("pixels", icon, grid) { IconRaster.mask(icon, grid).asImageBitmap() }

    /**
     * The status bar's small icon for [iconName], whatever the theme: its silhouette as a bitmap,
     * at the size the status bar shows at this screen's density; null when the name designates no
     * icon. The status bar keeps only the silhouette and does not scale by a whole factor.
     */
    fun notificationIcon(context: Context, iconName: String): IconCompat? {
        val icon = image(context, iconName) ?: return null
        val px = (STATUS_BAR_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        return IconCompat.createWithBitmap(IconRenders.of("status_bar", icon, px) { IconRaster.mask(icon, px) })
    }

    /** A status bar icon's side, in dp (Android's guidelines). */
    private const val STATUS_BAR_DP = 24f
}

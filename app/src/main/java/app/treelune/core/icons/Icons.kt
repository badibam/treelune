package app.treelune.core.icons

import android.content.Context
import android.util.LruCache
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
 * scripts/generate_icons.py): the index is read once, on first use; an icon's SVG is read the
 * first time it is shown, and its drawing kept.
 */
object Icons {

    /** Where the built-in pack lives in the assets. */
    private const val LUCIDE = "icons/lucide"

    @Volatile
    private var loaded: IconIndex? = null

    /** The icons read, by stored name: those a few screens show, and more. */
    private val images = LruCache<String, IconImage>(512)

    /** The icon vocabulary. */
    fun index(context: Context): IconIndex =
        loaded ?: synchronized(this) {
            loaded ?: IconIndex.parse(
                context.applicationContext.assets.open("$LUCIDE/pack.json").bufferedReader().use { it.readText() }
            ).also { loaded = it }
        }

    /**
     * What an icon name becomes when a zone or a tool stores it: itself when current, the
     * current name when it is a former one, null when it designates no icon -- which the
     * caller refuses. Stored names are therefore always current ones.
     */
    fun storedName(context: Context, iconName: String): String? = index(context).resolve(iconName)

    /**
     * The drawing of [iconName], or null when the name designates no icon -- the caller shows its
     * two first letters instead. A former Lucide name finds the icon it became. An SVG of the
     * built-in pack the reader refuses is a mistake of the build, said in the log.
     */
    fun image(context: Context, iconName: String): IconImage? {
        val name = index(context).resolve(iconName) ?: return null
        images.get(name)?.let { return it }
        val svg = context.applicationContext.assets.open("$LUCIDE/$name.svg").bufferedReader().use { it.readText() }
        val shape = try {
            IconShape.parse(svg) { app.treelune.core.strings.Strings.`for`(context = context).shared(it) }
        } catch (e: IconShape.Refused) {
            LogManager.ui("Icons.image: the built-in icon '$name' is refused: ${e.message}", "ERROR")
            return null
        }
        return IconImage(name, shape).also { images.put(name, it) }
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

    /** [icon] as Compose draws a vector, tinted by whoever lays it. */
    @Composable
    fun painter(icon: IconImage): Painter = rememberVectorPainter(icon.vector)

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

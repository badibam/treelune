package app.treelune.core.icons

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.treelune.core.themes.PaletteMode
import app.treelune.core.themes.TagColor
import app.treelune.core.themes.ThemeContract
import app.treelune.core.utils.LogManager
import java.io.File
import kotlin.math.roundToInt

/** Android's reading and writing of a PNG. */
object AndroidPictureCodec : PictureCodec {
    override fun decode(bytes: ByteArray, sample: Int): Pixels? {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return Pixels(bitmap.width, bitmap.height, IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) })
    }

    override fun encode(pixels: Pixels): ByteArray =
        java.io.ByteArrayOutputStream().also { pixels.bitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

/** These pixels as a bitmap of Android. */
fun Pixels.bitmap(): Bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)

/**
 * The picture of an icon in its own colours: its [files] by their role, and whether it is drawn
 * [inPixels]. A file is read when it is first shown and its pixels kept with the renders
 * (IconRenders), never here: a picture weighs up to 1 MB where an SVG's drawing weighs nothing.
 */
class IconPicture(private val name: String, private val files: Map<PictureFiles.Role, File>, val inPixels: Boolean) {

    /**
     * The picture in [mode], its tinted part in [colour] (none when null), square; null, said in
     * the log, when its file does not read any more.
     */
    fun of(mode: PaletteMode, colour: Int?): Pixels? {
        val picture = (if (mode == PaletteMode.DARK) read(PictureFiles.Role.DARK) else null) ?: read(PictureFiles.Role.PICTURE) ?: return null
        val part = colour?.let { (if (mode == PaletteMode.DARK) read(PictureFiles.Role.DARK_TINT) else null) ?: read(PictureFiles.Role.TINT) } ?: return picture
        return picture.tinted(part, colour)
    }

    /** Its silhouette, white, square, for where one ink alone shows: its author's, or made from the picture; its plain shape when [plain]. */
    fun silhouette(plain: Boolean = false): Pixels? =
        read(PictureFiles.Role.MONO)?.shape() ?: read(PictureFiles.Role.PICTURE)?.let { if (plain) it.shape() else it.silhouette() }

    private fun read(role: PictureFiles.Role): Pixels? {
        val file = files[role] ?: return null
        return IconRenders.find("file|$role", name, 0) {
            val pixels = try { AndroidPictureCodec.decode(file.readBytes()) } catch (e: java.io.IOException) { null }
            if (pixels == null) LogManager.ui("IconPicture: ${file.name} of the icon '$name' does not read", "ERROR")
            pixels?.squared()
        }
    }

    companion object {
        /** The colour set for the zone or the tool whose icon is being drawn (UI.ItemIcon): what the tinted part of its picture takes; null for none. */
        val LocalItemColor = staticCompositionLocalOf<TagColor?> { null }
    }
}

/**
 * An icon in its own colours, laid as [theme] renders it (ThemeContract.pictureRaster) at the size
 * it is drawn: the tint a theme gives its icons is taken and not applied, the colour set for the
 * thing going to its tinted part ([tone]).
 */
class PicturePainter(private val icon: IconImage, private val picture: IconPicture, private val theme: ThemeContract, private val themeId: String,
                     private val mode: PaletteMode, private val tone: androidx.compose.ui.graphics.Color?) : Painter() {

    private var alpha = 1f

    /** None of its own: it takes the room it is given, as an icon does. */
    override val intrinsicSize: Size get() = Size.Unspecified

    override fun applyAlpha(alpha: Float): Boolean { this.alpha = alpha; return true }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean = true

    override fun DrawScope.onDraw() {
        val px = minOf(size.width, size.height).roundToInt()
        if (px < 1) return
        val image = raster(px) ?: return
        drawImage(image, dstOffset = IntOffset(((size.width - px) / 2).roundToInt(), ((size.height - px) / 2).roundToInt()), dstSize = IntSize(px, px),
            alpha = alpha, filterQuality = FilterQuality.None)
    }

    private fun raster(px: Int): ImageBitmap? {
        val colour = tone?.toArgb()
        return IconRenders.find("picture|$themeId|$mode|$colour", icon.name, px) {
            picture.of(mode, colour)?.let { theme.pictureRaster(icon, it, px).bitmap().asImageBitmap() }
        }
    }

    override fun equals(other: Any?): Boolean =
        other is PicturePainter && other.icon === icon && other.themeId == themeId && other.mode == mode && other.tone == tone
    override fun hashCode(): Int = icon.hashCode() * 31 + themeId.hashCode()
}

package app.treelune.core.background.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.treelune.core.background.BackgroundSpecs
import app.treelune.core.background.Backgrounds
import app.treelune.core.background.GroundNeeds
import app.treelune.core.background.Shown
import app.treelune.core.icons.Pixels
import app.treelune.core.icons.bitmap
import app.treelune.core.utils.LogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The images of the backgrounds, scenes and decorations, kept for the whole app apart from the
 * icons' (docs/design/tile-background.md, « Le poids des images »): an image held once, shared by
 * every tile and page that shows it, the least recently seen let go first. Its size is a share of
 * what Android gives the app (ActivityManager.memoryClass), a mark of the phone's power rather than a limit:
 * it refuses nothing, it keeps more or less. Emptied when Android asks for memory ([trim]).
 *
 * Only the images that may show are read ([files], GroundNeeds), each whole: the part of it a tile
 * frames changes at each frame of a program that moves the framing.
 *
 * An image the phone has not the memory to read leaves its layer or its piece empty, and is
 * remembered as such ([missing]) until the reserve is emptied.
 */
object GroundImages {

    @Volatile private var cache: LruCache<String, ImageBitmap>? = null
    private val missing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun cache(context: Context): LruCache<String, ImageBitmap> = cache ?: run {
        val memoryClass = (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).memoryClass
        // A quarter of what the app is given, in bytes
        object : LruCache<String, ImageBitmap>(memoryClass * 1024 * 1024 / 4) {
            override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
        }.also { cache = it }
    }

    /** Whether reading [file] failed for want of memory, reduced or not. */
    fun failed(file: File): Boolean = missing.any { it == file.path || it.startsWith("${file.path}@") || it.startsWith("${file.path}#") }

    /**
     * The image [file], read on a background thread when it is not held; null when the phone had
     * not the memory for it. [sample], one pixel kept in that many each way: an image shown smaller
     * than drawn costs what it shows (a smooth scene alone, never a drawing in pixels). [tint], for a
     * part that takes a colour: its greys turned into the shades of that colour, as an icon's are
     * (Pixels.tinted), once for every tile of that colour.
     */
    suspend fun load(context: Context, file: File, sample: Int = 1, tint: Int? = null): ImageBitmap? {
        fun key(sample: Int) = (if (sample > 1) "${file.path}@$sample" else file.path) + (tint?.let { "#" + Integer.toHexString(it) } ?: "")
        val key = key(sample)
        // One held finer serves too
        var finer = sample
        while (finer >= 1) { cache(context).get(key(finer))?.let { return it }; finer /= 2 }
        if (key in missing) return null
        return withContext(Dispatchers.IO) {
            try {
                val options = BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888; inScaled = false; inSampleSize = sample }
                BitmapFactory.decodeFile(file.path, options)?.let { if (tint == null) it else shaded(it, tint) }?.asImageBitmap()?.also { cache(context).put(key, it) }
            } catch (e: OutOfMemoryError) {
                LogManager.ui("GroundImages: no memory to read ${file.name}", "WARN")
                missing += key
                null
            }
        }
    }

    /** The greys of [part] as the shades of [colour], its transparency kept. */
    private fun shaded(part: Bitmap, colour: Int): Bitmap {
        val greys = Pixels(part.width, part.height, IntArray(part.width * part.height).also { part.getPixels(it, 0, part.width, 0, 0, part.width, part.height) })
        return Pixels(part.width, part.height, IntArray(greys.argb.size)).tinted(greys, colour).bitmap()
    }

    /** Every image let go: Android asks the app for memory. */
    fun trim() {
        cache?.evictAll()
        missing.clear()
    }

    /** An image to read: its file, one pixel kept in how many each way, and the colour its greys take ([load]). */
    data class Read(val file: File, val sample: Int, val tint: Int? = null)

    /**
     * What [loaded] needs read for its page ([page]) or its tile, by the name of each image in the
     * background's terms (`scene/<id>/<file>`, `lot/<id>/<file>`): the images that may show
     * (GroundNeeds), each by its file of the mode, the dark one ([dark]) where it has one, and beside
     * it, when there is one, its part that takes the colour [tint], under the name of its `.tint` companion
     * whichever the mode. [sample], how reduced the scene is read; a sheet and a lot always whole.
     */
    fun files(context: Context, loaded: Backgrounds.Loaded, page: Boolean, dark: Boolean, tint: Int?, sample: Int): Map<String, Read> {
        val library = Backgrounds.library(context)
        val needs = GroundNeeds(loaded)
        val out = linkedMapOf<String, Read>()
        fun add(prefix: String, name: String, sample: Int, find: (String) -> File?) {
            fun first(vararg suffixes: String) = suffixes.firstNotNullOfOrNull { find(if (it.isEmpty()) name else BackgroundSpecs.companion(name, it)) }
            (if (dark) first(".dark", "") else first(""))?.let { out["$prefix$name"] = Read(it, sample) }
            if (tint != null) (if (dark) first(".dark.tint", ".tint") else first(".tint"))?.let { out["$prefix${BackgroundSpecs.companion(name, ".tint")}"] = Read(it, sample, tint) }
        }
        loaded.scene?.let { scene ->
            needs.layers(page).forEach { (layer, images) ->
                images.forEach { add("scene/${scene.id}/", it.file, if (layer.frames > 1) 1 else sample) { name -> library.sceneFile(scene.id, name) } }
            }
        }
        needs.pieces(page).forEach { (placed, images) -> images.forEach { add("lot/${placed.lot}/", it.file, 1) { name -> library.lotFile(placed.lot, name) } } }
        return out
    }

    /** The layers and pieces of [loaded] the phone had not the memory to read an image of, by their names. */
    fun missing(context: Context, loaded: Backgrounds.Loaded): List<String> {
        if (missing.isEmpty()) return emptyList()
        val library = Backgrounds.library(context)
        fun failed(image: Shown, find: (String) -> File?) =
            (listOf(image.file) + BackgroundSpecs.COMPANIONS.map { BackgroundSpecs.companion(image.file, it) }).any { name -> find(name)?.let { failed(it) } == true }
        val needs = GroundNeeds(loaded)
        val layers = listOf(false, true).flatMap { needs.layers(it) }.filter { (_, images) -> images.any { image -> failed(image) { library.sceneFile(loaded.scene!!.id, it) } } }.map { it.first.name }
        val pieces = listOf(false, true).flatMap { needs.pieces(it) }.filter { (placed, images) -> images.any { image -> failed(image) { library.lotFile(placed.lot, it) } } }.map { it.first.name }
        return (layers + pieces).distinct()
    }
}

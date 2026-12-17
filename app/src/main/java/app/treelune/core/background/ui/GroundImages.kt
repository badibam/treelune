package app.treelune.core.background.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.treelune.core.background.BackgroundSpecs
import app.treelune.core.background.Backgrounds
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

    /** The image [file], read before, null when it is not. */
    fun cached(context: Context, file: File): ImageBitmap? = cache(context).get(file.path)

    /** Whether reading [file] failed for want of memory. */
    fun failed(file: File): Boolean = file.path in missing

    /**
     * The image [file], read on a background thread when it is not held; null when the phone had
     * not the memory for it. [sample], one pixel kept in that many each way: an image shown smaller
     * than drawn costs what it shows (a smooth scene alone, never a drawing in pixels).
     */
    suspend fun load(context: Context, file: File, sample: Int = 1): ImageBitmap? {
        val key = if (sample > 1) "${file.path}@$sample" else file.path
        cache(context).get(key)?.let { return it }
        if (file.path in missing) return null
        return withContext(Dispatchers.IO) {
            try {
                val options = BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888; inScaled = false; inSampleSize = sample }
                BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()?.also { cache(context).put(key, it) }
            } catch (e: OutOfMemoryError) {
                LogManager.ui("GroundImages: no memory to read ${file.name}", "WARN")
                missing += file.path
                null
            }
        }
    }

    /** Every image let go: Android asks the app for memory. */
    fun trim() {
        cache?.evictAll()
        missing.clear()
    }

    /**
     * The files [loaded] draws, by their name in the background's terms (`scene/<id>/<file>`,
     * `lot/<id>/<file>`), each image with the companions it has beside it.
     */
    /**
     * The sample [loaded]'s scene is read at: a smooth scene shown at less than half its size on the
     * smallest grain a tile or the page gives it (a cell a quarter of the screen's width, zoom 1)
     * is read at one pixel in two, four… each way; a scene in pixels, and a lot, whole.
     */
    fun sceneSample(context: Context, loaded: Backgrounds.Loaded): Int {
        val scene = loaded.scene ?: return 1
        if (scene.render == app.treelune.core.background.Render.PIXELS) return 1
        val cellPx = context.resources.displayMetrics.widthPixels / 4f
        val scale = cellPx / scene.cell
        var sample = 1
        while (scale * sample * 2 <= 1f) sample *= 2
        return sample
    }

    fun files(context: Context, loaded: Backgrounds.Loaded): Map<String, File> {
        val library = Backgrounds.library(context)
        val out = linkedMapOf<String, File>()
        fun add(key: String, file: File?) { if (file != null) out[key] = file }
        fun all(names: List<String>, find: (String) -> File?, prefix: String) = names.forEach { name ->
            (listOf(name) + BackgroundSpecs.COMPANIONS.map { BackgroundSpecs.companion(name, it) }).forEach { add("$prefix$it", find(it)) }
        }
        loaded.scene?.let { scene -> all(scene.layers.flatMap { l -> l.images.map { it.file } }, { library.sceneFile(scene.id, it) }, "scene/${scene.id}/") }
        // Of a lot, only the pieces placed
        loaded.background.pieces.forEach { placed ->
            val lot = loaded.lots[placed.lot] ?: return@forEach
            val spec = lot.pieces.firstOrNull { it.name == placed.piece } ?: return@forEach
            all(spec.images.map { it.shown.file }, { library.lotFile(lot.id, it) }, "lot/${lot.id}/")
        }
        return out
    }
}

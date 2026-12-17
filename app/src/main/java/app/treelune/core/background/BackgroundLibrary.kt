package app.treelune.core.background

import app.treelune.core.icons.PictureFiles
import java.io.File
import java.util.zip.ZipInputStream

/**
 * The scenes and the lots of decorations the user imported (docs/design/tile-background.md, « La
 * bibliothèque »): each in its folder, `scenes/<id>/` or `lots/<id>/`, its `scene.json` or
 * `lot.json` and the images it names with their companions, nothing else. A write is read and
 * checked whole before a file of it is written, then goes to a folder beside, swapped in whole: a
 * refused or interrupted import leaves the library as it was. Holds no Android type: [root] is given.
 */
class BackgroundLibrary(private val root: File) {

    /** An import refused because the app has the scene or the lot [id] already: it may be asked again with `replace`. */
    class Exists(val id: String, message: String) : BackgroundRefused(message)

    /** What an import wrote: the scene, the lot, or both when the scene brings its lot. */
    data class Imported(val scene: Scene?, val lot: Lot?)

    private val scenes get() = File(root, SCENES)
    private val lots get() = File(root, LOTS)

    /** Every scene, by its name. */
    fun scenes(words: (String) -> String): List<Scene> = read(scenes, BackgroundSpecs.SCENE_JSON) { BackgroundSpecs.scene(it, words) }.sortedBy { it.name.lowercase() }

    /** Every lot, by its name. */
    fun lots(words: (String) -> String): List<Lot> = read(lots, BackgroundSpecs.LOT_JSON) { BackgroundSpecs.lot(it, words) }.sortedBy { it.name.lowercase() }

    /** The scene [id], null when the library has none. */
    fun scene(id: String, words: (String) -> String): Scene? =
        File(File(scenes, id), BackgroundSpecs.SCENE_JSON).takeIf { it.exists() }?.let { BackgroundSpecs.scene(it.readText(Charsets.UTF_8), words) }

    /** The lot [id], null when the library has none. */
    fun lot(id: String, words: (String) -> String): Lot? =
        File(File(lots, id), BackgroundSpecs.LOT_JSON).takeIf { it.exists() }?.let { BackgroundSpecs.lot(it.readText(Charsets.UTF_8), words) }

    /** The image [file] of the scene [id], null when it has none. */
    fun sceneFile(id: String, file: String): File? = File(File(scenes, id), file).takeIf { it.isFile && safe(file) }

    /** The image [file] of the lot [id], null when it has none. */
    fun lotFile(id: String, file: String): File? = File(File(lots, id), file).takeIf { it.isFile && safe(file) }

    private fun safe(file: String) = !file.contains('/') && !file.contains("..")

    private fun <T> read(dir: File, json: String, parse: (String) -> T): List<T> =
        dir.listFiles { f -> f.isDirectory && !f.name.endsWith(PART) }.orEmpty()
            .mapNotNull { folder -> File(folder, json).takeIf { it.exists() }?.let { parse(it.readText(Charsets.UTF_8)) } }

    /**
     * A scene, a lot, or both, made of [files] (a file's name to its bytes, as [unzip] gives them):
     * a `scene.json`, a `lot.json`, the images they name with their companions; whatever they do
     * not name is left out. An id the library has already is refused unless [replace]. Both are
     * checked before either is written.
     *
     * @throws BackgroundRefused saying why: no description, one that does not read, an image missing or of another size, an id taken ([Exists])
     */
    fun import(files: Map<String, ByteArray>, replace: Boolean, words: (String) -> String): Imported {
        val byName = files.mapKeys { it.key.substringAfterLast('/') }
        val scene = byName[BackgroundSpecs.SCENE_JSON]?.let { BackgroundSpecs.scene(it.toString(Charsets.UTF_8), words) }
        val lot = byName[BackgroundSpecs.LOT_JSON]?.let { BackgroundSpecs.lot(it.toString(Charsets.UTF_8), words) }
        if (scene == null && lot == null) throw BackgroundRefused(words("background_error_nothing"))
        val sceneFiles = scene?.let { BackgroundSpecs.check(it, byName, words) }
        val lotFiles = lot?.let { BackgroundSpecs.check(it, byName, words) }
        if (!replace) {
            scene?.let { if (File(scenes, it.id).exists()) throw Exists(it.id, words("background_error_scene_exists").format(it.id)) }
            lot?.let { if (File(lots, it.id).exists()) throw Exists(it.id, words("background_error_lot_exists").format(it.id)) }
        }
        if (scene != null) write(scenes, scene.id, sceneFiles!! + (BackgroundSpecs.SCENE_JSON to byName.getValue(BackgroundSpecs.SCENE_JSON)))
        if (lot != null) write(lots, lot.id, lotFiles!! + (BackgroundSpecs.LOT_JSON to byName.getValue(BackgroundSpecs.LOT_JSON)))
        return Imported(scene, lot)
    }

    /** The files of the scene [id] as they would travel in a backup: its scene.json and its images, by name. */
    fun sceneFiles(id: String): Map<String, ByteArray> = File(scenes, id).listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.readBytes() }

    /** The files of the lot [id] as they would travel in a backup. */
    fun lotFiles(id: String): Map<String, ByteArray> = File(lots, id).listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.readBytes() }

    /** The scene [id] deleted, its folder gone. */
    fun deleteScene(id: String) { File(scenes, id).deleteRecursively() }

    /** The lot [id] deleted, its folder gone. */
    fun deleteLot(id: String) { File(lots, id).deleteRecursively() }

    /** [files] written into `<dir>/<id>.part`, then swapped in for `<dir>/<id>` whole. */
    private fun write(dir: File, id: String, files: Map<String, ByteArray>) {
        dir.mkdirs()
        val partial = File(dir, "$id$PART")
        partial.deleteRecursively()
        partial.mkdirs()
        files.forEach { (name, bytes) -> File(partial, name).writeBytes(bytes) }
        val target = File(dir, id)
        target.deleteRecursively()
        check(partial.renameTo(target)) { "The background $id could not be swapped in" }
    }

    companion object {
        /** The library's folder under the app's files. */
        const val FOLDER = "backgrounds"
        private const val SCENES = "scenes"
        private const val LOTS = "lots"
        private const val PART = ".part"

        /**
         * The files of a `.zip`, by their path inside it: its PNGs, its `scene.json` and its
         * `lot.json`, anything else left out, as is a path that climbs out of the archive.
         */
        fun unzip(zip: java.io.InputStream): Map<String, ByteArray> {
            val out = linkedMapOf<String, ByteArray>()
            ZipInputStream(zip).use { stream ->
                while (true) {
                    val entry = stream.nextEntry ?: break
                    val path = entry.name
                    val name = path.substringAfterLast('/')
                    if (entry.isDirectory || path.contains("..") || name.startsWith(".")) continue
                    if (name.endsWith(PictureFiles.PNG, ignoreCase = true) || name == BackgroundSpecs.SCENE_JSON || name == BackgroundSpecs.LOT_JSON) out[path] = stream.readBytes()
                }
            }
            return out
        }
    }
}

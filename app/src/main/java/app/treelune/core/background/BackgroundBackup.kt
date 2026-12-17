package app.treelune.core.background

import app.treelune.core.database.AppDatabase
import app.treelune.core.icons.PictureFiles
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The backgrounds in a backup (docs/DATA.md, « Export/import format »): each owner's background
 * and its state under `backgrounds` and `background_states`, as their rows; the library under
 * `background_library`, each scene or lot its description as text and the names of its images
 * with their hash, the images themselves entries of the zip, `backgrounds/<kind>/<id>/<file>`.
 * A backup restored replaces the library with its own; one from before the backgrounds, which
 * says nothing of them, leaves the library.
 */
object BackgroundBackup {

    const val ROWS = "backgrounds"
    const val STATES = "background_states"
    const val LIBRARY = "background_library"

    /** The images of the library, in the zip. */
    const val ZIP_DIR = "backgrounds/"

    private const val SCENE = "scene"
    private const val LOT = "lot"

    /** Every background and every state, as their rows. */
    suspend fun rows(database: AppDatabase): Pair<JSONArray, JSONArray> {
        val dao = database.backgroundDao()
        val rows = JSONArray(dao.getAll().map { JSONObject().put("owner", it.owner).put("background", it.background).put("updated_at", it.updatedAt) })
        val states = JSONArray(dao.getAll().mapNotNull { dao.state(it.owner) }.map { JSONObject().put("owner", it.owner).put("state", it.state) })
        return rows to states
    }

    /** What an entry of [LIBRARY] is named by beside the others, a scene and a lot of one id told apart: `scene/<id>`, `lot/<id>`. */
    fun key(entry: JSONObject): String = "${entry.getString("kind")}/${entry.getString("id")}"

    /** The name an entry of [LIBRARY] gives itself in its description, its id without one. */
    fun nameOf(entry: JSONObject): String =
        entry.optJSONObject("files")?.optString(if (entry.getString("kind") == SCENE) BackgroundSpecs.SCENE_JSON else BackgroundSpecs.LOT_JSON)?.takeIf { it.isNotEmpty() }
            ?.let { JSONObject(it).optString("name") }?.takeIf { it.isNotBlank() } ?: entry.getString("id")

    /** For each of [entries] the [library] holds too, by its [key], whether its files are the same. */
    fun held(entries: JSONArray?, library: BackgroundLibrary, words: (String) -> String): Map<String, Boolean> {
        fun files(entry: JSONObject) = listOf("files", "pictures").map { k -> entry.optJSONObject(k)?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } }.orEmpty() }
        val own = library(library, words).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.associateBy { key(it) }
        return (0 until (entries?.length() ?: 0)).map { entries!!.getJSONObject(it) }
            .mapNotNull { entry -> own[key(entry)]?.let { key(entry) to (files(it) == files(entry)) } }.toMap()
    }

    /** The rows a part keeps: those of the owners [kept] accepts. */
    fun cut(rows: JSONArray?, kept: (String) -> Boolean): JSONArray =
        JSONArray((0 until (rows?.length() ?: 0)).map { rows!!.getJSONObject(it) }.filter { kept(it.getString("owner")) })

    /** The scenes and lots of [library] as a backup holds them, only those [keep] accepts (all by default). */
    fun library(library: BackgroundLibrary, words: (String) -> String, keep: (kind: String, id: String) -> Boolean = { _, _ -> true }): JSONArray {
        fun entry(kind: String, id: String, files: Map<String, ByteArray>): JSONObject {
            val (pictures, texts) = files.entries.partition { it.key.endsWith(PictureFiles.PNG, ignoreCase = true) }
            return JSONObject().put("kind", kind).put("id", id)
                .put("files", JSONObject(texts.associate { it.key to it.value.toString(Charsets.UTF_8) }))
                .put("pictures", JSONObject(pictures.associate { it.key to sha256(it.value) }))
        }
        return JSONArray(library.scenes(words).filter { keep(SCENE, it.id) }.map { entry(SCENE, it.id, library.sceneFiles(it.id)) } +
            library.lots(words).filter { keep(LOT, it.id) }.map { entry(LOT, it.id, library.lotFiles(it.id)) })
    }

    /** The scenes and lots the backgrounds of [rows] use, as `scene`/`lot` with their id. */
    fun used(rows: JSONArray): Set<Pair<String, String>> = (0 until rows.length()).flatMap { i ->
        val background = BackgroundJson.read(JSONObject(rows.getJSONObject(i).getString("background")))
        listOfNotNull(background.scene?.let { SCENE to it }) + background.pieces.map { LOT to it.lot }
    }.toSet()

    /** The images [entries] name, each its zip entry's path and the file in [library]. */
    fun pictures(entries: JSONArray?, library: BackgroundLibrary): List<Pair<String, File?>> =
        (0 until (entries?.length() ?: 0)).map { entries!!.getJSONObject(it) }.flatMap { e ->
            val kind = e.getString("kind")
            val id = e.getString("id")
            e.optJSONObject("pictures")?.keys()?.asSequence()?.map { name ->
                "$ZIP_DIR$kind/$id/$name" to (if (kind == SCENE) library.sceneFile(id, name) else library.lotFile(id, name))
            }?.toList().orEmpty()
        }

    /** Where the images of a backup's library wait while it is imported. */
    fun importDir(filesDir: File): File = File(filesDir, "${BackgroundLibrary.FOLDER}.import")

    /** An entry of a backup's zip named [name], set aside in [importDir]; false for one not of the library. */
    fun stage(name: String, filesDir: File, input: java.io.InputStream): Boolean {
        if (!name.startsWith(ZIP_DIR)) return false
        val parts = name.removePrefix(ZIP_DIR).split('/')
        require(parts.size == 3 && parts[0] in setOf(SCENE, LOT) && parts[1].isNotEmpty() && BackgroundSpecs.keyOf(parts[1]) == parts[1] &&
            parts[2].endsWith(PictureFiles.PNG, ignoreCase = true) && !parts[2].contains("..")) { "Unexpected entry in the backup: $name" }
        val target = File(File(File(importDir(filesDir), parts[0]), parts[1]).apply { mkdirs() }, parts[2])
        target.outputStream().use { input.copyTo(it) }
        return true
    }

    /** The first image the library of [data] names that its zip did not hold, null when none is missing. */
    fun missing(entries: JSONArray?, filesDir: File): String? =
        (0 until (entries?.length() ?: 0)).map { entries!!.getJSONObject(it) }.firstNotNullOfOrNull { e ->
            e.optJSONObject("pictures")?.keys()?.asSequence()?.firstOrNull { !File(File(File(importDir(filesDir), e.getString("kind")), e.getString("id")), it).exists() }
                ?.let { "${e.getString("id")}/$it" }
        }

    /** A row of [ROWS] as its entity. */
    fun entity(row: JSONObject): BackgroundEntity = BackgroundEntity(row.getString("owner"), row.getString("background"), row.getLong("updated_at"))

    /** The states of [data] written in the app, as they are (a restoration); its backgrounds are written by the restoration itself, which may write a covered table. */
    suspend fun insertStates(database: AppDatabase, data: JSONObject) {
        val dao = database.backgroundDao()
        data.optJSONArray(STATES)?.let { rows ->
            for (i in 0 until rows.length()) rows.getJSONObject(i).let { dao.putState(BackgroundStateEntity(it.getString("owner"), it.getString("state"))) }
        }
    }

    /**
     * The scenes and lots of [entries] written into [library], their images from [importDir], each
     * replacing the one of its id when [replace] holds for it, kept otherwise; with [only], those
     * the library holds and [entries] does not are deleted.
     */
    fun restore(entries: JSONArray?, library: BackgroundLibrary, filesDir: File, words: (String) -> String, only: Boolean, replace: (kind: String, id: String) -> Boolean) {
        entries ?: return
        val given = (0 until entries.length()).map { entries.getJSONObject(it) }
        if (only) {
            val kept = given.map { it.getString("kind") to it.getString("id") }.toSet()
            library.scenes(words).filter { SCENE to it.id !in kept }.forEach { library.deleteScene(it.id) }
            library.lots(words).filter { LOT to it.id !in kept }.forEach { library.deleteLot(it.id) }
        }
        val haveScenes = library.scenes(words).map { it.id }.toSet()
        val haveLots = library.lots(words).map { it.id }.toSet()
        given.forEach { e ->
            val kind = e.getString("kind")
            val id = e.getString("id")
            if ((if (kind == SCENE) id in haveScenes else id in haveLots) && !replace(kind, id)) return@forEach
            val texts = e.optJSONObject("files")?.let { o -> o.keys().asSequence().associateWith { o.getString(it).toByteArray(Charsets.UTF_8) } }.orEmpty()
            val images = e.optJSONObject("pictures")?.keys()?.asSequence()?.associateWith { File(File(File(importDir(filesDir), kind), id), it).readBytes() }.orEmpty()
            library.import(texts + images, replace = true, words)
        }
    }

    private fun sha256(bytes: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

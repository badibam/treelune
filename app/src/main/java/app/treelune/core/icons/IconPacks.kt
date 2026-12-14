package app.treelune.core.icons

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * The packs of icons the user imported (docs/reference.md, « Icons »): each in its folder of
 * [root] named by its id, its SVGs, its PNGs (PictureFiles) and its pack.json, in the form of the
 * built-in one (assets/icons/lucide). Every write is read as the app will read it (IconIndex.parse) before a
 * file of it is written, then goes to a folder beside the pack's, swapped in whole: a refused or
 * interrupted write leaves the pack as it was. Holds no Android type: [root] is given, and what
 * reads a PNG, [codec].
 */
class IconPacks(private val root: File, private val codec: PictureCodec) {

    /** A file of an import refused, and why in words. */
    data class Refusal(val file: String, val reason: String)

    /** What an import gave: the pack written, and the files refused, each said. */
    data class Imported(val pack: IconIndex.Pack, val refused: List<Refusal>)

    /** Why a write of a pack is refused, in words. */
    open class Refused(message: String) : IllegalArgumentException(message)

    /** An import refused because the app has the pack [id] already: it may be asked again with `replace`. */
    class Exists(val id: String, message: String) : Refused(message)

    /** Every pack imported, by its id's order of creation (its folder's date), each as its pack.json says. */
    fun all(): List<IconIndex> = folders()
        .sortedBy { it.lastModified() }
        .mapNotNull { dir -> File(dir, PACK_JSON).takeIf { it.exists() }?.let { IconIndex.parse(it.readText(Charsets.UTF_8)) } }

    /** The SVG of the icon [name] of [packId], null when it has none. */
    fun svg(packId: String, name: String): String? = File(File(root, packId), "$name.svg").takeIf { it.exists() }?.readText(Charsets.UTF_8)

    /** The files of the icon [name] of [packId] in its own colours, by their role; none for a drawing in one ink. */
    fun pictures(packId: String, name: String): Map<PictureFiles.Role, File> =
        PictureFiles.Role.entries.associateWith { File(File(root, packId), PictureFiles.fileName(name, it)) }.filterValues { it.exists() }

    /** An icon's files read: what they are stored as, by name, and what its pack's defaults are told from. */
    private class Read(val files: Map<String, ByteArray>, val shape: IconShape?, val pixel: Int?)

    /**
     * The icons of [files] (a file's name to its bytes), by name: an SVG is one (IconShape), the
     * PNGs of a name are one together (PictureFiles), joined to those [held] gives of it when its
     * picture is not among them. [declared] gives the side a pack says a picture is drawn in. What
     * is no icon is added to [refused], said; an SVG and a PNG of one name, the PNG.
     */
    private fun icons(files: Map<String, ByteArray>, refused: MutableList<Refusal>, text: (String) -> String,
                      declared: (String) -> Int? = { null }, held: (String) -> Map<PictureFiles.Role, ByteArray> = { emptyMap() }): Map<String, Read> {
        val read = sortedMapOf<String, Read>()
        files.filterKeys { it.endsWith(SVG, ignoreCase = true) }.toSortedMap().forEach { (file, svg) ->
            val iconName = keyOf(file.substringAfterLast('/').substringBeforeLast('.'))
            if (iconName.isEmpty()) { refused += Refusal(file, text("icon_pack_error_name")); return@forEach }
            try {
                read[iconName] = Read(mapOf("$iconName$SVG" to svg), IconShape.parse(svg.toString(Charsets.UTF_8), text), null)
            } catch (e: IconShape.Refused) {
                refused += Refusal(file, e.message ?: "")
            }
        }
        val pictures = files.entries.mapNotNull { (file, bytes) -> PictureFiles.roleOf(file)?.let { (name, role) -> Triple(file, keyOf(name) to role, bytes) } }
        pictures.groupBy { it.second.first }.toSortedMap().forEach { (iconName, group) ->
            // Told by its picture's file, or the first of it there is
            val file = (group.firstOrNull { it.second.second == PictureFiles.Role.PICTURE } ?: group.first()).first
            if (iconName.isEmpty()) { refused += Refusal(file, text("icon_pack_error_name")); return@forEach }
            if (iconName in read) { refused += Refusal(file, text("icon_pack_error_twice").format(iconName)); return@forEach }
            val given = group.associate { it.second.second to it.third }
            try {
                val ready = PictureFiles.ready(if (PictureFiles.Role.PICTURE in given) given else held(iconName) + given, declared(iconName), codec, text)
                read[iconName] = Read(ready.files.mapKeys { PictureFiles.fileName(iconName, it.key) }, null, ready.pixel)
            } catch (e: IconShape.Refused) {
                refused += Refusal(file, e.message ?: "")
            }
        }
        return read
    }

    /**
     * A pack made of [files] (a file's name to its bytes, SVGs, PNGs, a pack.json among them or
     * not), named [name] when no pack.json names it. Its id is its pack.json's, or one drawn at
     * random; an id the app already has is refused unless [replace]. Each icon read ([icons]),
     * those refused said, never written; without `restyle` in the pack.json, a pack of strokes
     * alone and of pictures that are no drawing in pixels is restyled, any other not; without
     * `pixel`, a pack whose icons are all whole pixels on one grid is a pixel pack of that grid.
     *
     * @throws Refused when nothing of it is an icon, its pack.json does not read, or its id is taken ([Exists])
     */
    fun import(files: Map<String, ByteArray>, name: String?, replace: Boolean, text: (String) -> String): Imported {
        val declared = files.entries.firstOrNull { it.key.substringAfterLast('/') == PACK_JSON }?.value?.let { declared(it.toString(Charsets.UTF_8), text) }
        val id = declared?.optString("id")?.let { keyOf(it) }?.takeIf { it.isNotEmpty() } ?: randomId()
        if (id == IconIndex.LUCIDE) throw Refused(text("icon_pack_error_lucide"))
        if (File(root, id).exists() && !replace) throw Exists(id, text("icon_pack_error_exists").format(id))
        val described = declared?.optJSONArray("icons")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.associateBy { it.optString("name") } }.orEmpty()
        val packPixel = declared?.optInt("pixel", 0)?.takeIf { it > 0 }
        val refused = mutableListOf<Refusal>()
        val read = icons(files, refused, text, declared = { described[it]?.optInt("pixel", 0)?.takeIf { side -> side > 0 } ?: packPixel })
        if (read.isEmpty()) throw Refused(text("icon_pack_error_empty"))
        val shapes = read.values.mapNotNull { it.shape }
        val pictures = read.values.filter { it.shape == null }
        val pixel = packPixel ?: (listOfNotNull(shapes.takeIf { it.isNotEmpty() }?.let { pixelGrid(it) ?: 0 }) + pictures.map { it.pixel ?: 0 })
            .distinct().singleOrNull()?.takeIf { it > 0 }
        val index = JSONObject()
            .put("id", id)
            .put("name", declared?.optString("name")?.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() } ?: id)
            .put("credit", declared?.optString("credit").orEmpty())
            .put("restyle", if (declared?.has("restyle") == true) declared.optBoolean("restyle") else shapes.all { strokesOnly(it) } && pictures.all { it.pixel == null })
            .apply { pixel?.let { put("pixel", it) } }
            .put("icons", JSONArray(read.map { (iconName, icon) ->
                val meta = described[iconName]
                JSONObject().put("name", iconName)
                    // Without words of its own, an icon is found by those of its name
                    .put("tags", meta?.optJSONArray("tags") ?: JSONArray(iconName.split('-').filter { it.isNotEmpty() }))
                    .put("categories", meta?.optJSONArray("categories") ?: JSONArray())
                    .apply { icon.pixel?.let { put("pixel", it) } }
            }))
            .put("categories", declared?.optJSONArray("categories") ?: JSONArray())
        val written = write(id, index, text) { dir -> read.values.forEach { icon -> icon.files.forEach { (file, bytes) -> File(dir, file).writeBytes(bytes) } } }
        return Imported(written.packs.single(), refused)
    }

    /** [packId] renamed [name]: its id, and so its icons' stored names, unchanged. */
    fun rename(packId: String, name: String, text: (String) -> String) = edit(packId, text) { it.put("name", name) }

    /** Whether every theme restyles [packId]'s icons. */
    fun setRestyle(packId: String, restyle: Boolean, text: (String) -> String) = edit(packId, text) { it.put("restyle", restyle) }

    /** [packId] without its icon [name]. @throws Refused for the pack's last icon: the pack is deleted instead */
    fun removeIcon(packId: String, name: String, text: (String) -> String) {
        val json = read(packId, text)
        val icons = json.getJSONArray("icons")
        val kept = JSONArray((0 until icons.length()).map { icons.getJSONObject(it) }.filter { it.optString("name") != name })
        if (kept.length() == 0) throw Refused(text("icon_pack_error_last"))
        write(packId, json.put("icons", kept), text, copyFrom = File(root, packId)) { dir -> deleteIcon(dir, name) }
    }

    /**
     * [files] added to [packId], an icon of a name it has replaced whole, unless they only complete
     * a picture it has (its dark version, its tinted part, its silhouette); the refused said.
     */
    fun addIcons(packId: String, files: Map<String, ByteArray>, text: (String) -> String): List<Refusal> {
        val json = read(packId, text)
        val icons = json.getJSONArray("icons")
        val byName = (0 until icons.length()).map { icons.getJSONObject(it) }.associateBy { it.optString("name") }.toMutableMap()
        val refused = mutableListOf<Refusal>()
        val added = icons(files, refused, text,
            declared = { byName[it]?.optInt("pixel", 0)?.takeIf { side -> side > 0 } },
            held = { name -> pictures(packId, name).mapValues { it.value.readBytes() } })
        if (added.isNotEmpty()) {
            added.forEach { (iconName, icon) ->
                val entry = byName.getOrPut(iconName) { JSONObject().put("name", iconName).put("tags", JSONArray(iconName.split('-'))).put("categories", JSONArray()) }
                entry.remove("pixel")
                icon.pixel?.let { entry.put("pixel", it) }
            }
            json.put("icons", JSONArray(byName.keys.sorted().map { byName.getValue(it) }))
            write(packId, json, text, copyFrom = File(root, packId)) { dir ->
                added.forEach { (iconName, icon) ->
                    deleteIcon(dir, iconName)
                    icon.files.forEach { (file, bytes) -> File(dir, file).writeBytes(bytes) }
                }
            }
        }
        return refused
    }

    /** Every file of the icon [name] deleted from [dir]. */
    private fun deleteIcon(dir: File, name: String) {
        File(dir, "$name$SVG").delete()
        PictureFiles.Role.entries.forEach { File(dir, PictureFiles.fileName(name, it)).delete() }
    }

    /** [packId] deleted, its folder gone. */
    fun delete(packId: String) {
        File(root, packId).deleteRecursively()
    }

    /** The files of [packId] as they would travel in an export: its pack.json, its SVGs and its PNGs, by name. */
    fun files(packId: String): Map<String, ByteArray> = File(root, packId).listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.readBytes() }

    private fun read(packId: String, text: (String) -> String): JSONObject =
        File(File(root, packId), PACK_JSON).takeIf { it.exists() }?.let { JSONObject(it.readText(Charsets.UTF_8)) }
            ?: throw Refused(text("icon_pack_error_unknown").format(packId))

    private fun edit(packId: String, text: (String) -> String, change: (JSONObject) -> Unit) {
        val json = read(packId, text).also(change)
        write(packId, json, text, copyFrom = File(root, packId)) { }
    }

    private fun folders(): List<File> = root.listFiles { f -> f.isDirectory && !f.name.endsWith(PART) }.orEmpty().toList()

    /** A category as IconIndex.parse reads it: an object with its id. */
    private fun isCategory(value: Any?): Boolean = (value as? JSONObject)?.optString("id").orEmpty().isNotEmpty()

    private fun wellFormed(categories: Any): Boolean = categories is JSONArray && (0 until categories.length()).all { isCategory(categories.opt(it)) }

    /** A pack.json as the one importing wrote it. @throws Refused when it is not JSON, or its categories are not of their form */
    private fun declared(json: String, text: (String) -> String): JSONObject {
        val root = try { JSONObject(json) } catch (e: JSONException) { throw Refused(text("icon_pack_error_json").format(e.message)) }
        val categories = root.opt("categories") ?: return root
        if (!wellFormed(categories)) throw Refused(text("icon_pack_error_categories"))
        return root
    }

    /**
     * [packId]'s folder written beside it by [fill] (from a copy of [copyFrom]) with [index] as its
     * pack.json, then swapped in whole; what [index] reads as.
     *
     * @throws Refused when [index] does not read, nothing written
     */
    private fun write(packId: String, index: JSONObject, text: (String) -> String, copyFrom: File? = null, fill: (File) -> Unit): IconIndex {
        val json = index.toString(2)
        val read = try { IconIndex.parse(json) } catch (e: JSONException) { throw Refused(text("icon_pack_error_json").format(e.message)) }
        root.mkdirs()
        val partial = File(root, "$packId$PART")
        partial.deleteRecursively()
        if (copyFrom != null && copyFrom.exists()) copyFrom.copyRecursively(partial) else partial.mkdirs()
        fill(partial)
        File(partial, PACK_JSON).writeText(json, Charsets.UTF_8)
        val target = File(root, packId)
        target.deleteRecursively()
        check(partial.renameTo(target)) { "The pack $packId could not be swapped in" }
        return read
    }

    companion object {
        const val PACK_JSON = "pack.json"
        private const val SVG = ".svg"
        private const val PART = ".part"

        /** A name as an icon's or a pack's key: lower case, every run of other characters a hyphen, as Lucide names its icons. */
        fun keyOf(name: String): String = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

        private fun randomId(): String = "pack-" + java.util.UUID.randomUUID().toString().take(8)

        /** Whether [shape] is strokes alone, of one opacity: the even line every theme is built to restyle. */
        fun strokesOnly(shape: IconShape): Boolean = shape.layers.all { !it.filled && it.stroke != null && it.opacity == 1f }

        /**
         * The pixel grid [shapes] are all drawn on, null when one is not: filled shapes alone, no
         * curve, every edge horizontal or vertical on a whole number of a view box of the same
         * whole side.
         */
        fun pixelGrid(shapes: List<IconShape>): Int? {
            val side = shapes.firstOrNull()?.side ?: return null
            if (side != Math.rint(side.toDouble()).toFloat() || shapes.any { it.side != side || it.left != 0f || it.top != 0f }) return null
            return side.toInt().takeIf { shapes.all { shape -> shape.layers.all { it.filled && it.stroke == null && onGrid(it.pathData) } } }
        }

        /** Whether [data] draws only whole, axis-aligned edges. */
        private fun onGrid(data: String): Boolean {
            val tokens = data.split(' ', ',').filter { it.isNotEmpty() }
                // A command written against its first number (« M8,8 ») stands alone
                .flatMap { if (it.length > 1 && it[0].isLetter()) listOf(it.substring(0, 1), it.substring(1)) else listOf(it) }
            var x = 0f; var y = 0f; var startX = 0f; var startY = 0f
            var i = 0
            var command = 'M'
            fun whole(v: Float) = v == Math.rint(v.toDouble()).toFloat()
            while (i < tokens.size) {
                val t = tokens[i]
                if (t.length == 1 && t[0].isLetter()) { command = t[0]; i++; if (command.lowercaseChar() == 'z') { x = startX; y = startY }; continue }
                when (command) {
                    'M', 'm', 'L', 'l' -> {
                        val nx = tokens[i].toFloat() + if (command.isLowerCase()) x else 0f
                        val ny = tokens[i + 1].toFloat() + if (command.isLowerCase()) y else 0f
                        if (command.lowercaseChar() == 'l' && nx != x && ny != y) return false
                        if (command.lowercaseChar() == 'm') { startX = nx; startY = ny; command = if (command == 'm') 'l' else 'L' }
                        x = nx; y = ny; i += 2
                    }
                    'H', 'h' -> { x = tokens[i].toFloat() + if (command == 'h') x else 0f; i++ }
                    'V', 'v' -> { y = tokens[i].toFloat() + if (command == 'v') y else 0f; i++ }
                    else -> return false
                }
                if (!whole(x) || !whole(y)) return false
            }
            return true
        }

        /** Whether an import reads the file [name]: an SVG, a PNG, a pack.json. */
        private fun isRead(name: String): Boolean =
            name.endsWith(SVG, ignoreCase = true) || name.endsWith(PictureFiles.PNG, ignoreCase = true) || name.substringAfterLast('/') == PACK_JSON

        /**
         * The files of a `.zip`, by their path inside it: its SVGs, its PNGs and its pack.json,
         * anything else left out. A path that climbs out of the archive is left out too.
         */
        fun unzip(zip: java.io.InputStream): Map<String, ByteArray> {
            val out = linkedMapOf<String, ByteArray>()
            ZipInputStream(zip).use { stream ->
                while (true) {
                    val entry = stream.nextEntry ?: break
                    val path = entry.name
                    if (entry.isDirectory || path.contains("..") || path.substringAfterLast('/').startsWith(".")) continue
                    if (isRead(path)) out[path] = stream.readBytes()
                }
            }
            return out
        }
    }
}

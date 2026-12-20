package app.treelune.core.icons

/** Reads a picture's file into its pixels and writes them back: Android's on the phone (AndroidPictureCodec), another in a test. */
interface PictureCodec {
    /** The pixels of the PNG [bytes], one in [sample] kept each way; null when it does not read. */
    fun decode(bytes: ByteArray, sample: Int = 1): Pixels?

    /** [pixels] as a PNG. */
    fun encode(pixels: Pixels): ByteArray
}

/**
 * The files of an icon in its own colours (docs/ICON_PACK.md): `hut.png` the picture, and beside
 * it, each optional, `hut.dark.png` its version for the dark mode, `hut.tint.png` the part that
 * takes the colour set for the zone or the tool, `hut.dark.tint.png` that of the dark version
 * (`hut.tint.png` otherwise, the rule of every image: docs/BACKGROUNDS.md), `hut.mono.png` its silhouette.
 */
object PictureFiles {

    /** What a file of an icon is, by the suffix of its name; the picture itself has none. */
    enum class Role(val suffix: String) { PICTURE(""), DARK(".dark"), TINT(".tint"), DARK_TINT(".dark.tint"), MONO(".mono") }

    const val PNG = ".png"

    /** The largest side a picture is kept at. */
    const val MAX_SIDE = 512

    /** The largest side of a file read at all, and the one past which fewer of its pixels are read. */
    private const val MAX_FILE_SIDE = 8192
    private const val MAX_READ_SIDE = 2048

    /** The fewest pixels across a drawing has: fewer squares than that are a plain picture's flat areas. */
    private const val LEAST_DRAWN = 8

    /** A file's name as its icon's and its role; null when it is not a PNG. */
    fun roleOf(file: String): Pair<String, Role>? {
        val name = file.substringAfterLast('/')
        if (!name.endsWith(PNG, ignoreCase = true)) return null
        val stem = name.dropLast(PNG.length)
        // The longest suffix first: `hut.dark.tint` is the dark tinted part, not a tinted part of `hut.dark`
        val role = Role.entries.filter { it != Role.PICTURE && stem.endsWith(it.suffix, ignoreCase = true) }.maxByOrNull { it.suffix.length } ?: Role.PICTURE
        return stem.dropLast(role.suffix.length) to role
    }

    /** The name the file of [role] of the icon [name] is stored under. */
    fun fileName(name: String, role: Role): String = "$name${role.suffix}$PNG"

    /** Whether [file] is a name a pack stores a picture under: what a backup may hold, nothing that leaves the folder. */
    fun isStored(file: String): Boolean = STORED.matches(file)
    private val STORED = Regex("[a-z0-9-]+(\\.(dark|tint|dark\\.tint|mono))?\\.png")

    /** An icon's files as they are stored, and the side of its drawing when it is one in pixels. */
    class Ready(val files: Map<Role, ByteArray>, val pixel: Int?)

    /**
     * [files] of one icon made ready to store: read, of one size, a drawing in pixels that its file
     * enlarges brought back to its own pixels, any other picture larger than [MAX_SIDE] brought down
     * to it; files that ask for none of it kept as they came, byte for byte. [declared], the side of
     * a drawing in pixels its pack says it is.
     *
     * @throws IconShape.Refused saying why: no picture, not a PNG, sizes that differ, nothing drawn, too large a drawing
     */
    fun ready(files: Map<Role, ByteArray>, declared: Int?, codec: PictureCodec, text: (String) -> String): Ready {
        if (Role.PICTURE !in files) throw IconShape.Refused(text("icon_refused_no_picture"))
        val sizes = files.mapValues { (role, bytes) -> size(bytes) ?: throw IconShape.Refused(text("icon_refused_not_png").format(name(role))) }
        val (w, h) = sizes.getValue(Role.PICTURE)
        sizes.entries.firstOrNull { it.value != w to h }?.let { (role, other) ->
            throw IconShape.Refused(text("icon_refused_sizes").format(name(role), other.first, other.second, w, h))
        }
        if (maxOf(w, h) > MAX_FILE_SIDE) throw IconShape.Refused(text("icon_refused_too_large").format(maxOf(w, h), MAX_FILE_SIDE))
        var sample = 1
        while (maxOf(w, h) / sample > MAX_READ_SIDE) sample *= 2
        val pixels = files.mapValues { (role, bytes) -> codec.decode(bytes, sample) ?: throw IconShape.Refused(text("icon_refused_not_png").format(name(role))) }
        val picture = pixels.getValue(Role.PICTURE)
        if (picture.empty) throw IconShape.Refused(text("icon_refused_empty"))
        val square = (picture.side / LEAST_DRAWN downTo 2).firstOrNull { n -> pixels.values.all { it.madeOf(n) } } ?: 1
        val drawn = picture.side / square
        val inPixels = square > 1 || picture.drawnInPixels || declared == picture.side
        if (inPixels && drawn > MAX_SIDE) throw IconShape.Refused(text("icon_refused_too_large").format(drawn, MAX_SIDE))
        val fitted = when {
            square > 1 -> pixels.mapValues { it.value.oneOf(square) }
            !inPixels && picture.side > MAX_SIDE -> pixels.mapValues { it.value.resized(MAX_SIDE) }
            sample > 1 -> pixels
            else -> return Ready(files, if (inPixels) drawn else null)
        }
        return Ready(fitted.mapValues { codec.encode(it.value) }, if (inPixels) drawn else null)
    }

    private fun name(role: Role) = "${role.suffix}$PNG"

    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** The width and height the head of the PNG [bytes] says; null when it is no PNG. */
    fun size(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 24 || SIGNATURE.indices.any { bytes[it] != SIGNATURE[it] }) return null
        fun int(at: Int) = (0 until 4).fold(0) { v, i -> (v shl 8) or (bytes[at + i].toInt() and 255) }
        return (int(16) to int(20)).takeIf { it.first > 0 && it.second > 0 }
    }
}

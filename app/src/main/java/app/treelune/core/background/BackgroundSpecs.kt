package app.treelune.core.background

import app.treelune.core.icons.PictureFiles
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Why a scene or a lot of decorations is refused, in words. */
open class BackgroundRefused(message: String) : IllegalArgumentException(message)

/** How the pixels of a scene or a lot are drawn: kept sharp, each a square of whole screen pixels, or smoothed. */
enum class Render(val stored: String) {
    PIXELS("pixels"), SMOOTH("smooth");

    companion object {
        fun of(stored: String?): Render? = entries.firstOrNull { it.stored == stored }
    }
}

/**
 * What can change in a background: a closed list of named values (« time: day · night »). Its
 * weights are set, never a layer's. [start] is the value a tile that takes it shows first.
 */
data class Dimension(val name: String, val values: List<String>, val start: String)

/**
 * An image of a layer or a piece, shown when each dimension it names is at one of the values it
 * gives: `{"file": "landscape-1.png", "when": {"time": "day", "season": "summer"}}`. A dimension it
 * does not name does not concern it. Beside its file, three optional companions: `X.dark.png` for
 * the dark mode, `X.tint.png` the part that takes the zone's or the tool's colour, `X.dark.tint.png`
 * that of the dark one (`X.tint.png` otherwise).
 */
data class Shown(val file: String, val conditions: Map<String, String>)

/** A rectangle, in a scene's pixels. */
data class Rect(val x: Int, val y: Int, val width: Int, val height: Int)

/**
 * A layer of a scene: its name, its images, and when they move, the number of steps of their sheet
 * (side by side, each [place]'s size) and how many are shown each second. Without [place], it
 * covers the whole scene.
 */
data class Layer(val name: String, val place: Rect?, val frames: Int, val fps: Float, val images: List<Shown>)

/**
 * A scene (docs/design/tile-background.md, « Les couches »): its layers from the back to the front,
 * the dimensions they follow, its size in its own pixels, how many of them make a cell of the
 * tiles' grid ([cell]), how its pixels are drawn. [contentAbove] names the layer the tile's content
 * comes right above, the content in front of every layer without it. [description], what it shows
 * and where, in its author's words, for the AI, which does not see it.
 */
data class Scene(
    val id: String,
    val name: String,
    val credit: String,
    val width: Int,
    val height: Int,
    val cell: Int,
    val render: Render,
    val dimensions: List<Dimension>,
    val layers: List<Layer>,
    val contentAbove: String?,
    val description: String? = null
)

/** The five kinds of pieces of decoration, each placed its own way. */
enum class PieceKind(val stored: String) {
    /** In a corner of the tile, one drawing per corner it offers. */
    CORNER("corner"),
    /** Along an edge, at a place along it, one drawing per edge it offers. */
    EDGE("edge"),
    /** Anywhere, by its place in x and in y. */
    FREE("free"),
    /** Along a whole edge, its middle repeated, its ends optional. */
    FRIEZE("frieze"),
    /** A pattern repeated over the whole surface. */
    AMBIANCE("ambiance");

    companion object {
        fun of(stored: String?): PieceKind? = entries.firstOrNull { it.stored == stored }
    }
}

/** Where a piece of a corner, an edge or a frieze stands. */
enum class Spot(val stored: String, val corner: Boolean) {
    TOP_LEFT("top_left", true), TOP_RIGHT("top_right", true), BOTTOM_LEFT("bottom_left", true), BOTTOM_RIGHT("bottom_right", true),
    TOP("top", false), RIGHT("right", false), BOTTOM("bottom", false), LEFT("left", false);

    /** Whether an edge runs across, a place along it then being an x. */
    val across: Boolean get() = this == TOP || this == BOTTOM

    companion object {
        fun of(stored: String?): Spot? = entries.firstOrNull { it.stored == stored }
    }
}

/** The part of a frieze an image is: its ends drawn once, its middle repeated. */
enum class FriezePart(val stored: String) {
    START("start"), MIDDLE("middle"), END("end");

    companion object {
        fun of(stored: String?): FriezePart? = entries.firstOrNull { it.stored == stored }
    }
}

/** An image of a piece: where it stands ([at], a corner or an edge; none for a free piece or an ambiance), the part of a frieze it is. */
data class PieceImage(val shown: Shown, val at: Spot?, val part: FriezePart?)

/**
 * A piece of a lot: its kind, its images, its sheet's steps and speed as a layer's, and where it
 * is put when placed: its place ([x], [y], in percent of the tile, a free piece's both, an edge's
 * the one along it) and its [zoom].
 */
data class PieceSpec(
    val name: String,
    val kind: PieceKind,
    val frames: Int,
    val fps: Float,
    val x: Double,
    val y: Double,
    val zoom: Double,
    val images: List<PieceImage>
) {
    /** The corners or edges it offers, a free piece's and an ambiance's none. */
    val spots: List<Spot> get() = images.mapNotNull { it.at }.distinct()
}

/**
 * A lot of decorations (« Halloween »): pieces placed one by one, the dimensions they follow, the
 * size of their pixels as a scene's ([cell]), what they show, in their author's words ([description]).
 */
data class Lot(
    val id: String,
    val name: String,
    val credit: String,
    val cell: Int,
    val render: Render,
    val dimensions: List<Dimension>,
    val pieces: List<PieceSpec>,
    val description: String? = null
)

/**
 * Reads a scene's `scene.json` and a lot's `lot.json`, and checks them against their images: every
 * file they name there, a PNG, of the size its layer or its piece gives, its companions of the same
 * size. Holds no Android type.
 */
object BackgroundSpecs {

    const val SCENE_JSON = "scene.json"
    const val LOT_JSON = "lot.json"

    /** The suffixes of an image's companions, beside its `.png`. */
    val COMPANIONS = listOf(".dark", ".tint", ".dark.tint")

    /** A name as a scene's, a lot's, a dimension's or a value's key: lower case, every run of other characters a hyphen. */
    fun keyOf(name: String): String = name.lowercase().replace(Regex("[^\\p{L}0-9]+"), "-").trim('-')

    /** The companion [suffix] of the image [file] (`boat.png`, `.dark` → `boat.dark.png`). */
    fun companion(file: String, suffix: String): String = file.dropLast(PictureFiles.PNG.length) + suffix + PictureFiles.PNG

    private fun json(text: String, file: String, words: (String) -> String): JSONObject =
        try { JSONObject(text) } catch (e: JSONException) { throw BackgroundRefused(words("background_error_json").format(file, e.message)) }

    private fun refuse(words: (String) -> String, key: String, vararg args: Any?): Nothing = throw BackgroundRefused(words(key).format(*args))

    private fun JSONObject.text(key: String): String? = optString(key).takeIf { has(key) && !isNull(key) && it.isNotBlank() }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

    /** The dimensions declared under `dimensions`, each with its values, its start the first one unless it names another. */
    private fun dimensions(root: JSONObject, words: (String) -> String): List<Dimension> {
        val array = root.optJSONArray("dimensions") ?: return emptyList()
        val read = array.objects().map { d ->
            val name = d.text("name") ?: refuse(words, "background_error_dimension_name")
            val values = d.optJSONArray("values")?.let { v -> (0 until v.length()).map { v.optString(it) } }.orEmpty().filter { it.isNotBlank() }
            if (values.isEmpty()) refuse(words, "background_error_dimension_values", name)
            if (values.distinct().size != values.size) refuse(words, "background_error_dimension_twice", name)
            val start = d.text("start") ?: values.first()
            if (start !in values) refuse(words, "background_error_dimension_start", name, start)
            Dimension(name, values, start)
        }
        read.groupBy { it.name }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { refuse(words, "background_error_dimension_declared_twice", it) }
        return read
    }

    /** An image under `images`, its `when` naming only declared dimensions, each at one of its values. */
    private fun shown(image: JSONObject, dimensions: List<Dimension>, owner: String, words: (String) -> String): Shown {
        val file = image.text("file") ?: refuse(words, "background_error_image_file", owner)
        if (!file.endsWith(PictureFiles.PNG, ignoreCase = true)) refuse(words, "background_error_image_png", file)
        val conditions = image.optJSONObject("when")?.let { w -> w.keys().asSequence().associateWith { w.optString(it) } }.orEmpty()
        conditions.forEach { (name, value) ->
            val dimension = dimensions.firstOrNull { it.name == name } ?: refuse(words, "background_error_image_dimension", file, name)
            if (value !in dimension.values) refuse(words, "background_error_image_value", file, name, value, dimension.values.joinToString(", "))
        }
        return Shown(file, conditions)
    }

    private fun frames(o: JSONObject, owner: String, words: (String) -> String): Pair<Int, Float> {
        val frames = o.optInt("frames", 1)
        val fps = o.optDouble("fps", if (frames > 1) 8.0 else 0.0).toFloat()
        if (frames < 1) refuse(words, "background_error_frames", owner)
        if (frames > 1 && fps <= 0f) refuse(words, "background_error_fps", owner)
        return frames to fps
    }

    private fun render(root: JSONObject, words: (String) -> String): Render {
        val stored = root.text("render") ?: return Render.SMOOTH
        return Render.of(stored) ?: refuse(words, "background_error_render", stored)
    }

    private fun cell(root: JSONObject, words: (String) -> String): Int =
        root.optInt("cell", 0).takeIf { it > 0 } ?: refuse(words, "background_error_cell")

    /** A scene's `scene.json`, read and checked in itself; its images, by [check]. @throws BackgroundRefused saying why */
    fun scene(text: String, words: (String) -> String): Scene {
        val root = json(text, SCENE_JSON, words)
        val id = root.text("id")?.let { keyOf(it) }?.takeIf { it.isNotEmpty() } ?: refuse(words, "background_error_id", SCENE_JSON)
        val size = root.optJSONArray("size")
        val width = size?.optInt(0, 0) ?: 0
        val height = size?.optInt(1, 0) ?: 0
        if (width <= 0 || height <= 0) refuse(words, "background_error_scene_size")
        val dimensions = dimensions(root, words)
        val layers = (root.optJSONArray("layers") ?: JSONArray()).objects().map { l ->
            val name = l.text("name") ?: refuse(words, "background_error_layer_name")
            val place = l.optJSONArray("place")?.let { p ->
                if (p.length() != 4) refuse(words, "background_error_layer_place", name)
                Rect(p.optInt(0), p.optInt(1), p.optInt(2), p.optInt(3)).also { if (it.width <= 0 || it.height <= 0) refuse(words, "background_error_layer_place", name) }
            }
            val (frames, fps) = frames(l, name, words)
            val images = (l.optJSONArray("images") ?: JSONArray()).objects().map { shown(it, dimensions, name, words) }
            if (images.isEmpty()) refuse(words, "background_error_layer_images", name)
            Layer(name, place, frames, fps, images)
        }
        if (layers.isEmpty()) refuse(words, "background_error_scene_layers")
        layers.groupBy { it.name }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { refuse(words, "background_error_layer_twice", it) }
        val contentAbove = root.text("content_above")
        if (contentAbove != null && layers.none { it.name == contentAbove }) refuse(words, "background_error_content_above", contentAbove)
        return Scene(id, root.text("name") ?: id, root.optString("credit"), width, height, cell(root, words), render(root, words), dimensions, layers, contentAbove, root.text("description"))
    }

    /** A lot's `lot.json`, read and checked in itself; its images, by [check]. @throws BackgroundRefused saying why */
    fun lot(text: String, words: (String) -> String): Lot {
        val root = json(text, LOT_JSON, words)
        val id = root.text("id")?.let { keyOf(it) }?.takeIf { it.isNotEmpty() } ?: refuse(words, "background_error_id", LOT_JSON)
        val dimensions = dimensions(root, words)
        val pieces = (root.optJSONArray("pieces") ?: JSONArray()).objects().map { p ->
            val name = p.text("name") ?: refuse(words, "background_error_piece_name")
            val kind = PieceKind.of(p.text("kind")) ?: refuse(words, "background_error_piece_kind", name, PieceKind.entries.joinToString(", ") { it.stored })
            val (frames, fps) = frames(p, name, words)
            val images = (p.optJSONArray("images") ?: JSONArray()).objects().map { i ->
                val at = i.text("at")?.let { Spot.of(it) ?: refuse(words, "background_error_piece_at", name, it) }
                val part = i.text("part")?.let { FriezePart.of(it) ?: refuse(words, "background_error_piece_part", name, it) }
                when (kind) {
                    PieceKind.CORNER -> if (at == null || !at.corner) refuse(words, "background_error_piece_corner", name)
                    PieceKind.EDGE, PieceKind.FRIEZE -> if (at == null || at.corner) refuse(words, "background_error_piece_edge", name)
                    PieceKind.FREE, PieceKind.AMBIANCE -> if (at != null) refuse(words, "background_error_piece_no_at", name)
                }
                if (part != null && kind != PieceKind.FRIEZE) refuse(words, "background_error_piece_part_frieze", name)
                PieceImage(shown(i, dimensions, name, words), at, if (kind == PieceKind.FRIEZE) part ?: FriezePart.MIDDLE else null)
            }
            if (images.isEmpty()) refuse(words, "background_error_piece_images", name)
            if (kind == PieceKind.FRIEZE) images.mapNotNull { it.at }.distinct().forEach { edge ->
                if (images.none { it.at == edge && it.part == FriezePart.MIDDLE }) refuse(words, "background_error_frieze_middle", name, edge.stored)
            }
            val zoom = p.optDouble("zoom", 1.0)
            if (zoom <= 0.0) refuse(words, "background_error_piece_zoom", name)
            PieceSpec(name, kind, frames, fps, p.optDouble("x", 50.0), p.optDouble("y", 50.0), zoom, images)
        }
        if (pieces.isEmpty()) refuse(words, "background_error_lot_pieces")
        pieces.groupBy { it.name }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { refuse(words, "background_error_piece_twice", it) }
        return Lot(id, root.text("name") ?: id, root.optString("credit"), cell(root, words), render(root, words), dimensions, pieces, root.text("description"))
    }

    /**
     * [scene]'s images checked against [files] (a file's name to its bytes): each there, a PNG of
     * its layer's size ([Layer.place], the whole scene without it, as wide as its steps side by
     * side), its companions of the same size.
     *
     * @return the files the scene keeps: its images and their companions
     * @throws BackgroundRefused naming the first that is not
     */
    fun check(scene: Scene, files: Map<String, ByteArray>, words: (String) -> String): Map<String, ByteArray> =
        scene.layers.flatMap { layer ->
            val w = (layer.place?.width ?: scene.width) * layer.frames
            val h = layer.place?.height ?: scene.height
            layer.images.map { image(it.file, files, w, h, words) }
        }.fold(emptyMap()) { all, one -> all + one }

    /**
     * [lot]'s images checked against [files]: each there, a PNG, the images of one piece at one
     * spot and part of one size (they are mixed one over the other), as wide as their steps side by
     * side, their companions of the same size.
     *
     * @return the files the lot keeps
     * @throws BackgroundRefused naming the first that is not
     */
    fun check(lot: Lot, files: Map<String, ByteArray>, words: (String) -> String): Map<String, ByteArray> =
        lot.pieces.flatMap { piece ->
            piece.images.groupBy { it.at to it.part }.values.flatMap { group ->
                val first = size(group.first().shown.file, files, words)
                if (first.first % piece.frames != 0) refuse(words, "background_error_frames_width", group.first().shown.file, piece.frames)
                group.map { image(it.shown.file, files, first.first, first.second, words) }
            }
        }.fold(emptyMap()) { all, one -> all + one }

    private fun size(file: String, files: Map<String, ByteArray>, words: (String) -> String): Pair<Int, Int> {
        val bytes = files[file] ?: refuse(words, "background_error_image_missing", file)
        return PictureFiles.size(bytes) ?: refuse(words, "background_error_image_png", file)
    }

    /** [file] and its companions there, each [width] × [height]. */
    private fun image(file: String, files: Map<String, ByteArray>, width: Int, height: Int, words: (String) -> String): Map<String, ByteArray> {
        val kept = linkedMapOf<String, ByteArray>()
        (listOf(file) + COMPANIONS.map { companion(file, it) }).forEach { name ->
            if (name != file && name !in files) return@forEach
            val (w, h) = size(name, files, words)
            if (w != width || h != height) refuse(words, "background_error_image_size", name, w, h, width, height)
            kept[name] = files.getValue(name)
        }
        return kept
    }
}

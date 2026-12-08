package app.treelune.core.look

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.grid.Grid
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a tile shows (docs/design/tile-display.md): its parts, each laid by hand on whole cells of
 * the tile's frame (TileSize) or outside it, where it is not shown. A thing's tile — a tool's, a
 * variable's, a routine's, a Task's, a readout's — lays its own parts; a zone's lays its own
 * (its icon, its header, its name) and parts of its things, its pieces, each naming its thing
 * ([Part.thing]).
 *
 * Kept as a JSON array of parts, under `tile_parts`: a column of a zone, a variable, a routine,
 * a Task and a readout, a key of a tool's config. Each part is `{"part", "x", "y", "width",
 * "height"}`, and as its kind takes them `"grows"`, `"below"`, `"gesture"`, `"value"`, `"thing"`.
 *
 * A piece naming a thing no longer in the zone (deleted, gone to another zone) is not drawn: the
 * list is not cleaned, so that undoing the deletion brings it back (docs/design/dependents.md,
 * « Nothing is cleaned »).
 */
object TileParts {

    const val KEY = "tile_parts"
    const val PART = "part"
    const val X = "x"
    const val Y = "y"
    const val WIDTH = "width"
    const val HEIGHT = "height"
    const val GROWS = "grows"
    const val BELOW = "below"
    const val GESTURE = "gesture"
    const val VALUE = "value"
    const val THING = "thing"

    /** What a part shows. */
    enum class Kind(val key: String) {
        /** The icon, centred on its cells at the size of every tile's icon, with its name or its value under it, and maybe its gesture. */
        ICON("icon"),
        /** The icon and its second cell (its gesture, its state, what waits counted), two cells in a row or a column. */
        PAIR("pair"),
        /** The small icon and the name side by side, on a band; stacked, the icon over the name, two rows high or more. */
        HEADER("header"),
        /** The name alone. */
        NAME("name"),
        /** The summary: a tool's, a variable's value, a readout's core. */
        SUMMARY("summary"),
        /** The body, for the owners that have one. */
        BODY("body");

        companion object {
            fun of(key: String): Kind? = entries.firstOrNull { it.key == key }
        }
    }

    /** What stands under an icon. */
    enum class Below(val key: String) {
        NONE("none"), NAME("name"), VALUE("value");

        companion object {
            fun of(key: String): Below? = entries.firstOrNull { it.key == key }
        }
    }

    /**
     * One part: its [kind], its column [x] and row [y] in the frame, its [width] and [height] in
     * cells. A body that [grows] is as tall as its content on the tile, [height] being the rows it
     * takes in the config's grid. An icon's [below] and the gesture it plays when touched
     * ([gesture], a name of the thing's gestures, docs/BRICKS.md « Gesture »), a pair's gesture;
     * the value of a variable an icon shows under it ([value], its key, the first when null); the
     * thing a piece of a zone shows ([thing], its id), null for the owner's own part.
     */
    data class Part(
        val kind: Kind,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val grows: Boolean = false,
        val below: Below = Below.NONE,
        val gesture: String? = null,
        val value: String? = null,
        val thing: String? = null
    ) {
        /** Its cells, as a tile of the grid named [id]. */
        fun tile(id: String): Grid.Tile = Grid.Tile(id, x, y, width, height)

        /** The cells it takes. */
        val size: Grid.Size get() = Grid.Size(width, height)
    }

    /** The list stored as [json]; empty for none. A part that does not read fails, naming it: the services checked it. */
    fun read(json: String?): List<Part> {
        if (json.isNullOrBlank()) return emptyList()
        return when (val given = of(JSONArray(json))) {
            is Given.Read -> given.parts
            is Given.Refused -> throw IllegalStateException("Tile part not read: ${given.given}")
        }
    }

    /**
     * The list as a command gives it: a JSONArray of parts, or null to empty it. Each needs its
     * kind and its place; what does not read is refused, the message saying which part.
     */
    fun of(value: Any?): Given {
        if (value == null || value == JSONObject.NULL) return Given.Read(emptyList())
        val array = value as? JSONArray ?: runCatching { JSONArray(value.toString()) }.getOrNull() ?: return Given.Refused(value.toString())
        val read = mutableListOf<Part>()
        for (i in 0 until array.length()) {
            val given = array.optJSONObject(i) ?: return Given.Refused(array.opt(i).toString())
            read += part(given) ?: return Given.Refused(given.toString())
        }
        return Given.Read(read)
    }

    /** The keys a part may hold; another is refused, as a misspelt one would be lost. */
    private val KEYS = setOf(PART, X, Y, WIDTH, HEIGHT, GROWS, BELOW, GESTURE, VALUE, THING)

    private fun part(given: JSONObject): Part? {
        if (given.keys().asSequence().any { it !in KEYS }) return null
        val kind = given.optString(PART).let { Kind.of(it) } ?: return null
        fun int(key: String) = (given.opt(key) as? Number)?.takeIf { it.toDouble() == it.toInt().toDouble() }?.toInt()
        fun text(key: String) = if (!given.has(key) || given.isNull(key)) null else given.optString(key).trim().takeIf { it.isNotEmpty() }
        val below = if (!given.has(BELOW) || given.isNull(BELOW)) Below.NONE else Below.of(given.optString(BELOW)) ?: return null
        val grows = if (!given.has(GROWS) || given.isNull(GROWS)) false else given.opt(GROWS) as? Boolean ?: return null
        return Part(kind, int(X) ?: return null, int(Y) ?: return null, int(WIDTH) ?: return null, int(HEIGHT) ?: return null,
            grows, below, text(GESTURE), text(VALUE), text(THING))
    }

    /** A list given by a command: read, or refused on the part [given] that does not read. */
    sealed interface Given {
        data class Read(val parts: List<Part>) : Given
        data class Refused(val given: String) : Given
    }

    /** [parts] in their stored form. */
    fun write(parts: List<Part>): String = JSONArray(parts.map { json(it) }).toString()

    /** [parts] as a result gives them, for the screen and the AI. */
    fun toList(parts: List<Part>): List<Map<String, Any>> = parts.map { part ->
        buildMap {
            put(PART, part.kind.key)
            put(X, part.x)
            put(Y, part.y)
            put(WIDTH, part.width)
            put(HEIGHT, part.height)
            if (part.grows) put(GROWS, true)
            if (part.below != Below.NONE) put(BELOW, part.below.key)
            part.gesture?.let { put(GESTURE, it) }
            part.value?.let { put(VALUE, it) }
            part.thing?.let { put(THING, it) }
        }
    }

    /** [part] as one element of the stored array. */
    fun json(part: Part): JSONObject = JSONObject(toList(listOf(part)).single())

    /**
     * The parts' setting, declared with the fields for the form and the AI's schema: a list of
     * parts, a zone's naming the thing of each piece ([zone]). Its form is the frame's editor
     * (TilePartsEditor); its checks, beyond the shape, are TileLayouts.check's, through Looks.check.
     */
    fun node(zone: Boolean, text: (String) -> String): SettingNode {
        fun field(name: String, type: FieldType, config: Map<String, Any>?, required: Boolean = false, default: Any? = null) =
            SettingNode.Field(FieldDefinition(name, text("label_tile_part_$name"), text("tile_schema_part_$name"), type, false, config), required = required, default = default)
        fun whole(name: String, min: Int, max: Int?) = field(name, FieldType.NUMERIC, mapOf("min" to min, "decimals" to 0) + (max?.let { mapOf("max" to it) } ?: emptyMap()), required = true)
        val nodes = listOf(
            field(PART, FieldType.CHOICE, mapOf("options" to ChoiceSettings.storedOptions(Kind.entries.map { it.key }, Kind.entries.associate { it.key to text("tile_part_${it.key}") })), required = true),
            whole(X, 0, TileSize.FULL - 1),
            whole(Y, 0, null),
            whole(WIDTH, 1, TileSize.FULL),
            whole(HEIGHT, 1, TileSize.MAX_HEIGHT),
            field(GROWS, FieldType.BOOLEAN, null),
            field(BELOW, FieldType.CHOICE, mapOf("options" to ChoiceSettings.storedOptions(Below.entries.map { it.key }, Below.entries.associate { it.key to text("tile_part_below_${it.key}") }))),
            field(GESTURE, FieldType.TEXT, mapOf("length" to TextLength.SHORT.name)),
            field(VALUE, FieldType.TEXT, mapOf("length" to TextLength.SHORT.name))
        ) + if (zone) listOf(field(THING, FieldType.TEXT, mapOf("length" to TextLength.SHORT.name))) else emptyList()
        return SettingNode.ListOf(KEY, text("label_tile_parts"), SettingNode.Item.Of(nodes, description = text("tile_schema_part")),
            summary = listOf(PART), description = text(if (zone) "tile_schema_parts_zone" else "tile_schema_parts"))
    }
}

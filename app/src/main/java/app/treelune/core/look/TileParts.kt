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
 * The parts of a tile: the blocks drawn on whole cells of its frame (TileSize).
 *
 * A thing's tile computes its parts from its choices (TileShow.lay): they are never stored. A
 * zone's tile lays its blocks by hand (docs/TOOLS.md « Tiles »): its
 * title, its icon and its name laid together as [Part.layout] says, and its pieces, one per thing
 * it shows, each set as a thing's tile is ([Part.show]) and laid inside its block by the same
 * rule. A block wholly outside the frame is kept and not shown.
 *
 * A zone keeps its blocks as a JSON array under `tile_parts`, each `{"part", "x", "y", "width",
 * "height"}`, `part` `title` (with `"layout"`) or `piece` (with `"thing"`, its thing's id, and
 * `"show"`, its choices, TileShow).
 *
 * A piece naming a thing no longer in the zone (deleted, gone to another zone) is not drawn: the
 * list is not cleaned, so that undoing the deletion brings it back (docs/DATA.md, « What depends on a thing deleted »,
 * « Nothing is cleaned »).
 */
object TileParts {

    const val KEY = "tile_parts"
    const val PART = "part"
    const val X = "x"
    const val Y = "y"
    const val WIDTH = "width"
    const val HEIGHT = "height"
    const val THING = "thing"
    const val SHOW = "show"
    const val LAYOUT = "layout"

    /** How a zone's title lays its icon and its name, together, centred in its block. */
    enum class Layout(val key: String) {
        ICON("icon"), ICON_NAME_BESIDE("icon_name_beside"), ICON_NAME_UNDER("icon_name_under"), NAME("name"),
        /** Nothing drawn: the block keeps its cells and opens the zone, its background showing there (docs/design/tile-background.md, « La lisibilité »). */
        EMPTY("empty");
        companion object { fun of(key: String): Layout? = entries.firstOrNull { it.key == key } }
    }

    /** What a part shows. */
    enum class Kind(val key: String) {
        /** The icon, centred on its cells at the size of every tile's icon, with its name or its value under it. */
        ICON("icon"),
        /** The icon and its second cell (its gesture's button, its state, what waits counted), side by side or [Part.stacked]. */
        PAIR("pair"),
        /** The small icon and the name (or the short value, [Part.below]) on a band, or the one over the other when [Part.stacked]. */
        HEADER("header"),
        /** The name alone. */
        NAME("name"),
        /** A thing's summary: a tool's, a variable's value, a readout's core. */
        SUMMARY("summary"),
        /** A thing's body, for those that have one. */
        BODY("body"),
        /** A zone's title: its icon and its name together, as [Part.layout] lays them. */
        TITLE("title"),
        /** A piece of a zone's tile: a thing, laid by its choices ([Part.show]) in its block. */
        PIECE("piece");

        companion object {
            fun of(key: String): Kind? = entries.firstOrNull { it.key == key }

            /** The kinds a zone lays by hand, the only ones stored. */
            val ZONE = listOf(TITLE, PIECE)
        }
    }

    /** What stands under an icon, or beside it in a header. */
    enum class Below(val key: String) {
        NONE("none"), NAME("name"), VALUE("value");
    }

    /**
     * One part: its [kind], its column [x] and row [y] in the frame, its [width] and [height] in
     * cells. Computed for a thing's tile: a body that [grows] as tall as its content; an icon's
     * [below], a header's text when it is the value; a pair's or a header's [stacked] form; the
     * [gesture] a pair's button plays (the thing's first when null); the [value] of a variable
     * shown (its first when null). Laid by hand on a zone's: its title's [layout]; a piece's
     * [thing], its id, and its choices [show].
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
        val stacked: Boolean = false,
        val thing: String? = null,
        val show: TileShow.Show? = null,
        val layout: Layout? = null
    ) {
        /** Its cells, as a tile of the grid named [id]. */
        fun tile(id: String): Grid.Tile = Grid.Tile(id, x, y, width, height)

        /** The cells it takes. */
        val size: Grid.Size get() = Grid.Size(width, height)
    }

    /** A zone's blocks stored as [json]; empty for none. One that does not read fails, naming it: the services checked it. */
    fun read(json: String?): List<Part> {
        if (json.isNullOrBlank()) return emptyList()
        return when (val given = of(JSONArray(json))) {
            is Given.Read -> given.parts
            is Given.Refused -> throw IllegalStateException("Tile part not read: ${given.given}")
        }
    }

    /**
     * A zone's blocks as a command gives them: a JSONArray, or null to empty it. Each needs its
     * kind, among a zone's, and its place; a piece its thing and its choices. What does not read
     * is refused, the message saying which block.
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

    /** The keys a block may hold; another is refused, as a misspelt one would be lost. */
    private val KEYS = setOf(PART, X, Y, WIDTH, HEIGHT, THING, SHOW, LAYOUT)

    private fun part(given: JSONObject): Part? {
        if (given.keys().asSequence().any { it !in KEYS }) return null
        val kind = given.optString(PART).let { Kind.of(it) }?.takeIf { it in Kind.ZONE } ?: return null
        fun int(key: String) = (given.opt(key) as? Number)?.takeIf { it.toDouble() == it.toInt().toDouble() }?.toInt()
        val thing = if (!given.has(THING) || given.isNull(THING)) null else given.optString(THING).trim().takeIf { it.isNotEmpty() }
        val show = if (!given.has(SHOW) || given.isNull(SHOW)) null else (TileShow.of(given.get(SHOW)) as? TileShow.Given.Read)?.show ?: return null
        val layout = if (!given.has(LAYOUT) || given.isNull(LAYOUT)) null else Layout.of(given.optString(LAYOUT)) ?: return null
        if (kind == Kind.PIECE && (thing == null || layout != null)) return null
        if (kind == Kind.TITLE && (thing != null || show != null)) return null
        return Part(kind, int(X) ?: return null, int(Y) ?: return null, int(WIDTH) ?: return null, int(HEIGHT) ?: return null,
            thing = thing, show = if (kind == Kind.PIECE) show ?: TileShow.PIECE else null,
            layout = if (kind == Kind.TITLE) layout ?: Layout.ICON_NAME_BESIDE else null)
    }

    /** Blocks given by a command: read, or refused on the block [given] that does not read. */
    sealed interface Given {
        data class Read(val parts: List<Part>) : Given
        data class Refused(val given: String) : Given
    }

    /** A zone's blocks in their stored form. */
    fun write(parts: List<Part>): String = JSONArray(parts.map { json(it) }).toString()

    /** A zone's blocks as a result gives them, for the screen and the AI. */
    fun toList(parts: List<Part>): List<Map<String, Any>> = parts.map { part ->
        buildMap {
            put(PART, part.kind.key)
            put(X, part.x)
            put(Y, part.y)
            put(WIDTH, part.width)
            put(HEIGHT, part.height)
            part.layout?.let { put(LAYOUT, it.key) }
            part.thing?.let { put(THING, it) }
            part.show?.let { put(SHOW, TileShow.toMap(it)) }
        }
    }

    /** One block as one element of the stored array. */
    fun json(part: Part): JSONObject = JSONObject().apply {
        put(PART, part.kind.key)
        put(X, part.x)
        put(Y, part.y)
        put(WIDTH, part.width)
        put(HEIGHT, part.height)
        part.layout?.let { put(LAYOUT, it.key) }
        part.thing?.let { put(THING, it) }
        part.show?.let { put(SHOW, TileShow.json(it)) }
    }

    /**
     * A zone's blocks, declared with the fields for the form and the AI's schema. Its form is the
     * zone's tile editor (ZoneTileEditor); its checks, beyond the shape, are TileLayouts.check's,
     * through Looks.check.
     */
    fun node(text: (String) -> String): SettingNode {
        fun field(name: String, type: FieldType, config: Map<String, Any>?, required: Boolean = false) =
            SettingNode.Field(FieldDefinition(name, text("label_tile_part_$name"), text("tile_schema_part_$name"), type, false, config), required = required)
        fun whole(name: String, min: Int, max: Int?) = field(name, FieldType.NUMERIC, mapOf("min" to min, "decimals" to 0) + (max?.let { mapOf("max" to it) } ?: emptyMap()), required = true)
        val kinds = Kind.ZONE.map { it.key }
        val nodes = listOf(
            field(PART, FieldType.CHOICE, mapOf("options" to ChoiceSettings.storedOptions(kinds, kinds.associateWith { text("tile_part_$it") })), required = true),
            whole(X, 0, TileSize.FULL - 1),
            whole(Y, 0, null),
            whole(WIDTH, 1, TileSize.FULL),
            whole(HEIGHT, 1, TileSize.MAX_HEIGHT),
            field(LAYOUT, FieldType.CHOICE, mapOf("options" to ChoiceSettings.storedOptions(Layout.entries.map { it.key }, Layout.entries.associate { it.key to text("tile_title_layout_${it.key}") }))),
            field(THING, FieldType.TEXT, mapOf("length" to TextLength.SHORT.name)),
            TileShow.node(text).copy(name = SHOW)
        )
        return SettingNode.ListOf(KEY, text("label_tile_parts"), SettingNode.Item.Of(nodes, description = text("tile_schema_part")),
            summary = listOf(PART), description = text("tile_schema_parts_zone"))
    }
}

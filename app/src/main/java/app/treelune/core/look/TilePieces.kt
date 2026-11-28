package app.treelune.core.look

import org.json.JSONArray
import org.json.JSONObject

/**
 * The pieces a zone's tile shows (docs/design/icon-tiles.md, « La tuile d'une zone »): an ordered
 * list of the zone's pieces — tools, Tasks, routines, variables, readouts —, each in its form,
 * which every size of the tile draws. Kept in the zone's column `tile_pieces` as a JSON array of
 * `{"id", "form", "gesture"?}`, null when empty.
 *
 * A piece named here and no longer in the zone (deleted, gone to another zone) is not drawn: the
 * list is not cleaned, so that undoing the deletion brings it back (docs/design/dependents.md,
 * « Nothing is cleaned »), and the zone's config says it is gone.
 */
object TilePieces {

    const val KEY = "tile_pieces"
    const val ID = "id"
    const val FORM = "form"
    const val GESTURE = "gesture"

    /** Whether the pieces are drawn in icons rather than in text: the zone's column `tile_pieces_icons` (ZoneTileBody). */
    const val ICONS = "tile_pieces_icons"

    /**
     * How a piece shows (LookSpec.sizes names its icon and its pair): its icon alone, which opens
     * it; its icon and its second cell, its gesture, its state or its count; its icon that plays
     * its gesture, on one cell. On a tile in text, a piece that acts shows as the pair of its
     * gesture: switching the tile to text and back loses nothing.
     */
    enum class Form(val key: String) {
        ICON("icon"), PAIR("pair"), ACTS("acts");

        companion object {
            fun of(key: String): Form? = entries.firstOrNull { it.key == key }
        }
    }

    /**
     * One piece of the list: the id of a piece of the zone, its form, and the gesture it shows
     * (docs/BRICKS.md, « Gesture »), written as soon as it shows one — when it acts, and as a pair
     * of a type with gestures —, null otherwise.
     */
    data class Piece(val id: String, val form: Form, val gesture: String? = null) {
        /** Whether it shows more than its icon: its second cell, or on a tile in text its summary. */
        val withSummary: Boolean get() = form != Form.ICON
    }

    /** The list stored as [json]; empty for none. A form that does not read fails, naming it. */
    fun read(json: String?): List<Piece> {
        if (json.isNullOrBlank()) return emptyList()
        val array = JSONArray(json)
        return (0 until array.length()).map { array.getJSONObject(it) }.map { piece ->
            val form = piece.getString(FORM).let { requireNotNull(Form.of(it)) { "Tile piece ${piece.optString(ID)}: no form '$it'" } }
            Piece(piece.getString(ID), form, piece.optString(GESTURE).takeIf { piece.has(GESTURE) && !piece.isNull(GESTURE) && it.isNotEmpty() })
        }
    }

    /**
     * The list as a command gives it: a JSONArray of `{"id", "form", "gesture"?}`, or null to
     * empty it. Each needs its id and its form, which must be one of the three; what does not
     * read is refused, the message saying which piece and why.
     */
    fun of(value: Any?): Given = when (value) {
        null, JSONObject.NULL -> Given.Read(emptyList())
        else -> {
            val array = value as? JSONArray ?: runCatching { JSONArray(value.toString()) }.getOrNull()
            if (array == null) Given.Refused(value.toString()) else {
                val read = mutableListOf<Piece>()
                var refused: Given.Refused? = null
                for (i in 0 until array.length()) {
                    val piece = array.optJSONObject(i)
                    val id = piece?.optString(ID)?.takeIf { it.isNotBlank() }
                    val form = piece?.optString(FORM)?.let { Form.of(it) }
                    if (piece == null || id == null || form == null) { refused = Given.Refused(array.opt(i).toString()); break }
                    read += Piece(id, form, piece.optString(GESTURE).takeIf { piece.has(GESTURE) && !piece.isNull(GESTURE) && it.isNotEmpty() })
                }
                refused ?: Given.Read(read)
            }
        }
    }

    /** A list given by a command: read, or refused on the piece [given] that does not read. */
    sealed interface Given {
        data class Read(val pieces: List<Piece>) : Given
        data class Refused(val given: String) : Given
    }

    /** [pieces] in their stored form, null when there are none. */
    fun write(pieces: List<Piece>): String? =
        if (pieces.isEmpty()) null else JSONArray(pieces.map { json(it) }).toString()

    /** [pieces] as a result gives them, for the screen and the AI. */
    fun toList(pieces: List<Piece>): List<Map<String, Any>> = pieces.map { piece ->
        buildMap {
            put(ID, piece.id)
            put(FORM, piece.form.key)
            piece.gesture?.let { put(GESTURE, it) }
        }
    }

    private fun json(piece: Piece) = JSONObject().put(ID, piece.id).put(FORM, piece.form.key).apply { piece.gesture?.let { put(GESTURE, it) } }
}

package app.treelune.core.look

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.tools.TileSummary
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a thing's tile shows (docs/TOOLS.md « Tiles »): the user ticks what they want to see, the
 * app lays it on the tile's cells by one rule (TileLay), the same for a thing's tile on its zone's
 * page and for a piece of a zone's tile. A thing is a tool, a variable, a routine, a Task or a
 * readout.
 *
 * - [Show.items]: its icon, its name, its short value, its summary, its body, those it has;
 * - [Show.buttons]: the gestures shown, each a button of its own (docs/BRICKS.md, « Gesture »);
 * - [Show.arrange]: its name or its value beside its icon, or under it;
 * - [Show.value]: the value of a variable of several values its short value shows, its first when null.
 *
 * What is ticked and does not hold at the tile's size stays ticked and is not drawn: whoever sets
 * the tile is told (TileLay.Laid.left).
 *
 * Kept as a JSON object under `tile_show`: a column of a variable, a routine, a Task and a
 * readout, a key of a tool's config; a piece's under `show` in its zone's `tile_parts`. Absent,
 * [default].
 */
object TileShow {

    const val KEY = "tile_show"
    const val SHOW = "show"
    const val BUTTONS = "buttons"
    const val ARRANGE = "arrange"
    const val VALUE = "value"

    /** What a tile can show besides its buttons, in the order it is chosen and stored. */
    enum class Item(val key: String) {
        ICON("icon"), NAME("name"), VALUE("value"), SUMMARY("summary"), BODY("body");
        companion object { fun of(key: String): Item? = entries.firstOrNull { it.key == key } }
    }

    enum class Arrange(val key: String) {
        BESIDE("beside"), UNDER("under");
        companion object { fun of(key: String): Arrange? = entries.firstOrNull { it.key == key } }
    }

    /** What is ticked, the gestures of its buttons in the order they show, how the icon and its text stand, and the value shown. */
    data class Show(
        val items: Set<Item>,
        val buttons: List<String> = emptyList(),
        val arrange: Arrange = Arrange.BESIDE,
        val value: String? = null
    )

    /** A new thing's tile: its icon, its name, its summary and its body, as far as it has them, and the button its type puts on a new tile. */
    fun default(offer: TileOffer): Show = Show(offered(offer) - Item.VALUE, listOfNotNull(offer.button))

    /** A piece just added to a zone's tile: its icon alone. */
    val PIECE = Show(setOf(Item.ICON))

    /** The items [offer] holds, in their order: its icon and its name always. */
    fun offered(offer: TileOffer): Set<Item> = Item.entries.filter {
        when (it) {
            Item.ICON, Item.NAME -> true
            Item.VALUE -> offer.value
            Item.SUMMARY -> offer.summary != TileSummary.NONE
            Item.BODY -> offer.body
        }
    }.toSet()

    /** The first problem of [show] for a thing offering [offer], as a shared string's key and its arguments; null when it holds. A button's gesture is checked against its thing's own list (Looks.check). */
    fun check(show: Show, offer: TileOffer): TileLayouts.Problem? {
        val held = offered(offer)
        show.items.firstOrNull { it !in held }?.let { return TileLayouts.Problem("tile_error_show_option", listOf(SHOW, it.key)) }
        if (show.buttons.isNotEmpty() && offer.button == null) return TileLayouts.Problem("tile_error_show_option", listOf(BUTTONS, show.buttons.first()))
        if (show.value != null && !offer.value) return TileLayouts.Problem("tile_error_show_option", listOf(VALUE, show.value))
        if (show.items.isEmpty() && show.buttons.isEmpty()) return TileLayouts.Problem("tile_error_show_nothing")
        return null
    }

    /** The choices kept as [json]; null for none kept. One that does not read fails, naming it: the services checked it. */
    fun read(json: String?): Show? {
        if (json.isNullOrBlank() || json == "null") return null
        return when (val given = of(JSONObject(json))) {
            is Given.Read -> given.show
            is Given.Refused -> throw IllegalStateException("Tile show not read: ${given.given}")
        }
    }

    /** The choices as a command gives them: an object, or its text, or null for none. `show` is asked; a key unknown, a value outside its list or a thing named twice is refused. */
    fun of(value: Any?): Given {
        if (value == null || value == JSONObject.NULL) return Given.Read(null)
        val given = value as? JSONObject ?: runCatching { JSONObject(value.toString()) }.getOrNull() ?: return Given.Refused(value.toString())
        val refused = Given.Refused(given.toString())
        if (given.keys().asSequence().any { it !in KEYS }) return refused
        fun names(key: String): List<String>? {
            val array = given.optJSONArray(key) ?: return null
            val names = (0 until array.length()).map { (array.opt(it) as? String)?.trim()?.takeIf { name -> name.isNotEmpty() } ?: return null }
            return names.takeIf { it.distinct().size == it.size }
        }
        val items = (names(SHOW) ?: return refused).map { Item.of(it) ?: return refused }
        val buttons = if (!given.has(BUTTONS) || given.isNull(BUTTONS)) emptyList() else names(BUTTONS) ?: return refused
        val arrange = if (!given.has(ARRANGE) || given.isNull(ARRANGE)) Arrange.BESIDE else Arrange.of(given.optString(ARRANGE)) ?: return refused
        val shown = if (!given.has(VALUE) || given.isNull(VALUE)) null else given.optString(VALUE).trim().takeIf { it.isNotEmpty() }
        return Given.Read(Show(Item.entries.filter { it in items }.toSet(), buttons, arrange, shown))
    }

    private val KEYS = setOf(SHOW, BUTTONS, ARRANGE, VALUE)

    /** Choices given by a command: read (null for none), or refused on what [given] holds. */
    sealed interface Given {
        data class Read(val show: Show?) : Given
        data class Refused(val given: String) : Given
    }

    /** [show] as a result gives it, for the screen and the AI: every choice, the value when named. */
    fun toMap(show: Show): Map<String, Any> = buildMap {
        put(SHOW, Item.entries.filter { it in show.items }.map { it.key })
        put(BUTTONS, show.buttons)
        put(ARRANGE, show.arrange.key)
        show.value?.let { put(VALUE, it) }
    }

    /** [show] in its stored form. */
    fun json(show: Show): JSONObject = JSONObject()
        .put(SHOW, JSONArray(Item.entries.filter { it in show.items }.map { it.key }))
        .put(BUTTONS, JSONArray(show.buttons))
        .put(ARRANGE, show.arrange.key)
        .apply { show.value?.let { put(VALUE, it) } }

    /** A thing's [look]'s choices in their stored form, as a column keeps them. */
    fun stored(look: Look): String = json(requireNotNull(look.show) { "A zone's look has no choices: its blocks are its own" }).toString()

    /** [show] in short, as a page's plan writes it: `icon,name,summary buttons=add beside`; [left], what the tile's size leaves out. */
    fun short(show: Show, left: List<String> = emptyList()): String = buildString {
        append(Item.entries.filter { it in show.items }.joinToString(",") { it.key }.ifEmpty { "-" })
        if (show.buttons.isNotEmpty()) append(" buttons=${show.buttons.joinToString(",")}")
        append(" ${show.arrange.key}")
        show.value?.let { append(" value=$it") }
        if (left.isNotEmpty()) append(" $NOT_SHOWN=${left.joinToString(",")}")
    }

    /** The key a result says what the tile's size leaves out under. */
    const val NOT_SHOWN = "not_shown"

    /** The setting, declared with the fields for the form and the AI's schema; its form is ThingTileEditor's. */
    fun node(text: (String) -> String): SettingNode.Group {
        fun field(name: String, type: FieldType, config: Map<String, Any>) =
            SettingNode.Field(FieldDefinition(name, text("label_tile_show_$name"), text("tile_schema_show_$name"), type, false, config))
        return SettingNode.Group(KEY, text("label_tile_show"), listOf(
            field(SHOW, FieldType.CHOICE, mapOf("multiple" to true, "options" to ChoiceSettings.storedOptions(Item.entries.map { it.key }, Item.entries.associate { it.key to text("tile_show_${it.key}") }))),
            SettingNode.ListOf(BUTTONS, text("label_tile_show_buttons"), SettingNode.Item.Value(FieldDefinition("button", text("label_tile_show_buttons"), text("tile_schema_show_button"), FieldType.TEXT, false,
                mapOf("length" to TextLength.SHORT.name))), description = text("tile_schema_show_buttons")),
            field(ARRANGE, FieldType.CHOICE, mapOf("options" to ChoiceSettings.storedOptions(Arrange.entries.map { it.key }, Arrange.entries.associate { it.key to text("tile_show_arrange_${it.key}") }))),
            field(VALUE, FieldType.TEXT, mapOf("length" to TextLength.SHORT.name))
        ), description = text("tile_schema_show"))
    }
}

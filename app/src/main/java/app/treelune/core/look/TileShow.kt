package app.treelune.core.look

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Part
import app.treelune.core.tools.TileSummary
import org.json.JSONObject

/**
 * What a thing's tile shows (docs/design/tile-settings.md): four choices the app lays on the
 * tile's cells by one rule ([lay]), the same for a thing's tile on its zone's page and for a piece
 * of a zone's tile. A thing is a tool, a variable, a routine, a Task or a readout.
 *
 * - [icon]: none, the icon alone, the icon with its name or its short value under it;
 * - [with], its second place: what goes with the icon — nothing, its name, its short value, or its
 *   second cell (its gesture's button, its state, what waits counted: the pair) —, [place] beside
 *   it or under it; without an icon, its name or its short value alone, at the top;
 * - [content]: nothing, its summary, its body, or both;
 * - [gesture]: the gesture its button plays, the thing's first when null; [value]: the value of a
 *   variable of several values its short value shows, its first when null.
 *
 * Kept as a JSON object under `tile_show`: a column of a variable, a routine, a Task and a
 * readout, a key of a tool's config; a piece's under `show` in its zone's `tile_parts`. Absent,
 * [DEFAULT].
 */
object TileShow {

    const val KEY = "tile_show"
    const val ICON = "icon"
    const val WITH = "with"
    const val PLACE = "with_place"
    const val CONTENT = "content"
    const val GESTURE = "gesture"
    const val VALUE = "value"

    enum class Icon(val key: String) {
        NONE("none"), ALONE("alone"), NAME_UNDER("name_under"), VALUE_UNDER("value_under");
        companion object { fun of(key: String): Icon? = entries.firstOrNull { it.key == key } }
    }

    enum class With(val key: String) {
        NONE("none"), NAME("name"), VALUE("value"), SECOND("action");
        companion object { fun of(key: String): With? = entries.firstOrNull { it.key == key } }
    }

    enum class Place(val key: String) {
        BESIDE("beside"), UNDER("under");
        companion object { fun of(key: String): Place? = entries.firstOrNull { it.key == key } }
    }

    enum class Content(val key: String, val summary: Boolean, val body: Boolean) {
        NONE("none", false, false), SUMMARY("summary", true, false), BODY("body", false, true), SUMMARY_BODY("summary_body", true, true);
        companion object { fun of(key: String): Content? = entries.firstOrNull { it.key == key } }
    }

    /** The four choices, and the gesture and the value they name. */
    data class Show(
        val icon: Icon = Icon.ALONE,
        val with: With = With.NAME,
        val place: Place = Place.BESIDE,
        val content: Content = Content.SUMMARY_BODY,
        val gesture: String? = null,
        val value: String? = null
    )

    /** A new thing's tile: its icon, its name beside it, its summary and its body (as far as it has them, [fit]). */
    val DEFAULT = Show()

    /**
     * [show] brought to what [offer] holds: a content it lacks dropped, the rest kept (the summary
     * and the body become the summary for a thing without a body); a short value or a second cell
     * it lacks, none. What a thing's own default becomes (LookSpec.defaultShow).
     */
    fun fit(show: Show, offer: TileOffer): Show {
        val summary = show.content.summary && offer.summary != TileSummary.NONE
        val body = show.content.body && offer.body
        val content = Content.entries.first { it.summary == summary && it.body == body }
        val icon = if (show.icon in iconOffered(offer)) show.icon else Icon.ALONE
        val with = if (show.with in withOffered(offer, icon != Icon.NONE)) show.with else With.NONE
        return show.copy(icon = icon, with = with, content = content)
    }

    /** A piece just added to a zone's tile: its icon alone. */
    val PIECE = Show(Icon.ALONE, With.NONE, Place.BESIDE, Content.NONE)

    /** The choices of [with] that [offer] holds: its name always, its short value where it has one, its second cell where it has one that is not that value and an icon goes with it. */
    fun withOffered(offer: TileOffer, iconShown: Boolean): List<With> =
        listOfNotNull(With.NONE, With.NAME, With.VALUE.takeIf { offer.value }, With.SECOND.takeIf { iconShown && secondOffered(offer) })

    /** Whether [offer]'s second cell is offered beside its icon: a gesture's button, or a state that is not its short value already offered. */
    fun secondOffered(offer: TileOffer): Boolean = offer.second && (offer.gesture || !offer.value)

    /** The choices of [Show.icon] that [offer] holds. */
    fun iconOffered(offer: TileOffer): List<Icon> = Icon.entries.filter { it != Icon.VALUE_UNDER || offer.value }

    /** The choices of [Show.content] that [offer] holds. */
    fun contentOffered(offer: TileOffer): List<Content> = Content.entries.filter { (!it.summary || offer.summary != TileSummary.NONE) && (!it.body || offer.body) }

    /** The first problem of [show] for a thing offering [offer], as a shared string's key and its arguments; null when it holds. */
    fun check(show: Show, offer: TileOffer): TileLayouts.Problem? {
        if (show.icon !in iconOffered(offer)) return TileLayouts.Problem("tile_error_show_option", listOf(ICON, show.icon.key))
        if (show.with !in withOffered(offer, show.icon != Icon.NONE)) return TileLayouts.Problem("tile_error_show_option", listOf(WITH, show.with.key))
        if (show.content !in contentOffered(offer)) return TileLayouts.Problem("tile_error_show_option", listOf(CONTENT, show.content.key))
        if (show.gesture != null && !offer.gesture) return TileLayouts.Problem("tile_error_show_option", listOf(GESTURE, show.gesture))
        if (show.value != null && !offer.value) return TileLayouts.Problem("tile_error_show_option", listOf(VALUE, show.value))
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

    /** The choices as a command gives them: an object, or its text, or null for none. A key unknown or a value outside its list is refused. */
    fun of(value: Any?): Given {
        if (value == null || value == JSONObject.NULL) return Given.Read(null)
        val given = value as? JSONObject ?: runCatching { JSONObject(value.toString()) }.getOrNull() ?: return Given.Refused(value.toString())
        if (given.keys().asSequence().any { it !in KEYS }) return Given.Refused(given.toString())
        fun text(key: String) = if (!given.has(key) || given.isNull(key)) null else given.optString(key).trim().takeIf { it.isNotEmpty() }
        val icon = text(ICON)?.let { Icon.of(it) ?: return Given.Refused(given.toString()) } ?: DEFAULT.icon
        val with = text(WITH)?.let { With.of(it) ?: return Given.Refused(given.toString()) } ?: DEFAULT.with
        val place = text(PLACE)?.let { Place.of(it) ?: return Given.Refused(given.toString()) } ?: DEFAULT.place
        val content = text(CONTENT)?.let { Content.of(it) ?: return Given.Refused(given.toString()) } ?: DEFAULT.content
        return Given.Read(Show(icon, with, place, content, text(GESTURE), text(VALUE)))
    }

    private val KEYS = setOf(ICON, WITH, PLACE, CONTENT, GESTURE, VALUE)

    /** Choices given by a command: read (null for none), or refused on what [given] holds. */
    sealed interface Given {
        data class Read(val show: Show?) : Given
        data class Refused(val given: String) : Given
    }

    /** [show] as a result gives it, for the screen and the AI: every choice, the gesture and the value when named. */
    fun toMap(show: Show): Map<String, Any> = buildMap {
        put(ICON, show.icon.key)
        put(WITH, show.with.key)
        put(PLACE, show.place.key)
        put(CONTENT, show.content.key)
        show.gesture?.let { put(GESTURE, it) }
        show.value?.let { put(VALUE, it) }
    }

    /** [show] in its stored form. */
    fun json(show: Show): JSONObject = JSONObject(toMap(show))

    /** A thing's [look]'s choices in their stored form, as a column keeps them. */
    fun stored(look: Look): String = json(requireNotNull(look.show) { "A zone's look has no choices: its blocks are its own" }).toString()

    /** [show] in short, as a page's plan writes it: `icon=alone with=name beside content=summary_body`. */
    fun short(show: Show): String = buildString {
        append("icon=${show.icon.key} with=${show.with.key}")
        if (show.with != With.NONE) append(" ${show.place.key}")
        append(" content=${show.content.key}")
        show.gesture?.let { append(" gesture=$it") }
        show.value?.let { append(" value=$it") }
    }

    /** The setting, declared with the fields for the form and the AI's schema; its form is ThingTileEditor's. */
    fun node(text: (String) -> String): SettingNode.Group {
        fun choice(name: String, keys: List<String>) = SettingNode.Field(
            FieldDefinition(name, text("label_tile_show_$name"), text("tile_schema_show_$name"), FieldType.CHOICE, false,
                mapOf("options" to ChoiceSettings.storedOptions(keys, keys.associateWith { text("tile_show_${name}_$it") }))))
        fun short(name: String) = SettingNode.Field(FieldDefinition(name, text("label_tile_show_$name"), text("tile_schema_show_$name"), FieldType.TEXT, false,
            mapOf("length" to TextLength.SHORT.name)))
        return SettingNode.Group(KEY, text("label_tile_show"), listOf(
            choice(ICON, Icon.entries.map { it.key }),
            choice(WITH, With.entries.map { it.key }),
            choice(PLACE, Place.entries.map { it.key }),
            choice(CONTENT, Content.entries.map { it.key }),
            short(GESTURE),
            short(VALUE)
        ), description = text("tile_schema_show"))
    }

    // ---------------------------------------------------------------------------------------------
    // The rule that lays the choices on the tile's cells (docs/design/tile-settings.md, « La règle de placement »)
    // ---------------------------------------------------------------------------------------------

    /**
     * [show] laid on a tile [width] cells wide and [height] rows high (null: as tall as its
     * content) for a thing offering [offer]: the parts drawn, each on whole cells.
     *
     * A thing's own tile one cell wide ignores the choices ([piece] false): its icon alone on one
     * row, its icon and its second cell one under the other on two. A piece lays them at any size.
     *
     * The icon and what goes with it stand at the top left, in a row (beside) or a column (under,
     * two rows, when the tile has them). A column with at least two columns on its right leaves
     * the content the whole of them, its summary on their first row and its body under it; any
     * other head leaves its summary beside it when two cells are left on the row, under it
     * otherwise, its body under that. Where a row is left for one of the two only, a type whose
     * summary comes after its body ([TileSummary.BODY_FIRST]) keeps its body. What stays empty is
     * shared: a part alone on its row takes the row's width, and the last part with no body under
     * it stretches down to the bottom.
     */
    fun lay(show: Show, width: Int, height: Int?, offer: TileOffer, piece: Boolean): List<Part> {
        if (!piece && width == 1) {
            val rows = height ?: 1
            return if (rows >= 2 && offer.second) listOf(Part(Kind.PAIR, 0, 0, 1, rows, stacked = true))
            else listOf(Part(Kind.ICON, 0, 0, 1, rows))
        }
        val iconShown = show.icon != Icon.NONE
        val with = show.with.takeIf { it in withOffered(offer, iconShown) } ?: With.NONE
        val below = when (show.icon) {
            Icon.NAME_UNDER -> TileParts.Below.NAME
            Icon.VALUE_UNDER -> if (offer.value) TileParts.Below.VALUE else TileParts.Below.NONE
            else -> TileParts.Below.NONE
        }
        val summary = show.content.summary && offer.summary != TileSummary.NONE
        val body = show.content.body && offer.body
        val bodyFirst = offer.summary == TileSummary.BODY_FIRST
        val rowsFree = height?.let { it >= 2 } ?: true
        // A column needs two rows, and an icon with something under it; one cell wide, what goes with the icon can only go under
        val column = iconShown && with != With.NONE && (show.place == Place.UNDER || width < 2) && rowsFree
        // A row beside the icon needs two cells; one cell wide, it goes under, or the icon stays alone
        val headInRow = iconShown && with != With.NONE && !column && width >= 2

        /** The head at [x], [y], [w] × [h]: what the choices put there, or null for none. */
        fun head(x: Int, y: Int, w: Int, h: Int, stacked: Boolean): Part? = when {
            !iconShown && with == With.NAME -> Part(Kind.NAME, x, y, w, h)
            !iconShown && with == With.VALUE -> Part(Kind.NAME, x, y, w, h, below = TileParts.Below.VALUE, value = show.value)
            !iconShown -> null
            column || headInRow -> when (with) {
                With.NAME -> Part(Kind.HEADER, x, y, w, h, stacked = stacked)
                With.VALUE -> Part(Kind.HEADER, x, y, w, h, below = TileParts.Below.VALUE, stacked = stacked, value = show.value)
                With.SECOND -> Part(Kind.PAIR, x, y, w, h, gesture = show.gesture, stacked = stacked)
                With.NONE -> Part(Kind.ICON, x, y, w, h, below = below, value = show.value)
            }
            else -> Part(Kind.ICON, x, y, w, h, below = below, value = show.value)
        }

        /** The content laid from column [x], row [y], [w] wide, on [rows] rows (null: as tall as it is). */
        fun content(x: Int, y: Int, w: Int, rows: Int?): List<Part> {
            if (rows != null && rows <= 0) return emptyList()
            return when {
                summary && body -> when {
                    rows == null -> listOf(Part(Kind.SUMMARY, x, y, w, 1), Part(Kind.BODY, x, y + 1, w, 1, grows = true))
                    rows >= 2 -> listOf(Part(Kind.SUMMARY, x, y, w, 1), Part(Kind.BODY, x, y + 1, w, rows - 1))
                    bodyFirst -> listOf(Part(Kind.BODY, x, y, w, 1))
                    else -> listOf(Part(Kind.SUMMARY, x, y, w, 1))
                }
                summary -> listOf(Part(Kind.SUMMARY, x, y, w, rows ?: 1))
                body -> listOf(Part(Kind.BODY, x, y, w, rows ?: 1, grows = rows == null))
                else -> emptyList()
            }
        }

        if (column) {
            val hasContent = summary || body
            return if (width - 1 >= 2 && hasContent) {
                listOfNotNull(head(0, 0, 1, 2, stacked = true)) + content(1, 0, width - 1, height)
            } else {
                // Too narrow for the content beside it: the column across the width, the content under it
                val under = content(0, 2, width, height?.minus(2))
                val headRows = if (under.isEmpty() && height != null) height else 2
                listOfNotNull(head(0, 0, width, headRows, stacked = true)) + under
            }
        }

        // The head in a row, or the icon alone, or nothing
        val natural = when {
            !iconShown && with != With.NONE -> 2
            !iconShown -> 0
            headInRow && with == With.SECOND -> 2
            headInRow -> 2
            else -> 1
        }.coerceAtMost(width)
        if (natural == 0) {
            return content(0, 0, width, height)
        }
        val beside = summary && width - natural >= 2
        if (beside) {
            // The summary beside the head, the body alone under them
            val rowsLeft = height?.minus(1)
            val under = if (body && (rowsLeft == null || rowsLeft > 0)) listOf(Part(Kind.BODY, 0, 1, width, rowsLeft ?: 1, grows = rowsLeft == null)) else emptyList()
            val rows = if (under.isEmpty() && height != null) height else 1
            return listOfNotNull(head(0, 0, natural, rows, stacked = false), Part(Kind.SUMMARY, natural, 0, width - natural, rows)) + under
        }
        val under = content(0, 1, width, height?.minus(1))
        val rows = if (under.isEmpty() && height != null) height else 1
        // Alone on its row, the head takes its width; a pair keeps its two cells, centred
        val laid = if (headInRow && with == With.SECOND) head((width - 2) / 2, 0, 2, rows, stacked = false) else head(0, 0, width, rows, stacked = false)
        return listOfNotNull(laid) + under
    }
}

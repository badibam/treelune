package app.treelune.core.look

import android.content.Context
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.icons.Icons
import app.treelune.core.themes.IconColor
import app.treelune.core.themes.Texture
import org.json.JSONObject

/**
 * How a thing of the app shows itself on its tile and its page (docs/BRICKS.md, « Look »): a
 * zone, a tool, a variable, a routine, a Task, a readout. Its name, a description, an icon, the
 * icon's colour, a texture, the size its tile takes in its grid (TileSize) and what the tile
 * shows: a thing's choices (TileShow), its parts laid from them; a zone's blocks laid by hand
 * (TileParts). Each owner keeps it where it keeps the rest — a zone and a variable in their
 * columns, a tool in its config — under the same keys, read and checked here.
 */
data class Look(
    val name: String,
    val description: String?,
    val iconName: String?,
    val iconColor: String?,
    val texture: String?,
    val tileSize: TileSize,
    val parts: List<TileParts.Part>,
    val show: TileShow.Show? = null,
    /** What a thing's choices ask for and its size does not hold (TileLay), items by their key, buttons by their gesture. */
    val notShown: List<String> = emptyList()
) {
    /** The parts its tile shows: those in its frame. */
    val shownParts: List<TileParts.Part> get() = TileLayouts.shown(parts, tileSize)

    /** How its tile is framed (TileForm). */
    val form: TileForm get() = TileForm.of(tileSize, shownParts)
}

/**
 * What an owner's look allows.
 *
 * @property nameKey Where its name is kept: `name`, or `label` for a variable, whose `name` is the
 *   one formulas write
 * @property nameLabel The shared string that names the name in a form
 * @property schemaPrefix The shared strings that tell the AI each setting: `<prefix>name`,
 *   `<prefix>description`, `<prefix>icon_name`, `<prefix>icon_color`, `<prefix>texture`,
 *   `<prefix>tile_size`
 * @property defaultSize The size a new one's tile takes
 * @property offer What its tile can show (TileOffer); a zone's is not read
 * @property zone Whether it is a zone, whose tile lays its blocks by hand, its pieces among them
 * @property defaultIcon The icon a new one takes, and the one it shows without its own; null when
 *   an icon is optional, the tile its name alone without one
 * @property suggestedIcons Where the icon picker starts
 */
data class LookSpec(
    val nameKey: String,
    val nameLabel: String,
    val schemaPrefix: String,
    val defaultSize: TileSize,
    val defaultIcon: String?,
    val suggestedIcons: List<String>,
    val offer: TileOffer,
    val zone: Boolean = false
) {
    /** The key what its tile shows is kept under: a zone's blocks, a thing's choices. */
    val tileKey: String get() = if (zone) TileParts.KEY else TileShow.KEY

    /** The sizes its tile takes: a zone's all, a thing's those of TileLayouts.thingTakes. */
    val sizes: List<TileSize> get() = if (zone) TileSize.ALL else TileLayouts.THING_SIZES

    /** A new thing's choices: the default, as far as it has what it shows. */
    val defaultShow: TileShow.Show get() = TileShow.default(offer)

    /** A thing's parts at [size], laid from [show], and what does not hold; a zone's are its own. */
    fun laid(show: TileShow.Show, size: TileSize): TileLay.Laid = TileLay.lay(show, size.width, size.height, offer, piece = false)
}

/** The look's settings, read and checked the same way for every owner. */
object Looks {

    const val DESCRIPTION = "description"
    const val ICON = "icon_name"
    const val TILE_SIZE = "tile_size"

    /** The keys a look of [spec] is kept under, beside the owner's other settings. */
    fun keys(spec: LookSpec): List<String> = listOf(spec.nameKey, DESCRIPTION, ICON, IconColor.KEY, Texture.KEY, TILE_SIZE, spec.tileKey)

    /** [size] in words, as the size's choice shows it: « 2 × 3 », « 4 × as tall as its content ». */
    fun sizeLabel(size: TileSize, text: (String) -> String): String =
        if (size.followsContent) text("tile_size_content") else text("tile_size_cells").format(size.width, size.height)

    /**
     * The look's settings, declared with the fields: the form and the AI's schema are generated
     * from them. The icon is checked against the icon index, the colour and the texture with
     * their names, by [check].
     */
    fun nodes(spec: LookSpec, text: (String) -> String): List<SettingNode> {
        fun field(name: String, label: String, type: FieldType, config: Map<String, Any>, required: Boolean = false, default: Any? = null, help: String? = null) =
            SettingNode.Field(FieldDefinition(name, label, text("${spec.schemaPrefix}$name"), type, false, config), required = required, default = default, help = help?.let { SettingNode.Help(text(it)) })
        val sizes = spec.sizes
        return listOf(
            field(spec.nameKey, text(spec.nameLabel), FieldType.TEXT, mapOf("length" to TextLength.SHORT.name), required = true),
            field(DESCRIPTION, text("label_description"), FieldType.TEXT, mapOf("length" to TextLength.MEDIUM.name)),
            field(ICON, text("label_icon"), FieldType.TEXT, mapOf("length" to TextLength.SHORT.name), default = spec.defaultIcon),
            field(IconColor.KEY, text("label_color"), FieldType.CHOICE, mapOf("options" to IconColor.options(text))),
            field(Texture.KEY, text("label_texture"), FieldType.CHOICE, mapOf("options" to Texture.options(text)), help = if (spec.zone) "help_texture_zone" else "help_texture"),
            field(TILE_SIZE, text("tools_config_label_tile_size"), FieldType.CHOICE,
                mapOf("options" to ChoiceSettings.storedOptions(sizes.map { it.stored }, sizes.associate { it.stored to sizeLabel(it, text) })),
                default = spec.defaultSize.stored),
            if (spec.zone) TileParts.node(text) else TileShow.node(text)
        )
    }

    /** The look kept in [values]: a missing icon read as [LookSpec.defaultIcon]; a thing's missing choices as its default ([LookSpec.defaultShow]), a zone's missing blocks as its size's first ones. */
    fun read(spec: LookSpec, values: JSONObject): Look {
        val size = values.text(TILE_SIZE)?.let { requireNotNull(TileSize.parse(it)) { "No tile size '$it'" } } ?: spec.defaultSize
        val show = if (spec.zone) null else show(values) ?: spec.defaultShow
        val laid = show?.let { spec.laid(it, size) }
        return Look(
            name = values.optString(spec.nameKey),
            description = values.text(DESCRIPTION),
            iconName = values.text(ICON) ?: spec.defaultIcon,
            iconColor = values.text(IconColor.KEY),
            texture = values.text(Texture.KEY),
            tileSize = size,
            parts = laid?.parts ?: parts(values) ?: TileLayouts.zoneDefault(size),
            show = show,
            notShown = laid?.left.orEmpty()
        )
    }

    /** A zone's blocks kept in [values], as an array (a result) or its text (a column); null when none are kept. */
    fun parts(values: JSONObject): List<TileParts.Part>? = when (val kept = if (values.isNull(TileParts.KEY)) null else values.opt(TileParts.KEY)) {
        null -> null
        else -> TileParts.read(kept.toString())
    }

    /** A thing's choices kept in [values], as an object (a config) or its text (a column); null when none are kept. */
    fun show(values: JSONObject): TileShow.Show? = when (val kept = if (values.isNull(TileShow.KEY)) null else values.opt(TileShow.KEY)) {
        null -> null
        else -> TileShow.read(kept.toString())
    }

    /** What checking a look comes to: kept, its icon maybe stored under its current name, what its tile's size leaves out named, or refused. */
    sealed interface Checked {
        data class Kept(val renamedFrom: String? = null, val renamedTo: String? = null, val notShown: List<String> = emptyList()) : Checked {
            /** Said in a write's result: a former icon name stored under the current one, what the tile is asked to show and its size does not hold. */
            fun report(): Map<String, Any> = buildMap {
                if (renamedFrom != null && renamedTo != null) put("icon_renamed", mapOf("from" to renamedFrom, "to" to renamedTo))
                if (notShown.isNotEmpty()) put(TileShow.NOT_SHOWN, notShown)
            }
        }
        data class Refused(val message: String) : Checked
    }

    /**
     * The look in [values] checked and brought to its stored form, in place: a description, an
     * icon, a colour or a texture given as null or blank is taken out (how a write empties it); an
     * icon is a Lucide name, a former one stored under the name it became, one that names no
     * icon refused; a colour and a texture are of their names; a texture ICON needs an icon to
     * repeat, the owner's or its default; the size is one the owner takes ([LookSpec.sizes]).
     *
     * A thing's choices (TileShow) are given as an object; left out, they stay [before]'s, or
     * none (its default, LookSpec.defaultShow); checked against what it offers, the gesture each of its buttons names by
     * [gestureHeld] (null for the thing, and the name). A zone's blocks (TileParts) are given as
     * a list, the whole of them; left out, they stay [before]'s — following the size when they
     * were its first ones, so that a size changed alone keeps a tile nobody laid by hand as it
     * was —, a new zone's taking its size's first ones (TileLayouts.zoneDefault); checked by TileLayouts.check, its pieces' choices
     * against their things' offers in [pieces], by id, a piece new to the tile naming a thing
     * there, the gestures a piece names by [gestureHeld] (its thing's id, and the name).
     *
     * A name and a description hold within what their inputs take, whoever writes. Only an icon, a
     * name or a description that changes from [before]'s is checked: a thing saved again with the
     * one it already had stays savable.
     */
    fun check(spec: LookSpec, values: JSONObject, before: JSONObject?, context: Context, pieces: Map<String, TileOffer>? = null,
              gestureHeld: (thing: String?, name: String) -> Boolean = { _, _ -> true }): Checked {
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        listOf(DESCRIPTION, ICON, IconColor.KEY, Texture.KEY).forEach { key -> if (values.has(key) && values.text(key) == null) values.remove(key) }
        listOf(spec.nameKey to TextLength.SHORT, DESCRIPTION to TextLength.MEDIUM).forEach { (key, length) ->
            val given = values.text(key) ?: return@forEach
            if (given.length > length.getLimit() && given != before?.text(key)) return Checked.Refused(s.shared("look_error_too_long").format(key, given.length, length.getLimit()))
        }
        var kept = Checked.Kept()
        values.text(ICON)?.takeIf { it != before?.text(ICON) }?.let { given ->
            val stored = Icons.storedName(context, given) ?: return Checked.Refused(s.shared("service_error_icon_unknown").format(given))
            if (stored != given) {
                values.put(ICON, stored)
                kept = Checked.Kept(renamedFrom = given, renamedTo = stored)
            }
        }
        val color = values.text(IconColor.KEY)
        if (!IconColor.accepts(color)) return Checked.Refused(s.shared("service_error_icon_color_unknown").format(color, IconColor.NAMES.joinToString(", ")))
        Texture.refusal(values.text(Texture.KEY), values.text(ICON) ?: spec.defaultIcon.orEmpty(), s::shared)?.let { return Checked.Refused(it) }
        values.text(TILE_SIZE)?.let { size ->
            if (TileSize.parse(size) == null) return Checked.Refused(s.shared("look_error_tile_size").format(size, TileSize.ALL.joinToString(", ") { it.stored }))
        }
        val size = values.text(TILE_SIZE)?.let { TileSize.ofStored(it) } ?: spec.defaultSize
        if (size !in spec.sizes) return Checked.Refused(s.shared("look_error_tile_size").format(size.stored, spec.sizes.joinToString(", ") { it.stored }))
        if (!spec.zone) {
            // A thing's choices: given, read and checked against what it offers; left out, those it had, or the default
            val show = if (values.has(TileShow.KEY) && !values.isNull(TileShow.KEY)) {
                (TileShow.of(values.get(TileShow.KEY)) as? TileShow.Given.Read)?.show
                    ?: return Checked.Refused(s.shared("tile_error_show").format(values.get(TileShow.KEY).toString()))
            } else before?.let { show(it) }
            show?.let { given ->
                TileShow.check(given, spec.offer)?.let { problem -> return Checked.Refused(s.shared(problem.key).format(*problem.args.toTypedArray())) }
                given.buttons.firstOrNull { !gestureHeld(null, it) }?.let { return Checked.Refused(s.shared("tile_error_show_gesture").format(it)) }
                values.put(TileShow.KEY, TileShow.json(given))
            } ?: values.remove(TileShow.KEY)
            return kept.copy(notShown = spec.laid(show ?: spec.defaultShow, size).left)
        }
        // A zone's blocks: given, or those it had — its size's first ones following its size —, or its size's first ones
        val parts = when (val given = if (values.has(TileParts.KEY) && !values.isNull(TileParts.KEY)) values.get(TileParts.KEY) else null) {
            null -> {
                val sizeBefore = before?.text(TILE_SIZE)?.let { TileSize.parse(it) }
                val partsBefore = before?.let { parts(it) }
                when {
                    partsBefore == null -> TileLayouts.zoneDefault(size)
                    sizeBefore != null && sizeBefore != size && partsBefore == TileLayouts.zoneDefault(sizeBefore) -> TileLayouts.zoneDefault(size)
                    else -> partsBefore
                }
            }
            else -> readParts(given) ?: return Checked.Refused(s.shared("tile_error_parts").format(given))
        }
        TileLayouts.check(parts, size, pieces.orEmpty())?.let { problem ->
            return Checked.Refused(s.shared(problem.key).format(*problem.args.toTypedArray()))
        }
        val heldBefore = before?.let { parts(it) }.orEmpty().mapNotNull { it.thing }.toSet()
        parts.forEachIndexed { i, part ->
            if (part.thing != null && part.thing !in pieces.orEmpty() && part.thing !in heldBefore) return Checked.Refused(s.shared("tile_error_piece_unknown").format(i + 1, part.thing))
            part.show?.buttons?.firstOrNull { !gestureHeld(part.thing, it) }?.let { return Checked.Refused(s.shared("tile_error_part_gesture").format(i + 1, it)) }
        }
        values.put(TileParts.KEY, org.json.JSONArray(TileParts.write(parts)))
        // What each piece in the frame asks for and its block does not hold, led by its block's number
        val left = parts.withIndex().filter { (_, part) -> TileLayouts.inFrame(part, size) }.flatMap { (i, part) ->
            val offer = pieces.orEmpty()[part.thing]
            if (part.show == null || offer == null) emptyList() else TileLay.lay(part.show, part.width, part.height, offer, piece = true).left.map { "${i + 1}:$it" }
        }
        return kept.copy(notShown = left)
    }

    /** Parts given by a command, a list or its text; null when they do not read. */
    private fun readParts(given: Any): List<TileParts.Part>? = (TileParts.of(given) as? TileParts.Given.Read)?.parts

    /** A text setting as kept: null when absent, JSON null or blank. */
    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }
}

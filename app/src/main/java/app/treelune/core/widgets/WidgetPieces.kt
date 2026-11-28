package app.treelune.core.widgets

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.gestures.Gestures
import app.treelune.core.gestures.PieceGestures
import app.treelune.core.look.TilePieces
import app.treelune.core.navigation.Place
import app.treelune.core.tools.IconSecond
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.components.SectionTile
import app.treelune.core.ui.components.appPieceTiles
import app.treelune.core.utils.LogManager

/**
 * A widget's pieces as they are drawn now (docs/UI.md, « Widgets »), each read outside any
 * screen: its look, what its second cell shows, what a touch does.
 */
object WidgetPieces {

    /** What a touch on a widget's cell does. */
    sealed interface Touch {
        /** The app opened on [address] (Place.address): the thing, as a notification opens it. */
        data class Open(val address: String) : Touch

        /** The app opened on [address], then [gesture] of [thingId] played there: a gesture that opens something (a form, a window, a conversation). */
        data class OpenGesture(val address: String, val thingId: String, val gesture: String) : Touch

        /** [gesture] of [thingId] played without opening the app (WidgetGestureReceiver): a gesture that opens nothing. */
        data class Play(val thingId: String, val gesture: String) : Touch
    }

    /** What a piece shows in its second cell, or under its icon for a readout and a variable. */
    sealed interface Second {
        /** Its gesture's button, which [touch] plays. */
        data class Gesture(val action: ButtonAction, val touch: Touch) : Second
        /** What waits, counted (IconCount): a check for none. */
        data class Count(val count: Int) : Second
        /** A readout's core or a variable's first value, in the readout's state colour. */
        data class Value(val text: String, val color: app.treelune.core.themes.TagColor?) : Second
    }

    /**
     * One piece: its name, icon and colour; its form; its [second], null for its icon alone; the
     * [mark] of an icon that acts, its gesture's symbol; whether something of it waits; what
     * touching its icon does.
     */
    data class Piece(
        val id: String,
        val name: String,
        val iconName: String?,
        val color: app.treelune.core.themes.TagColor?,
        val form: TilePieces.Form,
        val second: Second?,
        val mark: ButtonAction?,
        val waiting: Boolean,
        val touch: Touch
    ) {
        /** Whether it takes two cells: a pair whose second cell stands beside or under its icon, not a value under it. */
        val paired: Boolean get() = form == TilePieces.Form.PAIR && (second is Second.Gesture || second is Second.Count)
    }

    /**
     * The pieces [stored] lists that are still in the app, in its order: one whose thing is gone is
     * left out, the list not being cleaned (TilePieces), so that undoing the deletion brings it back.
     */
    suspend fun of(stored: List<TilePieces.Piece>, context: Context): List<Piece> {
        if (stored.isEmpty()) return emptyList()
        val coordinator = Coordinator(context)
        val held = appPieceTiles(coordinator).getOrThrow().associateBy { it.second.id }
        val waiting = counts(coordinator, "tools.waiting", "tools") + counts(coordinator, "routines.waiting", "routines")
        return stored.mapNotNull { piece -> held[piece.id]?.let { (zoneId, tile) -> piece(piece, tile, zoneId, waiting, context) } }
    }

    private suspend fun piece(stored: TilePieces.Piece, tile: SectionTile, zoneId: String, waiting: Map<String, Int>, context: Context): Piece {
        val open = Touch.Open(placeOf(tile, zoneId).address)
        val gesture = gestureOf(stored, tile, zoneId, context)
        val counted = tile is SectionTile.Tool && ToolTypeManager.getToolType(tile.tool.tooltype)?.tileSecond == IconSecond.WAITING
        val second: Second? = when (stored.form) {
            TilePieces.Form.ICON -> null
            TilePieces.Form.ACTS -> null
            TilePieces.Form.PAIR -> when {
                gesture != null -> gesture
                counted -> Second.Count(waiting[tile.id] ?: 0)
                tile is SectionTile.Readout -> app.treelune.core.readouts.ui.readoutShown(tile.id, context).let { Second.Value(it.core, it.color) }
                tile is SectionTile.Variable -> Second.Value(app.treelune.core.ui.variables.variableValues(tile.variable, context).firstOrNull()?.text.orEmpty(), null)
                // A state (a Goal's verdict) is computed by its tile alone: the icon shows alone
                else -> null
            }
        }
        val acts = stored.form == TilePieces.Form.ACTS && gesture != null
        return Piece(
            id = tile.id,
            name = tile.look.name,
            iconName = tile.look.iconName,
            color = app.treelune.core.themes.IconColor.of(tile.look.iconColor),
            form = if (stored.form == TilePieces.Form.ACTS && gesture == null) TilePieces.Form.ICON else stored.form,
            second = second,
            mark = if (acts) gesture!!.action else null,
            // What waits counted in the second cell is not marked again
            waiting = !(counted && second != null) && (waiting[tile.id] ?: 0) > 0,
            touch = if (acts) gesture!!.touch else open
        )
    }

    /** The gesture [stored] names, as it shows and plays now; null when it names none. */
    private suspend fun gestureOf(stored: TilePieces.Piece, tile: SectionTile, zoneId: String, context: Context): Second.Gesture? {
        val name = stored.gesture ?: return null
        val address = placeOf(tile, zoneId).address
        return when (tile) {
            is SectionTile.Tool -> {
                val type = ToolTypeManager.getToolType(tile.tool.tooltype) ?: return null
                val gestures = PieceGestures.ofTool(tile.tool.tooltype, org.json.JSONObject(tile.tool.config_json), context)
                val declared = Gestures.find(gestures.offered, name)
                // A gesture held but not offered now (its shortcut gone) plays at once, to say so
                val action = type.gestureNow(tile.tool, name, context) ?: ButtonAction.ADD
                Second.Gesture(action, if (declared?.opens == true) Touch.OpenGesture(address, tile.id, name) else Touch.Play(tile.id, name))
            }
            is SectionTile.TaskTile -> Second.Gesture(ButtonAction.START, Touch.Play(tile.id, name))
            is SectionTile.Routine ->
                if (tile.routine.invites) Second.Gesture(ButtonAction.AI_CHAT, Touch.OpenGesture(address, tile.id, name))
                else Second.Gesture(ButtonAction.START, Touch.Play(tile.id, name))
            is SectionTile.Variable, is SectionTile.Readout -> null
        }
    }

    /** The place a piece's icon opens: its page; a readout's target, or its zone without one. */
    fun placeOf(tile: SectionTile, zoneId: String): Place = when (tile) {
        is SectionTile.Tool -> Place.Tool(tile.id, zoneId)
        is SectionTile.Variable -> Place.Variable(zoneId, tile.id)
        is SectionTile.TaskTile -> Place.Task(tile.id, zoneId)
        is SectionTile.Routine -> Place.Routine(tile.id, zoneId)
        is SectionTile.Readout -> app.treelune.core.readouts.ui.targetPlace(tile.readout) ?: Place.Zone(zoneId)
    }

    /** The counts [operation] gives under [key], by id; none when it fails, logged. */
    private suspend fun counts(coordinator: Coordinator, operation: String, key: String): Map<String, Int> {
        val result = coordinator.processUserAction(operation, emptyMap())
        if (!result.isSuccess) {
            LogManager.ui("Widget: $operation not read: ${result.error}", "ERROR")
            return emptyMap()
        }
        return (result.data?.get(key) as? Map<*, *>)?.entries?.associate { it.key.toString() to (it.value as Number).toInt() }.orEmpty()
    }
}

package app.treelune.core.gestures

import android.content.Context
import app.treelune.core.ai.data.RoutineSettings
import app.treelune.core.database.AppDatabase
import app.treelune.core.look.TilePieces
import app.treelune.core.strings.StringsContext
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.ui.ButtonAction
import org.json.JSONObject

/**
 * The gestures of one thing that may be a piece of a tile (docs/BRICKS.md, « Gesture »).
 *
 * @property offered The gestures chosen from now
 * @property default The one the piece receives when it starts to show one
 * @property held Whether a stored name is one of its type's closed list: one its config does not
 *   offer now (a Tracking's shortcut removed since) stays the piece's, and says so when touched
 */
class PieceGestures(val offered: List<Gesture>, val default: Gesture?, val held: (String) -> Boolean) {

    companion object {
        /** A thing without gestures: a variable, a readout, a tool whose type has none. */
        val NONE = PieceGestures(emptyList(), null) { false }

        private fun single(gesture: Gesture) = PieceGestures(listOf(gesture), gesture) { it == gesture.name }

        fun ofTool(tooltype: String, config: JSONObject, context: Context): PieceGestures {
            val type = requireNotNull(ToolTypeManager.getToolType(tooltype)) { "No tool type '$tooltype'" }
            return PieceGestures(type.gestures(config, context), type.defaultGesture(config, context)) { type.holdsGesture(config, it) }
        }

        fun ofTask(context: Context) = single(Gestures.start(context, ButtonAction.START, opens = false))

        /**
         * A routine's of [usage] (RoutineSettings): run, or its conversation opened when it invites to
         * one; then, on the app's tiles, the other of the two where its usage allows both.
         */
        fun ofRoutine(usage: String, context: Context): PieceGestures {
            val s = app.treelune.core.strings.Strings.`for`(context = context)
            val invites = RoutineSettings.invites(usage)
            val start = Gestures.start(context, if (invites) ButtonAction.AI_CHAT else ButtonAction.START, opens = invites)
            val other = when {
                invites && RoutineSettings.runsAlone(usage) -> Gesture(Gestures.RUN, ButtonAction.START, s.shared("gesture_run"), opens = false, tileOnly = true)
                !invites && RoutineSettings.opensAsConversation(usage) -> Gesture(Gestures.CHAT, ButtonAction.AI_CHAT, s.shared("gesture_chat"), opens = true, tileOnly = true)
                else -> null
            }
            return PieceGestures(listOfNotNull(start, other), start) { it in ROUTINE }
        }

        /** The closed list of a routine's gestures, whatever its usage. */
        private val ROUTINE = setOf(Gestures.START, Gestures.CHAT, Gestures.RUN)

        /** The gestures of each piece of [zoneId], by id: its tools, variables, routines, Tasks and readouts. */
        suspend fun ofZone(zoneId: String, database: AppDatabase, context: Context): Map<String, PieceGestures> = buildMap {
            database.toolInstanceDao().getToolInstancesByZone(zoneId).forEach { put(it.id, ofTool(it.tooltype, JSONObject(it.config_json), context)) }
            database.variableDao().getByZone(zoneId).forEach { put(it.id, NONE) }
            database.aiDao().getRoutinesByZone(zoneId).forEach { put(it.id, ofRoutine(it.usage, context)) }
            database.taskDao().getByZone(zoneId).forEach { put(it.id, ofTask(context)) }
            database.readoutDao().getByZone(zoneId).forEach { put(it.id, NONE) }
        }

        /** The gestures of every piece of the app, by id: what a widget may list. */
        suspend fun ofApp(database: AppDatabase, context: Context): Map<String, PieceGestures> = buildMap {
            database.zoneDao().getAllZones().forEach { zone -> ofZone(zone.id, database, context).forEach { (id, gestures) -> put(id, gestures.outside()) } }
        }
    }

    /** Those a widget may show: all but the tiles' own ([Gesture.tileOnly]). */
    fun outside(): PieceGestures {
        val tiles = offered.filter { it.tileOnly }.map { it.name }.toSet()
        return PieceGestures(offered.filter { !it.tileOnly }, default) { it !in tiles && held(it) }
    }
}

/** The pieces of a tile as they are about to be written, whoever writes them: the one check of their forms and gestures. */
object PieceCheck {

    sealed interface Outcome
    data class Kept(val pieces: List<TilePieces.Piece>) : Outcome
    data class Refused(val message: String) : Outcome

    /**
     * [pieces] checked against the things [held], by id: none twice, each one of them, its form
     * one it can take, its gesture one of its closed list. A piece that shows a gesture and names
     * none receives the one it had, else its type's default, written with it. A piece as it was
     * [before] is not checked again: one deleted since stays in the list (TilePieces), and what
     * lists it stays savable. A [widget]'s refusals name the app rather than a zone.
     */
    fun check(pieces: List<TilePieces.Piece>, before: List<TilePieces.Piece>, held: Map<String, PieceGestures>, s: StringsContext, widget: Boolean = false): Outcome {
        pieces.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }
            ?.let { return Refused(s.shared(if (widget) "widget_error_piece_twice" else "zone_error_tile_piece_twice").format(it.key)) }
        val kept = pieces.map { piece ->
            val was = before.firstOrNull { it.id == piece.id }
            if (piece == was) return@map piece
            val gestures = held[piece.id]
                ?: if (was != null) return@map piece
                else return Refused(s.shared(if (widget) "widget_error_piece_not_held" else "zone_error_tile_piece_not_held").format(piece.id))
            val shows = showsGesture(piece.form, gestures)
            if (piece.form == TilePieces.Form.ACTS && !shows) return Refused(s.shared("zone_error_tile_piece_no_gesture").format(piece.id))
            if (!shows && piece.gesture != null) return Refused(s.shared("zone_error_tile_piece_gesture_unshown").format(piece.id, piece.gesture))
            if (piece.gesture != null && !gestures.held(piece.gesture))
                return Refused(s.shared("zone_error_tile_piece_gesture").format(piece.gesture, piece.id, gestures.offered.joinToString(", ") { it.name }))
            withGesture(piece, was?.gesture, gestures)
        }
        return Kept(kept)
    }

    /** Whether a piece of [form] shows a gesture of [gestures]: it acts, or it is the pair of a thing with gestures. */
    private fun showsGesture(form: TilePieces.Form, gestures: PieceGestures) = form != TilePieces.Form.ICON && gestures.default != null

    /** [piece] with the gesture its form shows: its own, else [former] when it holds, else the default; none when it shows none. */
    fun withGesture(piece: TilePieces.Piece, former: String?, gestures: PieceGestures): TilePieces.Piece =
        piece.copy(gesture = if (!showsGesture(piece.form, gestures)) null
            else piece.gesture ?: former?.takeIf { gestures.held(it) } ?: gestures.default!!.name)
}

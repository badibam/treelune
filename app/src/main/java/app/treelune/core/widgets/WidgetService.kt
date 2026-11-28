package app.treelune.core.widgets

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.database.AppDatabase
import app.treelune.core.gestures.PieceCheck
import app.treelune.core.gestures.PieceGestures
import app.treelune.core.look.TilePieces
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import org.json.JSONObject

/**
 * The widgets of the phone's home screen (WidgetEntity), for the widget's settings screen and the
 * widget itself; no AI command reaches them, the launcher alone placing a widget.
 *
 * Operations:
 * - widgets.get (app_widget_id): its pieces (`tile_pieces`, as a zone gives its own) and `names`;
 *   `found` false for a widget the app holds nothing of yet (one being placed)
 * - .set (app_widget_id, tile_pieces, names): written after the one check of a tile's pieces
 *   (PieceCheck), against every piece of the app; the widget drawn again at once
 * - .delete (app_widget_id): its row gone, once the launcher has removed it
 */
class WidgetService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)
    private val database by lazy { AppDatabase.getDatabase(context) }
    private val dao by lazy { database.widgetDao() }

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        return when (operation) {
            "get" -> get(params.getInt(ID))
            "set" -> set(params)
            "delete" -> {
                dao.delete(params.getInt(ID))
                OperationResult.success()
            }
            else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
    }

    private suspend fun get(id: Int): OperationResult {
        val widget = dao.get(id) ?: return OperationResult.success(mapOf("found" to false))
        return OperationResult.success(mapOf(
            "found" to true,
            TilePieces.KEY to TilePieces.toList(TilePieces.read(widget.tilePieces)),
            NAMES to widget.names
        ))
    }

    private suspend fun set(params: JSONObject): OperationResult {
        val id = params.getInt(ID)
        val given = when (val read = TilePieces.of(params.opt(TilePieces.KEY))) {
            is TilePieces.Given.Read -> read.pieces
            is TilePieces.Given.Refused -> return OperationResult.error(s.shared("zone_error_tile_piece_form").format(read.given))
        }
        val before = TilePieces.read(dao.get(id)?.tilePieces)
        val pieces = when (val outcome = PieceCheck.check(given, before, PieceGestures.ofApp(database, context), s, widget = true)) {
            is PieceCheck.Kept -> outcome.pieces
            is PieceCheck.Refused -> return OperationResult.error(outcome.message)
        }
        dao.upsert(WidgetEntity(id, TilePieces.write(pieces), params.optBoolean(NAMES, true)))
        Widgets.draw(context, listOf(id))
        return OperationResult.success(mapOf(TilePieces.KEY to TilePieces.toList(pieces)))
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String =
        Strings.`for`(context = context).shared("widget_verbalize")

    companion object {
        const val ID = "app_widget_id"
        const val NAMES = "names"
    }
}

package app.treelune.core.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import app.treelune.MainActivity
import app.treelune.R
import app.treelune.core.database.AppDatabase
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.look.TilePieces
import app.treelune.core.selection.TimeResolver
import app.treelune.core.themes.PaletteMode
import app.treelune.core.utils.LogManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The widgets of the phone's home screen (docs/UI.md, « Widgets »): each a tile of pieces drawn by
 * the launcher from a description (RemoteViews), the app drawing it again at each write — the
 * events of DataChangeNotifier, every widget computed again without sorting by what its pieces
 * read —, at the start of the app's day by an alarm, and when the launcher gives it a new size.
 * No period: a piece reading a period finer than the day waits for the next write.
 */
object Widgets {

    /** The alarm's action, at the start of the app's day. */
    const val ACTION_DAY = "app.treelune.action.WIDGETS_DAY"

    /** How long a burst of writes is let finish before the widgets are drawn once for all of it. */
    private const val SETTLE_MS = 500L

    /** A cell's name under its icon, in dp: one line of 12 sp and its margin. */
    private const val NAME_DP = 16

    /** A cell's image at most, in dp: about a launcher's icon, which the image does not outgrow. */
    private const val IMAGE_MAX_DP = 72

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val drawing = Mutex()

    /** The app's writes followed for as long as the process lives: from the process's start (TreeluneApplication). */
    fun watch(context: Context) {
        val app = context.applicationContext
        scope.launch {
            DataChangeNotifier.changes.collectLatest {
                delay(SETTLE_MS)
                drawAll(app)
            }
        }
    }

    /** Every widget the launcher holds drawn again, the start of the next day's alarm set. */
    suspend fun drawAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, WidgetProvider::class.java)).toList()
        if (ids.isEmpty()) return
        draw(context, ids)
        armDay(context)
    }

    /** The widgets [ids] drawn again, one at a time; one that fails is logged, the others drawn. */
    suspend fun draw(context: Context, ids: List<Int>) = drawing.withLock {
        val manager = AppWidgetManager.getInstance(context)
        val dao = AppDatabase.getDatabase(context).widgetDao()
        for (id in ids) {
            try {
                manager.updateAppWidget(id, views(context, id, dao.get(id), manager.getAppWidgetOptions(id)))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogManager.ui("Widget $id not drawn: ${e.message}", "ERROR", e)
            }
        }
    }

    /** The views of the widget [id], which holds [widget] (null while it is being placed), at the size [options] give. */
    private suspend fun views(context: Context, id: Int, widget: WidgetEntity?, options: Bundle): RemoteViews {
        val pieces = widget?.let { WidgetPieces.of(TilePieces.read(it.tilePieces), context) }.orEmpty()
        if (widget == null || pieces.isEmpty()) return message(context, id)
        // Its size as the phone held upright shows it: its narrowest width, its tallest height
        val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 40
        val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 40
        val plan = WidgetLayout.plan(WidgetLayout.cells(widthDp), WidgetLayout.cells(heightDp), pieces.map { if (it.paired) 2 else 1 })
        val density = context.resources.displayMetrics.density
        val nameDp = if (widget.names) NAME_DP else 0
        val cellWidthDp = widthDp / plan.columns
        val cellHeightDp = heightDp / plan.rows
        val side = (minOf(cellWidthDp, cellHeightDp - nameDp, IMAGE_MAX_DP).coerceAtLeast(16) * density).toInt()

        // Each cell of the grid, row by row: a piece's icon, a pair's second cell, or nothing
        val cells = Array(plan.rows) { arrayOfNulls<Cell>(plan.columns) }
        plan.placed.forEach { placed ->
            val piece = pieces[placed.index]
            cells[placed.row][placed.column] = Cell.Icon(piece)
            if (placed.cells == 2) {
                val second = if (plan.direction == WidgetLayout.Direction.COLUMN) placed.row + 1 to placed.column else placed.row to placed.column + 1
                cells[second.first][second.second] = Cell.Second(piece)
            }
        }

        val root = RemoteViews(context.packageName, R.layout.widget)
        var index = 0
        cells.forEach { row ->
            val line = RemoteViews(context.packageName, R.layout.widget_line)
            row.forEach { cell ->
                line.addView(R.id.widget_cells, cell(context, id, index++, cell, side, widget.names))
            }
            root.addView(R.id.widget_lines, line)
        }
        return root
    }

    /** What stands in one cell of a widget. */
    private sealed interface Cell {
        data class Icon(val piece: WidgetPieces.Piece) : Cell
        data class Second(val piece: WidgetPieces.Piece) : Cell
    }

    private fun cell(context: Context, widgetId: Int, index: Int, cell: Cell?, side: Int, names: Boolean): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_cell)
        fun images(draw: (PaletteMode) -> android.graphics.Bitmap) {
            views.setImageViewBitmap(R.id.widget_light, draw(PaletteMode.LIGHT))
            views.setImageViewBitmap(R.id.widget_dark, draw(PaletteMode.DARK))
        }
        when (cell) {
            null -> views.setViewVisibility(R.id.widget_name, if (names) View.INVISIBLE else View.GONE)
            is Cell.Icon -> {
                val piece = cell.piece
                val value = piece.second as? WidgetPieces.Second.Value
                images { mode -> WidgetDrawing.icon(context, piece.iconName, piece.color, mode, side, piece.mark, piece.waiting, value) }
                views.setContentDescription(R.id.widget_cell, piece.name)
                // A value under its icon takes the name's place
                if (names && value == null) views.setTextViewText(R.id.widget_name, piece.name)
                else views.setViewVisibility(R.id.widget_name, if (names) View.INVISIBLE else View.GONE)
                views.setOnClickPendingIntent(R.id.widget_cell, pending(context, widgetId, index, piece.touch))
            }
            is Cell.Second -> {
                val piece = cell.piece
                when (val second = piece.second) {
                    is WidgetPieces.Second.Gesture -> {
                        images { mode -> WidgetDrawing.gesture(context, second.action, piece.color, mode, side) }
                        views.setOnClickPendingIntent(R.id.widget_cell, pending(context, widgetId, index, second.touch))
                    }
                    is WidgetPieces.Second.Count -> {
                        images { mode -> WidgetDrawing.count(context, second.count, piece.color, mode, side) }
                        views.setOnClickPendingIntent(R.id.widget_cell, pending(context, widgetId, index, piece.touch))
                    }
                    else -> {}
                }
                views.setContentDescription(R.id.widget_cell, piece.name)
                views.setViewVisibility(R.id.widget_name, if (names) View.INVISIBLE else View.GONE)
            }
        }
        return views
    }

    /** « Nothing left to show », a touch opening the widget's settings. */
    private fun message(context: Context, id: Int): RemoteViews = RemoteViews(context.packageName, R.layout.widget_message).apply {
        val settings = Intent(context, WidgetConfigActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .setData(Uri.parse("treelune-widget://$id/settings"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        setOnClickPendingIntent(R.id.widget_message, PendingIntent.getActivity(context, id, settings, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    /** What touching the cell [index] of the widget [widgetId] does, as [touch] says; its address tells it from every other cell's. */
    private fun pending(context: Context, widgetId: Int, index: Int, touch: WidgetPieces.Touch): PendingIntent {
        val address = Uri.parse("treelune-widget://$widgetId/$index")
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return when (touch) {
            is WidgetPieces.Touch.Open -> PendingIntent.getActivity(context, 0, opening(context, address, touch.address), flags)
            is WidgetPieces.Touch.OpenGesture -> PendingIntent.getActivity(context, 0, opening(context, address, touch.address)
                .putExtra(MainActivity.EXTRA_GESTURE_THING, touch.thingId).putExtra(MainActivity.EXTRA_GESTURE, touch.gesture), flags)
            is WidgetPieces.Touch.Play -> PendingIntent.getBroadcast(context, 0, Intent(context, WidgetGestureReceiver::class.java)
                .setData(address).putExtra(WidgetGestureReceiver.EXTRA_THING, touch.thingId).putExtra(WidgetGestureReceiver.EXTRA_GESTURE, touch.gesture), flags)
        }
    }

    /** The app opened on [place] from outside, back then returning to the phone's screen (MainActivity.EXTRA_FROM_OUTSIDE). */
    private fun opening(context: Context, address: Uri, place: String) = Intent(context, MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .setData(address)
        .putExtra(MainActivity.EXTRA_PLACE, place)
        .putExtra(MainActivity.EXTRA_FROM_OUTSIDE, true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The alarm that draws the widgets at the start of the app's next day (TimeResolver), replacing the one set before. */
    private fun armDay(context: Context) {
        val resolver = TimeResolver.at(System.currentTimeMillis())
        val at = resolver.startOf(resolver.today().plusDays(1))
        val intent = Intent(context, WidgetProvider::class.java).setAction(ACTION_DAY)
        val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Not exact: drawn when the phone next wakes after it, which is when the widget is seen
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, at, pending)
    }
}

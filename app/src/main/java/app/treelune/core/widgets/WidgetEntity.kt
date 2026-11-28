package app.treelune.core.widgets

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/**
 * What a widget of the phone's home screen shows (docs/UI.md, « Widgets »): the launcher holds the
 * widget, its place, its size and the number Android gives it; the app holds this row, under that
 * number. Its pieces in the form of a zone's tile (TilePieces), chosen anywhere in the app.
 *
 * Outside backups and parts: a widget's number means something only to this phone's launcher.
 * A backup restored on the same phone leaves the table as it was (BackupService), and the history
 * of writes does not keep it: no AI writes it, and an undo has nothing to bring back.
 *
 * @property appWidgetId The number Android gives the widget (AppWidgetManager)
 * @property tilePieces Its pieces, as TilePieces stores them; null for none
 * @property names Whether each piece's name shows under its icon
 */
@Entity(tableName = "widgets")
data class WidgetEntity(
    @PrimaryKey @ColumnInfo(name = "app_widget_id") val appWidgetId: Int,
    @ColumnInfo(name = "tile_pieces") val tilePieces: String?,
    val names: Boolean
)

@Dao
interface WidgetDao {
    @Query("SELECT * FROM widgets ORDER BY app_widget_id")
    suspend fun getAll(): List<WidgetEntity>

    @Query("SELECT * FROM widgets WHERE app_widget_id = :id")
    suspend fun get(id: Int): WidgetEntity?

    @Upsert
    suspend fun upsert(widget: WidgetEntity)

    @Upsert
    suspend fun upsertAll(widgets: List<WidgetEntity>)

    @Query("DELETE FROM widgets WHERE app_widget_id = :id")
    suspend fun delete(id: Int)
}

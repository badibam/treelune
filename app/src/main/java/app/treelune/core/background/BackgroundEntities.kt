package app.treelune.core.background

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/**
 * The background of a tile and its page (Background), under its owner: `zone:<id>`, `tool:<id>`,
 * `variable:<id>`, `routine:<id>`, `task:<id>`, `readout:<id>`, or `home` for the home screen's.
 * Covered by the history of writes: what is there and the programs kept change rarely.
 *
 * @property owner Whose background it is ([BackgroundOwner])
 * @property background Its stored form (BackgroundJson)
 */
@Entity(tableName = "backgrounds")
data class BackgroundEntity(
    @PrimaryKey val owner: String,
    val background: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/**
 * What changes in a background ten times a day (BackgroundState): its base values and the programs
 * launched, under the same owner. Out of the history, which it would fill.
 */
@Entity(tableName = "background_states")
data class BackgroundStateEntity(
    @PrimaryKey val owner: String,
    val state: String
)

@Dao
interface BackgroundDao {
    @Query("SELECT * FROM backgrounds WHERE owner = :owner")
    suspend fun get(owner: String): BackgroundEntity?

    @Query("SELECT * FROM backgrounds")
    suspend fun getAll(): List<BackgroundEntity>

    @Upsert
    suspend fun upsert(background: BackgroundEntity)

    @Query("DELETE FROM backgrounds WHERE owner = :owner")
    suspend fun delete(owner: String)

    @Query("SELECT * FROM background_states WHERE owner = :owner")
    suspend fun state(owner: String): BackgroundStateEntity?

    @Upsert
    suspend fun putState(state: BackgroundStateEntity)

    @Query("DELETE FROM background_states WHERE owner = :owner")
    suspend fun deleteState(owner: String)
}

/** Whose a background is: a thing with a tile, by its kind and id, or the home screen. */
object BackgroundOwner {
    const val HOME = "home"
    val KINDS = listOf("zone", "tool", "variable", "routine", "task", "readout")

    fun of(kind: String, id: String): String = "$kind:$id"

    /** The kind and the id of [owner], null for the home screen or a form not of this kind. */
    fun parts(owner: String): Pair<String, String>? =
        owner.substringBefore(':', "").takeIf { it in KINDS }?.let { it to owner.substringAfter(':') }

    /** Whether [owner] is of a form a background is kept under. */
    fun valid(owner: String): Boolean = owner == HOME || parts(owner)?.second?.isNotEmpty() == true
}

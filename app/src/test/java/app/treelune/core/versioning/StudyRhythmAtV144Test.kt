package app.treelune.core.versioning

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.MigrationDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Each Study tool says its rhythm, the automatic one (StudyRhythmAtV144), in the database, its history and a backup; the other tools stay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyRhythmAtV144Test {

    private val config = """{"name":"Words","new_per_day":6}"""

    private fun rhythm(config: String) = JSONObject(config).getString("rhythm")

    @Test
    fun aRhythmAlreadySaidStays() = assertNull(StudyRhythmAtV144.config("""{"rhythm":"manual"}"""))

    @Test
    fun theDatabase_itsHistory_andABackup_follow() = BundledSQLiteDriver().open(":memory:").use { connection ->
        val database = MigrationDatabase(connection)
        database.execSQL("CREATE TABLE tool_instances (id TEXT NOT NULL PRIMARY KEY, tooltype TEXT NOT NULL, config_json TEXT NOT NULL)")
        database.execSQL("CREATE TABLE history_rows (id INTEGER PRIMARY KEY AUTOINCREMENT, table_name TEXT NOT NULL, before TEXT, after TEXT)")
        database.execSQL("INSERT INTO tool_instances VALUES ('deck', 'study', ?), ('other', 'tracking', ?)", arrayOf<Any?>(config, config))
        val copy = JSONObject().put("id", "deck").put("tooltype", "study").put("config_json", config)
        database.execSQL("INSERT INTO history_rows (table_name, after) VALUES ('tool_instances', ?)", arrayOf<Any?>(copy.toString()))
        AppDatabase.MIGRATION_143_144.migrate(connection)
        fun one(sql: String) = database.query(sql).use { it.moveToFirst(); it.getString(0) }
        val migrated = one("SELECT config_json FROM tool_instances WHERE id = 'deck'")
        assertEquals("automatic", rhythm(migrated))
        assertEquals(6, JSONObject(migrated).getInt("new_per_day"))
        assertEquals(config, one("SELECT config_json FROM tool_instances WHERE id = 'other'"))
        assertEquals("automatic", rhythm(JSONObject(one("SELECT after FROM history_rows")).getString("config_json")))

        val data = JSONObject().put("tool_instances", JSONArray().put(copy))
        StudyRhythmAtV144.backup(data)
        assertEquals("automatic", rhythm(data.getJSONArray("tool_instances").getJSONObject(0).getString("config_json")))
    }
}

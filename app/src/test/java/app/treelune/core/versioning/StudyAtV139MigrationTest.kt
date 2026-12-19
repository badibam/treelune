package app.treelune.core.versioning

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.MigrationDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The migration 138 -> 139 run on the app's SQLite, over the tables it touches as they stood at
 * v138: the reviews put together, what read them following, the history's steps on a review gone
 * and its copies of the tool rewritten.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyAtV139MigrationTest {

    private fun one(database: MigrationDatabase, sql: String): String =
        database.query(sql).use { cursor -> assertTrue(sql, cursor.moveToFirst()); cursor.getString(0) }

    private fun base(name: String, second: String, then: (MigrationDatabase, () -> Unit) -> Unit) {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, name).apply { delete() }
        BundledSQLiteDriver().open(file.path).use { connection ->
            val database = MigrationDatabase(connection)
            fun data(rating: String) = """{"source_entry":{"kind":"ENTRY","id":"cane"},"direction":"d_it","rating":"$rating"}"""
            val state = """{"stability":0.21,"difficulty":6.41,"due":900,"fsrs_version":"fsrs-6"}"""
            listOf(
                "CREATE TABLE tool_instances (id TEXT NOT NULL PRIMARY KEY, tooltype TEXT NOT NULL, config_json TEXT NOT NULL)",
                "CREATE TABLE tool_data (id TEXT NOT NULL PRIMARY KEY, tool_instance_id TEXT NOT NULL, tooltype TEXT NOT NULL, timestamp INTEGER, name TEXT, data TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, extra TEXT, state TEXT)",
                "CREATE TABLE tasks (id TEXT NOT NULL PRIMARY KEY, steps_json TEXT NOT NULL, triggers_json TEXT)",
                "CREATE TABLE routines (id TEXT NOT NULL PRIMARY KEY, triggers_json TEXT)",
                "CREATE TABLE readouts (id TEXT NOT NULL PRIMARY KEY, settings_json TEXT NOT NULL)",
                "CREATE TABLE variables (id TEXT NOT NULL PRIMARY KEY, definition_json TEXT NOT NULL)",
                "CREATE TABLE session_messages (id TEXT NOT NULL PRIMARY KEY, rich_content_json TEXT)",
                "CREATE TABLE history_steps (id TEXT NOT NULL PRIMARY KEY)",
                "CREATE TABLE history_rows (id INTEGER PRIMARY KEY AUTOINCREMENT, step_id TEXT NOT NULL, table_name TEXT NOT NULL, before TEXT, after TEXT)",
                """INSERT INTO tool_instances VALUES ('deck', 'flashcards', '{"name":"Ripasso","group_by":"extra.theme","directions":[]}')""",
                """INSERT INTO variables VALUES ('v', '{"terms":{"n":{"reading":{"selection":{"target":{"kind":"TOOL_INSTANCE","id":"deck"}},"reduction":"COUNT"}}}}')""",
                "INSERT INTO history_steps VALUES ('review'), ('config')"
            ).forEach { database.execSQL(it) }
            database.execSQL("INSERT INTO tool_data VALUES ('r1', 'deck', 'flashcards', 100, NULL, ?, 100, 100, NULL, ?)", arrayOf<Any?>(data("AGAIN"), state))
            database.execSQL("INSERT INTO tool_data VALUES ('r2', 'deck', 'flashcards', 200, NULL, ?, 200, 200, NULL, ?)", arrayOf<Any?>(data("GOOD"), second.ifEmpty { state }))
            database.execSQL("INSERT INTO history_rows (step_id, table_name, after) VALUES ('review', 'tool_data', ?)",
                arrayOf<Any?>(JSONObject().put("id", "r2").put("tooltype", "flashcards").put("data", data("GOOD")).toString()))
            database.execSQL("INSERT INTO history_rows (step_id, table_name, after) VALUES ('config', 'tool_instances', ?)",
                arrayOf<Any?>(JSONObject().put("id", "deck").put("tooltype", "flashcards").put("config_json", """{"group_by":"extra.theme"}""").toString()))
            then(database) { AppDatabase.MIGRATION_138_139.migrate(connection) }
        }
        file.delete()
    }

    @Test
    fun aBaseAtV138_putsItsReviewsTogether() = base("v138.db", "") { database, migrate ->
        migrate()
        assertEquals("r1", one(database, "SELECT group_concat(id) FROM tool_data"))
        assertEquals("study|1", one(database, "SELECT tooltype || '|' || (timestamp IS NULL) FROM tool_data"))
        val state = JSONObject(one(database, "SELECT state FROM tool_data"))
        assertEquals(2, state.getJSONArray("reviews").length())
        assertEquals("GOOD", state.getString("last_rating"))
        assertEquals("lines", JSONObject(one(database, "SELECT config_json FROM tool_instances WHERE tooltype = 'study'")).getString("content"))
        assertTrue(one(database, "SELECT definition_json FROM variables").contains("\"view\":\"reviews\""))
        assertEquals("config", one(database, "SELECT group_concat(id) FROM history_steps"))
        val copy = JSONObject(one(database, "SELECT after FROM history_rows"))
        assertEquals("study", copy.getString("tooltype"))
        assertEquals("extra.theme", JSONObject(copy.getString("config_json")).getJSONArray("filter_fields").getString(0))
    }

    @Test
    fun aReviewThatDoesNotRead_stopsTheMigration() = base("v138-broken.db", "{}") { database, migrate ->
        assertThrows(Exception::class.java) { migrate() }
        assertEquals("r1,r2", one(database, "SELECT group_concat(id) FROM (SELECT id FROM tool_data ORDER BY id)"))
    }
}

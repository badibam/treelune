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

/** Each shortcut of a Study tool gets its id (StudyShortcutsAtV143), in the database, its history and a backup; the other tools stay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyShortcutsAtV143Test {

    private val config = """{"name":"Words","shortcuts":[{"name":"Été à Rome","values":{"extra.theme":["travel"]}},{"name":"Ete a Rome!"},{"name":"Kept","id":"mine"}]}"""

    private fun ids(config: String) = JSONObject(config).getJSONArray("shortcuts").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }

    private val expected = listOf("s_ete_a_rome", "s_ete_a_rome_2", "mine")

    @Test
    fun eachShortcutGetsItsOwnId_once() {
        val given = StudyShortcutsAtV143.config(config)!!
        assertEquals(expected, ids(given))
        assertEquals("travel", JSONObject(given).getJSONArray("shortcuts").getJSONObject(0).getJSONObject("values").getJSONArray("extra.theme").getString(0))
        assertNull(StudyShortcutsAtV143.config(given))
        assertNull(StudyShortcutsAtV143.config("""{"name":"None"}"""))
    }

    @Test
    fun theDatabase_itsHistory_andABackup_follow() = BundledSQLiteDriver().open(":memory:").use { connection ->
        val database = MigrationDatabase(connection)
        database.execSQL("CREATE TABLE tool_instances (id TEXT NOT NULL PRIMARY KEY, tooltype TEXT NOT NULL, config_json TEXT NOT NULL)")
        database.execSQL("CREATE TABLE history_rows (id INTEGER PRIMARY KEY AUTOINCREMENT, table_name TEXT NOT NULL, before TEXT, after TEXT)")
        database.execSQL("INSERT INTO tool_instances VALUES ('deck', 'study', ?), ('other', 'tracking', ?), ('broken', 'study', 'no json')", arrayOf<Any?>(config, config))
        val copy = JSONObject().put("id", "deck").put("tooltype", "study").put("config_json", config)
        database.execSQL("INSERT INTO history_rows (table_name, after) VALUES ('tool_instances', ?)", arrayOf<Any?>(copy.toString()))
        AppDatabase.MIGRATION_142_143.migrate(connection)
        fun one(sql: String) = database.query(sql).use { it.moveToFirst(); it.getString(0) }
        assertEquals(expected, ids(one("SELECT config_json FROM tool_instances WHERE id = 'deck'")))
        assertEquals(config, one("SELECT config_json FROM tool_instances WHERE id = 'other'"))
        assertEquals("no json", one("SELECT config_json FROM tool_instances WHERE id = 'broken'"))
        assertEquals(expected, ids(JSONObject(one("SELECT after FROM history_rows")).getString("config_json")))

        val data = JSONObject().put("tool_instances", JSONArray().put(copy))
        StudyShortcutsAtV143.backup(data)
        assertEquals(expected, ids(data.getJSONArray("tool_instances").getJSONObject(0).getString("config_json")))
    }
}

package app.treelune.core.versioning

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.MigrationDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The Goal tool type taken out at v132: every Goal goes with its entries and their files, in the
 * database and in a backup, the history's steps that hold one of them going whole; every other
 * tool, entry, file and step stays.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoalRemovedAtV132Test {

    private fun ids(database: MigrationDatabase, sql: String): List<String> =
        database.query(sql).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    @Test
    fun aBaseAtV131_losesItsGoals_theirEntries_files_andHistorySteps() {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "v131.db").apply { delete() }
        val goalCopy = JSONObject().put("id", "g-old").put("tooltype", "goal")
        val notesCopy = JSONObject().put("id", "n").put("tooltype", "notes")
        BundledSQLiteDriver().open(file.path).use { connection ->
            val database = MigrationDatabase(connection)
            listOf(
                "CREATE TABLE tool_instances (id TEXT NOT NULL PRIMARY KEY, tooltype TEXT NOT NULL)",
                "CREATE TABLE tool_data (id TEXT NOT NULL PRIMARY KEY, tool_instance_id TEXT NOT NULL, tooltype TEXT NOT NULL)",
                "CREATE TABLE files (id TEXT NOT NULL PRIMARY KEY, entry_id TEXT, tool_instance_id TEXT)",
                "CREATE TABLE history_steps (id TEXT NOT NULL PRIMARY KEY)",
                "CREATE TABLE history_rows (id INTEGER PRIMARY KEY AUTOINCREMENT, step_id TEXT NOT NULL, table_name TEXT NOT NULL, row_id TEXT NOT NULL, tool_instance_id TEXT, before TEXT, after TEXT)",
                "INSERT INTO tool_instances VALUES ('g', 'goal'), ('n', 'notes')",
                "INSERT INTO tool_data VALUES ('ga', 'g', 'goal'), ('na', 'n', 'notes')",
                "INSERT INTO files VALUES ('f-goal-entry', 'ga', NULL), ('f-goal', NULL, 'g'), ('f-notes', 'na', NULL)",
                "INSERT INTO history_steps VALUES ('s-entry'), ('s-deleted'), ('s-notes')",
                // An attempt written; a Goal deleted since, its step still undoable; a note changed
                "INSERT INTO history_rows (step_id, table_name, row_id, tool_instance_id, before, after) VALUES ('s-entry', 'tool_data', 'ga', 'g', NULL, '{}')",
                "INSERT INTO history_rows (step_id, table_name, row_id, tool_instance_id, before, after) VALUES ('s-deleted', 'tool_instances', 'g-old', NULL, '$goalCopy', NULL)",
                "INSERT INTO history_rows (step_id, table_name, row_id, tool_instance_id, before, after) VALUES ('s-notes', 'tool_instances', 'n', NULL, '$notesCopy', '$notesCopy')"
            ).forEach { database.execSQL(it) }

            AppDatabase.MIGRATION_131_132.migrate(connection)

            assertEquals(listOf("n"), ids(database, "SELECT id FROM tool_instances"))
            assertEquals(listOf("na"), ids(database, "SELECT id FROM tool_data"))
            assertEquals(listOf("f-notes"), ids(database, "SELECT id FROM files"))
            assertEquals(listOf("s-notes"), ids(database, "SELECT id FROM history_steps"))
            assertEquals(listOf("s-notes"), ids(database, "SELECT step_id FROM history_rows"))
        }
        file.delete()
    }

    @Test
    fun aBackup_losesItsGoals_theirEntries_andFileRows() {
        val data = JSONObject()
            .put("tool_instances", JSONArray().put(JSONObject().put("id", "g").put("tooltype", "goal")).put(JSONObject().put("id", "n").put("tooltype", "notes")))
            .put("tool_data", JSONArray().put(JSONObject().put("id", "ga").put("tool_instance_id", "g")).put(JSONObject().put("id", "na").put("tool_instance_id", "n")))
            .put("files", JSONArray().put(JSONObject().put("id", "f1").put("entry_id", "ga")).put(JSONObject().put("id", "f2").put("tool_instance_id", "g"))
                .put(JSONObject().put("id", "f3").put("entry_id", "na")))

        GoalRemovedAtV132.backup(data)

        fun idsOf(key: String) = data.getJSONArray(key).let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).getString("id") } }
        assertEquals(listOf("n"), idsOf("tool_instances"))
        assertEquals(listOf("na"), idsOf("tool_data"))
        assertEquals(listOf("f3"), idsOf("files"))
    }

    @Test
    fun aPartWithoutTools_isLeftAlone() {
        val data = JSONObject().put("variables", JSONArray())
        GoalRemovedAtV132.backup(data)
        assertEquals("""{"variables":[]}""", data.toString())
    }
}

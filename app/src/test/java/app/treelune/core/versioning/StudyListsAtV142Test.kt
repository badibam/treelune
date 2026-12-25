package app.treelune.core.versioning

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.MigrationDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The lists a Task sends an API (StudyListsAtV142): those of a Study tool's answers read its view, those of its cards stay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyListsAtV142Test {

    private val target = """"target":{"kind":"TOOL_INSTANCE","id":"deck"}"""
    private val today = """"period":{"start":{"relative":{"unit":"DAY","offset":0,"edge":"START"}}}"""

    private fun steps(selection: String) = """[{"kind":"call_api","api_id":"a","inputs":{"answers":{"selection":{$selection}}}}]"""

    /** The day's answers as v139 left them. */
    private val answers = steps("""$target,$today,"filters":[{"left":{"field":"state.last_rating"},"op":"in","right":{"constant":["GOOD"]}}],
        "fields":["data.source_entry","state.stability"],"sort":[{"field":"created_at","direction":"asc"}]""")

    private fun selection(steps: String) = JSONArray(steps).getJSONObject(0).getJSONObject("inputs").getJSONObject("answers").getJSONObject("selection")

    private fun assertReadsTheView(steps: String) {
        val read = selection(steps)
        assertEquals("reviews", read.getString("view"))
        assertEquals("""["data.source_entry","data.stability"]""", read.getJSONArray("fields").toString())
        assertEquals("data.rating", read.getJSONArray("filters").getJSONObject(0).getJSONObject("left").getString("field"))
        assertEquals("timestamp", read.getJSONArray("sort").getJSONObject(0).getString("field"))
        assertTrue(read.has("period"))
    }

    @Test
    fun theDaysAnswers_readTheView() = assertReadsTheView(StudyListsAtV142.steps(answers, setOf("deck"))!!)

    @Test
    fun aListOfCards_ofAnotherTool_orAlreadyOfAView_stays() {
        val sort = """"sort":[{"field":"created_at","direction":"asc"}]"""
        assertNull(StudyListsAtV142.steps(steps("""$target,"fields":["data.source_entry"],$sort"""), setOf("deck")))
        assertNull(StudyListsAtV142.steps(answers, setOf("other")))
        assertNull(StudyListsAtV142.steps(steps("""$target,"view":"reviews",$today,"fields":["data.stability"],$sort"""), setOf("deck")))
    }

    @Test
    fun theDatabase_itsHistory_andABackup_follow() = BundledSQLiteDriver().open(":memory:").use { connection ->
        val database = MigrationDatabase(connection)
        database.execSQL("CREATE TABLE tool_instances (id TEXT NOT NULL PRIMARY KEY, tooltype TEXT NOT NULL)")
        database.execSQL("CREATE TABLE tasks (id TEXT NOT NULL PRIMARY KEY, steps_json TEXT NOT NULL)")
        database.execSQL("CREATE TABLE history_rows (id INTEGER PRIMARY KEY AUTOINCREMENT, table_name TEXT NOT NULL, before TEXT, after TEXT)")
        database.execSQL("INSERT INTO tool_instances VALUES ('deck', 'study')")
        database.execSQL("INSERT INTO tasks VALUES ('t', ?), ('broken', 'deck')", arrayOf<Any?>(answers))
        database.execSQL("INSERT INTO history_rows (table_name, after) VALUES ('tasks', ?)", arrayOf<Any?>(JSONObject().put("id", "t").put("steps_json", answers).toString()))
        AppDatabase.MIGRATION_141_142.migrate(connection)
        fun one(sql: String) = database.query(sql).use { it.moveToFirst(); it.getString(0) }
        assertReadsTheView(one("SELECT steps_json FROM tasks WHERE id = 't'"))
        assertEquals("deck", one("SELECT steps_json FROM tasks WHERE id = 'broken'"))
        assertReadsTheView(JSONObject(one("SELECT after FROM history_rows")).getString("steps_json"))

        val data = JSONObject().put("tool_instances", JSONArray().put(JSONObject().put("id", "deck").put("tooltype", "study")))
            .put("tasks", JSONArray().put(JSONObject().put("id", "t").put("steps_json", answers)))
        StudyListsAtV142.backup(data)
        assertReadsTheView(data.getJSONArray("tasks").getJSONObject(0).getString("steps_json"))
        assertFalse(selection(answers).has("view"))
    }
}

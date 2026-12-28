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
import java.time.LocalDateTime
import java.time.ZoneId

/** An Agenda's whole days keep their date (WholeDaysAtV145), in the database and a backup; an event at a time and the other tools stay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WholeDaysAtV145Test {

    private val start = LocalDateTime.of(2027, 3, 10, 4, 0).atZone(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
    private val format = """{"timezone_override":"Europe/Paris","day_start_hour":4}"""
    private val whole = """{"all_day":true,"days":1}"""
    private val planned = """{"status":"planned"}"""

    private fun assertKept(state: String) = JSONObject(state).let {
        assertEquals("2027-03-10", it.getString("day"))
        assertEquals(start, it.getLong("day_for"))
        assertEquals("planned", it.getString("status"))
    }

    @Test
    fun aDateAlreadyKeptStays() =
        assertNull(WholeDaysAtV145.state(start, JSONObject(whole), """{"day":"2027-03-11"}""", PointerAtV44.Calendar.of(JSONObject(format))))

    @Test
    fun theDatabase_andABackup_keepTheDate() = BundledSQLiteDriver().open(":memory:").use { connection ->
        val database = MigrationDatabase(connection)
        database.execSQL("CREATE TABLE app_settings_categories (category TEXT NOT NULL PRIMARY KEY, settings TEXT NOT NULL)")
        database.execSQL("INSERT INTO app_settings_categories VALUES ('format', ?)", arrayOf<Any?>(format))
        database.execSQL("CREATE TABLE tool_data (id TEXT NOT NULL PRIMARY KEY, tooltype TEXT NOT NULL, timestamp INTEGER, data TEXT NOT NULL, state TEXT)")
        for ((id, type, data) in listOf(Triple("whole", "agenda", whole), Triple("timed", "agenda", "{}"), Triple("other", "tracking", whole))) {
            database.execSQL("INSERT INTO tool_data VALUES (?, ?, ?, ?, ?)", arrayOf<Any?>(id, type, start, data, planned))
        }
        AppDatabase.MIGRATION_144_145.migrate(connection)
        fun state(id: String) = database.query("SELECT state FROM tool_data WHERE id = '$id'").use { it.moveToFirst(); it.getString(0) }
        assertKept(state("whole"))
        assertEquals(planned, state("timed"))
        assertEquals(planned, state("other"))

        val data = JSONObject()
            .put("app_settings_categories", JSONArray().put(JSONObject().put("category", "format").put("settings", format)))
            .put("tool_data", JSONArray().put(JSONObject().put("tooltype", "agenda").put("timestamp", start).put("data", whole).put("state", planned)))
        WholeDaysAtV145.backup(data)
        assertKept(data.getJSONArray("tool_data").getJSONObject(0).getString("state"))
    }
}

package app.treelune.core.versioning

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.MigrationDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The v141 migration on the app's SQLite: « One column » leaves the interface settings, nothing else changes; none stored, nothing to do. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiOneColumnAtV141MigrationTest {

    private fun settings(database: MigrationDatabase): Map<String, String> = buildMap {
        database.query("SELECT category, settings FROM app_settings_categories").use { while (it.moveToNext()) put(it.getString(0), it.getString(1)) }
    }

    @Test
    fun theSettingLeaves_theOthersKept() = BundledSQLiteDriver().open(":memory:").use { connection ->
        val database = MigrationDatabase(connection)
        database.execSQL("CREATE TABLE app_settings_categories (category TEXT NOT NULL PRIMARY KEY, settings TEXT NOT NULL)")
        AppDatabase.MIGRATION_140_141.migrate(connection)
        assertTrue(settings(database).isEmpty())

        database.execSQL("INSERT INTO app_settings_categories VALUES ('ui', ?), ('format', '{\"x\":1}')", arrayOf<Any?>("""{"theme":"retro","one_column":true,"size_step":1}"""))
        AppDatabase.MIGRATION_140_141.migrate(connection)
        val after = settings(database)
        val ui = JSONObject(after.getValue("ui"))
        assertEquals(setOf("theme", "size_step"), ui.keys().asSequence().toSet())
        assertEquals("retro", ui.getString("theme"))
        assertEquals("""{"x":1}""", after["format"])
    }
}

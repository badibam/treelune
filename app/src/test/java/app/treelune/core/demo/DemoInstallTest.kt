package app.treelune.core.demo

import app.treelune.core.database.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The app's first start on a phone it was never installed on: the demo is installed whole on an
 * empty database, through the services as at the start (DemoStartup), on the app's own SQLite.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoInstallTest {

    @Test
    fun `the demo installs on an empty database at the first start`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()

        assertNull(DemoStartup.run(context))

        val database = AppDatabase.getDatabase(context)
        val zones = database.zoneDao().getAllZones().filter { it.id.startsWith(DemoContent.PREFIX) }
        assertTrue("no demo zone", zones.isNotEmpty())
        // The photos shipped, each prepared and owned by its plant's card
        for (plant in listOf("demo-plant-tomato", "demo-plant-basil", "demo-plant-chilli")) {
            assertEquals("$plant's photo", 1, database.fileDao().getForEntry(plant).size)
        }
        // Its Tasks, the API one calls; the base is shared, and other tests leave Tasks in it
        assertEquals(setOf("demo-t-weather", "demo-t-heat", "demo-t-busy-week", "demo-t-full-pace", "demo-t-evening"), database.taskDao().getAll().map { it.id }.filter { it.startsWith(DemoContent.PREFIX) }.toSet())
        assertTrue("no demo API", database.apiDao().get("demo-api-weather") != null)
        // Its Task's conditions judged at the install: the first entry that makes one true starts it
        val judged = database.conditionJudgementDao().getAll().associate { it.ownerId to it.verdict }
        assertEquals("the limit of hours, judged false at the install", false, judged["demo-t-busy-week"])
        // Every tile in its place, on a page without a hole left by one created after it
        for (zone in zones) {
            val items = app.treelune.core.grid.SectionGrid(context).items(zone.id)
            items.groupBy { it.group to it.hidden }.forEach { (section, tiles) ->
                assertTrue("${zone.id} $section", app.treelune.core.grid.Grid.isLaidOut(tiles.map { it.tile }))
            }
        }
        assertEquals("the start installs it once", null, DemoStartup.run(context))
    }
}

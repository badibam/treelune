package app.treelune.core.navigation

import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Where a thing opens (openThing), on the demo: a Task and a routine on their page, a readout, which has none, on its zone; each over the place on display. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenThingTest {

    @After
    fun backHome() = Navigator.popTo(0)

    @Test
    fun aTask_aRoutine_aReadout_openOverThePlaceOnDisplay() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        app.treelune.core.demo.DemoFixture.installed(context)
        val demo = JSONObject(context.assets.open("demo/structure.json").bufferedReader().readText())
        fun first(list: String) = demo.getJSONArray(list).getJSONObject(0).let { it.getString("id") to it.getString("zone_id") }
        val from = Place.Settings
        Navigator.push(from)
        suspend fun opened(kind: ReferenceKind, id: String): Place {
            openThing(Reference(kind, id), context)
            val top = Navigator.top
            Navigator.pop()
            assertEquals("one back returns", from, Navigator.top)
            return top
        }
        first("tasks").let { (id, zone) -> assertEquals(Place.Task(id, zone), opened(ReferenceKind.TASK, id)) }
        first("routines").let { (id, zone) -> assertEquals(Place.Routine(id, zone), opened(ReferenceKind.ROUTINE, id)) }
        first("readouts").let { (id, zone) -> assertEquals(Place.Zone(zone), opened(ReferenceKind.READOUT, id)) }
    }
}

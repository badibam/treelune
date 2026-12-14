package app.treelune.core.ui.components

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A zone's pieces read for the home screen: left while they are read, it gets nothing, never an empty zone, which it would keep and show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZonePiecesReadTest {

    @Test
    fun `a screen left while its pieces are read is given no empty zone`() = runBlocking {
        val coordinator = Coordinator(RuntimeEnvironment.getApplication())
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Home")).data!!["zone_id"] as String
        assertTrue(coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "notes", "config" to mapOf("name" to "Notes"))).isSuccess)
        assertEquals(1, zonePieceTiles(coordinator, zone).getOrThrow().size)

        var given: Result<List<SectionTile>>? = null
        launch {
            cancel()
            given = zonePieceTiles(coordinator, zone)
        }.join()
        assertNull(given)
    }
}

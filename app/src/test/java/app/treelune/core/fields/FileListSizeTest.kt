package app.treelune.core.fields

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * How a FILE field shows in a list of entries (FileField.LIST_SIZE): small by default, its key
 * absent; large accepted only for a field taking images or videos, an unknown size refused.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileListSizeTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private suspend fun notes(kinds: List<String>, size: String?) = coordinator.processUserAction("tools.create", mapOf(
        "zone_id" to coordinator.processUserAction("zones.create", mapOf("name" to "Trips")).data!!["zone_id"],
        "tooltype" to "notes",
        "config" to mapOf("name" to "Notes", "extra_fields" to listOf(mapOf("name" to "photos", "display_name" to "Photos", "type" to "FILE",
            "config" to (mapOf(FileField.KINDS to kinds) + (size?.let { mapOf(FileField.LIST_SIZE to it) } ?: emptyMap())))))))

    @Test
    fun `large for images or videos alone, small by default, an unknown size refused`() = runBlocking {
        assertTrue(notes(listOf("IMAGE"), FileField.LARGE).isSuccess)
        assertTrue(notes(listOf("AUDIO", "VIDEO"), FileField.LARGE).isSuccess)
        assertFalse(notes(listOf("AUDIO"), FileField.LARGE).isSuccess)
        assertFalse(notes(listOf("IMAGE"), "huge").isSuccess)
        assertTrue(notes(listOf("AUDIO"), null).isSuccess)

        assertTrue(FileField.large(mapOf(FileField.KINDS to listOf("IMAGE"), FileField.LIST_SIZE to FileField.LARGE)))
        assertFalse(FileField.large(mapOf(FileField.KINDS to listOf("IMAGE"))))
        assertFalse(FileField.large(mapOf(FileField.KINDS to listOf("TEXT"), FileField.LIST_SIZE to FileField.LARGE)))
    }
}

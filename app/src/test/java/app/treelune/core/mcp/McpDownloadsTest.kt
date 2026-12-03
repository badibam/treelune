package app.treelune.core.mcp

import android.content.Context
import app.treelune.core.access.AccessMask
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.files.FileEntity
import app.treelune.core.files.FileFormat
import app.treelune.core.files.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Taking a file out through the connector (docs/EXTERNAL_ACCESS.md, « Taking a file out »): an
 * address good for one fetch of a kept file, its bytes as kept; spent once used, held to the
 * client's access, none handed out while the access is closed nor for more than one answer carries.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class McpDownloadsTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @After
    fun closed() = McpDownloads.close()

    private fun get(url: String) = HttpRequest("r", "GET", url.substringAfter("https://example.org"), "", emptyMap(), ByteArray(0))

    /** An image of a tool's entry, kept with [bytes], declared [sizeBytes] long; the database is shared by the tests, each image its own id. */
    private suspend fun keptImage(bytes: ByteArray, sizeBytes: Long = bytes.size.toLong()): FileEntity {
        val coordinator = Coordinator(context)
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Dev"))
        assertTrue(zone.error, zone.isSuccess)
        val notes = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone.data!!["zone_id"], "tooltype" to "notes", "config" to mapOf("name" to "Backlog")))
        assertTrue(notes.error, notes.isSuccess)
        val row = FileEntity.image(java.util.UUID.randomUUID().toString(), null, null, notes.data!!["tool_instance_id"] as String, FileFormat.PNG, sizeBytes, 2, 2, 0L)
        Files.write(Files.file(context, row), bytes)
        AppDatabase.getDatabase(context).fileDao().insert(row)
        return row
    }

    @Test
    fun `a kept file is fetched whole from its address, the address then spent`() = runBlocking<Unit> {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val row = keptImage(bytes)
        McpDownloads.open("https://example.org", throughNode = false)
        val address = McpDownloads.address(context, row.id, AccessMask(), "Claude", { it }) as McpDownloads.Address.Ready
        assertTrue(address.url.startsWith("https://example.org/download/"))
        assertEquals("${row.id}.png", address.name)

        val answer = McpDownloads.send(context, get(address.url)) { it }
        assertEquals(200, answer.status)
        assertEquals("image/png", answer.headers["Content-Type"])
        assertArrayEquals(bytes, answer.body)

        assertEquals(404, McpDownloads.send(context, get(address.url)) { it }.status)
    }

    @Test
    fun `a file beyond the client's access is refused`() = runBlocking<Unit> {
        val row = keptImage(byteArrayOf(1))
        McpDownloads.open("https://example.org", throughNode = false)
        assertTrue(McpDownloads.address(context, row.id, AccessMask.NOTHING, "Claude", { it }) is McpDownloads.Address.Refused)
    }

    @Test
    fun `no address while the access is closed, for an unknown file, nor past what an answer carries`() = runBlocking<Unit> {
        val row = keptImage(byteArrayOf(1), sizeBytes = McpDownloads.RELAY_MAX_BYTES + 1)
        assertTrue(McpDownloads.address(context, row.id, AccessMask(), "Claude", { it }) is McpDownloads.Address.Refused)
        McpDownloads.open("https://example.org", throughNode = false)
        assertTrue(McpDownloads.address(context, "nope", AccessMask(), "Claude", { it }) is McpDownloads.Address.Refused)
        assertTrue(McpDownloads.address(context, row.id, AccessMask(), "Claude", { it }) is McpDownloads.Address.Refused)
        McpDownloads.open("https://example.org", throughNode = true)
        assertTrue(McpDownloads.address(context, row.id, AccessMask(), "Claude", { it }) is McpDownloads.Address.Ready)
    }
}

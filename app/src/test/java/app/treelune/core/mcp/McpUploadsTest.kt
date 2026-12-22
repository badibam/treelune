package app.treelune.core.mcp

import android.content.Context
import app.treelune.core.files.FileKind
import app.treelune.core.files.Files
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Sending a file through the connector (docs/EXTERNAL_ACCESS.md, « Sending a file »): an address
 * good for one file of the kind asked, the file checked and set aside, its id answered; spent once
 * used, an address asked without a name taking several, and none handed out while the access is closed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class McpUploadsTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @After
    fun closed() = McpUploads.close()

    private fun put(url: String, body: ByteArray) = HttpRequest("r", "PUT", url.substringAfter("https://example.org"), "", emptyMap(), body)

    @Test
    fun `a file sent to its address is set aside and answered by its id, the address then spent`() {
        McpUploads.open("https://example.org", streamed = false)
        val address = McpUploads.address(context, FileKind.TEXT, "notes.md", { it }) as McpUploads.Address.Ready
        assertTrue(address.url.startsWith("https://example.org/upload/"))

        val answer = McpUploads.receive(context, put(address.url, "a\nb\n".toByteArray())) { it }
        assertEquals(200, answer.status)
        val sent = JSONObject(answer.text)
        assertEquals("TEXT", sent.getString("kind"))
        assertEquals("notes.md", sent.getString("name"))
        assertTrue(Files.pendingFile(context, sent.getString("file_id"))!!.exists())

        assertEquals(404, McpUploads.receive(context, put(address.url, "again".toByteArray())) { it }.status)
    }

    @Test
    fun `an address asked without a name takes several files, each named by its path, a refusal leaving it open`() {
        McpUploads.open("https://example.org", streamed = false)
        val address = McpUploads.address(context, FileKind.TEXT, null, { it }) as McpUploads.Address.Ready
        assertTrue(address.url.endsWith("/"))
        assertEquals(McpUploads.SEVERAL_TTL_SECONDS, address.expiresIn)

        fun send(name: String, body: String) = McpUploads.receive(context, put(address.url + name, body.toByteArray())) { it }
        // No name, one that does not read, a file of another kind: refused, the address still good
        assertEquals(400, send("", "a").status)
        assertEquals(400, send("50%.txt", "a").status)
        assertEquals(422, send("photo.jpg", "a").status)

        // The same name sent again, its answer lost, is one more file
        val answers = listOf("one.txt", "%C3%A9t%C3%A9%20a+b.txt", "one.txt").map { send(it, "a") }
        assertEquals(listOf(200, 200, 200), answers.map { it.status })
        val sent = answers.map { JSONObject(it.text) }
        assertEquals(listOf("one.txt", "été a+b.txt", "one.txt"), sent.map { it.getString("name") })
        assertEquals(3, sent.map { it.getString("file_id") }.toSet().size)
        sent.forEach { assertTrue(Files.pendingFile(context, it.getString("file_id"))!!.exists()) }

        McpUploads.close()
        assertEquals(404, send("two.txt", "a").status)
    }

    @Test
    fun `the log keeps no upload address`() {
        assertEquals("/upload/…", put("https://example.org/upload/abc/photo.jpg", ByteArray(0)).loggedPath)
        assertEquals("/mcp", put("https://example.org/mcp", ByteArray(0)).loggedPath)
    }

    @Test
    fun `a file of another kind than asked is refused, saying what was expected`() {
        McpUploads.open("https://example.org", streamed = false)
        val address = McpUploads.address(context, FileKind.AUDIO, "notes.txt", { it }) as McpUploads.Address.Ready
        assertEquals(422, McpUploads.receive(context, put(address.url, "text".toByteArray())) { it }.status)
    }

    @Test
    fun `no address while the access is closed, nor for a name that names no file`() {
        assertTrue(McpUploads.address(context, FileKind.IMAGE, "a.png", { it }) is McpUploads.Address.Refused)
        McpUploads.open("https://example.org", streamed = false)
        assertTrue(McpUploads.address(context, FileKind.IMAGE, "///", { it }) is McpUploads.Address.Refused)
    }
}

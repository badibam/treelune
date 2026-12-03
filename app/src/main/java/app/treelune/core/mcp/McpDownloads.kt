package app.treelune.core.mcp

import android.content.Context
import app.treelune.core.access.AccessMask
import app.treelune.core.access.AccessLevel
import app.treelune.core.access.AccessRules
import app.treelune.core.access.DatabaseAccessLookups
import app.treelune.core.access.Reach
import app.treelune.core.database.AppDatabase
import app.treelune.core.files.FileEntity
import app.treelune.core.files.Files
import app.treelune.core.files.fileFormat
import app.treelune.core.utils.LogManager
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Taking a file out through the connector (docs/EXTERNAL_ACCESS.md, « Taking a file out »), the
 * other way of McpUploads: the bytes never pass through the AI, which reads a tool's answer and
 * could not write a file of it. The client asks for an address (the connector's tool
 * `download_address`) for a kept file it may read, valid once and a few minutes, and fetches the
 * file there with a GET, beside the model: an entry's image as it is kept, not the reduced copy
 * the tool `images` shows.
 *
 * The answer goes back whole in memory, through the relay as through the Tailscale node (its
 * reply crosses JNI as one string): a file is held to what one answer carries.
 */
object McpDownloads {

    /** How long an address waits to be fetched. */
    const val TTL_SECONDS = 300

    /** The path an address lives under. */
    const val PATH = "/download/"

    /** The most bytes one answer carries through the relay, under its 1 MB once in base64. */
    const val RELAY_MAX_BYTES = 700_000L

    /** The same through the Tailscale node, the whole answer held in memory on both sides of JNI; chosen, not measured. */
    const val NODE_MAX_BYTES = 20_000_000L

    /** An address handed out: the file it gives, and until when. */
    private data class Handed(val fileId: String, val expiresAt: Long)

    /** Where the access is open: its public address, and whether through the Tailscale node. */
    private data class Opened(val base: String, val throughNode: Boolean)

    @Volatile private var opened: Opened? = null
    private val handed = HashMap<String, Handed>()
    private val random = SecureRandom()

    /** The access opened at [base]; [throughNode] for the Tailscale node. */
    fun open(base: String, throughNode: Boolean) { opened = Opened(base, throughNode) }

    /** The access closed: every address handed out is spent. */
    @Synchronized fun close() {
        opened = null
        handed.clear()
    }

    /** An address handed out, or why none is. */
    sealed interface Address {
        class Ready(val url: String, val name: String, val sizeBytes: Long) : Address
        class Refused(val message: String) : Address
    }

    /**
     * A new address for the kept file [fileId], read by a client under [mask], named [holder] in a
     * refusal: refused when the access is closed, the file unknown or beyond the mask, its bytes
     * gone, or larger than one answer carries.
     */
    suspend fun address(context: Context, fileId: String, mask: AccessMask, holder: String, text: (String) -> String): Address {
        val open = opened ?: return Address.Refused(text("mcp_download_closed"))
        val row = AppDatabase.getDatabase(context).fileDao().getById(fileId)
            ?: return Address.Refused(text("file_error_unknown").format(fileId))
        // Held as the tool whose entry or config keeps it, as the tool `images` is
        AccessRules.refusal(mask, holder, listOf(Reach.File(fileId, AccessLevel.READ)), DatabaseAccessLookups(context), text)
            ?.let { return Address.Refused(it) }
        if (Files.source(context, row) == null) return Address.Refused(text("mcp_download_gone").format(fileId))
        val most = if (open.throughNode) NODE_MAX_BYTES else RELAY_MAX_BYTES
        if (row.sizeBytes > most) return Address.Refused(text("mcp_download_too_large").format(row.sizeBytes / 1000, most / 1000))
        return Address.Ready("${open.base}$PATH${hand(fileId)}", nameOf(row), row.sizeBytes)
    }

    /** A token for [fileId], the expired ones dropped. */
    @Synchronized
    private fun hand(fileId: String): String {
        val now = System.currentTimeMillis()
        handed.entries.removeAll { it.value.expiresAt < now }
        val token = ByteArray(24).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        handed[token] = Handed(fileId, now + TTL_SECONDS * 1000L)
        return token
    }

    /** The address [token], spent; null when it was never handed out or has expired. */
    @Synchronized
    private fun take(token: String): Handed? = handed.remove(token)?.takeIf { it.expiresAt >= System.currentTimeMillis() }

    /** The name a file goes out under: the one it came with, or its id and its format's extension. */
    private fun nameOf(row: FileEntity): String = row.name ?: row.fileFormat.fileName(row.id)

    /**
     * The file of an address, its bytes as kept, with its media type and its name; the address
     * spent whatever comes of it. A file deleted since, or whose bytes are gone, answers 404.
     */
    suspend fun send(context: Context, request: HttpRequest, text: (String) -> String): HttpResponse {
        val handed = take(request.path.removePrefix(PATH))
            ?: return HttpResponse.json(404, JSONObject().put("error", text("mcp_download_unknown")))
        if (request.method != "GET") return HttpResponse(405, mapOf("Allow" to "GET"))
        val row = AppDatabase.getDatabase(context).fileDao().getById(handed.fileId)
            ?: return HttpResponse.json(404, JSONObject().put("error", text("file_error_unknown").format(handed.fileId)))
        val source = Files.source(context, row)
            ?: return HttpResponse.json(404, JSONObject().put("error", text("mcp_download_gone").format(handed.fileId)))
        val bytes = source.file?.readBytes()
            ?: checkNotNull(context.contentResolver.openInputStream(source.uri)) { "File ${row.id}: its link opens nothing" }.use { it.readBytes() }
        LogManager.service("External access: file ${row.id} sent, ${bytes.size} bytes", "INFO")
        val name = nameOf(row).replace("\"", "")
        return HttpResponse(200, mapOf(
            "Content-Type" to row.fileFormat.mediaType,
            "Content-Disposition" to "attachment; filename=\"$name\"",
            "Cache-Control" to "no-store"
        ), bytes)
    }
}

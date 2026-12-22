package app.treelune.core.mcp

import android.os.Build
import app.treelune.core.utils.LogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The app's Tailscale node, in Go (app/src/main/go, docs/EXTERNAL_ACCESS.md, « The Tailscale node »), through JNI.
 * The library exists for arm64 only: [available] says whether it loaded, and nothing else here
 * may be called when it did not.
 */
object FunnelNative {

    /** Whether the library loaded: the APK is arm64 alone and carries it, a failure to load it leaving the relay alone offered. */
    val available: Boolean by lazy {
        try {
            System.loadLibrary("treelune_funnel")
            true
        } catch (e: UnsatisfiedLinkError) {
            LogManager.service("External access: no Tailscale library for ${Build.SUPPORTED_ABIS.joinToString()}: ${e.message}", "INFO")
            false
        }
    }

    /** Creates the node if needed and opens its Funnel, in the background; again after a failure, tries again. */
    @JvmStatic external fun start(dir: String, hostname: String)

    /** Where the node stands, as JSON: state, url, address, message, and the messages since the last call. */
    @JvmStatic external fun state(): String

    @JvmStatic external fun stop()

    /** Takes the node out of the Tailscale account and erases it; the failure, or "". */
    @JvmStatic external fun logout(dir: String, hostname: String): String

    /**
     * The default route's interface and its DNS servers (addresses separated by spaces) as Android
     * reports them, both "" when the network is lost.
     */
    @JvmStatic external fun networkChanged(ifName: String, dnsServers: String)

    /** The oldest request received through the Funnel, as the relay's JSON, or "" after [waitSeconds]. */
    @JvmStatic external fun next(waitSeconds: Int): String

    /**
     * The upload address [token] expected for [seconds]: a PUT there is written into [path], at
     * most [maxBytes], and handed over as that path (McpUploads). For [several] files, each PUT under
     * `<token>/<name>` is written into a file of its own beside [path], until the time is up.
     */
    @JvmStatic external fun expectUpload(token: String, path: String, maxBytes: Long, seconds: Int, several: Boolean)

    /** The answer to the request [id], as the relay's JSON. */
    @JvmStatic external fun reply(id: String, response: String)
}

/** The relay's contract served by the app's own Tailscale node: requests come through its Funnel. */
class FunnelTransport : RelayTransport {

    override suspend fun next(waitSeconds: Int): HttpRequest? = withContext(Dispatchers.IO) {
        // What the node said of the previous answers, before waiting for the next request
        TailscaleNode.flushLog()
        FunnelNative.next(waitSeconds).takeIf { it.isNotEmpty() }?.let { HttpRequest.fromJson(JSONObject(it)) }
    }

    override suspend fun reply(id: String, response: HttpResponse) = withContext(Dispatchers.IO) {
        FunnelNative.reply(id, response.toJson().toString())
    }
}

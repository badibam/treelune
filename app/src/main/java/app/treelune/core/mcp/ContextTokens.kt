package app.treelune.core.mcp

import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The tokens of the connector's reading chain (docs/EXTERNAL_ACCESS.md): app_doc hands out a
 * [DOC] token, which app_context requires, and app_context a [CONTEXT] token, which every other
 * tool requires — an AI cannot act in the app before it has read how the app works and what it
 * holds. A token carries the instant it was handed out and the app's signature of it and of its
 * kind, so the app recognizes its own tokens without keeping them, and one kind never passes for
 * the other; one older than [validity] is refused, and a conversation resumed later reads both again.
 *
 * @param key The app's secret, never shown: who holds it can sign
 * @param now The clock
 */
class ContextTokens(
    private val key: ByteArray,
    private val now: () -> Long,
    private val validity: Long = VALIDITY
) {
    /** A token of [kind] handed out now: "<instant>.<signature>". */
    fun issue(kind: String = CONTEXT): String {
        val at = now().toString()
        return "$at.${sign("$kind.$at")}"
    }

    /** Whether [token] is one of [kind] this app signed less than [validity] ago. */
    fun isValid(token: String?, kind: String = CONTEXT): Boolean {
        val (at, signature) = token?.split('.')?.takeIf { it.size == 2 } ?: return false
        val issued = at.toLongOrNull() ?: return false
        val age = now() - issued
        return age in 0 until validity && java.security.MessageDigest.isEqual(signature.toByteArray(), sign("$kind.$at").toByteArray())
    }

    private fun sign(text: String): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(key, ALGORITHM))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(text.toByteArray()))
    }

    companion object {
        const val VALIDITY = 24 * 60 * 60 * 1000L
        /** The token app_doc hands out, for app_context. */
        const val DOC = "doc"
        /** The token app_context hands out, for every other tool. */
        const val CONTEXT = "context"
        private const val ALGORITHM = "HmacSHA256"
    }
}

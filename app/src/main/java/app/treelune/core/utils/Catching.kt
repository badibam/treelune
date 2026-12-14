package app.treelune.core.utils

import kotlinx.coroutines.CancellationException

/**
 * [block]'s result or its failure, as runCatching gives it, but for a cancellation, which goes
 * on: a screen left stops its reading, it does not make it fail. What suspends is caught so,
 * never by runCatching (scripts/check_cancellation.py).
 */
inline fun <T> catching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

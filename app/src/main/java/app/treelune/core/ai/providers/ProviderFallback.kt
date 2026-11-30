package app.treelune.core.ai.providers

/**
 * The fallback choice of a routine's run (docs/AI.md, « Who calls what »): the provider that takes
 * over when its first choice does not answer, once, for the rest of the run.
 */
object ProviderFallback {

    /**
     * Whether a call that failed by [failure] goes to the fallback: refused, a setting that cannot
     * work, or an empty answer asked again and empty again ([emptyAgain]). Never without a network,
     * which the run waits for, nor on an answer lost, perhaps billed, nor on one cut at its length.
     */
    fun takesOver(failure: AIFailure, emptyAgain: Boolean): Boolean = when (failure) {
        AIFailure.REFUSED, AIFailure.CONFIG -> true
        AIFailure.EMPTY -> emptyAgain
        AIFailure.NETWORK, AIFailure.LOST, AIFailure.CUT -> false
    }

    /** The fallback of a run calling [first]: its routine's [own], else [settings]'; none when it is [first] itself. */
    fun of(first: String, own: String?, settings: String?): String? = (own ?: settings)?.takeIf { it != first }
}

package app.treelune.tools.study

/**
 * A session (docs/TOOLS.md, « Study »): a list fixed at its launch, each card asked, corrected and
 * rated. A failed card comes back later in the session, after [GAP] other cards and at least [WAIT]
 * ms; when nothing else waits, it comes back at once: a session never makes one wait. The session
 * is over when no card is left on a failure — Hard, Good and Easy pass a card. One corrected at its
 * end, or in the manual rhythm, asks each card once ([comesBack] false).
 *
 * Undoing goes back to the card before, the session as it stood before its rating; several times
 * over, up the session. The answer written is taken back by the screen.
 *
 * Immutable and pure: the screen keeps the current one.
 *
 * @property waiting The cards still to ask, in their order, each with the instant before which it
 *   does not come back
 * @property done How many cards were passed
 * @property points What the first answer to each card the app judged was worth, from 0 to 1: the score adds them up
 * @property history What undoing goes back to: the session before each rating
 */
data class StudySession(
    val waiting: List<Waiting>,
    val done: Int = 0,
    val points: Map<StudyDue.CardKey, Double> = emptyMap(),
    val comesBack: Boolean = true,
    val history: List<Step> = emptyList()
) {
    data class Waiting(val card: StudyDue.CardKey, val notBefore: Long)

    /** A rating, which undoing goes back on: the session before it and the card rated. */
    data class Step(val before: StudySession, val card: StudyDue.CardKey)

    val over: Boolean get() = waiting.isEmpty()

    /**
     * The card to ask at [now]: the first ready, a failed card waiting its turn; if none is ready,
     * the one that will be the soonest. The screen asks it once a card is rated, and keeps it
     * shown until it is rated in turn.
     */
    fun next(now: Long): StudyDue.CardKey? =
        (waiting.firstOrNull { it.notBefore <= now } ?: waiting.minByOrNull { it.notBefore })?.card

    /** The session once [card], the one shown, got [rating] at [now], its answer worth [worth] when the app judged it. */
    fun rated(card: StudyDue.CardKey, rating: Fsrs.Rating, now: Long, worth: Double? = null): StudySession {
        require(waiting.any { it.card == card }) { "the card rated is not in the session" }
        val rest = waiting.filterNot { it.card == card }
        val next = copy(
            // Its first answer alone counts: a card failed then found is not one known
            points = if (worth == null || card in points) points else points + (card to worth),
            history = history + Step(copy(history = emptyList()), card)
        )
        return if (rating == Fsrs.Rating.AGAIN && comesBack) next.copy(waiting = rest.take(GAP) + Waiting(card, now + WAIT) + rest.drop(GAP))
            else next.copy(waiting = rest, done = done + 1)
    }

    /** The session without [card], reported: it counts for nothing, and no undoing brings it back. */
    fun without(card: StudyDue.CardKey): StudySession = copy(
        waiting = waiting.filterNot { it.card == card }, points = points - card,
        history = history.filterNot { it.card == card }.map { it.copy(before = it.before.without(card)) }
    )

    /** What undoing the last rating gives: the session before it and the card to show again. */
    data class Undone(val session: StudySession, val card: StudyDue.CardKey)

    /** The last rating undone; null at the session's start. */
    fun undone(): Undone? {
        val last = history.lastOrNull() ?: return null
        return Undone(last.before.copy(history = history.dropLast(1)), last.card)
    }

    companion object {
        /** How many other cards are asked before a failed one comes back. */
        const val GAP = 3
        /** The least time before a failed card comes back. */
        const val WAIT = 60_000L

        /** A session over [cards], in the order offered. */
        fun of(cards: List<StudyDue.CardKey>, comesBack: Boolean = true): StudySession = StudySession(cards.map { Waiting(it, 0L) }, comesBack = comesBack)
    }
}

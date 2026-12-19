package app.treelune.tools.study

import app.treelune.tools.study.StudyDue.CardKey
import app.treelune.tools.study.Fsrs.Rating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What docs/TOOLS.md, « Study » promises of a session: a failed card comes back after a few others
 * and at least a minute, at once when nothing else waits; Hard, Good and Easy pass a card; the
 * session is over when no card is left on a failure; undoing goes back up the session, card by card.
 */
class StudySessionTest {

    private val cards = (1..6).map { CardKey("l$it", "d") }
    private val minute = 60_000L

    /** Rates the card the session asks at [now], as the screen does. */
    private fun StudySession.rate(rating: Rating, now: Long): StudySession = rated(next(now)!!, rating, now)

    @Test
    fun aFailedCardComesBackAfterAFewOthersAndAMinute() {
        var session = StudySession.of(cards).rate(Rating.AGAIN, 0)
        val asked = mutableListOf<String>()
        var now = 0L
        repeat(3) {
            now += 30_000
            val card = session.next(now)!!
            asked += card.thing
            session = session.rated(card, Rating.GOOD, now)
        }
        // Three others asked, a minute and a half gone: l1 comes back
        assertEquals(listOf("l2", "l3", "l4"), asked)
        assertEquals("l1", session.next(now)!!.thing)
    }

    @Test
    fun aFailedCardWaitsItsMinuteWhileOthersAreReady() {
        var session = StudySession.of(cards.take(5)).rate(Rating.AGAIN, 0)
        (1..3).forEach { session = session.rate(Rating.GOOD, it * 1_000L) }
        // Three others asked in three seconds: the minute is not over, l5 first
        assertEquals("l5", session.next(4_000)!!.thing)
    }

    @Test
    fun whenNothingElseWaitsAFailedCardComesBackAtOnce() {
        val session = StudySession.of(cards.take(1)).rate(Rating.AGAIN, 0)
        assertEquals("l1", session.next(1_000)!!.thing)
        assertFalse(session.over)
    }

    @Test
    fun hardGoodAndEasyPassACardAndTheSessionEndsWhenNoneIsLeftOnAFailure() {
        var session = StudySession.of(cards.take(3))
        session = session.rate(Rating.HARD, 0).rate(Rating.EASY, 1).rate(Rating.AGAIN, 2)
        assertFalse(session.over)
        session = session.rate(Rating.GOOD, 3 + minute)
        assertTrue(session.over)
        assertEquals(3, session.done)
        assertNull(session.next(0))
    }

    @Test
    fun undoingGoesBackUpTheSessionCardByCard() {
        val start = StudySession.of(cards.take(3))
        val two = start.rate(Rating.GOOD, 0).rate(Rating.AGAIN, 1)
        val once = two.undone()!!
        assertEquals(CardKey("l2", "d"), once.card)
        assertEquals(CardKey("l2", "d"), once.session.next(2))
        val twice = once.session.undone()!!
        assertEquals(start, twice.session)
        assertNull(twice.session.undone())
    }

    @Test
    fun onlyTheFirstAnswerToACardCountsInTheScore() {
        val missed = StudySession.of(cards.take(1)).let { it.rated(it.next(0)!!, Rating.AGAIN, 0, 0.5) }
        val found = missed.rated(missed.next(minute)!!, Rating.GOOD, minute, 1.0)
        assertEquals(0.5, found.points.values.sum(), 0.0)
        // Undone to its start, nothing is counted any more
        assertTrue(found.undone()!!.session.undone()!!.session.points.isEmpty())
    }

    @Test
    fun correctedAtItsEndASessionAsksEachCardOnce() {
        val session = StudySession.of(cards.take(1), comesBack = false).rate(Rating.AGAIN, 0)
        assertTrue(session.over)
    }

    @Test
    fun aCardReportedLeavesTheSessionAndNoUndoingBringsItBack() {
        val failed = StudySession.of(cards.take(2)).rate(Rating.AGAIN, 0)
        val without = failed.without(CardKey("l1", "d"))
        assertEquals(listOf(CardKey("l2", "d")), without.waiting.map { it.card })
        assertNull(without.undone())
    }
}

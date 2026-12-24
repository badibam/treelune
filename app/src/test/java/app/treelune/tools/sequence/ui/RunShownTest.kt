package app.treelune.tools.sequence.ui

import app.treelune.tools.sequence.PlannedStep
import app.treelune.tools.sequence.SequenceGestures
import app.treelune.tools.sequence.SequenceLive
import app.treelune.tools.sequence.SequenceRun
import app.treelune.tools.sequence.SequenceService
import app.treelune.tools.sequence.SequenceToolType
import app.treelune.tools.sequence.StepEnd
import org.junit.Assert.assertEquals
import org.junit.Test

/** A step passed shows at once on the session's screen, before its history is read again. */
class RunShownTest {

    private fun entry(id: String, run: SequenceRun?) = SequenceEntry(id, 0L, SequenceToolType.Status.RUNNING, null, null, null, null, run)

    @Test
    fun `the run a step passed leaves is shown in its entry alone, a session over left to the reading`() {
        val run = SequenceRun.start(listOf("Hold", "Rest").map { PlannedStep(it, null, StepEnd.TIMED, 10_000, emptyList()) }, 0L)
        val entries = listOf(entry("other", null), entry("live", run))
        val passed = SequenceGestures.skip(run, 60_000L)

        val shown = withRun(entries, SequenceLive.Change("live", SequenceService.ADVANCE, passed))
        assertEquals(listOf(null, passed.run), shown.map { it.run })
        assertEquals("Rest", shown[1].run!!.current.name)

        val over = SequenceGestures.stop(passed.run, 61_000L)
        assertEquals(shown, withRun(shown, SequenceLive.Change("live", SequenceService.STOP, over)))
    }
}

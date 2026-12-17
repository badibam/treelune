package app.treelune.core.background

import app.treelune.core.terms.Draw
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the programs over a background (BackgroundRuns, Playback), the promises of
 * docs/design/tile-background.md: a move at an even pace from where the setting showed; the last
 * launched takes the settings, the one that held them waits whole and resumes at its first step
 * once they are free, the last put waiting first; an end, a stop or a wait gives the base back at
 * once; a step that sets the base holds nothing; a draw read again gives the same value.
 */
class BackgroundRunsTest {

    private val time = Dimension("time", listOf("day", "night"), "day")
    private val ghost = Placed("g1", "halloween", "ghost", "ghost", null, Surfaces.BOTH)

    private val runs = BackgroundRuns { key ->
        when (key) {
            "time" -> BackgroundSettings.Kind.Weights(time)
            "g1.x" -> BackgroundSettings.Kind.Place(ghost, across = true, default = 50.0)
            "g1.y" -> BackgroundSettings.Kind.Place(ghost, across = false, default = 50.0)
            "tile.strength" -> BackgroundSettings.Kind.Number(BackgroundSettings.Spec(0.0, 100.0, 0.1, 100.0))
            else -> null
        }
    }

    private fun number(v: Double) = Goal.Fixed(Setting.Number(v))
    private fun x(state: BackgroundState, t: Long) = runs.shown(state, listOf("g1.x"), t).getValue("g1.x").atProgress()

    private val crossing = Program("Crossing", mapOf("g1.x" to number(0.0)),
        listOf(Step.Go(mapOf("g1.x" to number(100.0)), Amount.Fixed(10_000)), Step.Wait(Amount.Fixed(10_000))), repeat = true)

    @Test
    fun aMove_goesAtAnEvenPace_fromItsStartValue_andLoops() {
        val state = runs.launch(BackgroundState.EMPTY, crossing, 0L, 1L, null)
        assertEquals(Setting.Number(0.0), x(state, 0L))
        assertEquals(Setting.Number(50.0), x(state, 5_000L))
        assertEquals(Setting.Number(100.0), x(state, 15_000L))
        // The second turn starts from where the first left it: the start values are played once
        assertEquals(Setting.Number(100.0), x(state, 25_000L))
    }

    @Test
    fun theLastLaunched_takesTheSettings_theOtherWaitsThenResumesAtItsFirstStep() {
        val hello = Program("Hello", emptyMap(), listOf(Step.Go(mapOf("g1.x" to number(50.0)), null), Step.Wait(Amount.Fixed(5_000))), repeat = false)
        var state = runs.launch(BackgroundState.EMPTY, crossing, 0L, 1L, null)
        state = runs.launch(state, hello, 3_000L, 2L, null)
        assertTrue(state.runs.first { it.program.name == "Crossing" }.waiting)
        assertEquals(Setting.Number(50.0), x(state, 4_000L))
        state = runs.settle(state, 9_000L)
        val crossingAgain = state.runs.single()
        assertFalse(crossingAgain.waiting)
        assertEquals(8_000L, crossingAgain.startedAt)
        // Resumed from the base value (50, the lot's), its start values left out, its first step played
        assertEquals(Setting.Number(75.0), x(state, 13_000L))
    }

    @Test
    fun aStop_givesTheBaseBack_andAStepSetsTheBaseWithoutHoldingIt() {
        val dusk = Program("Dusk", emptyMap(), listOf(
            Step.Go(mapOf("time" to Goal.Fixed(Setting.Mix(mapOf("night" to 100.0)))), Amount.Fixed(40_000)),
            Step.SetBase(mapOf("time" to Goal.Fixed(Setting.Mix(mapOf("night" to 100.0, "day" to 0.0)))))
        ), repeat = false)
        var state = runs.launch(BackgroundState.EMPTY, dusk, 0L, 1L, null)
        val half = runs.shown(state, listOf("time"), 20_000L).getValue("time").atProgress() as Setting.Mix
        assertEquals(0.5, half.shares().getValue("night"), 1e-9)
        state = runs.settle(state, 50_000L)
        assertTrue(state.runs.isEmpty())
        assertEquals(1.0, (runs.base(state, "time") as Setting.Mix).shares().getValue("night"), 1e-9)
        // Stopped halfway, a program leaves the setting at its base at once
        val stopped = runs.stop(runs.launch(BackgroundState.EMPTY, dusk, 0L, 1L, null), "Dusk", 20_000L)
        assertEquals(Setting.Mix(mapOf("day" to 100.0, "night" to 0.0)), runs.shown(stopped, listOf("time"), 20_000L).getValue("time").to)
    }

    @Test
    fun aDraw_readAgain_givesTheSameValue_andALineWithoutTargetIsLeftOut() {
        val drawn = Program("Wander", emptyMap(), listOf(
            Step.Go(mapOf("g1.y" to Goal.Drawn(Draw.Between(10.0, 90.0, 10.0)), "gone.x" to number(1.0)), null),
            Step.Wait(Amount.Fixed(1_000))
        ), repeat = true)
        val state = runs.launch(BackgroundState.EMPTY, drawn, 0L, 42L, null)
        val first = runs.shown(state, listOf("g1.y"), 500L).getValue("g1.y").to
        // Another reader, with nothing kept from the first, finds the same draw
        val again = BackgroundRuns { key -> if (key == "g1.y") BackgroundSettings.Kind.Place(ghost, false, 50.0) else null }
            .shown(state, listOf("g1.y"), 500L).getValue("g1.y").to
        assertEquals(first, again)
        assertNull(state.runs.single().program.held.firstOrNull { it == "gone.x" })
    }
}

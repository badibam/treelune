package app.treelune.tools.study

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A text with holes as it is written on screen: what « Hide » hides, and what typing around the holes does to them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyHolesTest {

    private val text = "The left ventricle pumps blood to the aorta."
    private val plain = StudyHoles(text, emptyList())

    private fun StudyHoles.hide(word: String) = text.indexOf(word).let { hidden(it, it + word.length) }
    private fun StudyHoles.answers() = holes.map { answer(it) }

    @Test
    fun aPassageHiddenIsStoredAsASegmentAndReadBackTheSame() {
        val holes = plain.hide("aorta").hide("left ventricle")
        assertEquals(listOf("left ventricle", "aorta"), holes.answers())
        assertEquals(5, holes.segments().length())
        assertEquals(holes, StudyHoles.of(holes.segments()))
    }

    @Test
    fun theSpacesAroundASelectionStayShownAndAHoleIsNeverCutByAnother() {
        assertEquals(listOf("pumps"), plain.hidden(text.indexOf(" pumps"), text.indexOf("blood")).answers())
        val holes = plain.hide("left ventricle")
        assertSame(holes, holes.hide("ventricle pumps"))
        assertSame(plain, plain.hidden(3, 4))
    }

    @Test
    fun theWordAtTheCursorIsTheOneToHide() {
        val at = plain.wordAt(text.indexOf("aorta") + 2)!!
        assertEquals("aorta", text.substring(at.first, at.last + 1))
    }

    @Test
    fun typingMovesTheHolesAfterItAndLeavesTheirAnswers() {
        val holes = plain.hide("left ventricle").hide("aorta")
        assertEquals(listOf("left ventricle", "aorta"), holes.typed("In short, $text").answers())
        assertEquals(listOf("left ventricle", "aorta"), holes.typed(text.replace("blood", "much blood")).answers())
    }

    @Test
    fun aHoleChangedInsideTakesTheNewLettersAndOneCrossedIsShownAgain() {
        val holes = plain.hide("left ventricle").hide("aorta")
        assertEquals(listOf("left atrial ventricle", "aorta"), holes.typed(text.replace("left ventricle", "left atrial ventricle")).answers())
        assertEquals(listOf("aorta"), holes.typed(text.replace("ventricle pumps", "")).answers())
    }
}

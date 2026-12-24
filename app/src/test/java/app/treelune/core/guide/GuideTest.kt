package app.treelune.core.guide

import app.treelune.core.coordinator.Source
import app.treelune.core.navigation.Place
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the Guide promises (docs/GUIDE.md): its chapters read from their file, the visit
 * first, done without an AI, then the wishes and the manual; a step's place filled with what
 * earlier steps kept; the pages about the demo known from what they name; the progress written and read back the same; the way to a place, from the
 * places open or from the home screen.
 */
class GuideTest {

    private val chapters = GuideChapters.parse(File("src/main/assets/guide/chapters.json").readText())

    @Test
    fun theVisitComesFirstThenTheWishesThenTheManual() {
        val visit = chapters.takeWhile { it.part.ordered }
        assertEquals(listOf("visit_meal", "visit_lighten", "visit_behind", "visit_plants", "visit_sleep", "visit_giulia", "visit_next"), visit.map { it.id })
        assertEquals(listOf(GuidePart.VISIT, GuidePart.WISHES, GuidePart.MANUAL), chapters.map { it.part }.distinct())
        assertTrue(chapters.none { it.isStub })
        // A wish is a page to read, its example in the demo behind its button
        chapters.filter { it.part == GuidePart.WISHES }.forEach { assertTrue(it.id, it.text && it.steps.isEmpty() && it.usesDemo && it.see != null) }
    }

    @Test
    fun everyPlaceNamedReads() {
        (chapters.flatMap { it.steps }.mapNotNull { it.target } + chapters.mapNotNull { it.see }).forEach { Place.of(Guide.fill(it, emptyMap())!!) }
    }

    @Test
    fun theVisitNeedsNoAi_eachEpisodeInTheDemoButTheLast() {
        val visit = chapters.filter { it.part == GuidePart.VISIT }
        assertTrue(visit.flatMap { it.steps }.none { it.await is Await.Message || (it.await as? Await.Operation)?.origin == Source.AI })
        assertEquals(List(6) { true } + false, visit.map { it.usesDemo })
    }

    @Test
    fun aStepWaitsForWhatItSays() {
        val meal = chapters.first { it.id == "visit_meal" }.steps[1]
        assertEquals(StepKind.DO, meal.kind)
        assertEquals(Await.Operation("tool_data.create", Source.USER, mapOf("tool_instance_id" to "demo-kitchen-meals")), meal.await)
        assertEquals(Await.Message(MessageWait.POINTER_TOOL), chapters.first { it.id == "use_ai" }.steps[4].await)
    }

    @Test
    fun whatAnUpdateTookAwayIsForgotten() {
        val before = GuideProgress(true, false, "first_steps", mapOf("first_steps" to ChapterProgress("first_steps", 2, false, emptyMap()), "your_data" to ChapterProgress("your_data", 3, true, emptyMap())))
        val after = before.only(chapters.map { it.id }.toSet())
        assertNull(after.current)
        assertEquals(setOf("your_data"), after.chapters.keys)
    }

    @Test
    fun keptNamesFillAPlaceOrLeaveItUnknown() {
        assertEquals("tool/t-1/z-1", Guide.fill("tool/{tool}/{zone}", mapOf("tool" to "t-1", "zone" to "z-1")))
        assertNull(Guide.fill("tool/{tool}/{zone}", mapOf("zone" to "z-1")))
        assertEquals("home", Guide.fill("home", emptyMap()))
    }

    @Test
    fun theProgressIsReadBackAsWritten() {
        val progress = GuideProgress(true, false, "first_steps", mapOf(
            "first_steps" to ChapterProgress("first_steps", 4, false, mapOf("zone" to "z-1")),
            "connect_ai" to ChapterProgress("connect_ai", 4, true, emptyMap())
        ))
        assertEquals(progress, GuideProgress.fromJson(JSONObject(progress.toJson().toString())))
        val none = GuideProgress(false, false, null, emptyMap())
        assertEquals(none, GuideProgress.fromJson(JSONObject(none.toJson().toString())))
    }

    private val names = mapOf<Place, String>(
        Place.Home to "Home", Place.Zone("z-run") to "Running", Place.Tool("t-runs", "z-run") to "Runs",
        Place.Zone("z-kitchen") to "Kitchen"
    )
    private fun gestures(open: List<Place>, target: Place, chat: Boolean = false) =
        GuidePath.gestures(open, chat, target, { names[it] }) { key, args -> "$key(${args.joinToString()})" }

    @Test
    fun fromTheHomeScreenTheWayGoesDown() {
        assertEquals(listOf("guide_path_zone(Running)", "guide_path_tool(Runs)"), gestures(listOf(Place.Home), Place.Tool("t-runs", "z-run")))
    }

    @Test
    fun fromElsewhereTheWayGoesUpFirst() {
        assertEquals(listOf("guide_path_back_to(Home)", "guide_path_zone(Running)"), gestures(listOf(Place.Home, Place.Zone("z-kitchen")), Place.Zone("z-run")))
        assertEquals(listOf("guide_path_tool(Runs)"), gestures(listOf(Place.Home, Place.Zone("z-run")), Place.Tool("t-runs", "z-run")))
    }

    @Test
    fun onThePlaceThereIsNoWay() {
        assertEquals(emptyList<String>(), gestures(listOf(Place.Home, Place.Zone("z-run")), Place.Zone("z-run")))
        assertEquals(emptyList<String>(), gestures(listOf(Place.Home), Place.Chat, chat = true))
        assertEquals(listOf("guide_path_chat()"), gestures(listOf(Place.Home), Place.Chat))
    }

    @Test
    fun theWayIsOneSentence() {
        assertEquals("Open the zone Running, then touch Runs", GuidePath.sentence(listOf("open the zone Running", "touch Runs"), ", then "))
    }
}

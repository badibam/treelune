package app.treelune.core.background

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Covers what a background reads (GroundNeeds), the promises of docs/design/tile-background.md,
 * « Le poids des images »: the images shown alone, both of a passage, those a running program may
 * reach before it does; a smooth scene read no smaller than its largest zoom, or the surface it
 * covers, needs.
 */
class GroundNeedsTest {

    private val time = Dimension("time", listOf("day", "night"), "day")
    private val season = Dimension("season", listOf("summer", "winter"), "summer")

    private fun image(file: String, vararg at: Pair<String, String>) = Shown(file, mapOf(*at))
    private fun scene(render: Render = Render.SMOOTH, cell: Int = 720) = Scene("hut", "Hut", "", 2880, 6080, cell, render, listOf(time, season), listOf(
        Layer("land", null, 1, 0f, listOf(image("day-summer.png", "time" to "day", "season" to "summer"), image("day-winter.png", "time" to "day", "season" to "winter"),
            image("night-summer.png", "time" to "night", "season" to "summer"), image("night-winter.png", "time" to "night", "season" to "winter"))),
        Layer("hut", null, 1, 0f, listOf(image("hut.png")))), null)

    private fun loaded(scene: Scene = scene(), state: BackgroundState = BackgroundState.EMPTY, layersOn: Map<String, Surfaces> = emptyMap()) = Backgrounds.Loaded("zone:z",
        BackgroundJson.read(org.json.JSONObject("""{"scene": "hut", "tile": true, "page": true, "items": [{"layer": "land"}, {"layer": "hut"}, "content"], "pieces": []}"""))
            .copy(layersOn = layersOn), state, scene, emptyMap(), listOf(time, season))

    private fun files(loaded: Backgrounds.Loaded, page: Boolean = false) = GroundNeeds(loaded).layers(page).flatMap { it.second }.map { it.file }

    private fun go(key: String, setting: Setting) = Step.Go(mapOf(key to Goal.Fixed(setting)), Amount.Fixed(60_000))
    private fun launched(program: Program) = loaded().let { it.copy(state = it.runs.launch(BackgroundState.EMPTY, program, 0L, 1L, null)) }

    @Test
    fun onlyTheImagesShown_areRead() {
        assertEquals(listOf("day-summer.png", "hut.png"), files(loaded()))
        val mixed = BackgroundState(mapOf("time" to Setting.Mix(mapOf("day" to 30.0, "night" to 70.0))), emptyList(), 0L)
        assertEquals(listOf("day-summer.png", "night-summer.png", "hut.png"), files(loaded(state = mixed)))
    }

    @Test
    fun whatARunningProgramMayReach_isReadBeforeItDoes() {
        val night = Program("Evening", emptyMap(), listOf(Step.Wait(Amount.Fixed(60_000)), go("time", Setting.Mix(mapOf("night" to 100.0)))), repeat = false)
        assertEquals(listOf("day-summer.png", "night-summer.png", "hut.png"), files(launched(night)))
        val drawn = Program("Any", emptyMap(), listOf(Step.Go(mapOf("season" to Goal.Drawn(app.treelune.core.terms.Draw.OneOf(listOf("winter")))), Amount.Fixed(1_000))), repeat = true)
        assertEquals(listOf("day-summer.png", "day-winter.png", "hut.png"), files(launched(drawn)))
    }

    @Test
    fun aLayerKeptOffASurface_isNotReadThere() {
        val off = loaded(layersOn = mapOf("hut" to Surfaces.PAGE))
        assertEquals(listOf("day-summer.png"), files(off))
        assertEquals(listOf("day-summer.png", "hut.png"), files(off, page = true))
    }

    private val tile = GroundNeeds.Surface(720f, 720f, 360f)

    @Test
    fun aSmoothScene_isReadAsReducedAsItShows_neverLess() {
        assertEquals(2, GroundNeeds(loaded()).sample(tile, null))
        assertEquals(4, GroundNeeds(loaded(scene(cell = 1440))).sample(tile, null))
        assertEquals(1, GroundNeeds(loaded(scene(render = Render.PIXELS))).sample(tile, null))
        // Stretched to cover its page
        assertEquals(1, GroundNeeds(loaded(scene(cell = 1440))).sample(tile, GroundNeeds.Surface(1440f, 6080f, 360f)))
    }

    @Test
    fun aZoom_setOrReachedByAProgram_keepsTheSceneFine() {
        assertEquals(1, GroundNeeds(loaded(state = BackgroundState(mapOf("tile.zoom" to Setting.Number(2.0)), emptyList(), 0L))).sample(tile, null))
        assertEquals(1, GroundNeeds(launched(Program("Closer", emptyMap(), listOf(go("tile.zoom", Setting.Number(2.0))), repeat = false))).sample(tile, null))
    }
}

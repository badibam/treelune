package app.treelune.core.background

import app.treelune.core.terms.Draw
import kotlin.math.max

/**
 * What a background needs read to be drawn on a surface (docs/design/tile-background.md, « Le poids
 * des images »), pure: the images that show, and how reduced its scene may be read. What shows is
 * what can show until its state changes: its base values, and every value the steps of a program
 * running may reach, so that an image is there when its step begins.
 */
class GroundNeeds(private val loaded: Backgrounds.Loaded) {

    /** Every value the setting [key] may take until the background's state changes; a number drawn, by its two bounds. */
    private fun reachable(key: String): List<Setting> {
        val base = loaded.runs.base(loaded.state, key)
        val running = loaded.state.runs.filter { !it.waiting && key in it.program.named }
        return listOf(base) + running.flatMap { run ->
            val goals = listOfNotNull(run.program.start[key]) + run.program.steps.mapNotNull { step ->
                when (step) {
                    is Step.Go -> step.goals[key]
                    is Step.SetBase -> step.goals[key]
                    is Step.Wait -> null
                }
            }
            listOfNotNull(run.from[key]) + goals.flatMap { goal ->
                when (goal) {
                    is Goal.Fixed -> listOf(goal.setting)
                    Goal.Base -> listOf(base)
                    is Goal.Drawn -> when (val draw = goal.draw) {
                        is Draw.Between -> listOf(Setting.Number(draw.min), Setting.Number(draw.max))
                        is Draw.OneOf -> draw.options.map { Setting.Mix(mapOf(it to 100.0)) }
                    }
                }
            }
        }
    }

    /** The values of each dimension that may show: those given a share of it. */
    private val values: Map<String, Set<String>> = loaded.dimensions.associate { dimension ->
        dimension.name to reachable(dimension.name).filterIsInstance<Setting.Mix>().flatMap { mix -> mix.shares().filterValues { it > 0.0 }.keys }.toSet()
    }

    /** Whether [shown] may show: each dimension it names may be at the value it gives. */
    private fun shows(shown: Shown): Boolean = shown.conditions.all { (dimension, value) -> value in values[dimension].orEmpty() }

    private fun on(surfaces: Surfaces, page: Boolean) = if (page) surfaces.onPage() else surfaces.onTile()

    /** The layers drawn on the page ([page]) or the tile, each with its images that may show. */
    fun layers(page: Boolean): List<Pair<Layer, List<Shown>>> = loaded.scene?.layers.orEmpty()
        .filter { on(loaded.background.layerOn(it.name), page) }
        .map { layer -> layer to layer.images.filter(::shows) }

    /** The pieces drawn on the page ([page]) or the tile, each with its images that may show where it stands. */
    fun pieces(page: Boolean): List<Pair<Placed, List<Shown>>> = loaded.background.pieces.filter { on(it.on, page) }.map { placed ->
        val spec = loaded.lots[placed.lot]?.pieces?.firstOrNull { it.name == placed.piece }
        placed to spec?.images.orEmpty().filter { it.at == null || it.at == placed.at }.map { it.shown }.filter(::shows)
    }

    /** How large a surface is, and a cell of the grid on it, in screen pixels. */
    data class Surface(val width: Float, val height: Float, val cellPx: Float)

    /**
     * One pixel of the scene kept in how many each way, when it is read:
     * as many as leave none enlarged on screen that its file would have drawn finer, at the largest
     * zoom its surfaces may take and where it is stretched to cover them ([tile], [page], null for
     * one it is not drawn on). The same for its tile and its page, which then share what is read. 1
     * for a scene in pixels.
     */
    fun sample(tile: Surface?, page: Surface?): Int {
        val scene = loaded.scene ?: return 1
        if (scene.render == Render.PIXELS) return 1
        fun scale(key: String, surface: Surface?): Float {
            if (surface == null) return 0f
            val zoom = reachable("$key.${BackgroundSettings.ZOOM}").filterIsInstance<Setting.Number>().maxOfOrNull { it.value }?.toFloat() ?: 1f
            val cover = max(surface.width / scene.width, surface.height / scene.height)
            return max(surface.cellPx / scene.cell * max(zoom, 1f), cover)
        }
        val scale = max(scale(BackgroundSettings.TILE, tile), scale(BackgroundSettings.PAGE, page))
        if (scale <= 0f) return 1
        var sample = 1
        while (scale * sample * 2 <= 1f) sample *= 2
        return sample
    }
}

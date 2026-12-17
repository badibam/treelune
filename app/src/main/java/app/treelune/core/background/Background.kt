package app.treelune.core.background

/**
 * The background of a tile and of its page (docs/design/tile-background.md), kept in its owner's
 * look under `background`: what is there and in which order, which programs are kept. What
 * changes ten times a day, the base values and the programs running, is kept apart
 * (BackgroundState), out of the history.
 *
 * @property scene The scene's id in the library, none for pieces alone
 * @property tile Whether the tile shows it
 * @property page Whether the page shows it
 * @property items The composition, from the back to the front: the scene's layers in its order,
 *   the pieces, the tile's content, once each
 * @property layersOn Where a layer of the scene shows, by its name; both when it is not here
 * @property pieces The pieces placed, in the order they were placed
 * @property programs The programs kept, by their names
 * @property halo The colour of what the theme adds around the tile's parts because of the
 *   background: none, neutral (its surface's, by default), or the tile's own colour
 * @property rowsTop Empty rows the page keeps at its top, under its header, to show the landscape its tiles cover
 * @property rowsBottom Empty rows the page keeps at its bottom
 */
data class Background(
    val scene: String?,
    val tile: Boolean,
    val page: Boolean,
    val items: List<Item>,
    val layersOn: Map<String, Surfaces>,
    val pieces: List<Placed>,
    val programs: List<Program>,
    val halo: Halo = Halo.NEUTRAL,
    val rowsTop: Int = 0,
    val rowsBottom: Int = 0
) {
    /** The piece [id] placed here, null when there is none. */
    fun piece(id: String): Placed? = pieces.firstOrNull { it.id == id }

    /** Where the layer [name] shows. */
    fun layerOn(name: String): Surfaces = layersOn[name] ?: Surfaces.BOTH

    /** Whether it has nothing to show: no scene and no piece. */
    val empty: Boolean get() = scene == null && pieces.isEmpty()

    companion object {
        /** The most empty rows a page keeps at its top or its bottom. */
        const val MAX_ROWS = 10

        /** None: no scene, no piece, the tile's content alone. */
        val NONE = Background(null, tile = true, page = false, items = listOf(Item.Content), layersOn = emptyMap(), pieces = emptyList(), programs = emptyList())
    }
}

/** What the theme adds around a tile's parts because of its background: nothing, its surface's colour, or the tile's own. */
enum class Halo(val stored: String) {
    NONE("none"), NEUTRAL("neutral"), COLOR("color");

    companion object {
        fun of(stored: String?): Halo? = entries.firstOrNull { it.stored == stored }
    }
}

/** Where a layer or a piece shows: on the tile, on the page, or on both. */
enum class Surfaces(val stored: String) {
    TILE("tile"), PAGE("page"), BOTH("both");

    fun onTile() = this != PAGE
    fun onPage() = this != TILE

    companion object {
        fun of(stored: String?): Surfaces? = entries.firstOrNull { it.stored == stored }
    }
}

/** An element of the composition. */
sealed interface Item {
    /** A layer of the scene, by its name. */
    data class Layer(val name: String) : Item

    /** A piece placed, by its id. */
    data class Piece(val id: String) : Item

    /** The tile's content: its icons, its texts, its buttons. */
    data object Content : Item
}

/**
 * A piece of decoration placed on a tile: its lot and its name there, the name the app gave it
 * here (its name in the lot, numbered when doubled, never renamed), where it stands for a corner,
 * an edge or a frieze, and where it shows. Its place and its zoom are numbers, set as base values
 * and moved by programs (BackgroundState).
 */
data class Placed(val id: String, val lot: String, val piece: String, val name: String, val at: Spot?, val on: Surfaces)

/** A setting's value at an instant: a number, a place named by a shortcut, or a dimension's weights. */
sealed interface Setting {
    data class Number(val value: Double) : Setting

    /** A place a piece is put at by its name, which the app turns into a percent for each tile and page it is drawn on. */
    data class At(val shortcut: Shortcut) : Setting

    /** A dimension's weights by value, relative: each value shows at its share of their total. */
    data class Mix(val weights: Map<String, Double>) : Setting {
        /** Each value's share of the total, none when every weight is 0. */
        fun shares(): Map<String, Double> {
            val total = weights.values.sum()
            return if (total <= 0.0) weights.mapValues { 0.0 } else weights.mapValues { it.value / total }
        }
    }
}

/**
 * A place by its name along an axis (docs/design/tile-background.md, « La place d'une pièce »):
 * just out of the tile, against its edge, on each side. What it is worth in percent depends on the
 * piece's size and the tile's, so it stays a name while the piece rests there.
 */
enum class Shortcut(val x: String, val y: String) {
    OUTSIDE_START("outside_left", "outside_top"),
    AGAINST_START("against_left", "against_top"),
    AGAINST_END("against_right", "against_bottom"),
    OUTSIDE_END("outside_right", "outside_bottom");

    /**
     * The percent of a surface [surface] long where the middle of a piece [piece] long falls at
     * this place.
     */
    fun percent(piece: Double, surface: Double): Double {
        val half = if (surface <= 0.0) 0.0 else piece / 2.0 / surface * 100.0
        return when (this) {
            OUTSIDE_START -> -half
            AGAINST_START -> half
            AGAINST_END -> 100.0 - half
            OUTSIDE_END -> 100.0 + half
        }
    }

    companion object {
        /** The shortcut stored as [name] along the axis x ([across]) or y. */
        fun of(name: String, across: Boolean): Shortcut? = entries.firstOrNull { (if (across) it.x else it.y) == name }

        /** The shortcut stored as [name] along either axis. */
        fun any(name: String): Shortcut? = entries.firstOrNull { it.x == name || it.y == name }
    }
}

/**
 * A program (docs/design/tile-background.md, « Qui règle les dimensions »): its values to start
 * from, then its steps played one after the other, which start again or stop after the last.
 * [transient], one written on the moment by a Task or the AI, which disappears when it ends.
 */
data class Program(
    val name: String,
    val start: Map<String, Goal>,
    val steps: List<Step>,
    val repeat: Boolean,
    val transient: Boolean = false
) {
    /** The settings it holds while it runs: those it starts from and those its « go to » steps set. A « set the base » step holds nothing. */
    val held: Set<String> get() = start.keys + steps.filterIsInstance<Step.Go>().flatMap { it.goals.keys }

    /** Every setting it names, held or set as a base. */
    val named: Set<String> get() = held + steps.filterIsInstance<Step.SetBase>().flatMap { it.goals.keys }

    /** The program cut to the settings [keep] accepts: a line whose target is missing is left out, its waits and durations kept. */
    fun keeping(keep: (String) -> Boolean): Program = copy(
        start = start.filterKeys(keep),
        steps = steps.map { step ->
            when (step) {
                is Step.Go -> step.copy(goals = step.goals.filterKeys(keep))
                is Step.SetBase -> step.copy(goals = step.goals.filterKeys(keep))
                is Step.Wait -> step
            }
        }
    )
}

/** What a setting goes to in a program: a value, one drawn at random, or its base value read when the step starts. */
sealed interface Goal {
    data class Fixed(val setting: Setting) : Goal

    /** Drawn when the step starts, so at each turn: a number between two bounds, or one value of a dimension, given all the weight. */
    data class Drawn(val draw: app.treelune.core.terms.Draw) : Goal

    data object Base : Goal
}

/** A duration in milliseconds, written or drawn. */
sealed interface Amount {
    data class Fixed(val millis: Long) : Amount
    data class Drawn(val draw: app.treelune.core.terms.Draw.Between) : Amount

    /** The shortest it can be. */
    val least: Long get() = when (this) { is Fixed -> millis; is Drawn -> draw.min.toLong() }
}

/** A step of a program. */
sealed interface Step {
    /** Settings going to values, all at once; in [duration] at an even pace, at once without one. */
    data class Go(val goals: Map<String, Goal>, val duration: Amount?) : Step

    /** Nothing moves for [duration]. */
    data class Wait(val duration: Amount) : Step

    /** Base values changed at once, holding nothing: the last to write one wins. */
    data class SetBase(val goals: Map<String, Goal>) : Step
}

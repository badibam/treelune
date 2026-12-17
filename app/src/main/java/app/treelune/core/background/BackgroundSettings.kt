package app.treelune.core.background

/**
 * The settings a background has (docs/design/tile-background.md, « Qui règle les dimensions »),
 * each named by a key: the numbers of the tile and of the page (`tile.zoom`, `page.strength`…),
 * those of each piece placed (`<piece>.x`, `.y`, `.zoom`, the piece by its id in the stored form,
 * by its name facing the AI and the screen), and the dimensions, by their bare name (`time`).
 */
object BackgroundSettings {

    /** What a number accepts and where it starts: its bounds (none when open), the finest step a draw takes, its value when nothing sets it. */
    data class Spec(val min: Double?, val max: Double?, val precision: Double, val default: Double)

    /** What a setting is. */
    sealed interface Kind {
        /** A number of the tile or of the page. */
        data class Number(val spec: Spec) : Kind

        /** A piece's place along an axis: a percent, or a shortcut ([across] for x). */
        data class Place(val piece: Placed, val across: Boolean, val default: Double) : Kind

        /** A piece's zoom. */
        data class PieceZoom(val piece: Placed, val default: Double) : Kind

        /** A dimension, set by its weights. */
        data class Weights(val dimension: Dimension) : Kind
    }

    const val TILE = "tile"
    const val PAGE = "page"
    const val ZOOM = "zoom"
    const val X = "x"
    const val Y = "y"
    const val STRENGTH = "strength"
    const val BRIGHTNESS = "brightness"
    const val SATURATION = "saturation"

    /** The numbers of a surface, by name: the tile's all of them, the page's but y, its height following the scroll. */
    private val SURFACE = linkedMapOf(
        ZOOM to Spec(1.0, null, 0.01, 1.0),
        X to Spec(0.0, 100.0, 0.1, 50.0),
        Y to Spec(0.0, 100.0, 0.1, 50.0),
        STRENGTH to Spec(0.0, 100.0, 0.1, 100.0),
        BRIGHTNESS to Spec(0.0, 200.0, 0.1, 100.0),
        SATURATION to Spec(0.0, 200.0, 0.1, 100.0)
    )

    /** The keys of a surface's numbers, in the order the screen shows them. */
    fun surfaceKeys(surface: String): List<String> = SURFACE.keys.filter { surface == TILE || it != Y }.map { "$surface.$it" }

    /** The spec of a place's percent and of a piece's zoom. */
    val PLACE = Spec(null, null, 0.1, 50.0)
    val PIECE_ZOOM = Spec(0.01, null, 0.01, 1.0)

    /** The spec of a dimension's weight and of a duration. */
    val WEIGHT = Spec(0.0, null, 0.1, 0.0)
    val MILLIS = Spec(0.0, null, 1.0, 0.0)

    /** Where a dimension's weights start: its start value given all the weight. */
    fun startWeights(dimension: Dimension): Setting.Mix = Setting.Mix(dimension.values.associateWith { if (it == dimension.start) 100.0 else 0.0 })

    /**
     * The dimensions of a background: its scene's, then those its pieces' lots add, one per name,
     * the values of a name merged in the order they come.
     */
    fun dimensions(scene: Scene?, lots: List<Lot>): List<Dimension> {
        val merged = linkedMapOf<String, Dimension>()
        (scene?.dimensions.orEmpty() + lots.flatMap { it.dimensions }).forEach { d ->
            val held = merged[d.name]
            merged[d.name] = if (held == null) d else held.copy(values = (held.values + d.values).distinct())
        }
        return merged.values.toList()
    }

    /**
     * What the setting [key] is in [background] whose dimensions are [dimensions], null when it has
     * none of that name. A piece is found by its id, or by its name when [byName].
     */
    fun kind(key: String, background: Background, dimensions: List<Dimension>, lots: (String) -> Lot?, byName: Boolean = false): Kind? {
        dimensions.firstOrNull { it.name == key }?.let { return Kind.Weights(it) }
        val owner = key.substringBeforeLast('.', "")
        val number = key.substringAfterLast('.')
        if (owner.isEmpty()) return null
        if (owner == TILE || owner == PAGE) {
            if (owner == PAGE && number == Y) return null
            return SURFACE[number]?.let { Kind.Number(it) }
        }
        val piece = background.pieces.firstOrNull { (if (byName) it.name else it.id) == owner } ?: return null
        val spec = lots(piece.lot)?.pieces?.firstOrNull { it.name == piece.piece }
        return when (number) {
            X -> Kind.Place(piece, across = true, default = spec?.x ?: PLACE.default)
            Y -> Kind.Place(piece, across = false, default = spec?.y ?: PLACE.default)
            ZOOM -> Kind.PieceZoom(piece, spec?.zoom ?: PIECE_ZOOM.default)
            else -> null
        }
    }

    /** Every setting of [background], its numbers then its dimensions, pieces by their id. */
    fun all(background: Background, dimensions: List<Dimension>): List<String> =
        surfaceKeys(TILE) + surfaceKeys(PAGE) + background.pieces.flatMap { p -> listOf("${p.id}.$X", "${p.id}.$Y", "${p.id}.$ZOOM") } + dimensions.map { it.name }

    /** The value [kind] takes when nothing sets it: the app's, the lot's for a piece, the scene's start for a dimension. */
    fun default(kind: Kind): Setting = when (kind) {
        is Kind.Number -> Setting.Number(kind.spec.default)
        is Kind.Place -> Setting.Number(kind.default)
        is Kind.PieceZoom -> Setting.Number(kind.default)
        is Kind.Weights -> startWeights(kind.dimension)
    }

    /** [key] with a piece's id written as its name ([toName]), or its name as its id ([toId]); a key of no piece as it is. */
    fun renamed(key: String, background: Background, toName: Boolean): String {
        val owner = key.substringBeforeLast('.', "")
        if (owner.isEmpty() || owner == TILE || owner == PAGE) return key
        val piece = background.pieces.firstOrNull { (if (toName) it.id else it.name) == owner } ?: return key
        return (if (toName) piece.name else piece.id) + "." + key.substringAfterLast('.')
    }
}

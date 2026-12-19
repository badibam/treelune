package app.treelune.core.fields

import app.treelune.core.strings.StringsContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * A part of an image, placed relative to it whatever its size on screen: 0 is its left or its top
 * edge, 1 its right or its bottom one.
 *
 * @property id What designates it, the value an IMAGE_ZONE field stores
 * @property x The left edge of the zone, [y] its top one
 */
data class ImageZone(val id: String, val shape: Shape, val x: Double, val y: Double, val width: Double, val height: Double) {

    /** The shapes a zone is drawn in: an ellipse fills the rectangle its sides make. */
    enum class Shape(val key: String) { RECTANGLE("rectangle"), ELLIPSE("ellipse") }

    /** Whether the point ([px], [py]), relative to the image too, is in the zone. */
    fun contains(px: Double, py: Double): Boolean {
        if (px < x || px > x + width || py < y || py > y + height) return false
        if (shape == Shape.RECTANGLE) return true
        val dx = (px - (x + width / 2)) / (width / 2)
        val dy = (py - (y + height / 2)) / (height / 2)
        return dx * dx + dy * dy <= 1.0
    }

    val area: Double get() = width * height

    /** Its place and its shape written over [json], whose other keys (a label, an answer) stay. */
    fun over(json: JSONObject = JSONObject()): JSONObject = JSONObject(json.toString()).put(ID, id).put(SHAPE, shape.key)
        .put(X, x).put(Y, y).put(WIDTH, width).put(HEIGHT, height)

    companion object {
        const val ID = "id"
        const val SHAPE = "shape"
        const val X = "x"
        const val Y = "y"
        const val WIDTH = "width"
        const val HEIGHT = "height"

        /** The smallest side a zone may have: less could not be touched. */
        const val SMALLEST = 0.01

        /** The zone [json] stores; null when it does not read as one. */
        fun of(json: Map<*, *>): ImageZone? {
            fun number(key: String) = (json[key] as? Number)?.toDouble()
            return ImageZone(
                id = (json[ID] as? String)?.takeIf { it.isNotEmpty() } ?: return null,
                shape = Shape.entries.firstOrNull { it.key == json[SHAPE] } ?: return null,
                x = number(X) ?: return null, y = number(Y) ?: return null,
                width = number(WIDTH) ?: return null, height = number(HEIGHT) ?: return null
            )
        }

        /** The zones of a stored list, those that read. */
        fun listOf(zones: List<*>?): List<ImageZone> = zones.orEmpty().mapNotNull { (it as? Map<*, *>)?.let { zone -> of(zone) } }

        fun listOf(zones: JSONArray?): List<ImageZone> = listOf(zones?.let { app.treelune.core.utils.JsonUtils.toList(it) })

        /**
         * The zone at ([px], [py]) among [zones]: the smallest one there, a small zone standing on
         * a larger one staying within reach; null beside them all.
         */
        fun at(zones: List<ImageZone>, px: Double, py: Double): ImageZone? = zones.filter { it.contains(px, py) }.minByOrNull { it.area }

        /** Why [zones] cannot be used, in the words of [s]; null when they can. */
        fun problem(zones: List<*>, s: StringsContext): String? {
            val read = listOf(zones)
            if (read.size != zones.size) return s.shared("image_zone_error_unreadable")
            read.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.let { return s.shared("image_zone_error_twice").format(it.key) }
            read.firstOrNull { it.x < 0 || it.y < 0 || it.width < SMALLEST || it.height < SMALLEST || it.x + it.width > 1.0001 || it.y + it.height > 1.0001 }
                ?.let { return s.shared("image_zone_error_outside").format(it.id) }
            return null
        }
    }
}

/**
 * An IMAGE_ZONE field's value and settings: its value is the id of the zone touched, filtered and
 * counted as an option of a choice (ChoiceSettings.fromConfig).
 */
object ImageZoneField {

    /** The config key of the image, a list of one file id. */
    const val IMAGE = "image"

    /** The config key of its zones. */
    const val ZONES = "zones"

    /** The config key of a zone's name. */
    const val LABEL = "label"

    /**
     * The config key of whether the zones are outlined when the field is filled. Outlined (absent
     * too), a touch beside them does nothing; not outlined, it is an answer, [OUTSIDE].
     */
    const val SHOW_ZONES = "show_zones"

    /** The value of a touch beside every zone, where the zones are not shown. */
    const val OUTSIDE = "outside"

    fun image(config: Map<String, Any>?): String? = FileField.ids(config?.get(IMAGE)).firstOrNull()

    fun zones(config: Map<String, Any>?): List<ImageZone> = ImageZone.listOf(config?.get(ZONES) as? List<*>)

    fun showZones(config: Map<String, Any>?): Boolean = config?.get(SHOW_ZONES) as? Boolean ?: true

    /** The labels of the zones that have one, by id. */
    fun labels(config: Map<String, Any>?): Map<String, String> = (config?.get(ZONES) as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
        .mapNotNull { zone -> (zone[LABEL] as? String)?.takeIf { it.isNotBlank() }?.let { zone[ImageZone.ID].toString() to it } }.toMap()

    /** The zones read as a choice's options, what lies beside them one more when it is an answer. */
    fun options(config: Map<String, Any>): ChoiceSettings = ChoiceSettings(
        options = zones(config).map { it.id } + (if (showZones(config)) emptyList() else listOf(OUTSIDE)),
        shape = ChoiceShape.SINGLE, open = false, colors = emptyMap(),
        labels = labels(config)
    )

    /** [field] read as the choice of one of its zones, what lies beside them named: what a filter or a term offers to pick. */
    fun asChoice(field: FieldDefinition, text: (String) -> String): FieldDefinition {
        if (field.type != FieldType.IMAGE_ZONE) return field
        val settings = options(field.config.orEmpty())
        return field.copy(type = FieldType.CHOICE, config = mapOf("options" to ChoiceSettings.storedOptions(settings.options, settings.labels + (OUTSIDE to text("image_zone_outside")))))
    }

    /** Why [config] is not one of an image and its zones; null when it is. */
    fun problem(config: Map<String, Any>?, s: StringsContext): String? {
        if (image(config) == null) return s.shared("image_zone_error_no_image")
        val zones = config?.get(ZONES) as? List<*>
        if (zones.isNullOrEmpty()) return s.shared("image_zone_error_no_zone")
        ImageZone.problem(zones, s)?.let { return it }
        return if (zones(config).any { it.id == OUTSIDE }) s.shared("image_zone_error_reserved").format(OUTSIDE) else null
    }
}

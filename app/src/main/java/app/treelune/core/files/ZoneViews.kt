package app.treelune.core.files

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.treelune.core.drawing.DrawColor
import app.treelune.core.drawing.DrawPoint
import app.treelune.core.drawing.DrawShape
import app.treelune.core.drawing.Drawing
import app.treelune.core.drawing.InkLevel
import app.treelune.core.drawing.PathStep
import app.treelune.core.drawing.TextAnchor
import app.treelune.core.drawing.TextBaseline
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.ImageZone
import app.treelune.core.fields.ImageZoneField
import app.treelune.core.fields.settings.SettingDefaults
import app.treelune.core.strings.Strings
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.Size as UISize
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import org.json.JSONObject

/** How a zone shows on its image. The covered ones hide what is under them whatever the theme. */
enum class ZoneLook(val covers: Boolean, val color: DrawColor?) {
    INVISIBLE(false, null),
    OUTLINED(false, DrawColor.Ink(InkLevel.STRONG)),
    COVERED(true, DrawColor.Ink(InkLevel.MEDIUM)),
    /** Covered, and the one to look at. */
    HIGHLIGHTED(true, DrawColor.Palette(TagColor.BLUE)),
    /** Outlined, the one chosen. */
    CHOSEN(false, DrawColor.Palette(TagColor.BLUE)),
    RIGHT(false, DrawColor.Palette(TagColor.GREEN)),
    WRONG(false, DrawColor.Palette(TagColor.RED))
}

/** How round an ellipse's four curves are, as Bézier curves draw a quarter of a circle. */
private const val ROUNDNESS = 0.5523f

/** The outline of [zone] on an image [width] by [height] pixels. */
private fun outline(zone: ImageZone, width: Float, height: Float): List<PathStep> {
    val left = (zone.x * width).toFloat()
    val top = (zone.y * height).toFloat()
    val right = ((zone.x + zone.width) * width).toFloat()
    val bottom = ((zone.y + zone.height) * height).toFloat()
    if (zone.shape == ImageZone.Shape.RECTANGLE) return listOf(
        PathStep.MoveTo(DrawPoint(left, top)), PathStep.LineTo(DrawPoint(right, top)),
        PathStep.LineTo(DrawPoint(right, bottom)), PathStep.LineTo(DrawPoint(left, bottom)), PathStep.Close
    )
    val cx = (left + right) / 2
    val cy = (top + bottom) / 2
    val kx = (right - left) / 2 * ROUNDNESS
    val ky = (bottom - top) / 2 * ROUNDNESS
    return listOf(
        PathStep.MoveTo(DrawPoint(cx, top)),
        PathStep.CubicTo(DrawPoint(cx + kx, top), DrawPoint(right, cy - ky), DrawPoint(right, cy)),
        PathStep.CubicTo(DrawPoint(right, cy + ky), DrawPoint(cx + kx, bottom), DrawPoint(cx, bottom)),
        PathStep.CubicTo(DrawPoint(cx - kx, bottom), DrawPoint(left, cy + ky), DrawPoint(left, cy)),
        PathStep.CubicTo(DrawPoint(left, cy - ky), DrawPoint(cx - kx, top), DrawPoint(cx, top)),
        PathStep.Close
    )
}

/**
 * Image [imageId] the whole width with its [zones] over it, each as [look] says: the one place
 * zones are drawn, for a field, a correction or the drawing of the zones themselves. It knows
 * nothing of what a zone stands for.
 *
 * @param numbered Whether each zone bears its number, its place in [zones] from 1
 * @param overlay What its owner adds to the image's touches, given the image's size in pixels
 */
@Composable
fun ZonesImage(
    imageId: String,
    zones: List<ImageZone>,
    look: (ImageZone) -> ZoneLook,
    numbered: Boolean = false,
    overlay: (IntSize) -> Modifier = { Modifier }
) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val density = LocalDensity.current
    val widthPx = with(density) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    when (val load = rememberImage(imageId, widthPx)) {
        ImageLoad.Loading -> Box(Modifier.height(IMAGE_THUMBNAIL_HEIGHT))
        ImageLoad.Missing -> UI.Text(s.shared("ai_image_missing"), TextType.ERROR)
        is ImageLoad.Loaded -> {
            var size by remember(imageId) { mutableStateOf(IntSize.Zero) }
            val stroke = with(density) { 2.dp.toPx() }
            // Opaque whatever the theme's drawings make of a fill: what is covered must not be read
            val surface = CurrentTheme.getCurrentColorScheme().surface.copy(alpha = 1f)
            Box(modifier = Modifier.fillMaxWidth().onSizeChanged { size = it }) {
                Image(
                    bitmap = load.bitmap.asImageBitmap(),
                    contentDescription = s.shared("ai_image_block"),
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth()
                )
                if (size != IntSize.Zero) {
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    val shown = zones.mapIndexed { index, zone -> Triple(index, zone, look(zone)) }
                    Canvas(modifier = Modifier.matchParentSize()) {
                        shown.filter { it.third.covers }.forEach { (_, zone, _) ->
                            val corner = Offset((zone.x * width).toFloat(), (zone.y * height).toFloat())
                            val area = Size((zone.width * width).toFloat(), (zone.height * height).toFloat())
                            if (zone.shape == ImageZone.Shape.RECTANGLE) drawRect(surface, corner, area) else drawOval(surface, corner, area)
                        }
                    }
                    val shapes = shown.flatMap { (index, zone, look) ->
                        val color = look.color ?: return@flatMap emptyList()
                        val steps = outline(zone, width, height)
                        listOfNotNull(
                            DrawShape.Path(steps, color, 1f, stroke, null, filled = false),
                            DrawShape.Label((index + 1).toString(), DrawPoint(((zone.x + zone.width / 2) * width).toFloat(), ((zone.y + zone.height / 2) * height).toFloat()),
                                TextAnchor.MIDDLE, TextBaseline.MIDDLE, color).takeIf { numbered }
                        )
                    }
                    UI.Drawing(Drawing(width, height, shapes), Modifier)
                    Box(modifier = Modifier.matchParentSize().then(overlay(size)))
                }
            }
        }
    }
}

/**
 * The image of an IMAGE_ZONE field to touch (ImageZoneField): its zones outlined and a touch
 * beside them without effect, or nothing drawn and such a touch an answer. The place touched last
 * shows as chosen, in a zone that is drawn only.
 */
@Composable
fun ZoneInput(field: FieldDefinition, value: String?, onChange: (Any?) -> Unit, required: Boolean = false) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val image = ImageZoneField.image(field.config)
    val zones = remember(field.config) { ImageZoneField.zones(field.config) }
    val shows = ImageZoneField.showZones(field.config)
    val change by rememberUpdatedState(onChange)
    // Where the finger went, shown where the zones are not: the zone's own outline would give it away
    var touched by remember(image) { mutableStateOf<Offset?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        UI.FieldLabel(field.displayName, required)
        if (image == null) { UI.Text(s.shared("ai_image_missing"), TextType.ERROR); return@Column }
        Box {
            ZonesImage(image, zones, { zone -> if (!shows) ZoneLook.INVISIBLE else if (zone.id == value) ZoneLook.CHOSEN else ZoneLook.OUTLINED }) { size ->
                Modifier.pointerInput(zones, size) {
                    detectTapGestures { at ->
                        val zone = ImageZone.at(zones, at.x.toDouble() / size.width, at.y.toDouble() / size.height)
                        when {
                            zone != null -> { touched = at; change(zone.id) }
                            !shows -> { touched = at; change(ImageZoneField.OUTSIDE) }
                        }
                    }
                }
            }
            val mark = touched
            if (!shows && mark != null && value != null) {
                val ink = CurrentTheme.getCurrentColorScheme().primary
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawCircle(ink, 8.dp.toPx(), mark)
                    drawCircle(androidx.compose.ui.graphics.Color.White, 3.dp.toPx(), mark)
                }
            }
        }
        if (shows) UI.Text(value?.let { ImageZoneField.labels(field.config)[it] ?: it } ?: s.shared("image_zone_touch"), TextType.CAPTION)
        else UI.Text(s.shared(if (value == null) "image_zone_touch_hidden" else "image_zone_touch_again"), TextType.CAPTION)
        if (value != null && !required) UI.Button(type = ButtonType.DEFAULT, size = UISize.S, onClick = { touched = null; onChange(null) }) {
            UI.Text(s.shared("image_zone_clear"), TextType.LABEL)
        }
    }
}

/** What a finger does from where it lands on an image whose zones are drawn. */
private sealed class ZoneDrag {
    data class New(val from: Offset) : ZoneDrag()
    data class Move(val zone: ImageZone) : ZoneDrag()
    data class Resize(val zone: ImageZone) : ZoneDrag()
}

/**
 * Zones drawn with a finger on the image [imageId]: a finger drawn across the image makes one,
 * a touch chooses one, which a finger then moves, or stretches by its bottom right corner; the one
 * chosen changes its shape or goes by a button. [zones] are stored zones (ImageZone), whose other
 * keys stay as they are.
 */
@Composable
fun ZonesEditor(imageId: String, zones: List<JSONObject>, onChange: (List<JSONObject>) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val read = zones.mapNotNull { zone -> ImageZone.of(app.treelune.core.utils.JsonUtils.toMap(zone))?.let { it to zone } }
    val current by rememberUpdatedState(read)
    val change by rememberUpdatedState(onChange)
    val density = LocalDensity.current
    var chosen by rememberSaveable(imageId) { mutableStateOf<String?>(null) }
    var shape by rememberSaveable { mutableStateOf(ImageZone.Shape.RECTANGLE) }
    // The zone under the finger as it is being drawn, written once the finger lifts
    var drawn by remember { mutableStateOf<ImageZone?>(null) }

    fun write(zone: ImageZone) = change(
        if (current.any { it.first.id == zone.id }) current.map { (z, json) -> if (z.id == zone.id) zone.over(json) else json }
        else current.map { it.second } + zone.over()
    )

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        UI.Text(s.shared("image_zone_draw"), TextType.CAPTION)
        val shown = read.map { it.first }.map { if (it.id == drawn?.id) drawn!! else it }.let { list -> drawn?.takeIf { d -> list.none { it.id == d.id } }?.let { list + it } ?: list }
        ZonesImage(imageId, shown, { if (it.id == (drawn?.id ?: chosen)) ZoneLook.CHOSEN else ZoneLook.OUTLINED }, numbered = true) { size ->
            val reach = with(density) { 24.dp.toPx() }
            fun rounded(value: Double) = Math.round(value * 10_000) / 10_000.0
            Modifier
                .pointerInput(size) {
                    detectTapGestures { at ->
                        chosen = ImageZone.at(current.map { it.first }, at.x.toDouble() / size.width, at.y.toDouble() / size.height)?.id
                    }
                }
                .pointerInput(size) {
                    var drag: ZoneDrag? = null
                    var start = Offset.Zero
                    var at = Offset.Zero
                    detectDragGestures(
                        onDragStart = { from ->
                            start = from
                            at = from
                            val zone = current.map { it.first }.firstOrNull { it.id == chosen }
                            val corner = zone?.let { Offset(((it.x + it.width) * size.width).toFloat(), ((it.y + it.height) * size.height).toFloat()) }
                            drag = when {
                                zone != null && (corner!! - from).getDistance() <= reach -> ZoneDrag.Resize(zone)
                                zone != null && zone.contains(from.x.toDouble() / size.width, from.y.toDouble() / size.height) -> ZoneDrag.Move(zone)
                                else -> ZoneDrag.New(from)
                            }
                            if (drag is ZoneDrag.New) chosen = null
                        },
                        onDrag = { event, amount ->
                            event.consume()
                            at += amount
                            val dx = (at.x - start.x).toDouble() / size.width
                            val dy = (at.y - start.y).toDouble() / size.height
                            drawn = when (val d = drag) {
                                null -> null
                                is ZoneDrag.New -> {
                                    val x1 = (d.from.x.toDouble() / size.width).coerceIn(0.0, 1.0)
                                    val y1 = (d.from.y.toDouble() / size.height).coerceIn(0.0, 1.0)
                                    val x2 = (x1 + dx).coerceIn(0.0, 1.0)
                                    val y2 = (y1 + dy).coerceIn(0.0, 1.0)
                                    ImageZone(drawn?.id ?: SettingDefaults.newId(), shape, minOf(x1, x2), minOf(y1, y2), Math.abs(x2 - x1), Math.abs(y2 - y1))
                                }
                                is ZoneDrag.Move -> d.zone.copy(x = (d.zone.x + dx).coerceIn(0.0, 1.0 - d.zone.width), y = (d.zone.y + dy).coerceIn(0.0, 1.0 - d.zone.height))
                                is ZoneDrag.Resize -> d.zone.copy(
                                    width = (d.zone.width + dx).coerceIn(ImageZone.SMALLEST, 1.0 - d.zone.x),
                                    height = (d.zone.height + dy).coerceIn(ImageZone.SMALLEST, 1.0 - d.zone.y)
                                )
                            }
                        },
                        onDragEnd = {
                            drawn?.let { it.copy(x = rounded(it.x), y = rounded(it.y), width = rounded(it.width), height = rounded(it.height)) }
                                // A finger that barely moved drew nothing one could touch
                                ?.takeIf { it.width >= ImageZone.SMALLEST && it.height >= ImageZone.SMALLEST }
                                ?.let { write(it); chosen = it.id }
                            drawn = null
                            drag = null
                        },
                        onDragCancel = { drawn = null; drag = null }
                    )
                }
        }
        val picked = read.firstOrNull { it.first.id == chosen }
        val inUse = picked?.first?.shape ?: shape
        ButtonRow {
            ImageZone.Shape.entries.forEach { option ->
                UI.Button(type = if (option == inUse) ButtonType.PRIMARY else ButtonType.DEFAULT, size = UISize.S, onClick = {
                    shape = option
                    picked?.let { write(it.first.copy(shape = option)) }
                }) { UI.Text(s.shared("image_zone_shape_${option.key}"), TextType.LABEL) }
            }
            if (picked != null) UI.Button(type = ButtonType.DANGER, size = UISize.S, onClick = {
                chosen = null
                onChange(zones.filter { it !== picked.second })
            }) { UI.Text(s.shared("image_zone_remove"), TextType.LABEL) }
        }
    }
}

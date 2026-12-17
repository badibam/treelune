package app.treelune.core.themes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

/**
 * The ways a theme sets a tile's part off its background (ThemeContract.OnDecor), from its surface
 * colour, never by looking at the image: each theme picks the one that speaks its register.
 */
enum class DecorStyle {
    /** A rounded plate, a round one under an icon. */
    ROUND,
    /** A square plate, as square as the theme's frames. */
    SQUARE,
    /** A square plate edged with the ink: a label pinned on the drawing. */
    LABEL,
    /** A stain of the ground fading out at its edge, as a wash on paper. */
    STAIN
}

/**
 * The plate's colour: the surface's, where every text of the theme reads, the quiet ones too; with
 * [color], the tile's own, that surface tinted by it, never the plain colour, on which they would not.
 */
@Composable
fun decorPlateColor(color: Color?): Color = decorEdgeColor(color).copy(alpha = DECOR_PLATE_ALPHA)

/** The plate's colour, plain: what a theme draws around an icon instead of a plate (a contour, a ring filled). */
@Composable
fun decorEdgeColor(color: Color?): Color = CurrentTheme.getCurrentColorScheme().surface.let { surface -> color?.let { lerp(surface, it, DECOR_TINT) } ?: surface }

/** How much of the tile's colour its plates take. */
private const val DECOR_TINT = 0.25f

/**
 * [content] set off its background in [style], the plate tinted by [color] when the tile sets its
 * own ([decorPlateColor]); [bareIcon], an icon left as it is, the theme already laying it on a
 * full pill.
 */
@Composable
fun DecorPlate(style: DecorStyle, icon: Boolean, color: Color?, bareIcon: Boolean = false, content: @Composable () -> Unit) {
    if (icon && bareIcon) return content()
    val scheme = CurrentTheme.getCurrentColorScheme()
    val plate = decorPlateColor(color)
    val modifier = when (style) {
        DecorStyle.ROUND -> Modifier.background(plate, RoundedCornerShape(if (icon) 50 else 12))
        DecorStyle.SQUARE -> Modifier.background(plate, RectangleShape)
        DecorStyle.LABEL -> Modifier.background(plate, RectangleShape).border(1.dp, scheme.onSurface.copy(alpha = 0.6f), RectangleShape)
        DecorStyle.STAIN -> Modifier.drawBehind {
            drawRect(Brush.radialGradient(listOf(plate, plate.copy(alpha = plate.alpha * 0.6f), Color.Transparent), radius = maxOf(size.width, size.height) * 0.75f))
        }
    }
    // An icon a little inside its plate, a text bringing its own margins (OnGround)
    Box(modifier = if (icon) modifier.padding(app.treelune.core.ui.UI.Space.XS) else modifier, contentAlignment = Alignment.Center) { content() }
}

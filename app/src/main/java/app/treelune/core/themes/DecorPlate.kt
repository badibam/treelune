package app.treelune.core.themes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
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
 * [content] set off its background in [style], the plate in [color] when the tile sets its own,
 * in the surface's otherwise; [bareIcon], an icon left as it is, the theme already laying it on a
 * full pill.
 */
@Composable
fun DecorPlate(style: DecorStyle, icon: Boolean, color: Color?, bareIcon: Boolean = false, content: @Composable () -> Unit) {
    if (icon && bareIcon) return content()
    val scheme = CurrentTheme.getCurrentColorScheme()
    val plate = (color ?: scheme.surface).copy(alpha = DECOR_PLATE_ALPHA)
    val modifier = when (style) {
        DecorStyle.ROUND -> Modifier.background(plate, RoundedCornerShape(if (icon) 50 else 12))
        DecorStyle.SQUARE -> Modifier.background(plate, RectangleShape)
        DecorStyle.LABEL -> Modifier.background(plate, RectangleShape).border(1.dp, scheme.onSurface.copy(alpha = 0.6f), RectangleShape)
        DecorStyle.STAIN -> Modifier.drawBehind {
            drawRect(Brush.radialGradient(listOf(plate, plate.copy(alpha = plate.alpha * 0.6f), Color.Transparent), radius = maxOf(size.width, size.height) * 0.75f))
        }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) { content() }
}

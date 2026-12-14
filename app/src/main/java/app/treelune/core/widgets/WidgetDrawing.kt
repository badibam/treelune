package app.treelune.core.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import app.treelune.core.icons.IconRaster
import app.treelune.core.icons.Icons
import app.treelune.core.icons.bitmap
import app.treelune.core.themes.PaletteMode
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.ButtonAction
import app.treelune.themes.default.DefaultTheme

/**
 * A widget's cells drawn as images, in one drawing whatever the app's theme (docs/UI.md,
 * « Widgets »): the default theme's, an icon on its badge in its tag's colour, light or dark as
 * the phone is; the mark of an icon that acts and a gesture's button in the badge's tones reversed,
 * as the default theme draws them (DefaultTheme.ActionMark, GestureButton). The launcher draws a
 * widget from a limited description, without the app's themes, fonts or textures: each cell is
 * one image, drawn once for the light palette and once for the dark, the launcher showing the one
 * the phone is in (the layouts' `widget_light` and `widget_dark`).
 */
object WidgetDrawing {

    /** A badge's side against its icon's, as the default theme's (DefaultTheme.ITEM_BADGE_SCALE). */
    private const val BADGE_SCALE = 1.5f

    /** The badge's fill and ink of [color] in [mode], as the default theme's ItemIcon. */
    private fun tones(color: TagColor?, mode: PaletteMode): Pair<Int, Int> {
        val scheme = DefaultTheme.getColorScheme(mode, 0)
        return when {
            color == null || color == TagColor.GREY -> scheme.surfaceVariant.toArgb() to scheme.onSurfaceVariant.toArgb()
            mode == PaletteMode.DARK -> DefaultTheme.itemIconDeepTone(color, mode).toArgb() to DefaultTheme.getTagColor(color, mode).toArgb()
            else -> DefaultTheme.getTagColor(color, mode).toArgb() to DefaultTheme.itemIconDeepTone(color, mode).toArgb()
        }
    }

    /**
     * An icon cell [sidePx] square: [iconName] on its badge in [color], the [mark] of an icon that
     * acts at its bottom left, a dot at its top right when something waits; with a [value] under
     * it, on the surface, in the readout's state colour, the badge smaller to leave it room.
     */
    fun icon(context: Context, iconName: String?, color: TagColor?, mode: PaletteMode, sidePx: Int, mark: ButtonAction?, waiting: Boolean,
             value: WidgetPieces.Second.Value?): Bitmap {
        val bitmap = Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val (badge, ink) = tones(color, mode)
        val scheme = DefaultTheme.getColorScheme(mode, 0)
        val badgeSide = if (value != null) sidePx * 0.62f else sidePx * 0.86f
        val left = (sidePx - badgeSide) / 2f
        val top = if (value != null) sidePx * 0.04f else (sidePx - badgeSide) / 2f
        val iconSide = badgeSide / BADGE_SCALE
        canvas.drawRoundRect(RectF(left, top, left + badgeSide, top + badgeSide), iconSide * 0.4f, iconSide * 0.4f, fill(badge))
        (picture(context, iconName, color, mode, iconSide) ?: symbol(context, iconName ?: "circle", iconSide, ink))?.let { canvas.drawBitmap(it, left + (badgeSide - iconSide) / 2f, top + (badgeSide - iconSide) / 2f, null) }
        if (mark != null) {
            // Ringed by the surface, to stand off the badge it covers
            val radius = badgeSide * 0.2f
            val cx = left + radius * 0.8f
            val cy = top + badgeSide - radius * 0.8f
            canvas.drawCircle(cx, cy, radius, fill(scheme.surface.toArgb()))
            canvas.drawCircle(cx, cy, radius - sidePx * 0.015f, fill(ink))
            val markSide = radius * 1.3f
            symbol(context, mark.iconName, markSide, badge)?.let { canvas.drawBitmap(it, cx - markSide / 2f, cy - markSide / 2f, null) }
        }
        if (waiting) canvas.drawCircle(left + badgeSide - badgeSide * 0.06f, top + badgeSide * 0.06f, badgeSide * 0.09f, fill(scheme.primary.toArgb()))
        if (value != null) {
            // The state's hue, deep on the light surface, bright on the dark one
            val textColor = when {
                value.color == null || value.color == TagColor.GREY -> scheme.onSurface
                mode == PaletteMode.DARK -> DefaultTheme.getTagColor(value.color, mode)
                else -> DefaultTheme.itemIconDeepTone(value.color, mode)
            }.toArgb()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = textColor; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
            val room = RectF(sidePx * 0.04f, top + badgeSide + sidePx * 0.04f, sidePx * 0.96f, sidePx * 0.98f)
            val text = fitted(value.text, paint, room.width() - room.height() * 0.6f, room.height() * 0.62f)
            canvas.drawRoundRect(room, room.height() / 2f, room.height() / 2f, fill(scheme.surface.toArgb()))
            canvas.drawText(text, room.centerX(), room.centerY() - (paint.descent() + paint.ascent()) / 2f, paint)
        }
        return bitmap
    }

    /** A gesture's cell [sidePx] square: a disc in the badge's ink, [action]'s symbol in its fill. */
    fun gesture(context: Context, action: ButtonAction, color: TagColor?, mode: PaletteMode, sidePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val (badge, ink) = tones(color, mode)
        val radius = sidePx * 0.3f
        canvas.drawCircle(sidePx / 2f, sidePx / 2f, radius, fill(ink))
        val side = radius * 2f / BADGE_SCALE
        symbol(context, action.iconName, side, badge)?.let { canvas.drawBitmap(it, (sidePx - side) / 2f, (sidePx - side) / 2f, null) }
        return bitmap
    }

    /** What waits, counted, [sidePx] square: the number on the badge's fill in its ink, a check for none (IconCount). */
    fun count(context: Context, count: Int, color: TagColor?, mode: PaletteMode, sidePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val (badge, ink) = tones(color, mode)
        val radius = sidePx * 0.3f
        canvas.drawCircle(sidePx / 2f, sidePx / 2f, radius, fill(badge))
        if (count > 0) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = ink; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
            val text = fitted(count.toString(), paint, radius * 1.6f, radius * 1.1f)
            canvas.drawText(text, sidePx / 2f, sidePx / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
        } else {
            val side = radius * 2f / BADGE_SCALE
            symbol(context, "check", side, ink)?.let { canvas.drawBitmap(it, (sidePx - side) / 2f, (sidePx - side) / 2f, null) }
        }
        return bitmap
    }

    /** The icon [iconName] in its own colours, its tinted part in [color], [side] px square; null for any other icon. */
    private fun picture(context: Context, iconName: String?, color: TagColor?, mode: PaletteMode, side: Float): Bitmap? {
        val icon = iconName?.let { Icons.image(context, it) }?.takeIf { it.picture != null } ?: return null
        return icon.picture?.of(mode, color?.let { DefaultTheme.pictureTone(it, mode).toArgb() })
            ?.let { DefaultTheme.pictureRaster(icon, it, side.toInt().coerceAtLeast(1)).bitmap() }
    }

    /** [iconName] [side] px square in [color]; null for a name the vocabulary does not hold, logged by Icons. */
    private fun symbol(context: Context, iconName: String, side: Float, color: Int): Bitmap? {
        val icon = Icons.image(context, iconName) ?: return null
        val px = side.toInt().coerceAtLeast(1)
        val mask = IconRaster.mask(icon, px)
        val tinted = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        Canvas(tinted).drawBitmap(mask, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) })
        return tinted
    }

    /** [text] at the size that fills [height], smaller to hold in [width], cut by « … » below half of it. */
    private fun fitted(text: String, paint: Paint, width: Float, height: Float): String {
        paint.textSize = height
        val natural = paint.measureText(text)
        if (natural <= width) return text
        paint.textSize = maxOf(height * 0.5f, height * width / natural)
        var cut = text
        while (cut.isNotEmpty() && paint.measureText("$cut…") > width) cut = cut.dropLast(1)
        return if (cut.length == text.length) text else "$cut…"
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
}

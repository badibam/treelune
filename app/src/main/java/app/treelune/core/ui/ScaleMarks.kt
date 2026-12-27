package app.treelune.core.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * The marks of a scale's track (SliderSteps.marks), what says it is a scale before it is answered:
 * [draw] is called at the centre of each, where the handle, [knob] wide, stands on that stop, with
 * whether the mark is in the part chosen ([chosen], null without an answer). The theme draws them,
 * under its handle.
 */
fun DrawScope.scaleMarks(marks: List<Float>, knob: Float, chosen: Float?, draw: DrawScope.(centre: Offset, reached: Boolean) -> Unit) {
    marks.forEach { mark ->
        draw(Offset(knob / 2 + (size.width - knob) * mark, size.height / 2), chosen != null && mark <= chosen + SCALE_ROUNDING)
    }
}

/** What a mark and a value on the same stop may differ by, in fractions of the track. */
const val SCALE_ROUNDING = 0.0001f

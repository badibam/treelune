package app.treelune.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/**
 * One of the things [SideBySide] lays.
 *
 * @property texts What it must show on one line for it to be read: its label, its options
 * @property weight Its share of the width beside the others
 * @property framed Whether it is a field, whose frame and arrow take room around its text
 * @property type The text those are written in
 * @property content It, told whether it stands under the others rather than beside them
 */
class Beside(
    val texts: List<String>,
    val weight: Float = 1f,
    val framed: Boolean = true,
    val type: TextType = TextType.BODY,
    val content: @Composable (stacked: Boolean) -> Unit
)

/** Whether things needing [needs] pixels hold in their shares, by [weights], of [width] parted by [gap]. Pure. */
internal fun besideHolds(needs: List<Int>, weights: List<Float>, width: Int, gap: Int): Boolean {
    val shared = width - gap * (needs.size - 1)
    return needs.indices.all { needs[it] <= shared * weights[it] / weights.sum() }
}

/**
 * Things side by side while each holds what it says ([Beside.texts]) in its share of the width,
 * else one under the other across the whole of it, in the order given: a narrow screen or a large
 * text stacks them by itself, no setting asked, as [ButtonRow] does its buttons. All of them or
 * none: never two on a line and the third under it.
 *
 * The texts are measured in the theme's own, at the size step and at Android's text size; what
 * each may show counts, not what it shows now, so that a choice does not move the fields.
 */
@Composable
fun SideBySide(items: List<Beside>, modifier: Modifier = Modifier) {
    val gap = UI.Space.S
    val frame = UI.Space.XL * 2
    SubcomposeLayout(modifier) { constraints ->
        val width = constraints.maxWidth
        val gapPx = gap.roundToPx()
        val needs = items.mapIndexed { index, item ->
            val widest = subcompose("texts $index") { item.texts.forEach { UI.Text(it, item.type, maxLines = 1) } }.maxOfOrNull { it.measure(Constraints()).width } ?: 0
            if (item.framed && widest > 0) widest + frame.roundToPx() else widest
        }
        val weights = items.map { it.weight }
        val stacked = !besideHolds(needs, weights, width, gapPx)
        val shared = width - gapPx * (items.size - 1)
        // One slot per thing whichever way it is laid: what is being typed in it is kept
        val placed = items.mapIndexed { index, item ->
            val own = if (stacked) width else (shared * item.weight / weights.sum()).toInt()
            subcompose(index) { Box { item.content(stacked) } }.first().measure(Constraints(minWidth = own, maxWidth = own))
        }
        val height = if (stacked) placed.sumOf { it.height } + gapPx * (placed.size - 1).coerceAtLeast(0) else placed.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            var at = 0
            placed.forEach { thing ->
                if (stacked) thing.place(0, at) else thing.place(at, 0)
                at += (if (stacked) thing.height else thing.width) + gapPx
            }
        }
    }
}

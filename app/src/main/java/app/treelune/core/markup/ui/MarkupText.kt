package app.treelune.core.markup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import app.treelune.core.icons.Icons
import app.treelune.core.markup.Markup
import app.treelune.core.markup.MarkupBlock
import app.treelune.core.markup.Run
import app.treelune.core.ui.Emphasis
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/** The icon before a line of a list that names no button. */
private const val LIST_MARK = "dot"

/**
 * A long text drawn from its markup (Markup): subtitles, paragraphs, lines of a list, each behind
 * the icon of the button it names or a dot, and lines of a numbered list behind their number.
 * [icons] for an app's text (the Guide, a tool type's usage), whose list lines may begin with
 * their icon; never for the user's. [selectable] but where a touch acts on it. A hidden passage is
 * hidden, the theme's way, until touched, a second touch hiding it again; it is hidden each time the text is shown anew.
 */
@Composable
fun MarkupText(text: String, icons: Boolean, type: TextType = TextType.BODY, selectable: Boolean = true, align: TextAlign? = null) {
    val blocks = remember(text, icons) { Markup.parse(text, icons) }
    // Read, so selectable, one selection across its paragraphs; not where a touch acts on it (the band)
    val body: @Composable () -> Unit = { Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S), horizontalAlignment = if (align == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start) {
        blocks.forEachIndexed { i, block ->
            when (block) {
                // A subtitle stands apart from what comes before it. STRONG, ranked under HEADING in
                // every theme, so that it stays under the chapter's part titles (SUBTITLE has no rank)
                is MarkupBlock.Heading -> Box(modifier = if (i > 0) Modifier.padding(top = UI.Space.S) else Modifier) {
                    UI.Text(marked(block.runs), TextType.STRONG, textAlign = align)
                }
                is MarkupBlock.Paragraph -> UI.Text(marked(block.runs), type, textAlign = align)
                is MarkupBlock.Item -> Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.Top) {
                    UI.Icon(block.icon ?: LIST_MARK)
                    Box(modifier = Modifier.weight(1f)) { UI.Text(marked(block.runs), type) }
                }
                // Its number where a list line has its dot, in the text's own type
                is MarkupBlock.Numbered -> Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.Top) {
                    UI.Text("${block.number}.", type)
                    Box(modifier = Modifier.weight(1f)) { UI.Text(marked(block.runs), type) }
                }
            }
        }
    } }
    if (selectable) UI.Selectable(body) else body()
}

/**
 * [runs] as one text, each marked run in the theme's bold, italic, or both; a hidden passage, all
 * its runs together, a touch on it showing or hiding it; an icon the vocabulary does not have, as typed.
 */
@Composable
private fun marked(runs: List<Run>): AnnotatedString {
    val bold = UI.emphasis(Emphasis.BOLD)
    val italic = UI.emphasis(Emphasis.ITALIC)
    val context = LocalContext.current
    // The passages touched, each by its first run
    var shown by remember(runs) { mutableStateOf(emptySet<Int>()) }
    return remember(runs, bold, italic, shown) {
        buildAnnotatedString {
            // Hidden, a passage does not show its emphasis either
            fun write(run: Run, concealed: Boolean) {
                val style = when {
                    run.bold && run.italic -> bold.merge(italic)
                    run.bold -> bold
                    run.italic -> italic
                    else -> null
                }
                val name = run.icon?.takeIf { Icons.image(context, it) != null }
                if (name != null) icon(name, concealed) else if (style == null || concealed) append(run.text) else withStyle(style) { append(run.text) }
            }
            var i = 0
            while (i < runs.size) {
                if (!runs[i].hidden) { write(runs[i++], concealed = false); continue }
                val first = i
                while (i < runs.size && runs[i].hidden) i++
                val passage = runs.subList(first, i)
                withLink(LinkAnnotation.Clickable("hidden", null) { shown = if (first in shown) shown - first else shown + first }) {
                    if (first in shown) passage.forEach { write(it, concealed = false) } else hidden { passage.forEach { write(it, concealed = true) } }
                }
            }
        }
    }
}

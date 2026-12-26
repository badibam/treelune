package app.treelune.core.markup.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.toUpperCase
import androidx.compose.ui.unit.em
import app.treelune.core.icons.Icons
import app.treelune.core.themes.CurrentTheme

/** The annotation of a passage still hidden, and that of an icon, its name as value (MarkupText). */
private const val HIDDEN = "markup.hidden"
private const val ICON = "markup.icon"

/** What stands for an icon inside a passage still hidden. */
private const val HIDDEN_ICON = "●"

/** What [write] appends, drawn by [MarkedText] as the theme hides it. */
internal fun AnnotatedString.Builder.hidden(write: AnnotatedString.Builder.() -> Unit) {
    pushStringAnnotation(HIDDEN, "")
    write()
    pop()
}

/** The icon [name], drawn by [MarkedText] in the text's size and ink; [concealed] inside a hidden passage. */
internal fun AnnotatedString.Builder.icon(name: String, concealed: Boolean) {
    if (concealed) return append(HIDDEN_ICON)
    pushStringAnnotation(ICON, name)
    appendInlineContent(name, name)
    pop()
}

/**
 * This text in capitals, for a theme that writes some of its types so, its passages hidden, its
 * icons and its links kept where they stand: Compose's toUpperCase loses the annotations.
 */
fun AnnotatedString.inCapitals(): AnnotatedString {
    val locale = LocaleList(java.util.Locale.getDefault().toLanguageTag())
    val texts = getStringAnnotations(0, length)
    val links = getLinkAnnotations(0, length)
    // Each place something begins or ends, and where it stands once in capitals, a letter becoming two at times (ß, SS)
    val places = (listOf(0, length) + (spanStyles + paragraphStyles + texts + links).flatMap { listOf(it.start, it.end) }).distinct().sorted()
    val written = StringBuilder()
    val moved = mutableMapOf(0 to 0)
    places.zipWithNext { start, end ->
        written.append(text.substring(start, end).toUpperCase(locale))
        moved[end] = written.length
    }
    return buildAnnotatedString {
        append(written.toString())
        spanStyles.forEach { addStyle(it.item, moved.getValue(it.start), moved.getValue(it.end)) }
        paragraphStyles.forEach { addStyle(it.item, moved.getValue(it.start), moved.getValue(it.end)) }
        texts.forEach { addStringAnnotation(it.tag, it.item, moved.getValue(it.start), moved.getValue(it.end)) }
        links.forEach { range ->
            when (val link = range.item) {
                is LinkAnnotation.Clickable -> addLink(link, moved.getValue(range.start), moved.getValue(range.end))
                is LinkAnnotation.Url -> addLink(link, moved.getValue(range.start), moved.getValue(range.end))
            }
        }
    }
}

/**
 * The text every theme draws its own through, in place of BasicText, [style] holding its ink: a
 * passage still hidden is drawn the theme's way (ThemeContract.hiddenPassage), an icon by the theme
 * (ThemeContract.Icon) in the text's size and ink. A text without either is BasicText's as it is.
 */
@Composable
fun MarkedText(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier, onTextLayout: (TextLayoutResult) -> Unit = {},
               overflow: TextOverflow = TextOverflow.Clip, maxLines: Int = Int.MAX_VALUE) {
    val hidden = remember(text) { text.getStringAnnotations(HIDDEN, 0, text.length) }
    val icons = remember(text) { text.getStringAnnotations(ICON, 0, text.length).map { it.item }.distinct() }
    if (hidden.isEmpty() && icons.isEmpty()) return BasicText(text, modifier, style, onTextLayout, overflow, maxLines = maxLines)

    val density = LocalDensity.current
    val concealed = CurrentTheme.current.hiddenPassage(style.color, with(density) { style.fontSize.toPx() })
    val shown = remember(text, concealed) {
        AnnotatedString.Builder(text).apply { hidden.forEach { addStyle(concealed, it.start, it.end) } }.toAnnotatedString()
    }
    val context = LocalContext.current
    val size = with(density) { style.fontSize.toDp() }
    val drawn = icons.associateWith { name ->
        InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
            // MarkupText writes the icons of the vocabulary alone
            Icons.image(context, name)?.let { CurrentTheme.current.Icon(it, size, name, style.color, null) }
        }
    }
    BasicText(shown, modifier, style, onTextLayout, overflow, maxLines = maxLines, inlineContent = drawn)
}

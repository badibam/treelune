package app.treelune.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.treelune.core.icons.IconIndex
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/** Icons shown for one search; a category shows all of its own. */
private const val SEARCH_RESULTS_SHOWN = 60

/** The icon whose cell sets the width of every cell of the grids: a name of eight letters, longer ones wrapping. */
private const val ICON_SAMPLE = "calendar"

/**
 * Where an icon browser stands: the words searched, the pack opened, the category opened in it.
 * [back] goes up one step, from a category to its pack, from a pack to the list of packs; a
 * search is left first.
 */
class IconPlace(query: androidx.compose.runtime.MutableState<String>, pack: androidx.compose.runtime.MutableState<String?>, category: androidx.compose.runtime.MutableState<String?>) {
    var query by query
    var pack by pack
    var category by category

    /** Whether it is on its first page: the packs, nothing searched. */
    val atHome: Boolean get() = query.isBlank() && pack == null

    fun back() {
        when {
            query.isNotBlank() -> query = ""
            category != null -> category = null
            else -> pack = null
        }
    }
}

/** An icon browser's place, kept across a rotation. */
@Composable
fun rememberIconPlace(): IconPlace {
    val query = rememberSaveable { mutableStateOf("") }
    val pack = rememberSaveable { mutableStateOf<String?>(null) }
    val category = rememberSaveable { mutableStateOf<String?>(null) }
    return remember { IconPlace(query, pack, category) }
}

/**
 * The vocabulary of icons browsed (docs/reference.md, « Icons »), by the picker and by the icons'
 * settings page alike: a search on top, over every pack at once whatever is opened, its results
 * grouped by pack under their count, Lucide first; nothing searched, the [suggested] icons and a
 * line per pack; a pack opened, what [packHead] draws of it, its categories, then its icons of no
 * category; a category opened, its icons. The search is the one the AI's ICONS command runs, so
 * the same words find the same icons on both sides. Lucide's tags are in English.
 *
 * @param index The vocabulary, which the caller reads again when a pack changes
 * @param current The icon marked as chosen; empty for none
 * @param onIcon An icon touched: chosen by the picker, opened by the settings page
 */
@Composable
fun IconBrowser(
    index: IconIndex,
    place: IconPlace,
    current: String,
    suggested: List<String> = emptyList(),
    packHead: (@Composable (IconIndex.Pack) -> Unit)? = null,
    onIcon: (String) -> Unit
) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val words = place.query.split(' ', ',').filter { it.isNotBlank() }

    UI.FormField(label = s.shared("tools_config_dialog_search"), value = place.query, onChange = { place.query = it }, required = false)

    if (words.isNotEmpty()) {
        val result = index.search(words, emptyList(), SEARCH_RESULTS_SHOWN)
        UI.Text(
            if (result.truncated) s.shared("tools_config_dialog_results_truncated").format(result.matches.size, result.total)
            else s.shared("tools_config_dialog_results").format(result.total),
            TextType.CAPTION
        )
        if (index.packs.size == 1 || result.matches.isEmpty()) IconGrid(result.matches.map { it.name }, current, onIcon, s)
        else index.packs.forEach { pack ->
            val shown = result.matches.filter { it.pack == pack.id }
            if (shown.isEmpty()) return@forEach
            UI.Text("${pack.name} (${result.countByPack[pack.id] ?: shown.size})", TextType.LABEL)
            IconGrid(shown.map { it.name }, current, onIcon, s)
        }
        return
    }

    val pack = index.packs.firstOrNull { it.id == place.pack }
    val category = place.category?.takeIf { pack != null && index.isCategory(it) }
    when {
        category != null -> {
            UI.ActionButton(action = ButtonAction.BACK, onClick = { place.back() })
            UI.Text(categoryTitle(s, category), TextType.LABEL)
            IconGrid(index.search(emptyList(), listOf(category), Int.MAX_VALUE).matches.map { it.name }, current, onIcon, s)
        }

        pack != null -> {
            UI.ActionButton(action = ButtonAction.BACK, onClick = { place.back() })
            UI.Text(pack.name, TextType.SUBTITLE)
            packHead?.invoke(pack)
            val categories = index.categories.filter { it.pack == pack.id && it.count > 0 }
            categories.forEach { listed ->
                Line(listed.icon.takeIf { it.isNotEmpty() }, categoryTitle(s, listed.id), listed.count) { place.category = listed.id }
            }
            val loose = index.search(emptyList(), emptyList(), Int.MAX_VALUE, listOf(pack.id)).matches.filter { it.categories.isEmpty() }
            if (loose.isNotEmpty()) IconGrid(loose.map { it.name }, current, onIcon, s)
        }

        else -> {
            val offered = suggested.mapNotNull { index.resolve(it) }.distinct()
            if (offered.isNotEmpty()) {
                UI.Text(s.shared("tools_config_dialog_suggested_icons"), TextType.LABEL)
                IconGrid(offered, current, onIcon, s)
            }
            UI.Text(s.shared("icon_packs_title"), TextType.LABEL)
            index.packs.forEach { listed ->
                Line(index.icons.firstOrNull { it.pack == listed.id }?.name, listed.name, listed.count) { place.category = null; place.pack = listed.id }
            }
        }
    }
}

/** A line that opens what it names: an icon standing for it, its name, how many icons it holds. */
@Composable
private fun Line(icon: String?, name: String, count: Int, onOpen: () -> Unit) {
    UI.Button(type = ButtonType.DEFAULT, onClick = onOpen) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(UI.Space.XS),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(UI.Space.M)
        ) {
            if (icon != null) UI.Icon(iconName = icon, size = 24.dp)
            Box(modifier = Modifier.weight(1f)) { UI.Text(name, TextType.BODY) }
            UI.Text(count.toString(), TextType.CAPTION)
        }
    }
}

/**
 * A category's title: Lucide's from the strings system, translated like any other text; a pack's
 * as the pack names it, its id without the pack's prefix.
 */
private fun categoryTitle(s: StringsContext, id: String): String =
    if ('/' in id) id.substringAfter('/').replace('-', ' ').replaceFirstChar { it.uppercase() }
    else s.shared("icon_category_${id.replace('-', '_')}")

@Composable
private fun IconGrid(
    names: List<String>,
    current: String,
    onIcon: (String) -> Unit,
    s: StringsContext
) {
    if (names.isEmpty()) {
        UI.Text(s.shared("tools_config_dialog_no_result"), TextType.CAPTION)
        return
    }
    // As many icons on a row as hold with a name of eight letters (ChoiceGrid)
    ChoiceGrid(names, sample = ICON_SAMPLE) { name ->
        UI.Button(
            type = if (current == name) ButtonType.PRIMARY else ButtonType.DEFAULT,
            // The smallest padding a text button has: the name needs the width
            size = Size.S,
            onClick = { onIcon(name) }
        ) {
            Column(
                modifier = Modifier.heightIn(min = 64.dp).padding(UI.Space.XS),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                UI.Icon(iconName = name, size = 28.dp)
                UI.Text(
                    text = name.substringAfter('/'),
                    type = TextType.CAPTION,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

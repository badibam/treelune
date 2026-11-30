package app.treelune.core.ui.components

import app.treelune.core.themes.IconColor
import app.treelune.core.themes.TagColor
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.treelune.core.icons.IconIndex
import app.treelune.core.icons.Icons
import app.treelune.core.ui.*
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext

/**
 * An icon's colour (docs/reference.md, « Icons »): none, then each of IconColor.NAMES, every
 * choice a small tile of the thing as the theme draws it, its icon in that colour and its
 * [texture] on it, the colour's name under it, the chosen one marked.
 *
 * @param current The stored colour name; null for none
 * @param iconName The thing's icon; blank while it has none
 * @param texture The thing's stored texture; null for none
 * @param onChange The name chosen, null for none
 */
@Composable
fun IconColorSelector(current: String?, iconName: String, texture: String?, onChange: (String?) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val motif = app.treelune.core.themes.Texture.of(texture)
    ChoiceGrid(listOf<String?>(null) + IconColor.NAMES, sample = null) { name ->
        AppearanceChoice(iconName, IconColor.of(name), motif, colorName(name, s), current == name) { onChange(name) }
    }
}

/** The name of an icon's colour as the screen says it; null for none. */
private fun colorName(name: String?, s: app.treelune.core.strings.StringsContext): String =
    s.shared(name?.let { "tag_color_${it.lowercase()}" } ?: "icon_color_none")

/**
 * The icon's colour of a zone or a tool chosen on a page of its config form
 * (SettingPageEditor): its line shows the icon in the colour, the page the IconColorSelector.
 *
 * @param iconName The thing's icon; blank while it has none
 * @param texture The thing's stored texture; null for none
 */
fun iconColorPage(label: String, iconName: String, texture: String?) = object : app.treelune.core.fields.settings.SettingPageEditor {
    override val label = label

    @Composable
    override fun Summary(value: Any?) {
        val context = LocalContext.current
        val name = value as? String
        AppearanceSummary(iconName, IconColor.of(name), app.treelune.core.themes.Texture.of(texture), colorName(name, remember { Strings.`for`(context = context) }))
    }

    @Composable
    override fun Edit(value: Any?, onChange: (Any?) -> Unit) {
        IconColorSelector(current = value as? String, iconName = iconName, texture = texture, onChange = { onChange(it) })
    }
}

/**
 * Reusable icon selector: the current icon and a button opening the picker.
 *
 * The picker is the browser of the vocabulary (IconBrowser) the icons' settings page shows too,
 * the [suggested] icons first; a touch on an icon chooses it.
 *
 * @param current Currently selected icon; null for none, which shows no icon
 * @param label What the icon is, before it: an icon in general by default
 * @param color Its colour, which it is shown in; null for a neutral icon
 * @param suggested Icons offered first: the tooltype's, or a starting set for a zone
 * @param onChange Callback called when an icon is selected
 * @param onClear Takes the chosen icon away, offered by a button while there is one to take away:
 *   what is left depends on the thing (none for a zone, its type's for a tool, the default one for
 *   an identity); null offers no button
 */
@Composable
fun IconSelector(
    current: String?,
    label: String? = null,
    color: TagColor? = null,
    suggested: List<String> = emptyList(),
    onChange: (String) -> Unit,
    onClear: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var showDialog by rememberSaveable { mutableStateOf(false) }

    val head: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.Text(label ?: s.shared("tools_config_label_icon"), TextType.LABEL)
            if (current != null) UI.ItemIcon(iconName = current, color = color, size = 32.dp)
        }
    }
    val buttons: @Composable () -> Unit = {
        UI.ActionButton(
            action = ButtonAction.SELECT,
            onClick = { showDialog = true }
        )
        if (onClear != null) UI.Button(type = ButtonType.DEFAULT, onClick = onClear) {
            UI.Text(s.shared("action_clear"), TextType.LABEL)
        }
    }
    // The label, the icon and the buttons on one line when they hold; else the buttons under them,
    // over the whole width, side by side or one under the other (ButtonRow): never a word cut
    val space = UI.Space.M
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gap = space.roundToPx()
        val free = androidx.compose.ui.unit.Constraints(maxHeight = constraints.maxHeight)
        val headPlaced = subcompose("head", head).single().measure(free)
        val natural = subcompose("natural", buttons).map { it.measure(free) }
        val inline = headPlaced.width + gap + natural.sumOf { it.width } + gap * (natural.size - 1).coerceAtLeast(0) <= constraints.maxWidth
        val rowWidth = if (inline) constraints.maxWidth - headPlaced.width - gap else constraints.maxWidth
        val row = subcompose("row") { ButtonRow(content = buttons) }.single()
            .measure(androidx.compose.ui.unit.Constraints(maxWidth = rowWidth, maxHeight = constraints.maxHeight))
        if (inline) {
            val height = maxOf(headPlaced.height, row.height)
            layout(constraints.maxWidth, height) {
                headPlaced.place(0, (height - headPlaced.height) / 2)
                row.place(headPlaced.width + gap, (height - row.height) / 2)
            }
        } else {
            layout(constraints.maxWidth, headPlaced.height + gap + row.height) {
                headPlaced.place(0, 0)
                row.place(0, headPlaced.height + gap)
            }
        }
    }

    if (showDialog) {
        IconPickerDialog(
            current = current.orEmpty(),
            suggested = suggested,
            s = s,
            onPick = {
                onChange(it)
                showDialog = false
            },
            onDismiss = { showDialog = false }
        )
    }
}

/** The window an icon is chosen in: the vocabulary browsed (IconBrowser), the [suggested] icons first. */
@Composable
private fun IconPickerDialog(
    current: String,
    suggested: List<String>,
    s: StringsContext,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val index = remember { Icons.index(context) }
    val place = rememberIconPlace()
    UI.Dialog(
        type = DialogType.SELECTION,
        onConfirm = {},
        onCancel = onDismiss
    ) {
        // A category or a search can hold hundreds of icons: the dialog body scrolls
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(UI.Space.S)
        ) {
            UI.Text(s.shared("tools_config_dialog_choose_icon"), TextType.SUBTITLE)
            IconBrowser(index, place, current, suggested = suggested, onIcon = onPick)
        }
    }
}

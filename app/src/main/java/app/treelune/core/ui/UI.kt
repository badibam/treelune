package app.treelune.core.ui

import app.treelune.core.themes.IconColor
import app.treelune.core.themes.ItemTexture
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.sound.UISignal
import app.treelune.core.ui.sound.rememberUISound
import app.treelune.core.ui.sound.signal
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.treelune.core.database.entities.Zone
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.markup.EmphasisMark
import app.treelune.core.markup.ListKind
import app.treelune.core.markup.MarkedInput
import app.treelune.core.markup.MarkupEditing
import org.json.JSONObject

/**
 * UI - Unified public API
 * ONLY VISUAL components (themed)
 * 
 * LAYOUTS: use Compose Row/Column/Box/Spacer directly
 * VISUALS: use UI.* for theming
 * 
 * Principle: UI.* → delegation to current theme via CurrentTheme.current
 */
object UI {
    
    // =====================================
    // LAYOUTS : USE COMPOSE DIRECTLY
    // =====================================
    // Row(..), Column(..), Box(..), Spacer(..) + modifiers Compose
    // NO wrappers - direct access for maximum flexibility

    /**
     * The spaces a screen puts between and around its elements, sized by the theme: never a dp
     * written in a screen, which a retro theme could not turn into whole cells.
     */
    object Space {
        val XS: Dp @Composable get() = CurrentTheme.current.spacing(Spacing.XS)
        val S: Dp @Composable get() = CurrentTheme.current.spacing(Spacing.S)
        val M: Dp @Composable get() = CurrentTheme.current.spacing(Spacing.M)
        val L: Dp @Composable get() = CurrentTheme.current.spacing(Spacing.L)
        val XL: Dp @Composable get() = CurrentTheme.current.spacing(Spacing.XL)
        /** The margin between a page's content and the sides of the screen (Spacing.EDGE). */
        val EDGE: Dp @Composable get() = CurrentTheme.current.spacing(Spacing.EDGE)
    }

    // =====================================
    // INTERACTIVE
    // =====================================
    
    /** A button; disabled, a touch on it says [refusal] when given, why it is (a state a Path's stage may not take now). */
    @Composable
    fun Button(
        type: ButtonType,
        size: Size = Size.M,
        state: ComponentState = ComponentState.NORMAL,
        refusal: String? = null,
        onClick: () -> Unit,
        content: @Composable () -> Unit
    ) {
        val sound = rememberUISound()
        RefusedWhenDisabled(state != ComponentState.DISABLED, refusal) {
            CurrentTheme.current.Button(type, size, state, { sound(UISignal.CONFIRM); onClick() }, content)
        }
    }
    
    @Composable
    fun ActionButton(
        action: ButtonAction,
        display: ButtonDisplay = ButtonDisplay.LABEL,
        size: Size = Size.M,
        type: ButtonType? = null,  // Optional override of default type
        enabled: Boolean = true,
        requireConfirmation: Boolean = false,  // Automatic confirmation dialog
        confirmMessage: String? = null,        // Custom message (null = default message)
        active: Boolean = false,               // Switched on while what it opens lasts
        icon: String? = null,                  // Drawn instead of the action's icon
        onClick: () -> Unit
    ) {
        val sound = rememberUISound()
        RefusedWhenDisabled(enabled) {
            CurrentTheme.current.ActionButton(action, display, size, type, enabled, requireConfirmation, confirmMessage, active, icon,
                { action.signal()?.let(sound); onClick() })
        }
    }

    /**
     * A gesture's button on a tile's second cell (docs/BRICKS.md, « Gesture »), in the tool's
     * [color] as the theme draws it (ThemeContract.GestureButton): at the size of the icon it pairs
     * with ([tileIconSize]), the two halves of a pair alike; the whole cell answering the touch, a
     * finger's target whatever the drawing's size.
     */
    @Composable
    fun GestureButton(play: app.treelune.core.gestures.GesturePlay, color: TagColor?) {
        val sound = rememberUISound()
        val label = play.action.label()
        RefusedWhenDisabled(play.enabled) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .clickable(enabled = play.enabled) { play.action.signal()?.let(sound); play.onTouch() }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center
            ) { CurrentTheme.current.GestureButton(play.action, color, play.enabled, tileIconSize()) }
        }
    }

    /** A button floating over the content, on a fill of its own (ThemeContract.FloatingButton). */
    @Composable
    fun FloatingButton(action: ButtonAction, onClick: () -> Unit) {
        val sound = rememberUISound()
        CurrentTheme.current.FloatingButton(action) { action.signal()?.let(sound); onClick() }
    }

    /**
     * What a disabled element is wrapped in: a touch on it is heard, and answered by the refusal
     * sound, in every theme (a touch with no answer reads as a screen that saw nothing). The
     * wrapper is there enabled too, so that an element enabled and disabled in turn stays the same.
     * A [refusal] given is said too, in the band of the page (Toast).
     */
    @Composable
    private fun RefusedWhenDisabled(enabled: Boolean, refusal: String? = null, content: @Composable () -> Unit) {
        val sound = rememberUISound()
        Box(modifier = Modifier.clickable(
            enabled = !enabled,
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
            onClick = { sound(UISignal.REFUSE); refusal?.let { Toast(it) } }
        )) { content() }
    }
    
    // =====================================
    // DISPLAY
    // =====================================
    
    /**
     * A text, in the theme's look. [selectable] lets Android's selection take a part of it: for a
     * text one reads, whoever wrote it (the user, the AI, the app), outside anything a touch or a
     * long press acts on (that gesture would be the selection's). An error or a warning always is:
     * it is read, and copied to be asked about.
     */
    @Composable
    fun Text(
        text: String,
        type: TextType,
        fillMaxWidth: Boolean = false,
        textAlign: TextAlign? = null,
        maxLines: Int = Int.MAX_VALUE,
        selectable: Boolean = false
    ) {
        if (selectable || type == TextType.ERROR || type == TextType.WARNING) Selectable { CurrentTheme.current.Text(text, type, fillMaxWidth, textAlign, maxLines) }
        else CurrentTheme.current.Text(text, type, fillMaxWidth, textAlign, maxLines)
    }

    /** A text whose runs carry the theme's emphasis ([emphasis]), under the same rules as a plain one. */
    @Composable
    fun Text(
        text: androidx.compose.ui.text.AnnotatedString,
        type: TextType,
        fillMaxWidth: Boolean = false,
        textAlign: TextAlign? = null,
        maxLines: Int = Int.MAX_VALUE,
        selectable: Boolean = false
    ) {
        if (selectable || type == TextType.ERROR || type == TextType.WARNING) Selectable { CurrentTheme.current.Text(text, type, fillMaxWidth, textAlign, maxLines) }
        else CurrentTheme.current.Text(text, type, fillMaxWidth, textAlign, maxLines)
    }

    /** How the current theme draws a run marked bold or italic. */
    @Composable
    fun emphasis(emphasis: Emphasis): androidx.compose.ui.text.SpanStyle = CurrentTheme.current.emphasis(emphasis)

    /**
     * [content] whose texts Android's selection can take, as one: the rule of [Text]'s selectable.
     * A selection shows the theme's bar (SelectionMenu).
     */
    @Composable
    fun Selectable(content: @Composable () -> Unit) {
        SelectionMenu { androidx.compose.foundation.text.selection.SelectionContainer { content() } }
    }

    /**
     * [text] put in the clipboard and said by a toast: the one way the app copies. Said on every
     * version: from Android 13 the system shows its own copy band, but some skins do not (Xiaomi's
     * HyperOS), and an app cannot know; where it does, the two show together a moment.
     */
    fun copy(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Treelune", text))
        Toast(app.treelune.core.strings.Strings.`for`(context = context).shared("text_copied"), Duration.SHORT)
    }
    
    /**
     * Centered text even if multiline - use in Box with contentAlignment = Alignment.Center
     */
    @Composable
    fun CenteredText(
        text: String,
        type: TextType
    ) {
        Text(text = text, type = type, fillMaxWidth = true, textAlign = TextAlign.Center)
    }
    
    
    @Composable
    fun Card(
        type: CardType,
        size: Size = Size.M,
        highlight: Boolean = false,
        content: @Composable () -> Unit
    ) = CurrentTheme.current.Card(type, size, highlight, content)

    /**
     * StatusIndicator - Colored circular indicator for status display
     * Used to show status (success/warning/error) with themed colors
     *
     * @param status The state it shows, which the theme colors
     * @param size The diameter of the circular indicator (default 8dp)
     */
    @Composable
    fun StatusIndicator(
        status: StatusColor,
        size: Dp = 8.dp
    ) = CurrentTheme.current.StatusIndicator(CurrentTheme.current.statusColor(status), size)

    /** The color of a state in the current theme, for what is not a StatusIndicator (an icon's tint). */
    @Composable
    fun statusColor(status: StatusColor): androidx.compose.ui.graphics.Color = CurrentTheme.current.statusColor(status)

    /** A view over the whole screen, on the theme's background (FullScreenDialog opens one). */
    @Composable
    fun FullScreen(content: @Composable () -> Unit) = CurrentTheme.current.FullScreen(content)

    /** The band across the top of a full-screen view: a title, a state, buttons, in a row. */
    @Composable
    fun HeaderBar(content: @Composable RowScope.() -> Unit) = CurrentTheme.current.HeaderBar(content)

    /**
     * A short colored label, such as an option of a colored CHOICE field.
     *
     * @param text The label
     * @param color The color's name; the theme decides what it looks like
     * @param maxLines The lines it wraps over at most, the last cut: one for a choice's option
     */
    @Composable
    fun Tag(
        text: String,
        color: app.treelune.core.themes.TagColor,
        maxLines: Int = 1
    ) = CurrentTheme.current.Tag(text, color, maxLines)

    /**
     * A horizontal gauge, filled to where a value stands between two bounds.
     *
     * @param fraction From 0 (empty) to 1 (full); anything outside is clamped
     * @param color A readout's colour, painting the whole gauge (ThemeContract.Gauge); null, the theme's own
     */
    @Composable
    fun Gauge(fraction: Float, color: app.treelune.core.themes.TagColor? = null) = CurrentTheme.current.Gauge(fraction.coerceIn(0f, 1f), color)

    /** A drawing laid out by whoever made it, drawn by the theme (ThemeContract.Drawing). */
    @Composable
    fun Drawing(drawing: app.treelune.core.drawing.Drawing, modifier: Modifier = Modifier) = CurrentTheme.current.Drawing(drawing, modifier)

    /** The style the theme writes a drawing's texts in, which whoever lays it out measures them in. */
    @Composable
    fun drawingTextStyle(): androidx.compose.ui.text.TextStyle = CurrentTheme.current.drawingTextStyle()

    /** The screen pixels one pixel of the theme's drawings takes (ThemeContract.drawingUnit). */
    @Composable
    fun drawingUnit(): Float = CurrentTheme.current.drawingUnit()

    /** A horizontal line parting two parts of a screen or a card, drawn by the theme. */
    @Composable
    fun Divider() = CurrentTheme.current.Divider()

    /** A line parting the rows of a tile's inside across its whole width, drawn by the theme (ThemeContract.TileRule). */
    @Composable
    fun TileRule(end: app.treelune.core.themes.TileRuleEnd = app.treelune.core.themes.TileRuleEnd.SIDE) = CurrentTheme.current.TileRule(end)

    /** A line parting the columns of a tile's inside over the height it is given, drawn by the theme (ThemeContract.TileColumnRule). */
    @Composable
    fun TileColumnRule(joinsAbove: Boolean = true, endsOnFrame: Boolean = true) = CurrentTheme.current.TileColumnRule(joinsAbove, endsOnFrame)

    /**
     * The theme's divider turned a quarter, parting two things side by side over the whole height
     * it is given: each theme's line (its pixels, its torn paper, its brush) without a second
     * drawing to keep, its margin across.
     */
    @Composable
    fun VerticalDivider() {
        androidx.compose.ui.layout.Layout(content = { Divider() }, modifier = Modifier.fillMaxHeight()) { measurables, constraints ->
            val length = constraints.maxHeight
            val line = measurables.single().measure(androidx.compose.ui.unit.Constraints(minWidth = length, maxWidth = length))
            layout(line.height, length) {
                // Turned around its centre, which lands on the middle of the room it takes
                line.placeWithLayer(x = (line.height - line.width) / 2, y = (length - line.height) / 2) { rotationZ = 90f }
            }
        }
    }

    /**
     * A round swatch of a tag color, as the current palette draws it, for choosing one.
     *
     * @param color The color's name
     * @param size The diameter of the swatch
     */
    @Composable
    fun TagSwatch(
        color: app.treelune.core.themes.TagColor,
        size: Dp = 24.dp
    ) = CurrentTheme.current.StatusIndicator(
        CurrentTheme.current.getTagColor(color, CurrentTheme.paletteMode),
        size
    )

    // =====================================
    // FEEDBACK SYSTEM
    // =====================================
    
    /**
     * What the app says after a gesture, in the theme's band at the bottom of the screen (Toasts);
     * [action] the label of a button in the band that runs [onAction] (undoing the gesture).
     */
    fun Toast(
        message: String,
        duration: Duration = Duration.SHORT,
        action: String? = null,
        onAction: (() -> Unit)? = null
    ) = Toasts.show(message, duration, action, onAction)
    
    @Composable
    fun Snackbar(
        type: FeedbackType,
        message: String,
        action: String? = null,
        onAction: (() -> Unit)? = null
    ) = CurrentTheme.current.Snackbar(type, message, action, onAction)

    /**
     * Confirmation dialog
     *
     * Displays a modal dialog asking for user confirmation.
     *
     * @param title Dialog title
     * @param message Dialog message
     * @param confirmText Text for confirm button (default: "Confirmer")
     * @param cancelText Text for cancel button (default: "Annuler")
     * @param onConfirm Callback when user confirms
     * @param onDismiss Callback when user cancels or dismisses
     * @param onCancel Callback for the cancel button alone, when it differs from a close without a choice
     */
    @Composable
    fun ConfirmDialog(
        title: String,
        message: String,
        confirmText: String? = null,
        cancelText: String? = null,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
        onCancel: () -> Unit = onDismiss
    ) {
        val sound = rememberUISound()
        LaunchedEffect(Unit) { sound(UISignal.OPEN) }
        CurrentTheme.current.ConfirmDialog(title, message, confirmText, cancelText,
            { sound(UISignal.CONFIRM); onConfirm() }, { sound(UISignal.CLOSE); onCancel() }, { sound(UISignal.CLOSE); onDismiss() })
    }

    // =====================================
    // SYSTEM
    // =====================================
    
    @Composable
    fun LoadingIndicator(size: Size = Size.M) = 
        CurrentTheme.current.LoadingIndicator(size)
    
    @Composable
    fun Icon(
        iconName: String,
        size: Dp = 24.dp,
        contentDescription: String? = null,
        tint: androidx.compose.ui.graphics.Color? = null,
        background: androidx.compose.ui.graphics.Color? = null
    ) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val image = androidx.compose.runtime.remember(iconName) { app.treelune.core.icons.Icons.image(context, iconName) }
        if (image != null) {
            CurrentTheme.current.Icon(
                icon = image,
                size = size,
                contentDescription = contentDescription ?: iconName,
                tint = tint,
                background = background
            )
        } else {
            // Fallback: display first 2 letters of name
            Text(
                text = iconName.take(2).uppercase(),
                type = TextType.CAPTION,
                fillMaxWidth = false
            )
        }
    }
    
    /**
     * The icon a zone or a tool is shown by, in its colour (null for a neutral one), as the theme
     * draws it (ThemeContract.ItemIcon, or SmallItemIcon when [small] says which small one it is);
     * a name without a drawing shows its first two letters, as [Icon] does.
     */
    @Composable
    fun ItemIcon(iconName: String, color: TagColor?, size: Dp = 24.dp, small: app.treelune.core.themes.SmallIcon? = null) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val image = androidx.compose.runtime.remember(iconName) { app.treelune.core.icons.Icons.image(context, iconName) }
        if (image != null) {
            if (small != null) CurrentTheme.current.SmallItemIcon(image, size, small, color)
            else CurrentTheme.current.ItemIcon(image, size, color)
        } else Text(text = iconName.take(2).uppercase(), type = TextType.CAPTION, fillMaxWidth = false)
    }

    @Composable
    fun Dialog(
        type: DialogType,
        onConfirm: () -> Unit,
        onCancel: () -> Unit = { },
        confirmEnabled: Boolean = true,
        content: @Composable () -> Unit
    ) {
        val sound = rememberUISound()
        LaunchedEffect(Unit) { sound(UISignal.OPEN) }
        val parent = app.treelune.core.ui.components.LocalDialogEdits.current
        val edits = app.treelune.core.ui.components.rememberDialogEdits()
        val entered = type in listOf(DialogType.CONFIGURE, DialogType.CREATE, DialogType.EDIT, DialogType.CONFIRM)
        // Closed other than by leaving it, what it gave is entered in the window it opened from
        val cancelled = remember { booleanArrayOf(false) }
        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose { if (!cancelled[0] && (entered || type == DialogType.SELECTION)) parent?.mark() }
        }
        val cancel = { cancelled[0] = true; sound(UISignal.CLOSE); onCancel() }
        androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.components.LocalDialogGuard provides edits.takeIf { entered }) {
            CurrentTheme.current.Dialog(type, { sound(UISignal.CONFIRM); onConfirm() }, cancel, confirmEnabled) {
                androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.components.LocalDialogEdits provides edits, content = content)
            }
        }
        if (edits.asking) {
            val s = app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current)
            ConfirmDialog(s.shared("dialog_leave_title"), s.shared("dialog_leave_text"), s.shared("dialog_leave_confirm"), s.shared("dialog_leave_stay"),
                onConfirm = { edits.asking = false; cancel() }, onDismiss = { edits.asking = false })
        }
    }
    
    @Composable
    fun DatePicker(
        selectedDate: String,
        today: java.time.LocalDate,
        onDateSelected: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        val sound = rememberUISound()
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        LaunchedEffect(Unit) { sound(UISignal.OPEN) }
        CurrentTheme.current.DatePicker(selectedDate, today, { sound(UISignal.CONFIRM); edits?.mark(); onDateSelected(it) }, { sound(UISignal.CLOSE); onDismiss() })
    }
    
    @Composable
    fun TimePicker(
        selectedTime: String,
        onTimeSelected: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        val sound = rememberUISound()
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        LaunchedEffect(Unit) { sound(UISignal.OPEN) }
        CurrentTheme.current.TimePicker(selectedTime, { sound(UISignal.CONFIRM); edits?.mark(); onTimeSelected(it) }, { sound(UISignal.CLOSE); onDismiss() })
    }
    
    // =====================================
    // UNIFIED FORMS
    // =====================================
    
    /** The label of a field, marked as the theme marks a field that must be answered. */
    @Composable
    fun FieldLabel(label: String, required: Boolean) = CurrentTheme.current.FieldLabel(label, required)

    /**
     * A text input on a plain string: the cursor and the keyboard's composition are kept here,
     * the caller holding only the text. A text changed from outside keeps the cursor where it
     * can stand in it.
     */
    @Composable
    fun FormField(
        label: String,
        value: String,
        onChange: (String) -> Unit,
        fieldType: FieldType = FieldType.TEXT,
        required: Boolean,
        state: ComponentState = ComponentState.NORMAL,
        readonly: Boolean = false,
        onClick: (() -> Unit)? = null,
        contentDescription: String? = null,
        fieldModifier: FieldModifier = FieldModifier(),
        labelAbove: Boolean = true
    ) {
        var selection by remember { mutableStateOf(TextRange(value.length)) }
        var composition by remember { mutableStateOf<TextRange?>(null) }
        val shown = TextFieldValue(
            text = value,
            selection = TextRange(selection.start.coerceAtMost(value.length), selection.end.coerceAtMost(value.length)),
            composition = composition?.takeIf { it.max <= value.length }
        )
        FormField(
            label = label,
            value = shown,
            onChange = { next ->
                selection = next.selection
                composition = next.composition
                if (next.text != value) onChange(next.text)
            },
            fieldType = fieldType,
            required = required,
            state = state,
            readonly = readonly,
            onClick = onClick,
            contentDescription = contentDescription,
            fieldModifier = fieldModifier,
            labelAbove = labelAbove
        )
    }

    /**
     * A text input whose caller holds the cursor too: to insert where it stands.
     *
     * A text longer than its field type takes (FieldInput.maxLength), typed or pasted, is kept:
     * the count shows under the field from [FieldInput.COUNT_FROM] of the limit, and past it the
     * field is in error, the save refused by the check of what is saved. The field always sits in
     * the same column, so the count appearing does not take the focus away.
     *
     * A long text (TEXT_LONG, TEXT_UNLIMITED) is helped as it is typed in the app's markup
     * (MarkupEditing): a list continued on a new line, a button for each list at the end of the
     * label's line when the label stands above, bold and italic in the bar of a selection.
     */
    @Composable
    fun FormField(
        label: String,
        value: TextFieldValue,
        onChange: (TextFieldValue) -> Unit,
        fieldType: FieldType = FieldType.TEXT,
        required: Boolean,
        state: ComponentState = ComponentState.NORMAL,
        readonly: Boolean = false,
        onClick: (() -> Unit)? = null,
        contentDescription: String? = null,
        fieldModifier: FieldModifier = FieldModifier(),
        labelAbove: Boolean = true
    ) {
        val max = FieldInput.maxLength(fieldType)
        val length = value.text.length
        val counted = !readonly && max < Int.MAX_VALUE && length >= max * FieldInput.COUNT_FROM
        val over = !readonly && length > max
        val formatted = !readonly && (fieldType == FieldType.TEXT_LONG || fieldType == FieldType.TEXT_UNLIMITED)
        // What the buttons and the bar act on when touched: the value as it is then
        val latest by androidx.compose.runtime.rememberUpdatedState(value)
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        val change = { next: TextFieldValue -> if (next.text != latest.text) edits?.mark(); onChange(next) }
        val marked = { v: TextFieldValue -> MarkedInput(v.text, v.selection.min, v.selection.max) }
        val written = { m: MarkedInput -> TextFieldValue(m.text, TextRange(m.start, m.end)) }
        val typed: (TextFieldValue) -> Unit = if (!formatted) change else { next ->
            val continued = if (next.text != latest.text) MarkupEditing.continueList(latest.text, marked(next)) else null
            change(continued?.let(written) ?: next)
        }
        val listButtons: (@Composable () -> Unit)? = if (!formatted || !labelAbove) null else { {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.XS)) {
                listOf(ButtonAction.BULLET_LIST to ListKind.BULLET, ButtonAction.NUMBERED_LIST to ListKind.NUMBERED).forEach { (action, kind) ->
                    ActionButton(action = action, display = ButtonDisplay.ICON, size = Size.S) {
                        change(written(MarkupEditing.toggleList(marked(latest), kind)))
                    }
                }
            }
        } }
        val s = app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current)
        val emphases = { if (!formatted || latest.selection.collapsed) emptyList() else listOf(
            EmphasisMark.BOLD to s.shared("text_selection_bold"),
            EmphasisMark.ITALIC to s.shared("text_selection_italic")
        ).map { (emphasis, word) ->
            app.treelune.core.themes.SelectionAction(word) { change(written(MarkupEditing.toggleEmphasis(marked(latest), emphasis))) }
        } }
        Column(verticalArrangement = Arrangement.spacedBy(Space.XS)) {
            // A selection in the field shows the theme's bar
            SelectionMenu(own = emphases) { CurrentTheme.current.FormField(
                label = label,
                value = value,
                onChange = typed,
                fieldType = fieldType,
                state = if (over) ComponentState.ERROR else state,
                readonly = readonly,
                onClick = onClick,
                contentDescription = contentDescription,
                required = required,
                fieldModifier = fieldModifier,
                labelAbove = labelAbove,
                labelActions = listButtons
            ) }
            if (counted) {
                Text(s.shared("field_length_count").format(length, max), if (over) TextType.ERROR else TextType.CAPTION, fillMaxWidth = true, textAlign = TextAlign.End)
            }
        }
    }
    
    @Composable
    fun FormSelection(
        label: String,
        options: List<String>,
        selected: String,
        onSelect: (String) -> Unit,
        required: Boolean
    ) {
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        CurrentTheme.current.FormSelection(
            label = label,
            options = options,
            sections = emptyList(),
            icons = emptyList(),
            selected = options.indexOf(selected).takeIf { it >= 0 },
            shown = selected,
            onSelect = { edits?.mark(); onSelect(options[it]) },
            required = required
        )
    }

    /**
     * A choice among [options] sorted into sections, [sections] the title of each option's (null
     * for none), [icons] empty or the icon each is shown by: chosen by position, so two options
     * written alike stay two.
     */
    @Composable
    fun SectionedSelection(
        label: String,
        options: List<String>,
        sections: List<String?>,
        selected: Int?,
        onSelect: (Int) -> Unit,
        required: Boolean,
        icons: List<app.treelune.core.themes.OptionIcon?> = emptyList()
    ) {
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        CurrentTheme.current.FormSelection(
            label = label,
            options = options,
            sections = sections,
            icons = icons,
            selected = selected,
            shown = selected?.let { options.getOrNull(it) } ?: "",
            onSelect = { edits?.mark(); onSelect(it) },
            required = required
        )
    }
    
    /** A form's actions, centred under it: side by side when they hold, else one under the other (ButtonRow). */
    @Composable
    fun FormActions(
        content: @Composable () -> Unit
    ) = app.treelune.core.ui.components.ButtonRow(align = Alignment.CenterHorizontally, content = content)
    
    @Composable
    fun Checkbox(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        label: String? = null
    ) {
        val sound = rememberUISound()
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        CurrentTheme.current.Checkbox(checked, { sound(UISignal.TOGGLE); edits?.mark(); onCheckedChange(it) }, label)
    }

    /** An on/off setting that takes effect as it is switched, its label at the start. */
    @Composable
    fun Switch(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        label: String
    ) {
        val sound = rememberUISound()
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        CurrentTheme.current.Switch(checked, { sound(UISignal.TOGGLE); edits?.mark(); onCheckedChange(it) }, label)
    }

    /** A row of tabs, one per label; [selected] is the index of the one shown. */
    @Composable
    fun Tabs(
        labels: List<String>,
        selected: Int,
        onSelect: (Int) -> Unit
    ) {
        val sound = rememberUISound()
        CurrentTheme.current.Tabs(labels, selected, { if (it != selected) sound(UISignal.TOGGLE); onSelect(it) })
    }
    
    /**
     * A yes/no answer, [value] null while there is none: touching the chosen answer again
     * empties it unless it is [required]. The answers read "Yes" and "No" unless named.
     */
    @Composable
    fun BooleanField(
        label: String,
        value: Boolean?,
        onValueChange: (Boolean?) -> Unit,
        required: Boolean,
        trueLabel: String? = null,
        falseLabel: String? = null
    ) {
        val s = app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current)
        val sound = rememberUISound()
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        CurrentTheme.current.BooleanField(label, value, { sound(UISignal.TOGGLE); edits?.mark(); onValueChange(it) }, trueLabel ?: s.shared("label_yes"), falseLabel ?: s.shared("label_no"),
            required, emptiable = !required, compact = false)
    }

    /**
     * A state that always is one or the other: never marked, never emptied. It reads "On" and
     * "Off" and is compact, to sit beside what it switches (a routine on or off); named, it
     * is a choice between two modes and takes the whole width.
     */
    @Composable
    fun BooleanField(
        label: String,
        value: Boolean,
        onValueChange: (Boolean) -> Unit,
        trueLabel: String? = null,
        falseLabel: String? = null
    ) {
        val s = app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current)
        val sound = rememberUISound()
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        CurrentTheme.current.BooleanField(label, value, { it?.let { v -> if (v != value) { sound(UISignal.TOGGLE); edits?.mark() }; onValueChange(v) } },
            trueLabel ?: s.shared("label_on"), falseLabel ?: s.shared("label_off"),
            required = false, emptiable = false, compact = trueLabel == null && falseLabel == null)
    }

    /**
     * A slider that stops every [step] from [min], decimals included (0 to 5 by 0.5), [value]
     * null while there is no answer (see ThemeContract.SliderField).
     */
    @Composable
    fun SliderField(
        label: String,
        value: Double?,
        onValueChange: (Double?) -> Unit,
        min: Double,
        max: Double,
        step: Double,
        required: Boolean,
        minLabel: String = "",
        maxLabel: String = ""
    ) {
        val sound = rememberUISound()
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        CurrentTheme.current.SliderField(label, value, { if (it != value) { sound(UISignal.STEP); edits?.mark() }; onValueChange(it) }, min, max, step, minLabel, maxLabel, required)
    }
    
    // =====================================
    // BUTTONS WITH AUTOMATIC ICONS
    // =====================================
    
    // Old predefined buttons removed - use UI.ActionButton instead
    
    // =====================================
    // SPECIALIZED COMPONENTS
    // =====================================
    
    /** The theme's mark that something waits for the user (ToolTypeContract.getWaiting). */
    @Composable
    fun WaitingMark() = CurrentTheme.current.WaitingMark()

    /** The theme's mark that a stopwatch runs on an entry (tools.running). */
    @Composable
    fun RunningMark() = CurrentTheme.current.RunningMark()

    /** A readout's icon, beside its text. */
    val ReadoutIcon = 20.dp

    /**
     * A tile's icon with its two marks, square, the same size in every tile of every mode, one
     * column included: half of what an ICON tile holds, a row of the grid as the theme gives it (LocalGridIconRow) less its
     * frame. Sized by the space it stands in, it would grow with each header. A piece of a zone's
     * tile (LocalZonePiece) takes two thirds of it, which tells the zone's own icon from its pieces'.
     */
    @Composable
    fun TileIcon(iconName: String?, iconColor: TagColor?, waiting: Boolean, running: Boolean, acting: ButtonAction? = null) {
        val piece = app.treelune.core.ui.components.LocalZonePiece.current
        Box(modifier = Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
            MarkedIcon(iconName, iconColor, waiting, running, tileIconSize(),
                if (piece) app.treelune.core.themes.SmallIcon.PIECE else null, acting)
        }
    }

    /** The size of a tile's icon where it is drawn ([TileIcon]): two thirds of it on a piece of a zone's tile. */
    @Composable
    fun tileIconSize(): Dp {
        val full = (app.treelune.core.ui.components.LocalGridIconRow.current - CurrentTheme.current.tileFrame(app.treelune.core.look.TileSize.Icon)) / 2
        return if (app.treelune.core.ui.components.LocalZonePiece.current) full * 2f / 3 else full
    }

    /**
     * [text] on one line at the largest of the theme's text sizes, [cap] the largest allowed,
     * that holds in the room it is given, width and height; when none does, on two lines centred,
     * at the largest that holds them without cutting a word; the smallest on one line, cut by « … »,
     * when neither does. The steps are the theme's own (a pixel theme's whole pixels among them),
     * measured here: a value on a tile (a variable's) is as large as its place lets it be, never
     * larger than [cap]. Its label, beside it, stays small.
     */
    @Composable
    fun FittedText(text: String, cap: TextType = TextType.TITLE) {
        val steps = listOf(TextType.TITLE, TextType.SUBTITLE, TextType.HEADING, TextType.BODY).let { all -> all.drop(all.indexOf(cap).coerceAtLeast(0)) }
        val words = text.split(' ').filter { it.isNotEmpty() }
        androidx.compose.ui.layout.SubcomposeLayout { constraints ->
            val free = androidx.compose.ui.unit.Constraints()
            fun fitsHeight(height: Int) = !constraints.hasBoundedHeight || height <= constraints.maxHeight
            // Each step measured at its natural width, the largest first by what it measures
            val measured = steps.map { type -> type to subcompose(type) { Text(text, type, maxLines = 1) }.first().measure(free) }
                .sortedByDescending { it.second.height }
            val chosen = measured.firstOrNull { (_, placeable) -> placeable.width <= constraints.maxWidth && fitsHeight(placeable.height) }?.first
            val shown = if (chosen != null) {
                subcompose("shown") { Text(text, chosen, maxLines = 1) }.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
            } else {
                // On two lines: each word holding on its own line, the whole on two lines at most. A word is
                // measured under its place, a value holding the same word several times (« : »)
                val twoLines = if (words.size < 2) null else measured.firstOrNull { (type, line) ->
                    words.withIndex().all { (place, word) -> subcompose(type to place) { Text(word, type, maxLines = 1) }.first().measure(free).width <= constraints.maxWidth } &&
                        subcompose(type to "two") { Text(text, type, maxLines = 3, textAlign = TextAlign.Center) }.first()
                            .measure(androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth)).height.let { it < line.height * 5 / 2 && fitsHeight(it) }
                }?.first
                if (twoLines != null) subcompose("shown") { Text(text, twoLines, maxLines = 2, textAlign = TextAlign.Center) }.first()
                    .measure(constraints.copy(minWidth = 0, minHeight = 0))
                else subcompose("shown") { Text(text, measured.last().first, maxLines = 1) }.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
            }
            layout(shown.width, shown.height) { shown.place(0, 0) }
        }
    }

    /**
     * The header of a tile, filling the space it is given: its icon ([TileIcon]) at the start,
     * its name in the width left, centered or flush with the icon as the theme places it
     * (tileNameAlign), and [subtitle] under it in the caption when given. Without an icon or a
     * mark to show, the name takes the whole width. [stacked], its icon over its name, the two
     * centred both ways in the space: a header with the room of several rows to itself.
     */
    @Composable
    fun TileHeader(iconName: String?, iconColor: TagColor?, name: String, waiting: Boolean, running: Boolean, textType: TextType, subtitle: String? = null, stacked: Boolean = false) {
        val iconShown = !iconName.isNullOrBlank() || waiting || running
        if (stacked) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                // The icon fills the height it is given: here only its own
                if (iconShown) Box(modifier = Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) { TileIcon(iconName, iconColor, waiting, running) }
                Column {
                    Text(name, textType, maxLines = 2, fillMaxWidth = true, textAlign = TextAlign.Center)
                    if (subtitle != null) Text(subtitle, TextType.CAPTION, maxLines = 1, fillMaxWidth = true, textAlign = TextAlign.Center)
                }
            }
            return
        }
        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (iconShown) TileIcon(iconName, iconColor, waiting, running)
            val align = CurrentTheme.current.tileNameAlign()
            Column(modifier = Modifier.weight(1f).padding(start = if (iconShown) Space.M else 0.dp)) {
                Text(name, textType, maxLines = 2, fillMaxWidth = true, textAlign = align)
                if (subtitle != null) Text(subtitle, TextType.CAPTION, maxLines = 1, fillMaxWidth = true, textAlign = align)
            }
        }
    }

    /**
     * A tool's or a zone's icon in its colour, with its two marks, each in its corner: something
     * waiting at the top, a stopwatch running at the bottom. The marks show without an icon too.
     * The theme may set the icon on a badge larger than [size] (ItemIcon), which the marks follow.
     * The marks are drawn on the icon (CurrentTheme.LocalOnTileIcon): the icon does not grow with
     * the size step, so neither do they, and they keep covering the same part of it. An icon that
     * acts ([acting], a piece of the form `acts`) bears its gesture's mark at the bottom left, in
     * its colour (ThemeContract.ActionMark): what the touch does, not only that it acts.
     */
    @Composable
    fun MarkedIcon(iconName: String?, iconColor: TagColor?, waiting: Boolean, running: Boolean, size: Dp = 24.dp, small: app.treelune.core.themes.SmallIcon? = null,
                   acting: ButtonAction? = null) {
        Box(modifier = Modifier.defaultMinSize(minWidth = size, minHeight = size)) {
            if (!iconName.isNullOrBlank()) ItemIcon(iconName, iconColor, size, small)
            androidx.compose.runtime.CompositionLocalProvider(CurrentTheme.LocalOnTileIcon provides true) {
                if (waiting) Box(modifier = Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp)) { WaitingMark() }
                if (running) Box(modifier = Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp)) { RunningMark() }
                if (acting != null) Box(modifier = Modifier.align(Alignment.BottomStart).offset(x = (-4).dp, y = 4.dp)) {
                    CurrentTheme.current.ActionMark(acting, size * ACTION_MARK_SCALE, iconColor)
                }
            }
        }
    }

    /** An action mark's size against its icon's. */
    private const val ACTION_MARK_SCALE = 0.45f

    /**
     * A zone's tile on the home screen (LookCard, in the theme's zone frame): its icon, or its
     * name when it has none (ICON), its icon and name (MINIMAL), its description beside them
     * (LINE) or below (CONDENSED). Something waiting or running in one of its tools or routines
     * (LocalWaiting, LocalRunning) is marked on its icon. The readouts raised to its tile
     * ([readouts], in the order of the tree) take its description's place where a line holds, each
     * its icon and its core, side by side; where none does (in icons, MINIMAL), a dot for each that
     * signals, in its corner — on its own icon in icons.
     *
     * The pieces its tile lists ([pieces], docs/design/icon-tiles.md) follow its icon in a strip of
     * icons, each on its cells, and are its body with text, each drawn as its own tile.
     */
    @Composable
    fun ZoneCard(
        zone: Zone,
        pieces: List<app.treelune.core.ui.components.ListedPiece> = emptyList(),
        onClick: () -> Unit,
        onLongClick: () -> Unit = { }
    ) {
        val look = app.treelune.core.look.Look(zone.name, zone.description, zone.icon_name, zone.icon_color, zone.texture,
            requireNotNull(app.treelune.core.look.TileSize.parse(zone.tile_size)) { "Zone ${zone.id}: no tile size '${zone.tile_size}'" })
        val size = look.tileSize
        Box {
            LookCard(
                look = look,
                subtitle = null,
                seed = zone.id,
                waiting = LocalWaiting.current.zone(zone.id),
                running = LocalRunning.current.zone(zone.id),
                onClick = onClick,
                onLongClick = onLongClick,
                // No summary: its header alone on its first row, its pieces under it
                summary = { },
                glance = { },
                body = { },
                zonePiecesInIcons = zone.tile_pieces_icons,
                zoneBody = { room, header -> app.treelune.core.ui.components.ZonePiecesBody(room, pieces, zone.id, zone.tile_pieces_icons,
                    app.treelune.core.look.ZoneTileBody.besideHeader(if (CurrentTheme.oneColumn) size.inOneColumn() else size, zone.tile_pieces_icons), header) },
                frame = LookFrame.ZONE,
                pieces = if (size.inIcons) app.treelune.core.ui.components.stripPieces(size, pieces, zone.id) else emptyList()
            )
        }
    }

    @Composable
    fun PageHeader(
        title: String,
        subtitle: String? = null,
        icon: String? = null,
        iconColor: TagColor? = null,
        leftButton: ButtonAction? = null,
        rightButton: ButtonAction? = null,
        onLeftClick: (() -> Unit)? = null,
        onRightClick: (() -> Unit)? = null,
        /** More buttons after the left one: the Guide's book on the home screen. */
        afterLeft: (@Composable () -> Unit)? = null,
        /** More buttons before the right one: a page's organising and adding (GridHeaderButtons). */
        beforeRight: (@Composable () -> Unit)? = null,
        /** The app's mark beside the title, the home screen's (ThemeContract.PageHeader). */
        appMark: Boolean = false,
        /** The left button marked (WaitingMark): something to look at behind it, the settings of the home screen. */
        leftMarked: Boolean = false,
        /** The title shown under the buttons; false leaves the buttons alone (the home screen's, Appearance.homeTitle). */
        titleShown: Boolean = true
    ) {
        // The phone's back key does what the header's back button does. Only the screen on
        // display is composed, so its header is the one that answers. The sound of going back
        // is the stack's (Navigator), whatever the gesture.
        if (leftButton == ButtonAction.BACK && onLeftClick != null) {
            BackHandler(onBack = onLeftClick)
        }
        // One bar over the title: the left button and those after it, the right button at the end
        // and those before it; under it on a line of its own, the places before this one in a
        // place of the stack, with the whole width. The title takes the whole width.
        val breadcrumb = app.treelune.core.navigation.LocalBreadcrumb.current
        if (leftButton != null || rightButton != null || afterLeft != null || beforeRight != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.XS),
                verticalAlignment = Alignment.CenterVertically
            ) {
                leftButton?.let {
                    Box {
                        ActionButton(action = it, display = ButtonDisplay.ICON, onClick = onLeftClick ?: {})
                        if (leftMarked) Box(modifier = Modifier.align(Alignment.TopEnd)) { WaitingMark() }
                    }
                }
                afterLeft?.invoke()
                Spacer(modifier = Modifier.weight(1f))
                beforeRight?.invoke()
                rightButton?.let { ActionButton(action = it, display = ButtonDisplay.ICON, onClick = onRightClick ?: {}) }
            }
        }
        breadcrumb?.let { Box(modifier = Modifier.fillMaxWidth()) { app.treelune.core.navigation.BreadcrumbLine(it) } }
        // A page's title and description are read: selectable, nothing else answering their touch
        if (titleShown) Selectable { CurrentTheme.current.PageHeader(title, subtitle, icon, iconColor, appMark) }
    }
    
    /**
     * A tool's tile, its look read from its config (ToolConfigSettings.look): the header the core
     * draws, its type's name under its name, the summary, the preview and the body its tool type
     * draws (ToolTile), laid out by LookCard.
     *
     * @param onOpenEntry Opens the tool on one of its entries, touched on the tile
     */
    @Composable
    fun ToolCard(
        tool: ToolInstance,
        context: android.content.Context,
        onClick: () -> Unit,
        onLongClick: () -> Unit = { },
        onOpenEntry: (app.treelune.core.tools.OpenAt) -> Unit = { }
    ) {
        val toolType = requireNotNull(ToolTypeManager.getToolType(tool.tooltype)) { "No tool type '${tool.tooltype}' for tool ${tool.id}" }
        val tile = toolType.rememberTile(tool, onOpenEntry)
        val config = remember(tool.config_json) { JSONObject(tool.config_json) }
        val look = app.treelune.core.look.Looks.read(app.treelune.core.tools.ToolConfigSettings.look(toolType), config)
        // How its body lays its elements, which TileGrid reads
        val items = remember(tool.config_json) { app.treelune.core.tools.ToolConfigSettings.itemLayout(toolType, config) }
        // Something waiting among its entries, or a stopwatch running on one, is marked on its icon
        LookCard(
            look = look,
            subtitle = ToolTypeManager.getToolTypeName(tool.tooltype, context),
            seed = tool.id,
            waiting = LocalWaiting.current.tool(tool.id),
            running = LocalRunning.current.tool(tool.id),
            onClick = onClick,
            onLongClick = onLongClick,
            summary = when (toolType.tileSummary) {
                app.treelune.core.tools.TileSummary.ALWAYS -> ({ tile.Summary() })
                app.treelune.core.tools.TileSummary.BESIDE -> (app.treelune.core.ui.components.LocalInnerTile.current ?: look.tileSize)
                    .let { if (CurrentTheme.oneColumn) it.inOneColumn() else it }.takeIf { it.summaryBeside }?.let { { tile.Summary() } }
                app.treelune.core.tools.TileSummary.NONE -> null
            },
            glance = { tile.Glance() },
            body = { room ->
                androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.components.LocalItemLayout provides items) { tile.Body(room) }
            },
            // In icons, what its summary says without words: its state, or its gesture, the one
            // its piece names or, its own tile in a section, the first its type offers
            second = when (toolType.tileSecond) {
                app.treelune.core.tools.IconSecond.STATE, app.treelune.core.tools.IconSecond.WAITING -> ({ tile.Second() })
                else -> null
            },
            secondWaits = toolType.tileSecond == app.treelune.core.tools.IconSecond.WAITING,
            gesture = if (toolType.tileSecond != app.treelune.core.tools.IconSecond.GESTURE) null else {
                val named = app.treelune.core.ui.components.LocalPieceGesture.current
                val name = named ?: remember(tool.config_json) { toolType.gestures(config, context).firstOrNull()?.name }
                name?.let { ({ tile.Gesture(it) }) }
            }
        )
    }

    /** The theme's frame a tile is drawn in: a zone's on the home screen, or a tile of a zone's section. */
    enum class LookFrame { ZONE, SECTION }

    /**
     * A tile drawn from its look (Looks), a zone's, a tool's, a variable's or a routine's, laid
     * out by its size (TileSize, docs/design/tile-sizes.md), each part on whole cells of the grid:
     * its icon alone, or its name small in its place without one (the icon); its header, icon and
     * name with [subtitle] under it (2×1); without a body, [glance] beside the header (4×1) or under
     * it (2×2), centered in a section's tile, flush with the header in a zone's; with one, [summary]
     * beside the header (4 wide) or under it (2 wide), and [body] in the rows left. In one column
     * the tile is laid as its size there says (TileSize.inOneColumn). [frame] picks the theme's frame.
     *
     * In icons longer than one cell (docs/design/icon-tiles.md), its icon in the first cell, then
     * [second] — what its summary says without words — and [pieces], a zone's, each on its cells
     * (IconStrip); without either, its icon alone, centred in the whole tile. When [secondWaits],
     * its second cell counts what waits, and its icon loses its mark: the same thing is not read
     * twice.
     *
     * Inside another tile (LocalInnerTile, a zone's pieces), it takes the size given there and no
     * frame of its own: a touch and a long touch still answer, on the whole of it.
     *
     * [gesture] gives what its gesture does (docs/BRICKS.md, « Gesture »), asked only where it
     * shows: on its second cell in icons, drawn in its colour (UI.GestureButton) when [second] is
     * not given; and on its icon alone, a piece of the form `acts` (LocalPieceActs), which bears its
     * mark and plays it when touched, the long touch still opening its config.
     */
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    fun LookCard(
        look: app.treelune.core.look.Look,
        subtitle: String?,
        seed: String,
        waiting: Boolean,
        running: Boolean,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
        summary: (@Composable () -> Unit)?,
        glance: @Composable () -> Unit,
        body: @Composable (app.treelune.core.look.TileSize.Room) -> Unit,
        frame: LookFrame = LookFrame.SECTION,
        second: (@Composable () -> Unit)? = null,
        secondWaits: Boolean = false,
        pieces: List<app.treelune.core.ui.components.IconPiece> = emptyList(),
        /** A zone's tile: its pieces drawn in icons, 4 wide from beside its header (ZoneTileBody). */
        zonePiecesInIcons: Boolean = false,
        /** A zone's tile: its inside, its header (its icon over its name when stacked) and its pieces, in the room under its frame (ZonePiecesBody). */
        zoneBody: (@Composable (app.treelune.core.look.TileSize.Room, @Composable (stacked: Boolean) -> Unit) -> Unit)? = null,
        gesture: (@Composable () -> app.treelune.core.gestures.GesturePlay?)? = null
    ) {
        // Inside another tile (a zone's pieces), at the size it is given and without a frame
        val inner = app.treelune.core.ui.components.LocalInnerTile.current
        // A piece of a zone's tile in one cell, its second cell under its icon (a readout's, a variable's value)
        val stacked = inner != null && app.treelune.core.ui.components.LocalStackedPiece.current
        val size = inner ?: look.tileSize
        val color = IconColor.of(look.iconColor)
        // Its gesture, asked only where it shows, so that a window it opens is composed once: its
        // icon that acts, or its second cell in icons
        val acts = inner != null && inner.isIcon && app.treelune.core.ui.components.LocalPieceActs.current
        val shownSize = if (CurrentTheme.oneColumn) size.inOneColumn() else size
        val play = if (gesture != null && (acts || shownSize.inIcons && !shownSize.isIcon)) gesture() else null
        // Its cell kept while the gesture loads, the tile not changing shape when it comes
        val gestureCell: (@Composable () -> Unit)? = second ?: gesture?.let { { play?.let { UI.GestureButton(it, color) } } }
        val touch = if (acts) ({ play?.takeIf { it.enabled }?.onTouch?.invoke(); Unit }) else onClick
        val texture = ItemTexture.of(look.texture, look.iconName, color)
        // A section tile's preview stands centered
        val glanceAlign = Alignment.Center
        @Composable
        fun Header(stacked: Boolean = false) = TileHeader(look.iconName, color, look.name, waiting, running, TextType.HEADING, subtitle = subtitle, stacked = stacked)
        @Composable
        fun Frame(content: @Composable () -> Unit) = if (inner != null) {
            Box(modifier = Modifier.fillMaxSize().combinedClickable(onClick = touch, onLongClick = onLongClick)) {
                // Its own children are drawn at their own sizes again
                androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.components.LocalInnerTile provides null) { content() }
            }
        } else when (frame) {
            LookFrame.ZONE -> CurrentTheme.current.ZoneCardContainer(texture = texture, color = color, seed = seed, onClick = onClick, onLongClick = onLongClick, content = content)
            LookFrame.SECTION -> CurrentTheme.current.ToolCardContainer(tileSize = size, texture = texture, color = color, seed = seed,
                onClick = onClick, onLongClick = onLongClick, content = content)
        }
        Frame {
            // In one column every tile is laid as a tile 2 wide across the whole width (Grid.oneColumnSize)
            val laid = if (CurrentTheme.oneColumn) size.inOneColumn() else size
            // A zone's tile has no summary: its pieces start under its header (TileSize.bodyWithoutSummary);
            // nor has a tool whose type says so, its body starting there too
            val zone = frame == LookFrame.ZONE && inner == null
            val room = when {
                zone -> app.treelune.core.look.ZoneTileBody.room(laid, zonePiecesInIcons)
                summary == null -> laid.bodyWithoutSummary
                else -> laid.body
            }
            /** [first] and [other] on half the width each. */
            @Composable
            fun SideBySide(modifier: Modifier, first: @Composable () -> Unit, other: @Composable () -> Unit) =
                // The smallest space between the two halves, so that their texts never touch
                Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(Space.XS), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) { first() }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = glanceAlign) { other() }
                }

            /** [first] over [other], on half the height each. */
            @Composable
            fun Stacked(modifier: Modifier, first: @Composable () -> Unit, other: @Composable () -> Unit) = Column(modifier = modifier) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) { first() }
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = glanceAlign) { other() }
            }

            /** Its icon, centered where it stands, marked as [marked] says, and with its gesture's mark when it acts. */
            @Composable
            fun OwnIcon(marked: Boolean) = Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (look.iconName.isNullOrBlank()) {
                    // Without an icon, the name stands in its place, small enough for a word to
                    // hold in the cell, centered between the marks in their corners
                    Box(modifier = Modifier.padding(horizontal = Space.XS)) {
                        Text(look.name, TextType.CAPTION, maxLines = 2, fillMaxWidth = true, textAlign = TextAlign.Center)
                    }
                    if (marked) Box(modifier = Modifier.align(Alignment.TopEnd)) { WaitingMark() }
                    if (running) Box(modifier = Modifier.align(Alignment.BottomEnd)) { RunningMark() }
                } else {
                    TileIcon(look.iconName, color, marked, running, play?.action?.takeIf { acts })
                }
            }

            when {
                // The icon alone, centered in its cell; stacked, its second cell under it, given the larger share
                laid.isIcon -> if (stacked && second != null) Column(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(2f).fillMaxWidth(), contentAlignment = Alignment.Center) { OwnIcon(waiting) }
                        Box(modifier = Modifier.weight(3f).fillMaxWidth(), contentAlignment = Alignment.Center) { second() }
                    } else OwnIcon(waiting)
                // In icons: its icon, its second cell and a zone's pieces on its cells; its icon alone without them
                laid.inIcons -> if (gestureCell == null && pieces.isEmpty()) OwnIcon(waiting)
                    else {
                        val vertical = laid.vertical
                        val own = if (gestureCell == null) app.treelune.core.ui.components.IconPiece(seed, 1) { OwnIcon(waiting) }
                            else app.treelune.core.ui.components.IconPiece(seed, 2) {
                                app.treelune.core.ui.components.IconPair(vertical, { OwnIcon(waiting && !secondWaits) }, gestureCell)
                            }
                        app.treelune.core.ui.components.IconStrip(laid, listOf(own) + pieces)
                    }
                // A zone's tile with pieces' room: its header and its pieces laid together, on bands of equal size
                zone && room != null && zoneBody != null -> zoneBody(room) { stacked -> Header(stacked) }
                // Without a body: the header alone 2 wide on one row, the glance beside it 4 wide, under it 2 high
                room == null -> when {
                    zone || laid.height == 1 && !laid.summaryBeside -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { Header() }
                    laid.summaryBeside -> SideBySide(Modifier.fillMaxSize(), { Header() }, glance)
                    else -> Stacked(Modifier.fillMaxSize(), { Header() }, glance)
                }
                else -> {
                    // The header and the summary on a row less the tile's frame, side by side 4
                    // wide, one under the other on two rows 2 wide; the body under them. A fixed
                    // height is a fixed box, filled whatever its body shows; a tile that follows its
                    // content is as tall as its body, which GridLayout measures
                    val row = app.treelune.core.ui.components.LocalGridRow.current
                    val top = (if (summary == null || laid.summaryBeside) row else row * 2) - CurrentTheme.current.tileFrame(size)
                    @Composable
                    fun Top() = when {
                        summary == null -> Box(modifier = Modifier.fillMaxWidth().height(top), contentAlignment = Alignment.CenterStart) { Header() }
                        laid.summaryBeside -> SideBySide(Modifier.fillMaxWidth().height(top), { Header() }, summary)
                        else -> Stacked(Modifier.fillMaxWidth().height(top), { Header() }, summary)
                    }
                    if (room.rows == null) Column(modifier = Modifier.fillMaxWidth()) {
                        Top()
                        body(room)
                    } else Column(modifier = Modifier.fillMaxSize()) {
                        Top()
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) { body(room) }
                    }
                }
            }
        }
    }

    // =====================================
    // REUSABLE COMPONENTS
    // =====================================
    
    
    /** A column whose items are reordered by dragging their handle; see [app.treelune.core.ui.components.ReorderableColumn]. */
    @Composable
    fun <T> ReorderableColumn(
        items: List<T>,
        onMove: (from: Int, to: Int) -> Unit,
        modifier: Modifier = Modifier,
        spacing: Dp = 0.dp,
        key: (T) -> Any = { it as Any },
        itemContent: @Composable app.treelune.core.ui.components.ReorderItemScope.(index: Int, item: T) -> Unit
    ) = app.treelune.core.ui.components.ReorderableColumn(items, onMove, modifier, spacing, key, itemContent)

    @Composable
    fun ToolConfigActions(
        isEditing: Boolean,
        onSave: () -> Unit,
        onCancel: () -> Unit,
        onDelete: (() -> Unit)? = null,
        onReset: (() -> Unit)? = null,
        saveEnabled: Boolean = true,
        deleteMessage: String? = null
    ) = app.treelune.core.ui.components.ToolConfigActions(
        isEditing, onSave, onCancel, onDelete, onReset, saveEnabled, deleteMessage
    )
    
    @Composable
    fun Pagination(
        currentPage: Int,
        totalPages: Int,
        onPageChange: (Int) -> Unit,
        showPageInfo: Boolean = true
    ) = app.treelune.core.ui.components.Pagination(
        currentPage, totalPages, onPageChange, showPageInfo
    )

    @Composable
    fun AIThinkingIndicator() = CurrentTheme.current.AIThinkingIndicator()

    // =====================================
    // AI MESSAGING COMPONENTS
    // =====================================

    @Composable
    fun MessageBubble(
        sender: app.treelune.core.ai.data.MessageSender,
        content: @Composable () -> Unit
    ) = CurrentTheme.current.MessageBubble(sender, content)

    @Composable
    fun InteractionCard(
        title: String,
        content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
        actions: (@Composable () -> Unit)?
    ) = CurrentTheme.current.InteractionCard(title, content, actions)
}
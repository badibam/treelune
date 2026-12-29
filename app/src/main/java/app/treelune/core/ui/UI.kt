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
import androidx.compose.ui.draw.alpha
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
            Working { touch -> CurrentTheme.current.Button(type, size, state, { touch { sound(UISignal.CONFIRM); onClick() } }) { Waitable { content() } } }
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
            Working { touch ->
                CurrentTheme.current.ActionButton(action, display, size, type, enabled, requireConfirmation, confirmMessage, active, icon,
                    { touch { action.signal()?.let(sound); onClick() } })
            }
        }
    }

    /**
     * A gesture's button on a tile's cell (docs/BRICKS.md, « Gesture »), in the tool's [color] as
     * the theme draws it (ThemeContract.GestureButton), « cancel » in the alert's: at the size of
     * the tile's icon ([tileIconSize]); the whole cell answering the touch, a finger's target
     * whatever the drawing's size.
     */
    @Composable
    fun GestureButton(play: app.treelune.core.gestures.GesturePlay, color: TagColor?) {
        val sound = rememberUISound()
        val label = play.action.label()
        RefusedWhenDisabled(play.enabled) {
            Working { touch ->
                Box(
                    modifier = Modifier.fillMaxSize()
                        .clickable(enabled = play.enabled) { touch { play.action.signal()?.let(sound); play.onTouch() } }
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center
                ) { app.treelune.core.background.ui.OnIcon { Waitable { CurrentTheme.current.GestureButton(play.action, inkOf(play.action, color), play.enabled, tileIconSize()) } } }
            }
        }
    }

    /** The colour a tile's button of [action] is drawn in: the tile's own [color], « cancel » in the alert's. */
    private fun inkOf(action: ButtonAction, color: TagColor?): TagColor? = if (action == ButtonAction.CANCEL) TagColor.RED else color

    /** A button on a line of a tile's body, drawn as the tile's own ([GestureButton]) in its ink (LocalTileInk), on a finger's target. */
    @Composable
    fun TileButton(action: ButtonAction, enabled: Boolean, onClick: () -> Unit) {
        val sound = rememberUISound()
        val label = action.label()
        val color = app.treelune.core.ui.components.LocalTileInk.current?.color
        RefusedWhenDisabled(enabled) {
            Working { touch ->
                Box(
                    modifier = Modifier.size(LINE_BUTTON_TARGET)
                        .clickable(enabled = enabled) { touch { action.signal()?.let(sound); onClick() } }
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center
                ) { Waitable { CurrentTheme.current.GestureButton(action, inkOf(action, color), enabled, LINE_BUTTON_SIZE) } }
            }
        }
    }

    /**
     * A button with its work (ButtonWork): [button] answers its touches through the one it is given,
     * which does nothing while the touch before is still at work, and shows that it waits (Waitable).
     */
    @Composable
    private fun Working(button: @Composable (touch: (() -> Unit) -> Unit) -> Unit) {
        val work = remember { ButtonWork() }
        androidx.compose.runtime.CompositionLocalProvider(LocalButtonWaits provides rememberWaitShown(work.going)) { button { act -> work.touch(act) } }
    }

    /** The side of a line's button in a tile, and of what is drawn of it. */
    private val LINE_BUTTON_TARGET = 40.dp
    private val LINE_BUTTON_SIZE = 24.dp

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
    fun TileRule(start: app.treelune.core.themes.TileRuleEnd = app.treelune.core.themes.TileRuleEnd.SIDE, end: app.treelune.core.themes.TileRuleEnd = app.treelune.core.themes.TileRuleEnd.SIDE) =
        CurrentTheme.current.TileRule(start, end)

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
        Working { touch -> CurrentTheme.current.ConfirmDialog(title, message, confirmText, cancelText,
            { touch { sound(UISignal.CONFIRM); onConfirm() } }, { sound(UISignal.CLOSE); onCancel() }, { sound(UISignal.CLOSE); onDismiss() }) }
    }

    // =====================================
    // SYSTEM
    // =====================================
    
    /**
     * The theme's waiting mark, where a content is being read: it keeps its place from the start
     * and is seen only once the reading lasts ([WAIT_AFTER_MS]), a short one showing its content at once.
     */
    @Composable
    fun LoadingIndicator(size: Size = Size.M) =
        Box(modifier = Modifier.alpha(if (rememberWaitShown(true)) 1f else 0f)) { CurrentTheme.current.LoadingIndicator(size) }
    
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
            androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.icons.IconPicture.LocalItemColor provides color) {
                if (small != null) CurrentTheme.current.SmallItemIcon(image, size, small, color)
                else CurrentTheme.current.ItemIcon(image, size, color)
            }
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
            Working { touch ->
                CurrentTheme.current.Dialog(type, { touch { sound(UISignal.CONFIRM); onConfirm() } }, cancel, confirmEnabled) {
                    androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.components.LocalDialogEdits provides edits, LocalButtonWaits provides false, content = content)
                }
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
            EmphasisMark.ITALIC to s.shared("text_selection_italic"),
            EmphasisMark.HIDDEN to s.shared("text_selection_hidden")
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
        maxLabel: String = "",
        showValue: Boolean = true
    ) {
        val sound = rememberUISound()
        val edits = app.treelune.core.ui.components.LocalDialogEdits.current
        CurrentTheme.current.SliderField(label, value, { if (it != value) { sound(UISignal.STEP); edits?.mark() }; onValueChange(it) }, min, max, step, minLabel, maxLabel, required, showValue)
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
        val full = (app.treelune.core.ui.components.LocalGridIconRow.current - CurrentTheme.current.tileFrame(app.treelune.core.look.TileForm.ICONS)) / 2
        return if (app.treelune.core.ui.components.LocalZonePiece.current) full * 2f / 3 else full
    }

    /**
     * [text] on one line at the largest of the theme's text sizes, [cap] the largest allowed,
     * that holds in the room it is given, width and height; when none does, on two lines centred,
     * at the largest that holds them without cutting a word; the smallest on as many lines as the
     * room holds, centred, the last cut by « … », when neither does (a value that explains why it
     * has none: its reason is read whole where there is room). The steps are the theme's own (a pixel theme's whole pixels among them),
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
                else subcompose("shown") { Text(text, measured.last().first, maxLines = Int.MAX_VALUE, textAlign = TextAlign.Center) }.first()
                    .measure(constraints.copy(minWidth = 0, minHeight = 0))
            }
            layout(shown.width, shown.height) { shown.place(0, 0) }
        }
    }

    /**
     * A tile's icon with a text, the one way every tile draws them together (its name, a
     * variable's value, a readout's core, a zone's title): side by side, the icon at its own
     * size ([TileIcon], the same on every tile of a screen, two thirds on a piece) at the start, so
     * that the icons of tiles one under the other line up, and [text] in the width left; [stacked],
     * the icon over the text, the two centred together both ways. Without an icon or a mark to
     * show, the text alone. Laid straight on a background (LocalDecor), the two keep their own size
     * at their place, on one plate (OnGround).
     */
    @Composable
    fun IconWithText(iconName: String?, iconColor: TagColor?, waiting: Boolean, running: Boolean, stacked: Boolean, text: @Composable () -> Unit) {
        val iconShown = !iconName.isNullOrBlank() || waiting || running
        if (app.treelune.core.background.ui.LocalDecor.current != null) {
            @Composable
            fun Both(text: @Composable () -> Unit) {
                if (iconShown) Box(modifier = Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) { TileIcon(iconName, iconColor, waiting, running) }
                text()
            }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = if (stacked) Alignment.Center else Alignment.CenterStart) {
                app.treelune.core.background.ui.OnGround {
                    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(Space.S), horizontalAlignment = Alignment.CenterHorizontally) { Both { text() } }
                    else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.M)) { Both { Box(modifier = Modifier.weight(1f, fill = false)) { text() } } }
                }
            }
            return
        }
        if (stacked) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                // The icon fills the height it is given: here only its own
                if (iconShown) Box(modifier = Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) { TileIcon(iconName, iconColor, waiting, running) }
                Box(contentAlignment = Alignment.Center) { text() }
            }
            return
        }
        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (iconShown) TileIcon(iconName, iconColor, waiting, running)
            Box(modifier = Modifier.weight(1f).padding(start = if (iconShown) Space.M else 0.dp)) { text() }
        }
    }

    /** A tile's name written small, under its icon or in its place: in the theme's bold, so that it does not read as the value or the kind of thing another tile writes there. */
    @Composable
    private fun smallName(name: String): androidx.compose.ui.text.AnnotatedString =
        androidx.compose.ui.text.AnnotatedString(name, emphasis(Emphasis.BOLD))

    /**
     * A name on one line, a tile's heading where it holds in the width, else the largest of the
     * smaller texts that holds; the smallest, cut by « … », when none does.
     */
    @Composable
    private fun NameOnOneLine(name: String, fillMaxWidth: Boolean, textAlign: TextAlign) {
        androidx.compose.ui.layout.SubcomposeLayout { constraints ->
            val steps = listOf(TextType.HEADING, TextType.BODY, TextType.CAPTION)
            val chosen = steps.firstOrNull { type ->
                subcompose(type) { Text(name, type, maxLines = 1) }.first().measure(androidx.compose.ui.unit.Constraints()).width <= constraints.maxWidth
            } ?: steps.last()
            val shown = subcompose("shown") { Text(name, chosen, maxLines = 1, fillMaxWidth = fillMaxWidth, textAlign = textAlign) }.first().measure(constraints)
            layout(shown.width, shown.height) { shown.place(0, 0) }
        }
    }

    /**
     * The header of a tile, filling the space it is given ([IconWithText]): its icon, its name,
     * centered or flush with the icon as the theme places it (tileNameAlign), and [subtitle] under
     * it in the caption when given; [stacked], the icon over the name, centred.
     */
    @Composable
    fun TileHeader(iconName: String?, iconColor: TagColor?, name: String, waiting: Boolean, running: Boolean, textType: TextType, subtitle: String? = null, stacked: Boolean = false) {
        val align = if (stacked) TextAlign.Center else CurrentTheme.current.tileNameAlign()
        // On a plate of its own, as wide as its text
        val wide = app.treelune.core.background.ui.LocalDecor.current == null
        IconWithText(iconName, iconColor, waiting, running, stacked) {
            Column(horizontalAlignment = if (stacked) Alignment.CenterHorizontally else Alignment.Start) {
                Text(name, textType, maxLines = 2, fillMaxWidth = wide, textAlign = align)
                if (subtitle != null) Text(subtitle, TextType.CAPTION, maxLines = 1, fillMaxWidth = wide, textAlign = align)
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
            if (!iconName.isNullOrBlank()) app.treelune.core.background.ui.OnIcon { ItemIcon(iconName, iconColor, size, small) }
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
     * A zone's tile on the home screen (LookCard, in the theme's zone frame): its title — its icon
     * and its name together — and its pieces, one per thing ([things], by id), each
     * drawn by its thing's tile with the parts its choices lay in the piece's block
     * (LocalInnerParts), a piece whose thing is no longer in the zone left out. Something waiting or running in one of its things (LocalWaiting,
     * LocalRunning) is marked on its icon. A long touch anywhere opens the zone's config, a
     * piece's included.
     */
    @Composable
    fun ZoneCard(
        zone: Zone,
        things: Map<String, app.treelune.core.ui.components.SectionTile> = emptyMap(),
        onClick: () -> Unit,
        onLongClick: () -> Unit = { }
    ) {
        val look = app.treelune.core.look.Looks.read(app.treelune.core.schemas.ZoneSettings.LOOK, org.json.JSONObject()
            .put("name", zone.name).put(app.treelune.core.look.Looks.TILE_SIZE, zone.tile_size).put(app.treelune.core.look.TileParts.KEY, zone.tile_parts)
            .apply { zone.icon_name?.let { put(app.treelune.core.look.Looks.ICON, it) } }
            .apply { zone.icon_color?.let { put(IconColor.KEY, it) } }
            .apply { zone.texture?.let { put(app.treelune.core.themes.Texture.KEY, it) } })
        LookCard(
            look = look,
            subtitle = null,
            seed = zone.id,
            ground = app.treelune.core.background.BackgroundOwner.of("zone", zone.id),
            waiting = LocalWaiting.current.zone(zone.id),
            running = LocalRunning.current.zone(zone.id),
            onClick = onClick,
            onLongClick = onLongClick,
            summary = null,
            glance = { },
            body = { },
            frame = LookFrame.ZONE,
            piece = { part ->
                things[part.thing]?.let { tile ->
                    val show = part.show ?: app.treelune.core.look.TileShow.PIECE
                    val laid = remember(show, part.width, part.height, tile.id) {
                        app.treelune.core.look.TileLay.lay(show, part.width, part.height, tile.offer, piece = true).parts
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        app.treelune.core.ui.components.LocalInnerParts provides app.treelune.core.ui.components.InnerParts(part.width, part.height, laid),
                        app.treelune.core.ui.components.LocalZonePiece provides true,
                        app.treelune.core.ui.components.LocalPieceLongClick provides onLongClick
                    ) { app.treelune.core.ui.components.PieceContent(tile, zone.id) }
                }
            }
        )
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
        breadcrumb?.let { Box(modifier = Modifier.fillMaxWidth()) { app.treelune.core.background.ui.OnGround { app.treelune.core.navigation.BreadcrumbLine(it) } } }
        // A page's title and description are read: selectable, nothing else answering their touch
        if (titleShown) app.treelune.core.background.ui.OnGround { Selectable { CurrentTheme.current.PageHeader(title, subtitle, icon, iconColor, appMark) } }
    }
    
    /**
     * A tool's tile, its look read from its config (ToolConfigSettings.look): its parts as the
     * core draws them (LookCard), its type's name under its name, its summary, its glance, its
     * body, its gestures and its short value drawn by its tool type (ToolTile).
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
            ground = app.treelune.core.background.BackgroundOwner.of("tool", tool.id),
            waiting = LocalWaiting.current.tool(tool.id),
            running = LocalRunning.current.tool(tool.id),
            onClick = onClick,
            onLongClick = onLongClick,
            summary = if (toolType.tileSummary == app.treelune.core.tools.TileSummary.NONE) null else ({ tile.Summary() }),
            glance = { tile.Glance() },
            body = { room ->
                androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.components.LocalItemLayout provides items) { tile.Body(room) }
            },
            valueWaits = toolType.tileValueWaits,
            value = if (!toolType.tileValue) null else ({ _ -> tile.Value()?.let { Text(it, TextType.CAPTION, maxLines = 1, fillMaxWidth = true, textAlign = TextAlign.Center) } }),
            gesture = if (toolType.tileButton == null) null else ({ name -> tile.Gesture(name) })
        )
    }

    /** The theme's frame a tile is drawn in: a zone's on the home screen, or a tile of a zone's section. */
    enum class LookFrame { ZONE, SECTION }

    /**
     * A tile drawn from its look (Looks), a zone's, a tool's, a variable's, a routine's, a Task's
     * or a readout's: its parts on the cells of its frame — a thing's laid from its choices
     * (TileShow), a zone's laid by hand (TileParts) —, each drawn here from what its owner gives,
     * those outside its frame not shown. [frame] picks the theme's frame.
     *
     * - The icon, centred, its marks on it ([waiting], [running]; the first not where its value
     *   shows, when that counts what waits, [valueWaits]), or its name small in its place without
     *   one; under it its name or its [value].
     * - A button, its gesture's, drawn in its colour (UI.GestureButton), as every button of its
     *   body (LocalTileInk).
     * - The header, its icon and its name with [subtitle] under it, or its [value] in its place, or
     *   its icon and its value; side by side, or stacked. The same without the icon.
     * - The summary: [summary] where the tile shows a body, [glance] where it does not, what its
     *   body shows where its owner has no summary now (a variable of several values).
     * - The body, in the room of its cells, as tall as its content where it grows.
     * - A zone's title, its icon and its name as a header lays them, or one alone, centred; and its pieces, drawn by [piece].
     *
     * Drawn as a piece of a zone's tile (LocalInnerParts), its parts are those its piece's choices
     * lay in the piece's block, without a frame: a touch still answers on the whole of it, a long
     * touch the zone's (LocalPieceLongClick).
     *
     * [gesture] gives what a gesture does (docs/BRICKS.md, « Gesture »), by the name the button
     * holds; asked only where it shows, so that a window it opens is composed once.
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
        valueWaits: Boolean = false,
        value: (@Composable (key: String?) -> Unit)? = null,
        gesture: (@Composable (name: String) -> app.treelune.core.gestures.GesturePlay?)? = null,
        piece: (@Composable (app.treelune.core.look.TileParts.Part) -> Unit)? = null,
        ground: String? = null
    ) {
        val inner = app.treelune.core.ui.components.LocalInnerParts.current
        val longClick = if (inner != null) app.treelune.core.ui.components.LocalPieceLongClick.current ?: onLongClick else onLongClick
        val color = IconColor.of(look.iconColor)
        val texture = ItemTexture.of(look.texture, look.iconName, color)
        val shown = inner?.parts ?: look.shownParts
        // Its summary is the full one beside a body, its glance where it shows none
        val withBody = shown.any { it.kind == app.treelune.core.look.TileParts.Kind.BODY }
        // What waits, marked on its icon but where its value counts it
        val marked = waiting && !(valueWaits && shown.any { it.words == app.treelune.core.look.TileParts.Words.VALUE || it.words == app.treelune.core.look.TileParts.Words.BOTH })
        val ink = remember(color) { app.treelune.core.ui.components.TileInk(color) }

        /** Its icon, centered where it stands, marked as [marked] says, and with its gesture's mark when it acts. */
        @Composable
        fun OwnIcon(marked: Boolean, acting: ButtonAction? = null) = Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (look.iconName.isNullOrBlank()) {
                // Without an icon, the name stands in its place, small enough for a word to
                // hold in the cell, centered between the marks in their corners
                val wide = app.treelune.core.background.ui.LocalDecor.current == null
                Box(modifier = Modifier.padding(horizontal = Space.XS)) {
                    app.treelune.core.background.ui.OnGround { Text(smallName(look.name), TextType.CAPTION, maxLines = 2, fillMaxWidth = wide, textAlign = TextAlign.Center) }
                }
                if (marked) Box(modifier = Modifier.align(Alignment.TopEnd)) { WaitingMark() }
                if (running) Box(modifier = Modifier.align(Alignment.BottomEnd)) { RunningMark() }
            } else {
                TileIcon(look.iconName, color, marked, running, acting)
            }
        }

        /** Its name on one line, its value [key] under it. */
        @Composable
        fun NameOverValue(key: String?, centred: Boolean) = Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
            val wide = app.treelune.core.background.ui.LocalDecor.current == null
            NameOnOneLine(look.name, fillMaxWidth = wide, textAlign = if (centred) TextAlign.Center else CurrentTheme.current.tileNameAlign())
            value?.invoke(key)
        }

        /** One part, over the cells it spans. */
        @Composable
        fun PartContent(part: app.treelune.core.look.TileParts.Part) {
            when (part.kind) {
                // The icon, alone or with its name or its value under it, the two together
                app.treelune.core.look.TileParts.Kind.ICON -> when (part.words) {
                    app.treelune.core.look.TileParts.Words.NONE -> OwnIcon(marked)
                    app.treelune.core.look.TileParts.Words.VALUE -> IconWithText(look.iconName, color, marked, running, stacked = true) { value?.invoke(part.value) }
                    else -> IconWithText(look.iconName, color, marked, running, stacked = true) {
                        Text(smallName(look.name), TextType.CAPTION, maxLines = 1, textAlign = TextAlign.Center)
                    }
                }
                // Its cell kept while the gesture loads, the tile not changing shape when it comes
                app.treelune.core.look.TileParts.Kind.BUTTON -> part.gesture?.let { name -> gesture?.invoke(name) }?.let { play -> GestureButton(play, color) }
                app.treelune.core.look.TileParts.Kind.HEADER -> when (part.words) {
                    // The icon and its value, as a header lays its icon and its name
                    app.treelune.core.look.TileParts.Words.VALUE -> IconWithText(look.iconName, color, marked, running, stacked = part.stacked) { value?.invoke(part.value) }
                    app.treelune.core.look.TileParts.Words.BOTH -> IconWithText(look.iconName, color, marked, running, stacked = part.stacked) { NameOverValue(part.value, centred = part.stacked) }
                    else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        TileHeader(look.iconName, color, look.name, marked, running, TextType.HEADING, subtitle = subtitle, stacked = part.stacked)
                    }
                }
                // The text alone: the name, the short value, or the one over the other
                app.treelune.core.look.TileParts.Kind.NAME -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    val wide = app.treelune.core.background.ui.LocalDecor.current == null
                    app.treelune.core.background.ui.OnGround {
                        when (part.words) {
                            app.treelune.core.look.TileParts.Words.VALUE -> value?.invoke(part.value)
                            app.treelune.core.look.TileParts.Words.BOTH -> NameOverValue(part.value, centred = false)
                            else -> Text(look.name, TextType.HEADING, maxLines = 2, fillMaxWidth = wide, textAlign = CurrentTheme.current.tileNameAlign())
                        }
                    }
                }
                app.treelune.core.look.TileParts.Kind.SUMMARY -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when {
                        summary == null -> body(app.treelune.core.look.TileSize.Room(part.width, part.height))
                        withBody -> summary()
                        else -> glance()
                    }
                }
                app.treelune.core.look.TileParts.Kind.BODY -> androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.components.LocalTileInk provides ink) {
                    body(app.treelune.core.look.TileSize.Room(part.width, if (part.grows) null else part.height))
                }
                // A zone's title: side by side as a tool's header, the icon at the start; stacked or alone, centred in the block; without an icon, its name
                app.treelune.core.look.TileParts.Kind.TITLE -> {
                    val iconShown = !look.iconName.isNullOrBlank()
                    when {
                        // Nothing but its marks: the zone known by its landscape
                        part.layout == app.treelune.core.look.TileParts.Layout.EMPTY -> Box(modifier = Modifier.fillMaxSize()) {
                            if (waiting) Box(modifier = Modifier.align(Alignment.TopEnd)) { WaitingMark() }
                            if (running) Box(modifier = Modifier.align(Alignment.BottomEnd)) { RunningMark() }
                        }
                        part.layout == app.treelune.core.look.TileParts.Layout.ICON -> OwnIcon(waiting)
                        part.layout == app.treelune.core.look.TileParts.Layout.ICON_NAME_UNDER && iconShown ->
                            TileHeader(look.iconName, color, look.name, waiting, running, TextType.HEADING, stacked = true)
                        part.layout == app.treelune.core.look.TileParts.Layout.ICON_NAME_BESIDE && iconShown ->
                            TileHeader(look.iconName, color, look.name, waiting, running, TextType.HEADING)
                        else -> Box(modifier = Modifier.fillMaxSize().padding(horizontal = Space.XS), contentAlignment = Alignment.Center) {
                            Text(look.name, TextType.HEADING, maxLines = 2, textAlign = TextAlign.Center)
                        }
                    }
                }
                app.treelune.core.look.TileParts.Kind.PIECE -> piece?.invoke(part)
            }
        }

        // [part] set off the background under it, [decor], as it is without one: an icon and a button
        // their theme's way, each at its own size (OnIcon); a name, a value, with their icon or not,
        // on a plate at their own size (OnGround); a piece, its own parts each in turn; a zone's title
        // on a plate over its whole block, laid with the background where its place is known
        @Composable
        fun Detached(part: app.treelune.core.look.TileParts.Part, decor: app.treelune.core.background.ui.Decor?, titled: Boolean = false) {
            val title = part.kind == app.treelune.core.look.TileParts.Kind.TITLE
            androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.background.ui.LocalDecor provides decor.takeIf { !title }) {
                if (decor == null || !title || titled || part.layout == app.treelune.core.look.TileParts.Layout.EMPTY) PartContent(part)
                else CurrentTheme.current.OnDecor(icon = false, color = decor.color) { PartContent(part) }
            }
        }
        // Whether [parts] hold something to read beyond a name: a summary or a body
        fun reads(parts: List<app.treelune.core.look.TileParts.Part>) =
            parts.any { it.kind == app.treelune.core.look.TileParts.Kind.SUMMARY || it.kind == app.treelune.core.look.TileParts.Kind.BODY }

        if (inner != null) {
            // A piece of a zone's tile: its parts laid in its block, without a frame; its own children at their own sizes again
            Box(modifier = Modifier.fillMaxSize().combinedClickable(onClick = onClick, onLongClick = longClick)) {
                androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.ui.components.LocalInnerParts provides null,
                    app.treelune.core.ui.components.LocalPieceLongClick provides null) {
                    val under = app.treelune.core.background.ui.LocalDecor.current
                    // One with a content to read, on one plate over its whole block
                    val whole = under != null && reads(inner.parts)
                    @Composable
                    fun Laid() = app.treelune.core.ui.components.TilePartsLayout(inner.width, inner.height, inner.parts, ruled = false) { part -> Detached(part, under.takeIf { !whole }) }
                    if (whole) CurrentTheme.current.OnDecor(icon = false, color = under?.color) { Laid() } else Laid()
                }
            }
            return
        }
        @Composable
        fun Frame(content: @Composable () -> Unit) = when (frame) {
            LookFrame.ZONE -> CurrentTheme.current.ZoneCardContainer(texture = texture, color = color, seed = seed, onClick = onClick, onLongClick = onLongClick, content = content)
            LookFrame.SECTION -> CurrentTheme.current.ToolCardContainer(form = look.form, texture = texture, color = color, seed = seed,
                onClick = onClick, onLongClick = onLongClick, content = content)
        }
        // Its background, which its theme lays inside its frame; none for a frame drawn inside its content
        val cells = look.tileSize.cells
        val plainGround = app.treelune.core.background.ui.rememberGround(ground, app.treelune.core.background.ui.GroundSurface.TILE, cells.width, color,
            if (look.tileSize.followsContent) null else cells.height)
        // A thing's tile with a content to read: one veil over its whole background, up to the
        // frame, what comes in front of the content still over it; a zone's, a plate over its
        // title's block, up to the frame and the rules around it
        val set = app.treelune.core.background.ui.rememberDecor(plainGround, color)
        val veil = if (set != null && frame == LookFrame.SECTION && reads(shown)) app.treelune.core.themes.decorPlateColor(set.color) else null
        val decor = set.takeIf { veil == null }
        val title = shown.firstOrNull { it.kind == app.treelune.core.look.TileParts.Kind.TITLE && it.layout != app.treelune.core.look.TileParts.Layout.EMPTY }
            ?.takeIf { set != null && frame == LookFrame.ZONE && !look.tileSize.followsContent }
            ?.let { androidx.compose.ui.geometry.Rect(it.x / cells.width.toFloat(), it.y / cells.height.toFloat(), (it.x + it.width) / cells.width.toFloat(), (it.y + it.height) / cells.height.toFloat()) }
        val plate = if (title == null) null else app.treelune.core.themes.decorPlateColor(set?.color)
        val tileGround = remember(plainGround, veil, title, plate) {
            when {
                veil != null -> plainGround?.veiled(veil)
                title != null && plate != null -> plainGround?.veiled(plate, title)
                else -> plainGround
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.background.ui.LocalTileGround provides tileGround) {
            Frame {
                androidx.compose.runtime.CompositionLocalProvider(app.treelune.core.background.ui.LocalTileGround provides null) {
                    // Over a background, each part detached by the theme, in the colour the tile sets
                    Box {
                        app.treelune.core.ui.components.TilePartsLayout(cells.width, if (look.tileSize.followsContent) null else cells.height, shown, ruled = frame == LookFrame.ZONE) { part ->
                            Detached(part, decor, titled = title != null)
                        }
                        // A layer of its background left empty for want of memory, marked; its config says which
                        if (tileGround?.missing?.isNotEmpty() == true) Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                            Icon(iconName = "triangle-alert", size = MISSING_MARK, tint = statusColor(app.treelune.core.ui.StatusColor.WARNING))
                        }
                    }
                }
            }
        }
    }

    /** The size of the mark a tile bears when a layer of its background could not be read. */
    private val MISSING_MARK = 12.dp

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
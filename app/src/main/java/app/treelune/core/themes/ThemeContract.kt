package app.treelune.core.themes

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.ColorScheme
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.Size
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.FieldType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.Emphasis
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.FeedbackType
import app.treelune.core.ui.DialogType
import app.treelune.core.look.TileForm
import app.treelune.core.ui.FieldModifier

/**
 * ThemeContract - Interface that all themes must implement
 * ONLY VISUAL components (themed)
 * 
 * LAYOUTS: use Compose Row/Column/Box/Spacer directly
 * VISUALS: defined by this contract for theming
 * 
 * Each theme (DefaultTheme, RetroTheme, etc.) implements this interface
 * to provide its own visual style to components
 */
/** How opaque the plate a theme lays under a tile's part over its background is, by default. */
const val DECOR_PLATE_ALPHA = 0.82f

interface ThemeContract {

    /** The theme's name, in the app's language, from its own strings (themes/<id>/strings.xml). */
    fun name(context: Context): String

    /**
     * [icon] as a bitmap [sizePx] square, its ink white on transparent, tinted where it is laid:
     * the icons of drawings, of a texture, of a widget. Lucide's even drawing by default; a theme
     * that transforms its icons gives its own (the retro's pixels), kept by the core (IconRenders).
     */
    fun iconRaster(icon: app.treelune.core.icons.IconImage, sizePx: Int): androidx.compose.ui.graphics.ImageBitmap =
        app.treelune.core.icons.IconRenders.of("plain", icon, sizePx) {
            // A pixel icon's own pixels, scaled without smoothing
            val grid = icon.pixel
            if (grid != null) android.graphics.Bitmap.createScaledBitmap(app.treelune.core.icons.IconRaster.mask(icon, grid), sizePx, sizePx, false).asImageBitmap()
            else app.treelune.core.icons.IconRaster.mask(icon, sizePx).asImageBitmap()
        }

    /**
     * [picture], the one of [icon], an icon in its own colours, as the theme shows it: [sizePx]
     * square, laid as it is. A theme of one grid or of no colour makes its own of it (the retro's
     * pixels, the e-reader's dots); what it gives is kept by the core.
     */
    fun pictureRaster(icon: app.treelune.core.icons.IconImage, picture: app.treelune.core.icons.Pixels, sizePx: Int): app.treelune.core.icons.Pixels =
        picture.laid(checkNotNull(icon.picture).inPixels, sizePx)

    /**
     * What the tinted part of an icon in its own colours takes of [color], set for its thing: the
     * theme's tone for its drawings, which tells the colours apart where a tag's may be too pale.
     */
    fun pictureTone(color: TagColor, mode: PaletteMode): androidx.compose.ui.graphics.Color = getTagColor(color, mode)

    /**
     * Whether a hue shift turns any of the theme's colours (Appearance.hueShift): false for a
     * theme without a hue, black and white only, whose settings then show no hue slider.
     */
    val hueShifts: Boolean

    /**
     * The width of a cell of the tile grid (GridLayout), in pixels, given the width there is for
     * its four columns and the three gaps between them (gridColumnGapPx), in pixels; the grid is
     * centered in what it leaves. Composable, as a size
     * in whole cells of the font depends on the screen's density.
     */
    @Composable
    fun gridCellPx(availableWidthPx: Int): Int

    /**
     * The height of a row of the tile grid, in pixels, for cells [cellPx] wide: their width for
     * square cells, or near it where a theme needs the lines of a tile to fall on whole pixels.
     */
    @Composable
    fun gridRowPx(cellPx: Int): Int

    /**
     * The space between two columns of the tile grid, in pixels, left empty by the grid: a theme
     * whose tiles keep their gap inside their cells gives none.
     */
    @Composable
    fun gridColumnGapPx(): Int

    /** The space between two rows of the tile grid, in pixels, as gridColumnGapPx is between columns. */
    @Composable
    fun gridRowGapPx(): Int

    /**
     * The raw resource of the sound that answers [signal] in this theme, or null for silence
     * (UISounds plays it).
     */
    fun sound(signal: app.treelune.core.ui.sound.UISignal): Int?

    /**
     * Where a tile's name stands in the width its icon leaves (UI.TileHeader): centered in it, or
     * flush with the icon's side.
     */
    fun tileNameAlign(): TextAlign

    /**
     * How far a tool's tile frame (ToolCardContainer) keeps its content from the edge of its
     * cells, above and under it, for a tile of [form]: the space between tiles and the frame's own margin.
     */
    @Composable
    fun tileFrame(form: TileForm): Dp

    /**
     * On each side, the room between a zone's tile content (ZoneCardContainer) and the edge one
     * sees of the tile: its frame's line, its rule, or its own edge where nothing is drawn. The
     * inside of a zone's tile is cut into bands of equal size between these edges, each band
     * keeping as much room inside (ZonePiecesBody). A frame drawn in a cell of its own, as a tile's
     * rule is (the retro's), counts as a rule: no room.
     */
    @Composable
    fun zoneTileInsets(): PaddingValues

    /**
     * The size of a named space (UI.Space). Composable, as a size in whole cells depends on the
     * screen's density.
     */
    @Composable
    fun spacing(spacing: app.treelune.core.ui.Spacing): Dp

    // =====================================
    // LAYOUTS: USE COMPOSE DIRECTLY
    // =====================================
    // Row(..), Column(..), Box(..), Spacer(..) + modifiers Compose
    // NO interface - direct access for maximum flexibility
    
    // =====================================
    // INTERACTIVE
    // =====================================
    
    @Composable
    fun Button(
        type: ButtonType,
        size: Size,
        state: ComponentState,
        onClick: () -> Unit,
        content: @Composable () -> Unit
    )
    
    /**
     * A button that floats over the screen's content (the chat's, on the home screen): its icon on
     * a fill of its own, for what scrolls under it never to show through.
     */
    @Composable
    fun FloatingButton(action: ButtonAction, onClick: () -> Unit)

    @Composable
    fun ActionButton(
        action: ButtonAction,
        display: ButtonDisplay,
        size: Size,
        type: ButtonType?,
        enabled: Boolean,
        requireConfirmation: Boolean,
        confirmMessage: String?,
        /** Shown as switched on while what it opens lasts (a group's edit mode), switched off by a press again */
        active: Boolean = false,
        /** The icon drawn instead of the action's, by its name: who speaks in a conversation (IdentityChip) */
        icon: String? = null,
        onClick: () -> Unit
    )

    /**
     * A gesture's button on a tile (docs/BRICKS.md, « Gesture »), [size] across, the size of the
     * tile's icon, or smaller on a line of its body, in the tool's [color]: only its look, the whole cell around it
     * answering the touch (UI.GestureButton). By default the mark of an icon that acts
     * ([ActionMark]), the same gesture shown the same way, dimmed when not [enabled].
     */
    @Composable
    fun GestureButton(action: ButtonAction, color: TagColor?, enabled: Boolean, size: Dp) =
        Box(modifier = Modifier.alpha(if (enabled) 1f else GESTURE_OFF_ALPHA)) { ActionMark(action, size, color) }

    /**
     * The mark at the corner of an icon that acts (a piece of the form `acts`, TilePieces): its
     * gesture's [action], [size] across, in the tool's [color], to read over the icon it covers.
     * By default the theme's own item icon of the action's symbol.
     */
    @Composable
    fun ActionMark(action: ButtonAction, size: Dp, color: TagColor?) =
        ItemIcon(app.treelune.core.icons.Icons.named(action.iconName), size, color)
    
    // =====================================
    // DISPLAY
    // =====================================
    
    /**
     * A text in the style of its [type]. Its runs may carry the theme's own emphasis ([emphasis]),
     * which the theme draws over that style: a theme takes the spans as they come. It draws it
     * through MarkedText, its ink in the style, which blurs a hidden passage and sets the icons.
     * @param maxLines Lines shown at most, a cut text ending with an ellipsis (a tile's lines)
     */
    @Composable
    fun Text(
        text: AnnotatedString,
        type: TextType,
        fillMaxWidth: Boolean,
        textAlign: TextAlign?,
        maxLines: Int = Int.MAX_VALUE
    )

    /** A plain text: [Text] without emphasis. */
    @Composable
    fun Text(
        text: String,
        type: TextType,
        fillMaxWidth: Boolean,
        textAlign: TextAlign?,
        maxLines: Int = Int.MAX_VALUE
    ) = Text(AnnotatedString(text), type, fillMaxWidth, textAlign, maxLines)

    /**
     * How a run of a read text marked bold or italic (Markup) is drawn, over its text's
     * style: a weight, a slant, an ink, whatever the theme's font and register have for it.
     */
    @Composable
    fun emphasis(emphasis: Emphasis): SpanStyle

    /**
     * How a passage still hidden (`||…||`, Markup) is drawn, in a text of [ink] whose letters are
     * [size] pixels high: its words not to be read, its place and its length seen. By default a
     * blur, the shadow of letters not drawn: Compose's own bears on a whole composable, never on a
     * part of a text, and does nothing before Android 12. [hiddenBand] for a theme a blur does not suit.
     */
    @Composable
    fun hiddenPassage(ink: androidx.compose.ui.graphics.Color, size: Float): androidx.compose.ui.text.SpanStyle = androidx.compose.ui.text.SpanStyle(
        color = androidx.compose.ui.graphics.Color.Transparent,
        // Not quite opaque: an opaque shadow would take the letters' own alpha, none
        shadow = androidx.compose.ui.graphics.Shadow(ink.copy(alpha = ink.alpha * 0.98f), androidx.compose.ui.geometry.Offset.Zero, size * 0.6f)
    )

    /** A passage hidden under a band of its [ink]. */
    fun hiddenBand(ink: androidx.compose.ui.graphics.Color) = androidx.compose.ui.text.SpanStyle(color = ink, background = ink)

    @Composable
    fun Card(
        type: CardType,
        size: Size,
        highlight: Boolean,
        content: @Composable () -> Unit
    )

    @Composable
    fun StatusIndicator(
        color: androidx.compose.ui.graphics.Color,
        size: Dp
    )

    /** The color of a state (UI.StatusIndicator, a warning's icon), in the current palette. */
    @Composable
    fun statusColor(status: app.treelune.core.ui.StatusColor): androidx.compose.ui.graphics.Color

    /**
     * A short colored label: an option of a CHOICE field whose config gives it a color, a
     * readout's sentence in its colour. The theme draws it and decides the actual color of
     * [color] in the current palette; [text] wraps over [maxLines] lines at most, the last cut.
     */
    @Composable
    fun Tag(
        text: String,
        color: TagColor,
        maxLines: Int = 1
    )

    /**
     * A horizontal gauge filled to [fraction] (0 to 1): where a value stands between two bounds,
     * such as a SCALE field's value on its scale, or a readout's gauge.
     *
     * [color], a readout's colour, paints the whole gauge: the part filled in the hue's strong
     * tone, the rest in a pale one ([GAUGE_PALE] of it), so that a gauge nearly empty still
     * says its colour as plainly as a full one. Null, the theme's own gauge.
     */
    @Composable
    fun Gauge(fraction: Float, color: TagColor?)

    /**
     * The style of a drawing's texts (DrawShape.Label): whoever lays a drawing out measures its
     * texts in it, so the theme draws them in it too.
     */
    @Composable
    fun drawingTextStyle(): androidx.compose.ui.text.TextStyle

    /**
     * The screen pixels one pixel of the theme's drawings takes: whoever lays a drawing out gives
     * a bar a width that is a whole number of them, so bars of one width are drawn equal. One for
     * a theme drawn smooth; a retro theme's whole factor.
     */
    @Composable
    fun drawingUnit(): Float

    /**
     * A drawing laid out by whoever made it (Drawing: a chart, a preview), drawn [modifier] sized
     * to it: every shape at its place, the palette's names and their mixes in the theme's colors
     * for them, its inks at their level, what is missing marked as such (hatched here, a screen
     * of pixels for a retro theme).
     */
    @Composable
    fun Drawing(drawing: app.treelune.core.drawing.Drawing, modifier: Modifier)

    /** A horizontal line parting two parts of a screen or a card. */
    @Composable
    fun Divider()

    /**
     * A part of a tile laid over its background (docs/BACKGROUNDS.md, « Legibility »): [icon] for
     * an icon, a text or a body otherwise. The theme detaches it its own
     * way, from its surface colour where its icons and texts read already, never by looking at the
     * image: by default a plate under it in the surface's colour, tinted by [color] when the tile sets
     * one, its own ([decorPlateColor]). A theme whose icon already stands on a full pill draws nothing more there.
     */
    @Composable
    fun OnDecor(icon: Boolean, color: androidx.compose.ui.graphics.Color?, content: @Composable () -> Unit) {
        val plate = decorPlateColor(color)
        androidx.compose.foundation.layout.Box(
            modifier = androidx.compose.ui.Modifier.background(plate, androidx.compose.foundation.shape.RoundedCornerShape(if (icon) 50 else 12)),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) { content() }
    }

    /**
     * A line parting the rows of a tile's inside, over the width it is given (the sides of a
     * zone's pieces, TilePartsLayout): at each end, as [start] and [end] say, the tile's side, or
     * a TileColumnRule, the place where they meet being in this width where that one ends there,
     * beyond it where it passes. The theme's divider by default. A theme whose tile is a frame may
     * carry it to the frame's side and join it there and to the column (the retro's junctions).
     */
    @Composable
    fun TileRule(start: TileRuleEnd, end: TileRuleEnd) = Divider()

    /**
     * A line parting the columns of a tile's inside, over the height it is given: from the line
     * above it (the frame's top or a TileRule) to the one under it, the frame's bottom when
     * [endsOnFrame], a TileRule otherwise. The theme's divider turned a quarter by default. A
     * theme whose tile is a frame may join it to them (the retro's junctions): to the line above
     * when [joinsAbove], not where that line ends on it, its own end then joining them.
     */
    @Composable
    fun TileColumnRule(joinsAbove: Boolean, endsOnFrame: Boolean) = app.treelune.core.ui.UI.VerticalDivider()

    /**
     * The grip at the side of an item of one line of a reorderable list. Only its look: the
     * gesture is the core's (`ReorderableColumn`), which wraps it. As wide as its icon, the text
     * beside it keeping the width; the finger's room is taken in height.
     */
    @Composable
    fun DragHandle()

    /**
     * The grip across the top of an item of several lines of a reorderable list (a note, a block
     * of a message): a horizontal grip, as thin as the theme allows. Only its look, as wide as its
     * icon: the core centres it in the band and takes the finger's room around it, the rest of the
     * band left to the scroll, which a grip across the width took for a drag.
     */
    @Composable
    fun DragBar()

    /**
     * An item of a reorderable list, [lifted] while it is being dragged. Only its look: where it
     * sits, and the gap the others open, are the core's.
     */
    @Composable
    fun ReorderItem(lifted: Boolean, content: @Composable () -> Unit)

    /**
     * The bar over a selected text, in place of Android's: its [actions] side by side, each a
     * word a touch runs (copy, paste, cut, select all, and what Android adds for the text). Only
     * its look, in a window of its own over the screen: what it holds, where it stands and when it
     * shows are the core's (SelectionMenu). It stands out from whatever lies under it, and each
     * action is a target for the finger.
     */
    @Composable
    fun SelectionBar(actions: List<SelectionAction>)

    /**
     * The actual color a tag color name takes in [mode], for the swatches a color is chosen from.
     * Every name of TagColor has one in both modes; a hue shift leaves it as it is, its hue being
     * its meaning.
     */
    fun getTagColor(color: TagColor, mode: PaletteMode): androidx.compose.ui.graphics.Color

    // =====================================
    // FEEDBACK SYSTEM
    // =====================================
    
    @Composable
    fun Snackbar(
        type: FeedbackType,
        message: String,
        action: String?,
        onAction: (() -> Unit)?
    )

    /** [onCancel] for its cancel button, [onDismiss] for a close without a choice (back, a touch beside it). */
    @Composable
    fun ConfirmDialog(
        title: String,
        message: String,
        confirmText: String?,
        cancelText: String?,
        onConfirm: () -> Unit,
        onCancel: () -> Unit,
        onDismiss: () -> Unit
    )

    // =====================================
    // SYSTEM
    // =====================================
    
    @Composable
    fun LoadingIndicator(size: Size)
    
    /**
     * An icon of the vocabulary, drawn [size] across: each theme renders any icon its own way,
     * whatever pack it comes from (docs/ICONS.md).
     */
    @Composable
    fun Icon(
        icon: app.treelune.core.icons.IconImage,
        size: Dp,
        contentDescription: String?,
        tint: androidx.compose.ui.graphics.Color?,
        background: androidx.compose.ui.graphics.Color?
    )
    
    /**
     * The icon a zone or a tool is shown by, drawn [size] across, in its [color]: null for a
     * neutral icon (docs/ICONS.md). How a colour shows is the theme's, and it may
     * set the icon on a badge larger than [size]: a neutral icon then takes the same room, so
     * the names beside icons line up whatever their colours.
     */
    @Composable
    fun ItemIcon(icon: app.treelune.core.icons.IconImage, size: Dp, color: TagColor?)

    /**
     * An item's icon of the small [kind], [size] across as the core computes it. A theme whose
     * icons only exist at certain sizes (the retro's whole pixels) chooses its own from [kind].
     */
    @Composable
    fun SmallItemIcon(icon: app.treelune.core.icons.IconImage, size: Dp, kind: SmallIcon, color: TagColor?) = ItemIcon(icon, size, color)

    @Composable
    fun Dialog(
        type: DialogType,
        onConfirm: () -> Unit,
        onCancel: () -> Unit,
        confirmEnabled: Boolean,
        content: @Composable () -> Unit
    )
    
    /**
     * A day to choose, [selectedDate] as the display writes days, "" for none yet: the picker then
     * opens on [today]. [today] is the caller's, the one it marks: the day of the app for a day or
     * a period, the calendar's for the date of an instant (docs/reference.md, « Un seul calendrier »).
     */
    @Composable
    fun DatePicker(
        selectedDate: String,
        today: java.time.LocalDate,
        onDateSelected: (String) -> Unit,
        onDismiss: () -> Unit
    )
    
    @Composable
    fun TimePicker(
        selectedTime: String,
        onTimeSelected: (String) -> Unit,
        onDismiss: () -> Unit
    )
    
    // =====================================
    // SPECIALIZED CONTAINERS (appearance only)
    // =====================================
    
    /** A view over the whole screen (the app's root, FullScreenDialog), on the theme's background. */
    @Composable
    fun FullScreen(content: @Composable () -> Unit)

    /**
     * The ground of a page of the stack, around it (PlaceScreen): with the [texture] of a zone's
     * or a tool's page (docs/THEMES.md, « What a theme is in the app »), the theme covers the page's whole area with
     * its screen's ground and the motif at its tone on that ground, hiding whatever else it lays
     * on that ground (the cosy's dots), as on the thing's tile; with null, it draws nothing and
     * FullScreen's ground shows. Every theme draws it: a textured page is the tile one has just
     * touched. Only short texts stand on the motif (a header, a section's title): a theme keeps
     * its cards, and whatever holds a long text, full.
     */
    @Composable
    fun PageGround(texture: ItemTexture?, content: @Composable () -> Unit)

    /**
     * The band across the top of a full-screen view, holding what its caller puts in a row: a
     * title, a state, buttons.
     */
    @Composable
    fun HeaderBar(content: @Composable RowScope.() -> Unit)

    /**
     * A zone's tile, filling the cells the home screen's grid gives it, as a tool's does; its
     * [texture] laid inside its frame, behind its content (docs/THEMES.md, « What a theme is in the app »), none when null.
     */
    @Composable
    fun ZoneCardContainer(
        texture: ItemTexture?,
        /** The colour of the zone's icon (docs/ICONS.md), null for a neutral one: a theme may draw the tile in it. */
        color: TagColor?,
        /**
         * The identifier of the thing the tile stands for (a tool's, a zone's, a settings entry's):
         * a theme may draw each tile a little differently from it (the cut paper's tilt), the
         * same at every drawing whatever the tile's place in its grid.
         */
        seed: String,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
        content: @Composable () -> Unit
    )
    
    /** The mark on a tool's or a zone's icon when something waits for the user there. */
    @Composable
    fun WaitingMark()

    /** One cell of a grid in edit mode, filling it: the light lines that show the cells, and so the holes. */
    @Composable
    fun GridCell()

    /**
     * A tile of a grid as it stands in edit mode ([state]): the one chosen stands out from the
     * others, and the cells under the others (GridCell) show through them, so the holes are seen.
     * The rest of the screen, while a grid is edited, is set aside the same way (Faded).
     */
    @Composable
    fun GridTile(state: app.treelune.core.ui.GridTileState, content: @Composable () -> Unit)

    /** The mark on a tool's or a zone's icon when a stopwatch runs on one of its entries. */
    @Composable
    fun RunningMark()

    /**
     * A tool's tile, filling the cells the grid gives it (ToolGrid): the theme draws its frame
     * and the space between tiles inside them, never a size of its own. Its [texture] is laid
     * inside the frame, behind the content, at the theme's tone of it on the tile
     * (rememberTextureBrush), none when null.
     */
    @Composable
    fun ToolCardContainer(
        form: TileForm,
        texture: ItemTexture?,
        /** The colour of the tool's icon (docs/ICONS.md), null for a neutral one: a theme may draw the tile in it. */
        color: TagColor?,
        /**
         * The identifier of the thing the tile stands for (a tool's, a zone's, a settings entry's):
         * a theme may draw each tile a little differently from it (the cut paper's tilt), the
         * same at every drawing whatever the tile's place in its grid.
         */
        seed: String,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
        content: @Composable () -> Unit
    )
    
    /**
     * A page's title, its icon and its subtitle, across the whole width: the page's buttons are in
     * the bar over it, with the breadcrumb (UI.PageHeader).
     */
    @Composable
    fun PageHeader(
        title: String,
        subtitle: String?,
        icon: String?,
        /** The icon's colour, for a zone's or a tool's page; null for a neutral icon. */
        iconColor: TagColor?,
        /**
         * The app's mark in place of [icon], the home screen's: its launcher icon drawn the
         * theme's way, in the launcher's colours whatever the palette (LauncherMark, or the
         * theme's own drawing of it), or its monochrome layer in the theme's ink for a theme
         * whose register has no room for the launcher's blue (the Swiss one, the ink one).
         */
        appMark: Boolean
    )
    
    // =====================================
    // FORMULAIRES
    // =====================================
    
    /**
     * The label of a field, marking whether it must be answered before the form is confirmed: each
     * input draws its own with it, and an input made of several parts (a range, a duration) above
     * them. How [required] shows is the theme's choice.
     */
    @Composable
    fun LabelText(label: String, required: Boolean)

    /**
     * [LabelText] with the « ? » of the help it stands in, right after it (HelpBeside): what every
     * input draws its label by, so that a help takes none of the input's width.
     */
    @Composable
    fun FieldLabel(label: String, required: Boolean) {
        if (label.isBlank()) LabelText(label, required)
        else app.treelune.core.ui.components.HelpBeside { LabelText(label, required) }
    }

    /**
     * The label above an input, with [actions] at the end of its line when the input has some (a
     * long text's list buttons), the label taking the room they leave. Every theme's FormField
     * draws its label by it; the label itself stays the theme's (FieldLabel).
     */
    @Composable
    fun LabelLine(label: String, required: Boolean, actions: (@Composable () -> Unit)?) {
        if (actions == null) return FieldLabel(label, required)
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(modifier = androidx.compose.ui.Modifier.weight(1f)) { FieldLabel(label, required) }
            actions()
        }
    }

    /**
     * The one text input of the theme. Its value is the text with its selection and its
     * composition (TextFieldValue), which a Compose text field takes as it is: the cursor survives
     * the round trip, so a button can insert where it stands (the formula editor).
     *
     * [label] names the field above it and stands inside it while it is empty; without
     * [labelAbove], it stands only inside: a field whose place says what it is for (a message).
     * [labelActions], when given, stand at the end of the label's line (LabelLine).
     */
    @Composable
    fun FormField(
        label: String,
        value: TextFieldValue,
        onChange: (TextFieldValue) -> Unit,
        fieldType: FieldType,
        state: ComponentState,
        readonly: Boolean,
        onClick: (() -> Unit)?,
        contentDescription: String?,
        required: Boolean,
        fieldModifier: FieldModifier,
        labelAbove: Boolean,
        labelActions: (@Composable () -> Unit)?
    )
    
    /**
     * A choice among [options], [shown] written in its field. [selected] is the index of the
     * option chosen, null for none. [sections] is empty, or gives each option the title of its
     * section (null for none): a title is drawn, not chosen, above the first option of each run
     * of options sharing it. [icons] is empty, or gives each option the icon it is shown by (null
     * for none), drawn as an item's (UI.ItemIcon) before it, and before [shown] for the one chosen.
     */
    @Composable
    fun FormSelection(
        label: String,
        options: List<String>,
        sections: List<String?>,
        icons: List<OptionIcon?>,
        selected: Int?,
        shown: String,
        onSelect: (Int) -> Unit,
        required: Boolean
    )
    
    @Composable
    fun Checkbox(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        label: String?
    )

    /**
     * An on/off setting that takes effect as it is switched (a session's validation), [label]
     * across the width at the start and the switch at the end.
     */
    @Composable
    fun Switch(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        label: String
    )

    /** A row of tabs across the width, one per label, [selected] the index of the one shown. */
    @Composable
    fun Tabs(
        labels: List<String>,
        selected: Int,
        onSelect: (Int) -> Unit
    )
    
    /**
     * Yes or no: two buttons, [trueLabel] and [falseLabel]. [value] null is no answer yet, shown
     * with neither chosen. Touching the chosen button again empties it when [emptiable], and
     * changes nothing otherwise. A blank [label] shows the buttons alone. [compact] buttons take
     * only the width of their labels, to sit beside other content (an on/off state on a card).
     */
    @Composable
    fun BooleanField(
        label: String,
        value: Boolean?,
        onValueChange: (Boolean?) -> Unit,
        trueLabel: String,
        falseLabel: String,
        required: Boolean,
        emptiable: Boolean,
        compact: Boolean
    )

    /**
     * A slider from [min] to [max] that stops every [step] from [min]; hands back the stop reached.
     * [value] null is no answer yet, shown as such and not as a position: no handle, the track's
     * marks alone (SliderSteps.marks), there with an answer too, what says it is a scale. Any touch
     * on the track answers (SliderSteps.at), the minimum included; an answer that is not [required] can be emptied (null).
     */
    @Composable
    fun SliderField(
        label: String,
        value: Double?,
        onValueChange: (Double?) -> Unit,
        min: Double,
        max: Double,
        step: Double,
        minLabel: String,
        maxLabel: String,
        required: Boolean,
        /** Whether its number stands over the track; without it, the caller shows it, and the slider is [required] (the number's line also empties it) */
        showValue: Boolean
    )

    /**
     * The hue shift's slider (Appearance.hueShift): its track is the colour each of [shifts]
     * gives the theme in the mode shown, framed so that it stands out from the ground, and its
     * thumb stands on it at [value], so that one sees where to go instead of trying. A touch or
     * a drag along it hands back the shift under the finger (horizontalPick, RangePick).
     */
    @Composable
    fun HueSlider(value: Int, shifts: IntRange, onValueChange: (Int) -> Unit)

    // =====================================
    // PALETTE SYSTEM
    // =====================================
    
    /**
     * The Material colours of the theme in [mode], turned [hueShift] degrees round the hue circle
     * (Appearance.hueShift), the colours of the states kept: for what Material still draws.
     */
    fun getColorScheme(mode: PaletteMode, hueShift: Int): ColorScheme

    /**
     * AI Thinking Indicator
     * Visual indicator shown while waiting for AI response
     */
    @Composable
    fun AIThinkingIndicator()

    // =====================================
    // AI MESSAGING COMPONENTS
    // =====================================

    /**
     * MessageBubble - Container for AI/User/System messages in chat
     *
     * Themed container with alignment and appearance based on message sender.
     * The theme controls borders, colors, shadows, and positioning.
     *
     * @param sender Who sent the message (USER, AI, SYSTEM)
     * @param content Message content to display
     */
    @Composable
    fun MessageBubble(
        sender: app.treelune.core.ai.data.MessageSender,
        content: @Composable () -> Unit
    )

    /**
     * InteractionCard - Themed card for user interactions (validation, communication modules)
     *
     * Highlighted card to draw attention to actions requiring user response.
     * Theme controls border style, highlight color, and overall appearance.
     *
     * @param title Title of the interaction
     * @param content Main content area
     * @param actions Its buttons, the main one last, laid out by the theme in a ButtonRow: side by
     *   side while they hold on one line, else one under the other; null when the content holds
     *   them itself, next to the fields they send
     */
    @Composable
    fun InteractionCard(
        title: String,
        content: @Composable ColumnScope.() -> Unit,
        actions: (@Composable () -> Unit)?
    )

    // Old buttons removed - use ActionButton
}

/** How visible a gesture's button is when its gesture cannot be played now (ThemeContract.GestureButton). */
private const val GESTURE_OFF_ALPHA = 0.38f

/**
 * What a rule across a tile's inside meets at an end, left or right (ThemeContract.TileRule): the tile's
 * side; or the line of a rule between columns, which comes from above ([UP]), goes down ([DOWN]),
 * or passes on both ways ([THROUGH]).
 */
enum class TileRuleEnd { SIDE, UP, DOWN, THROUGH }

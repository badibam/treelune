package app.treelune.themes.retro

import app.treelune.core.themes.texture
import app.treelune.core.ui.components.LocalButtonFill
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import app.treelune.core.ui.GridTileState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import app.treelune.R
import app.treelune.core.ai.data.MessageSender
import app.treelune.core.icons.Icons
import app.treelune.core.strings.Strings
import app.treelune.core.themes.SelectionAction
import app.treelune.core.themes.PaletteMode
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.themes.TagColor
import app.treelune.core.themes.ThemeContract
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.DialogType
import app.treelune.core.look.TileForm
import app.treelune.core.ui.Duration
import app.treelune.core.ui.FeedbackType
import app.treelune.core.ui.FieldInput
import app.treelune.core.ui.FieldModifier
import app.treelune.core.ui.FieldType
import app.treelune.core.ui.Size
import app.treelune.core.ui.SCALE_ROUNDING
import app.treelune.core.ui.SliderSteps
import app.treelune.core.ui.Spacing
import app.treelune.core.ui.StatusColor
import app.treelune.core.ui.TextType
import app.treelune.core.ui.Emphasis
import app.treelune.core.ui.confirmMessage
import app.treelune.core.ui.defaultType
import app.treelune.core.ui.label
import app.treelune.core.ui.sound.UISignal
import app.treelune.core.ui.sound.scrollEndSound
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.DateUtils
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import app.treelune.core.ui.horizontalPick

/**
 * The retro theme (docs/themes/retro.md): the console, softened. Pixel art on an integer
 * grid (RetroGrid), the Cartouche font, frames written in its own pieces (RetroFrame), a palette
 * of a handful of OKLCH numbers set on a bench (RetroPalette), interface sounds.
 *
 * What it holds to (pixel-ui): one drawing pixel is a whole number of screen pixels; frames,
 * margins and spaces fall on whole cells; a frame says "object", an input stays on the page; grey
 * says "off"; a pressed element swaps its border's two tones, without a ripple; movement goes by
 * jumps, never a fade; softness is painted, never filtered.
 */
@OptIn(ExperimentalFoundationApi::class)
/** Whether an icon is drawn over a tile's background: a pixel of contour then sets it off (OnDecor). */
internal val LocalRetroOnDecor = androidx.compose.runtime.staticCompositionLocalOf<Color?> { null }

object RetroTheme : ThemeContract {

    override fun name(context: android.content.Context): String =
        app.treelune.core.strings.Strings.`for`(context = context, theme = "retro").theme("name")

    override val hueShifts = true

    // =====================================
    // GRID, SPACES, SOUNDS
    // =====================================

    /** The most cells four cases take with a cell between two: the grid spans the screen's width. */
    @Composable
    override fun gridCellPx(availableWidthPx: Int): Int {
        val grid = retroGrid()
        return ((availableWidthPx / grid.cellPx - 3) / 4).coerceAtLeast(2) * grid.cellPx
    }

    /**
     * The even number of drawing pixels nearest the case's width, one more when the width is
     * odd: with the row gap (gridRowGapPx), every tile's lines are then whole pixels.
     */
    @Composable
    override fun gridRowPx(cellPx: Int): Int {
        val grid = retroGrid()
        val width = cellPx / grid.scale
        return grid.px(if (width % 2 == 0) width else width + 1)
    }

    /** A cell between two tiles, outside them: the grid spans every cell the screen has. */
    @Composable
    override fun gridColumnGapPx(): Int = retroGrid().cellPx

    /**
     * Ten drawing pixels between two rows, one short of a cell, so that a tile's inside, its frame's
     * cell taken off each side, splits into whole pixels for every height a tile has: in two lines
     * on one row (2h - 22), four on two (4h + 10 - 22), eight on four (8h + 30 - 22), h being half
     * a row. The vertical is free of the cells; only the width keeps to them.
     */
    @Composable
    override fun gridRowGapPx(): Int = retroGrid().px(RetroGrid.ROW_GAP)

    override fun sound(signal: UISignal): Int? = when (signal) {
        UISignal.CONFIRM -> R.raw.retro_confirm
        UISignal.ENTER -> R.raw.retro_enter
        UISignal.BACK -> R.raw.retro_back
        UISignal.OPEN -> R.raw.retro_open
        UISignal.CLOSE -> R.raw.retro_close
        UISignal.TOGGLE -> R.raw.retro_toggle
        UISignal.STEP -> R.raw.retro_step
        UISignal.SCROLL_END -> R.raw.retro_scroll_end
        UISignal.REFUSE -> R.raw.retro_refuse
    }

    /** A tile's name centered in the width its icon leaves. */
    override fun tileNameAlign(): TextAlign = TextAlign.Center

    /** The frame's cell: the content of a tile starts one cell in. */
    @Composable
    override fun tileFrame(form: TileForm): Dp = retroGrid().cells(1)

    /**
     * The frame stands in a cell of its own around the content, its line (its border) at the top
     * of its cell as a tile's rule's is (TileRule), at the left of its cell as a rule between
     * columns' is (TileColumnRule): no room above nor at the start. Its bottom row's line is at the
     * bottom of its cell and its right side's at the right of its own, whose ground before them is
     * the last band's.
     */
    @Composable
    override fun zoneTileInsets(): androidx.compose.foundation.layout.PaddingValues = retroGrid().let { grid ->
        androidx.compose.foundation.layout.PaddingValues(end = grid.dp(RetroGrid.CELL - RetroGrid.BORDER), bottom = grid.dp(RetroGrid.CELL - RetroGrid.BORDER))
    }

    /**
     * Every space a whole number of cells: the three small ones one cell, then two, then three.
     * The page's edge is what is left of the screen's width once the page is cut in whole cells.
     */
    @Composable
    override fun spacing(spacing: Spacing): Dp = when (spacing) {
        Spacing.XS, Spacing.S, Spacing.M -> retroGrid().steady(1)
        Spacing.L -> retroGrid().steady(2)
        Spacing.XL -> retroGrid().steady(3)
        Spacing.EDGE -> with(LocalDensity.current) { retroGrid().edgePx(screenWidthPx()).toDp() }
    }

    /** The screen's width, in screen pixels; read with the configuration, so that a rotation reads it again. */
    @Composable
    private fun screenWidthPx(): Int {
        androidx.compose.ui.platform.LocalConfiguration.current
        return LocalContext.current.resources.displayMetrics.widthPixels
    }

    // =====================================
    // INTERACTIVE
    // =====================================

    @Composable
    override fun Button(type: ButtonType, size: Size, state: ComponentState, onClick: () -> Unit, content: @Composable () -> Unit) {
        val enabled = state == ComponentState.NORMAL || state == ComponentState.SUCCESS
        Pressable(onClick = onClick, enabled = enabled) { pressed ->
            TouchRoom {
                Framed(compact = true, minRows = touchRows, pressed = pressed, off = !enabled) {
                    ButtonContent { CompositionLocalProvider(LocalRetroInk provides buttonInk(type, enabled)) { content() } }
                }
            }
        }
    }

    /**
     * An icon's frame, a frame having its own fill: the size of a floating button
     * (RetroGrid.floating), its icon a size up.
     */
    @Composable
    override fun FloatingButton(action: ButtonAction, onClick: () -> Unit) {
        Pressable(onClick = onClick) { pressed ->
            IconFrame(action.iconName, action.label(), buttonInk(action.defaultType(), true), retroGrid().floating, pressed, retroGridUp())
        }
    }

    @Composable
    override fun ActionButton(
        action: ButtonAction,
        display: ButtonDisplay,
        size: Size,
        type: ButtonType?,
        enabled: Boolean,
        requireConfirmation: Boolean,
        confirmMessage: String?,
        active: Boolean,
        icon: String?,
        onClick: () -> Unit
    ) {
        var confirming by rememberSaveable { mutableStateOf(false) }
        val buttonType = if (active) ButtonType.PRIMARY else type ?: action.defaultType()
        val ink = buttonInk(buttonType, enabled)
        val label = action.label()
        Pressable(onClick = { if (requireConfirmation) confirming = true else onClick() }, enabled = enabled) { pressed ->
            // Switched on, it stays pressed: the two tones swapped while what it opens lasts
            val down = pressed || active
            if (display == ButtonDisplay.ICON) {
                // An icon of a main action filled, as the other themes fill it: the frame's inside
                // in the dim ink, the icon in the ground's colour
                val filled = buttonType == ButtonType.PRIMARY && enabled && !active
                IconFrame((icon ?: action.iconName), label, if (filled) retroColors.panel.ground.srgb else ink, retroGrid().touch, down,
                    off = !enabled, filled = filled)
            } else {
                TouchRoom {
                    Framed(compact = true, minRows = touchRows, pressed = down, off = !enabled) { ButtonContent { Line(label, retroGrid().text, ink) } }
                }
            }
        }
        if (confirming && requireConfirmation) {
            Dialog(
                type = if (action == ButtonAction.DELETE) DialogType.DANGER else DialogType.CONFIRM,
                onConfirm = { confirming = false; onClick() },
                onCancel = { confirming = false },
                confirmEnabled = true
            ) {
                Text(confirmMessage ?: action.confirmMessage(), TextType.BODY, false, null)
            }
        }
    }

    /**
     * The mark of an icon that acts: a square in its icon's pixels' colour (the ink for a neutral
     * one), the symbol in the cream of the ground, on whole pixels — one drawing pixel per screen
     * pixel at least, the largest that holds in [size].
     */
    @Composable
    override fun ActionMark(action: ButtonAction, size: Dp, color: TagColor?) {
        val grid = retroGrid()
        val density = LocalDensity.current
        val unit = with(density) { (size.toPx() / RetroGrid.ICON).toInt().coerceAtLeast(1) }
        val side = with(density) { (RetroGrid.ICON * unit).toDp() }
        val fill = color?.takeIf { it != TagColor.GREY }?.let { retroColors.icon(it, retroSurface).srgb } ?: retroSurface.ink.srgb
        Image(
            painter = RetroIcons.painter(app.treelune.core.icons.Icons.named(action.iconName)),
            contentDescription = null,
            colorFilter = ColorFilter.tint(retroSurface.ground.srgb),
            // Over a background, a pixel of the surface around its fill, as around an icon
            modifier = (LocalRetroOnDecor.current?.let { Modifier.background(it).padding(with(density) { grid.scale.toDp() }) } ?: Modifier)
                .background(fill).padding(with(density) { grid.scale.toDp() }).size(side)
        )
    }

    /** A button's ink: off is dim, a destructive action the error's colour, a main one strong. */
    @Composable
    private fun buttonInk(type: ButtonType, enabled: Boolean): Color {
        val s = retroColors.panel
        return when {
            !enabled -> s.dim
            type == ButtonType.DANGER -> s.error
            type == ButtonType.PRIMARY -> s.strong
            else -> s.ink
        }.srgb
    }

    // =====================================
    // DISPLAY
    // =====================================

    /**
     * The register's size: a title stands out by the strong ink, a caption steps back by the thin
     * weight in the dim ink. Cartouche has no bold. A heading (a tile's or a section's name) and a
     * page's title (PageHeader) are a size up, one more screen pixel to each of their drawing pixels: still whole pixels,
     * though larger than the screen's others and off the cells.
     */
    @Composable
    override fun Text(text: AnnotatedString, type: TextType, fillMaxWidth: Boolean, textAlign: TextAlign?, maxLines: Int) {
        val grid = retroGrid()
        val s = retroSurface
        val override = LocalRetroInk.current
        val (style, ink) = when (type) {
            TextType.HEADING, TextType.SUBTITLE -> retroGridUp().text to (override ?: s.strong.srgb)
            TextType.TITLE, TextType.STRONG -> grid.text to (override ?: s.strong.srgb)
            TextType.BODY -> grid.text to (override ?: s.ink.srgb)
            TextType.CAPTION, TextType.LABEL -> grid.thin to (override ?: s.dim.srgb)
            TextType.ERROR -> grid.text to s.error.srgb
            TextType.WARNING -> grid.text to s.warning.srgb
        }
        Line(text, style, ink, if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier, textAlign, maxLines)
    }

    /**
     * Cartouche has no bold: a bold run is written in the strong ink, as STRONG is. Its italic is
     * its own, slanted on the pixel grid; there is none of the Thin, which no read text is in.
     */
    @Composable
    override fun emphasis(emphasis: Emphasis): SpanStyle = when (emphasis) {
        // Out of the captions' thin weight too: the regular one is the font's boldest
        Emphasis.BOLD -> SpanStyle(color = retroSurface.strong.srgb, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal)
        Emphasis.ITALIC -> SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
    }

    /** A band on the pixel grid, where a blur would be the only thing off it. */
    @Composable
    override fun hiddenPassage(ink: Color, size: Float): SpanStyle = hiddenBand(ink)

    /**
     * A card is a frame, a highlighted one keeping its tones swapped. A section's header is no
     * frame: its title on the screen's ground over a divider, so that the tiles are the only panels
     * and a heading never reads as a thing to touch; its buttons keep their own frames.
     */
    @Composable
    override fun Card(type: CardType, size: Size, highlight: Boolean, content: @Composable () -> Unit) {
        when (type) {
            CardType.SECTION_HEADER -> Column(modifier = Modifier.fillMaxWidth()) {
                content()
                Divider()
            }
            CardType.DEFAULT -> Framed(pressed = highlight) { content() }
        }
    }

    @Composable
    override fun StatusIndicator(color: Color, size: Dp) {
        Line(DOT_FILLED.toString(), retroGrid().text, color)
    }

    @Composable
    override fun statusColor(status: StatusColor): Color {
        val s = retroSurface
        return when (status) {
            StatusColor.SUCCESS -> s.success
            StatusColor.WARNING -> s.warning
            StatusColor.ERROR -> s.error
            StatusColor.INFO -> s.info
            StatusColor.MUTED -> s.muted
        }.srgb
    }

    /** A name on its colour, no border: three pixels each side, one above and under the box. */
    @Composable
    override fun Tag(text: String, color: TagColor, maxLines: Int) {
        val grid = retroGrid()
        val colors = retroColors
        Box(
            modifier = Modifier
                .background(colors.tag(color).srgb)
                .padding(start = grid.dp(3), end = grid.dp(2), top = grid.dp(1), bottom = grid.dp(1))
        ) {
            Line(text, grid.text, colors.tagText.srgb, maxLines = maxLines)
        }
    }

    /**
     * Gauge blocks on the grid: full cells filled, the last one by quarters, the rest the track.
     * In a readout's colour, the blocks in its drawing tone, which reads in a frame, the track a
     * pale share of it.
     */
    @Composable
    override fun Gauge(fraction: Float, color: TagColor?) {
        val grid = retroGrid()
        val s = retroSurface
        val strong = color?.let { retroColors.drawing(it).srgb }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val cells = (constraints.maxWidth / grid.cellPx).coerceAtLeast(1)
            GaugeBlocks(cells, fraction, strong ?: s.ink.srgb, strong?.copy(alpha = app.treelune.core.themes.GAUGE_PALE) ?: s.borderInner.srgb)
        }
    }

    @Composable
    // The regular weight, two pixels of stroke: in the thin one, a text on a box's screen of dots could not be read
    override fun drawingTextStyle(): TextStyle = retroGrid().text.copy(color = retroSurface.dim.srgb)

    /** The grid's factor: a drawing's pixel is the theme's own. */
    @Composable
    override fun drawingUnit(): Float = retroGrid().scale.toFloat()

    /**
     * In this theme's pixels, screens of dots and colours (RetroDrawing; a series keeping its
     * tag's hue whatever the hue shift, RetroColors.drawing).
     */
    @Composable
    override fun Drawing(drawing: app.treelune.core.drawing.Drawing, modifier: Modifier) {
        RetroDrawing.Draw(drawing, drawingTextStyle(), modifier)
    }

    /** The top edge of a frame across the width, both tones. */
        /** A part of a tile over its background set off its way: an icon by a pixel of contour on its own grid (Icon), a text on a square plate, as square as its frames. */
    @Composable
    override fun OnDecor(icon: Boolean, color: androidx.compose.ui.graphics.Color?, content: @Composable () -> Unit) =
        if (icon) CompositionLocalProvider(LocalRetroOnDecor provides app.treelune.core.themes.decorEdgeColor(color)) { content() }
        else app.treelune.core.themes.DecorPlate(app.treelune.core.themes.DecorStyle.SQUARE, icon, color, content = content)

    @Composable
    override fun Divider() {
        val grid = retroGrid()
        val s = retroSurface
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(grid.cells(1))) {
            val columns = constraints.maxWidth / grid.cellPx
            Line(dividerRow(columns, dark = false), grid.text, s.borderOuter.srgb, maxLines = 1)
            Line(dividerRow(columns, dark = true), grid.text, s.borderInner.srgb, maxLines = 1)
        }
    }

    /** A tile's rows parted as a console menu parts them, joined to the frame's side and to a column (RowRule). */
    @Composable
    override fun TileRule(start: app.treelune.core.themes.TileRuleEnd, end: app.treelune.core.themes.TileRuleEnd) {
        val s = retroSurface
        // A lifted tile's frame swaps its tones (Framed): its junctions with it
        val swapped = LocalRetroLifted.current
        RowRule(start, end, (if (swapped) s.borderInner else s.borderOuter).srgb, (if (swapped) s.borderOuter else s.borderInner).srgb)
    }

    /** A column of the frame's side between two rows, joined at its ends as a rule is (ColumnRule). */
    @Composable
    override fun TileColumnRule(joinsAbove: Boolean, endsOnFrame: Boolean) {
        val s = retroSurface
        // A lifted tile's frame swaps its tones (Framed): its junctions with it
        val swapped = LocalRetroLifted.current
        ColumnRule(joinsAbove, endsOnFrame, (if (swapped) s.borderInner else s.borderOuter).srgb, (if (swapped) s.borderOuter else s.borderInner).srgb)
    }

    @Composable
    override fun DragHandle() {
        // As wide as the grip, a cell above and under it: the text beside it keeps the width
        Box(modifier = Modifier.padding(vertical = retroGrid().cells(1))) {
            CompositionLocalProvider(LocalRetroInk provides retroSurface.dim.srgb) { NamedIcon("grip-vertical", null) }
        }
    }

    /** The grip on its own row of the grid: as high as the icon. */
    @Composable
    override fun DragBar() {
        CompositionLocalProvider(LocalRetroInk provides retroSurface.dim.srgb) { NamedIcon("grip-horizontal", null) }
    }

    /** Lifted, an item's frames swap their tones: no shadow, no scale, nothing between two pixels. */
    @Composable
    override fun ReorderItem(lifted: Boolean, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalRetroLifted provides lifted) { content() }
    }

    /**
     * A panel, as the snackbar's: its words side by side a finger's target tall, a cell apart and
     * without a frame each, going to a second line when they do not hold on one; a word pressed is
     * inverted, the ink filling its place and the word in the panel's ground.
     */
    @Composable
    override fun SelectionBar(actions: List<SelectionAction>) {
        val grid = retroGrid()
        val panel = retroColors.panel
        Framed {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(grid.steady(1))) {
                for (action in actions) {
                    Pressable(onClick = action.onClick) { pressed ->
                        Box(
                            modifier = Modifier
                                .heightIn(min = grid.cells(touchRows))
                                .background(if (pressed) panel.ink.srgb else Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            Line(action.label, grid.text, (if (pressed) panel.ground else panel.ink).srgb)
                        }
                    }
                }
            }
        }
    }

    override fun pictureTone(color: TagColor, mode: PaletteMode): Color = RetroPalettes.colors(mode, 0).drawing(color).srgb

    override fun pictureRaster(icon: app.treelune.core.icons.IconImage, picture: app.treelune.core.icons.Pixels, sizePx: Int): app.treelune.core.icons.Pixels =
        RetroIcons.picture(icon, picture, sizePx)

    override fun getTagColor(color: TagColor, mode: PaletteMode): Color = RetroPalettes.colors(mode, 0).tag(color).srgb

    // =====================================
    // FEEDBACK
    // =====================================


    @Composable
    override fun Snackbar(type: FeedbackType, message: String, action: String?, onAction: (() -> Unit)?) {
        val s = retroColors.panel
        val ink = when (type) {
            FeedbackType.SUCCESS -> s.success
            FeedbackType.ERROR -> s.error
            FeedbackType.WARNING -> s.warning
            FeedbackType.INFO -> s.ink
        }.srgb
        Framed(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(retroGrid().steady(1))) {
                Box(modifier = Modifier.weight(1f)) { Line(message, retroGrid().text, ink) }
                if (action != null && onAction != null) WordButton(action, onAction)
            }
        }
    }

    @Composable
    override fun ConfirmDialog(title: String, message: String, confirmText: String?, cancelText: String?, onConfirm: () -> Unit, onCancel: () -> Unit, onDismiss: () -> Unit) {
        val s = Strings.`for`(context = LocalContext.current)
        DialogFrame(onDismiss = onDismiss, actions = {
            WordButton(cancelText ?: s.shared("action_cancel"), onCancel)
            WordButton(confirmText ?: s.shared("action_confirm"), onConfirm, strong = true)
        }) {
            Text(title, TextType.TITLE, false, null)
            Text(message, TextType.BODY, false, null)
        }
    }

    // =====================================
    // SYSTEM
    // =====================================

    @Composable
    override fun LoadingIndicator(size: Size) = Dots()

    /** Any icon in the register's pixels (RetroIcons). */
    override fun iconRaster(icon: app.treelune.core.icons.IconImage, sizePx: Int): androidx.compose.ui.graphics.ImageBitmap = RetroIcons.raster(icon, sizePx)

    /**
     * The icon's box at a whole multiple, the nearest to the size asked for and at least one:
     * every pixel of the icon then covers whole pixels of the screen.
     */
    @Composable
    override fun Icon(icon: app.treelune.core.icons.IconImage, size: Dp, contentDescription: String?, tint: Color?, background: Color?) {
        val grid = retroGrid()
        val times = with(LocalDensity.current) { (size.toPx() / grid.px(RetroGrid.ICON)).roundToInt().coerceAtLeast(1) }
        val pixels = times * RetroGrid.ICON
        if (LocalRetroOnDecor.current != null && Contoured(icon, grid.dp(pixels), contentDescription, tint ?: LocalRetroInk.current ?: retroSurface.ink.srgb)) return
        Image(
            painter = RetroIcons.painter(icon),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(tint ?: LocalRetroInk.current ?: retroSurface.ink.srgb),
            modifier = Modifier.size(grid.dp(pixels)).let { m -> background?.let { m.background(it) } ?: m }
        )
    }

    /**
     * [icon] [side] wide over a tile's background (OnDecor), one pixel of contour in the surface's
     * colour, tinted by the thing's when its background asks for it, under its own: of an icon in one ink in [ink], of one in its own colours around its
     * whole shape, whatever edge it was drawn with. False, nothing drawn, for one that has none (a
     * smooth drawing in one ink, a file that does not read).
     */
    @Composable
    private fun Contoured(icon: app.treelune.core.icons.IconImage, side: Dp, contentDescription: String?, ink: Color): Boolean {
        val edge = LocalRetroOnDecor.current ?: return false
        val density = LocalDensity.current
        val sizePx = with(density) { side.roundToPx() }
        val mode = app.treelune.core.themes.CurrentTheme.paletteMode
        val picture = icon.picture != null
        val contour = androidx.compose.runtime.remember(icon, mode, sizePx) {
            when {
                picture -> RetroIcons.contour(icon, mode, sizePx)
                icon.restyle || icon.pixel != null -> RetroIcons.contour(icon).asImageBitmap()
                else -> null
            }
        } ?: return false
        Box(modifier = Modifier.size(side), contentAlignment = Alignment.Center) {
            Image(painter = androidx.compose.ui.graphics.painter.BitmapPainter(contour, filterQuality = androidx.compose.ui.graphics.FilterQuality.None), contentDescription = null,
                colorFilter = ColorFilter.tint(edge), modifier = Modifier.requiredSize(if (picture) with(density) { contour.width.toDp() } else side))
            Image(painter = RetroIcons.painter(icon), contentDescription = contentDescription, colorFilter = ColorFilter.tint(ink), modifier = Modifier.size(side))
        }
        return true
    }

    /** The icon's own pixels in its colour, which read on the surface it is drawn on; no badge, a frame in a frame. */
    @Composable
    override fun ItemIcon(icon: app.treelune.core.icons.IconImage, size: Dp, color: TagColor?) {
        Icon(icon, size, null, color?.takeIf { it != TagColor.GREY }?.let { retroColors.icon(it, retroSurface).srgb }, null)
    }

    /**
     * A small icon on its own whole number of screen pixels per pixel of its drawing
     * (RetroGrid.smallIconUnit), which may differ from the text's: the one place the register
     * leaves its single pixel size, so that a small icon stays smaller than a tile's at every
     * size step. [size] is not read: the unit follows the tile's icon on this screen.
     */
    @Composable
    override fun SmallItemIcon(icon: app.treelune.core.icons.IconImage, size: Dp, kind: app.treelune.core.themes.SmallIcon, color: TagColor?) {
        val grid = retroGrid()
        val density = LocalDensity.current
        // The tile's icon as GridLayout and UI.TileIcon size it, on a page's width: a readout may stand outside any grid
        val screenWidth = screenWidthPx()
        val pageWidth = screenWidth - 2 * grid.edgePx(screenWidth)
        val row = gridRowPx(gridCellPx(pageWidth))
        val tileIconPx = (row - with(density) { tileFrame(TileForm.ICONS).roundToPx() }) / 2f
        val zoneUnit = (tileIconPx / grid.px(RetroGrid.ICON)).roundToInt().coerceAtLeast(1) * grid.scale
        val side = with(density) { (RetroGrid.ICON * RetroGrid.smallIconUnit(kind, zoneUnit, grid.scale)).toDp() }
        val ink = color?.takeIf { it != TagColor.GREY }?.let { retroColors.icon(it, retroSurface).srgb } ?: LocalRetroInk.current ?: retroSurface.ink.srgb
        if (LocalRetroOnDecor.current != null && Contoured(icon, side, null, ink)) return
        Image(painter = RetroIcons.painter(icon), contentDescription = null, colorFilter = ColorFilter.tint(ink), modifier = Modifier.size(side))
    }

    @Composable
    override fun Dialog(type: DialogType, onConfirm: () -> Unit, onCancel: () -> Unit, confirmEnabled: Boolean, content: @Composable () -> Unit) {
        val s = Strings.`for`(context = LocalContext.current)
        val cancel = s.shared("action_cancel")
        val (confirmText, cancelText) = when (type) {
            DialogType.CONFIGURE, DialogType.CONFIRM -> s.shared("action_confirm") to cancel
            DialogType.CREATE -> s.shared("action_create") to cancel
            DialogType.EDIT -> s.shared("action_save") to cancel
            DialogType.DANGER -> s.shared("action_delete") to cancel
            DialogType.SELECTION -> null to cancel
            DialogType.INFO -> s.shared("action_ok") to null
        }
        DialogFrame(onDismiss = onCancel, actions = {
            if (cancelText != null) WordButton(cancelText, onCancel)
            if (confirmText != null) WordButton(confirmText, onConfirm, strong = true, danger = type == DialogType.DANGER, enabled = confirmEnabled)
        }) {
            Box(modifier = Modifier.scrollEndSound()) { content() }
        }
    }

    /** A month of days on the grid, arrows between months; the day chosen is lit. */
    @Composable
    override fun DatePicker(selectedDate: String, today: LocalDate, onDateSelected: (String) -> Unit, onDismiss: () -> Unit) {
        // "" means nothing chosen yet, and the picker opens on the caller's today by contract
        val initial = DateUtils.parseDisplayDate(selectedDate) ?: today
        var chosen by remember { mutableStateOf(initial) }
        var month by remember { mutableStateOf(YearMonth.from(initial)) }
        val locale = Locale.getDefault()
        val grid = retroGrid()
        val s = Strings.`for`(context = LocalContext.current)
        val panel = retroColors.panel

        DialogFrame(onDismiss = onDismiss, actions = {
            WordButton(s.shared("action_cancel"), onDismiss)
            WordButton(s.shared("action_ok"), {
                onDateSelected(DateUtils.formatDisplayDate(chosen))
                onDismiss()
            }, strong = true)
        }) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                GlyphButton(ARROW_LEFT) { month = month.minusMonths(1) }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Line(month.month.getDisplayName(DateTextStyle.FULL_STANDALONE, locale) + " " + month.year, grid.text, panel.strong.srgb)
                }
                GlyphButton(ARROW_RIGHT) { month = month.plusMonths(1) }
            }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                // Seven columns of whole cells, as wide as the frame allows
                val per = (constraints.maxWidth / grid.cellPx / 7).coerceAtLeast(2)
                val first = DateUtils.weekStart()
                val days = (0 until 7).map { first.plus(it.toLong()) }
                Column {
                    Row { days.forEach { day -> DayCell(per) { Line(day.getDisplayName(DateTextStyle.NARROW_STANDALONE, locale), grid.thin, panel.dim.srgb) } } }
                    val lead = ((month.atDay(1).dayOfWeek.value - first.value) + 7) % 7
                    val cells = lead + month.lengthOfMonth()
                    (0 until (cells + 6) / 7).forEach { week ->
                        Row {
                            (0 until 7).forEach { column ->
                                val n = week * 7 + column - lead + 1
                                if (n < 1 || n > month.lengthOfMonth()) DayCell(per) {}
                                else {
                                    val date = month.atDay(n)
                                    val lit = date == chosen
                                    DayCell(per, onClick = { chosen = date }, lit = lit) {
                                        Line(n.toString(), grid.text, if (lit || date == today) panel.strong.srgb else panel.ink.srgb)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Two counters, hours and minutes, between − and + buttons of a fixed width. */
    @Composable
    override fun TimePicker(selectedTime: String, onTimeSelected: (String) -> Unit, onDismiss: () -> Unit) {
        // "" means nothing chosen yet, and the picker opens on now by contract
        val (h, m) = DateUtils.parseTime(selectedTime)
            ?: ZonedDateTime.now(AppConfigManager.getDateTimeConfig().getZoneId()).let { it.hour to it.minute }
        var hour by remember { mutableIntStateOf(h) }
        var minute by remember { mutableIntStateOf(m) }
        val s = Strings.`for`(context = LocalContext.current)
        DialogFrame(onDismiss = onDismiss, actions = {
            WordButton(s.shared("action_cancel"), onDismiss)
            WordButton(s.shared("action_ok"), {
                onTimeSelected(String.format(Locale.ROOT, "%02d:%02d", hour, minute))
                onDismiss()
            }, strong = true)
        }) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Counter(hour, 24) { hour = it }
                Line(":", retroGrid().text, retroColors.panel.strong.srgb)
                Counter(minute, 60) { minute = it }
            }
        }
    }

    // =====================================
    // CONTAINERS
    // =====================================

    /**
     * The screen's ground, its content a whole number of cells wide and centred: what the width
     * leaves past the last whole cell is shared in two margins, the only ones the screen has, and
     * whatever fills the width lines up on them. The toasts show over its bottom.
     */
    @Composable
    override fun FullScreen(content: @Composable () -> Unit) {
        val grid = retroGrid()
        // The width past whole cells, as the two side margins, in whole drawing pixels. Laid out
        // rather than read from BoxWithConstraints, whose content is composed apart: the app's
        // screens, moved in when the theme changes (MainActivity), would not follow the theme there
        Box(modifier = Modifier.fillMaxSize().background(retroColors.screen.ground.srgb).layout { measurable, constraints ->
            val margin = (constraints.maxWidth % grid.cellPx) / 2 / grid.scale * grid.scale
            val placeable = measurable.measure(constraints.copy(
                minWidth = (constraints.minWidth - 2 * margin).coerceAtLeast(0),
                maxWidth = constraints.maxWidth - 2 * margin
            ))
            layout(constraints.maxWidth, placeable.height) { placeable.place(margin, 0) }
        }) {
            CompositionLocalProvider(LocalRetroSurface provides RetroSurface.SCREEN, LocalRetroInk provides null) {
                content()
            }
        }
    }

    /**
     * A textured page's motif over its whole ground, in a whole tone of the screen's ground, the
     * cells repeated from the page's corner, which FullScreen sets on the grid of cells.
     */
    @Composable
    override fun PageGround(texture: app.treelune.core.themes.ItemTexture?, content: @Composable () -> Unit) {
        val brush = app.treelune.core.themes.rememberTextureBrush(texture, retroColors.screen.ground.srgb, textureStyle())
        Box(modifier = Modifier.fillMaxSize().texture(brush, androidx.compose.ui.graphics.RectangleShape)) { content() }
    }

    /** A row on the screen's ground across the width, closed by a divider. */
    @Composable
    override fun HeaderBar(content: @Composable RowScope.() -> Unit) {
        val grid = retroGrid()
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = grid.dp(RetroGrid.BORDER)),
                horizontalArrangement = Arrangement.spacedBy(grid.steady(1)),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
            Divider()
        }
    }

    @Composable
    override fun ZoneCardContainer(texture: app.treelune.core.themes.ItemTexture?, color: TagColor?, seed: String, onClick: () -> Unit, onLongClick: () -> Unit, content: @Composable () -> Unit) =
        Tile(texture, onClick, onLongClick, content)

    /**
     * A dot of six pixels in the info colour, ringed by a pixel of the ground it stands on: at the
     * corner of a frame, the ring cuts the frame's line, which the dot would otherwise melt into.
     */
    @Composable
    override fun WaitingMark() {
        val grid = retroGrid()
        Box(modifier = Modifier.background(retroSurface.ground.srgb).padding(grid.dp(1))) {
            Box(modifier = Modifier.size(grid.dp(6)).background(retroSurface.info.srgb))
        }
    }

    /**
     * A cell of the grid in edit mode: a dotted outline, one pixel lit in two, around the cell;
     * its dots on the screen's checker (RetroChecker), where a tile aside lets them through.
     */
    @Composable
    override fun GridCell() {
        val grid = retroGrid()
        val dots = retroColors.screen.borderInner.srgb
        var corner by remember { mutableStateOf(Offset.Zero) }
        Box(
            modifier = Modifier.fillMaxSize()
                .onPlaced { corner = it.positionInRoot() }
                .drawBehind {
                    val p = grid.scale.toFloat()
                    val left = RetroChecker.pixel(corner.x, grid.scale)
                    val top = RetroChecker.pixel(corner.y, grid.scale)
                    val dot = GeometrySize(p, p)
                    RetroChecker.cellDots((size.width / p).toInt(), (size.height / p).toInt(), left, top).forEach { (x, y) ->
                        drawRect(dots, Offset(x * p, y * p), dot)
                    }
                }
        )
    }

    /**
     * A tile aside, while another is moved, on one pixel in two (RetroChecker): the cells under it
     * show on the others, never a blend (pixel-ui). The chosen one stands whole among them.
     */
    @Composable
    override fun GridTile(state: GridTileState, content: @Composable () -> Unit) {
        val scale = retroGrid().scale
        val aside = state == GridTileState.ASIDE
        val holes = remember(scale) { checkerHoles(scale) }
        var corner by remember { mutableStateOf(Offset.Zero) }
        Box(
            modifier = Modifier
                .onPlaced { corner = it.positionInRoot() }
                .graphicsLayer { compositingStrategy = if (aside) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                .drawWithContent {
                    drawContent()
                    if (!aside) return@drawWithContent
                    val p = scale.toFloat()
                    val shift = RetroChecker.shift(RetroChecker.pixel(corner.x, scale), RetroChecker.pixel(corner.y, scale)) * p
                    translate(left = shift) {
                        drawRect(holes, topLeft = Offset(-shift, 0f), size = GeometrySize(size.width + shift, size.height), blendMode = BlendMode.DstOut)
                    }
                }
        ) { content() }
    }

    /**
     * The open pixels of the checker, two by two pixels of [scale] repeated, open at the top left
     * and the bottom right: cut out of a tile aside.
     */
    private fun checkerHoles(scale: Int): ShaderBrush {
        val side = scale * 2
        val bitmap = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until side) for (x in 0 until side) {
            if (RetroChecker.open(x / scale, y / scale)) bitmap.setPixel(x, y, android.graphics.Color.BLACK)
        }
        return ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }

    /** The font's triangle in the warning colour: something is running. */
    @Composable
    override fun RunningMark() {
        Line(PLAY.toString(), retroGrid().text, retroSurface.warning.srgb)
    }

    @Composable
    override fun ToolCardContainer(form: TileForm, texture: app.treelune.core.themes.ItemTexture?, color: TagColor?, seed: String, onClick: () -> Unit, onLongClick: () -> Unit, content: @Composable () -> Unit) =
        Tile(texture, onClick, onLongClick, content)

    /** A tile: a frame filling the cells the grid gives it, its motif inside; its content a cell in from the frame's edge. */
    @Composable
    private fun Tile(texture: app.treelune.core.themes.ItemTexture?, onClick: () -> Unit, onLongClick: () -> Unit, content: @Composable () -> Unit) {
        val brush = app.treelune.core.themes.rememberTextureBrush(texture, retroColors.panel.ground.srgb, textureStyle())
        Pressable(onClick = onClick, onLongClick = onLongClick, modifier = Modifier.fillMaxSize()) { pressed ->
            Framed(modifier = Modifier.fillMaxSize(), pressed = pressed, fillContent = true, texture = brush) { content() }
        }
    }

    /**
     * How the motifs are laid (docs/THEMES.md, « What a theme is in the app »): a cell's unit is a drawing pixel,
     * never smoothed, every cell of whole pixels (TextureCellsTest); an ICON motif's icon in its own
     * pixels, an icon's box, ten pixels around it.
     */
    @Composable
    private fun textureStyle(): app.treelune.core.themes.TextureStyle =
        app.treelune.core.themes.TextureStyle(unitPx = retroGrid().scale.toFloat(), pixel = true, iconUnits = RetroGrid.ICON, iconGapUnits = 10)

    @Composable
    override fun PageHeader(
        title: String,
        subtitle: String?,
        icon: String?,
        iconColor: app.treelune.core.themes.TagColor?,
        appMark: Boolean
    ) {
        val grid = retroGrid()
        // Across the width
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The page's icon and title a size up, as a heading is (HEADING)
            val up = retroGridUp()
            Row(horizontalArrangement = Arrangement.spacedBy(grid.steady(1)), verticalAlignment = Alignment.CenterVertically) {
                // The app's mark in its own pixels and colours (app-mark.txt), in an icon's box
                if (appMark) Image(painter = painterResource(app.treelune.R.drawable.app_mark_retro), contentDescription = null, modifier = Modifier.size(up.dp(RetroGrid.ICON)))
                else icon?.let { NamedIcon(it, null, up, iconColor?.takeIf { color -> color != TagColor.GREY }?.let { color -> retroColors.icon(color, retroSurface).srgb }) }
                Line(title, up.text, LocalRetroInk.current ?: retroSurface.strong.srgb, align = TextAlign.Center, maxLines = 2)
            }
            subtitle?.let { Text(it, TextType.CAPTION, false, TextAlign.Center) }
        }
    }

    // =====================================
    // FORMS
    // =====================================

    /** The thin weight in the dim ink; a field that must be answered says so by an asterisk. */
    @Composable
    override fun LabelText(label: String, required: Boolean) {
        if (label.isBlank()) return
        Line(if (required) "$label *" else label, retroGrid().thin, retroSurface.dim.srgb)
    }

    /** A frame on the page's ground, the label above, the label again inside while it is empty. */
    @Composable
    override fun FormField(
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
    ) {
        val grid = retroGrid()
        val s = retroSurface
        Column(verticalArrangement = Arrangement.spacedBy(grid.dp(3))) {
            if (labelAbove) LabelLine(label, required, labelActions)
            if (readonly) {
                val shown = value.text.ifBlank { Strings.`for`(context = LocalContext.current).shared("label_no_value") }
                Box(modifier = if (onClick != null) Modifier.combinedClickable(onClick = onClick) else Modifier) {
                    Text(shown, TextType.BODY, false, null)
                }
            } else {
                val isPassword = fieldType == FieldType.PASSWORD
                var revealed by remember { mutableStateOf(false) }
                Framed(modifier = Modifier.fillMaxWidth(), input = true, compact = true, minRows = touchRows) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            value = value,
                            onValueChange = onChange,
                            readOnly = state == ComponentState.READONLY,
                            enabled = state != ComponentState.DISABLED,
                            textStyle = grid.text.copy(color = (if (state == ComponentState.ERROR) s.error else s.ink).srgb),
                            cursorBrush = SolidColor(s.strong.srgb),
                            keyboardOptions = FieldInput.keyboardOptions(fieldType),
                            visualTransformation = if (isPassword && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
                            modifier = Modifier
                                .weight(1f)
                                .let { m -> fieldModifier.focusRequester?.let { m.focusRequester(it) } ?: m }
                                .let { m -> fieldModifier.onFocusChanged?.let { m.onFocusChanged(it) } ?: m },
                            decorationBox = { inner ->
                                Box {
                                    if (value.text.isEmpty()) Line(label, grid.thin, s.dim.srgb, maxLines = 1)
                                    inner()
                                }
                            }
                        )
                        if (isPassword) {
                            Box(modifier = Modifier.combinedClickable(onClick = { revealed = !revealed })) {
                                CompositionLocalProvider(LocalRetroInk provides s.dim.srgb) { NamedIcon(if (revealed) "eye-off" else "eye", null) }
                            }
                        }
                    }
                }
            }
        }
    }

    /** The choice shown in an input's frame, an arrow at its end; the options in a window. */
    @Composable
    override fun FormSelection(label: String, options: List<String>, sections: List<String?>, icons: List<app.treelune.core.themes.OptionIcon?>, selected: Int?, shown: String, onSelect: (Int) -> Unit, required: Boolean) {
        var open by remember { mutableStateOf(false) }
        val grid = retroGrid()
        val s = retroSurface
        // An option's icon, as its item's is drawn, a cell before its name
        @Composable
        fun OptionIconOf(index: Int?) {
            val icon = index?.let { icons.getOrNull(it) } ?: return
            Box(modifier = Modifier.padding(end = grid.steady(1))) {
                app.treelune.core.ui.UI.ItemIcon(icon.name, icon.color, grid.dp(RetroGrid.ICON))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(grid.dp(3))) {
            FieldLabel(label, required)
            Pressable(onClick = { open = true }) { pressed ->
                Framed(modifier = Modifier.fillMaxWidth(), input = true, compact = true, minRows = touchRows, pressed = pressed) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OptionIconOf(selected)
                        Box(modifier = Modifier.weight(1f)) { Line(shown, grid.text, s.ink.srgb, maxLines = 1) }
                        Line(ARROW_DOWN.toString(), grid.text, s.dim.srgb)
                    }
                }
            }
        }
        if (open) {
            DialogFrame(onDismiss = { open = false }, actions = {}) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    val panel = retroColors.panel
                    options.forEachIndexed { index, option ->
                        // A section's title above its first option, in the dim ink, not chosen
                        val section = sections.getOrNull(index)
                        if (section != null && section != sections.getOrNull(index - 1)) {
                            Box(modifier = Modifier.fillMaxWidth().padding(top = grid.steady(1)), contentAlignment = Alignment.CenterStart) {
                                Line(section, grid.text, panel.dim.srgb)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = grid.cells(grid.touch))
                                .combinedClickable(onClick = { onSelect(index); open = false }),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OptionIconOf(index)
                            Line(option, grid.text, (if (index == selected) panel.strong else panel.ink).srgb)
                        }
                    }
                }
            }
        }
    }

    /** Symbols of the font, no frame: the check between brackets, or the brackets empty. */
    @Composable
    override fun Checkbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String?) {
        val grid = retroGrid()
        val s = retroSurface
        Pressable(onClick = { onCheckedChange(!checked) }) {
            Row(
                modifier = Modifier.heightIn(min = grid.cells(grid.touch)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(grid.steady(1))
            ) {
                Line(if (checked) "[$CHECK]" else "[ ]", grid.text, (if (checked) s.strong else s.dim).srgb)
                label?.let { Line(it, grid.text, s.ink.srgb) }
            }
        }
    }

    /**
     * The label across, a square frame a touch wide at the end: empty when off, Lucide's check in
     * the strong ink when on. The icon buttons' frame (IconFrame).
     */
    @Composable
    override fun Switch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String) {
        val grid = retroGrid()
        val s = retroSurface
        Pressable(onClick = { onCheckedChange(!checked) }, modifier = Modifier.fillMaxWidth()) { pressed ->
            Row(modifier = Modifier.fillMaxWidth().heightIn(min = grid.cells(grid.touch)), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) { Line(label, grid.text, s.ink.srgb) }
                if (checked) IconFrame("check", null, s.strong.srgb, touchRows, pressed)
                else Framed(modifier = Modifier.size(grid.cells(touchRows)), pressed = pressed) { }
            }
        }
    }

    /** The tab shown in a frame, the others plain in the dim ink. */
    @Composable
    override fun Tabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        val grid = retroGrid()
        val s = retroSurface
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { index, label ->
                Pressable(onClick = { onSelect(index) }) { pressed ->
                    TouchRoom {
                        if (index == selected) {
                            Framed(compact = true, minRows = touchRows, pressed = pressed) { Line(label, grid.text, retroColors.panel.strong.srgb) }
                        } else {
                            Box(modifier = Modifier.height(grid.cells(touchRows)).padding(horizontal = grid.cells(1)), contentAlignment = Alignment.Center) {
                                Line(label, grid.thin, s.dim.srgb)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Two buttons: the chosen one a frame filled with the dim ink, its word in the ground's colour; the other on the page in the dim. */
    @Composable
    override fun BooleanField(
        label: String,
        value: Boolean?,
        onValueChange: (Boolean?) -> Unit,
        trueLabel: String,
        falseLabel: String,
        required: Boolean,
        emptiable: Boolean,
        compact: Boolean
    ) {
        val grid = retroGrid()
        Column(verticalArrangement = Arrangement.spacedBy(grid.dp(3))) {
            if (label.isNotBlank()) FieldLabel(label, required)
            Row(
                modifier = if (compact) Modifier else Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(grid.steady(1))
            ) {
                listOf(true to trueLabel, false to falseLabel).forEach { (answer, text) ->
                    val chosen = value == answer
                    Pressable(
                        onClick = { if (value != answer) onValueChange(answer) else if (emptiable) onValueChange(null) },
                        modifier = if (compact) Modifier else Modifier.weight(1f)
                    ) { pressed ->
                        val fill = if (compact) Modifier else Modifier.fillMaxWidth()
                        Framed(modifier = fill, input = !chosen, compact = true, minRows = touchRows, pressed = pressed, filled = chosen) {
                            Box(modifier = fill, contentAlignment = Alignment.Center) {
                                Line(text, if (chosen) grid.text else grid.thin, (if (chosen) retroColors.panel.ground else retroSurface.dim).srgb)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Gauge blocks across the width, a touch or a drag anywhere on them answering the stop under
     * the finger; no answer yet shows the track alone and "—".
     */
    @Composable
    override fun HueSlider(value: Int, shifts: IntRange, onValueChange: (Int) -> Unit) {
        val grid = retroGrid()
        val s = retroSurface
        val mode = CurrentTheme.paletteMode
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // A block per cell inside a frame of one pixel, each the palette's hue at the shift
            // under its middle
            val cells = ((constraints.maxWidth - grid.px(2)) / grid.cellPx).coerceAtLeast(1)
            val colors = remember(mode, shifts, cells) {
                List(cells) { i ->
                    val shift = shifts.first + ((i + 0.5f) / cells * (shifts.last - shifts.first)).roundToInt()
                    RetroPalettes.colors(mode, shift).hueSample.srgb
                }
            }
            val chosen = (app.treelune.core.ui.RangePick.fractionOf(value, shifts) * cells).toInt().coerceAtMost(cells - 1)
            // The thumb's frame overhangs the track by two pixels: the track stands two pixels down
            Box(modifier = Modifier.horizontalPick { onValueChange(app.treelune.core.ui.RangePick.valueAt(it, shifts)) }) {
                Row(
                    modifier = Modifier
                        .offset { IntOffset(0, grid.px(2)) }
                        .border(grid.dp(1), s.ink.srgb)
                        .padding(grid.dp(1))
                ) {
                    colors.forEach { Box(modifier = Modifier.size(grid.cells(1)).background(it)) }
                }
                // The thumb: two pixels of ink round the chosen block, past the track's frame
                Box(
                    modifier = Modifier
                        .offset { IntOffset(grid.px(RetroGrid.CELL * chosen - 1), 0) }
                        .size(width = grid.dp(RetroGrid.CELL + 4), height = grid.dp(RetroGrid.CELL + 6))
                        .padding(vertical = grid.dp(1))
                        .border(grid.dp(2), s.ink.srgb)
                )
            }
        }
    }

    @Composable
    override fun SliderField(
        label: String,
        value: Double?,
        onValueChange: (Double?) -> Unit,
        min: Double,
        max: Double,
        step: Double,
        minLabel: String,
        maxLabel: String,
        required: Boolean,
        showValue: Boolean
    ) {
        val grid = retroGrid()
        val s = retroSurface
        val strings = Strings.`for`(context = LocalContext.current)
        val lastStop = SliderSteps.lastStop(min, max, step)
        val decimals = SliderSteps.decimals(min, step)
        val marks = remember(min, lastStop, step) { SliderSteps.marks(min, lastStop, step) }
        Column(verticalArrangement = Arrangement.spacedBy(grid.dp(3))) {
            FieldLabel(label, required)
            if (showValue) Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(grid.steady(1), Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Line(value?.let { String.format(Locale.getDefault(), "%.${decimals}f", it) } ?: "—", grid.text, (if (value != null) s.strong else s.dim).srgb)
                if (value != null && !required) WordButton(strings.shared("action_clear"), { onValueChange(null) })
            }
            // The gestures below are installed once: they call the latest onValueChange, which
            // writes into the settings as they are now, not as they were when the slider was drawn
            val latest by androidx.compose.runtime.rememberUpdatedState(onValueChange)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val width = constraints.maxWidth.toFloat()
                val cells = (constraints.maxWidth / grid.cellPx).coerceAtLeast(1)
                fun answer(x: Float) {
                    latest(SliderSteps.at(x, (cells * grid.cellPx).toFloat(), grid.cellPx.toFloat(), min, lastStop, step))
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = grid.cells(grid.touch))
                        .pointerInput(min, lastStop, step, width) { detectTapGestures { answer(it.x) } }
                        .pointerInput(min, lastStop, step, width) { detectHorizontalDragGestures { change, _ -> answer(change.position.x) } },
                    contentAlignment = Alignment.CenterStart
                ) {
                    val fraction = value?.let { ((it - min) / (lastStop - min)).toFloat() } ?: 0f
                    GaugeBlocks(cells, fraction, s.ink.srgb, s.borderInner.srgb)
                    // The marks of its stops, three pixels wide, a cell high, on whole pixels under the
                    // handle's middle: what says it is a scale before it is answered
                    val room = cells * grid.cellPx - grid.px(RetroGrid.CELL)
                    marks.forEach { mark ->
                        val left = (mark * room / grid.px(1)).roundToInt() + (RetroGrid.CELL - MARK_WIDTH) / 2
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(grid.px(left), 0) }
                                .size(width = grid.dp(MARK_WIDTH), height = grid.cells(1))
                                .background((if (value != null && mark <= fraction + SCALE_ROUNDING) s.ink else s.borderInner).srgb)
                        )
                    }
                    // The handle, what says the gauge is dragged: a block two cells high round the
                    // ground's colour, whole at both ends of the track; none without an answer
                    if (value != null) {
                        val left = (fraction.coerceIn(0f, 1f) * room / grid.px(1)).roundToInt()
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(grid.px(left), 0) }
                                .size(width = grid.cells(1), height = grid.cells(2))
                                .background(s.ground.srgb)
                                .border(grid.dp(2), s.ink.srgb)
                        )
                    }
                }
            }
            if (minLabel.isNotEmpty() || maxLabel.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Line(minLabel, grid.thin, s.dim.srgb)
                    Line(maxLabel, grid.thin, s.dim.srgb)
                }
            }
        }
    }

    // =====================================
    // PALETTES
    // =====================================

    /** For what Material still draws at the app's root: the palette's colours under its names. */
    override fun getColorScheme(mode: PaletteMode, hueShift: Int): ColorScheme {
        val c = RetroPalettes.colors(mode, hueShift)
        val dark = mode == PaletteMode.DARK
        val screen = c.screen
        val panel = c.panel
        return if (dark) darkColorScheme(
            primary = screen.strong.srgb, onPrimary = screen.ground.srgb,
            secondary = screen.ink.srgb, onSecondary = screen.ground.srgb,
            tertiary = screen.warning.srgb, onTertiary = screen.ground.srgb,
            background = screen.ground.srgb, onBackground = screen.ink.srgb,
            surface = screen.ground.srgb, onSurface = screen.ink.srgb,
            surfaceVariant = panel.ground.srgb, onSurfaceVariant = panel.ink.srgb,
            error = screen.error.srgb, onError = screen.ground.srgb,
            outline = screen.borderInner.srgb, outlineVariant = screen.borderInner.srgb
        ) else lightColorScheme(
            primary = screen.strong.srgb, onPrimary = screen.ground.srgb,
            secondary = screen.ink.srgb, onSecondary = screen.ground.srgb,
            tertiary = screen.warning.srgb, onTertiary = screen.ground.srgb,
            background = screen.ground.srgb, onBackground = screen.ink.srgb,
            surface = screen.ground.srgb, onSurface = screen.ink.srgb,
            surfaceVariant = panel.ground.srgb, onSurfaceVariant = panel.ink.srgb,
            error = screen.error.srgb, onError = screen.ground.srgb,
            outline = screen.borderInner.srgb, outlineVariant = screen.borderInner.srgb
        )
    }

    // =====================================
    // AI
    // =====================================

    @Composable
    override fun AIThinkingIndicator() {
        Box(modifier = Modifier.fillMaxWidth().padding(retroGrid().steady(1)), contentAlignment = Alignment.Center) { Dots() }
    }

    /** A message is a frame; the system's stays on the page, an input's frame rather than a panel. */
    @Composable
    override fun MessageBubble(sender: MessageSender, content: @Composable () -> Unit) {
        Framed(input = sender == MessageSender.SYSTEM) { content() }
    }

    /** A frame whose tones stay swapped, to draw the eye: the title, the content, the actions. */
    @Composable
    override fun InteractionCard(title: String, content: @Composable ColumnScope.() -> Unit, actions: (@Composable () -> Unit)?) {
        val grid = retroGrid()
        Framed(modifier = Modifier.fillMaxWidth(), pressed = true) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(grid.steady(1))) {
                Text(title, TextType.TITLE, true, TextAlign.Center)
                content()
                if (actions != null) app.treelune.core.ui.components.ButtonRow(align = Alignment.CenterHorizontally, mainLast = true, content = actions)
            }
        }
    }

    // =====================================
    // PIECES
    // =====================================

    /**
     * A text in one style and colour, cut with an ellipsis past [maxLines]. It goes to the line at
     * spaces; a word wider than its line, which the font's wide letters make frequent in a narrow
     * column, is split between syllables with a hyphen, by the system's rules for the language.
     */
    @Composable
    private fun Line(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, align: TextAlign? = null, maxLines: Int = Int.MAX_VALUE) =
        Line(AnnotatedString(text), style, color, modifier, align, maxLines)

    /** The same, its runs keeping their emphasis. */
    @Composable
    private fun Line(text: AnnotatedString, style: TextStyle, color: Color, modifier: Modifier = Modifier, align: TextAlign? = null, maxLines: Int = Int.MAX_VALUE) {
        app.treelune.core.markup.ui.MarkedText(
            text = text,
            modifier = modifier,
            style = style.copy(
                color = color,
                textAlign = align ?: TextAlign.Unspecified,
                hyphens = androidx.compose.ui.text.style.Hyphens.Auto,
                lineBreak = androidx.compose.ui.text.style.LineBreak.Paragraph
            ),
            overflow = TextOverflow.Ellipsis,
            maxLines = maxLines
        )
    }

    /** Something touched, told whether a finger is down on it. No ripple: the frame shows it. */
    @Composable
    private fun Pressable(
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        onLongClick: (() -> Unit)? = null,
        enabled: Boolean = true,
        content: @Composable (pressed: Boolean) -> Unit
    ) {
        val source = remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        Box(modifier = modifier.combinedClickable(interactionSource = source, indication = null, enabled = enabled, onLongClick = onLongClick, onClick = onClick)) {
            content(pressed)
        }
    }

    /**
     * A button's word, a field's line, a yes or no: a frame as tall as a finger's target
     * (RetroGrid.touch), its line centred in it.
     */
    private val touchRows: Int
        @Composable get() = retroGrid().touch

    /** A button's content in its frame: filling (LocalButtonFill), the frame takes the width it is given, the content centred. */
    @Composable
    private fun ButtonContent(content: @Composable () -> Unit) {
        if (LocalButtonFill.current) Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { content() }
        else content()
    }

    /** A target a finger can take: at least a finger's target tall, the frame centred in the empty rows. */
    @Composable
    private fun TouchRoom(content: @Composable () -> Unit) {
        Box(modifier = Modifier.heightIn(min = retroGrid().cells(touchRows)), contentAlignment = Alignment.Center) { content() }
    }

    /** An icon in a square frame [side] cells wide, centred; the icon drawn at [grid]'s scale. */
    @Composable
    private fun IconFrame(name: String, description: String?, ink: Color, side: Int, pressed: Boolean, grid: RetroGrid = retroGrid(), off: Boolean = false, filled: Boolean = false,
                          fillColor: Color? = null) {
        Framed(modifier = Modifier.size(retroGrid().cells(side)), pressed = pressed, off = off, filled = filled, fillColor = fillColor) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalRetroInk provides ink) { NamedIcon(name, description, grid) }
            }
        }
    }

    /** A framed word that acts. */
    @Composable
    private fun WordButton(text: String, onClick: () -> Unit, strong: Boolean = false, danger: Boolean = false, enabled: Boolean = true) {
        val panel = retroColors.panel
        val ink = when {
            !enabled -> panel.dim
            danger -> panel.error
            strong -> panel.strong
            else -> panel.ink
        }.srgb
        Pressable(onClick = onClick, enabled = enabled) { pressed ->
            TouchRoom { Framed(compact = true, minRows = touchRows, pressed = pressed, off = !enabled) { Line(text, retroGrid().text, ink) } }
        }
    }

    /** A framed glyph of the font that acts: an arrow, a minus, a plus. A square, a finger's target wide. */
    @Composable
    private fun GlyphButton(glyph: Char, onClick: () -> Unit) {
        val grid = retroGrid()
        Pressable(onClick = onClick) { pressed ->
            Framed(modifier = Modifier.size(grid.cells(grid.touch)), pressed = pressed) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Line(glyph.toString(), grid.text, retroColors.panel.ink.srgb)
                }
            }
        }
    }

    /** An icon by name, in the register's icon box. */
    @Composable
    private fun NamedIcon(name: String, description: String?, grid: RetroGrid = retroGrid(), tint: Color? = null) {
        val icon = app.treelune.core.icons.Icons.named(name)
        // Its box once, at [grid]'s scale: drawn here rather than by Icon, which counts in the screen's grid
        Image(
            painter = RetroIcons.painter(icon),
            contentDescription = description,
            colorFilter = ColorFilter.tint(tint ?: LocalRetroInk.current ?: retroSurface.ink.srgb),
            modifier = Modifier.size(grid.dp(RetroGrid.ICON))
        )
    }

    /** [cells] gauge blocks, filled to [fraction] by quarters of a cell. */
    @Composable
    private fun GaugeBlocks(cells: Int, fraction: Float, fill: Color, track: Color) {
        val grid = retroGrid()
        val quarters = (fraction.coerceIn(0f, 1f) * cells * 4).roundToInt()
        val filled = buildString {
            repeat(quarters / 4) { append(GAUGE[3]) }
            if (quarters % 4 != 0) append(GAUGE[quarters % 4 - 1])
        }
        Box {
            Line(GAUGE[3].toString().repeat(cells), grid.text, track, maxLines = 1)
            Line(filled, grid.text, fill, maxLines = 1)
        }
    }

    /** Three dots lit one after the other, by jumps. */
    @Composable
    private fun Dots() {
        var lit by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(DOT_STEP_MS)
                lit = (lit + 1) % 3
            }
        }
        val s = retroSurface
        val text: AnnotatedString = buildAnnotatedString {
            repeat(3) { i ->
                withStyle(SpanStyle(color = (if (i == lit) s.strong else s.dim).srgb)) { append(DOT_FILLED) }
                if (i < 2) append(' ')
            }
        }
        BasicText(text = text, style = retroGrid().text)
    }

    /** A window over the screen: a frame across, its content, its actions under it. */
    @Composable
    private fun DialogFrame(onDismiss: () -> Unit, actions: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
        val grid = retroGrid()
        app.treelune.core.ui.components.FloatingDialog(onDismissRequest = onDismiss, margin = spacing(Spacing.EDGE)) {
            Framed(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(grid.steady(1))) {
                    Column(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(grid.steady(1)), content = content)
                    app.treelune.core.ui.components.ButtonRow(align = Alignment.End, mainLast = true, content = actions)
                }
            }
        }
    }

    /** A day's cell in the month: [per] cells wide, lit by a fill when chosen. */
    @Composable
    private fun DayCell(per: Int, onClick: (() -> Unit)? = null, lit: Boolean = false, content: @Composable () -> Unit) {
        val grid = retroGrid()
        Box(
            modifier = Modifier
                .width(grid.cells(per)).height(grid.cells(2))
                .let { if (lit) it.background(retroColors.panel.borderInner.srgb) else it }
                .let { m -> onClick?.let { m.combinedClickable(onClick = it) } ?: m },
            contentAlignment = Alignment.Center
        ) { content() }
    }

    /** A number between − and +, wrapping round at [modulo]. */
    @Composable
    private fun Counter(value: Int, modulo: Int, onChange: (Int) -> Unit) {
        val grid = retroGrid()
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(MINUS) { onChange((value + modulo - 1) % modulo) }
            Box(modifier = Modifier.width(grid.cells(4)), contentAlignment = Alignment.Center) {
                Line(String.format(Locale.ROOT, "%02d", value), grid.text, retroColors.panel.strong.srgb)
            }
            GlyphButton('+') { onChange((value + 1) % modulo) }
        }
    }


    private const val THEME_ID = "retro"
    private const val DOT_STEP_MS = 300L

    /** The width of a scale's mark, in the font's pixels: odd as the cell, to stand under the handle's middle. */
    private const val MARK_WIDTH = 3

    // Cartouche's interface symbols (cartouche-font, private area U+E010–U+E028)
    private const val PLAY = ''
    private val GAUGE = charArrayOf('', '', '', '')
    private const val ARROW_LEFT = ''
    private const val ARROW_RIGHT = ''
    private const val ARROW_DOWN = ''
    private const val CHECK = ''
    private const val DOT_FILLED = ''
    private const val MINUS = '−'
}

/** An ink a container imposes on what it holds (a disabled button's dim, a destructive one's error). */
internal val LocalRetroInk = compositionLocalOf<Color?> { null }

/** Whether the item holding these frames is lifted (a reorder in progress). */
internal val LocalRetroLifted = compositionLocalOf { false }


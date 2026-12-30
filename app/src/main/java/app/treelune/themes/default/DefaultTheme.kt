package app.treelune.themes.default

import app.treelune.core.background.ui.tileGroundBack
import app.treelune.core.background.ui.tileGroundFront
import app.treelune.core.themes.texture
import app.treelune.core.ui.components.LocalButtonFill
import app.treelune.core.ui.sound.scrollEndSound

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import app.treelune.core.ui.horizontalPick
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import app.treelune.core.themes.SelectionAction
import app.treelune.core.themes.ThemeContract
import app.treelune.core.themes.PaletteMode
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.Size
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.FieldType
import app.treelune.core.ui.FieldModifier
import app.treelune.core.ui.TextType
import app.treelune.core.ui.Emphasis
import app.treelune.core.ui.CardType
import app.treelune.core.ui.FeedbackType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.DialogType
import app.treelune.core.look.TileForm
import app.treelune.core.ui.confirmMessage
import app.treelune.core.ui.defaultType
import app.treelune.core.ui.label
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.DateUtils
import app.treelune.core.tools.BaseSchemas
import java.time.Instant
import java.util.Calendar

/**
 * DefaultTheme - Default ThemeContract implementation
 *
 * Modern theme based on Material 3 with our semantic types
 * ONLY VISUAL components (themed)
 *
 * LAYOUTS: use Compose Row/Column/Box/Spacer directly
 */
@OptIn(ExperimentalFoundationApi::class)
object DefaultTheme : ThemeContract {

    override fun name(context: android.content.Context): String =
        app.treelune.core.strings.Strings.`for`(context = context, theme = "default").theme("name")
    override val hueShifts = true

    /** A quarter of the width, the grid growing no wider than 480 dp. */
    @Composable
    override fun gridCellPx(availableWidthPx: Int): Int =
        minOf(availableWidthPx, with(androidx.compose.ui.platform.LocalDensity.current) { 480.dp.roundToPx() }) / 4

    /** Square cells. */
    @Composable
    override fun gridRowPx(cellPx: Int): Int = cellPx

    /** None: a tile keeps its gap inside its cells (tileFrame). */
    @Composable
    override fun gridColumnGapPx(): Int = 0

    /** None, as between columns. */
    @Composable
    override fun gridRowGapPx(): Int = 0

    /** Silent: the default theme has no sounds. */
    override fun sound(signal: app.treelune.core.ui.sound.UISignal): Int? = null

    /** A tile's name centered in the width its icon leaves. */
    override fun tileNameAlign(): TextAlign = TextAlign.Center

    /** 4 outside the card, between tiles, and the card's padding above and under its content (ToolCardContainer). */
    @Composable
    override fun tileFrame(form: TileForm): Dp = 4.dp + tilePadding(form)

    /** Above and under the content: little on one row, which holds an icon and a text under it. */
    private fun tilePadding(form: TileForm): Dp = if (form == TileForm.TEXT) 12.dp else 4.dp

    /** At the content's sides. */
    private fun tileSidePadding(form: TileForm): Dp = when (form) {
        TileForm.ICONS -> 4.dp
        TileForm.MINIMAL -> 8.dp
        TileForm.ROW, TileForm.TEXT -> 12.dp
    }

    /** The card's padding around its content (ZoneCardContainer). */
    @Composable
    override fun zoneTileInsets(): androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(12.dp)

    @Composable
    override fun spacing(spacing: app.treelune.core.ui.Spacing): Dp = when (spacing) {
        app.treelune.core.ui.Spacing.XS -> 4.dp
        app.treelune.core.ui.Spacing.S -> 8.dp
        app.treelune.core.ui.Spacing.M -> 12.dp
        app.treelune.core.ui.Spacing.L -> 16.dp
        app.treelune.core.ui.Spacing.XL -> 24.dp
        app.treelune.core.ui.Spacing.EDGE -> 8.dp
    }


    // =====================================
    // PALETTE SYSTEM IMPLEMENTATION
    // =====================================
    
    /** The schemes turned so far, by mode and hue shift: a shift is chosen by dragging a slider. */
    private val turnedSchemes = java.util.concurrent.ConcurrentHashMap<Pair<PaletteMode, Int>, ColorScheme>()

    /**
     * The theme's colours in [mode], every role but the states' (the warning's tertiary, the
     * error) turned [hueShift] degrees round the hue circle, their lightness and chroma kept.
     */
    override fun getColorScheme(mode: PaletteMode, hueShift: Int): ColorScheme {
        val base = baseScheme(mode)
        if (hueShift % 360 == 0) return base
        return turnedSchemes.getOrPut(mode to hueShift) {
            val shift = hueShift.toFloat()
            fun r(c: Color) = app.treelune.core.themes.Oklch.rotate(c, shift)
            base.copy(
                primary = r(base.primary), onPrimary = r(base.onPrimary),
                primaryContainer = r(base.primaryContainer), onPrimaryContainer = r(base.onPrimaryContainer),
                inversePrimary = r(base.inversePrimary),
                secondary = r(base.secondary), onSecondary = r(base.onSecondary),
                secondaryContainer = r(base.secondaryContainer), onSecondaryContainer = r(base.onSecondaryContainer),
                background = r(base.background), onBackground = r(base.onBackground),
                surface = r(base.surface), onSurface = r(base.onSurface),
                surfaceVariant = r(base.surfaceVariant), onSurfaceVariant = r(base.onSurfaceVariant),
                surfaceTint = r(base.surfaceTint),
                inverseSurface = r(base.inverseSurface), inverseOnSurface = r(base.inverseOnSurface),
                outline = r(base.outline), outlineVariant = r(base.outlineVariant), scrim = r(base.scrim),
                surfaceBright = r(base.surfaceBright), surfaceDim = r(base.surfaceDim),
                surfaceContainer = r(base.surfaceContainer), surfaceContainerHigh = r(base.surfaceContainerHigh),
                surfaceContainerHighest = r(base.surfaceContainerHighest), surfaceContainerLow = r(base.surfaceContainerLow),
                surfaceContainerLowest = r(base.surfaceContainerLowest)
            )
        }
    }

    /** The theme's own colours in [mode]. */
    private fun baseScheme(mode: PaletteMode): ColorScheme {
        return when (mode) {
            // One hue, the main blue's (about 222°): every grey a blue grey, white tiles on a pale
            // blue ground, set apart by their colour (1.1), never tinted by elevation; the main
            // colours dark enough for white on them, and for an icon alone on a tile (4.5 and over)
            PaletteMode.LIGHT -> lightColorScheme(
                primary = Color(0xFF4A68AE),        // Deep periwinkle (5.4 on white)
                onPrimary = Color(0xFFFFFFFF),      // White
                secondary = Color(0xFF5C6E91),      // Slate blue (5.1 on white)
                onSecondary = Color(0xFFFFFFFF),    // White
                tertiary = Color(0xFFF5A47A),       // Soft orange (warning)
                onTertiary = Color(0xFF4A2E1A),     // Dark brown
                surface = Color(0xFFFFFFFF),        // White: the tiles
                onSurface = Color(0xFF2B303B),      // Dark blue grey
                surfaceVariant = Color(0xFFE2E8F2), // Pale blue grey
                onSurfaceVariant = Color(0xFF4C5466), // Mid blue grey
                surfaceTint = Color(0xFFFFFFFF),    // No elevation tint: a tile stays white
                background = Color(0xFFF1F4F9),     // Very pale blue: the ground
                onBackground = Color(0xFF2B303B),   // Dark blue grey
                error = Color(0xFFB04545),          // Deep red (5.6 on white)
                onError = Color(0xFFFFFFFF),        // White
                outline = Color(0xFFA8B2C5),        // Blue grey
                outlineVariant = Color(0xFFD4DBE7), // Light blue grey
                // Every other role named too: left out, Material fills it with its own violets
                // (a chosen segment, a menu, a dialog, a date picker)
                primaryContainer = Color(0xFFDCE4F5),
                onPrimaryContainer = Color(0xFF1C2B4D),
                secondaryContainer = Color(0xFFDDE3EE),
                onSecondaryContainer = Color(0xFF222B3C),
                tertiaryContainer = Color(0xFFFFDCC8),
                onTertiaryContainer = Color(0xFF4A2E1A),
                errorContainer = Color(0xFFF6DADA),
                onErrorContainer = Color(0xFF5A1C1C),
                inverseSurface = Color(0xFF2B303B),
                inverseOnSurface = Color(0xFFEEF1F6),
                inversePrimary = Color(0xFFAFC4F0),
                surfaceBright = Color(0xFFFFFFFF),
                surfaceDim = Color(0xFFDCE1EA),
                surfaceContainerLowest = Color(0xFFFFFFFF),
                surfaceContainerLow = Color(0xFFF7F9FC),
                surfaceContainer = Color(0xFFF1F4F9),
                surfaceContainerHigh = Color(0xFFEBEFF5),
                surfaceContainerHighest = Color(0xFFE2E8F2)
            )
            PaletteMode.DARK -> darkColorScheme(
                primary = Color(0xFF9BB8E8),        // Bleu ciel doux mais vif
                onPrimary = Color(0xFF1B2A3F),      // Bleu marine profond
                secondary = Color(0xFFC9A8D8),      // Mauve lumineux (accent décoratif)
                onSecondary = Color(0xFF2E1F3A),    // Violet très foncé
                tertiary = Color(0xFFFFB88C),       // Orange lumineux (warning)
                onTertiary = Color(0xFF3F2A1A),     // Brun très foncé
                surface = Color(0xFF282433),        // Violet grisé foncé
                onSurface = Color(0xFFE8E2EE),      // Lavande très pâle
                surfaceVariant = Color(0xFF3D3848), // Violet moyen
                onSurfaceVariant = Color(0xFFD5CBDF), // Lavande claire
                background = Color(0xFF1E1B26),     // Violet foncé profond
                onBackground = Color(0xFFE8E2EE),   // Lavande très pâle
                error = Color(0xFFE88888),          // Rouge saumon vif
                onError = Color(0xFF2D1A1A),        // Rouge très foncé
                outline = Color(0xFF6B6178),        // Mauve grisé
                outlineVariant = Color(0xFF433E4D)  // Violet foncé
            )
        }
    }

    // =====================================
    // THEME SHAPE CONSTANTS
    // =====================================
    private val ButtonTextShape = RoundedCornerShape(2.dp)
    private val ButtonIconShape = RoundedCornerShape(2.dp)
    private val CardShape = RectangleShape
    
    // =====================================
    // LAYOUTS: USE COMPOSE DIRECTLY
    // =====================================
    // Row(..), Column(..), Box(..), Spacer(..) + modifiers Compose
    // NO implementation - direct access for maximum flexibility
    
    // =====================================
    // INTERACTIVE
    // =====================================
    
    // Button configuration by size
    private data class ButtonConfig(
        val minWidth: Dp,
        val minHeight: Dp,
        val padding: PaddingValues,
        val shape: Shape,
        val containerColor: Color,
        val contentColor: Color,
        val border: BorderStroke?
    )
    
    /**
     * The look of a button of [type] at [size]. The main one is a frame in the main colour, its
     * word in that colour: filled, it outweighed the icons beside it. [filled] fills it, for a
     * button switched on.
     */
    private fun getButtonConfig(size: Size, type: ButtonType, filled: Boolean = false): ButtonConfig {
        val (containerColor, contentColor, border) = when (type) {
            ButtonType.PRIMARY -> if (filled) Triple(
                CurrentTheme.getCurrentColorScheme().primary,
                CurrentTheme.getCurrentColorScheme().onPrimary,
                null
            ) else Triple(
                Color.Transparent,
                CurrentTheme.getCurrentColorScheme().primary,
                BorderStroke(1.dp, CurrentTheme.getCurrentColorScheme().primary)
            )
            ButtonType.SECONDARY -> Triple(
                CurrentTheme.getCurrentColorScheme().secondary,
                CurrentTheme.getCurrentColorScheme().onSecondary,
                null
            )
            ButtonType.TERTIARY -> Triple(
                CurrentTheme.getCurrentColorScheme().tertiary,
                CurrentTheme.getCurrentColorScheme().onTertiary,
                null
            )
            ButtonType.DANGER -> Triple(
                CurrentTheme.getCurrentColorScheme().errorContainer,
                CurrentTheme.getCurrentColorScheme().onErrorContainer,
                null
            )
            ButtonType.DEFAULT -> Triple(
                CurrentTheme.getCurrentColorScheme().surfaceVariant,
                CurrentTheme.getCurrentColorScheme().onSurfaceVariant,
                null
            )
        }
        
        return when (size) {
            Size.XS -> ButtonConfig(
                minWidth = 30.dp,
                minHeight = 30.dp,
                padding = PaddingValues(4.dp),
                shape = ButtonIconShape,
                containerColor = containerColor,
                contentColor = contentColor,
                border = border
            )
            Size.S -> ButtonConfig(
                minWidth = 36.dp,
                minHeight = 36.dp,
                padding = PaddingValues(6.dp),
                shape = ButtonIconShape,
                containerColor = containerColor,
                contentColor = contentColor,
                border = border
            )
            Size.M -> ButtonConfig(
                minWidth = 48.dp,
                minHeight = 40.dp,
                padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                shape = ButtonTextShape,
                containerColor = containerColor,
                contentColor = contentColor,
                border = border
            )
            Size.L -> ButtonConfig(
                minWidth = 64.dp,
                minHeight = 48.dp,
                padding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                shape = ButtonTextShape,
                containerColor = containerColor,
                contentColor = contentColor,
                border = border
            )
            Size.XL -> ButtonConfig(
                minWidth = 80.dp,
                minHeight = 56.dp,
                padding = PaddingValues(horizontal = 32.dp, vertical = 16.dp),
                shape = ButtonTextShape,
                containerColor = containerColor,
                contentColor = contentColor,
                border = border
            )
            Size.XXL -> ButtonConfig(
                minWidth = 96.dp,
                minHeight = 64.dp,
                padding = PaddingValues(horizontal = 40.dp, vertical = 20.dp),
                shape = ButtonTextShape,
                containerColor = containerColor,
                contentColor = contentColor,
                border = border
            )
        }
    }

    @Composable
    override fun Button(
        type: ButtonType,
        size: Size,
        state: ComponentState,
        onClick: () -> Unit,
        content: @Composable () -> Unit
    ) {
        val isEnabled = when (state) {
            ComponentState.NORMAL, ComponentState.SUCCESS -> true
            ComponentState.DISABLED, ComponentState.ERROR, ComponentState.READONLY -> false
        }
        
        DrawButton(getButtonConfig(size, type), isEnabled, onClick, content)
    }

    /** A button drawn as [config] says; its texts take its content colour (LocalDefaultInk). */
    @Composable
    private fun DrawButton(config: ButtonConfig, isEnabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
        val ink = if (isEnabled) config.contentColor else CurrentTheme.getCurrentColorScheme().onSurfaceVariant
        Surface(
            color = if (isEnabled) config.containerColor else CurrentTheme.getCurrentColorScheme().surfaceVariant,
            contentColor = ink,
            shape = config.shape,
            border = if (isEnabled) config.border else null,
            modifier = Modifier
                .defaultMinSize(minWidth = config.minWidth, minHeight = config.minHeight)
                .clickable(enabled = isEnabled) {
                    if (isEnabled) onClick()
                }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                // Filling (LocalButtonFill), the button takes the width it is given
                modifier = Modifier.let { if (LocalButtonFill.current) it.fillMaxWidth() else it }.padding(config.padding)
            ) {
                CompositionLocalProvider(LocalDefaultInk provides ink) { content() }
            }
        }
    }
    
    /** Material's floating button, in the main colour. */
    @Composable
    override fun FloatingButton(action: ButtonAction, onClick: () -> Unit) {
        val context = LocalContext.current
        val icon = app.treelune.core.icons.Icons.named(action.iconName)
        val scheme = CurrentTheme.getCurrentColorScheme()
        androidx.compose.material3.FloatingActionButton(onClick = onClick, containerColor = scheme.primary, contentColor = scheme.onPrimary) {
            Icon(painter = app.treelune.core.icons.Icons.painter(icon), contentDescription = action.label(), modifier = Modifier.size(getButtonIconSize(Size.L)))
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
        // État du dialogue de confirmation
        var showConfirmDialog by rememberSaveable { mutableStateOf(false) }
        
        // Determine default type based on action; switched on, it is filled with the main color
        val buttonType = if (active) ButtonType.PRIMARY else type ?: action.defaultType()
        
        // Determine state based on enabled
        val state = if (enabled) ComponentState.NORMAL else ComponentState.DISABLED
        
        val press = {
            if (requireConfirmation) {
                showConfirmDialog = true
            } else {
                onClick()
            }
        }
        // An icon alone has no fill: its colour says its kind, and the screen's content keeps the
        // eye. Switched on, or a main action, it is filled, the main colour saying so.
        val main = active || (display == ButtonDisplay.ICON && buttonType == ButtonType.PRIMARY)
        val bare = display == ButtonDisplay.ICON && !main
        val buttonContent: @Composable () -> Unit = {
            if (display == ButtonDisplay.ICON) {
                // Every action's icon is in the index (ButtonAction's test), so a missing
                // drawable is a broken build, not a case to draw around.
                val context = LocalContext.current
                val iconResource = app.treelune.core.icons.Icons.named((icon ?: action.iconName))
                // No tint given: the icon takes the button's content colour, as its text would
                Icon(
                    painter = app.treelune.core.icons.Icons.painter(iconResource),
                    contentDescription = action.label(),
                    modifier = Modifier.size(getButtonIconSize(size))
                )
            } else {
                // The text of every labelled button, as one composed by hand: only the colour tells their kind
                Text(action.label(), TextType.LABEL, false, null)
            }
        }
        val waitable: @Composable () -> Unit = { app.treelune.core.ui.Waitable { buttonContent() } }
        when {
            bare -> BareButton(buttonType, size, enabled, press, waitable)
            main -> DrawButton(getButtonConfig(size, ButtonType.PRIMARY, filled = true), enabled, press, waitable)
            else -> Button(type = buttonType, size = size, state = state, onClick = press, content = waitable)
        }
        
        // Dialogue de confirmation automatique
        if (showConfirmDialog && requireConfirmation) {
            // Use DANGER dialog only for destructive actions (DELETE)
            val dialogType = when (action) {
                ButtonAction.DELETE -> DialogType.DANGER
                else -> DialogType.CONFIRM
            }

            Dialog(
                type = dialogType,
                onConfirm = {
                    showConfirmDialog = false
                    onClick()  // Execute action after confirmation
                },
                onCancel = {
                    showConfirmDialog = false
                },
                confirmEnabled = true
            ) {
                androidx.compose.material3.Text(
                    confirmMessage ?: action.confirmMessage(),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
    
    /** The size of an action's icon in a button of [size]. */
    /**
     * A button without a fill, at [size]'s button size: its content in the colour of [type] (the
     * error colour for a danger), dimmed when disabled.
     */
    @Composable
    private fun BareButton(type: ButtonType, size: Size, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
        val config = getButtonConfig(size, type)
        val scheme = CurrentTheme.getCurrentColorScheme()
        val ink = when (type) {
            ButtonType.PRIMARY -> scheme.primary
            ButtonType.SECONDARY -> scheme.secondary
            ButtonType.TERTIARY -> scheme.tertiary
            ButtonType.DANGER -> scheme.error
            ButtonType.DEFAULT -> scheme.onSurfaceVariant
        }
        val shown = if (enabled) ink else scheme.onSurface.copy(alpha = 0.38f)
        Surface(
            color = Color.Transparent,
            contentColor = shown,
            shape = config.shape,
            modifier = Modifier
                .defaultMinSize(minWidth = config.minWidth, minHeight = config.minHeight)
                .clickable(enabled = enabled) { onClick() }
        ) {
            // Its colour to the theme's text inside, as the other buttons give theirs
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(config.padding)) {
                CompositionLocalProvider(LocalDefaultInk provides shown) { content() }
            }
        }
    }

    private fun getButtonIconSize(size: Size): Dp = when (size) {
        Size.XS -> 16.dp
        Size.S, Size.M -> 20.dp
        Size.L -> 24.dp
        Size.XL -> 28.dp
        Size.XXL -> 32.dp
    }

    @Composable
    private fun TextField(
        fieldType: FieldType,
        state: ComponentState,
        value: TextFieldValue,
        onChange: (TextFieldValue) -> Unit,
        placeholder: String?,
        fieldModifier: FieldModifier
    ) {
        val isError = state == ComponentState.ERROR
        val isReadOnly = state == ComponentState.READONLY
        
        // The keyboard comes from the field type (FieldInput); its length is counted by UI.FormField
        val keyboardOptions = app.treelune.core.ui.FieldInput.keyboardOptions(fieldType)

        // A password is masked, and shown while the eye is on
        val isPassword = fieldType == FieldType.PASSWORD
        var revealed by remember { mutableStateOf(false) }

        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            placeholder = placeholder?.let { { androidx.compose.material3.Text(it) } },
            isError = isError,
            readOnly = isReadOnly,
            enabled = state != ComponentState.DISABLED,
            keyboardOptions = keyboardOptions,
            visualTransformation = if (isPassword && !revealed) androidx.compose.ui.text.input.PasswordVisualTransformation()
                else androidx.compose.ui.text.input.VisualTransformation.None,
            trailingIcon = if (isPassword) {
                {
                    androidx.compose.material3.IconButton(onClick = { revealed = !revealed }) {
                        Icon(
                            painter = app.treelune.core.icons.Icons.painter(app.treelune.core.icons.Icons.named(if (revealed) "eye-off" else "eye")),
                            contentDescription = null,
                            tint = CurrentTheme.getCurrentColorScheme().onSurface
                        )
                    }
                }
            } else null,
            modifier = Modifier
                .fillMaxWidth()
                .let { mod ->
                    fieldModifier.focusRequester?.let { focusReq -> mod.focusRequester(focusReq) } ?: mod
                }
                .let { mod ->
                    fieldModifier.onFocusChanged?.let { callback -> mod.onFocusChanged(callback) } ?: mod
                }
        )
    }
    
    // =====================================
    // DISPLAY
    // =====================================
    
    /** The system font's bold and italic. */
    @Composable
    override fun emphasis(emphasis: Emphasis): androidx.compose.ui.text.SpanStyle = when (emphasis) {
        Emphasis.BOLD -> androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Emphasis.ITALIC -> androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
    }

    @Composable
    override fun Text(
        text: androidx.compose.ui.text.AnnotatedString,
        type: TextType,
        fillMaxWidth: Boolean,
        textAlign: TextAlign?,
        maxLines: Int
    ) {
        val style = when (type) {
            TextType.TITLE -> MaterialTheme.typography.headlineMedium
            TextType.SUBTITLE -> MaterialTheme.typography.headlineSmall
            TextType.HEADING -> MaterialTheme.typography.titleMedium
            TextType.BODY -> MaterialTheme.typography.bodyMedium
            TextType.STRONG -> MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            TextType.CAPTION -> MaterialTheme.typography.bodySmall
            TextType.LABEL -> MaterialTheme.typography.labelMedium
            TextType.ERROR -> MaterialTheme.typography.bodyMedium
            TextType.WARNING -> MaterialTheme.typography.bodyMedium
        }
        
        val color = when (type) {
            TextType.ERROR -> CurrentTheme.getCurrentColorScheme().error
            TextType.WARNING -> CurrentTheme.getCurrentColorScheme().primary // Pas de warning dans M3, utilise primary
            // Inside a button, its content colour: the dark ink on its main colour was unreadable
            else -> LocalDefaultInk.current ?: CurrentTheme.getCurrentColorScheme().onSurface
        }
        
        // Construction du modifier
        val textModifier = if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier
        
        app.treelune.core.markup.ui.MarkedText(
            text = text,
            style = style.copy(color = color, textAlign = textAlign ?: TextAlign.Unspecified),
            modifier = textModifier,
            maxLines = maxLines,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
    
    /**
     * A card on its own fill, raised. A section's header is no card: its title on the screen's
     * ground over a divider, so that the tiles under it are the only cards, as in the retro theme.
     */
    @Composable
    override fun Card(
        type: CardType,
        size: Size,
        highlight: Boolean,
        content: @Composable () -> Unit
    ) {
        if (type == CardType.SECTION_HEADER) {
            Column(modifier = Modifier.fillMaxWidth()) {
                CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides CurrentTheme.getCurrentColorScheme().onBackground) {
                    content()
                }
                HorizontalDivider(color = CurrentTheme.getCurrentColorScheme().outline)
            }
            return
        }

        val elevation = when (size) {
            Size.XS, Size.S -> CardDefaults.cardElevation(defaultElevation = 2.dp)
            Size.M -> CardDefaults.cardElevation(defaultElevation = 4.dp)
            Size.L, Size.XL, Size.XXL -> CardDefaults.cardElevation(defaultElevation = 8.dp)
        }

        val border = if (highlight) {
            BorderStroke(2.dp, CurrentTheme.getCurrentColorScheme().primary)
        } else {
            null
        }

        val colors = CardDefaults.cardColors(
            containerColor = CurrentTheme.getCurrentColorScheme().surface,
            contentColor = CurrentTheme.getCurrentColorScheme().onSurface
        )

        androidx.compose.material3.Card(
            elevation = elevation,
            shape = CardShape,
            border = border,
            colors = colors,
            content = { content() }
        )
    }

    @Composable
    override fun StatusIndicator(
        color: Color,
        size: Dp
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .background(color = color, shape = CircleShape)
        )
    }

    @Composable
    override fun statusColor(status: app.treelune.core.ui.StatusColor): Color {
        val scheme = CurrentTheme.getCurrentColorScheme()
        return when (status) {
            app.treelune.core.ui.StatusColor.SUCCESS -> scheme.primary
            app.treelune.core.ui.StatusColor.WARNING -> scheme.tertiary
            app.treelune.core.ui.StatusColor.ERROR -> scheme.error
            app.treelune.core.ui.StatusColor.INFO -> scheme.secondary
            app.treelune.core.ui.StatusColor.MUTED -> scheme.outline
        }
    }

    /** A Material surface: the background, and the content color Material's components inside read. */
    @Composable
    override fun FullScreen(content: @Composable () -> Unit) {
        androidx.compose.material3.Surface(modifier = Modifier.fillMaxSize(), color = CurrentTheme.getCurrentColorScheme().surface) {
            content()
        }
    }

    /** A textured page's motif over its whole ground, on the screen's surface as FullScreen paints it. */
    @Composable
    override fun PageGround(texture: app.treelune.core.themes.ItemTexture?, content: @Composable () -> Unit) {
        val surface = CurrentTheme.getCurrentColorScheme().surface
        val brush = app.treelune.core.themes.rememberTextureBrush(texture, surface, textureStyle())
        Box(modifier = Modifier.fillMaxSize().texture(brush, androidx.compose.ui.graphics.RectangleShape)) { content() }
    }

    @Composable
    override fun HeaderBar(content: @Composable RowScope.() -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CurrentTheme.getCurrentColorScheme().surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }

    @Composable
    override fun Tag(
        text: String,
        color: app.treelune.core.themes.TagColor,
        maxLines: Int
    ) {
        Box(
            modifier = Modifier
                .background(
                    color = getTagColor(color, app.treelune.core.themes.CurrentTheme.paletteMode),
                    shape = RoundedCornerShape(50)
                )
                .padding(horizontal = 10.dp, vertical = 2.dp)
        ) {
            // Dark text on every tag: the tag colors are soft enough in both palettes to carry it
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = TagTextColor,
                maxLines = maxLines,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }

    /**
     * A rounded bar in the primary colour on the surface's variant; in a colour, the strong tone
     * an item's icon takes of it (its deep tone in the light palette, the tag itself in the dark).
     */
    @Composable
    override fun Gauge(fraction: Float, color: app.treelune.core.themes.TagColor?) {
        val mode = app.treelune.core.themes.CurrentTheme.paletteMode
        val strong = color?.let { if (mode == PaletteMode.DARK) getTagColor(it, mode) else itemIconDeepTone(it, mode) }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            color = strong ?: MaterialTheme.colorScheme.primary,
            trackColor = strong?.copy(alpha = app.treelune.core.themes.GAUGE_PALE) ?: MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
        )
    }

    @Composable
    override fun drawingTextStyle(): androidx.compose.ui.text.TextStyle =
        MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)

    @Composable
    override fun drawingUnit(): Float = 1f

    @Composable
    override fun Drawing(drawing: app.treelune.core.drawing.Drawing, modifier: Modifier) {
        val dark = app.treelune.core.themes.CurrentTheme.isDark
        DefaultDrawing.Draw(drawing, drawingTextStyle(), dark, modifier)
    }

        /** A part of a tile over its background set off its way: its icon already stands on a full pill; a text on a rounded plate. */
    @Composable
    override fun OnDecor(icon: Boolean, color: androidx.compose.ui.graphics.Color?, content: @Composable () -> Unit) =
        app.treelune.core.themes.DecorPlate(app.treelune.core.themes.DecorStyle.ROUND, icon, color, bareIcon = true, content = content)

    @Composable
    override fun Divider() {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }

    @Composable
    override fun DragHandle() {
        val context = LocalContext.current
        val iconResource = app.treelune.core.icons.Icons.named("grip-vertical")
        // As wide as the grip, a finger's height: the text beside it keeps the width
        Icon(
            painter = app.treelune.core.icons.Icons.painter(iconResource),
            contentDescription = null,
            modifier = Modifier
                .padding(vertical = 14.dp)
                .size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    @Composable
    override fun DragBar() {
        val context = LocalContext.current
        val iconResource = app.treelune.core.icons.Icons.named("grip-horizontal")
        Icon(
            painter = app.treelune.core.icons.Icons.painter(iconResource),
            contentDescription = null,
            modifier = Modifier.padding(vertical = 2.dp).size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    @Composable
    override fun ReorderItem(lifted: Boolean, content: @Composable () -> Unit) {
        val elevation by animateDpAsState(if (lifted) 8.dp else 0.dp, label = "reorder_elevation")
        Box(
            modifier = Modifier.graphicsLayer {
                shadowElevation = elevation.toPx()
                shape = RoundedCornerShape(12.dp)
                clip = false
                val scale = if (lifted) 1.02f else 1f
                scaleX = scale
                scaleY = scale
            }
        ) {
            content()
        }
    }

    /**
     * Android's bar in the theme's colours: a raised surface, its actions text buttons in the main
     * colour, going to a second line rather than hiding some behind a menu.
     */
    @Composable
    override fun SelectionBar(actions: List<SelectionAction>) {
        val scheme = CurrentTheme.getCurrentColorScheme()
        androidx.compose.material3.Surface(
            shape = RoundedCornerShape(8.dp),
            color = scheme.surfaceContainerHigh,
            shadowElevation = 6.dp
        ) {
            androidx.compose.foundation.layout.FlowRow(modifier = Modifier.padding(horizontal = 4.dp)) {
                for (action in actions) {
                    TextButton(onClick = action.onClick, shape = ButtonTextShape, modifier = Modifier.heightIn(min = 48.dp)) {
                        androidx.compose.material3.Text(action.label, color = scheme.primary)
                    }
                }
            }
        }
    }

    override fun pictureTone(color: app.treelune.core.themes.TagColor, mode: PaletteMode): Color = DefaultDrawing.color(color, mode == PaletteMode.DARK)

    override fun getTagColor(color: app.treelune.core.themes.TagColor, mode: PaletteMode): Color {
        val dark = mode == PaletteMode.DARK
        return when (color) {
            app.treelune.core.themes.TagColor.RED -> if (dark) Color(0xFFE39A9A) else Color(0xFFF4B9B9)
            app.treelune.core.themes.TagColor.ORANGE -> if (dark) Color(0xFFEFB48C) else Color(0xFFF9CDAE)
            app.treelune.core.themes.TagColor.YELLOW -> if (dark) Color(0xFFE6D48A) else Color(0xFFF5E8AE)
            app.treelune.core.themes.TagColor.LIME -> if (dark) Color(0xFFC3D680) else Color(0xFFDDEBAF)
            app.treelune.core.themes.TagColor.GREEN -> if (dark) Color(0xFFA6CF9C) else Color(0xFFC6E3BE)
            app.treelune.core.themes.TagColor.TEAL -> if (dark) Color(0xFF8FCBC4) else Color(0xFFB5E0DA)
            app.treelune.core.themes.TagColor.SKY -> if (dark) Color(0xFF92C8E6) else Color(0xFFBFE2F5)
            app.treelune.core.themes.TagColor.BLUE -> if (dark) Color(0xFF9BB8E8) else Color(0xFFBCD0F2)
            app.treelune.core.themes.TagColor.PURPLE -> if (dark) Color(0xFFC0A6DA) else Color(0xFFD8C6EA)
            app.treelune.core.themes.TagColor.PINK -> if (dark) Color(0xFFE3A3C6) else Color(0xFFF3C3DC)
            app.treelune.core.themes.TagColor.BROWN -> if (dark) Color(0xFFBFA08A) else Color(0xFFDCC6B5)
            app.treelune.core.themes.TagColor.GREY -> if (dark) Color(0xFFB8B2C2) else Color(0xFFD9D5E0)
        }
    }

    private val TagTextColor = Color(0xFF2E2C3A)

    
    @Composable
    override fun Snackbar(
        type: FeedbackType,
        message: String,
        action: String?,
        onAction: (() -> Unit)?
    ) {
        androidx.compose.material3.Snackbar(
            action = if (action != null && onAction != null) {
                {
                    TextButton(
                        onClick = onAction,
                        shape = ButtonTextShape
                    ) {
                        androidx.compose.material3.Text(action)
                    }
                }
            } else null,
            containerColor = when (type) {
                FeedbackType.SUCCESS -> CurrentTheme.getCurrentColorScheme().primary
                FeedbackType.ERROR -> CurrentTheme.getCurrentColorScheme().error
                FeedbackType.WARNING -> CurrentTheme.getCurrentColorScheme().tertiary
                FeedbackType.INFO -> CurrentTheme.getCurrentColorScheme().surfaceVariant
            },
            // The text in the colour made for its ground: Material's default is for a dark band
            contentColor = when (type) {
                FeedbackType.SUCCESS -> CurrentTheme.getCurrentColorScheme().onPrimary
                FeedbackType.ERROR -> CurrentTheme.getCurrentColorScheme().onError
                FeedbackType.WARNING -> CurrentTheme.getCurrentColorScheme().onTertiary
                FeedbackType.INFO -> CurrentTheme.getCurrentColorScheme().onSurfaceVariant
            }
        ) {
            androidx.compose.material3.Text(message)
        }
    }

    @Composable
    override fun ConfirmDialog(
        title: String,
        message: String,
        confirmText: String?,
        cancelText: String?,
        onConfirm: () -> Unit,
        onCancel: () -> Unit,
        onDismiss: () -> Unit
    ) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        DialogWindow(onDismiss = onDismiss, actions = {
            DialogTextButton(cancelText ?: s.shared("action_cancel"), onCancel)
            DialogMainButton(confirmText ?: s.shared("action_confirm"), onConfirm)
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                androidx.compose.material3.Text(text = title, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                androidx.compose.material3.Text(text = message, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
            }
        }
    }

    // =====================================
    // SYSTEM
    // =====================================
    
    @Composable
    override fun LoadingIndicator(size: Size) {
        val indicatorSize = when (size) {
            Size.XS -> 16.dp
            Size.S -> 24.dp
            Size.M -> 32.dp
            Size.L -> 48.dp
            Size.XL -> 64.dp
            Size.XXL -> 80.dp
        }
        
        CircularProgressIndicator(
            modifier = Modifier.size(indicatorSize),
            // On a button, in its ink
            color = LocalDefaultInk.current ?: CurrentTheme.getCurrentColorScheme().primary,
            strokeWidth = indicatorSize / 10
        )
    }
    
    @Composable
    override fun Icon(
        icon: app.treelune.core.icons.IconImage,
        size: Dp,
        contentDescription: String?,
        tint: androidx.compose.ui.graphics.Color?,
        background: androidx.compose.ui.graphics.Color?
    ) {
        val iconModifier = if (background != null) {
            Modifier
                .size(size)
                .background(background, ButtonIconShape)
        } else {
            Modifier.size(size)
        }
        
        Icon(
            painter = app.treelune.core.icons.Icons.painter(icon),
            contentDescription = contentDescription,
            modifier = iconModifier,
            tint = tint ?: CurrentTheme.getCurrentColorScheme().onSurface
        )
    }
    
    /**
     * The icon on a rounded badge half again its size: a coloured one on its tag's colour, in a
     * deep tone of the same hue (a light one in the dark palette, on that deep tone); a neutral
     * one on the pale surface, in its ink.
     */
    @Composable
    override fun ItemIcon(icon: app.treelune.core.icons.IconImage, size: Dp, color: app.treelune.core.themes.TagColor?) {
        val (badge, ink) = badgeTones(color)
        Box(
            modifier = Modifier.size(size * ITEM_BADGE_SCALE).background(badge, RoundedCornerShape(size * 0.4f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(painter = app.treelune.core.icons.Icons.painter(icon), contentDescription = null, modifier = Modifier.size(size), tint = ink)
        }
    }

    /** A badge's size against its icon's. */
    private const val ITEM_BADGE_SCALE = 1.5f

    /** The badge of an item's icon in [color] (ItemIcon): its fill, then its ink. */
    @Composable
    private fun badgeTones(color: app.treelune.core.themes.TagColor?): Pair<Color, Color> {
        val scheme = CurrentTheme.getCurrentColorScheme()
        val mode = CurrentTheme.paletteMode
        return when {
            color == null || color == app.treelune.core.themes.TagColor.GREY -> scheme.surfaceVariant to scheme.onSurfaceVariant
            mode == PaletteMode.DARK -> itemIconDeepTone(color, mode) to getTagColor(color, mode)
            else -> getTagColor(color, mode) to itemIconDeepTone(color, mode)
        }
    }

    /** The mark of an icon that acts: a disc in its badge's ink, the symbol in its fill, ringed by the surface to stand off the badge it covers. */
    @Composable
    override fun ActionMark(action: ButtonAction, size: Dp, color: app.treelune.core.themes.TagColor?) {
        val (badge, ink) = badgeTones(color)
        Box(
            modifier = Modifier.size(size).background(CurrentTheme.getCurrentColorScheme().surface, CircleShape).padding(1.dp).background(ink, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(painter = app.treelune.core.icons.Icons.painter(app.treelune.core.icons.Icons.named(action.iconName)), contentDescription = null,
                modifier = Modifier.size(size * 0.65f), tint = badge)
        }
    }

    /**
     * How the motifs are laid (docs/THEMES.md, « What a theme is in the app »): a cell's unit is a dp, smoothed; an
     * ICON motif's icon twelve units, fourteen around it.
     */
    @Composable
    private fun textureStyle(): app.treelune.core.themes.TextureStyle {
        val unit = with(androidx.compose.ui.platform.LocalDensity.current) { 1.dp.toPx() }
        return app.treelune.core.themes.TextureStyle(unitPx = unit, pixel = false, iconUnits = 12, iconGapUnits = 14)
    }

    /**
     * The deep tone of a tag's hue an item's icon takes: its ink on the tag's colour in the light
     * palette (OKLCH lightness 0.42, chroma 0.11), its badge in the dark one (0.36, 0.06); and a
     * gauge's fill in the light palette. Grey, which no icon takes, is there for the gauge, nearly
     * without chroma.
     */
    fun itemIconDeepTone(color: app.treelune.core.themes.TagColor, mode: PaletteMode): Color {
        val dark = mode == PaletteMode.DARK
        return when (color) {
            app.treelune.core.themes.TagColor.RED -> if (dark) Color(0xFF592F31) else Color(0xFF7E2F35)
            app.treelune.core.themes.TagColor.ORANGE -> if (dark) Color(0xFF55341C) else Color(0xFF763B00)
            app.treelune.core.themes.TagColor.YELLOW -> if (dark) Color(0xFF463D14) else Color(0xFF5B4C00)
            app.treelune.core.themes.TagColor.LIME -> if (dark) Color(0xFF3A4517) else Color(0xFF48560A)
            app.treelune.core.themes.TagColor.GREEN -> if (dark) Color(0xFF2C4525) else Color(0xFF295B19)
            app.treelune.core.themes.TagColor.TEAL -> if (dark) Color(0xFF074742) else Color(0xFF005A53)
            app.treelune.core.themes.TagColor.SKY -> if (dark) Color(0xFF1B4154) else Color(0xFF0B5270)
            app.treelune.core.themes.TagColor.BLUE -> if (dark) Color(0xFF2B3D5D) else Color(0xFF284B88)
            app.treelune.core.themes.TagColor.PURPLE -> if (dark) Color(0xFF463455) else Color(0xFF5E3A7B)
            app.treelune.core.themes.TagColor.PINK -> if (dark) Color(0xFF543044) else Color(0xFF75305A)
            app.treelune.core.themes.TagColor.BROWN -> if (dark) Color(0xFF4A3324) else Color(0xFF5E3B22)
            app.treelune.core.themes.TagColor.GREY -> if (dark) Color(0xFF3F3B49) else Color(0xFF4F4A5A)
        }
    }

    @Composable
    override fun Dialog(
        type: DialogType,
        onConfirm: () -> Unit,
        onCancel: () -> Unit,
        confirmEnabled: Boolean,
        content: @Composable () -> Unit
    ) {
        val s = app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current)
        val cancel = s.shared("action_cancel")
        val (confirmText, cancelText) = when (type) {
            DialogType.CONFIGURE, DialogType.CONFIRM -> s.shared("action_confirm") to cancel
            DialogType.CREATE -> s.shared("action_create") to cancel
            DialogType.EDIT -> s.shared("action_save") to cancel
            DialogType.DANGER -> s.shared("action_delete") to cancel
            DialogType.SELECTION -> null to cancel
            DialogType.INFO -> s.shared("action_ok") to null
        }
        DialogWindow(onDismiss = onCancel, actions = {
            if (cancelText != null) DialogTextButton(cancelText, onCancel)
            if (confirmText != null) DialogMainButton(confirmText, onConfirm, confirmEnabled, danger = type == DialogType.DANGER)
        }) {
            content()
        }
    }

    /**
     * Material's alert dialog drawn in a window that keeps itself clear of the keyboard: its
     * content, which scrolls when too tall, and its actions under it, the main one last
     * (ButtonRow: side by side when they hold, else one under the other, the main one on top).
     */
    @Composable
    private fun DialogWindow(onDismiss: () -> Unit, actions: @Composable () -> Unit, content: @Composable () -> Unit) {
        app.treelune.core.ui.components.FloatingDialog(onDismissRequest = onDismiss, margin = spacing(app.treelune.core.ui.Spacing.EDGE)) {
            androidx.compose.material3.Surface(
                modifier = Modifier.widthIn(min = 280.dp, max = 560.dp),
                shape = androidx.compose.material3.AlertDialogDefaults.shape,
                color = androidx.compose.material3.AlertDialogDefaults.containerColor,
                tonalElevation = androidx.compose.material3.AlertDialogDefaults.TonalElevation
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Box(modifier = Modifier.weight(1f, fill = false).scrollEndSound()) { content() }
                    app.treelune.core.ui.components.ButtonRow(align = Alignment.End, mainLast = true, modifier = Modifier.padding(top = 24.dp), content = actions)
                }
            }
        }
    }

    /** A window's plain action, a text in the main colour; stacked, as wide as the window (LocalButtonFill). */
    @Composable
    private fun DialogTextButton(text: String, onClick: () -> Unit) {
        TextButton(onClick = onClick, shape = ButtonTextShape, modifier = Modifier.let { if (LocalButtonFill.current) it.fillMaxWidth() else it }) {
            androidx.compose.material3.Text(text)
        }
    }

    /** A window's main action, filled with the main colour, or the error's for a destructive one. */
    @Composable
    private fun DialogMainButton(text: String, onClick: () -> Unit, enabled: Boolean = true, danger: Boolean = false) {
        val colors = CurrentTheme.getCurrentColorScheme()
        androidx.compose.material3.Button(
            onClick = onClick,
            enabled = enabled,
            colors = if (danger) ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                else ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            shape = ButtonTextShape,
            modifier = Modifier.let { if (LocalButtonFill.current) it.fillMaxWidth() else it }
        ) {
            CompositionLocalProvider(LocalDefaultInk provides androidx.compose.material3.LocalContentColor.current) {
                app.treelune.core.ui.Waitable { androidx.compose.material3.Text(text) }
            }
        }
    }
    
    // =====================================
    // SPECIALIZED CONTAINERS (appearance only)
    // =====================================
    
    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    override fun ZoneCardContainer(
        texture: app.treelune.core.themes.ItemTexture?,
        color: app.treelune.core.themes.TagColor?,
        seed: String,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
        content: @Composable () -> Unit
    ) {
        val brush = app.treelune.core.themes.rememberTextureBrush(texture, CurrentTheme.getCurrentColorScheme().surface, textureStyle())
        // Theme defines ONLY appearance: borders, colors, shadows, etc.
        androidx.compose.material3.Card(
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            colors = CardDefaults.cardColors(
                containerColor = CurrentTheme.getCurrentColorScheme().surface,
                contentColor = CurrentTheme.getCurrentColorScheme().onSurface
            ),
            shape = CardShape,
            // The grid gives the tile its cells; the space between tiles is taken inside them
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                )
        ) {
            // Le contenu vient de UI.ZoneCard(), over the texture, which fills the card the card clips
            Box {
                // The background over the motif, behind the content; what it lays in front, over the content
                Box(modifier = Modifier.matchParentSize().texture(brush, androidx.compose.ui.graphics.RectangleShape).tileGroundBack())
                Box(modifier = Modifier.padding(12.dp)) {
                    content()
                }
                Box(modifier = Modifier.matchParentSize().tileGroundFront())
            }
        }
    }
    
    @Composable
    override fun WaitingMark() {
        Box(modifier = Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
    }

    @Composable
    override fun GridCell() {
        Box(modifier = Modifier.fillMaxSize().padding(2.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)))
    }

    /** The tiles aside faded, the cells showing through them. */
    @Composable
    override fun GridTile(state: app.treelune.core.ui.GridTileState, content: @Composable () -> Unit) {
        Box(modifier = Modifier.alpha(if (state == app.treelune.core.ui.GridTileState.ASIDE) 0.4f else 1f)) { content() }
    }

    @Composable
    override fun RunningMark() {
        Box(modifier = Modifier.size(10.dp).background(MaterialTheme.colorScheme.surface, CircleShape), contentAlignment = Alignment.Center) {
            app.treelune.core.ui.UI.Icon(iconName = "timer", size = 10.dp, tint = MaterialTheme.colorScheme.tertiary)
        }
    }

    @Composable
    override fun ToolCardContainer(
        form: TileForm,
        texture: app.treelune.core.themes.ItemTexture?,
        color: app.treelune.core.themes.TagColor?,
        seed: String,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
        content: @Composable () -> Unit
    ) {
        val brush = app.treelune.core.themes.rememberTextureBrush(texture, CurrentTheme.getCurrentColorScheme().surface, textureStyle())
        // The grid gives the tile its cells; the space between tiles is taken inside them
        val cardModifier = Modifier.fillMaxSize().padding(4.dp)

        androidx.compose.material3.Card(
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            shape = CardShape,
            colors = CardDefaults.cardColors(
                containerColor = CurrentTheme.getCurrentColorScheme().surface,
                contentColor = CurrentTheme.getCurrentColorScheme().onSurface
            ),
            modifier = cardModifier.combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
        ) {
            // Le contenu vient de UI.ToolCard(), over the texture, which fills the card the card clips
            Box {
                // The background over the motif, behind the content; what it lays in front, over the content
                Box(modifier = Modifier.matchParentSize().texture(brush, androidx.compose.ui.graphics.RectangleShape).tileGroundBack())
                Box(modifier = Modifier.padding(horizontal = tileSidePadding(form), vertical = tilePadding(form))) {
                    content()
                }
                Box(modifier = Modifier.matchParentSize().tileGroundFront())
            }
        }
    }
    
    // =====================================
    // FORMULAIRES
    // =====================================
    
    /** A required field is marked by an asterisk after its label; an optional one bears no mark. */
    @Composable
    override fun LabelText(label: String, required: Boolean) {
        if (label.isBlank()) return
        Text(if (required) "$label *" else label, TextType.LABEL, false, null)
    }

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
        
        Column {
            if (labelAbove) LabelLine(label, required, labelActions)
            
            if (readonly) {
                // Display as text when readonly - clickable if onClick provided
                val textModifier = if (onClick != null) {
                    Modifier.clickable { onClick() }
                } else {
                    Modifier
                }
                
                Box(modifier = textModifier) {
                    Text(
                        text = value.text.ifBlank { app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current).shared("label_no_value") },
                        type = TextType.BODY,
                        fillMaxWidth = false,
                        textAlign = null
                    )
                }
            } else {
                TextField(
                    fieldType = fieldType,
                    state = state,
                    value = value,
                    onChange = onChange,
                    // The label inside the empty field only when it is not above it
                    placeholder = label.takeUnless { labelAbove },
                    fieldModifier = fieldModifier
                )
            }
        }
    }
    
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun FormSelection(
        label: String,
        options: List<String>,
        sections: List<String?>,
        icons: List<app.treelune.core.themes.OptionIcon?>,
        selected: Int?,
        shown: String,
        onSelect: (Int) -> Unit,
        required: Boolean
    ) {
        var expanded by remember { mutableStateOf(false) }
        // An option's icon, as its item's is drawn
        val optionIcon: (Int?) -> (@Composable () -> Unit)? = { index ->
            index?.let { icons.getOrNull(it) }?.let { icon -> { app.treelune.core.ui.UI.ItemIcon(icon.name, icon.color, 20.dp) } }
        }
        
        Column {
            FieldLabel(label, required)
            
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = !expanded }
            ) {
                TextField(
                    value = shown,
                    onValueChange = { },
                    readOnly = true,
                    leadingIcon = optionIcon(selected),
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                    },
                    colors = ExposedDropdownMenuDefaults.textFieldColors(),
                    modifier = Modifier.fillMaxWidth().menuAnchor()
                )
                
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    options.forEachIndexed { index, option ->
                        // A section's title above its first option, drawn and not chosen
                        val section = sections.getOrNull(index)
                        if (section != null && section != sections.getOrNull(index - 1)) {
                            androidx.compose.material3.Text(
                                text = section,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
                            )
                        }
                        DropdownMenuItem(
                            text = { androidx.compose.material3.Text(option) },
                            leadingIcon = optionIcon(index),
                            onClick = {
                                onSelect(index)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }
    }
    
    @Composable
    override fun Checkbox(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        label: String?
    ) {
        // The whole row toggles, label included, as in the other themes
        Row(
            modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.Checkbox(
                checked = checked,
                onCheckedChange = null
            )

            if (label != null) {
                Text(label, TextType.BODY, false, null)
            }
        }
    }
    
    @Composable
    override fun Switch(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        label: String
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, TextType.BODY, false, null)
            androidx.compose.material3.Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }

    @Composable
    override fun Tabs(
        labels: List<String>,
        selected: Int,
        onSelect: (Int) -> Unit
    ) {
        androidx.compose.material3.TabRow(selectedTabIndex = selected) {
            labels.forEachIndexed { index, label ->
                androidx.compose.material3.Tab(
                    selected = index == selected,
                    onClick = { onSelect(index) },
                    text = { Text(label, TextType.BODY, false, null) }
                )
            }
        }
    }

    /** Two segmented buttons side by side; neither is chosen while there is no answer. */
    @OptIn(ExperimentalMaterial3Api::class)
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
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (label.isNotBlank()) FieldLabel(label, required)
            SingleChoiceSegmentedButtonRow(modifier = if (compact) Modifier else Modifier.fillMaxWidth()) {
                listOf(true to trueLabel, false to falseLabel).forEachIndexed { index, (answer, text) ->
                    SegmentedButton(
                        selected = value == answer,
                        onClick = {
                            if (value != answer) onValueChange(answer)
                            else if (emptiable) onValueChange(null)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = 2)
                    ) {
                        androidx.compose.material3.Text(text)
                    }
                }
            }
        }
    }
    
    /**
     * Without an answer the slider has no thumb, its track all inactive, and its value reads "—".
     * Compose reports no change when a touch lands where its thumb already is, and an empty
     * slider rests on its minimum: a touch that changed nothing on an empty slider answers that
     * minimum when it ends.
     */
    @Composable
    override fun HueSlider(value: Int, shifts: IntRange, onValueChange: (Int) -> Unit) {
        val mode = CurrentTheme.paletteMode
        val scheme = CurrentTheme.getCurrentColorScheme()
        // The scheme's primary at a stop every HUE_STRIP_STEP degrees, blended between them
        val colors = remember(mode, shifts) {
            (shifts step HUE_STRIP_STEP).map { getColorScheme(mode, it).primary } + getColorScheme(mode, shifts.last).primary
        }
        val thumb = 10.dp
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(36.dp)
                .horizontalPick { onValueChange(app.treelune.core.ui.RangePick.valueAt(it, shifts)) },
            contentAlignment = Alignment.CenterStart
        ) {
            // The track, outlined: its colours may be the ground's
            Box(
                modifier = Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(50))
                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(colors))
                    .border(1.dp, scheme.outline, RoundedCornerShape(50))
            )
            // The thumb across the track, in the ground's colour with the ink round it
            Box(
                modifier = Modifier
                    .offset(x = (maxWidth - thumb) * app.treelune.core.ui.RangePick.fractionOf(value, shifts))
                    .size(width = thumb, height = 36.dp)
                    .background(scheme.surface, RoundedCornerShape(50))
                    .border(2.dp, scheme.onSurface, RoundedCornerShape(50))
            )
        }
    }

    /** Degrees between two colours the hue strip computes. */
    private const val HUE_STRIP_STEP = 10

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
        val context = androidx.compose.ui.platform.LocalContext.current
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        // The track ends on the last stop, so every notch Compose draws falls on a step from min
        val lastStop = app.treelune.core.ui.SliderSteps.lastStop(min, max, step)
        val decimals = app.treelune.core.ui.SliderSteps.decimals(min, step)
        val currentValue by rememberUpdatedState(value)
        // Whether the touch under way has changed the value: read at once, not after a recomposition
        val changedByTouch = remember { mutableStateOf(false) }
        val colors = CurrentTheme.getCurrentColorScheme()

        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FieldLabel(label, required)

            if (showValue) Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.Text(
                    text = value?.let { String.format(java.util.Locale.getDefault(), "%.${decimals}f", it) } ?: "—",
                    style = androidx.compose.material3.MaterialTheme.typography.headlineSmall,
                    color = if (value != null) colors.primary else colors.onSurfaceVariant
                )
                if (value != null && !required) {
                    TextButton(onClick = { onValueChange(null) }) {
                        androidx.compose.material3.Text(s.shared("action_clear"))
                    }
                }
            }

            Slider(
                value = (value ?: min).toFloat(),
                onValueChange = {
                    changedByTouch.value = true
                    onValueChange(app.treelune.core.ui.SliderSteps.snap(it.toDouble(), min, step))
                },
                onValueChangeFinished = {
                    if (!changedByTouch.value && currentValue == null) onValueChange(min)
                    changedByTouch.value = false
                },
                valueRange = min.toFloat()..lastStop.toFloat(),
                steps = app.treelune.core.ui.SliderSteps.innerStops(min, lastStop, step),
                colors = if (value != null) SliderDefaults.colors() else SliderDefaults.colors(
                    thumbColor = androidx.compose.ui.graphics.Color.Transparent,
                    activeTrackColor = colors.surfaceVariant,
                    activeTickColor = colors.onSurfaceVariant
                )
            )

            if (minLabel.isNotEmpty() || maxLabel.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    androidx.compose.material3.Text(
                        text = minLabel,
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    androidx.compose.material3.Text(
                        text = maxLabel,
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
    }
    
    
    
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun DatePicker(
        selectedDate: String,
        today: java.time.LocalDate,
        onDateSelected: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        // Which day the picker opens on. Callers pass "" to mean nothing is chosen yet, so
        // that case opens on the caller's [today] by contract, not as a fallback hiding a failure.
        // Material marks the calendar's today itself, from the clock: only the day it opens on
        // follows [today]
        val initial = DateUtils.parseDisplayDate(selectedDate) ?: today
        // Material counts its days in midnights UTC, and takes the first day of a week from its
        // locale's week data: the phone's language, given the week's first day the user set
        // through the locale's "fw" keyword (to check on the phone: Android reads it through ICU)
        val language = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        val locale = remember(language) {
            java.util.Locale.Builder().setLocale(language)
                .setUnicodeLocaleKeyword("fw", DateUtils.weekStart().name.lowercase().take(3)).build()
        }
        val datePickerState = remember(locale) {
            androidx.compose.material3.DatePickerState(
                locale = locale,
                initialSelectedDateMillis = DateUtils.pickerMillisOf(initial),
                initialDisplayMode = androidx.compose.material3.DisplayMode.Picker
            )
        }
        
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            onDateSelected(DateUtils.formatDisplayDate(DateUtils.dateOfPickerMillis(millis)))
                        }
                        onDismiss()
                    },
                    shape = ButtonTextShape
                ) {
                    androidx.compose.material3.Text(app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current).shared("action_ok"))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = onDismiss,
                    shape = ButtonTextShape
                ) {
                    androidx.compose.material3.Text(app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current).shared("action_cancel"))
                }
            }
        ) {
            app.treelune.core.ui.ToastLayer()
            DatePicker(
                state = datePickerState
            )
        }
    }
    
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun TimePicker(
        selectedTime: String,
        onTimeSelected: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        // Same contract for the time: "" means nothing chosen, and the picker opens on now.
        val (hour, minute) = DateUtils.parseTime(selectedTime)
            ?: java.time.ZonedDateTime.now(AppConfigManager.getDateTimeConfig().getZoneId())
                .let { Pair(it.hour, it.minute) }
        
        val timePickerState = rememberTimePickerState(
            initialHour = hour,
            initialMinute = minute,
            is24Hour = true
        )
        
        AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        val formattedTime = String.format("%02d:%02d", timePickerState.hour, timePickerState.minute)
                        onTimeSelected(formattedTime)
                        onDismiss()
                    },
                    shape = ButtonTextShape
                ) {
                    androidx.compose.material3.Text(app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current).shared("action_ok"))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = onDismiss,
                    shape = ButtonTextShape
                ) {
                    androidx.compose.material3.Text(app.treelune.core.strings.Strings.`for`(context = androidx.compose.ui.platform.LocalContext.current).shared("action_cancel"))
                }
            },
            text = {
                app.treelune.core.ui.ToastLayer()
                TimePicker(state = timePickerState)
            }
        )
    }
    
    @Composable
    override fun PageHeader(
        title: String,
        subtitle: String?,
        icon: String?,
        iconColor: app.treelune.core.themes.TagColor?,
        appMark: Boolean
    ) {
        // The title centered across the width
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Line 1: Icon + Title
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // The app's mark, the size and shape of an icon's badge
                if (appMark) app.treelune.core.ui.components.LauncherMark(24.dp * ITEM_BADGE_SCALE, RoundedCornerShape(24.dp * 0.4f))
                // A zone's or a tool's icon, on its badge like on its tile
                else icon?.let { iconName ->
                    app.treelune.core.ui.UI.ItemIcon(iconName, iconColor, 24.dp)
                }
                Text(title, TextType.TITLE, false, TextAlign.Center, maxLines = 2)
            }

            // Line 2: Subtitle (forced centered)
            subtitle?.let {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(it, TextType.CAPTION, false, TextAlign.Center)
                }
            }
        }
    }

    @Composable
    override fun AIThinkingIndicator() {
        val colors = CurrentTheme.getCurrentColorScheme()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Three animated dots
            repeat(3) { index ->
                val infiniteTransition = rememberInfiniteTransition(label = "thinkingDot$index")
                val alpha by infiniteTransition.animateFloat(
                    initialValue = 0.3f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(600, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                        initialStartOffset = StartOffset(index * 200)
                    ),
                    label = "dotAlpha$index"
                )

                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            color = colors.primary.copy(alpha = alpha),
                            shape = CircleShape
                        )
                )

                if (index < 2) {
                    Spacer(modifier = Modifier.width(8.dp))
                }
            }
        }
    }

    // =====================================
    // AI MESSAGING COMPONENTS IMPLEMENTATION
    // =====================================

    @Composable
    override fun MessageBubble(
        sender: app.treelune.core.ai.data.MessageSender,
        content: @Composable () -> Unit
    ) {
        // Just wrap in a Card like the original code did - no custom styling
        // The alignment logic stays in AIFloatingChat.kt where it was before
        Card(
            type = CardType.DEFAULT,
            size = Size.M,
            highlight = false,
            content = { Box(modifier = Modifier.padding(12.dp)) { content() } }
        )
    }

    @Composable
    override fun InteractionCard(
        title: String,
        content: @Composable ColumnScope.() -> Unit,
        actions: (@Composable () -> Unit)?
    ) {
        val colors = CurrentTheme.getCurrentColorScheme()

        // Card with primary border highlight for attention
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 2.dp,
                    color = colors.primary,
                    shape = MaterialTheme.shapes.medium
                )
        ) {
            androidx.compose.material3.Card(
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = colors.surface,
                    contentColor = colors.onSurface
                ),
                shape = CardShape
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Title
                    androidx.compose.material3.Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.primary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )

                    // Content
                    content()

                    // Actions
                    if (actions != null) app.treelune.core.ui.components.ButtonRow(align = Alignment.CenterHorizontally, mainLast = true, content = actions)
                }
            }
        }
    }
}

/** The colour a button gives the texts inside it (DefaultTheme.DrawButton); null outside one. */
private val LocalDefaultInk = androidx.compose.runtime.compositionLocalOf<Color?> { null }

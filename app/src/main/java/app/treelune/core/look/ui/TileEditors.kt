package app.treelune.core.look.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import app.treelune.core.gestures.PieceGestures
import app.treelune.core.look.TileLay
import app.treelune.core.look.TileLayouts
import app.treelune.core.look.TileOffer
import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Part
import app.treelune.core.look.TileParts.Words
import app.treelune.core.look.TileShow
import app.treelune.core.look.TileSize
import app.treelune.core.look.TileWords
import app.treelune.core.strings.StringsContext
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.GridTileState
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.SectionTile

/**
 * What a thing's tile shows, in its config (docs/TOOLS.md « Tiles »): the tile drawn on its cells,
 * each part named where the app lays it, then what it shows ticked ([ShowSettings]). [values],
 * those of a variable of several values, by their key and their name.
 */
@Composable
fun ThingTileEditor(size: TileSize, show: TileShow.Show, offer: TileOffer, gestures: PieceGestures, s: StringsContext, values: List<Pair<String, String>> = emptyList(), words: TileWords? = null, onChange: (TileShow.Show) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        app.treelune.core.ui.components.WithHelp(app.treelune.core.fields.settings.SettingNode.Help(s.shared("tile_show_help"))) { app.treelune.core.ui.components.HelpBeside { UI.Text(s.shared("tile_zone_shows"), TextType.LABEL) } }
        LaidDrawing(size.width, size.height, TileLay.lay(show, size.width, size.height, offer, piece = false).parts, gestures, s, words)
        ShowSettings(show, size.width, size.height, false, offer, gestures, s, values, words, onChange)
    }
}

/**
 * The choices of a thing's tile or of a [piece], [width] cells wide and [height] rows high (null:
 * as tall as its content): a box to tick for each item [offer] holds, then for each of its
 * [gestures], then its text beside its icon or under it where both are ticked, and the value shown
 * among [values] when it has several.
 *
 * What does not hold at this size (TileLay) says so: a box ticked keeps its tick; one that would
 * not hold, or would push another out, cannot be ticked. A gesture its config no longer offers
 * keeps its box while it is ticked. The last box ticked cannot be unticked: a tile shows something.
 */
@Composable
private fun ShowSettings(show: TileShow.Show, width: Int, height: Int?, piece: Boolean, offer: TileOffer, gestures: PieceGestures, s: StringsContext,
                         values: List<Pair<String, String>> = emptyList(), words: TileWords? = null, onChange: (TileShow.Show) -> Unit) {
    fun left(tried: TileShow.Show) = TileLay.lay(tried, width, height, offer, piece).left
    val leftNow = left(show)
    val last = show.items.size + show.buttons.size == 1

    /** One box: [key], what the rule names it by; [next], the choices once it is touched. */
    @Composable
    fun Tick(key: String, label: String, ticked: Boolean, next: TileShow.Show) {
        val holds = if (ticked) key !in leftNow else left(next).size <= leftNow.size
        val enabled = if (ticked) !last else holds
        Column(modifier = Modifier.alpha(if (enabled || ticked) 1f else TICK_OFF_ALPHA)) {
            UI.Checkbox(checked = ticked, onCheckedChange = { if (enabled) onChange(next) }, label = label)
            if (!holds) UI.Text(s.shared("tile_show_does_not_hold"), TextType.CAPTION)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        TileShow.offered(offer).forEach { item ->
            val ticked = item in show.items
            Tick(item.key, words?.of(item) ?: s.shared("tile_show_${item.key}"), ticked, show.copy(items = if (ticked) show.items - item else show.items + item))
        }
        val offered = gestures.offered.map { it.name to it.label }
        val names = offered.map { it.first }
        val gone = show.buttons.filter { it !in names }.map { it to s.shared("tile_show_button_gone") }
        if (offer.button != null && (offered + gone).isNotEmpty()) {
            UI.Text(s.shared("label_tile_show_buttons"), TextType.LABEL)
            (offered + gone).forEach { (name, label) ->
                val ticked = name in show.buttons
                // In the order its type gives them, whatever the order they are ticked in
                val next = if (ticked) show.buttons - name else (show.buttons + name).sortedBy { names.indexOf(it) }
                Tick(name, label, ticked, show.copy(buttons = next))
            }
        }
        if (TileShow.Item.ICON in show.items && (TileShow.Item.NAME in show.items || TileShow.Item.VALUE in show.items || show.buttons.isNotEmpty())) {
            fun arrange(a: TileShow.Arrange) = s.shared("tile_show_arrange_${a.key}")
            UI.FormSelection(label = s.shared("label_tile_show_arrange"), options = TileShow.Arrange.entries.map { arrange(it) }, selected = arrange(show.arrange), required = true,
                onSelect = { chosen -> onChange(show.copy(arrange = TileShow.Arrange.entries.first { arrange(it) == chosen })) })
        }
        if (TileShow.Item.VALUE in show.items && values.size > 1) {
            val selected = values.firstOrNull { it.first == show.value } ?: values.first()
            UI.FormSelection(label = s.shared("label_tile_show_value"), options = values.map { it.second }, selected = selected.second, required = true,
                onSelect = { chosen -> onChange(show.copy(value = values.first { it.second == chosen }.first)) })
        }
    }
}

/** The values of a variable's [tile], by their key and their name; none for another thing. */
private fun valuesOf(tile: SectionTile): List<Pair<String, String>> {
    val values = (tile as? SectionTile.Variable)?.variable?.definition?.get(app.treelune.core.variables.VariableDefinition.VALUES) as? List<*> ?: return emptyList()
    return values.filterIsInstance<Map<*, *>>().map { value ->
        val key = value[app.treelune.core.variables.VariableDefinition.KEY].toString()
        key to ((value[app.treelune.core.variables.VariableDefinition.LABEL] as? String)?.ifBlank { null } ?: key)
    }
}

/** How visible a box that cannot be ticked is. */
private const val TICK_OFF_ALPHA = 0.38f

/** A thing's tile of [width] × [rows] cells (null: as tall as its content) on the page's grid, each of its [parts] a frame where the app lays it, named by what it shows. */
@Composable
private fun LaidDrawing(width: Int, rows: Int?, parts: List<Part>, gestures: PieceGestures, s: StringsContext, words: TileWords? = null) {
    val height = rows ?: parts.maxOf { it.y + it.height }
    fun name(part: Part): String {
        fun word(item: TileShow.Item) = words?.of(item) ?: s.shared("tile_show_${item.key}")
        val written = when (part.words) {
            Words.NONE -> emptyList()
            Words.NAME -> listOf(TileShow.Item.NAME)
            Words.VALUE -> listOf(TileShow.Item.VALUE)
            Words.BOTH -> listOf(TileShow.Item.NAME, TileShow.Item.VALUE)
        }.map { word(it) }
        return when (part.kind) {
            Kind.BUTTON -> gestures.offered.firstOrNull { it.name == part.gesture }?.label ?: s.shared("tile_show_button_gone")
            Kind.ICON, Kind.HEADER -> (listOf(s.shared("tile_show_icon")) + written).joinToString(" + ")
            Kind.NAME -> written.joinToString(" + ")
            Kind.SUMMARY -> word(TileShow.Item.SUMMARY)
            else -> word(TileShow.Item.BODY)
        }
    }
    val theme = CurrentTheme.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        // The page's grid, its own cells
        val cellPx = theme.gridCellPx(constraints.maxWidth)
        val rowPx = theme.gridRowPx(cellPx)
        val gapPx = theme.gridColumnGapPx()
        val rowGapPx = theme.gridRowGapPx()
        fun x(columns: Int) = with(density) { (columns * (cellPx + gapPx)).toDp() }
        fun y(count: Int) = with(density) { (count * (rowPx + rowGapPx)).toDp() }
        fun wide(count: Int) = with(density) { (count * cellPx + (count - 1) * gapPx).toDp() }
        fun tall(count: Int) = with(density) { (count * rowPx + (count - 1) * rowGapPx).toDp() }
        Box(modifier = Modifier.width(wide(width)).height(tall(height))) {
            for (row in 0 until height) for (column in 0 until width) {
                Box(modifier = Modifier.offset(x(column), y(row)).width(wide(1)).height(tall(1)).alpha(0.6f)) { theme.GridCell() }
            }
            parts.forEachIndexed { i, part ->
                Box(modifier = Modifier.offset(x(part.x), y(part.y)).width(wide(part.width)).height(tall(part.height))) {
                    theme.GridTile(GridTileState.PLAIN) {
                        theme.ToolCardContainer(form = app.treelune.core.look.TileForm.TEXT, texture = null, color = null, seed = "$i", onClick = {}, onLongClick = {}) {
                            Box(modifier = Modifier.fillMaxSize().padding(UI.Space.XS), contentAlignment = Alignment.Center) {
                                UI.Text(name(part), TextType.CAPTION, maxLines = 3, fillMaxWidth = true, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A block's cells chosen in two lists side by side: its width, 1 to 4, and its height, 1 to 10; [onChange] receives the block at its new size, where it stands. */
@Composable
private fun CellsSelector(part: Part, s: StringsContext, onChange: (Part) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        Box(modifier = Modifier.weight(1f)) {
            UI.FormSelection(label = s.shared("tile_width_label"), options = (1..TileSize.FULL).map { it.toString() }, selected = part.width.toString(), required = true,
                onSelect = { onChange(part.copy(width = it.toInt())) })
        }
        Box(modifier = Modifier.weight(1f)) {
            UI.FormSelection(label = s.shared("tile_height_label"), options = (1..TileSize.MAX_HEIGHT).map { it.toString() }, selected = part.height.toString(), required = true,
                onSelect = { onChange(part.copy(height = it.toInt())) })
        }
    }
}

/**
 * A zone's tile in its config (docs/TOOLS.md « Tiles »): a frame
 * « What the tile shows », one line per block — the zone's title, then its pieces, one
 * per thing —, each its letter, its name and its cells, unfolded by a touch to set it, and
 * « Add a piece », which asks for the thing and lays its piece at once, its icon alone on one
 * cell; then the grid of four columns, the zone's tile drawn behind the cells of its frame
 * ([background]), each block named by what it is, a touch choosing it and the arrows moving it
 * (TileLayouts.moved). What does not hold is said under the grid (TileLayouts.check), as saving
 * would.
 */
@Composable
fun ZoneTileEditor(size: TileSize, parts: List<Part>, zoneId: String?, s: StringsContext, background: @Composable () -> Unit, onChange: (List<Part>) -> Unit) {
    val context = LocalContext.current
    // The zone's things, by id, with what each can show and its gestures
    var things by remember { mutableStateOf<Map<String, SectionTile>>(emptyMap()) }
    LaunchedEffect(zoneId) {
        if (zoneId == null) return@LaunchedEffect
        val coordinator = app.treelune.core.coordinator.Coordinator(context)
        app.treelune.core.ui.components.zonePieceTiles(coordinator, zoneId).onSuccess { tiles -> things = tiles.associateBy { it.id } }
            .onFailure { UI.Toast(it.message ?: s.shared("error_operation_failed"), app.treelune.core.ui.Duration.LONG) }
    }
    var chosen by remember { mutableStateOf<Int?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    /** A change from a block's settings: the remote control goes, as in the page's grid. */
    fun set(next: List<Part>) {
        chosen = null
        onChange(next)
    }
    /** [index]'s block at [width] × [height], those it grows over pushed down (TileLayouts.resized). */
    fun resize(index: Int, width: Int, height: Int) = set(TileLayouts.resized(parts, index, width, height))
    fun nameOf(part: Part): String = when (part.kind) {
        Kind.PIECE -> things[part.thing]?.look?.name ?: s.shared("zone_tile_pieces_gone")
        else -> s.shared("tile_zone_block_title")
    }
    /** The kind of a piece's thing, as its tile names it: a tool's type, « Variable », « Repère »… */
    fun kindOf(part: Part): String? = when (val tile = part.thing?.let { things[it] }) {
        is SectionTile.Tool -> app.treelune.core.tools.ToolTypeManager.getToolTypeName(tile.tool.tooltype, context)
        is SectionTile.Variable -> s.shared("variable_display_name")
        is SectionTile.Routine -> s.shared("routine_display_name")
        is SectionTile.TaskTile -> s.shared("task_display_name")
        is SectionTile.Readout -> s.shared("readout_display_name")
        null -> null
    }
    // Each block's letter, in the list's order: the zone's own blocks, then its pieces
    val order = parts.indices.filter { parts[it].kind == Kind.TITLE } +
        parts.indices.filter { parts[it].kind == Kind.PIECE }
    fun letterOf(index: Int): String = order.indexOf(index).takeIf { it >= 0 }?.let { ('A' + it).toString() } ?: ""
    fun cells(part: Part) = s.shared("tile_size_cells").format(part.width, part.height)

    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.padding(UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            app.treelune.core.ui.components.WithHelp(app.treelune.core.fields.settings.SettingNode.Help(s.shared("help_zone_tile"))) { app.treelune.core.ui.components.HelpBeside { UI.Text(s.shared("tile_zone_shows"), TextType.SUBTITLE) } }
            // The zone's title, always there: its layout and its cells
            parts.indexOfFirst { it.kind == Kind.TITLE }.takeIf { it >= 0 }?.let { index ->
                val key = "title"
                BlockLine(letterOf(index), nameOf(parts[index]), null, cells(parts[index]), open == key, onToggle = { open = if (open == key) null else key }) {
                    val layouts = app.treelune.core.look.TileParts.Layout.entries
                    fun layout(l: app.treelune.core.look.TileParts.Layout) = s.shared("tile_title_layout_${l.key}")
                    UI.FormSelection(label = s.shared("label_tile_part_layout"), options = layouts.map { layout(it) },
                        selected = layout(parts[index].layout ?: app.treelune.core.look.TileParts.Layout.ICON_NAME_BESIDE), required = true,
                        onSelect = { chosenLayout -> set(parts.mapIndexed { i, p -> if (i == index) p.copy(layout = layouts.first { layout(it) == chosenLayout }) else p }) })
                    CellsSelector(parts[index], s) { next -> resize(index, next.width, next.height) }
                }
            }
            // Its pieces, one per thing
            parts.forEachIndexed { index, part ->
                if (part.kind != Kind.PIECE) return@forEachIndexed
                val key = "piece:${part.thing}"
                val tile = part.thing?.let { things[it] }
                BlockLine(letterOf(index), nameOf(part), kindOf(part), cells(part), open == key, onToggle = { open = if (open == key) null else key }) {
                    CellsSelector(part, s) { next -> resize(index, next.width, next.height) }
                    if (tile != null) ShowSettings(part.show ?: TileShow.PIECE, part.width, part.height, true, tile.offer, app.treelune.core.ui.components.gesturesOf(tile, context), s, valuesOf(tile)) { show ->
                        set(parts.mapIndexed { i, p -> if (i == index) p.copy(show = show) else p })
                    }
                    UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.LABEL, size = Size.S, onClick = {
                        open = null
                        set(parts.filterIndexed { i, _ -> i != index })
                    })
                }
            }
            if (zoneId != null) {
                var adding by remember { mutableStateOf(false) }
                UI.Button(type = ButtonType.DEFAULT, onClick = { adding = true }) { UI.Text(s.shared("zone_tile_pieces_add"), TextType.BODY) }
                if (adding) app.treelune.core.ui.components.PieceChoice(zoneId, null, parts.mapNotNull { it.thing }.toSet(), s, onDismiss = { adding = false }) { id ->
                    adding = false
                    open = "piece:$id"
                    set(parts + TileLayouts.placed(parts, size, Part(Kind.PIECE, 0, 0, 1, 1, thing = id, show = TileShow.PIECE)))
                }
            }
        }
    }

    // Where the grid stands in the window, to keep the remote control in sight (MoveRemote)
    var gridTop by remember { mutableFloatStateOf(0f) }
    var gridBottom by remember { mutableFloatStateOf(0f) }
    Box(modifier = Modifier.onGloballyPositioned { gridTop = it.positionInWindow().y; gridBottom = gridTop + it.size.height }) {
        FrameGrid(size, parts, chosen, background, letter = { letterOf(it) }, title = { part -> nameOf(part) }, onChoose = { chosen = it })
    }
    chosen?.takeIf { it in parts.indices }?.let { index ->
        MoveRemote("${letterOf(index)} · ${nameOf(parts[index])}", s, gridTop, gridBottom, canMove = { dx, dy -> TileLayouts.moved(parts, index, dx, dy) != null },
            onMove = { dx, dy -> TileLayouts.moved(parts, index, dx, dy)?.let { onChange(it) } }, onDone = { chosen = null })
    }
    UI.Text(s.shared("tile_parts_grid_hint"), TextType.CAPTION)
    TileLayouts.check(parts, size, things.mapValues { it.value.offer })?.let { problem ->
        UI.Text(s.shared(problem.key).format(*problem.args.toTypedArray()), TextType.CAPTION)
    }
}

/**
 * The remote control of a block being moved (as the page grid's bar, GridEditBar): what is
 * moved on one line; on the next, its arrows — left, up over down, right —, each greyed where the
 * block has nowhere to go, and « Terminer ».
 *
 * Its place is right under the grid, in the screen's flow. While that place is below the bottom
 * of the screen and the grid still shows ([gridTop] and [gridBottom], the grid's, in the window),
 * it stands at the bottom of the screen instead, its place kept empty; scrolled down to its
 * place, it is back there. The chat's button gives way to it.
 */
@Composable
private fun MoveRemote(title: String, s: StringsContext, gridTop: Float, gridBottom: Float, canMove: (Int, Int) -> Boolean, onMove: (Int, Int) -> Unit, onDone: () -> Unit) {
    app.treelune.core.ui.HideChatButton()
    val windowHeight = androidx.compose.ui.platform.LocalView.current.rootView.height.toFloat()
    var placeTop by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(0) }
    val floating = height > 0 && placeTop + height > windowHeight && gridTop < windowHeight && gridBottom > 0f

    @Composable
    fun Remote(modifier: Modifier) = Box(modifier = modifier) {
        UI.Card(type = CardType.DEFAULT) {
            Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.S), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.Text(title, TextType.STRONG, maxLines = 1)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.XS), verticalAlignment = Alignment.CenterVertically) {
                    @Composable
                    fun Arrow(action: ButtonAction, dx: Int, dy: Int) =
                        UI.ActionButton(action = action, display = ButtonDisplay.ICON, size = Size.M, enabled = canMove(dx, dy), onClick = { onMove(dx, dy) })
                    Arrow(ButtonAction.LEFT, -1, 0)
                    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                        Arrow(ButtonAction.UP, 0, -1)
                        Arrow(ButtonAction.DOWN, 0, 1)
                    }
                    Arrow(ButtonAction.RIGHT, 1, 0)
                    Box(modifier = Modifier.weight(1f))
                    UI.Button(type = ButtonType.PRIMARY, onClick = onDone) { UI.Text(s.shared("grid_mode_done"), TextType.BODY) }
                }
            }
        }
    }

    // Its place under the grid, kept at its height while it stands at the bottom of the screen
    Box(modifier = Modifier.fillMaxWidth().onGloballyPositioned { placeTop = it.positionInWindow().y }) {
        if (floating) Box(modifier = Modifier.fillMaxWidth().height(with(LocalDensity.current) { height.toDp() }))
        else Remote(Modifier.fillMaxWidth().onSizeChanged { height = it.height })
    }
    if (floating) androidx.compose.ui.window.Popup(alignment = Alignment.BottomCenter, properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
        Remote(Modifier.fillMaxWidth().padding(UI.Space.S))
    }
}

/**
 * One block of the list: its [letter], the one the grid shows on it, its [name], its [kind] on a
 * second line (a piece's thing's), and its [summary], on a line a touch unfolds, its [settings]
 * under it while [open].
 */
@Composable
private fun BlockLine(letter: String, name: String, kind: String?, summary: String, open: Boolean, onToggle: () -> Unit, settings: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            Box(modifier = Modifier.width(UI.Space.L)) { UI.Text(letter, TextType.STRONG, maxLines = 1) }
            Column(modifier = Modifier.weight(1f)) {
                UI.Text(name, TextType.BODY, maxLines = 2)
                kind?.let { UI.Text(it, TextType.CAPTION, maxLines = 1) }
            }
            UI.Text(summary, TextType.CAPTION, maxLines = 1)
            UI.Icon(if (open) "chevron-up" else "chevron-down")
        }
        if (open) Column(modifier = Modifier.padding(start = UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) { settings() }
    }
}

/**
 * The grid of four columns, as many rows as the frame and the blocks take and two more, its
 * cells and gaps the theme's (as the grid of a page): the zone's tile drawn behind the cells of
 * the frame ([background]), the cells outside it bare; each block over its cells exactly, named by
 * its [letter] and its [title], the one [chosen] standing out; a touch on a block chooses it, a
 * second one lets it go.
 */
@Composable
private fun FrameGrid(size: TileSize, parts: List<Part>, chosen: Int?, background: @Composable () -> Unit, letter: (Int) -> String, title: (Part) -> String, onChoose: (Int?) -> Unit) {
    val frameRows = size.height ?: (parts.filter { TileLayouts.inFrame(it, size) }.maxOfOrNull { it.y + it.height } ?: 1)
    val rows = maxOf(frameRows, parts.maxOfOrNull { it.y + it.height } ?: 0) + 2
    val theme = CurrentTheme.current
    val density = LocalDensity.current
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val cellPx = theme.gridCellPx(constraints.maxWidth)
            val rowPx = theme.gridRowPx(cellPx)
            val gapPx = theme.gridColumnGapPx()
            val rowGapPx = theme.gridRowGapPx()
            fun left(column: Int) = with(density) { (column * (cellPx + gapPx)).toDp() }
            fun top(row: Int) = with(density) { (row * (rowPx + rowGapPx)).toDp() }
            fun spanX(count: Int) = with(density) { (count * cellPx + (count - 1).coerceAtLeast(0) * gapPx).toDp() }
            fun spanY(count: Int) = with(density) { (count * rowPx + (count - 1).coerceAtLeast(0) * rowGapPx).toDp() }
            Box(modifier = Modifier.width(spanX(TileSize.FULL)).height(spanY(rows))) {
                // The zone's tile behind its frame's cells
                Box(modifier = Modifier.width(spanX(size.width)).height(spanY(frameRows))) { background() }
                for (y in 0 until rows) for (x in 0 until TileSize.FULL) {
                    val inFrame = x < size.width && y < frameRows
                    Box(modifier = Modifier.offset(left(x), top(y)).width(spanX(1)).height(spanY(1)).alpha(if (inFrame) 0.6f else 1f)) { theme.GridCell() }
                }
                parts.forEachIndexed { index, part ->
                    val choose = { onChoose(if (chosen == index) null else index) }
                    Box(modifier = Modifier.offset(left(part.x), top(part.y)).width(spanX(part.width)).height(spanY(part.height))) {
                        // A page's tile frame, made to fill its cells exactly, as the page's grid draws it
                        theme.GridTile(if (chosen == index) GridTileState.CHOSEN else if (chosen != null) GridTileState.ASIDE else GridTileState.PLAIN) {
                            theme.ToolCardContainer(form = app.treelune.core.look.TileForm.TEXT, texture = null, color = null, seed = "$index",
                                onClick = choose, onLongClick = choose) {
                                // Its letter, then its title, cut where it does not hold
                                Column(modifier = Modifier.fillMaxSize().padding(UI.Space.XS), verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    UI.Text(letter(index), TextType.STRONG, maxLines = 1, textAlign = TextAlign.Center)
                                    UI.Text(title(part), TextType.CAPTION, maxLines = 2, fillMaxWidth = true, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

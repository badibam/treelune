package app.treelune.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.treelune.core.fields.settings.SettingEditor
import app.treelune.core.gestures.PieceCheck
import app.treelune.core.gestures.PieceGestures
import app.treelune.core.look.TilePieces
import app.treelune.core.look.TileSize
import app.treelune.core.look.ZoneTileBody
import app.treelune.core.strings.StringsContext
import app.treelune.core.themes.IconColor
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import org.json.JSONArray

/**
 * How many of [pieces] a zone's tile of [size] shows (docs/design/icon-tiles.md): in icons, as
 * many as hold after the zone's own icon (IconStrips.fitting, stripCells); with text, as many as
 * the cells under its header hold, in text or in [icons] (ZoneTileBody.room), none on one row in text (4×1, 2×1),
 * all when it follows its content.
 */
fun shownPieces(size: TileSize, pieces: List<ListedPiece>, icons: Boolean): Int = when {
    size.inIcons -> (IconStrips.fitting(size.length, listOf(1) + stripCells(pieces)) - 1).coerceAtLeast(0)
    icons -> ZoneTileBody.room(size, true)?.let { room ->
        ZoneTileBody.icons(room, pieces.map { paired(it) }, ZoneTileBody.besideHeader(size, true)).placed.size
    } ?: 0
    else -> ZoneTileBody.room(size, false)?.let { room -> ZoneTileBody.plan(room, pieces.map { it.summary }).placed.size } ?: 0
}

/**
 * The editor of a zone's tile pieces in its config (TilePieces): the pieces listed in their order,
 * moved by their grip, each with its form — its icon, with its summary (which a piece without a
 * second cell, a Chart, shows with text alone, said under it), or its icon that acts where its
 * thing has gestures —, its gesture where it has several, and its removal; a piece no longer in
 * the zone says so; each says its type under its name (« Suivi », « Tâche »). Under them, « Add a
 * piece », the thing browser (the Chose brick) floored at the zone and bounded to a piece's kinds,
 * a piece already listed not taken twice; then those the tile does not show at [size], in text or
 * in [icons], named. A zone being created holds nothing yet: nothing is shown.
 */
fun tilePiecesEditor(zoneId: String?, size: TileSize, icons: Boolean, s: StringsContext): SettingEditor = object : SettingEditor {
    @Composable
    override fun Edit(value: Any?, onChange: (Any?) -> Unit) {
        if (zoneId == null) return
        val context = LocalContext.current
        val coordinator = remember { app.treelune.core.coordinator.Coordinator(context) }
        var tiles by remember { mutableStateOf<List<SectionTile>?>(null) }
        LaunchedEffect(zoneId) {
            zonePieceTiles(coordinator, zoneId).onSuccess { tiles = it }.onFailure { UI.Toast(it.message ?: s.shared("error_operation_failed"), app.treelune.core.ui.Duration.LONG) }
        }
        val held = tiles ?: return
        val pieces = TilePieces.read((value as? JSONArray)?.toString())
        PiecesEditor(s.shared("label_zone_tile_pieces"), pieces, held, zoneId, s, onChange = { next -> onChange(TilePieces.write(next)?.let { JSONArray(it) }) }) { listed ->
            // What the tile does not show at its size, named
            val cut = listed.drop(shownPieces(size, listed, icons)).map { it.tile.look.name }
            if (cut.isNotEmpty()) s.shared("zone_tile_pieces_cut").format(cut.joinToString(", ")) else null
        }
    }
}

/**
 * The pieces of a tile being edited under [title], [pieces] found among [held]: listed in their order, moved by
 * their grip, each with its icon, its name, its type under it, its form and its gesture, and its
 * removal; one no longer in [held] says so. Under them « Add a piece », the thing browser floored
 * at [zoneId] or across the app without one (PieceChoice); then what [cut] says of the list.
 */
@Composable
fun PiecesEditor(title: String, pieces: List<TilePieces.Piece>, held: List<SectionTile>, zoneId: String?, s: StringsContext,
                 onChange: (List<TilePieces.Piece>) -> Unit, cut: (List<ListedPiece>) -> String? = { null }) {
    val context = LocalContext.current
    val byId = held.associateBy { it.id }
    fun set(next: List<TilePieces.Piece>) = onChange(next)
    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.padding(UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.Text(title, TextType.SUBTITLE)
            UI.ReorderableColumn(
                items = pieces,
                key = { it.id },
                spacing = UI.Space.S,
                onMove = { from, to -> set(pieces.toMutableList().apply { add(to, removeAt(from)) }) }
            ) { _, piece ->
                val tile = byId[piece.id]
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                    DragHandle()
                    tile?.look?.iconName?.let { UI.ItemIcon(it, IconColor.of(tile.look.iconColor), 20.dp) }
                    Column(modifier = Modifier.weight(1f)) {
                        UI.Text(tile?.look?.name ?: piece.id, TextType.BODY, maxLines = 2)
                        tile?.let { UI.Text(typeOf(it, s, context), TextType.CAPTION, maxLines = 1) }
                        when {
                            tile == null -> UI.Text(s.shared("zone_tile_pieces_gone"), TextType.CAPTION, maxLines = 1)
                            else -> {
                                val gestures = gesturesOf(tile, context)
                                fun change(next: TilePieces.Piece) = set(pieces.map { if (it.id == piece.id) next else it })
                                PieceForm(piece, gestures, s, ::change)
                                // Its summary shows with text alone: in icons it keeps one cell
                                if (!hasSecond(tile)) UI.Text(s.shared("zone_tile_pieces_no_summary"), TextType.CAPTION, maxLines = 2)
                            }
                        }
                    }
                    UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S,
                        onClick = { set(pieces.filter { it.id != piece.id }) })
                }
            }
            // A piece not listed yet, chosen through the browser, added at the end
            var adding by remember { mutableStateOf(false) }
            if (held.any { tile -> pieces.none { it.id == tile.id } }) {
                UI.Button(type = app.treelune.core.ui.ButtonType.DEFAULT, onClick = { adding = true }) { UI.Text(s.shared("zone_tile_pieces_add"), TextType.BODY) }
            }
            if (adding) PieceChoice(zoneId, null, pieces.map { it.id }.toSet(), s, onDismiss = { adding = false }) { id ->
                adding = false
                set(pieces + TilePieces.Piece(id, TilePieces.Form.ICON))
            }
            val listed = pieces.mapNotNull { piece -> byId[piece.id]?.let { ListedPiece(it, piece.form, piece.gesture) } }
            cut(listed)?.let { Box { UI.Text(it, TextType.CAPTION) } }
        }
    }
}

/** The gestures of [tile]'s thing. */
private fun gesturesOf(tile: SectionTile, context: android.content.Context): PieceGestures = when (tile) {
    is SectionTile.Tool -> PieceGestures.ofTool(tile.tool.tooltype, org.json.JSONObject(tile.tool.config_json), context)
    is SectionTile.TaskTile -> PieceGestures.ofTask(context)
    is SectionTile.Routine -> PieceGestures.ofRoutine(tile.routine.invites, context)
    is SectionTile.Variable, is SectionTile.Readout -> PieceGestures.NONE
}

/**
 * The form of [piece], and the gesture it shows where its thing offers several: a form that starts
 * to show a gesture receives the default, written then. A gesture its thing does not offer now (its
 * shortcut gone) shows none chosen, until another is.
 */
@Composable
private fun PieceForm(piece: TilePieces.Piece, gestures: PieceGestures, s: StringsContext, onChange: (TilePieces.Piece) -> Unit) {
    val forms = TilePieces.Form.entries.filter { it != TilePieces.Form.ACTS || gestures.default != null }
    fun label(form: TilePieces.Form) = s.shared("zone_tile_piece_form_${form.key}")
    UI.FormSelection(label = s.shared("label_zone_tile_piece_form"), options = forms.map { label(it) }, selected = label(piece.form), required = true,
        onSelect = { chosen -> onChange(PieceCheck.withGesture(piece.copy(form = forms.first { label(it) == chosen }), piece.gesture, gestures)) })
    if (piece.gesture != null && (gestures.offered.size > 1 || gestures.offered.none { it.name == piece.gesture })) {
        UI.FormSelection(label = s.shared("label_zone_tile_piece_gesture"), options = gestures.offered.map { it.label },
            selected = gestures.offered.firstOrNull { it.name == piece.gesture }?.label ?: "", required = true,
            onSelect = { chosen -> onChange(piece.copy(gesture = gestures.offered.first { it.label == chosen }.name)) })
    }
}

/** What a piece is, as its row says it under its name: a tool's type, a variable, a Task, a routine, a readout. */
private fun typeOf(tile: SectionTile, s: StringsContext, context: android.content.Context): String = when (tile) {
    is SectionTile.Tool -> app.treelune.core.tools.ToolTypeManager.getToolType(tile.tool.tooltype)?.getDisplayName(context) ?: tile.tool.tooltype
    is SectionTile.Variable -> s.shared("reference_kind_variable")
    is SectionTile.TaskTile -> s.shared("reference_kind_task")
    is SectionTile.Routine -> s.shared("reference_kind_routine")
    is SectionTile.Readout -> s.shared("reference_kind_readout")
}

/** The kinds a tile's piece is: what the tile of a zone or a widget lists. */
val PIECE_KINDS = setOf(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, app.treelune.core.selection.ReferenceKind.VARIABLE,
    app.treelune.core.selection.ReferenceKind.TASK, app.treelune.core.selection.ReferenceKind.ROUTINE, app.treelune.core.selection.ReferenceKind.READOUT)

/**
 * A piece chosen through the thing browser, among [PIECE_KINDS]: within the zone [zoneId] when
 * given, across the app otherwise (a widget's); one [listed] already cannot be confirmed.
 */
@Composable
fun PieceChoice(zoneId: String?, start: app.treelune.core.ui.selectors.ThingPath?, listed: Set<String>, s: StringsContext, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    var floor by remember { mutableStateOf<app.treelune.core.ui.selectors.Named?>(null) }
    var path by remember { mutableStateOf(start ?: app.treelune.core.ui.selectors.ThingPath()) }
    LaunchedEffect(zoneId) {
        if (zoneId == null) return@LaunchedEffect
        val zone = app.treelune.core.database.AppDatabase.getDatabase(context).zoneDao().getZoneById(zoneId) ?: return@LaunchedEffect
        floor = app.treelune.core.ui.selectors.Named(zone.id, zone.name)
        path = app.treelune.core.ui.selectors.ThingPath(floor)
    }
    if (zoneId != null && floor == null) return
    val reached = path.kind.takeIf { it in PIECE_KINDS }?.let { path.reference.id }
    UI.Dialog(type = app.treelune.core.ui.DialogType.CONFIRM, confirmEnabled = reached != null && reached !in listed,
        onConfirm = { reached?.let(onPick) }, onCancel = onDismiss) {
        Column(modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.Text(s.shared("zone_tile_pieces_add"), TextType.SUBTITLE)
            app.treelune.core.ui.selectors.ThingBrowser(path, { path = it }, app.treelune.core.fields.ReferenceTarget(PIECE_KINDS, emptyList()), floor = floor)
            if (reached != null && reached in listed) UI.Text(s.shared("zone_tile_pieces_listed"), TextType.CAPTION)
        }
    }
}

package app.treelune.tools.schema.ui

import app.treelune.core.navigation.openThing
import app.treelune.core.drawing.diagram.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.pageScroll
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.schema.SchemaToolType
import app.treelune.core.drawing.diagram.DiagramTouch
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * A schema's page, for reading (docs/TOOLS.md, « Schema »): a linked box opens its thing,
 * a box without a link shows its whole text if it was cut, a group folds and unfolds for the visit
 * without writing anything; a button opens it over the whole screen, where the fingers enlarge it
 * (DiagramFullScreenDialog). What changes the schema goes through its config.
 *
 * Read again when its config changes and when any data does: a box shows the current name of its thing.
 */
@Composable
fun SchemaScreen(toolInstanceId: String, onNavigateBack: () -> Unit, onConfigureClick: () -> Unit) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    val s = remember { Strings.`for`(tool = "schema", context = context) }

    // Its config, null when it cannot be read, and what it draws
    val page by app.treelune.core.ui.rememberReading<Pair<JSONObject?, DiagramReading>>("page:$toolInstanceId:reading") {
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        val loaded = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
        loaded to if (loaded == null) DiagramReading.Problem(tool.error ?: s.shared("tools_loading_config")) else schemaReading(loaded, context)
    }
    val config = page?.first
    val reading = page?.second
    // The config the folded groups were taken from
    var foldedOf by remember { mutableStateOf<String?>(null) }
    // Groups folded for this visit, starting from what the config says; a config changed starts over
    var folded by remember { mutableStateOf<Set<String>?>(null) }
    // The box whose whole text is open in a window
    var opened by remember { mutableStateOf<DiagramTouch.Box?>(null) }
    var full by rememberSaveable { mutableStateOf(false) }
    val pageScrollState = rememberScrollState()

    LaunchedEffect(page) {
        val (loaded, read) = page ?: return@LaunchedEffect
        if (loaded == null || (folded != null && loaded.toString() == foldedOf)) return@LaunchedEffect
        folded = (read as? DiagramReading.Drawn)?.spec?.let { spec -> spec.nodes.filter { it.fold == app.treelune.core.drawing.diagram.DiagramFold.FOLDED && it.id in spec.holders }.map { it.id }.toSet() }.orEmpty()
        foldedOf = loaded.toString()
        opened = null
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(pageScrollState),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        val settings = config?.let { ToolConfigSettings.read(SchemaToolType, it, context) }
        UI.PageHeader(
            title = settings?.string("name") ?: SchemaToolType.getDisplayName(context),
            subtitle = SchemaToolType.pageSubtitle(context, settings?.string("description")),
            icon = settings?.string("icon_name"),
            iconColor = app.treelune.core.themes.IconColor.of(settings?.string(app.treelune.core.themes.IconColor.KEY)),
            leftButton = ButtonAction.BACK,
            rightButton = ButtonAction.CONFIGURE,
            onLeftClick = onNavigateBack,
            onRightClick = onConfigureClick
        )
        when (val read = reading) {
            null -> UI.LoadingIndicator()
            is DiagramReading.Problem -> UI.Text(s.tool("screen_problem").format(read.message), TextType.ERROR)
            is DiagramReading.Drawn -> if (read.spec.nodes.isEmpty()) UI.Text(s.tool("screen_empty"), TextType.CAPTION) else {
                val shownFolded = folded.orEmpty()
                val onTouch: (DiagramTouch) -> Unit = { touch ->
                    when (touch) {
                        is DiagramTouch.Group -> folded = if (touch.folded) shownFolded - touch.id else shownFolded + touch.id
                        // The view scrolls to the other end itself
                        is DiagramTouch.Ref -> Unit
                        is DiagramTouch.Box -> {
                            val thing = touch.open
                            when {
                                touch.cut -> opened = touch
                                // The page it opens stands under the whole screen's window
                                thing != null -> { full = false; scope.launch { openThing(thing, context) } }
                            }
                        }
                    }
                }
                DiagramView(read, shownFolded, onTouch = onTouch, pageScroll = pageScrollState)
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    UI.ActionButton(action = ButtonAction.FULL_SCREEN, display = ButtonDisplay.ICON, size = Size.S) { full = true }
                }
                if (full) DiagramFullScreenDialog(read, shownFolded, onTouch) { full = false }
            }
        }
    }

    opened?.let { box ->
        UI.Dialog(type = DialogType.INFO, onConfirm = { opened = null }, onCancel = { opened = null }) {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(UI.Space.M)
            ) {
                UI.Text(box.text, TextType.BODY)
                box.open?.let { thing ->
                    UI.Button(type = ButtonType.DEFAULT, onClick = {
                        opened = null
                        full = false
                        scope.launch { openThing(thing, context) }
                    }) { UI.Text(s.tool("open_thing"), TextType.LABEL) }
                }
            }
        }
    }
}

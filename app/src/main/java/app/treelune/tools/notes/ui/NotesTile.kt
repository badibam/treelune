package app.treelune.tools.notes.ui

import app.treelune.core.markup.Markup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.strings.Strings
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolTile
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.TileGrid
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.LogManager

/** A note as the tile shows it. */
private data class TileNote(val id: String, val title: String?, val content: String, val position: Int, val timestamp: Long, val group: Any? = null)

/**
 * A notes tool's tile. The summary is a button that opens the tool on a new note, and how many
 * notes there are; the body the notes in their manual order, by halves by default, each its
 * title when the notes take titles, then the start of its text, on the lines its tile gives it
 * (TileItem); all of them when it follows its content. Touching a note opens it.
 */
@Composable
fun rememberNotesTile(tool: ToolInstance, open: (OpenAt) -> Unit): ToolTile {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "notes", context = context) }
    var notes by app.treelune.core.ui.rememberShown<List<TileNote>?>("tile:${tool.id}:notes") { null }
    var version by remember { mutableIntStateOf(0) }
    val titles = remember(tool.config_json) { app.treelune.tools.notes.NotesToolType.hasTitles(org.json.JSONObject(tool.config_json), context) }

    // Grouped, the notes in the order of the page, section after section, without headers (EntryGrouping)
    val groupField = remember(tool.config_json) { app.treelune.core.tools.EntryGrouping.field(org.json.JSONObject(tool.config_json)) }
    LaunchedEffect(tool.id, version, titles, groupField) {
        val result = coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to tool.id,
            "fields" to listOf("id", "name", "timestamp", "data.content", "state.position") + listOfNotNull(groupField?.let { "extra.${it.name}" })))
        if (!result.isSuccess) {
            LogManager.ui("Notes tile ${tool.id}: notes not read: ${result.error}", "ERROR")
            return@LaunchedEffect
        }
        notes = (result.data?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map {
            TileNote(
                id = it["id"] as String,
                title = (it["name"] as? String)?.takeIf { name -> titles && name.isNotBlank() },
                content = (it["data"] as? Map<*, *>)?.get("content") as? String ?: "",
                position = ((it["state"] as? Map<*, *>)?.get("position") as? Number)?.toInt() ?: 0,
                timestamp = (it["timestamp"] as Number).toLong(),
                group = groupField?.let { field -> (it["extra"] as? Map<*, *>)?.get(field.name) }
            )
        }.sortedWith(compareBy<TileNote> { it.position }.thenBy { it.timestamp }).let { sorted ->
            groupField?.let { field -> app.treelune.core.tools.EntryGrouping.sections(field, sorted, { it.group }, s::shared).flatMap { it.items } } ?: sorted
        }
    }
    LaunchedEffect(tool.id) {
        DataChangeNotifier.changes.collect { event ->
            if (event is DataChangeEvent.ToolDataChanged && event.toolInstanceId == tool.id) version++
        }
    }

    return remember(tool.id) {
        object : ToolTile {
            @Composable
            override fun Summary() {
                val loaded = notes ?: return
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
                    UI.Button(type = ButtonType.PRIMARY, size = Size.S, onClick = { open(OpenAt.New) }) {
                        UI.Text(s.tool("tile_new"), TextType.LABEL, maxLines = 1)
                    }
                    UI.Text(
                        when (loaded.size) {
                            0 -> s.tool("tile_empty")
                            1 -> s.tool("tile_count_one")
                            else -> s.tool("tile_count_many").format(loaded.size.toString())
                        },
                        TextType.CAPTION, maxLines = 1
                    )
                }
            }

            // Its one gesture, add: a new entry, as the summary's button does

            @Composable
            override fun Gesture(name: String) = app.treelune.core.gestures.GesturePlay(app.treelune.core.ui.ButtonAction.ADD) { open(OpenAt.New) }

            @Composable
            override fun Body(room: app.treelune.core.look.TileSize.Room) {
                val loaded = notes ?: return
                TileGrid(room, loaded) { note ->
                    // Its text without its marks; under its title, or in its place when the notes take none
                    val text = Markup.plain(note.content).ifBlank { s.tool("content_empty") }
                    app.treelune.core.ui.components.TileItem(
                        note.title ?: text,
                        modifier = Modifier.clickable { open(OpenAt.Entry(note.id)) },
                        text = text.takeIf { note.title != null },
                        mainType = if (note.title != null) TextType.STRONG else TextType.BODY
                    )
                }
            }
        }
    }
}

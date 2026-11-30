package app.treelune.core.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.grid.Grid
import app.treelune.core.strings.Strings
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.ui.*
import app.treelune.core.ui.components.GridLayout

/**
 * The app's settings: four sections, App, AI, Data and System, under a card while Android
 * restricts the app in the background (BackgroundRestrictionCard),
 * each a grid of tiles, an icon and a name, two cells wide. A tile opens its screen through
 * [onOpen], by its id; what the screen is for is said at its top, not on the tile.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    // The Data tile marked as the home screen's settings button is
    LaunchedEffect(Unit) { app.treelune.core.backup.AutoBackup.refresh(context) }
    val backupPending = app.treelune.core.ui.waiting(app.treelune.core.ui.WaitingSource.BACKUP)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(
            title = s.shared("settings_title"),
            leftButton = ButtonAction.BACK,
            onLeftClick = onBack
        )
        // While Android restricts the app in the background: what it stops, the way to the setting
        app.treelune.core.ui.components.BackgroundRestrictionCard()
        SECTIONS.forEach { (title, entries) ->
            UI.Card(type = CardType.SECTION_HEADER) {
                Box(modifier = Modifier.fillMaxWidth().padding(UI.Space.M)) {
                    UI.Text(text = s.shared(title), type = TextType.HEADING)
                }
            }
            // Two tiles a row, each two cells wide and one high
            GridLayout(
                entries,
                entries.mapIndexed { i, entry -> Grid.Tile(entry.id, (i % 2) * 2, i / 2, 2, 1) },
                entries.map { false },
                edit = null
            ) { entry ->
                CurrentTheme.current.ZoneCardContainer(texture = null, color = null, seed = entry.id, onClick = { onOpen(entry.id) }, onLongClick = {}) {
                    UI.TileHeader(entry.icon, null, s.shared(entry.label), waiting = entry.id == "data" && backupPending, running = false, textType = TextType.HEADING)
                }
            }
        }
    }
}

/** A tile of the settings: the id [SettingsScreen] hands back, its Lucide icon, its name's string key. */
private data class SettingsEntry(val id: String, val icon: String, val label: String)

/** The sections, their titles' string keys, and their tiles in order. */
private val SECTIONS = listOf(
    "settings_section_app" to listOf(
        SettingsEntry("ui", "palette", "settings_ui"),
        SettingsEntry("icons", "shapes", "settings_icons"),
        SettingsEntry("format", "calendar-clock", "settings_format")
    ),
    "settings_section_ai" to listOf(
        SettingsEntry("ai_providers", "bot", "settings_ai_providers"),
        SettingsEntry("apis", "plug", "settings_apis"),
        SettingsEntry("github", "git-branch", "settings_github"),
        SettingsEntry("identities", "user-round", "settings_identities"),
        SettingsEntry("ai_limits", "gauge", "settings_ai_limits"),
        SettingsEntry("validation", "shield-check", "settings_validation")
    ),
    "settings_section_data" to listOf(
        SettingsEntry("data", "database", "settings_data"),
        SettingsEntry("write_history", "history", "settings_write_history"),
        SettingsEntry("external_access", "cable", "settings_external_access")
    ),
    "settings_section_system" to listOf(
        SettingsEntry("demo", "presentation", "settings_demo"),
        SettingsEntry("logs", "scroll-text", "settings_logs"),
        SettingsEntry("bug_report", "bug", "settings_bug_report"),
        SettingsEntry("about", "info", "settings_about")
    )
)

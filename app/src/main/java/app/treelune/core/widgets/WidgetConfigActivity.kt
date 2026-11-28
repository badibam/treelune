package app.treelune.core.widgets

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.look.TilePieces
import app.treelune.core.strings.Strings
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.Duration
import app.treelune.core.ui.TextType
import app.treelune.core.ui.ToastLayer
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.PiecesEditor
import app.treelune.core.ui.components.SectionTile
import app.treelune.core.ui.components.appPieceTiles
import app.treelune.core.ui.sound.UISoundsLoader
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * A widget's settings (docs/UI.md, « Widgets »): opened by Android when the widget is placed,
 * and from the widget's own « Settings » on Android 12 and later, or by a touch on a widget left
 * with nothing to show. Its pieces chosen anywhere in the app, with the editor of a zone's tile,
 * and whether their names show; saving writes its row and draws it, the widget then staying; a
 * widget being placed whose settings are left without saving is taken off by Android.
 */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Left without saving, a widget being placed is taken off
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        CurrentTheme.systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        setContent {
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            androidx.compose.runtime.SideEffect { CurrentTheme.systemDark = systemDark }
            MaterialTheme(colorScheme = CurrentTheme.getCurrentColorScheme()) {
                UI.FullScreen {
                    UISoundsLoader()
                    WidgetConfigScreen(id, onSaved = {
                        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        finish()
                    }, onCancel = { finish() })
                    ToastLayer()
                }
            }
        }
    }
}

/** The settings of the widget [id]: its pieces and their names, then Save and Cancel. */
@Composable
private fun WidgetConfigScreen(id: Int, onSaved: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf<List<SectionTile>?>(null) }
    var pieces by remember { mutableStateOf<List<TilePieces.Piece>?>(null) }
    var names by remember { mutableStateOf(true) }
    LaunchedEffect(id) {
        appPieceTiles(coordinator).onSuccess { tiles -> held = tiles.map { it.second } }
            .onFailure { UI.Toast(it.message ?: s.shared("error_operation_failed"), Duration.LONG) }
        val result = coordinator.processUserAction("widgets.get", mapOf(WidgetService.ID to id))
        if (!result.isSuccess) {
            UI.Toast(result.error ?: s.shared("error_operation_failed"), Duration.LONG)
            return@LaunchedEffect
        }
        pieces = TilePieces.read((result.data?.get(TilePieces.KEY) as? List<*>)?.let { JSONArray(it).toString() })
        names = result.data?.get(WidgetService.NAMES) as? Boolean ?: true
    }
    val shown = pieces
    val all = held
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = UI.Space.XL),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.Text(s.shared("widget_settings_title"), TextType.TITLE, fillMaxWidth = true, textAlign = TextAlign.Center)
        UI.Text(s.shared("widget_settings_intro"), TextType.BODY, fillMaxWidth = true)
        if (shown == null || all == null) {
            UI.Text(s.shared("tools_loading"), TextType.BODY)
            return@Column
        }
        PiecesEditor(s.shared("widget_settings_pieces"), shown, all, zoneId = null, s = s, onChange = { pieces = it })
        Column(modifier = Modifier.fillMaxWidth()) { UI.Switch(names, { names = it }, s.shared("widget_settings_names")) }
        UI.FormActions {
            UI.ActionButton(action = ButtonAction.SAVE, onClick = {
                scope.launch {
                    val result = coordinator.processUserAction("widgets.set", mapOf(
                        WidgetService.ID to id,
                        TilePieces.KEY to TilePieces.write(shown)?.let { JSONArray(it) },
                        WidgetService.NAMES to names
                    ))
                    if (result.isSuccess) onSaved() else UI.Toast(result.error ?: s.shared("error_operation_failed"), Duration.LONG)
                }
            })
            UI.ActionButton(action = ButtonAction.CANCEL, onClick = onCancel)
        }
    }
}

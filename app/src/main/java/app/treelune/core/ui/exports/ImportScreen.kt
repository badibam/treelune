package app.treelune.core.ui.exports

import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.backup.PartElement
import app.treelune.core.backup.PartImport
import app.treelune.core.backup.PartLinks
import app.treelune.core.backup.PartSelection
import app.treelune.core.backup.PartTree
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.github.RecipeFiles
import app.treelune.core.github.RecipeSecret
import app.treelune.core.github.ui.AskedSecrets
import app.treelune.core.navigation.Navigator
import app.treelune.core.navigation.Place
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * What the file holds, as the service read it.
 *
 * @property held Each identity of the file the app holds, by its id: whether the app's is the same
 * @property heldApis Each API of the file the app holds, by its id: whether the app's is the same but for its key
 * @property takenApiNames The names of the app's APIs, which one arriving cannot take
 * @property recipes How each session recipe of the file would arrive, by its name
 * @property recipesUnread Why the GitHub repository cannot be read: no recipe can arrive then
 * @property apiSecrets The secrets each API's recipe asks for, by the API's id
 * @property lookUnknown What a restore would replace in the look, the app not having it, in words
 */
private data class Read(val tree: PartTree, val partial: Boolean, val takenNames: Set<String>, val held: Map<String, Boolean>,
    val heldApis: Map<String, Boolean>, val takenApiNames: Set<String>, val heldPacks: Map<String, Boolean> = emptyMap(), val heldBackgrounds: Map<String, Boolean> = emptyMap(), val lookUnknown: List<String> = emptyList(),
    val recipes: Map<String, RecipeArriving> = emptyMap(), val recipesUnread: String? = null, val apiSecrets: Map<String, List<RecipeSecret>> = emptyMap())

/**
 * A session recipe of the file.
 *
 * @property state How it stands beside the repository's, null when that cannot be read
 * @property answering Whether an AI provider of the app already runs it
 */
private data class RecipeArriving(val state: RecipeFiles.Held?, val secrets: List<RecipeSecret>, val answering: Boolean)

/** A zone of the app a zone of the file may go into. */
private data class AppZone(val id: String, val name: String, val group: String?)

/** What arrived, as the import answers it; [otherNames] each API and event arrived under another name. */
private data class Imported(val zones: Int, val elements: Int, val entries: Int, val filesMissing: Int, val identitiesAdded: Int, val identitiesReplaced: Int,
    val apisAdded: Int, val apisReplaced: Int, val otherNames: Map<String, String>,
    val linkIds: List<String>, val links: app.treelune.core.files.LinkSearch.Report?,
    val packsAdded: Int = 0, val packsReplaced: Int = 0, val packsMissing: List<String> = emptyList(),
    val backgroundsAdded: Int = 0, val backgroundsReplaced: Int = 0,
    val recipesAdded: Int = 0, val recipesReplaced: Int = 0, val providersMade: List<String> = emptyList(),
    val secretsMissing: List<RecipeSecret> = emptyList(), val secretsPage: String? = null, val secretsUnread: String? = null)

private val SelectionSaver: Saver<PartSelection?, String> = Saver(
    save = { it?.toJson()?.toString() ?: "" },
    restore = { saved -> saved.takeIf { it.isNotEmpty() }?.let { PartSelection.read(JSONObject(it)) } }
)

private val ArrivalsSaver: Saver<Map<String, String>, String> = Saver(
    save = { JSONObject(it).toString() },
    restore = { saved -> JSONObject(saved).let { json -> json.keys().asSequence().associateWith { json.getString(it) } } }
)

/**
 * The import of the file at [uri] (docs/DATA.md, « A part of the app »). A whole backup offers
 * to take a part back, the default, or to restore everything, which replaces the whole app after
 * a confirmation and restarts it; a share only offers a part. A part is taken with the same boxes
 * as the export's, a share ticked whole, a whole backup not at all; each zone ticked goes into a
 * new zone or into one of the app's, one of the same name first in the list. Under an element,
 * how it will arrive: a variable whose name is taken under another, a tool that may send
 * notifications, an identity added, the same as the app's, or different from it — kept then, or
 * replaced when chosen; an API likewise, or under another name when its own is taken, never with
 * its key; a Task switched off; a session recipe into the GitHub repository, kept or replaced
 * there likewise, with the secrets it asks for and the AI provider made for it, unticked while the
 * repository cannot be read. Everything else is added, nothing replaced (backup.import_part).
 */
@Composable
fun ImportScreen(uri: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val scope = rememberCoroutineScope()

    var read by remember { mutableStateOf<Read?>(null) }
    var readError by remember { mutableStateOf<String?>(null) }
    var fileName by remember { mutableStateOf<String?>(null) }
    var appZones by remember { mutableStateOf<List<AppZone>>(emptyList()) }
    var selection by rememberSaveable(stateSaver = SelectionSaver) { mutableStateOf<PartSelection?>(null) }
    var arrivals by rememberSaveable(stateSaver = ArrivalsSaver) { mutableStateOf(emptyMap<String, String>()) }
    // The identities the app holds, different, chosen to be replaced; the others kept
    var replaced by rememberSaveable { mutableStateOf(listOf<String>()) }
    // The APIs the app holds, different, chosen to be replaced, as the identities
    var replacedApis by rememberSaveable { mutableStateOf(listOf<String>()) }
    // The icon packs the app holds, different, chosen to be replaced, as the identities
    var replacedPacks by rememberSaveable { mutableStateOf(listOf<String>()) }
    // The scenes and lots the app holds, different, chosen to be replaced, as the packs
    var replacedBackgrounds by rememberSaveable { mutableStateOf(listOf<String>()) }
    // The session recipes the repository holds, different, chosen to be replaced, as the packs
    var replacedRecipes by rememberSaveable { mutableStateOf(listOf<String>()) }
    // The session recipes no AI provider is to be made for: one is by default
    var withoutProvider by rememberSaveable { mutableStateOf(listOf<String>()) }
    var opened by rememberSaveable { mutableStateOf(listOf<String>()) }
    var running by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<Imported?>(null) }
    // A whole backup may also restore everything, which a part never does
    var restore by rememberSaveable { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        fileName = withContext(Dispatchers.IO) {
            try {
                context.contentResolver.query(Uri.parse(uri), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        val coordinator = Coordinator(context)
        @Suppress("UNCHECKED_CAST")
        appZones = (coordinator.processUserAction("zones.list").data?.get("zones") as? List<Map<String, Any?>>).orEmpty()
            .map { AppZone(it["id"] as String, it["name"] as String, it["group"] as? String) }
        val result = coordinator.processUserAction("backup.tree", mapOf("uri" to uri))
        if (!result.isSuccess) {
            readError = result.error ?: ""
            return@LaunchedEffect
        }
        val data = result.data!!
        @Suppress("UNCHECKED_CAST")
        val tree = PartTree.read(JsonUtils.toJSONObject(data["tree"] as Map<String, Any?>))
        val partial = data["partial"] as Boolean
        @Suppress("UNCHECKED_CAST")
        read = Read(tree, partial, (data["taken_variable_names"] as List<String>).toSet(), (data["identities"] as Map<String, String>).mapValues { it.value == "same" },
            (data["apis"] as Map<String, String>).mapValues { it.value == "same" }, (data["taken_api_names"] as List<String>).toSet(),
            ((data["icon_packs"] as? Map<String, String>).orEmpty()).mapValues { it.value == "same" },
            (data["backgrounds"] as Map<String, String>).mapValues { it.value == "same" }, data["look_unknown"] as List<String>,
            ((data["recipe_arrivals"] as Map<String, Any?>)["recipes"] as Map<String, Map<String, Any?>>).mapValues { (_, recipe) ->
                RecipeArriving((recipe["state"] as String?)?.let { RecipeFiles.Held.valueOf(it.uppercase()) }, RecipeSecret.read(recipe["secrets"]), recipe["answering"] == true)
            }, (data["recipe_arrivals"] as Map<String, Any?>)["unread"] as String?,
            (data["api_secrets"] as Map<String, Any?>).mapValues { RecipeSecret.read(it.value) })
        // A share is meant whole, its entries included; a whole backup is taken from piece by piece
        if (selection == null) selection = if (partial) everything(tree).let { if (read?.recipesUnread != null) it.copy(recipes = emptySet()) else it } else PartSelection(emptySet(), emptyMap(), emptySet(), emptySet(), emptySet())
    }

    val shown = read
    val chosen = selection
    val left = if (shown != null && chosen != null) PartLinks.left(shown.tree.links, chosen) else emptySet()
    val blocking = left.count { it.blocking }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(title = s.shared("share_import_title"), subtitle = fileName, icon = null, leftButton = ButtonAction.BACK, rightButton = null, onLeftClick = onBack, onRightClick = null)

        when {
            readError != null -> Column(modifier = Modifier.padding(horizontal = UI.Space.L)) { UI.Text(readError!!, TextType.ERROR) }
            shown == null || chosen == null -> UI.LoadingIndicator()
            else -> {
                Column(modifier = Modifier.padding(horizontal = UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    if (!shown.partial) UI.BooleanField(
                        label = s.shared("share_import_mode"),
                        value = !restore,
                        onValueChange = { restore = !it },
                        trueLabel = s.shared("share_import_part_mode"),
                        falseLabel = s.shared("share_import_restore_mode")
                    )
                    UI.Text(s.shared(if (restore) "share_import_restore_help" else "share_import_part_help"), if (restore) TextType.WARNING else TextType.CAPTION)
                    if (restore) shown.lookUnknown.forEach { UI.Text(it, TextType.WARNING) }
                }
                if (restore) {
                    Column(modifier = Modifier.padding(horizontal = UI.Space.L)) {
                        UI.FormActions {
                            UI.Button(type = ButtonType.DANGER, size = Size.M, state = if (running) ComponentState.DISABLED else ComponentState.NORMAL, onClick = { confirmRestore = true }) {
                                UI.Text(s.shared(if (running) "message_loading" else "share_import_restore_mode"), TextType.BODY)
                            }
                        }
                    }
                    return@Column
                }

                // The variables ticked, under the name each arrives with
                val variables = shown.tree.elements.filter { it.kind == PartElement.Kind.VARIABLE && it.id in chosen.variables }
                val names = PartImport.arrivalNames(variables.map { it.id to it.name }, shown.takenNames)

                PartTreeChoice(
                    // No recipe can be ticked while the repository cannot be read: the note above them says why
                    shown.tree, chosen, { selection = if (shown.recipesUnread != null) it.copy(recipes = emptySet()) else it }, opened, { opened = it }, left,
                    recipesNote = shown.recipesUnread?.let { why -> {
                        UI.Text(s.shared("share_import_recipes_unread").format(why), TextType.WARNING)
                        UI.Button(type = ButtonType.DEFAULT, onClick = { Navigator.push(Place.SettingsPage("github")) }) { UI.Text(s.shared("share_import_recipes_settings"), TextType.LABEL) }
                    } },
                    zoneExtra = { zone -> Arrival(zone, appZones, arrivals[zone.id]) { arrivals = if (it == null) arrivals - zone.id else arrivals + (zone.id to it) } },
                    elementExtra = { element ->
                        when {
                            element.kind == PartElement.Kind.VARIABLE && names[element.id] != element.name ->
                                UI.Text(s.shared("share_import_variable_renamed").format(names[element.id]), TextType.CAPTION)
                            element.kind == PartElement.Kind.TOOL && element.tooltype?.let { ToolTypeManager.getToolType(it)?.getScheduler() } != null ->
                                UI.Text(s.shared("share_import_notifications"), TextType.CAPTION)
                            element.kind == PartElement.Kind.IDENTITY -> IdentityArrival(shown.held[element.id], element.id in replaced) { on ->
                                replaced = if (on) replaced + element.id else replaced - element.id
                            }
                            element.kind == PartElement.Kind.API -> {
                                ApiArrival(shown.heldApis[element.id], PartImport.freeName(element.name, shown.takenApiNames),
                                    element.name, element.id in replacedApis) { on ->
                                    replacedApis = if (on) replacedApis + element.id else replacedApis - element.id
                                }
                                AskedSecrets(shown.apiSecrets[element.id].orEmpty())
                            }
                            element.kind == PartElement.Kind.RECIPE -> shown.recipes[element.id]?.let { recipe ->
                                RecipeArrival(recipe, element.id in replacedRecipes, { on -> replacedRecipes = if (on) replacedRecipes + element.id else replacedRecipes - element.id },
                                    element.id !in withoutProvider, { on -> withoutProvider = if (on) withoutProvider - element.id else withoutProvider + element.id })
                            }
                            // A pack the app holds, different: kept, or replaced; offered only then
                            element.kind == PartElement.Kind.PACK && shown.heldPacks[element.id] == false -> Column(modifier = Modifier.padding(start = UI.Space.L)) {
                                UI.Text(s.shared("share_import_pack_differs"), TextType.CAPTION)
                                UI.Switch(checked = element.id in replacedPacks, onCheckedChange = { on ->
                                    replacedPacks = if (on) replacedPacks + element.id else replacedPacks - element.id
                                }, label = s.shared("share_import_pack_replace"))
                            }
                            element.kind == PartElement.Kind.BACKGROUND && shown.heldBackgrounds[element.id] == false -> Column(modifier = Modifier.padding(start = UI.Space.L)) {
                                UI.Text(s.shared("share_import_background_differs"), TextType.CAPTION)
                                UI.Switch(checked = element.id in replacedBackgrounds, onCheckedChange = { on ->
                                    replacedBackgrounds = if (on) replacedBackgrounds + element.id else replacedBackgrounds - element.id
                                }, label = s.shared("share_import_pack_replace"))
                            }
                        }
                    }
                )

                Column(modifier = Modifier.padding(horizontal = UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    if (shown.tree.demoLeftOut) UI.Text(s.shared("share_import_demo_left_out"), TextType.CAPTION)
                    BlockingLinks(shown.tree, left, "share_import_links_left_one", "share_import_links_left_other")
                    UI.FormActions {
                        UI.Button(
                            type = ButtonType.PRIMARY,
                            size = Size.M,
                            // A part brings a zone, or one of the things beside the zones alone
                            state = if (!running && !chosen.isEmpty && blocking == 0) ComponentState.NORMAL else ComponentState.DISABLED,
                            onClick = {
                                running = true
                                scope.launch {
                                    val result = Coordinator(context).processUserAction("backup.import_part", mapOf(
                                        "uri" to uri,
                                        "selection" to JsonUtils.toMap(chosen.toJson()),
                                        // Only the zones ticked arrive: an arrival kept for one unticked would name nothing
                                        "arrivals" to arrivals.filterKeys { it in chosen.zones },
                                        "replace_identities" to replaced.filter { it in chosen.identities && shown.held[it] == false },
                                        "replace_apis" to replacedApis.filter { it in chosen.apis && shown.heldApis[it] == false },
                                        "replace_packs" to replacedPacks.filter { it in chosen.packs && shown.heldPacks[it] == false },
                                        "replace_backgrounds" to replacedBackgrounds.filter { it in chosen.backgrounds && shown.heldBackgrounds[it] == false },
                                        "replace_recipes" to replacedRecipes.filter { it in chosen.recipes && shown.recipes[it]?.state == RecipeFiles.Held.DIFFERENT },
                                        "recipe_providers" to chosen.recipes.filter { it !in withoutProvider && shown.recipes[it]?.answering == false }
                                    ))
                                    running = false
                                    if (result.isSuccess) {
                                        val data = result.data!!
                                        @Suppress("UNCHECKED_CAST")
                                        imported = Imported((data["zones"] as Number).toInt(), (data["elements"] as Number).toInt(),
                                            (data["entries"] as Number).toInt(), (data["files_missing"] as Number).toInt(),
                                            (data["identities_added"] as Number).toInt(), (data["identities_replaced"] as Number).toInt(),
                                            (data["apis_added"] as Number).toInt(), (data["apis_replaced"] as Number).toInt(),
                                            data["other_names"] as Map<String, String>,
                                            data["link_ids"] as List<String>,
                                            (data["links"] as? Map<*, *>)?.let { app.treelune.core.files.LinkSearch.Report.of(it) },
                                            (data["packs_added"] as Number).toInt(), (data["packs_replaced"] as Number).toInt(),
                                            (data["packs_missing"] as List<String>),
                                            (data["backgrounds_added"] as Number).toInt(), (data["backgrounds_replaced"] as Number).toInt(),
                                            (data["recipes_added"] as Number).toInt(), (data["recipes_replaced"] as Number).toInt(), data["providers_made"] as List<String>,
                                            RecipeSecret.read(data["secrets_missing"]), data["secrets_page"] as? String, data["secrets_unread"] as? String)
                                    } else UI.Toast(result.error ?: "", app.treelune.core.ui.Duration.LONG)
                                }
                            }
                        ) {
                            UI.Text(s.shared(if (running) "message_loading" else "share_import_button"), TextType.BODY)
                        }
                    }
                }
            }
        }
    }

    if (confirmRestore) {
        UI.ConfirmDialog(
            title = s.shared("share_import_restore_mode"),
            message = s.shared("backup_import_confirm"),
            confirmText = s.shared("action_confirm"),
            cancelText = s.shared("action_cancel"),
            onConfirm = {
                confirmRestore = false
                running = true
                scope.launch {
                    // The service reads the file itself: a zip, or an older .json
                    val result = Coordinator(context).processUserAction("backup.import", mapOf("uri" to uri))
                    running = false
                    if (result.isSuccess) {
                        // Said once the app has started again (Toasts.showAfterRestart)
                        val unreachable = (result.data?.get("links_unreachable") as? Number)?.toInt() ?: 0
                        val lookUnknown = (result.data?.get("look_unknown") as? List<*>).orEmpty()
                        app.treelune.core.ui.Toasts.showAfterRestart(context, s.shared("backup_import_success") +
                            lookUnknown.joinToString("") { " $it" } +
                            (if (unreachable > 0) " " + s.shared("backup_import_links_unreachable").format(unreachable) else ""))
                        // Every screen reads the restored data from a clean start
                        app.treelune.core.ui.screens.settings.restartApp(context)
                    } else UI.Toast(result.error ?: "", app.treelune.core.ui.Duration.LONG)
                }
            },
            onDismiss = { confirmRestore = false }
        )
    }

    imported?.let { done ->
        UI.Dialog(type = DialogType.INFO, onConfirm = onBack, onCancel = onBack) {
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
                UI.Text(s.shared("share_import_done"), TextType.BODY)
                UI.Text(s.shared("share_import_done_counts").format(done.zones, done.elements, done.entries), TextType.CAPTION)
                if (done.identitiesAdded + done.identitiesReplaced > 0)
                    UI.Text(s.shared("share_import_done_identities").format(done.identitiesAdded, done.identitiesReplaced), TextType.CAPTION)
                if (done.apisAdded + done.apisReplaced > 0)
                    UI.Text(s.shared("share_import_done_apis").format(done.apisAdded, done.apisReplaced), TextType.CAPTION)
                if (done.packsAdded + done.packsReplaced > 0)
                    UI.Text(s.shared("share_import_done_packs").format(done.packsAdded, done.packsReplaced), TextType.CAPTION)
                if (done.backgroundsAdded + done.backgroundsReplaced > 0)
                    UI.Text(s.shared("share_import_done_backgrounds").format(done.backgroundsAdded, done.backgroundsReplaced), TextType.CAPTION)
                if (done.recipesAdded + done.recipesReplaced > 0)
                    UI.Text(s.shared("share_import_done_recipes").format(done.recipesAdded, done.recipesReplaced), TextType.CAPTION)
                if (done.providersMade.isNotEmpty())
                    UI.Text(s.shared("share_import_done_providers").format(done.providersMade.joinToString(", ")), TextType.CAPTION)
                app.treelune.core.github.ui.MissingSecrets(done.secretsMissing, done.secretsPage)
                done.secretsUnread?.let { UI.Text(s.shared("api_secrets_unread").format(it), TextType.WARNING) }
                if (done.packsMissing.isNotEmpty()) UI.Text(s.shared("share_import_packs_missing").format(done.packsMissing.joinToString(", ")), TextType.WARNING)
                done.otherNames.forEach { (name, arrived) -> UI.Text(s.shared("share_import_done_renamed").format(name, arrived), TextType.CAPTION) }
                if (done.filesMissing > 0) UI.Text(s.shared("share_import_files_missing").format(done.filesMissing), TextType.WARNING)
                done.links?.let { app.treelune.core.files.LinkSearchResult(it, done.linkIds) }
            }
        }
    }
}

/**
 * Where [zone] arrives: a new zone, or one of [appZones] — [into] the one chosen, null for a new
 * one. The app's zones of the same name come first in the list.
 */
@Composable
private fun Arrival(zone: PartTree.Zone, appZones: List<AppZone>, into: String?, onInto: (String?) -> Unit) {
    if (appZones.isEmpty()) return
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val listed = appZones.sortedBy { if (it.name == zone.name) 0 else 1 }
    Column(modifier = Modifier.padding(start = UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        UI.BooleanField(
            label = s.shared("share_import_into"),
            value = into == null,
            onValueChange = { new -> onInto(if (new) null else listed.first().id) },
            trueLabel = s.shared("share_import_new_zone"),
            falseLabel = s.shared("share_import_existing_zone")
        )
        if (into != null) UI.SectionedSelection(
            label = s.shared("share_import_zone_pick"),
            options = listed.map { it.name },
            sections = listed.map { it.group },
            selected = listed.indexOfFirst { it.id == into }.takeIf { it >= 0 },
            onSelect = { onInto(listed[it].id) },
            required = true
        )
    }
}

/**
 * How an identity of the file arrives, as the app holds it: [same] null when it does not, true
 * when its own is the same, false when it differs — kept then, or replaced as [replace] says.
 */
@Composable
private fun IdentityArrival(same: Boolean?, replace: Boolean, onReplace: (Boolean) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    when (same) {
        null -> UI.Text(s.shared("share_import_identity_new"), TextType.CAPTION)
        true -> UI.Text(s.shared("share_import_identity_same"), TextType.CAPTION)
        false -> Column(modifier = Modifier.padding(start = UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared("share_import_identity_differs"), TextType.CAPTION)
            UI.BooleanField(
                label = s.shared("share_import_identity_choice"),
                value = !replace,
                onValueChange = { keep -> onReplace(!keep) },
                trueLabel = s.shared("share_import_identity_keep"),
                falseLabel = s.shared("share_import_identity_replace")
            )
            if (replace) UI.Text(s.shared("share_import_identity_replace_help"), TextType.WARNING)
        }
    }
}

/**
 * How an API of the file arrives, as the app holds it: [same] null when it does not — under
 * [arriving], its own [name] or a free one —, true when its own is the same, false when it
 * differs — kept then, or replaced as [replace] says. Never with its key.
 */
@Composable
private fun ApiArrival(same: Boolean?, arriving: String, name: String, replace: Boolean, onReplace: (Boolean) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    when (same) {
        null -> UI.Text(if (arriving == name) s.shared("share_import_api_new") else s.shared("share_import_api_renamed").format(arriving), TextType.CAPTION)
        true -> UI.Text(s.shared("share_import_api_same"), TextType.CAPTION)
        false -> Column(modifier = Modifier.padding(start = UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(s.shared("share_import_api_differs"), TextType.CAPTION)
            UI.BooleanField(
                label = s.shared("share_import_api_choice"),
                value = !replace,
                onValueChange = { keep -> onReplace(!keep) },
                trueLabel = s.shared("share_import_identity_keep"),
                falseLabel = s.shared("share_import_identity_replace")
            )
            if (replace) UI.Text(s.shared("share_import_api_replace_help"), TextType.WARNING)
        }
    }
}

/**
 * How a session recipe of the file arrives in the GitHub repository: written there, there
 * already, or different from the one there — kept then, or replaced as [replace] says; what it
 * asks for; and the AI provider made for it, as [provider] says, unless one already runs it.
 */
@Composable
private fun RecipeArrival(recipe: RecipeArriving, replace: Boolean, onReplace: (Boolean) -> Unit, provider: Boolean, onProvider: (Boolean) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    Column(modifier = Modifier.padding(start = UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        when (recipe.state) {
            null -> {}
            RecipeFiles.Held.NEW -> UI.Text(s.shared("share_import_recipe_new"), TextType.CAPTION)
            RecipeFiles.Held.SAME -> UI.Text(s.shared("share_import_recipe_same"), TextType.CAPTION)
            RecipeFiles.Held.DIFFERENT -> {
                UI.Text(s.shared("share_import_recipe_differs"), TextType.CAPTION)
                UI.Switch(checked = replace, onCheckedChange = onReplace, label = s.shared("share_import_recipe_replace"))
            }
        }
        UI.Text(s.shared("share_import_recipe_program"), TextType.WARNING)
        AskedSecrets(recipe.secrets)
        if (recipe.answering) UI.Text(s.shared("share_import_recipe_provider_held"), TextType.CAPTION)
        else UI.Checkbox(checked = provider, onCheckedChange = onProvider, label = s.shared("share_import_recipe_provider"))
        UI.Text(s.shared("share_import_recipe_undo"), TextType.CAPTION)
    }
}

/** Everything [tree] holds ticked, each tool with its entries when it has some. */
private fun everything(tree: PartTree): PartSelection = PartSelection(
    tree.zones.map { it.id }.toSet(),
    tree.elements.filter { it.kind == PartElement.Kind.TOOL }.associate { it.id to (it.entries > 0) },
    tree.elements.filter { it.kind == PartElement.Kind.VARIABLE }.map { it.id }.toSet(),
    tree.elements.filter { it.kind == PartElement.Kind.ROUTINE }.map { it.id }.toSet(),
    tree.identities.map { it.id }.toSet(),
    tree.elements.filter { it.kind == PartElement.Kind.TASK }.map { it.id }.toSet(),
    tree.apis.map { it.id }.toSet(),
    tree.zones.map { it.id }.toSet(),
    tree.packs.map { it.id }.toSet(),
    tree.backgrounds.map { it.id }.toSet(),
    tree.recipes.map { it.id }.toSet()
)

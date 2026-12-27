package app.treelune.core.ui.selectors

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.launch
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.LogManager

/**
 * One place one level down: where it leads, what situates it (a tool's zone, that it is a
 * variable), in a zone the group it sits in, null outside the zone's groups, and for a zone or a
 * tool the icon it is shown by, in its colour.
 */
/** A zone of the flat choice of an event: its section's title (null without titles) and its events. */
private data class FlatZone(val zone: Named, val section: String?, val events: List<Place>)

private data class Place(
    val path: ThingPath,
    val detail: String? = null,
    val group: String? = null,
    val icon: String? = null,
    val iconColor: app.treelune.core.themes.TagColor? = null
)

/**
 * The one way to reach a thing of the app (the Chose brick, docs/BRICKS.md), for the pointer and
 * the REFERENCE field: the trail App › zone › tool › entry, each step a way back up, and the places
 * one level down, among those that lead to something [target] takes (references.choices). In a
 * zone, its tools then its variables, group by group as its screen shows them, those outside any
 * group last. An entry is searched by its label. Where rows of views are taken (ROW), a tool
 * leads to its views too, above its entries, and a view to its rows, searched alike.
 *
 * With [fields], an entry has a last notch: its fields that [fields] accepts (a file field of
 * the kinds expected), one of which the path then reaches.
 *
 * It only moves [path]: what the place reached means, and whether it can be chosen, is the
 * caller's. With [series], the variables offered are those with a series, a reading's source.
 * With [floor], a zone, the browser never goes above it: the trail starts there (a zone's tile's
 * pieces, chosen in that zone). Beside a zone's tools stand its Tasks, routines and readouts when
 * [target] takes them, each with its kind under its name.
 */
@Composable
fun ThingBrowser(path: ThingPath, onPath: (ThingPath) -> Unit, target: ReferenceTarget, fields: ((app.treelune.core.fields.FieldDefinition) -> Boolean)? = null, series: Boolean = false,
                 floor: Named? = null) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var query by rememberSaveable(path.tool?.id, path.view?.id) { mutableStateOf("") }
    // Reloaded, never saved: null while they are read
    var places by remember { mutableStateOf<List<Place>?>(null) }
    var groups by remember { mutableStateOf<List<String>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    val searching = path.kind == ReferenceKind.TOOL_INSTANCE && (ReferenceKind.ENTRY in target.kinds || path.view != null)
    // An entry's fields, the last notch, when asked for
    val fieldNotch = fields != null && path.entry != null && path.field == null
    val entryFields = rememberToolFields(path.tool?.id?.takeIf { fieldNotch })
    // Nothing is listed below a place when nothing deeper is taken (a tool, for the pointer)
    val deeper = target.kinds.any { it in path.kind.below } || fieldNotch
    // An event alone is chosen flat, from the app: each zone that has events, its events under it
    val eventsFlat = target.kinds == setOf(ReferenceKind.EVENT) && path.kind == ReferenceKind.APP
    var flat by remember { mutableStateOf<List<FlatZone>>(emptyList()) }
    val creatingEvent = ReferenceKind.EVENT in target.kinds && (path.kind == ReferenceKind.ZONE || eventsFlat)

    LaunchedEffect(path.zone?.id, path.tool?.id, path.variable?.id, path.entry?.id, path.view?.id, path.row?.id, query) {
        places = null
        groups = emptyList()
        failed = false
        if (!deeper) { places = emptyList(); return@LaunchedEffect }
        if (fieldNotch) return@LaunchedEffect
        val result = Coordinator(context).processUserAction("references.choices", buildMap {
            put("kinds", target.kinds.map { it.name })
            if (target.toolInstances.isNotEmpty()) put("tool_instances", target.toolInstances)
            path.zone?.let { put("zone_id", it.id) }
            path.tool?.let { put("tool_instance_id", it.id) }
            path.view?.let { put("view", it.id) }
            if (query.isNotBlank()) put("query", query)
            if (series) put("series", true)
        })
        if (!result.isSuccess) {
            LogManager.ui("ThingBrowser: places under ${path.reference} not read: ${result.error}", "ERROR")
            failed = true
            places = emptyList()
            return@LaunchedEffect
        }
        fun rows(key: String) = (result.data?.get(key) as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<*, *>>()
        groups = (result.data?.get("groups") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        fun named(row: Map<*, *>, tooltype: Boolean = false) =
            Named(row["id"] as String, row["name"] as? String ?: "", if (tooltype) row["tooltype"] as? String else null)
        fun icon(row: Map<*, *>) = row["icon_name"] as? String
        fun iconColor(row: Map<*, *>) = app.treelune.core.themes.IconColor.of(row[app.treelune.core.themes.IconColor.KEY] as? String)
        // The zones as the home screen shows them: in its order, under its groups
        val zoneRows = rows("zones").associateBy { it["id"] as String }
        val ordered = ZoneOrder.sorted(zoneRows.values.map { row ->
            ZoneOrder.Zone(row["id"] as String, row["name"] as? String ?: "", row["group"] as? String, (row["grid_y"] as Number).toInt(), (row["grid_x"] as Number).toInt())
        }, groups, s.shared("label_ungrouped"))
        if (path.kind == ReferenceKind.APP) groups = groups.filter { group -> ordered.any { it.first.group == group } }
        if (eventsFlat) {
            val events = rows("events").groupBy { it["zone_id"] as String }
            flat = ordered.mapNotNull { (zone, title) ->
                val zoneNamed = Named(zone.id, zone.name)
                events[zone.id]?.let { list -> FlatZone(zoneNamed, title, list.map { Place(ThingPath(zoneNamed, event = named(it)), icon = "zap") }) }
            }
            places = emptyList()
            return@LaunchedEffect
        }
        places = ordered.map { (zone, _) -> zoneRows.getValue(zone.id).let { Place(ThingPath(named(it)), group = zone.group, icon = icon(it), iconColor = iconColor(it)) } } +
            rows("tool_instances").map { row ->
                // A tool listed at the app, without its zone reached first, says which it is in
                val zone = path.zone ?: Named(row["zone_id"] as String, row["zone_name"] as? String ?: "")
                // Its type under its name, and its zone before it when listed at the app
                val type = (row["tooltype"] as? String)?.let { app.treelune.core.tools.ToolTypeManager.getToolType(it)?.getDisplayName(context) }
                val detail = listOfNotNull((row["zone_name"] as? String).takeIf { path.zone == null }, type).joinToString(" · ").ifEmpty { null }
                Place(ThingPath(zone, named(row, tooltype = true)), detail, row["group"] as? String, icon(row), iconColor(row))
            } +
            rows("variables").map { row -> Place(ThingPath(path.zone, variable = named(row)), s.shared("reference_kind_variable"), row["group"] as? String, icon(row), iconColor(row)) } +
            rows("events").takeIf { path.zone != null }.orEmpty().map { row -> Place(ThingPath(path.zone, event = named(row)), s.shared("reference_kind_event"), icon = "zap") } +
            rows("besides").takeIf { path.zone != null }.orEmpty().map { row ->
                val kind = ReferenceKind.valueOf(row["kind"] as String)
                Place(ThingPath(path.zone, beside = named(row), besideKind = kind), s.shared("reference_kind_${kind.name.lowercase()}"), row["group"] as? String, icon(row), iconColor(row))
            } +
            rows("views").map { row -> Place(path.copy(view = named(row))) } +
            rows("rows").map { row -> Place(path.copy(row = named(row)), (row["at"] as? Number)?.let { app.treelune.core.utils.DateUtils.formatFullDateTime(it.toLong()) }) } +
            rows("entries").map { row ->
                // Under a name of its own, its moment: its date, or when it has none, its creation
                val at = (row["at"] as Number).toLong()
                val detail = if (row["named"] == true) app.treelune.core.utils.DateUtils.formatFullDateTime(at)
                    .let { if (row["dated"] == true) it else s.shared("reference_entry_created").format(it) } else null
                Place(path.copy(entry = named(row)), detail)
            }
    }

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        Trail(path, s.shared("pointer_level_app"), floor != null) { onPath(path.upTo(it)) }
        // An event is made where it is chosen, without leaving: its name now, its values in its zone's
        // card; from the app, its zone chosen first, any zone, one without events included
        if (creatingEvent) NewEvent(path.zone) { zone, event -> onPath(ThingPath(zone, event = event)) }
        if (searching) {
            UI.FormField(label = s.shared("field_reference_search"), value = query, onChange = { query = it }, required = false)
        }
        val current = if (fieldNotch) entryFields.filterValues { fields!!(it) }.map { (key, field) -> Place(path.copy(field = Named(key, field.displayName))) } else places
        when {
            failed -> UI.Text(text = s.shared("error_loading_options"), type = TextType.ERROR)
            !deeper -> Unit
            current == null -> UI.LoadingIndicator()
            eventsFlat -> if (flat.isEmpty()) UI.Text(text = s.shared("scope_no_options"), type = TextType.BODY) else {
                // Each section of the home screen titled once, each zone over its events
                flat.forEachIndexed { i, zone ->
                    if (zone.section != null && zone.section != flat.getOrNull(i - 1)?.section) UI.Text(text = zone.section, type = TextType.HEADING)
                    UI.Text(text = zone.zone.name, type = TextType.SUBTITLE)
                    zone.events.forEach { PlaceRow(it, onPath) }
                }
            }
            current.isEmpty() && !creatingEvent -> UI.Text(text = s.shared("scope_no_options"), type = TextType.BODY)
            // Without groups, one list; with them, a title over each group holding something
            groups.isEmpty() -> current.forEach { PlaceRow(it, onPath) }
            else -> {
                (groups.map { it to it } + (null to s.shared("label_ungrouped"))).forEach { (group, title) ->
                    val inGroup = current.filter { it.group == group }
                    if (inGroup.isNotEmpty()) {
                        UI.Text(text = title, type = TextType.SUBTITLE)
                        inGroup.forEach { PlaceRow(it, onPath) }
                    }
                }
            }
        }
    }
}

/**
 * A place, its icon before it and its detail under it, and the chevron that goes into it: the
 * whole row goes there, its name too. Going there is not choosing it — the dialog's Confirm does,
 * on the place reached —, so the button says « open », not « select ».
 */
@Composable
private fun PlaceRow(place: Place, onPath: (ThingPath) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onPath(place.path) },
        horizontalArrangement = Arrangement.spacedBy(UI.Space.M),
        verticalAlignment = Alignment.CenterVertically
    ) {
        place.icon?.takeIf { it.isNotBlank() }?.let { UI.ItemIcon(iconName = it, color = place.iconColor) }
        Column(modifier = Modifier.weight(1f)) {
            UI.Text(text = place.path.field?.name ?: place.path.entry?.name ?: place.path.row?.name ?: place.path.view?.name ?: place.path.variable?.name ?: place.path.event?.name ?: place.path.beside?.name ?: place.path.tool?.name ?: place.path.zone!!.name, type = TextType.BODY)
            place.detail?.let { UI.Text(text = it, type = TextType.CAPTION) }
        }
        UI.ActionButton(action = ButtonAction.RIGHT, display = app.treelune.core.ui.ButtonDisplay.ICON, onClick = { onPath(place.path) })
    }
}

/**
 * « New event… »: in [zone], or with no zone given in the zone chosen first, any of them; a name,
 * the event created (events.create), then [onCreated] with its zone and itself.
 */
@Composable
private fun NewEvent(zone: Named?, onCreated: (Named, Named) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(zone?.id) }
    UI.Button(type = app.treelune.core.ui.ButtonType.SECONDARY, onClick = { naming = true }) { UI.Text(s.shared("event_new"), TextType.BODY) }
    if (naming) app.treelune.core.ui.UI.Dialog(type = app.treelune.core.ui.DialogType.CREATE, confirmEnabled = chosen != null, onConfirm = {
        val zoneId = chosen!!
        scope.launch {
            val result = Coordinator(context).processUserAction("events.create", mapOf("zone_id" to zoneId, "name" to name))
            if (result.isSuccess) {
                naming = false
                val zoneNamed = zone ?: Named(zoneId, (Coordinator(context).processUserAction("zones.get", mapOf("zone_id" to zoneId)).data?.get("zone") as? Map<*, *>)?.get("name") as? String ?: "")
                onCreated(zoneNamed, Named(result.data!!["event_id"] as String, name.trim()))
            } else UI.Toast(result.error ?: s.shared("error_unknown"))
        }
    }, onCancel = { naming = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            if (zone == null) ZoneChoice(s.shared("event_new_zone"), chosen, { chosen = it })
            UI.FormField(label = s.shared("label_name"), value = name, onChange = { name = it }, required = true)
        }
    }
}

/**
 * App › zone › tool or variable › entry, each step but the last taking the user back up to it;
 * from the zone when the browser is [floored] there.
 */
@Composable
private fun Trail(path: ThingPath, appName: String, floored: Boolean, onUp: (ReferenceKind) -> Unit) {
    val steps = listOfNotNull(
        (ReferenceKind.APP to appName).takeIf { !floored },
        path.zone?.let { ReferenceKind.ZONE to it.name },
        path.tool?.let { ReferenceKind.TOOL_INSTANCE to it.name },
        path.variable?.let { ReferenceKind.VARIABLE to it.name },
        path.event?.let { ReferenceKind.EVENT to it.name },
        path.beside?.let { path.besideKind!! to it.name },
        path.entry?.let { ReferenceKind.ENTRY to it.name },
        // The view goes back up to its rows
        path.view?.let { ReferenceKind.ROW to it.name },
        path.row?.let { null to it.name },
        // The field, the last notch, goes back up to its entry like any step
        path.field?.let { null to it.name }
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        steps.forEachIndexed { i, (kind, name) ->
            if (i > 0) UI.Icon(iconName = "chevron-right", size = 20.dp)
            val last = i == steps.lastIndex
            Box(modifier = if (last || kind == null) Modifier else Modifier.clickable { onUp(kind) }) {
                UI.Text(text = name, type = if (last) TextType.SUBTITLE else TextType.BODY)
            }
        }
    }
}

/**
 * The path to the tool [toolInstanceId], its zone and itself named as they are now; null when it
 * cannot be read (deleted since), which is logged.
 */
suspend fun toolPath(toolInstanceId: String, context: android.content.Context): ThingPath? {
    val result = Coordinator(context).processUserAction("references.choices", mapOf("kinds" to listOf(ReferenceKind.ENTRY.name), "tool_instances" to listOf(toolInstanceId)))
    val row = (result.data?.get("tool_instances") as? List<*>)?.filterIsInstance<Map<*, *>>()?.firstOrNull { it["id"] == toolInstanceId }
    if (!result.isSuccess || row == null) {
        LogManager.ui("toolPath: tool $toolInstanceId not found: ${result.error}", "ERROR")
        return null
    }
    return ThingPath(
        Named(row["zone_id"] as String, row["zone_name"] as? String ?: ""),
        Named(toolInstanceId, row["name"] as? String ?: "", row["tooltype"] as? String)
    )
}

/**
 * The fields of the entries [source] holds by path (ToolFields.ofTarget: a tool's, a variable's
 * series'), none while it is null or read; a read that fails is logged and said by a toast.
 */
@Composable
fun rememberSourceFields(source: app.treelune.core.selection.Reference?, view: String? = null): Map<String, app.treelune.core.fields.FieldDefinition> {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var fields by remember { mutableStateOf<Map<String, app.treelune.core.fields.FieldDefinition>>(emptyMap()) }
    // The tool being configured: its views' fields come from the config being written
    val own = LocalSelfTool.current
    if (source?.id == app.treelune.core.terms.Term.SELF_TOOL) return own?.view(view)?.fields.orEmpty()
    LaunchedEffect(source, view) {
        fields = if (source == null) emptyMap() else try {
            app.treelune.core.fields.ToolFields.ofTarget(source, view, context, s)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.ui("rememberSourceFields: fields of $source not loaded: ${e.message}", "ERROR", e)
            UI.Toast(e.message ?: s.shared("error_loading_options"))
            emptyMap()
        }
    }
    return fields
}

/** Where the variable [variableId] stands for the browser: its zone, and it; null when it is gone. */
suspend fun variablePath(variableId: String, context: android.content.Context): ThingPath? {
    val variable = app.treelune.core.database.AppDatabase.getDatabase(context).variableDao().getById(variableId) ?: return null
    val zone = app.treelune.core.database.AppDatabase.getDatabase(context).zoneDao().getZoneById(variable.zoneId) ?: return null
    return ThingPath(Named(zone.id, zone.name), variable = Named(variable.id, variable.label))
}

/**
 * The fields of the tool [toolInstanceId] by path (ToolFields.filterable), none while it is null
 * or read; a read that fails is logged and said by a toast.
 */
@Composable
fun rememberToolFields(toolInstanceId: String?, sortKeys: Boolean = false): Map<String, app.treelune.core.fields.FieldDefinition> {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var fields by remember { mutableStateOf<Map<String, app.treelune.core.fields.FieldDefinition>>(emptyMap()) }
    LaunchedEffect(toolInstanceId, sortKeys) {
        fields = if (toolInstanceId == null) emptyMap() else try {
            app.treelune.core.fields.ToolFields.filterable(toolInstanceId, context, s, sortKeys)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.ui("rememberToolFields: fields of $toolInstanceId not loaded: ${e.message}", "ERROR", e)
            UI.Toast(s.shared("error_loading_options"))
            emptyMap()
        }
    }
    return fields
}

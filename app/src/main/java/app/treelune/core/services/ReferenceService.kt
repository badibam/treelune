package app.treelune.core.services

import app.treelune.core.themes.IconColor
import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.utils.DateUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a reference designates, read in the database: the core's service for the things a
 * REFERENCE field or a selection points to (docs/DATA.md).
 *
 * - names: the current name of each reference in `references` ([{kind, id, field?}]), or that
 *   it was deleted: the screen and the AI show a reference by it, never by a stored name. An
 *   entry's field is named after its entry (« Séance du 24 › Induction »), deleted with it or
 *   once the field is gone from its tool: the one place a designation is said deleted.
 * - choices: what is one level down from where the input of a thing stands (ThingBrowser), among
 *   what leads to something of `kinds`, the entries restricted to those of `tool_instances` when
 *   given: at the app, the zones, or when only such restricted entries are taken, those tools
 *   directly; in the zone `zone_id`, its tools and its variables, each with its group (null outside
 *   the zone's groups), its Tasks, routines and readouts when taken (`besides`, each with its kind),
 *   and the zone's groups in order; in the tool `tool_instance_id`, its entries,
 *   their label holding `query` when one is given, and when rows are taken its `views`, or of the
 *   one named by `view`, its `rows`, searched as its entries are. A tool comes with its type and its zone. With
 *   `series`, only the variables that have a series (a reading's source).
 */
class ReferenceService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)
    private val database = AppDatabase.getDatabase(context)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        return when (operation) {
            "names" -> names(params)
            "choices" -> choices(params)
            else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
    }

    private suspend fun names(params: JSONObject): OperationResult {
        val array = params.optJSONArray("references")
            ?: return OperationResult.error(s.shared("service_error_references_missing"))
        val references = (0 until array.length()).map { i ->
            ReferenceTarget.referenceOf(array.opt(i))
                ?: return OperationResult.error(s.shared("field_value_reference_invalid").format(array.opt(i).toString()))
        }
        return OperationResult.success(mapOf("references" to references.distinct().map { reference ->
            val name = nameOf(reference)
            mapOf("kind" to reference.kind.name, "id" to reference.id, "field" to reference.field, "view" to reference.view, "row" to reference.row, "name" to name, "deleted" to (name == null),
                "icon" to name?.let { iconOf(reference) })
        }))
    }

    /** The current name of what [reference] designates, null when it no longer exists. */
    private suspend fun nameOf(reference: Reference): String? = when (reference.kind) {
        ReferenceKind.APP -> s.shared("pointer_level_app")
        ReferenceKind.ZONE -> database.zoneDao().getZoneById(reference.id!!)?.name
        ReferenceKind.TOOL_INSTANCE -> database.toolInstanceDao().getToolInstanceById(reference.id!!)?.let { toolName(it) }
        ReferenceKind.ENTRY -> database.toolDataDao().getById(reference.id!!)?.let { entry ->
            val field = reference.field ?: return@let entryLabel(entry)
            app.treelune.core.fields.ToolFields.filterable(entry.toolInstanceId, context, s)[field]?.let { "${entryLabel(entry)} › ${it.displayName}" }
        }
        ReferenceKind.VARIABLE -> database.variableDao().getById(reference.id!!)?.name
        ReferenceKind.EVENT -> database.eventDao().get(reference.id!!)?.name
        ReferenceKind.TASK -> database.taskDao().get(reference.id!!)?.name
        ReferenceKind.ROUTINE -> database.aiDao().getRoutineById(reference.id!!)?.name
        ReferenceKind.READOUT -> database.readoutDao().get(reference.id!!)?.name
        // A view's row: its own name, and its field's label (core/views)
        ReferenceKind.ROW -> app.treelune.core.views.Views.row(reference, context, s)?.let { row ->
            val label = row.name ?: row.id
            val field = reference.field ?: return@let label
            app.treelune.core.views.Views.of(Reference(ReferenceKind.TOOL_INSTANCE, reference.id), reference.view!!, context, s).fields[field]?.let { "$label › ${it.displayName}" }
        }
    }

    /**
     * The icon what [reference] designates shows: a zone's or a variable's own, a tool's or its
     * type's, an entry's tool's; null for the app and an event, which have none.
     */
    private suspend fun iconOf(reference: Reference): String? = when (reference.kind) {
        ReferenceKind.APP, ReferenceKind.EVENT -> null
        ReferenceKind.ZONE -> database.zoneDao().getZoneById(reference.id!!)?.icon_name
        ReferenceKind.TOOL_INSTANCE -> database.toolInstanceDao().getToolInstanceById(reference.id!!)?.let { toolIcon(it) }
        ReferenceKind.ENTRY -> database.toolDataDao().getById(reference.id!!)
            ?.let { database.toolInstanceDao().getToolInstanceById(it.toolInstanceId) }?.let { toolIcon(it) }
        ReferenceKind.VARIABLE -> database.variableDao().getById(reference.id!!)?.iconName
        ReferenceKind.TASK -> database.taskDao().get(reference.id!!)?.iconName
        ReferenceKind.ROUTINE -> database.aiDao().getRoutineById(reference.id!!)?.iconName
        ReferenceKind.READOUT -> database.readoutDao().get(reference.id!!)?.iconName
        // A row shows its tool's
        ReferenceKind.ROW -> database.toolInstanceDao().getToolInstanceById(reference.id!!)?.let { toolIcon(it) }
    }

    private fun toolIcon(tool: ToolInstance): String? =
        JSONObject(tool.config_json).optString(app.treelune.core.look.Looks.ICON).ifBlank { null }
            ?: app.treelune.core.tools.ToolTypeManager.getToolType(tool.tooltype)?.getDefaultIconName()

    private suspend fun choices(params: JSONObject): OperationResult {
        val kinds = params.optJSONArray("kinds")?.let { a -> (0 until a.length()).mapNotNull { i -> ReferenceKind.entries.firstOrNull { it.name == a.optString(i) } } }?.toSet()
            ?: return OperationResult.error(s.shared("field_validation_reference_kinds"))
        val restricted = params.optJSONArray("tool_instances")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val zoneId = params.optString("zone_id").takeIf { it.isNotEmpty() }
        val toolId = params.optString("tool_instance_id").takeIf { it.isNotEmpty() }
        val query = params.optString("query").trim().lowercase()

        val zones = database.zoneDao().getAllZones()
        val zoneNames = zones.associate { it.id to it.name }
        val tools = database.toolInstanceDao().getAllToolInstances()
        // `series`: only the variables with a series, which a reading selects (VariableSeries)
        val variables = if (ReferenceKind.VARIABLE in kinds) database.variableDao().getAll().filter { variable ->
            !params.optBoolean("series") || JSONObject(variable.definitionJson).has(app.treelune.core.variables.VariableDefinition.SERIES)
        } else emptyList()
        val events = if (ReferenceKind.EVENT in kinds) database.eventDao().getAll() else emptyList()
        // The Tasks, routines and readouts, beside the tools, each with its icon in its colour
        val besides = buildList {
            if (ReferenceKind.TASK in kinds) database.taskDao().getAll().forEach { add(Beside(ReferenceKind.TASK, it.id, it.name, it.zoneId, it.group, it.iconName, it.iconColor)) }
            if (ReferenceKind.ROUTINE in kinds) database.aiDao().getAllRoutines().forEach { add(Beside(ReferenceKind.ROUTINE, it.id, it.name, it.zoneId, it.group, it.iconName, it.iconColor)) }
            if (ReferenceKind.READOUT in kinds) database.readoutDao().getAll().forEach { add(Beside(ReferenceKind.READOUT, it.id, it.name, it.zoneId, it.group, it.iconName, it.iconColor)) }
        }
        // A tool leads somewhere when it is taken itself, or when its entries or its views' rows are
        fun leads(tool: ToolInstance) = ReferenceKind.TOOL_INSTANCE in kinds ||
            (ReferenceKind.ROW in kinds && app.treelune.core.views.Views.designated(tool.tooltype).isNotEmpty()) ||
            (ReferenceKind.ENTRY in kinds && (restricted.isEmpty() || tool.id in restricted))
        // Each with its icon in its colour, which the screen shows it by
        fun toolRows(shown: List<ToolInstance>, groups: List<String> = emptyList()) = shown.map { tool ->
            val settings = app.treelune.core.tools.ToolConfigSettings.read(tool.tooltype, JSONObject(tool.config_json), context)
            mapOf("id" to tool.id, "name" to toolName(tool), "tooltype" to tool.tooltype, "zone_id" to tool.zone_id, "zone_name" to zoneNames[tool.zone_id],
                "group" to JSONObject(tool.config_json).optString("group").takeIf { it in groups },
                "icon_name" to settings.string("icon_name"), IconColor.KEY to settings.string(IconColor.KEY))
        }

        val viewName = params.optString("view").takeIf { it.isNotEmpty() }
        if (toolId != null && viewName != null) return viewRows(toolId, viewName, query)

        return OperationResult.success(when {
            toolId != null -> {
                val tool = tools.firstOrNull { it.id == toolId }
                val entries = if (tool == null || ReferenceKind.ENTRY !in kinds || (restricted.isNotEmpty() && toolId !in restricted)) emptyList()
                else database.toolDataDao().getByToolInstance(toolId)
                    .filter { query.isEmpty() || entryLabel(it).lowercase().contains(query) }
                    // The most recent first: by its date, or when it has none, by when it was written
                    .sortedByDescending { it.timestamp ?: it.createdAt }
                // Each with its moment, `dated` saying whether it is its date or its creation, and
                // whether it has a name of its own, the label being that moment otherwise
                // Its views, each named in its type's words (`view_<name>`), when their rows are taken
                val views = if (tool == null || ReferenceKind.ROW !in kinds) emptyList() else app.treelune.core.views.Views.designated(tool.tooltype)
                    .map { it.name to Strings.`for`(tool = tool.tooltype, context = context).tool("view_${it.name}") }
                    .filter { (name, _) -> readable(toolId, name) }
                mapOf("views" to views.map { (name, label) -> mapOf("id" to name, "name" to label) }, "entries" to entries.map { entry ->
                    mapOf("id" to entry.id, "name" to entryLabel(entry), "at" to (entry.timestamp ?: entry.createdAt),
                        "dated" to (entry.timestamp != null), "named" to !entry.name.isNullOrBlank())
                })
            }
            zoneId != null -> {
                // The zone's groups, as its screen orders them; a group it no longer has is none
                val groups = zones.firstOrNull { it.id == zoneId }?.tool_groups?.let { json ->
                    JSONArray(json).let { a -> (0 until a.length()).map { a.getString(it) } }
                } ?: emptyList()
                mapOf(
                    "groups" to groups,
                    "tool_instances" to toolRows(tools.filter { it.zone_id == zoneId && leads(it) }, groups),
                    "variables" to variables.filter { it.zoneId == zoneId }.map { variable ->
                        mapOf("id" to variable.id, "name" to variable.name, "group" to variable.group?.takeIf { it in groups },
                            "icon_name" to variable.iconName, IconColor.KEY to variable.iconColor)
                    },
                    "events" to events.filter { it.zoneId == zoneId }.map { mapOf("id" to it.id, "name" to it.name) },
                    "besides" to besides.filter { it.zoneId == zoneId }.map { mapOf("kind" to it.kind.name, "id" to it.id, "name" to it.name,
                        "group" to it.group?.takeIf { g -> g in groups }, "icon_name" to it.iconName, IconColor.KEY to it.iconColor) }
                )
            }
            // Only the entries of some tools taken: those tools, wherever they are
            kinds == setOf(ReferenceKind.ENTRY) && restricted.isNotEmpty() -> mapOf("tool_instances" to toolRows(tools.filter { it.id in restricted }))
            // The zones that lead somewhere, with the home screen's groups and their places on it,
            // which the browser shows them by; an event's zone only when it has one, its events with it
            else -> {
                val homeGroups = homeGroups()
                mapOf(
                    "groups" to homeGroups,
                    "zones" to zones
                        .filter { zone -> ReferenceKind.ZONE in kinds || tools.any { it.zone_id == zone.id && leads(it) } || variables.any { it.zoneId == zone.id } ||
                            events.any { it.zoneId == zone.id } || besides.any { it.zoneId == zone.id } }
                        .map { mapOf("id" to it.id, "name" to it.name, "icon_name" to it.icon_name, IconColor.KEY to it.icon_color,
                            "group" to app.treelune.core.grid.ZonePositions.section(it.group, homeGroups), "grid_x" to it.grid_x, "grid_y" to it.grid_y) },
                    "events" to events.map { mapOf("id" to it.id, "name" to it.name, "zone_id" to it.zoneId) }
                )
            }
        })
    }

    /** Whether the view [name] of the tool [toolId] gives rows without a period, which a designation has none of. */
    private suspend fun readable(toolId: String, name: String): Boolean = try {
        app.treelune.core.views.Views.of(Reference(ReferenceKind.TOOL_INSTANCE, toolId), name, context, s).period != app.treelune.core.views.ViewPeriod.NEEDS_START
    } catch (e: IllegalStateException) {
        // Not opened (its config does not read): said once gone into, where its rows are read
        true
    }

    /** The rows of the view [name] of the tool [toolId], in the view's own order, their label holding [query]; one without a name by its date. */
    private suspend fun viewRows(toolId: String, name: String, query: String): OperationResult {
        val read = app.treelune.core.coordinator.Coordinator(context).processUserAction("tool_data.get",
            mapOf("tool_instance_id" to toolId, "view" to name, "fields" to listOf("id", "name", "timestamp")))
        if (read.status != app.treelune.core.commands.CommandStatus.SUCCESS) return OperationResult.error(read.error ?: s.shared("error_unknown"))
        val rows = (read.data?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { row ->
            val at = (row["timestamp"] as? Number)?.toLong()
            val named = (row["name"] as? String)?.takeIf { it.isNotBlank() }
            mapOf("id" to row["id"], "name" to (named ?: at?.let { DateUtils.formatFullDateTime(it) } ?: row["id"]), "at" to at.takeIf { named != null })
        }
        return OperationResult.success(mapOf("rows" to rows.filter { query.isEmpty() || (it["name"] as String).lowercase().contains(query) }))
    }

    private fun toolName(tool: ToolInstance): String = JSONObject(tool.config_json).optString("name")

    /** A Task, a routine or a readout as a choice: its kind, id, name, zone, group, icon and colour. */
    private data class Beside(val kind: ReferenceKind, val id: String, val name: String, val zoneId: String, val group: String?, val iconName: String?, val iconColor: String?)

    /** The home screen's zone groups, in its order. */
    private suspend fun homeGroups(): List<String> {
        val read = app.treelune.core.coordinator.Coordinator(context).processUserAction("app_config.get",
            mapOf("category" to app.treelune.core.database.entities.AppSettingCategories.MAIN_SCREEN))
        return ((read.data?.get("settings") as? Map<*, *>)?.get("zone_groups") as? List<*>).orEmpty().filterIsInstance<String>()
    }

    /** An entry as a reference shows it: its name, or when it has none, when it was recorded. */
    private fun entryLabel(entry: ToolDataEntity): String = entry.name?.takeIf { it.isNotBlank() }
        ?: entry.timestamp?.let { DateUtils.formatFullDateTime(it) }
        ?: DateUtils.formatFullDateTime(entry.createdAt)

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "names" -> s.shared("action_verbalize_references_names")
            "choices" -> s.shared("action_verbalize_references_choices")
            else -> s.shared("action_verbalize_unknown")
        }
    }
}

package app.treelune.core.services

import app.treelune.core.fields.AiReadOnly
import app.treelune.core.themes.IconColor
import app.treelune.core.themes.Texture
import android.content.Context
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.validation.SchemaValidator
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.commands.CommandStatus
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.LogManager
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.fields.toFieldDefinition
import app.treelune.core.fields.toJsonArray
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldNameGenerator
import app.treelune.core.fields.FieldConfigValidator
import app.treelune.core.fields.ValidationException
import app.treelune.core.fields.migration.EntryMigration
import app.treelune.core.fields.migration.MigrationCounts
import app.treelune.core.database.transaction
import app.treelune.core.files.OwnedFiles
import app.treelune.core.look.Looks
import app.treelune.core.grid.SectionItem
import app.treelune.core.scheduling.CoreScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import app.treelune.core.utils.JsonUtils
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.selection.ReferenceKind
import org.json.JSONObject
import app.treelune.core.icons.Icons
import app.treelune.core.grid.Grid
import app.treelune.core.grid.Groups
import app.treelune.core.grid.ToolPositions

/**
 * ToolInstance Service - Core service for tool instance operations
 * Implements the standard service pattern with cancellation token
 */
class ToolInstanceService(private val context: Context) : ExecutableService {
    private val database by lazy { AppDatabase.getDatabase(context) }
    private val toolInstanceDao by lazy { database.toolInstanceDao() }
    private val zoneDao by lazy { database.zoneDao() }
    private val writes by lazy { app.treelune.core.history.Writes(context) }
    private val sections by lazy { app.treelune.core.grid.SectionGrid(context) }
    private val s = Strings.`for`(context = context)

    // Detached scope for the post-CRUD tick, which must not hold up the caller
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    /**
     * Execute tool instance operation with cancellation support
     */
    override suspend fun execute(
        operation: String,
        params: JSONObject,
        token: CancellationToken
    ): OperationResult {
        val result = try {
            when (operation) {
                "create" -> handleCreate(params, token)
                "update" -> handleUpdate(params, token)
                "delete" -> handleDelete(params, token)
                "duplicate" -> handleDuplicate(params, token)
                "list" -> handleGetByZone(params, token)  // zones/{id}/tools pattern
                "list_all" -> handleListAll(params, token) // All tool instances across zones
                "get" -> handleGetById(params, token)      // tools/{id} pattern
                "waiting" -> handleWaiting(params, token)
                "running" -> handleRunning(params)
                else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            OperationResult.error(s.shared("service_error_tool_instance_service").format(e.message ?: ""))
        }

        // An active tooltype keeps its config and its scheduled work in step: the config IS the
        // definition, so changing it changes what is owed. Without this, editing a recurrence
        // leaves the screen empty until the next heartbeat, with no way to tell a slow tick from
        // something broken. Mirrors what RoutineService does for routines.
        if (result.success && operation in listOf("create", "update", "delete", "duplicate")) {
            LogManager.service("ToolInstanceService: Triggering scheduler tick after $operation", "DEBUG")
            scope.launch {
                try {
                    CoreScheduler.tick()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogManager.service("ToolInstanceService: Error calling tick(): ${e.message}", "ERROR", e)
                }
            }
        }

        return result
    }
    
    /**
     * Create a new tool instance
     */
    private suspend fun handleCreate(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val zoneId = params.optString("zone_id")
        val toolType = params.optString("tooltype")
        // config travels as an object; it becomes a string only on its way into the column.
        // A config is written whole: a key set to null is a setting not given, taken out
        val configJson = (params.optJSONObject("config")?.let { app.treelune.core.utils.JsonNulls.withoutNullKeys(it) } ?: JSONObject()).toString()

        if (zoneId.isBlank() || toolType.isBlank()) {
            return OperationResult.error(s.shared("service_error_zone_id_tool_type_required"))
        }
        // The app's own demo gives its ids; every other caller gets one made here
        val toolId = when (val given = app.treelune.core.coordinator.GivenId.read(params)) {
            app.treelune.core.coordinator.GivenId.Read.None -> java.util.UUID.randomUUID().toString()
            is app.treelune.core.coordinator.GivenId.Read.Accepted -> given.id
            is app.treelune.core.coordinator.GivenId.Read.Refused -> return OperationResult.error(s.shared("service_error_id_not_given").format(given.id))
        }

        if (token.isCancelled) return OperationResult.cancelled()

        // A custom field arriving without a technical name gets one here, the same way an
        // update assigns one. The prompt tells the AI to omit the name and let the app
        // generate it, and until this ran on create, a tool created that way kept fields the
        // data could not be keyed on -- the AI then had to guess a key, or send an empty one.
        // Unlike an update, a name that comes in is kept rather than refused: the guard over
        // there protects values already stored under the old key, and a tool being created
        // has none. The interface takes that route, assigning names in its editor.
        // A setting left out takes its declared default, as in the screen that creates a tool
        val lists = fieldLists(toolType)
        lists.firstNotNullOfOrNull { fieldsRefusal(toolType, configJson, it) }?.let { return OperationResult.error(it) }
        val named = lists.fold(configJson) { config, list -> assignMissingFieldNames(config, list) }
        val namedConfigJson = ToolTypeManager.getToolType(toolType)?.let { type ->
            type.completeConfig(app.treelune.core.tools.ToolConfigSettings.withDefaults(type, JSONObject(named), context), null).toString()
        } ?: named

        // Its look checked and brought to its stored form (Looks)
        val lookConfig = try { withComputedFields(toolType, JSONObject(namedConfigJson)) } catch (e: IllegalArgumentException) { return OperationResult.error(e.message ?: "") }
        // A selection written without its order gets its default, stored whole (SelectionOrder)
        completeSorts(toolType, lookConfig)
        val iconCheck = when (val checked = lookCheck(toolType, lookConfig, null)) {
            is Looks.Checked.Refused -> return OperationResult.error(checked.message)
            is Looks.Checked.Kept -> checked
        }
        val storedConfigJson = lookConfig.toString()
        // A tool is born unprotected unless a person protects it (Protections)
        app.treelune.core.coordinator.Protections.refusal(s.shared("tools_config_label_data_validation"), false,
            JSONObject(storedConfigJson).optBoolean(app.treelune.core.tools.ToolConfigSettings.VALIDATE_DATA, false), s)?.let { return OperationResult.error(it) }
        checkConfig(toolType, storedConfigJson)?.let { return OperationResult.error(it) }
        refuseFieldValues(toolType, JSONObject(storedConfigJson), null)?.let { return OperationResult.error(it) }
        ToolTypeManager.getToolType(toolType)?.refuseConfig(JSONObject(storedConfigJson), null, context)?.let { return OperationResult.error(it) }
        refuseConditions(toolType, storedConfigJson)?.let { return OperationResult.error(it) }
        app.treelune.core.events.EventPoints.refusal(JSONObject(storedConfigJson), null, context, s, ToolTypeManager.getToolType(toolType)?.eventValues(context).orEmpty())?.let { return OperationResult.error(it) }

        val zone = zoneDao.getZoneById(zoneId)
            ?: return OperationResult.error(s.shared("service_error_zone_not_found"))
        // One of its zone's tool groups, or none
        Groups.refusal(Groups.held(JSONObject(storedConfigJson)), ToolPositions.zoneGroups(zone.tool_groups), s)?.let { return OperationResult.error(it) }

        if (token.isCancelled) return OperationResult.cancelled()

        // Its IMAGE settings' ids made its images: a form's prepared, a conversation's copied
        val config = JSONObject(storedConfigJson)
        val images = when (val plan = imagesOf(toolType, toolId, config)) {
            is OwnedFiles.Plan.Refused -> return OperationResult.error(plan.error)
            is OwnedFiles.Plan.Ready -> plan.files
        }
        val writtenConfigJson = if (images.rewritten) config.toString() else storedConfigJson

        images.place()
        val newToolInstance = try {
            database.transaction {
                arrive(ToolInstance(id = toolId, zone_id = zoneId, tooltype = toolType, config_json = writtenConfigJson, grid_x = 0, grid_y = 0), zone.tool_groups)
                    .also { writes.insertTool(it); images.store() }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            images.undo()
            throw e
        }
        images.done()

        // Notify UI of tools change in this zone
        DataChangeNotifier.notifyToolsChanged(zoneId)
        // What its config schedules, done now rather than at the next tick
        app.treelune.core.scheduling.CoreScheduler.runTool(context, toolType)

        return OperationResult.success(mapOf(
            "tool_instance_id" to newToolInstance.id,
            "zone_id" to newToolInstance.zone_id,
            "tooltype" to newToolInstance.tooltype
        ) + iconCheck.report())
    }
    
    /**
     * Update existing tool instance
     *
     * If custom fields are modified in the config, this will:
     * 1. Generate names for new fields
     * 2. Validate all field definitions
     * 3. Remove deleted fields from all tool_data entries
     * All operations are done atomically in a database transaction.
     */
    private suspend fun handleUpdate(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val toolInstanceId = params.optString("tool_instance_id")
        // Written whole, not merged: a key set to null is a setting not given, taken out
        var configJson = params.optJSONObject("config")?.let { app.treelune.core.utils.JsonNulls.withoutNullKeys(it) }?.toString() ?: ""
        val newZoneId = params.optString("zone_id").takeIf { it.isNotBlank() }

        if (toolInstanceId.isBlank()) {
            return OperationResult.error(s.shared("service_error_tool_instance_id_required"))
        }

        val existingTool = toolInstanceDao.getToolInstanceById(toolInstanceId)
            ?: return OperationResult.error(s.shared("service_error_tool_instance_not_found"))

        if (token.isCancelled) return OperationResult.cancelled()

        // Its look alone, merged into the config it has: its place and its appearance changed
        // without the rest of its config sent back; a key given null is taken out
        params.optJSONObject(LOOK)?.let { look ->
            if (configJson.isNotBlank()) return OperationResult.error(s.shared("service_error_tool_look_and_config"))
            look.keys().asSequence().firstOrNull { it !in LOOK_KEYS }?.let { return OperationResult.error(s.shared("service_error_tool_look_key").format(it, LOOK_KEYS.joinToString(", "))) }
            val merged = org.json.JSONObject(existingTool.config_json)
            look.keys().forEach { key -> if (look.isNull(key)) merged.remove(key) else merged.put(key, look.get(key)) }
            configJson = merged.toString()
        }

        // Parts of its config, each by where it stands, written into the config it has: a rule or a
        // description changed without the rest sent back (ConfigChanges)
        val changes = params.optJSONArray(CHANGES)
        var places = emptyList<List<Any>?>()
        if (params.has(CHANGES)) {
            if (configJson.isNotBlank()) return OperationResult.error(s.shared("service_error_tool_changes_and_config"))
            when (val applied = app.treelune.core.fields.settings.ConfigChanges.apply(JSONObject(existingTool.config_json), changes ?: org.json.JSONArray()) { s.shared(it) }) {
                is app.treelune.core.fields.settings.ConfigChanges.Applied.Refused -> return OperationResult.error(applied.message)
                is app.treelune.core.fields.settings.ConfigChanges.Applied.Config -> { configJson = applied.config.toString(); places = applied.places }
            }
        }

        // The options of CHOICE fields its editor renames (OptionRenames): their entries, the
        // values the config holds and the filters of other tools follow them
        val renames = try {
            app.treelune.core.fields.migration.OptionRenames.read(params)
        } catch (e: org.json.JSONException) {
            return OperationResult.error(s.shared("service_error_option_renames_form"))
        }
        if (!renames.isEmpty() && configJson.isBlank()) return OperationResult.error(s.shared("service_error_option_renames_form"))
        // A user field's default that chose a renamed option takes its new name before it is checked
        if (!renames.isEmpty()) configJson = renames.defaults(JSONObject(configJson)).toString()

        // Process custom fields if config is being updated
        if (configJson.isNotBlank()) for (list in fieldLists(existingTool.tooltype)) {
            val processResult = processCustomFields(
                tooltype = existingTool.tooltype,
                oldConfigJson = existingTool.config_json,
                newConfigJson = configJson,
                list = list,
                token = token
            )

            if (!processResult.success) {
                return processResult // Return error from custom fields processing
            }

            // Get the processed config with generated field names
            configJson = processResult.data?.get("processed_config") as? String ?: configJson
            ToolTypeManager.getToolType(existingTool.tooltype)?.let { type ->
                renames.refusal(entryFields(type, JSONObject(existingTool.config_json)), entryFields(type, JSONObject(configJson)), s)
            }?.let { return OperationResult.error(it) }
        }
        if (configJson.isNotBlank()) {
            val checked = try {
                withComputedFields(existingTool.tooltype, JSONObject(configJson))
            } catch (e: IllegalArgumentException) {
                return OperationResult.error(e.message ?: "")
            }
            configJson = checked.toString()
            // A variable one of them reads, which reads this one back
            val reads = app.treelune.core.views.ReadLoops.ofComputedFields(checked)
            if (reads.isNotEmpty()) app.treelune.core.views.ReadLoops.refusal(context,
                app.treelune.core.views.ReadLoops.Computed(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, existingTool.id), checked.optString("name"), reads, s)
                ?.let { return OperationResult.error(it) }
        }

        // Its look checked against the icon the tool will have: removing the icon of an ICON
        // texture is refused too (Looks)
        var iconCheck = Looks.Checked.Kept()
        var removedFieldValues = 0
        if (configJson.isNotBlank()) {
            val lookConfig = JSONObject(configJson)
            iconCheck = when (val checked = lookCheck(existingTool.tooltype, lookConfig, JSONObject(existingTool.config_json))) {
                is Looks.Checked.Refused -> return OperationResult.error(checked.message)
                is Looks.Checked.Kept -> checked
            }
            configJson = lookConfig.toString()
            // A setting left out takes its declared default, as at the creation: a config stored
            // before a setting was declared is saved again without having to name it
            ToolTypeManager.getToolType(existingTool.tooltype)?.let { type ->
                configJson = type.completeConfig(app.treelune.core.tools.ToolConfigSettings.withDefaults(type, JSONObject(configJson), context),
                    JSONObject(existingTool.config_json)).toString()
            }
            // The data protection is a person's to change (Protections): a config written whole
            // by anyone else without it keeps the tool's, one that changes it is refused
            val protectedBefore = JSONObject(existingTool.config_json).optBoolean(app.treelune.core.tools.ToolConfigSettings.VALIDATE_DATA, false)
            val sent = JSONObject(configJson)
            if (!sent.has(app.treelune.core.tools.ToolConfigSettings.VALIDATE_DATA) && !app.treelune.core.coordinator.Protections.byAPerson()) {
                configJson = sent.put(app.treelune.core.tools.ToolConfigSettings.VALIDATE_DATA, protectedBefore).toString()
            }
            app.treelune.core.coordinator.Protections.refusal(s.shared("tools_config_label_data_validation"), protectedBefore,
                JSONObject(configJson).optBoolean(app.treelune.core.tools.ToolConfigSettings.VALIDATE_DATA, false), s)?.let { return OperationResult.error(it) }
            // The values of the user's fields it holds follow their fields' changes (ConfigFieldValues)
            val followed = followFieldValues(existingTool, JSONObject(configJson), renames)
            configJson = followed.config.toString()
            removedFieldValues = followed.removed
            // A selection written without its order gets its default, stored whole (SelectionOrder)
            configJson = JSONObject(configJson).also { completeSorts(existingTool.tooltype, it) }.toString()
            checkConfig(existingTool.tooltype, configJson)?.let { return OperationResult.error(it) }
            // The user's fields it takes out, what reads them named, to anyone but a person (Dependents)
            val removedFields = userFieldNames(existingTool.config_json) - userFieldNames(configJson)
            if (removedFields.isNotEmpty()) {
                Dependents.refusal(removedFields.joinToString(", "), params.optBoolean(Dependents.CONFIRM, false), s) {
                    removedFields.flatMap { Dependents.of(context, Dependents.Target.Field(existingTool.id, "extra.$it")) }.distinctBy { it.kind to it.id }
                }?.let { return OperationResult.error(it) }
            }
            refuseFieldValues(existingTool.tooltype, JSONObject(configJson), JSONObject(existingTool.config_json))?.let { return OperationResult.error(it) }
            // A field's mark closing it to the AI, left out of a config written whole by anyone
            // else, is kept, as the data protection is; only a mark sent off is refused below
            if (!app.treelune.core.coordinator.Protections.byAPerson()) configJson = keepAiMarks(existingTool, JSONObject(configJson)).toString()
            closedToAiRefusal(existingTool, JSONObject(configJson))?.let { return OperationResult.error(it) }
            // A config sent without its tile size keeps the one the tool had
            configJson = withTileSize(configJson, JSONObject(existingTool.config_json).getString("tile_size"))
            ToolTypeManager.getToolType(existingTool.tooltype)?.refuseConfig(JSONObject(configJson), existingTool.id, context)?.let { return OperationResult.error(it) }
            refuseConditions(existingTool.tooltype, configJson)?.let { return OperationResult.error(it) }
            app.treelune.core.events.EventPoints.refusal(JSONObject(configJson), existingTool.id, context, s, ToolTypeManager.getToolType(existingTool.tooltype)?.eventValues(context).orEmpty())?.let { return OperationResult.error(it) }
        }

        // What the change does to the recorded entries: refused while it loses something the
        // caller has not agreed to lose, or leaves an entry without a value it now requires;
        // and the other tools whose filters it leaves aiming at an option gone
        var aimedBy = emptyList<String>()
        val migration = if (configJson.isNotBlank()) {
            val fill = when (val given = readFill(existingTool, configJson, params.optJSONObject("fill_values"))) {
                is Fill.Refused -> return OperationResult.error(given.message)
                is Fill.Values -> given.values
            }
            val plan = planMigration(existingTool, configJson, fill, renames)
            aimedBy = aimingTools(existingTool, configJson, renames)
            // A dry run says what the change would do, writing nothing (ValidationResolver)
            if (params.optBoolean("dry_run", false)) return OperationResult.success(report(plan, aimedBy))
            refuseMigration(plan, aimedBy, migrationAgreed(params))?.let { return it }
            plan
        } else null
        if (params.optBoolean("dry_run", false)) return OperationResult.success(report(EntryMigration.Plan(emptyList(), emptyList(), 0, 0, emptyMap()), emptyList()))

        // Store old zone_id for notification
        val oldZoneId = existingTool.zone_id

        val oldZone = zoneDao.getZoneById(existingTool.zone_id)
            ?: return OperationResult.error(s.shared("service_error_zone_not_found"))
        val newZone = if (newZoneId == null || newZoneId == oldZone.id) oldZone else zoneDao.getZoneById(newZoneId)
            ?: return OperationResult.error(s.shared("service_error_zone_not_found"))

        // Its group is one of its zone's tool groups. A tool changing zone without a config
        // leaves its group behind; a config given with the move names one of the new zone's.
        val storedConfig = JSONObject(configJson.takeIf { it.isNotBlank() } ?: existingTool.config_json)
        val emptiedGroup = Groups.held(storedConfig)?.takeIf { newZone.id != oldZone.id && configJson.isBlank() }
        if (emptiedGroup != null) storedConfig.remove("group")
        Groups.refusal(Groups.held(storedConfig), ToolPositions.zoneGroups(newZone.tool_groups), s)?.let { return OperationResult.error(it) }

        // A config given: its IMAGE settings' ids compared with the images the tool owns, the new
        // ones made its, the ones gone deleted
        val images = if (configJson.isBlank()) null else when (val plan = imagesOf(existingTool.tooltype, existingTool.id, storedConfig)) {
            is OwnedFiles.Plan.Refused -> return OperationResult.error(plan.error)
            is OwnedFiles.Plan.Ready -> plan.files
        }

        val changedTool = existingTool.copy(
            config_json = if (configJson.isBlank() && emptiedGroup == null) existingTool.config_json else storedConfig.toString(),
            zone_id = newZone.id,
            updated_at = System.currentTimeMillis()
        )

        // The other tools whose filters compare a field with a renamed option, rewritten with its new value
        val filtersRenamed = if (renames.isEmpty()) emptyList() else filtersRenamed(existingTool.id, renames)

        if (token.isCancelled) return OperationResult.cancelled()

        // The config, the places it changes, what it does to the entries and the filters that
        // follow its renamed options are one write: none lands without the others
        images?.place()
        val updatedTool = try {
            database.transaction {
                val placed = move(existingTool, changedTool, oldZone.tool_groups, newZone.tool_groups)
                writes.updateTool(placed)
                images?.store()
                if (migration != null) applyMigration(existingTool, migration)
                filtersRenamed.forEach { writes.updateTool(it) }
                placed
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            images?.undo()
            throw e
        }
        images?.done()
        filtersRenamed.map { it.zone_id }.distinct().forEach { DataChangeNotifier.notifyToolsChanged(it) }
        if (migration != null && (migration.updated.isNotEmpty() || migration.deleted.isNotEmpty())) {
            DataChangeNotifier.notifyToolDataChanged(toolInstanceId, updatedTool.zone_id)
        }

        // Notify UI of tools change in affected zones
        if (newZoneId != null && newZoneId != oldZoneId) {
            // Tool moved to different zone - notify both old and new zones
            DataChangeNotifier.notifyToolsChanged(oldZoneId)
            DataChangeNotifier.notifyToolsChanged(newZoneId)
            LogManager.service("Tool $toolInstanceId moved from zone $oldZoneId to $newZoneId", "DEBUG")
        } else {
            // Only config changed - notify current zone
            DataChangeNotifier.notifyToolsChanged(updatedTool.zone_id)
        }
        // What a changed config schedules (a calendar's series remade), done now rather than at the next tick
        if (configJson.isNotBlank()) app.treelune.core.scheduling.CoreScheduler.runTool(context, updatedTool.tooltype)

        return OperationResult.success(mapOf(
            "tool_instance_id" to updatedTool.id,
            "zone_id" to updatedTool.zone_id,
            "updated_at" to updatedTool.updated_at
        ) + iconCheck.report() + (migration?.let { report(it, aimedBy) } ?: emptyMap())
            + (emptiedGroup?.let { mapOf("group_emptied" to it) } ?: emptyMap())
            + (filtersRenamed.takeIf { it.isNotEmpty() }?.let { tools -> mapOf("filters_renamed" to tools.map { JSONObject(it.config_json).getString("name") }) } ?: emptyMap())
            + (removedFieldValues.takeIf { it > 0 }?.let { mapOf("removed_field_values" to it) } ?: emptyMap())
            + (changes?.let { mapOf("changes" to changesDone(it, places, JSONObject(updatedTool.config_json))) } ?: emptyMap()))
    }

    /**
     * What each of [changes] did, for whoever asked: its path, `set`, `added` or `removed`, and for
     * an element added, what names it in its list as the stored [config] holds it ([places]), the
     * tool giving one to an element that came without.
     */
    private fun changesDone(changes: org.json.JSONArray, places: List<List<Any>?>, config: JSONObject): List<Map<String, Any?>> = (0 until changes.length()).map { i ->
        val change = changes.getJSONObject(i)
        val added = change.has(app.treelune.core.fields.settings.ConfigChanges.ADD)
        buildMap {
            put("path", JsonUtils.toList(change.getJSONArray(app.treelune.core.fields.settings.ConfigChanges.PATH)))
            put("done", if (added) "added" else if (change.has(app.treelune.core.fields.settings.ConfigChanges.REMOVE)) "removed" else "set")
            if (added) places[i]?.let { app.treelune.core.fields.settings.ConfigChanges.identity(app.treelune.core.fields.settings.ConfigChanges.at(config, it)) }?.let { put("id", it.second) }
        }
    }

    /**
     * [config], an update of [tool]'s, with the values of the user's fields it holds following
     * the change of those fields, as the entries' do (ConfigFieldValues.migrated).
     */
    private suspend fun followFieldValues(tool: ToolInstance, config: JSONObject, renames: app.treelune.core.fields.migration.OptionRenames): app.treelune.core.fields.ConfigFieldValues.Migrated {
        val toolType = ToolTypeManager.getToolType(tool.tooltype) ?: throw IllegalStateException("Unknown tooltype ${tool.tooltype}")
        val nodes = app.treelune.core.tools.ToolConfigSettings.nodes(toolType, context)
        // The tool of each entry a reference designates, for a field that narrows the tools it takes
        val instances = app.treelune.core.fields.ConfigFieldValues.designatedEntries(nodes, config)
            .associateWith { database.toolDataDao().getById(it)?.toolInstanceId }
        return app.treelune.core.fields.ConfigFieldValues.migrated(nodes, JSONObject(tool.config_json), config, { instances[it] }, renames)
    }

    /** Why the values of the user's fields [config] holds cannot be stored (ConfigFieldValues.refusal); null when they can. */
    private suspend fun refuseFieldValues(tooltype: String, config: JSONObject, previous: JSONObject?): String? {
        val toolType = ToolTypeManager.getToolType(tooltype) ?: return s.shared("error_tooltype_not_found").format(tooltype)
        return app.treelune.core.fields.ConfigFieldValues.refusal(app.treelune.core.tools.ToolConfigSettings.nodes(toolType, context), config, previous, context, s)
    }

    /**
     * The refusal of [newConfig] for [tool] when it unmarks a field the AI only reads (AiReadOnly),
     * kept under the same name, and the caller is not a person. Marking is anyone's.
     */
    private suspend fun closedToAiRefusal(tool: ToolInstance, newConfig: JSONObject): String? {
        // Expects a config whose left-out marks were kept (keepAiMarks)
        if (app.treelune.core.coordinator.Protections.byAPerson()) return null
        val toolType = ToolTypeManager.getToolType(tool.tooltype) ?: return null
        val oldConfig = JSONObject(tool.config_json)
        fun data(config: JSONObject) = toolType.getEntryFields(config, context).data.map { it.definition }
        fun extra(config: JSONObject) = config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()
        val unmarked = AiReadOnly.unmarked(data(oldConfig), data(newConfig)) + AiReadOnly.unmarked(extra(oldConfig), extra(newConfig))
        return if (unmarked.isEmpty()) null else s.shared("service_error_ai_read_only_unmarked").format(AiReadOnly.named(unmarked) { s.shared(it) })
    }

    /** [newConfig] with the marks of [tool]'s fields it leaves out, kept (AiReadOnly.keepMarks). */
    private fun keepAiMarks(tool: ToolInstance, newConfig: JSONObject): JSONObject {
        val oldConfig = JSONObject(tool.config_json)
        val kept = JSONObject(newConfig.toString())
        AiReadOnly.keepMarks(AiReadOnly.objects(kept.optJSONArray("extra_fields")), AiReadOnly.markedIds(AiReadOnly.objects(oldConfig.optJSONArray("extra_fields"))))
        return kept
    }

    /** The values given for fields a config change makes required, or why they are refused. */
    private sealed interface Fill {
        data class Values(val values: Map<String, Any>) : Fill
        data class Refused(val message: String) : Fill
    }

    /**
     * The values [given] under "data" for the fields of "data" the config [newConfigJson] of
     * [tool] requires, each checked against its field: an entry that takes one must be valid.
     */
    private fun readFill(tool: ToolInstance, newConfigJson: String, given: JSONObject?): Fill {
        val data = given?.optJSONObject("data") ?: return Fill.Values(emptyMap())
        val toolType = ToolTypeManager.getToolType(tool.tooltype)
            ?: return Fill.Refused(s.shared("error_tooltype_not_found").format(tool.tooltype))
        val required = toolType.getEntryFields(JSONObject(newConfigJson), context).data.filter { it.required }.associateBy { it.definition.name }
        val values = mutableMapOf<String, Any>()
        JsonUtils.toMap(data).forEach { (name, given) ->
            val field = required[name]?.definition
                ?: return Fill.Refused(s.shared("service_error_migration_fill_unknown").format(name))
            // Rounded to its decimals, as any value written to an entry
            val value = app.treelune.core.fields.NumericPrecision.round(given, field) ?: return@forEach
            val schema = app.treelune.core.validation.Schema(
                id = "fill:$name", displayName = field.displayName, description = "",
                category = app.treelune.core.validation.SchemaCategory.TOOL_DATA,
                content = JSONObject().put("type", "object")
                    .put("properties", JSONObject().put(name, app.treelune.core.fields.FieldValueSchema.of(field)))
                    .toString()
            )
            val checked = SchemaValidator.validate(schema, mapOf(name to value), context)
            val refused = checked.errorMessage.takeIf { !checked.isValid }
                ?: app.treelune.core.fields.FieldValueValidator.validate(field, value, context).errorMessage
            if (refused != null) return Fill.Refused(refused)
            values[name] = value
        }
        return Fill.Values(values)
    }

    /** The fields [config] gives the entries of a tool of [toolType]. */
    private fun entryFields(toolType: app.treelune.core.tools.ToolTypeContract, config: JSONObject) = toolType.getEntryFields(config, context).let { declared ->
        EntryMigration.Fields(
            data = declared.data,
            extra = config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList(),
            nameLength = declared.nameLength,
            nameUnique = declared.nameUnique
        )
    }

    /**
     * The names of the other tools whose filters compare a field of [tool] with an option the
     * config [newConfigJson] takes out or renames (FiltersOnOptions): left finding nothing, they
     * are named for the change to be agreed to.
     */
    private suspend fun aimingTools(tool: ToolInstance, newConfigJson: String, renames: app.treelune.core.fields.migration.OptionRenames): List<String> {
        val toolType = ToolTypeManager.getToolType(tool.tooltype)
            ?: throw IllegalStateException("Unknown tooltype ${tool.tooltype}")
        // A renamed option is not gone: its filters follow it (filtersRenamed)
        val removed = app.treelune.core.conditions.FiltersOnOptions.removed(
            renames.fields(entryFields(toolType, JSONObject(tool.config_json))), entryFields(toolType, JSONObject(newConfigJson)))
        if (removed.isEmpty()) return emptyList()
        return toolInstanceDao.getAllToolInstances().filter { it.id != tool.id }.filter { other ->
            val otherType = ToolTypeManager.getToolType(other.tooltype)
                ?: throw IllegalStateException("Unknown tooltype ${other.tooltype}")
            app.treelune.core.conditions.FiltersOnOptions.holds(
                app.treelune.core.tools.ToolConfigSettings.nodes(otherType, context), JSONObject(other.config_json), tool.id, removed)
        }.map { JSONObject(it.config_json).getString("name") }
    }

    /**
     * The other tools whose filters on the entries of [toolId] compare a field with an option
     * [renames] renames, each with its config rewritten with the new value (FiltersOnOptions.renamed).
     */
    private suspend fun filtersRenamed(toolId: String, renames: app.treelune.core.fields.migration.OptionRenames): List<ToolInstance> =
        toolInstanceDao.getAllToolInstances().filter { it.id != toolId }.mapNotNull { other ->
            val otherType = ToolTypeManager.getToolType(other.tooltype)
                ?: throw IllegalStateException("Unknown tooltype ${other.tooltype}")
            app.treelune.core.conditions.FiltersOnOptions.renamed(
                app.treelune.core.tools.ToolConfigSettings.nodes(otherType, context), JSONObject(other.config_json), toolId, renames)
                ?.let { other.copy(config_json = it.toString(), updated_at = System.currentTimeMillis()) }
        }

    /** What the config [newConfigJson] would do to the entries of [tool], as its config stands now. */
    private suspend fun planMigration(tool: ToolInstance, newConfigJson: String, fill: Map<String, Any>,
                                      renames: app.treelune.core.fields.migration.OptionRenames): EntryMigration.Plan {
        val toolType = ToolTypeManager.getToolType(tool.tooltype)
            ?: throw IllegalStateException("Unknown tooltype ${tool.tooltype}")
        fun fieldsOf(config: JSONObject) = entryFields(toolType, config)
        val old = fieldsOf(JSONObject(tool.config_json))
        // An entry that keeps its past (a Path's run done) is left as it is
        val entries = database.toolDataDao().getByToolInstance(tool.id).filterNot { toolType.keepsItsPast(it, context) }
        // The tool instance of each entry the entries' references designate, for a field that
        // narrows the tools it takes
        val dataReferences = old.data.map { it.definition }.filter { it.type == FieldType.REFERENCE }
        val extraReferences = old.extra.filter { it.type == FieldType.REFERENCE }
        val referenced = entries.flatMap { entry ->
            val data = JsonUtils.toMap(entry.data)
            val extra = JsonUtils.toMap(entry.extra?.takeIf { it.isNotBlank() })
            dataReferences.flatMap { ReferenceTarget.referencesOf(data[it.name]) } +
                extraReferences.flatMap { ReferenceTarget.referencesOf(extra[it.name]) }
        }.filter { it.kind == ReferenceKind.ENTRY }.mapNotNull { it.id }.distinct()
        val instances = referenced.associateWith { database.toolDataDao().getById(it)?.toolInstanceId }
        val plan = EntryMigration.plan(
            old = old,
            new = fieldsOf(JSONObject(newConfigJson)),
            entries = entries,
            fill = fill,
            entryInstance = { instances[it] },
            renames = renames
        )
        // What the tool type's own rules remove under the new config, deleted with the rest
        val previous = JSONObject(tool.config_json)
        val next = JSONObject(newConfigJson)
        // Each entry counted once, in the first reason that removes it, none already deleted by the fields
        val counted = plan.deleted.map { it.id }.toMutableSet()
        val groups = toolType.entriesRemovedByConfig(previous, next, entries, context).mapNotNull { group ->
            val own = group.entries.filter { counted.add(it.id) }
            own.takeIf { it.isNotEmpty() }?.let { it to group.reason(it.size) }
        }
        val removed = groups.flatMap { it.first }
        val removedIds = removed.map { it.id }.toSet()
        val fieldsDone = plan.copy(
            updated = plan.updated.filter { it.id !in removedIds },
            deleted = plan.deleted + removed,
            removals = groups.map { it.second },
            removedByRules = removed.size,
            consequences = toolType.configConsequences(tool.id, previous, next, context)
        )

        // Then what its own rules change, on the entries as the change of fields leaves them
        val deletedIds = fieldsDone.deleted.map { it.id }.toSet()
        val byFields = fieldsDone.updated.associateBy { it.id }
        val kept = entries.filter { it.id !in deletedIds }.map { byFields[it.id] ?: it }
        val changed = toolType.entriesUpdatedByConfig(previous, next, kept, context).associateBy { it.id }
        if (changed.isEmpty()) return fieldsDone
        return fieldsDone.copy(updated = fieldsDone.updated.filter { it.id !in changed } + changed.values)
    }

    /**
     * The refusal of [plan], or null when it can be applied: values it removes, entries it deletes
     * and values it reads otherwise need [confirmed] (docs/DATA.md, « Config change »), and an entry
     * left without the value of a field now required is never stored: the caller gives one in
     * "fill_values". Names cut to a shorter length that two entries would then share are never
     * written either: the entries are renamed first.
     *
     * The tools whose filters aim at an option taken out ([aimedBy]) need the same agreement.
     *
     * The refusal carries the counts in "migration", for the screen to show them.
     */
    private fun refuseMigration(plan: EntryMigration.Plan, aimedBy: List<String>, confirmed: Boolean): OperationResult? {
        if (plan.nameCollisions.isNotEmpty()) {
            return OperationResult.error(s.shared("service_error_migration_names_collide")
                .format(plan.nameLimit, plan.nameCollisions.joinToString(", ") { s.shared("quoted").format(it) }), report(plan, aimedBy))
        }
        if (plan.missing.isNotEmpty()) {
            val fields = plan.missing.entries.joinToString(", ") { (field, count) -> "data.$field ($count)" }
            return OperationResult.error(s.shared("service_error_migration_missing_values").format(fields), report(plan, aimedBy))
        }
        if ((plan.touchesPast || aimedBy.isNotEmpty()) && !confirmed) {
            val reasons = listOfNotNull(
                s.shared("service_error_migration_unconfirmed").format(MigrationCounts.parts(report(plan, aimedBy)["migration"] as Map<*, *>, s::shared).joinToString(", ")).takeIf { plan.touchesPast },
                s.shared("service_error_migration_filters_aimed").format(aimedBy.joinToString(", ")).takeIf { aimedBy.isNotEmpty() }
            )
            return OperationResult.error(reasons.joinToString(" "), report(plan, aimedBy))
        }
        return null
    }

    /**
     * Whether the change's effect on the recorded entries is agreed to. A person says so with
     * "confirm_migration" (the screen's confirmation). An AI's own word counts only while the
     * protection of recorded data is off: with it on (Réglages › Validation), an AI's change
     * reaches here past ValidationResolver, which asked the person whenever the change touches
     * the past (in a chat, through the connector), or from a routine, which its access lets do it
     * (docs/DATA.md, « Config change »).
     */
    private suspend fun migrationAgreed(params: JSONObject): Boolean {
        val asked = params.optBoolean("confirm_migration", false)
        return when (app.treelune.core.coordinator.currentOrigin()) {
            app.treelune.core.coordinator.Source.AI, app.treelune.core.coordinator.Source.EXTERNAL ->
                app.treelune.core.services.AppConfigService(context).getValidationConfig().validatePastData || asked
            else -> asked
        }
    }

    /** What a migration does, under "migration" in a result, with the tools whose filters it leaves aiming at an option gone. */
    private fun report(plan: EntryMigration.Plan, aimedBy: List<String>): Map<String, Any> = mapOf("migration" to mapOf(
        "aimed_by" to aimedBy,
        "removed_values" to plan.removedValues,
        "deleted_entries" to plan.deleted.size,
        "deleted_without_value" to plan.deletedWithoutValue,
        "removals" to plan.removals,
        "filled_values" to plan.filledValues,
        "missing_values" to mapOf("data" to plan.missing),
        "reinterpreted_values" to plan.reinterpreted,
        "changed_meaning" to plan.changedMeaning,
        "names_cut" to plan.namesCut,
        "name_limit" to plan.nameLimit,
        "name_collisions" to plan.nameCollisions,
        "json_wrapped" to plan.jsonWrapped,
        "consequences" to plan.consequences
    ))

    /** Writes [plan] to the entries of [tool], inside the caller's transaction. */
    private suspend fun applyMigration(tool: ToolInstance, plan: EntryMigration.Plan) {
        val dao = database.toolDataDao()
        plan.updated.forEach { writes.updateEntry(it.copy(updatedAt = System.currentTimeMillis())) }
        plan.deleted.forEach { writes.deleteEntry(it.id) }
        if (plan.deleted.isEmpty()) return
        // A rule spanning the entries (a manual order) settles again once some are gone
        val toolType = ToolTypeManager.getToolType(tool.tooltype) ?: return
        toolType.settleEntries({ dao.getByToolInstance(tool.id) }, null).forEach { writes.updateEntry(it) }
    }
    
    /**
     * Check a config exactly as it is about to be stored, against the schema generated from its
     * tool type's declaration (ToolConfigSettings). Every config write goes through here, whoever
     * makes it -- a screen or the AI -- so nothing the declaration refuses can be stored.
     *
     * @return The error to hand back, or null when the config is valid
     */
    /**
     * What writing tool [toolId] of [tooltype] with [config] does to its images (OwnedFiles): the
     * IMAGE settings its config declares, a copy's new id written in [config].
     */
    /** [config]'s look checked and brought to its stored form, in place, against [before]'s (Looks): a gesture its tile names one of its type's. */
    private fun lookCheck(tooltype: String, config: JSONObject, before: JSONObject?): Looks.Checked =
        ToolTypeManager.getToolType(tooltype)?.let { type ->
            Looks.check(app.treelune.core.tools.ToolConfigSettings.look(type), config, before, context) { _, name ->
                type.holdsGesture(config, name) || type.gestures(config, context).any { it.name == name }
            }
        } ?: Looks.Checked.Kept()

    private suspend fun imagesOf(tooltype: String, toolId: String, config: JSONObject): OwnedFiles.Plan {
        val nodes = ToolTypeManager.getToolType(tooltype)?.let { app.treelune.core.tools.ToolConfigSettings.nodes(it, context) }.orEmpty()
        return OwnedFiles.plan(context, OwnedFiles.Owner.Tool(toolId), OwnedFiles.configSlots(nodes, config), s::shared)
    }

    /**
     * The selections of [config] that read in order (a layer's, a Session's media, a Study tool's
     * source, a reading's) given their default sort when written without one, in place
     * (SelectionOrder): the sort is then stored explicit, like one chosen.
     */
    private suspend fun completeSorts(tooltype: String, config: JSONObject) {
        val nodes = ToolTypeManager.getToolType(tooltype)?.let { app.treelune.core.tools.ToolConfigSettings.nodes(it, context) } ?: return
        app.treelune.core.selection.SelectionOrder.complete(config, context, app.treelune.core.fields.ConfigSorts.orderedKeys(nodes))
    }

    private fun checkConfig(tooltype: String, configJson: String): String? {
        val toolType = ToolTypeManager.getToolType(tooltype)
            ?: return s.shared("error_tooltype_not_found").format(tooltype)
        val schema = app.treelune.core.tools.ToolConfigSettings.schema(toolType, "config:$tooltype", context)
        val result = SchemaValidator.validate(schema, JsonUtils.toMap(configJson), context)
        if (!result.isValid) return result.errorMessage ?: s.shared("message_validation_error_simple")
        // A schedule the scheduler cannot read is refused here rather than failing each pass
        return app.treelune.core.fields.settings.ScheduleSettings.refusal(
            app.treelune.core.tools.ToolConfigSettings.nodes(toolType, context), JSONObject(configJson))
    }

    /**
     * Why the conditions [configJson] holds cannot be stored (ConditionCheck), whoever writes it;
     * null when they can. After the tool type's own check, which names a config that does not
     * read better than a condition left without the fields it names.
     */
    private suspend fun refuseConditions(tooltype: String, configJson: String): String? {
        val toolType = ToolTypeManager.getToolType(tooltype) ?: return s.shared("error_tooltype_not_found").format(tooltype)
        val nodes = app.treelune.core.tools.ToolConfigSettings.nodes(toolType, context)
        val sources = toolType.conditionSources(app.treelune.core.conditions.AppConditionSources(context, toolType.getRowFields()), JSONObject(configJson), context)
        return app.treelune.core.conditions.ConditionCheck(sources) { s.shared(it) }
            .refuse(nodes, JSONObject(configJson))
            // A term standing as self reads a value its context declares (ConfigTerms)
            ?: app.treelune.core.terms.ConfigTerms.refuseSelf(nodes, JSONObject(configJson), sources) { s.shared(it) }
            // A file's term follows one entry's file field (ConfigTerms)
            ?: app.treelune.core.terms.ConfigTerms.refuseFiles(nodes, JSONObject(configJson), context, s)
            // A selection's order names fields of its tool, a trigger's has none (ConfigSorts)
            ?: app.treelune.core.fields.ConfigSorts.refuse(nodes, JSONObject(configJson), context, s)
    }

    /** [configJson] with [size] as its tile size when it gives none: every config holds one. */
    private fun withTileSize(configJson: String, size: String): String {
        val config = JSONObject(configJson)
        return if (config.has("tile_size")) configJson else config.put("tile_size", size).toString()
    }

    /** [tool] placed at the bottom of its section's grid in its zone, whose groups are [toolGroups]. */
    /** [tool] arriving at the end of its section's grid, among its tools and variables (SectionGrid). */
    private suspend fun arrive(tool: ToolInstance, toolGroups: String?): ToolInstance =
        sections.arrive(SectionItem.of(tool), toolGroups).let { tool.copy(grid_x = it.column, grid_y = it.row) }

    /** [tool] leaving its section's grid: the tiles after the rows it leaves empty move up. */
    private suspend fun leave(tool: ToolInstance, toolGroups: String?) = sections.leave(SectionItem.of(tool), toolGroups)

    /**
     * [before] becoming [after], placed (SectionGrid.move): the other tiles that move are written
     * there, [after] is returned at its place for the caller to write.
     */
    private suspend fun move(before: ToolInstance, after: ToolInstance, oldGroups: String?, newGroups: String?): ToolInstance =
        sections.move(SectionItem.of(before), SectionItem.of(after), oldGroups, newGroups).let { after.copy(grid_x = it.column, grid_y = it.row) }

    /**
     * Delete tool instance
     */
    /** The names of the user's fields a config defines (`extra_fields`). */
    private fun userFieldNames(config: String): Set<String> = JSONObject(config).optJSONArray("extra_fields")?.let { fields ->
        (0 until fields.length()).mapNotNull { fields.optJSONObject(it)?.optString("name")?.takeIf { name -> name.isNotEmpty() } }.toSet()
    } ?: emptySet()

    private suspend fun handleDelete(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        
        val toolInstanceId = params.optString("tool_instance_id")
        
        if (toolInstanceId.isBlank()) {
            return OperationResult.error(s.shared("service_error_tool_instance_id_required"))
        }
        
        val existingTool = toolInstanceDao.getToolInstanceById(toolInstanceId)
            ?: return OperationResult.error(s.shared("service_error_tool_instance_not_found"))

        if (token.isCancelled) return OperationResult.cancelled()

        // Extract name from config for verbalization
        val toolName = try {
            JSONObject(existingTool.config_json).optString("name", "")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ""
        }

        val zone = zoneDao.getZoneById(existingTool.zone_id)
            ?: return OperationResult.error(s.shared("service_error_zone_not_found"))
        // What reads it named before it goes, to anyone but a person (Dependents)
        Dependents.refusal(toolName, params.optBoolean(Dependents.CONFIRM, false), s) { Dependents.of(context, Dependents.Target.Tool(toolInstanceId)) }
            ?.let { return OperationResult.error(it) }

        // The tool and the rows its leaving closes are one write
        database.transaction {
            leave(existingTool, zone.tool_groups)
            writes.deleteTool(toolInstanceId)
        }

        // Notify UI of tools change in this zone
        DataChangeNotifier.notifyToolsChanged(existingTool.zone_id)

        return OperationResult.success(mapOf(
            "tool_instance_id" to toolInstanceId,
            "name" to toolName, // Include name for verbalization
            "deleted_at" to System.currentTimeMillis()
        ))
    }

    /**
     * Duplicate an existing tool instance
     *
     * Creates a copy of the source tool, its name marked as a copy (copy_name)
     * in the specified target zone and group.
     */
    private suspend fun handleDuplicate(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val toolInstanceId = params.optString("tool_instance_id")
        val targetZoneId = params.optString("target_zone_id")
        val targetGroup = params.optString("target_group").takeIf { it.isNotBlank() }

        if (toolInstanceId.isBlank()) {
            return OperationResult.error(s.shared("service_error_tool_instance_id_required"))
        }

        if (targetZoneId.isBlank()) {
            return OperationResult.error(s.shared("service_error_zone_id_required"))
        }

        // Load source tool instance
        val sourceTool = toolInstanceDao.getToolInstanceById(toolInstanceId)
            ?: return OperationResult.error(s.shared("service_error_tool_instance_not_found"))

        if (token.isCancelled) return OperationResult.cancelled()

        // Parse and modify config
        val sourceConfig = try {
            JSONObject(sourceTool.config_json)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.service("Failed to parse source config: ${e.message}", "ERROR", e)
            return OperationResult.error(s.shared("duplicate_error").format(e.message ?: "Invalid config"))
        }

        // Modify name to indicate it's a copy
        val originalName = sourceConfig.optString("name", "")
        val newName = if (originalName.isNotBlank()) {
            s.shared("copy_name").format(originalName)
        } else {
            s.shared("action_duplicate") // Fallback if name is empty
        }
        sourceConfig.put("name", newName)

        val targetZone = zoneDao.getZoneById(targetZoneId)
            ?: return OperationResult.error(s.shared("service_error_zone_not_found"))

        // The group given, one of the target zone's tool groups; none given, the copy keeps its
        // source's group in the same zone and has none in another
        when {
            targetGroup != null -> sourceConfig.put("group", targetGroup)
            targetZoneId != sourceTool.zone_id -> sourceConfig.remove("group")
        }
        Groups.refusal(Groups.held(sourceConfig), ToolPositions.zoneGroups(targetZone.tool_groups), s)?.let { return OperationResult.error(it) }

        if (token.isCancelled) return OperationResult.cancelled()

        // The source's images copied for the copy, their new ids in its config
        val copyId = java.util.UUID.randomUUID().toString()
        val images = when (val plan = imagesOf(sourceTool.tooltype, copyId, sourceConfig)) {
            is OwnedFiles.Plan.Refused -> return OperationResult.error(plan.error)
            is OwnedFiles.Plan.Ready -> plan.files
        }

        // Create new tool instance in target zone, at the bottom of its section's grid
        images.place()
        val newToolInstance = try {
            database.transaction {
                arrive(ToolInstance(id = copyId, zone_id = targetZoneId, tooltype = sourceTool.tooltype, config_json = sourceConfig.toString(), grid_x = 0, grid_y = 0), targetZone.tool_groups)
                    .also { writes.insertTool(it); images.store() }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            images.undo()
            throw e
        }
        images.done()

        // Notify UI of tools change in target zone
        DataChangeNotifier.notifyToolsChanged(targetZoneId)

        LogManager.service("Duplicated tool $toolInstanceId to ${newToolInstance.id} in zone $targetZoneId", "INFO")

        return OperationResult.success(mapOf(
            "tool_instance_id" to newToolInstance.id,
            "source_tool_instance_id" to toolInstanceId,
            "zone_id" to newToolInstance.zone_id,
            "tooltype" to newToolInstance.tooltype,
            "name" to newName
        ))
    }

    /**
     * Get tool instances by zone
     */
    /**
     * What waits for the user (ToolTypeContract.getWaiting): how many entries of each tool pass
     * its tool type's conditions, the tools of `zone_id` or all of them, and the sum by zone; for a
     * tool type that counts them itself (countWaiting), its count. A tool type that does neither is left out; a tool whose count cannot be
     * read is logged and left out, a tile never lying about a count it does not have.
     */
    private suspend fun handleWaiting(params: JSONObject, token: CancellationToken): OperationResult {
        val zoneId = params.optString("zone_id").takeIf { it.isNotEmpty() }
        val tools = if (zoneId != null) toolInstanceDao.getToolInstancesByZone(zoneId) else toolInstanceDao.getAllToolInstances()
        val coordinator = app.treelune.core.coordinator.Coordinator(context)
        val counts = mutableMapOf<String, Int>()
        for (tool in tools) {
            if (token.isCancelled) return OperationResult.cancelled()
            val type = ToolTypeManager.getToolType(tool.tooltype) ?: continue
            val conditions = type.getWaiting(JSONObject(tool.config_json))
            if (conditions.isEmpty()) {
                val own = try { type.countWaiting(tool, context) } catch (e: kotlinx.coroutines.CancellationException) {
                    // An IllegalStateException too: the screen that asked left, it goes on up, no error
                    throw e
                } catch (e: IllegalStateException) {
                    LogManager.service("ToolInstanceService: waiting of ${tool.id} not counted: ${e.message}", "ERROR")
                    null
                }
                own?.let { counts[tool.id] = it }
                continue
            }
            val result = coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to tool.id, "filters" to conditions, "limit" to 1))
            val total = ((result.data?.get("pagination") as? Map<*, *>)?.get("total_entries") as? Number)?.toInt()
            if (!result.isSuccess || total == null) {
                LogManager.service("ToolInstanceService: waiting of ${tool.id} not read: ${result.error}", "ERROR")
                continue
            }
            counts[tool.id] = total
        }
        return OperationResult.success(mapOf(
            "tools" to counts,
            "zones" to tools.groupBy { it.zone_id }.mapValues { (_, inZone) -> inZone.sumOf { counts[it.id] ?: 0 } }
        ))
    }

    /**
     * The tools with a stopwatch running on one of their entries (a DURATION field running, for
     * any tool type), among those of `zone_id` or all of them, and the zones holding one.
     */
    private suspend fun handleRunning(params: JSONObject): OperationResult {
        val zoneId = params.optString("zone_id").takeIf { it.isNotEmpty() }
        val tools = if (zoneId != null) toolInstanceDao.getToolInstancesByZone(zoneId) else toolInstanceDao.getAllToolInstances()
        val running = database.toolDataDao().getToolsRunning().toSet()
        val shown = tools.filter { it.id in running }
        return OperationResult.success(mapOf(
            "tools" to shown.map { it.id },
            "zones" to shown.map { it.zone_id }.distinct()
        ))
    }


    private suspend fun handleGetByZone(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val zoneId = params.optString("zone_id")
        if (zoneId.isBlank()) {
            return OperationResult.error(s.shared("service_error_zone_id_required"))
        }

        // Read include_config parameter (default false for minimal version)
        val includeConfig = params.optBoolean("include_config", false)
        val includePosition = params.optBoolean("include_position", false)

        val toolInstances = toolInstanceDao.getToolInstancesByZone(zoneId)
        if (token.isCancelled) return OperationResult.cancelled()

        val toolInstanceData = toolInstances.map { tool ->
            // Always extract name and description for display
            var name = ""
            var description = ""
            try {
                val configJson = JSONObject(tool.config_json)
                name = configJson.optString("name", "")
                description = configJson.optString("description", "")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep empty strings
            }

            // Build result map - minimal version
            val resultMap = mutableMapOf<String, Any?>(
                "id" to tool.id,
                "zone_id" to tool.zone_id,
                "name" to name,
                "description" to description,
                "tooltype" to tool.tooltype
            )

            // The user's fields of its entries, which the AI writes beside the tool type's own and
            // would not know of otherwise: read as stored, a field of an unknown type included
            extraFieldsSummary(tool.config_json)?.let { resultMap["extra_fields"] = it }

            // Its place in the grid, for the screen: the AI neither sees nor changes places
            if (includePosition) {
                resultMap["grid_x"] = tool.grid_x
                resultMap["grid_y"] = tool.grid_y
                resultMap["hidden"] = tool.hidden
            }

            // Conditionally add config_json and timestamps based on include_config parameter
            if (includeConfig) {
                resultMap["config"] = JsonUtils.toMap(tool.config_json)
                resultMap["created_at"] = tool.created_at
                resultMap["updated_at"] = tool.updated_at
            }

            resultMap
        }

        return OperationResult.success(mapOf(
            "tool_instances" to toolInstanceData,
            "count" to toolInstanceData.size
        ))
    }

    /**
     * List all tool instances across all zones
     */
    /** The name, label and type of each user's field of a tool's config [configJson]; null when it has none. */
    private fun extraFieldsSummary(configJson: String): List<Map<String, String>>? {
        val fields = JSONObject(configJson).optJSONArray("extra_fields")?.takeIf { it.length() > 0 } ?: return null
        return (0 until fields.length()).map { i ->
            val field = fields.getJSONObject(i)
            mapOf("name" to field.optString("name"), "display_name" to field.optString("display_name"), "type" to field.optString("type"))
        }
    }

    private suspend fun handleListAll(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        // Read include_config parameter (default false for minimal version)
        val includeConfig = params.optBoolean("include_config", false)
        val includePosition = params.optBoolean("include_position", false)

        val toolInstances = toolInstanceDao.getAllToolInstances()
        if (token.isCancelled) return OperationResult.cancelled()

        val toolInstanceData = toolInstances.map { tool ->
            // Always extract name and description for display
            var name = ""
            var description = ""
            try {
                val configJson = JSONObject(tool.config_json)
                name = configJson.optString("name", "")
                description = configJson.optString("description", "")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep empty strings
            }

            // Build result map - minimal version
            val resultMap = mutableMapOf<String, Any?>(
                "id" to tool.id,
                "zone_id" to tool.zone_id,
                "name" to name,
                "description" to description,
                "tooltype" to tool.tooltype
            )

            // The user's fields of its entries, which the AI writes beside the tool type's own and
            // would not know of otherwise: read as stored, a field of an unknown type included
            extraFieldsSummary(tool.config_json)?.let { resultMap["extra_fields"] = it }

            // Its place in the grid, for the screen: the AI neither sees nor changes places
            if (includePosition) {
                resultMap["grid_x"] = tool.grid_x
                resultMap["grid_y"] = tool.grid_y
                resultMap["hidden"] = tool.hidden
            }

            // Conditionally add config_json and timestamps based on include_config parameter
            if (includeConfig) {
                resultMap["config"] = JsonUtils.toMap(tool.config_json)
                resultMap["created_at"] = tool.created_at
                resultMap["updated_at"] = tool.updated_at
            }

            resultMap
        }

        return OperationResult.success(mapOf(
            "tool_instances" to toolInstanceData,
            "count" to toolInstanceData.size
        ))
    }

    /**
     * Get tool instance by ID
     */
    private suspend fun handleGetById(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        
        val toolInstanceId = params.optString("tool_instance_id")
        if (toolInstanceId.isBlank()) {
            return OperationResult.error(s.shared("service_error_tool_instance_id_required"))
        }
        
        val toolInstance = toolInstanceDao.getToolInstanceById(toolInstanceId)
            ?: return OperationResult.error(s.shared("service_error_tool_instance_not_found"))

        // A part of its config asked by its path (ConfigChanges), which whoever shows it cuts in its
        // own form: refused here when it leads nowhere
        if (params.has("path")) {
            val found = app.treelune.core.fields.settings.ConfigChanges.find(JSONObject(toolInstance.config_json), params.optJSONArray("path") ?: org.json.JSONArray()) { s.shared(it) }
            if (found is app.treelune.core.fields.settings.ConfigChanges.Found.Refused) return OperationResult.error(found.message)
        }

        // Extract name from config JSON
        val name = try {
            JSONObject(toolInstance.config_json).optString("name", "")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ""
        }

        return OperationResult.success(mapOf(
            "tool_instance" to mapOf(
                "id" to toolInstance.id,
                "zone_id" to toolInstance.zone_id,
                "name" to name,
                "tooltype" to toolInstance.tooltype,
                "config" to JsonUtils.toMap(toolInstance.config_json),
                "created_at" to toolInstance.created_at,
                "updated_at" to toolInstance.updated_at
            )
        ))
    }

    /**
     * Generates human-readable description of tool instance action
     * Format: substantive form (e.g., "Création de l'outil « Poids » dans la zone « Santé »")
     * Usage: (a) UI validation display, (b) SystemMessage feedback
     */
    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "create" -> {
                // For create, name is directly in params
                val toolName = params.optJSONObject("config")
                    ?.optString("name", s.shared("content_unnamed"))
                    ?: s.shared("content_unnamed")
                val zoneId = params.optString("zone_id")
                val zoneName = getZoneName(zoneId, context) ?: s.shared("content_unnamed")
                s.shared("action_verbalize_create_tool").format(toolName, zoneName)
            }
            "update" -> {
                val toolId = params.optString("tool_instance_id")
                val toolName = getToolName(toolId, context) ?: s.shared("content_unnamed")
                s.shared("action_verbalize_update_tool_config").format(toolName)
            }
            "delete" -> {
                val toolId = params.optString("tool_instance_id")
                // Try to get name from params first (enriched by CommandExecutor after delete),
                // otherwise fallback to DB lookup (which will fail if already deleted)
                val toolName = params.optString("name").takeIf { it.isNotBlank() }
                    ?: getToolName(toolId, context)
                    ?: s.shared("content_unnamed")
                s.shared("action_verbalize_delete_tool").format(toolName)
            }
            "duplicate" -> s.shared("action_verbalize_duplicate_tool").format(getToolName(params.optString("tool_instance_id"), context) ?: s.shared("content_unnamed"))
            "waiting" -> s.shared("action_verbalize_tools_waiting")
            "running" -> s.shared("action_verbalize_tools_running")
            else -> s.shared("action_verbalize_unknown")
        }
    }

    /**
     * Helper to retrieve tool name by ID
     */
    private suspend fun getToolName(toolInstanceId: String, context: Context): String? {
        if (toolInstanceId.isBlank()) return null
        val coordinator = Coordinator(context)
        val result = coordinator.processUserAction("tools.get", mapOf(
            "tool_instance_id" to toolInstanceId
        ))
        return if (result.status == CommandStatus.SUCCESS) {
            val tool = result.data?.get("tool_instance") as? Map<*, *>
            tool?.get("name") as? String
        } else null
    }

    /**
     * Give a technical name to every field that arrived without one.
     *
     * Names already assigned during this pass count as taken, so two fields created together
     * under the same display name do not land on the same key.
     */
    private fun assignNames(fields: List<FieldDefinition>): List<FieldDefinition> {
        val takenNames = fields.map { it.name }.filter { it.isNotEmpty() }.toMutableList()
        return fields.map { field ->
            if (field.name.isEmpty()) {
                val generatedName = FieldNameGenerator.generateName(field.displayName, takenNames)
                takenNames.add(generatedName)
                field.copy(name = generatedName)
            } else {
                field
            }
        }
    }

    /** [config] with its computed fields checked and in their stored form (ComputedFields.checked), throwing IllegalArgumentException on one that does not compute. */
    private suspend fun withComputedFields(tooltype: String, config: JSONObject): JSONObject =
        ToolTypeManager.getToolType(tooltype)?.let { app.treelune.core.fields.ComputedFields.checked(it, config, context) } ?: config

    /** The lists of field definitions a config of [tooltype] holds; the user's fields alone for a type unknown. */
    private fun fieldLists(tooltype: String): List<String> = ToolTypeManager.getToolType(tooltype)
        ?.let { app.treelune.core.tools.ToolConfigSettings.fieldLists(it, context) } ?: listOf(app.treelune.core.tools.ToolConfigSettings.EXTRA_FIELDS)

    /**
     * Why the user's fields of [configJson] (extra_fields) cannot be read, or null: each checked
     * against the schema of a field definition, before anything parses them. Parsed first, a
     * field without its display_name failed on an exception the caller got raw, naming neither
     * the field nor what to correct.
     */
    private fun fieldsRefusal(tooltype: String, configJson: String, list: String): String? {
        val fields = JSONObject(configJson).opt(list) ?: return null
        // What the tool type adds to its user's fields, and to no other list of fields
        val own = if (list == app.treelune.core.tools.ToolConfigSettings.EXTRA_FIELDS) ToolTypeManager.getToolType(tooltype)?.userFieldNodes(context).orEmpty() else emptyList()
        val schema = app.treelune.core.validation.Schema(
            id = list, displayName = s.shared("custom_fields_list"), description = "",
            category = app.treelune.core.validation.SchemaCategory.FIELD_TYPE,
            content = JSONObject().put("type", "object").put("properties", JSONObject().put(list,
                JSONObject().put("type", "array").put("items", JSONObject(app.treelune.core.fields.settings.FieldTypeSchemas.anyDefinition(context, own))))).toString()
        )
        val checked = SchemaValidator.validate(schema, mapOf(list to JsonUtils.toValue(fields)), context)
        if (!checked.isValid) return checked.errorMessage ?: s.shared("message_validation_error_simple")
        // What the schema cannot say: a setting's rule that depends on another beside it
        val definitions = (fields as? org.json.JSONArray)?.toFieldDefinitions().orEmpty()
        return definitions.firstNotNullOfOrNull { field ->
            app.treelune.core.fields.FieldConfigValidator.configRefusal(field, context)?.let { "Validation custom field '${field.displayName}': $it" }
        }
    }

    /**
     * assignNames on the raw config of a tool being created, returning the config to store.
     *
     * A config with no custom_fields comes back untouched, so the caller can run this over
     * every creation without asking first.
     */
    private fun assignMissingFieldNames(configJson: String, list: String): String {
        val config = JSONObject(configJson)
        val fieldsArray = config.optJSONArray(list) ?: return configJson
        if (fieldsArray.length() == 0) return configJson

        val fields = (0 until fieldsArray.length()).map { fieldsArray.getJSONObject(it).toFieldDefinition() }
        config.put(list, assignNames(fields).toJsonArray())
        return config.toString()
    }

    /**
     * Processes custom fields changes during tool instance config update.
     *
     * Runs on every config update, whatever the caller:
     * 1. Refusing technical names this service never assigned (invented names, renames)
     * 2. Assigning a technical name to each field that arrives without one
     * 3. Validating all field definitions
     *
     * What the change does to the entries is EntryMigration's, once the whole config is checked.
     *
     * @param tooltype The tool's type, whose own settings a user's field may hold
     * @param oldConfigJson Previous configuration JSON
     * @param newConfigJson New configuration JSON (with custom_fields possibly modified)
     * @param list The list of field definitions processed (ToolConfigSettings.fieldLists)
     * @param token Cancellation token
     * @return OperationResult with processed_config containing generated field names
     */
    private suspend fun processCustomFields(
        tooltype: String,
        oldConfigJson: String,
        newConfigJson: String,
        list: String,
        token: CancellationToken
    ): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        try {
            val oldConfig = JSONObject(oldConfigJson)
            val newConfig = JSONObject(newConfigJson)

            // Extract custom_fields arrays
            val oldFieldsArray = oldConfig.optJSONArray(list)
            val newFieldsArray = newConfig.optJSONArray(list)

            // Without user's fields, there is nothing to name or check
            if (newFieldsArray == null || newFieldsArray.length() == 0) {
                return OperationResult.success(mapOf("processed_config" to newConfigJson))
            }
            fieldsRefusal(tooltype, newConfigJson, list)?.let { return OperationResult.error(it) }

            // Parse field definitions
            val oldFields = if (oldFieldsArray != null) {
                oldFieldsArray.toFieldDefinitions()
            } else {
                emptyList<FieldDefinition>()
            }

            val newFieldsList = mutableListOf<FieldDefinition>()
            for (i in 0 until newFieldsArray.length()) {
                newFieldsList.add(newFieldsArray.getJSONObject(i).toFieldDefinition())
            }

            // Phase 0: A technical name is assigned here and nowhere else, so the only names a
            // caller may send are the ones this service handed out. A name matching no existing
            // field is either an invented one or a rename; the second silently destroys every
            // value stored under the old key, and nothing tells the two apart. Both are refused.
            val oldNames = oldFields.map { it.name }.toSet()
            val unknownNames = newFieldsList.map { it.name }.filter { it.isNotEmpty() && it !in oldNames }
            if (unknownNames.isNotEmpty()) {
                val message = s.shared("error_field_name_unknown").format(unknownNames.joinToString(", "))
                LogManager.service("Tool config sent unknown field name(s): ${unknownNames.joinToString(", ")}", "ERROR")
                return OperationResult.error(message)
            }

            // Phase 1: Assign a technical name to each new field (the ones sent without one).
            val processedFields = assignNames(newFieldsList)

            if (token.isCancelled) return OperationResult.cancelled()

            // Phase 2: Field definition validation (all fields must pass)
            val existingFieldsForValidation = processedFields.toMutableList()
            for ((index, field) in processedFields.withIndex()) {
                // For validation, exclude current field from existing list to avoid self-collision
                val otherFields = existingFieldsForValidation.filterIndexed { i, _ -> i != index }

                val validation = FieldConfigValidator.validate(field, otherFields, context)
                if (!validation.isValid) {
                    LogManager.service(
                        "Field validation failed for '${field.displayName}': ${validation.errorMessage}",
                        "ERROR"
                    )
                    return OperationResult.error(
                        "Validation custom field '${field.displayName}': ${validation.errorMessage}"
                    )
                }
            }

            // Phase 3: Build processed config with generated names
            val processedFieldsArray = processedFields.toJsonArray()
            newConfig.put(list, processedFieldsArray)

            return OperationResult.success(mapOf(
                "processed_config" to newConfig.toString()
            ))

        } catch (e: ValidationException) {
            LogManager.service("Custom fields validation error: ${e.message}", "ERROR", e)
            return OperationResult.error("Custom fields validation error: ${e.message}")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.service("Failed to process custom fields: ${e.message}", "ERROR", e)
            return OperationResult.error("Failed to process custom fields: ${e.message}")
        }
    }

    /**
     * Helper to retrieve zone name by ID
     */
    private suspend fun getZoneName(zoneId: String, context: Context): String? {
        if (zoneId.isBlank()) return null
        val coordinator = Coordinator(context)
        val result = coordinator.processUserAction("zones.get", mapOf("zone_id" to zoneId))
        return if (result.status == CommandStatus.SUCCESS) {
            val zone = result.data?.get("zone") as? Map<*, *>
            zone?.get("name") as? String
        } else null
    }

    companion object {
        /** An update's look alone (`look`), merged into the tool's config. */
        const val LOOK = "look"
        /** Parts of its config, written alone (ConfigChanges) */
        const val CHANGES = "changes"

        /** What a look alone may change: the tool's group, its tile's size and what it shows, its icon, the icon's colour, its texture. */
        val LOOK_KEYS = listOf("group", "tile_size", app.treelune.core.look.TileShow.KEY, "icon_name", app.treelune.core.themes.IconColor.KEY, app.treelune.core.themes.Texture.KEY)
    }
}
package app.treelune.core.services

import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.AiReadOnly
import app.treelune.core.fields.CoreFields
import app.treelune.core.fields.toJson
import app.treelune.core.fields.EntryStart
import android.content.Context
import app.treelune.core.database.transaction
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.commands.CommandStatus
import app.treelune.core.coordinator.Operation
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.dao.BaseToolDataDao
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.database.AppDatabase
import app.treelune.core.strings.Strings
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.DateTimeConverter
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject
import java.util.*
import app.treelune.core.validation.FieldPatternGrammar
import app.treelune.core.fields.EntryFilters
import androidx.sqlite.db.SimpleSQLiteQuery
import app.treelune.core.fields.NumericPrecision
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.validation.SchemaValidator
import app.treelune.core.validation.SystemManagedFields
import app.treelune.core.utils.JsonNulls
import app.treelune.core.validation.Schema
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.tools.BaseSchemas
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldContainer
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FieldValueValidator
import app.treelune.core.fields.RunningDurations
import app.treelune.core.fields.toJsonArray
import app.treelune.core.fields.withOptionsAdded
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.utils.LogManager
import app.treelune.core.files.OwnedFiles

/**
 * Centralized service for all tool_data operations
 * Replaces specialized services (TrackingService, etc.)
 */
class ToolDataService(private val context: Context) : ExecutableService {

    companion object {
        /** The parameters of tool_data.get. */
        private val GET_PARAMS = setOf(app.treelune.core.fields.ComputedFields.KEY, "tool_instance_id", "fields", "filters", "sort", "limit", "page", "running", "reference", "view", "start", "end")
        /** What a view's row has of an entry, besides the view's own fields. */
        private val ROW_FIELDS = listOf("id", "name", "timestamp")
        private val VALUES_PARAMS = setOf("tool_instance_id", "field", "limit")
        /** How many values a text field offers at most, the most frequent. */
        private const val VALUES_LIMIT = 20
    }

    private val s = Strings.`for`(context = context)
    private val writes by lazy { app.treelune.core.history.Writes(context) }

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        return try {
            when (operation) {
                "create" -> createEntry(params, token)
                "update" -> updateEntry(params, token)
                "delete" -> deleteEntry(params, token)
                "get" -> getEntries(params, token)       // Standard REST GET
                "values" -> getValues(params, token)     // The values a text field holds, to pick one in a filter
                "writable" -> getWritable(params, token) // The fields a caller fills, and those the app writes
                "get_single" -> getSingleEntry(params, token)  // GET single entry by ID
                "batch_create" -> batchCreateEntries(params, token)  // Batch create multiple entries
                "batch_update" -> batchUpdateEntries(params, token)  // Batch update multiple entries
                "batch_delete" -> batchDeleteEntries(params, token)  // Batch delete multiple entries
                "start_duration" -> startDuration(params, token)  // A DURATION field starts running
                "stop_duration" -> stopDuration(params, token)    // It stops, and the time elapsed is added to it
                else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // The caller stopped (a stop during an import): the write in progress is abandoned
            throw e
        } catch (e: Exception) {
            OperationResult.error(s.shared("service_error_tool_data_service").format(e.message ?: ""))
        }
    }

    /** @param batch The batch the entry belongs to, which keeps the tool's entries and notifies once at its end */
    private suspend fun createEntry(params: JSONObject, token: CancellationToken, batch: Batch? = null): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val toolInstanceId = params.optString("tool_instance_id")
        val name = params.optString("name", null)

        if (toolInstanceId.isEmpty()) {
            return OperationResult.error(s.shared("service_error_missing_required_params").format("tool_instance_id"))
        }
        // The app's own demo gives its ids; every other caller gets one made here
        val entryId = when (val given = app.treelune.core.coordinator.GivenId.read(params)) {
            app.treelune.core.coordinator.GivenId.Read.None -> UUID.randomUUID().toString()
            is app.treelune.core.coordinator.GivenId.Read.Accepted -> given.id
            is app.treelune.core.coordinator.GivenId.Read.Refused -> return OperationResult.error(s.shared("service_error_id_not_given").format(given.id))
        }

        val target = when (val loaded = batch?.targetOf(toolInstanceId) ?: loadWriteTarget(toolInstanceId)) {
            is WriteTarget.Refused -> return OperationResult.error(loaded.error)
            is WriteTarget.Ready -> loaded
        }
        aiReadOnlyRefusal(target, params.optJSONObject("data"), params.optJSONObject("extra"))?.let { return OperationResult.error(it) }
        // System-managed at the root of an entry: taken from the tool, never from the caller
        val tooltype = target.tool.tooltype

        // Payloads arrive in milliseconds from every caller, so they are stored as they come.
        // Fields the schema marks system-managed are the app's to produce: kept from the app
        // itself, dropped from a screen or the AI.
        // A key set to null is a field not given: taken out, so what is checked is what is stored
        val sent = params.optJSONObject("data")?.let { JsonNulls.withoutNullKeys(it) } ?: JSONObject()
        val byTheApp = app.treelune.core.coordinator.calledByTheApp()
        val given = if (byTheApp) sent else SystemManagedFields.dropFromData(sent, target.schema.content)
        if (stateRefused(target, params.optJSONObject("state"), byTheApp)) return OperationResult.error(s.shared("service_error_state_by_app"))
        // What its tool type writes itself, the ids of its parts
        val dataJson = (ToolTypeManager.getToolType(tooltype)?.completeEntry(ToolDataEntity(
            id = entryId, toolInstanceId = toolInstanceId, tooltype = tooltype, timestamp = null, name = name,
            data = given.toString(), createdAt = 0, updatedAt = 0, extra = null, state = null), before = null)?.data ?: given.toString())
        val extraJson = params.optJSONObject("extra")?.let { JsonNulls.withoutNullKeys(it) }?.takeIf { it.length() > 0 }?.toString()
        userFieldsRefusal(target, JSONObject(dataJson), null, extraJson?.let { JSONObject(it) })?.let { return OperationResult.error(it) }
        // Milliseconds are the contract. An absent timestamp means now, which is a default
        // written into the contract; any number is taken as milliseconds, Int and Double
        // included, since JSON decides the width on its own. Anything else is refused.
        val timestampAbsent = target.entryFields?.timestamp == CoreFieldUsage.ABSENT
        val timestamp = when {
            // A tool type whose entries have no date gets none, and one sent is refused
            !params.has("timestamp") && timestampAbsent -> null
            timestampAbsent -> return OperationResult.error(s.shared("service_error_timestamp_absent"))
            !params.has("timestamp") -> System.currentTimeMillis()
            params.opt("timestamp") is Number -> (params.opt("timestamp") as Number).toLong()
            else -> return OperationResult.error(s.shared("service_error_invalid_timestamp_format").format(params.opt("timestamp").toString()))
        }

        // State is written by the app and the entry's actions (a note's position, a message's
        // status), never entered in a form; a status-driven tool type sets it from the status given
        val stateJson = when (val started = startState(target, timestamp, params.optJSONObject("state")?.let { JsonNulls.withoutNullKeys(it) })) {
            is Started.Refused -> return OperationResult.error(started.error)
            is Started.State -> started.json
        }

        // A NUMERIC value holds the decimals its field says: rounded, not refused
        val finalDataJson = NumericPrecision.roundAll(dataJson, declaredFields(target))!!
        val finalExtraJson = NumericPrecision.roundAll(extraJson, userFields(target))

        // An open choice's new values join its options, in the same transaction as the entry
        val grownConfig = configWithNewOptions(target, finalDataJson, finalExtraJson)
        val checked = grownConfig?.let { target.withConfig(it) } ?: target

        validateEntry(checked, name, timestamp, finalDataJson, finalExtraJson, stateJson)
            ?.let { return OperationResult.error(it) }
        checkReferences(checked, finalDataJson, finalExtraJson, before = null)
            ?.let { return OperationResult.error(it) }
        // Its IMAGE fields' ids made its images: a form's prepared, a conversation's copied
        val planned = PlannedValues(finalDataJson, finalExtraJson)
        val images = when (val plan = imagesOf(checked, entryId, planned)) {
            is OwnedFiles.Plan.Refused -> return OperationResult.error(plan.error)
            is OwnedFiles.Plan.Ready -> plan.files
        }

        val now = System.currentTimeMillis()
        val entity = ToolDataEntity(
            id = entryId,
            toolInstanceId = toolInstanceId,
            tooltype = tooltype,
            timestamp = timestamp,
            name = name,
            data = planned.dataJson(images),
            createdAt = now,
            updatedAt = now,
            extra = planned.extraJson(images),
            state = stateJson
        )
        ToolTypeManager.getToolType(tooltype)?.refuseChange(checked.config, null, entity, context)?.let { return OperationResult.error(it) }

        val dao = getToolDataDao()
        val known = batch?.entriesOf(toolInstanceId)
        images.place()
        try {
            val stored = storeSettled(tooltype, { (known?.all() ?: dao.getByToolInstance(toolInstanceId)) + entity }, entity.id, checked.grown(grownConfig)) { settled ->
                refuseTakenName(checked, entity, known)
                writes.insertEntry(settled ?: entity)
                images.store()
            }
            known?.putAll(stored, entity)
        } catch (taken: NameTaken) {
            images.undo()
            return OperationResult.error(taken.message ?: "")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            images.undo()
            throw e
        }
        images.done()

        if (grownConfig != null) batch?.grew(toolInstanceId, checked)
        notifyWritten(toolInstanceId, grownConfig != null, batch)

        return OperationResult.success(
            data = mapOf(
                "id" to entity.id,
                "created_at" to entity.createdAt
            )
        )
    }

    /** Whether [sent] holds a state no one but the app writes ([byTheApp]), where the tool type says so (EntryFields.stateByApp). */
    private fun stateRefused(target: WriteTarget.Ready, sent: JSONObject?, byTheApp: Boolean): Boolean =
        !byTheApp && sent != null && sent.length() > 0 && target.entryFields?.stateByApp == true

    /** The state a new entry is written with, or why it is refused. */
    private sealed interface Started {
        data class State(val json: String?) : Started
        data class Refused(val error: String) : Started
    }

    /** The state a new entry of [target] dated [timestamp] is written with, [sent] as its creator gave it (EntryStart.decide). */
    private suspend fun startState(target: WriteTarget.Ready, timestamp: Long?, sent: JSONObject?): Started =
        when (val decided = EntryStart.decide(target.entryFields?.start, sent, app.treelune.core.coordinator.calledByTheApp(), System.currentTimeMillis(), timestamp)) {
            is EntryStart.Decision.Write -> Started.State(decided.state?.toString())
            is EntryStart.Decision.NoStatus -> Started.Refused(decided.start.refusal
                ?: s.shared("service_error_start_status").format(decided.given ?: "", decided.start.statuses.joinToString(", ")))
            is EntryStart.Decision.OtherFields -> Started.Refused(s.shared("service_error_start_state_fields").format(decided.fields.joinToString(", ")))
        }

    /** A name another entry of the tool already has, where names are unique. */
    private class NameTaken(message: String) : Exception(message)

    /**
     * Refuses [entry] when its tool type keeps names unique (EntryFields.nameUnique) and another
     * entry of the tool has the same one, the case and the spaces around not counted, naming it.
     * Run inside the write's transaction; [known], a batch's entries of the tool, are looked up by
     * name instead of reading the tool's entries.
     */
    private suspend fun refuseTakenName(target: WriteTarget.Ready, entry: ToolDataEntity, known: ToolEntries? = null) {
        val name = entry.name ?: return
        val declared = target.entryFields ?: return
        if (!declared.nameUnique) return
        val key = app.treelune.core.fields.CoreFields.uniqueKey(name)
        val taken = if (known != null) known.named(key, except = entry.id)
            else getToolDataDao().getByToolInstance(entry.toolInstanceId)
                .firstOrNull { it.id != entry.id && it.name != null && app.treelune.core.fields.CoreFields.uniqueKey(it.name) == key }
        taken?.let { throw NameTaken(s.shared("service_error_name_taken").format(it.name, it.id)) }
    }

    /**
     * The entries of one tool as a batch writes them: read once, then kept up to date with what
     * the batch stores, found by id and by name. A write in a batch reads them here: reading the
     * tool at each write made a batch of n entries cost n times the tool's size.
     */
    private class ToolEntries(entries: List<ToolDataEntity>) {
        private val byId = LinkedHashMap<String, ToolDataEntity>().apply { entries.forEach { put(it.id, it) } }
        private val byName = HashMap<String, MutableSet<String>>().apply {
            entries.forEach { e -> e.name?.let { getOrPut(app.treelune.core.fields.CoreFields.uniqueKey(it)) { mutableSetOf() }.add(e.id) } }
        }

        fun all(): List<ToolDataEntity> = byId.values.toList()

        fun byId(id: String): ToolDataEntity? = byId[id]

        /** An entry other than [except] whose name has the key [key]. */
        fun named(key: String, except: String): ToolDataEntity? =
            byName[key]?.firstOrNull { it != except }?.let { byId[it] }

        /** [written] as stored, the tool type's version of it if [settled] has one, and the others it settled. */
        fun putAll(settled: Map<String, ToolDataEntity>, written: ToolDataEntity) {
            put(settled[written.id] ?: written)
            settled.values.filter { it.id != written.id }.forEach { put(it) }
        }

        private fun put(entry: ToolDataEntity) {
            byId[entry.id]?.name?.let { byName[app.treelune.core.fields.CoreFields.uniqueKey(it)]?.remove(entry.id) }
            byId[entry.id] = entry
            entry.name?.let { byName.getOrPut(app.treelune.core.fields.CoreFields.uniqueKey(it)) { mutableSetOf() }.add(entry.id) }
        }
    }

    /**
     * What a batch writes: the entries of each tool it touches, the target each is written to
     * (the tool, its config and its entry schema, the same for every entry until one grows the
     * config), and the tools to notify at its end.
     */
    private inner class Batch {
        private val tools = HashMap<String, ToolEntries>()
        private val targets = HashMap<String, WriteTarget.Ready>()
        private val written = mutableSetOf<String>()
        private val grown = mutableSetOf<String>()

        suspend fun entriesOf(toolInstanceId: String): ToolEntries =
            tools.getOrPut(toolInstanceId) { ToolEntries(getToolDataDao().getByToolInstance(toolInstanceId)) }

        /** The tool's target, read once; a refusal is not kept, each entry gets it as it comes. */
        suspend fun targetOf(toolInstanceId: String): WriteTarget =
            targets[toolInstanceId] ?: loadWriteTarget(toolInstanceId).also { if (it is WriteTarget.Ready) targets[toolInstanceId] = it }

        /** The tool's target once an entry grew its config (an open choice's new option). */
        fun grew(toolInstanceId: String, target: WriteTarget.Ready) {
            targets[toolInstanceId] = target
        }

        fun wrote(toolInstanceId: String, configGrown: Boolean) {
            written.add(toolInstanceId)
            if (configGrown) grown.add(toolInstanceId)
        }

        /** Each tool written notified once. */
        suspend fun notifyAll() = written.forEach { notifyWritten(it, it in grown, null) }
    }

    /**
     * The screens told that [toolInstanceId]'s entries changed, and its config when a write grew
     * it; inside [batch], kept for its end.
     */
    private suspend fun notifyWritten(toolInstanceId: String, configGrown: Boolean, batch: Batch?) {
        if (batch != null) return batch.wrote(toolInstanceId, configGrown)
        val zoneId = getZoneIdForTool(toolInstanceId) ?: return
        DataChangeNotifier.notifyToolDataChanged(toolInstanceId, zoneId)
        if (configGrown) DataChangeNotifier.notifyToolsChanged(zoneId)
    }

    /**
     * Store one write together with what its tool type rewrites around it, all or nothing.
     *
     * [after] gives the tool instance's entries as they stand once the write is done, read only
     * when the tool type keeps a rule over them; [writtenId] is the entry created or updated (null
     * after a delete). [write] stores the write itself, handed the version the tool type settled
     * it to, or null when it left it as it was. [toolConfig] is the tool with its config grown by
     * an open choice, stored in the same transaction.
     *
     * @return The entries the tool type settled, by id, each stored as it is here
     */
    private suspend fun storeSettled(
        tooltype: String,
        after: suspend () -> List<ToolDataEntity>,
        writtenId: String?,
        toolConfig: ToolInstance? = null,
        write: suspend (settled: ToolDataEntity?) -> Unit
    ): Map<String, ToolDataEntity> {
        val now = System.currentTimeMillis()
        // The others the rule changed are stored with the time of this write
        val settled = ToolTypeManager.getToolType(tooltype)
            ?.settleEntries(after, writtenId)
            ?.map { if (it.id == writtenId) it else it.copy(updatedAt = now) }
            ?.associateBy { it.id }
            ?: emptyMap()
        val dao = getToolDataDao()

        AppDatabase.getDatabase(context).transaction {
            toolConfig?.let { writes.updateTool(it) }
            write(writtenId?.let { settled[it] })
            settled.values
                .filter { it.id != writtenId }
                .forEach { writes.updateEntry(it) }
        }
        return settled
    }

    /** @param batch The batch the entry belongs to, which keeps the tool's entries and notifies once at its end */
    private suspend fun updateEntry(params: JSONObject, token: CancellationToken, batch: Batch? = null): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val entryId = params.optString("id")
        val name = params.optString("name", null)
        // A name sent as null is cleared, as a key of data, extra or state is
        val clearName = params.has("name") && params.isNull("name")

        if (entryId.isEmpty()) {
            return OperationResult.error(s.shared("service_error_missing_id"))
        }

        val dao = getToolDataDao()
        val existingEntity = dao.getById(entryId)
            ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(entryId))

        val target = when (val loaded = batch?.targetOf(existingEntity.toolInstanceId) ?: loadWriteTarget(existingEntity.toolInstanceId)) {
            is WriteTarget.Refused -> return OperationResult.error(loaded.error)
            is WriteTarget.Ready -> loaded
        }
        // A passage of a text field changed in place (TextEdits): the fields edited join those
        // sent whole, as if sent so, all or none
        var sentData = params.optJSONObject("data")
        var sentExtra = params.optJSONObject("extra")
        params.optJSONArray(app.treelune.core.fields.TextEdits.PARAM)?.let { edits ->
            when (val applied = app.treelune.core.fields.TextEdits.apply(edits, JSONObject(existingEntity.data),
                existingEntity.extra?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }, declaredFields(target), userFields(target),
                sentData, sentExtra, s::shared)) {
                is app.treelune.core.fields.TextEdits.Result.Refused -> return OperationResult.error(applied.error)
                is app.treelune.core.fields.TextEdits.Result.Applied -> {
                    if (applied.data.isNotEmpty()) sentData = JSONObject(sentData?.toString() ?: "{}").apply { applied.data.forEach { (k, v) -> put(k, v) } }
                    if (applied.extra.isNotEmpty()) sentExtra = JSONObject(sentExtra?.toString() ?: "{}").apply { applied.extra.forEach { (k, v) -> put(k, v) } }
                }
            }
        }
        aiReadOnlyRefusal(target, sentData, sentExtra)?.let { return OperationResult.error(it) }

        // Payloads arrive in milliseconds from every caller, so they are stored as they come.
        // Fields the schema marks system-managed are the app's to produce: kept from the app
        // itself, dropped from a screen or the AI.
        val byTheApp = app.treelune.core.coordinator.calledByTheApp()
        val dataJson = sentData
            ?.let { (if (byTheApp) it else SystemManagedFields.dropFromData(it, target.schema.content)).toString() }
        val extraJson = sentExtra
        val stateJson = params.optJSONObject("state")
        // An entry's status follows its life, which its tool's operations and the app move on
        if (EntryStart.changesStatus(target.entryFields?.start, existingEntity.state, stateJson, byTheApp)) {
            return OperationResult.error(s.shared("service_error_status_changed"))
        }
        if (stateRefused(target, stateJson, byTheApp)) return OperationResult.error(s.shared("service_error_state_by_app"))

        // Milliseconds are the contract. An absent timestamp leaves the recorded one alone;
        // any number is taken as milliseconds. Anything else is refused, and any date on a tool
        // type whose entries have none.
        val timestamp = when {
            !params.has("timestamp") -> null
            target.entryFields?.timestamp == CoreFieldUsage.ABSENT -> return OperationResult.error(s.shared("service_error_timestamp_absent"))
            params.opt("timestamp") is Number -> (params.opt("timestamp") as Number).toLong()
            else -> return OperationResult.error(s.shared("service_error_invalid_timestamp_format").format(params.opt("timestamp").toString()))
        }

        // data, extra and state are merged the same way: a key sent overwrites, a key absent is
        // kept (in data, the system-managed ones included, the incoming data having lost them
        // above), a key sent as null is removed (how a value is cleared). data is never null:
        // emptied, it is the empty object.
        val mergedData = dataJson?.let { mergeObject(existingEntity.data, JSONObject(it)) ?: "{}" } ?: existingEntity.data
        val mergedExtra = mergeObject(existingEntity.extra, extraJson)
        val mergedState = mergeObject(existingEntity.state, stateJson)
        userFieldsRefusal(target, JSONObject(mergedData), existingEntity.extra?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }, extraJson)
            ?.let { return OperationResult.error(it) }

        // A NUMERIC value holds the decimals its field says: rounded, not refused
        val updatedEntity = existingEntity.copy(
            data = NumericPrecision.roundAll(mergedData, declaredFields(target))!!,
            extra = NumericPrecision.roundAll(mergedExtra, userFields(target)),
            state = mergedState,
            timestamp = timestamp ?: existingEntity.timestamp,
            name = if (clearName) null else name ?: existingEntity.name,
            updatedAt = System.currentTimeMillis()
        ).let { ToolTypeManager.getToolType(it.tooltype)?.completeEntry(it, existingEntity) ?: it }

        ToolTypeManager.getToolType(existingEntity.tooltype)?.refuseChange(target.config, existingEntity, updatedEntity, context)
            ?.let { return OperationResult.error(it) }

        // An open choice's new values join its options, in the same transaction as the entry
        val grownConfig = configWithNewOptions(target, updatedEntity.data, updatedEntity.extra)
        val checked = grownConfig?.let { target.withConfig(it) } ?: target

        // The whole entry is checked, not only the fields sent: after the merge it is what will be stored
        validateEntry(
            checked, updatedEntity.name, updatedEntity.timestamp, updatedEntity.data, updatedEntity.extra, updatedEntity.state
        )?.let { return OperationResult.error(it) }
        checkReferences(checked, updatedEntity.data, updatedEntity.extra, before = existingEntity)
            ?.let { return OperationResult.error(it) }
        // Its IMAGE fields' ids compared with the images it owns: the new ones made its, the
        // ones gone deleted
        val planned = PlannedValues(updatedEntity.data, updatedEntity.extra)
        val images = when (val plan = imagesOf(checked, entryId, planned)) {
            is OwnedFiles.Plan.Refused -> return OperationResult.error(plan.error)
            is OwnedFiles.Plan.Ready -> plan.files
        }
        val written = updatedEntity.copy(data = planned.dataJson(images), extra = planned.extraJson(images))

        val known = batch?.entriesOf(existingEntity.toolInstanceId)
        val after: suspend () -> List<ToolDataEntity> = {
            (known?.all() ?: dao.getByToolInstance(existingEntity.toolInstanceId)).map { if (it.id == written.id) written else it }
        }
        images.place()
        try {
            val stored = storeSettled(existingEntity.tooltype, after, written.id, checked.grown(grownConfig)) { settled ->
                refuseTakenName(checked, written, known)
                writes.updateEntry(settled ?: written)
                images.store()
            }
            known?.putAll(stored, written)
        } catch (taken: NameTaken) {
            images.undo()
            return OperationResult.error(taken.message ?: "")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            images.undo()
            throw e
        }
        images.done()

        if (grownConfig != null) batch?.grew(existingEntity.toolInstanceId, checked)
        notifyWritten(existingEntity.toolInstanceId, grownConfig != null, batch)

        return OperationResult.success(
            data = mapOf(
                "id" to written.id,
                "tool_instance_id" to existingEntity.toolInstanceId,
                "updated_at" to written.updatedAt
            )
        )
    }

    private suspend fun deleteEntry(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val entryId = params.optString("id")
        if (entryId.isEmpty()) {
            return OperationResult.error(s.shared("service_error_missing_id"))
        }

        val dao = getToolDataDao()

        // Verify entry exists before deletion (CRITICAL: AI must know if entry doesn't exist)
        val entity = dao.getById(entryId)
            ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(entryId))
        ToolTypeManager.getToolType(entity.tooltype)?.let { type ->
            type.refuseDelete(entity, { dao.getByToolInstance(entity.toolInstanceId) }, context)?.let { return OperationResult.error(it) }
        }
        // What designates it named before it goes, to anyone but a person (Dependents)
        Dependents.refusal(entity.name ?: entryId, params.optBoolean(Dependents.CONFIRM, false), s) { Dependents.of(context, Dependents.Target.Entry(entryId)) }
            ?.let { return OperationResult.error(it) }

        storeSettled(entity.tooltype, { dao.getByToolInstance(entity.toolInstanceId).filter { it.id != entryId } }, null) {
            writes.deleteEntry(entryId)
        }

        // Notify UI of data change in this tool instance
        val zoneId = getZoneIdForTool(entity.toolInstanceId)
        if (zoneId != null) {
            DataChangeNotifier.notifyToolDataChanged(entity.toolInstanceId, zoneId)
        }

        // The entry's tool, which a deletion by its id alone does not name, and which its words
        // in the history can no longer read once it is gone (Coordinator)
        return OperationResult.success(mapOf(
            "id" to entryId,
            "tool_instance_id" to entity.toolInstanceId,
            "deleted_at" to System.currentTimeMillis()
        ))
    }

    private suspend fun getEntries(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val toolInstanceId = params.optString("tool_instance_id")

        if (toolInstanceId.isEmpty()) {
            LogManager.service("ToolDataService.getEntries - toolInstanceId is empty, returning error", "ERROR")
            return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        }

        // A parameter this read does not take would be ignored, and the read widened in silence:
        // a period set with a key it does not know would return the whole history
        params.keys().asSequence().firstOrNull { it !in GET_PARAMS }?.let { param ->
            return OperationResult.error(s.shared("service_error_param_unknown").format(param, GET_PARAMS.joinToString(", ")))
        }

        // Filtering and pagination parameters
        val hasLimit = params.has("limit")
        val limit = if (hasLimit) params.optInt("limit") else Int.MAX_VALUE
        val page = params.optInt("page", 1)

        // Without a limit everything is on page 1, so asking for another one is a contradiction.
        // It used to be answered: (page - 1) * Int.MAX_VALUE gives an offset past any table on
        // page 2, and overflows to a negative one on page 3, which SQLite reads as no offset --
        // so page 3 returned page 1 and page 2 returned nothing, both without a word.
        if (!hasLimit && page != 1) {
            return OperationResult.error(s.shared("service_error_page_without_limit").format(page))
        }
        val offset = (page - 1) * limit

        params.optString("view").takeIf { it.isNotEmpty() }?.let { return getRows(params, toolInstanceId, it, if (hasLimit) limit else null, page) }

        val dao = getToolDataDao()

        // Only the entries with a DURATION field running, for a screen to show and stop them
        val running = params.optBoolean("running", false)

        // The instant the entries are read at, which a reading gives: what a computed field is computed at
        val reference = (params.opt("reference") as? Number)?.toLong() ?: System.currentTimeMillis()
        // The page, when an order by a computed field was made here
        var ordered: List<Map<String, Any?>>? = null

        val (entries, totalCount) = if (running) {
            val data = dao.getRunning(toolInstanceId)
            Pair(data, data.size)
        } else {
            // The value filters, a period being one on timestamp, checked against the tool's
            // fields: the tool type's, the user's, and the state keys offered as filters
            val target = when (val loaded = loadWriteTarget(toolInstanceId)) {
                is WriteTarget.Refused -> return OperationResult.error(loaded.error)
                is WriteTarget.Ready -> loaded
            }
            val declared = ToolTypeManager.getToolType(target.tool.tooltype)?.getEntryFields(target.config, context)
                ?: return OperationResult.error(s.shared("service_error_data_schema_not_found").format("", target.tool.tooltype))
            val fields = EntryFilters.filterableFields(declared, userFields(target)) { s.shared(it) }
            // A filter compared with a variable or a reading reads it once, at the reference the
            // caller gives (the instant a reading or a variable is read at), now otherwise
            val given = try {
                app.treelune.core.fields.FilterTerms.resolved(params.optJSONArray("filters") ?: JSONArray(),
                    params.optLong("reference").takeIf { params.has("reference") } ?: System.currentTimeMillis(), context) { s.shared(it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                return OperationResult.error(e.message ?: s.shared("error_unknown"))
            }
            val filters = when (val parsed = EntryFilters.parse(given, fields) { s.shared(it) }) {
                is EntryFilters.Parsed.Refused -> return OperationResult.error(parsed.error)
                is EntryFilters.Parsed.Ready -> parsed.filters
            }
            // The order, newest first without one (EntrySort); a manual position orders, never filters
            val sortFields = EntryFilters.sortableFields(declared, userFields(target)) { s.shared(it) } + app.treelune.core.fields.ComputedFields.byPath(target.config)
            val sort = when (val parsed = app.treelune.core.fields.EntrySort.parse(params.optJSONArray("sort") ?: JSONArray(), sortFields) { s.shared(it) }) {
                is app.treelune.core.fields.EntrySort.Parsed.Refused -> return OperationResult.error(parsed.error)
                is app.treelune.core.fields.EntrySort.Parsed.Ready -> parsed.keys
            }

            // The user's calendar, in whose day a time of day is compared and sorted
            val calendar = app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis())
            // The entry whose own conditions are judged, left out (ExcludedEntry)
            val excluded = app.treelune.core.reading.ExcludedEntry.current()
            // An order by a computed field, which the base does not hold: every entry the filters keep
            // computed, ordered here, then the page taken
            val byComputed = app.treelune.core.fields.ComputedFields.named(sort.map { it.field })
            if (byComputed.isNotEmpty()) {
                val every = EntryFilters.select(toolInstanceId, filters, sortFields, null, 0, calendar, emptyList(), excluded)
                val rows = withComputed(dao.getFiltered(SimpleSQLiteQuery(every.clause, every.args.toTypedArray())).map { ToolDataEntries.toMap(it) }, toolInstanceId, byComputed, reference)
                ordered = app.treelune.core.fields.EntrySort.ordered(rows, sort, sortFields, calendar).let { if (hasLimit) it.drop(offset).take(limit) else it }
                    .map { it - app.treelune.core.fields.ComputedFields.KEY - app.treelune.core.fields.ComputedFields.MISSING }
            }
            // The page read here already
            val select = EntryFilters.select(toolInstanceId, filters, sortFields, if (byComputed.isNotEmpty()) 0 else limit.takeIf { hasLimit }, if (byComputed.isNotEmpty()) 0 else offset, calendar,
                if (byComputed.isNotEmpty()) emptyList() else sort, excluded)
            val count = EntryFilters.count(toolInstanceId, filters, fields, calendar, excluded)
            Pair(
                dao.getFiltered(SimpleSQLiteQuery(select.clause, select.args.toTypedArray())),
                dao.countFiltered(SimpleSQLiteQuery(count.clause, count.args.toTypedArray()))
            )
        }
        
        val totalPages = if (totalCount == 0) 1 else ((totalCount - 1) / limit) + 1

        // The fields asked for, or the whole entries
        val fieldsFilter = params.optJSONArray("fields")?.let { fieldsArray ->
            val list = mutableListOf<String>()
            for (i in 0 until fieldsArray.length()) {
                list.add(fieldsArray.getString(i))
            }
            LogManager.service("ToolDataService.get: fieldsFilter = $list", "DEBUG")
            list
        }

        // A path that points nowhere is refused, never left out: the caller would read an entry
        // without the field it asked for as an entry without a value
        fieldsFilter?.let { FieldPatternGrammar.parse(it).invalid.firstOrNull() }?.let { path ->
            return OperationResult.error(s.shared("ai_error_field_invalid_pattern").format(path))
        }

        // The fields computed on each entry, those asked for alone: by their paths, or by `computed`
        val wanted = wantedComputed(params, fieldsFilter)
        val full = (ordered ?: entries.map { ToolDataEntries.toMap(it) }).let { if (wanted?.isEmpty() == true) it else withComputed(it, toolInstanceId, wanted, reference) }

        return OperationResult.success(
            data = mapOf(
                "entries" to full.map { fullEntry ->

                    // Apply fields filter if provided
                    if (fieldsFilter != null) {
                        filterEntryFields(fullEntry, fieldsFilter)  // Return filtered entry
                    } else {
                        fullEntry  // Return full entry if no filter
                    }
                },
                // Without a limit there is no page size to report: Int.MAX_VALUE is how the
                // query reads "no limit", not a number anyone asked for.
                "pagination" to buildMap {
                    put("current_page", page)
                    put("total_pages", totalPages)
                    put("total_entries", totalCount)
                    if (hasLimit) put("entries_per_page", limit)
                }
            )
        )
    }

    /**
     * The rows of the view [name] of the tool [toolInstanceId] (core/views) in place of its entries, computed between
     * `start` and `end`, kept by `filters` (the period's bounds among them, as for entries), in
     * `sort` or the view's own order, then the page asked. `fields`, when given, are the view's or
     * what a row has of an entry (its id, its name, its date).
     */
    private suspend fun getRows(params: JSONObject, toolInstanceId: String, name: String, limit: Int?, page: Int): OperationResult {
        if (params.optBoolean("running", false)) return OperationResult.error(s.shared("service_error_view_running").format(name))
        val target = app.treelune.core.selection.Reference(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, toolInstanceId)
        val at = (params.opt("reference") as? Number)?.toLong() ?: System.currentTimeMillis()
        val start = (params.opt("start") as? Number)?.toLong()
        val end = (params.opt("end") as? Number)?.toLong()
        val fields = params.optJSONArray("fields")?.let { array -> (0 until array.length()).map { array.getString(it) } }
        fields?.let { FieldPatternGrammar.parse(it).invalid.firstOrNull() }?.let { return OperationResult.error(s.shared("ai_error_field_invalid_pattern").format(it)) }
        val rows = try {
            val view = app.treelune.core.views.Views.of(target, name, context, s)
            fields?.firstOrNull { it !in view.fields && it !in ROW_FIELDS }?.let {
                return OperationResult.error(s.shared("service_error_view_field").format(name, it, (ROW_FIELDS + view.fields.keys).distinct().joinToString(", ")))
            }
            val sort = when (val parsed = app.treelune.core.fields.EntrySort.parse(params.optJSONArray("sort") ?: JSONArray(), view.fields) { s.shared(it) }) {
                is app.treelune.core.fields.EntrySort.Parsed.Refused -> return OperationResult.error(parsed.error)
                is app.treelune.core.fields.EntrySort.Parsed.Ready -> parsed.keys.ifEmpty { app.treelune.core.views.Views.defaultSort(target, name, context).orEmpty() }
            }
            val selection = app.treelune.core.selection.EntrySelection(target, sort = sort, view = name, period = app.treelune.core.selection.EntryPeriod(
                start?.let { app.treelune.core.selection.TimePoint.Fixed(it) }, end?.let { app.treelune.core.selection.TimePoint.Fixed(it) }))
            app.treelune.core.views.Views.periodProblem(view, selection, s)?.let { return OperationResult.error(it) }
            app.treelune.core.views.ViewRows.read(context, view, toolInstanceId, selection, start, end, params.optJSONArray("filters") ?: JSONArray(), at, s)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            return OperationResult.error(e.message ?: s.shared("error_unknown"))
        }
        val shown = if (limit == null) rows else rows.drop((page - 1) * limit).take(limit)
        return OperationResult.success(data = mapOf(
            "entries" to shown.map { row -> fields?.let { filterEntryFields(row, it) } ?: row },
            "pagination" to buildMap {
                put("current_page", page)
                put("total_pages", if (rows.isEmpty() || limit == null) 1 else (rows.size - 1) / limit + 1)
                put("total_entries", rows.size)
                limit?.let { put("entries_per_page", it) }
            }
        ))
    }

    /**
     * The values a text field holds among a tool's entries, the most frequent first: what a filter
     * on it offers to pick, besides typing. Params: tool_instance_id, field (a path, as in
     * filters), limit (default [VALUES_LIMIT]).
     */
    private suspend fun getValues(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        params.keys().asSequence().firstOrNull { it !in VALUES_PARAMS }?.let { param ->
            return OperationResult.error(s.shared("service_error_param_unknown").format(param, VALUES_PARAMS.joinToString(", ")))
        }
        val toolInstanceId = params.optString("tool_instance_id")
        if (toolInstanceId.isEmpty()) return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val path = params.optString("field")

        val target = when (val loaded = loadWriteTarget(toolInstanceId)) {
            is WriteTarget.Refused -> return OperationResult.error(loaded.error)
            is WriteTarget.Ready -> loaded
        }
        val declared = ToolTypeManager.getToolType(target.tool.tooltype)?.getEntryFields(target.config, context)
            ?: return OperationResult.error(s.shared("service_error_data_schema_not_found").format("", target.tool.tooltype))
        val fields = EntryFilters.filterableFields(declared, userFields(target)) { s.shared(it) }
        val field = fields[path]
            ?: return OperationResult.error(s.shared("service_error_filter_unknown_field").format(path, fields.keys.joinToString(", ")))
        // A number, a date or a choice is entered with its own input: only a text has values to offer
        if (field.type != FieldType.TEXT) return OperationResult.error(s.shared("service_error_values_not_text").format(field.displayName))

        val query = EntryFilters.values(toolInstanceId, path, params.optInt("limit", VALUES_LIMIT))
        val values = getToolDataDao().distinctValues(SimpleSQLiteQuery(query.clause, query.args.toTypedArray()))
        return OperationResult.success(mapOf("values" to values))
    }

    /**
     * The fields of a tool's entries a caller fills, and those the app writes itself. Filled: the
     * name and the date where the tool has them, the data fields but those its schema marks
     * system-managed (dropped from any write that is not the app's), the user's fields. Written by
     * the app: created_at, updated_at, those data fields, the state. An import asks it to tell a
     * column it can fill from one that names a field it cannot.
     *
     * Params: tool_instance_id. Answer: `written` (path → field), `not_written` (path → display name).
     */
    private suspend fun getWritable(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        val toolInstanceId = params.optString("tool_instance_id")
        if (toolInstanceId.isEmpty()) return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val target = when (val loaded = loadWriteTarget(toolInstanceId)) {
            is WriteTarget.Refused -> return OperationResult.error(loaded.error)
            is WriteTarget.Ready -> loaded
        }
        val declared = target.entryFields ?: EntryFields()
        val appManaged = SystemManagedFields.inData(target.schema.content)
        val text: (String) -> String = { s.shared(it) }

        val written = buildMap<String, FieldDefinition> {
            if (declared.name != CoreFieldUsage.ABSENT) put("name", CoreFields.name(text, declared.nameUnique, declared.nameLabel, declared.nameLength))
            if (declared.timestamp != CoreFieldUsage.ABSENT) put("timestamp", CoreFields.timestamp(text))
            declared.data.filter { it.definition.name !in appManaged }.forEach { put("data.${it.definition.name}", it.definition) }
            target.userFields.forEach { put("extra.${it.name}", it) }
        }
        val notWritten = buildMap<String, String> {
            put("created_at", CoreFields.createdAt(text).displayName)
            put("updated_at", CoreFields.updatedAt(text).displayName)
            declared.data.filter { it.definition.name in appManaged }.forEach { put("data.${it.definition.name}", it.definition.displayName) }
            declared.state.forEach { put("state.${it.definition.name}", it.definition.displayName) }
        }
        return OperationResult.success(mapOf(
            "written" to written.mapValues { JsonUtils.toMap(it.value.toJson()) },
            "not_written" to notWritten
        ))
    }

    private suspend fun getSingleEntry(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val entryId = params.optString("entry_id")
        if (entryId.isEmpty()) {
            return OperationResult.error(s.shared("service_error_missing_entry_id"))
        }

        val dao = getToolDataDao()
        val entity = dao.getById(entryId)
            ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(entryId))

        return OperationResult.success(data = mapOf("entry" to ToolDataEntries.toMap(entity).let { entry ->
            val wanted = wantedComputed(params, null)
            if (wanted?.isEmpty() == true) entry else withComputed(listOf(entry), entity.toolInstanceId, wanted, System.currentTimeMillis()).single()
        }))
    }

    /**
     * The computed fields a read asks for: those its [fields] name, or by `computed` every one
     * (true, a screen that shows them) or a list of names (a reading); null for every one. None
     * otherwise: a read that does not look at them does not pay for them, nor can a variable that
     * one of them reads come back to itself by counting the tool's entries.
     */
    private fun wantedComputed(params: JSONObject, fields: List<String>?): Set<String>? {
        val named = app.treelune.core.fields.ComputedFields.named(fields.orEmpty())
        return when (val asked = params.opt(app.treelune.core.fields.ComputedFields.KEY)) {
            true -> null
            is JSONArray -> named + (0 until asked.length()).map { asked.getString(it) }
            else -> named
        }
    }

    /** [entries] of the tool [toolInstanceId] with their computed fields at [at], those of [wanted] alone when given (ComputedFields). */
    private suspend fun withComputed(entries: List<Map<String, Any?>>, toolInstanceId: String, wanted: Set<String>?, at: Long): List<Map<String, Any?>> {
        val tool = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(toolInstanceId) ?: return entries
        return app.treelune.core.fields.ComputedFields.add(entries, JSONObject(tool.config_json), wanted, context, at)
    }

    /**
     * Batch create multiple tool data entries
     * Params: tool_instance_id, entries (see BatchEntryParams.forCreate)
     */
    private suspend fun batchCreateEntries(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val toolInstanceId = params.optString("tool_instance_id")
        val entriesArray = params.optJSONArray("entries")

        if (toolInstanceId.isEmpty() || entriesArray == null) {
            return OperationResult.error(s.shared("service_error_missing_required_params").format("tool_instance_id, entries"))
        }

        val createdIds = mutableListOf<String>()
        var successCount = 0
        var failureCount = 0
        // The user's fields of the tool, and how many created entries leave each one empty: told
        // back, since an omitted field is no error and nothing else would say it
        val extraNames = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(toolInstanceId)
            ?.let { tool -> JSONObject(tool.config_json).optJSONArray("extra_fields") }
            ?.let { fields -> (0 until fields.length()).map { fields.getJSONObject(it).optString("name") } }
            .orEmpty()
        val leftEmpty = mutableMapOf<String, Int>()
        // Each refusal by the entry's place in the batch, for a caller that answers line by line
        val refusals = mutableListOf<Map<String, Any>>()
        val batch = Batch()

        // Process each entry
        for (i in 0 until entriesArray.length()) {
            if (token.isCancelled) return OperationResult.cancelled()

            try {
                val entryJson = entriesArray.getJSONObject(i)

                val singleParams = BatchEntryParams.forCreate(entryJson, toolInstanceId)

                // Use existing createEntry logic
                val result = createEntry(singleParams, token, batch)

                if (result.success) {
                    result.data?.get("id")?.let { createdIds.add(it.toString()) }
                    successCount++
                    val extra = entryJson.optJSONObject("extra")
                    extraNames.filter { name -> extra == null || extra.isNull(name) || extra.opt(name)?.toString().isNullOrEmpty() }
                        .forEach { leftEmpty[it] = (leftEmpty[it] ?: 0) + 1 }
                } else {
                    refusals.add(mapOf("index" to i, "error" to (result.error ?: "")))
                    failureCount++
                    LogManager.service("Batch create failed for entry $i: ${result.error}", "WARN")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                refusals.add(mapOf("index" to i, "error" to (e.message ?: "")))
                failureCount++
                LogManager.service("Batch create exception for entry $i: ${e.message}", "ERROR", e)
            }
        }

        // Each tool written notified once, at the end
        batch.notifyAll()

        // MAJOR: Return error if ALL entries failed (AI must know about total failure)
        // Return success with visible counts if partial success (AI can parse failed_count)
        if (successCount == 0 && failureCount > 0) {
            return OperationResult.error(BatchRefusals.summary(refusals.map { (it["index"] as Int) to (it["error"] as String) }) { s.shared(it) })
        }

        // Log warning if partial failures occurred
        if (failureCount > 0) {
            LogManager.service(
                "Batch create completed with partial failures: $successCount succeeded, $failureCount failed",
                "WARN"
            )
        }

        return OperationResult.success(mapOf(
            "created_count" to successCount,
            "failed_count" to failureCount,
            "refusals" to refusals,
            "ids" to createdIds,
            "tool_instance_name" to toolInstanceId // For CommandExecutor system messages
        ) + (leftEmpty.takeIf { it.isNotEmpty() }?.let { mapOf("extra_left_empty" to it) } ?: emptyMap()))
    }

    /**
     * Batch update multiple tool data entries
     * Params: entries (array of objects with id, data?, timestamp?, name?)
     */
    private suspend fun batchUpdateEntries(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val entriesArray = params.optJSONArray("entries")

        if (entriesArray == null) {
            return OperationResult.error(s.shared("service_error_missing_required_params").format("entries"))
        }

        var successCount = 0
        var failureCount = 0

        // Process each entry
        // Each refusal by the entry's place in the batch, for a caller that answers line by line
        val refusals = mutableListOf<Map<String, Any>>()
        val batch = Batch()

        for (i in 0 until entriesArray.length()) {
            if (token.isCancelled) return OperationResult.cancelled()

            try {
                val entryJson = entriesArray.getJSONObject(i)
                val entryId = entryJson.optString("id")

                if (entryId.isEmpty()) {
                    refusals.add(mapOf("index" to i, "error" to s.shared("service_error_missing_id")))
                    LogManager.service(
                        "Batch update failed for entry $i: missing id",
                        "WARN"
                    )
                    failureCount++
                    continue
                }

                val singleParams = BatchEntryParams.forUpdate(entryJson, entryId)

                // Use existing updateEntry logic
                val result = updateEntry(singleParams, token, batch)

                if (result.success) {
                    successCount++
                } else {
                    refusals.add(mapOf("index" to i, "error" to (result.error ?: "")))
                    LogManager.service(
                        "Batch update failed for entry $i (id=$entryId): ${result.error}",
                        "WARN"
                    )
                    failureCount++
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                refusals.add(mapOf("index" to i, "error" to (e.message ?: "")))
                LogManager.service(
                    "Batch update exception for entry $i: ${e.message}",
                    "ERROR",
                    e
                )
                failureCount++
            }
        }

        // Each tool written notified once, at the end
        batch.notifyAll()

        // MAJOR: Return error if ALL entries failed (AI must know about total failure)
        // Return success with visible counts if partial success (AI can parse failed_count)
        if (successCount == 0 && failureCount > 0) {
            return OperationResult.error(BatchRefusals.summary(refusals.map { (it["index"] as Int) to (it["error"] as String) }) { s.shared(it) })
        }

        // Log warning if partial failures occurred
        if (failureCount > 0) {
            LogManager.service(
                "Batch update completed with partial failures: $successCount succeeded, $failureCount failed",
                "WARN"
            )
        }

        return OperationResult.success(mapOf(
            "updated_count" to successCount,
            "failed_count" to failureCount,
            "refusals" to refusals
        ))
    }

    /**
     * Batch delete multiple tool data entries
     * Params: ids (array of entry IDs to delete)
     */
    private suspend fun batchDeleteEntries(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()

        val idsArray = params.optJSONArray("ids")

        if (idsArray == null) {
            return OperationResult.error(s.shared("service_error_missing_required_params").format("ids"))
        }

        val dao = getToolDataDao()
        var successCount = 0
        var failureCount = 0
        // Each refusal by the entry's place in the batch
        val refusals = mutableListOf<Map<String, Any>>()
        // The tool of the entries, when they share one, read before they are gone (deleteEntry)
        val sharedTool = (0 until idsArray.length()).mapNotNull { dao.getById(idsArray.optString(it))?.toolInstanceId }.distinct().singleOrNull()

        // Process each ID
        for (i in 0 until idsArray.length()) {
            if (token.isCancelled) return OperationResult.cancelled()

            try {
                val entryId = idsArray.getString(i)

                if (entryId.isEmpty()) {
                    refusals.add(mapOf("index" to i, "error" to s.shared("service_error_missing_id")))
                    LogManager.service(
                        "Batch delete failed for entry $i: missing id",
                        "WARN"
                    )
                    failureCount++
                    continue
                }

                // Build params for single delete
                val singleParams = JSONObject().apply {
                    put("id", entryId)
                    if (params.optBoolean(Dependents.CONFIRM, false)) put(Dependents.CONFIRM, true)
                }

                // Use existing deleteEntry logic
                val result = deleteEntry(singleParams, token)

                if (result.success) {
                    successCount++
                } else {
                    refusals.add(mapOf("index" to i, "error" to (result.error ?: "")))
                    LogManager.service(
                        "Batch delete failed for entry $i (id=$entryId): ${result.error}",
                        "WARN"
                    )
                    failureCount++
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                refusals.add(mapOf("index" to i, "error" to (e.message ?: "")))
                LogManager.service(
                    "Batch delete exception for entry $i: ${e.message}",
                    "ERROR",
                    e
                )
                failureCount++
            }
        }

        // Note: No notification here - deleteEntry() already notifies for each entry

        // MAJOR: Return error if ALL entries failed (AI must know about total failure)
        // Return success with visible counts if partial success (AI can parse failed_count)
        if (successCount == 0 && failureCount > 0) {
            return OperationResult.error(BatchRefusals.summary(refusals.map { (it["index"] as Int) to (it["error"] as String) }) { s.shared(it) })
        }

        // Log warning if partial failures occurred
        if (failureCount > 0) {
            LogManager.service(
                "Batch delete completed with partial failures: $successCount succeeded, $failureCount failed",
                "WARN"
            )
        }

        return OperationResult.success(mapOf(
            "deleted_count" to successCount,
            "failed_count" to failureCount
        ) + (sharedTool?.let { mapOf("tool_instance_id" to it) } ?: emptyMap()))
    }

    /**
     * Starts a DURATION field of an entry: the instant goes into the entry's state, which is
     * where a stopwatch survives the app being killed.
     *
     * Params: id (the entry), container ("data" or "extra"), field (its name)
     */
    private suspend fun startDuration(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        val located = locateDuration(params) ?: return OperationResult.error(durationError(params))
        val (entity, target, container, field) = located
        durationAiReadOnlyRefusal(target, container, field)?.let { return OperationResult.error(it) }
        if (RunningDurations.startedAt(entity.state?.let { JSONObject(it) }, container, field) != null) {
            return OperationResult.error(s.shared("service_error_duration_running").format(field))
        }

        val now = System.currentTimeMillis()
        val state = RunningDurations.start(entity.state?.let { JSONObject(it) }, container, field, now)
        val updated = entity.copy(state = state.toString(), updatedAt = now)
        return storeDurationChange(target, updated, mapOf("id" to entity.id, "started_at" to now))
    }

    /**
     * Stops a running DURATION field: the time since it started is added to its value, and its
     * start leaves the state.
     *
     * Params: id (the entry), container ("data" or "extra"), field (its name)
     */
    private suspend fun stopDuration(params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        val located = locateDuration(params) ?: return OperationResult.error(durationError(params))
        val (entity, target, container, field) = located
        durationAiReadOnlyRefusal(target, container, field)?.let { return OperationResult.error(it) }
        val state = entity.state?.let { JSONObject(it) }
        if (RunningDurations.startedAt(state, container, field) == null) {
            return OperationResult.error(s.shared("service_error_duration_not_running").format(field))
        }

        val now = System.currentTimeMillis()
        val values = JSONObject(when (container) {
            FieldContainer.DATA -> entity.data
            FieldContainer.EXTRA -> entity.extra ?: "{}"
        })
        val stored = if (values.has(field)) values.getLong(field) else null
        val stopped = RunningDurations.stop(state, container, field, stored, now)
        values.put(field, stopped.value)

        val updated = entity.copy(
            data = if (container == FieldContainer.DATA) values.toString() else entity.data,
            extra = if (container == FieldContainer.EXTRA) values.toString() else entity.extra,
            state = stopped.state.takeIf { it.length() > 0 }?.toString(),
            updatedAt = now
        )
        return storeDurationChange(target, updated, mapOf("id" to entity.id, "value" to stopped.value))
    }

    /** An entry, its tool, and one of its DURATION fields, as a start or stop names them. */
    private data class LocatedDuration(
        val entity: ToolDataEntity,
        val target: WriteTarget.Ready,
        val container: FieldContainer,
        val field: String
    )

    /** The DURATION field [params] name, or null when there is none (durationError says why). */
    private suspend fun locateDuration(params: JSONObject): LocatedDuration? {
        val entity = getToolDataDao().getById(params.optString("id")) ?: return null
        val container = FieldContainer.entries.firstOrNull { it.key == params.optString("container") } ?: return null
        val field = params.optString("field").takeIf { it.isNotEmpty() } ?: return null
        val target = loadWriteTarget(entity.toolInstanceId) as? WriteTarget.Ready ?: return null

        val fields = when (container) {
            FieldContainer.DATA -> ToolTypeManager.getToolType(entity.tooltype)
                ?.getEntryFields(target.config, context)?.data?.map { it.definition } ?: emptyList()
            FieldContainer.EXTRA -> target.config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()
        }
        if (fields.none { it.name == field && it.type == FieldType.DURATION }) return null
        return LocatedDuration(entity, target, container, field)
    }

    /** The refusal of a start or a stop of the AI on a field it only reads (AiReadOnly). */
    private suspend fun durationAiReadOnlyRefusal(target: WriteTarget.Ready, container: FieldContainer, field: String): String? {
        val touched = JSONObject().put(field, true)
        return aiReadOnlyRefusal(target, touched.takeIf { container == FieldContainer.DATA }, touched.takeIf { container == FieldContainer.EXTRA })
    }

    private fun durationError(params: JSONObject): String =
        s.shared("service_error_duration_unknown").format(
            params.optString("id"), params.optString("container"), params.optString("field")
        )

    /** Checks and stores an entry a start or a stop rewrote, and notifies its tool. */
    private suspend fun storeDurationChange(
        target: WriteTarget.Ready,
        updated: ToolDataEntity,
        result: Map<String, Any>
    ): OperationResult {
        validateEntry(target, updated.name, updated.timestamp, updated.data, updated.extra, updated.state)
            ?.let { return OperationResult.error(it) }

        val dao = getToolDataDao()
        storeSettled(updated.tooltype, { dao.getByToolInstance(updated.toolInstanceId).map { if (it.id == updated.id) updated else it } }, updated.id) { settled -> writes.updateEntry(settled ?: updated) }

        getZoneIdForTool(updated.toolInstanceId)?.let { DataChangeNotifier.notifyToolDataChanged(updated.toolInstanceId, it) }
        return OperationResult.success(result)
    }

    /**
     * Gets the unified tool_data DAO
     */
    private fun getToolDataDao(): BaseToolDataDao {
        return AppDatabase.getDatabase(context).toolDataDao()
    }

    /**
     * Generates human-readable description of tool data action
     * Format: substantive form (e.g., "Utilisation de l'outil « Poids » (zone « Santé ») : ajout de 10 entrée(s)")
     * Usage: (a) UI validation display, (b) SystemMessage feedback
     */
    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        // A write by the entries' ids alone names no tool: theirs, when they share one
        if (params.optString("tool_instance_id").isBlank()) entriesTool(params)?.let { return verbalize(operation, JSONObject(params.toString()).put("tool_instance_id", it), context) }

        return when (operation) {
            "create", "batch_create" -> {
                val toolInstanceId = params.optString("tool_instance_id")
                val toolInfo = getToolInfo(toolInstanceId, context)

                val count = if (operation == "batch_create") {
                    params.optJSONArray("entries")?.length() ?: 1
                } else 1

                s.shared("action_verbalize_create_data").format(
                    toolInfo.name,
                    toolInfo.zoneName,
                    count
                )
            }
            "update", "batch_update" -> {
                val toolInstanceId = params.optString("tool_instance_id")
                val toolInfo = getToolInfo(toolInstanceId, context)

                val count = if (operation == "batch_update") {
                    params.optJSONArray("entries")?.length() ?: 1
                } else 1

                s.shared("action_verbalize_update_data").format(
                    toolInfo.name,
                    toolInfo.zoneName,
                    count
                )
            }
            "start_duration", "stop_duration" -> {
                val toolInfo = getToolInfo(params.optString("tool_instance_id"), context)
                s.shared("action_verbalize_${operation}").format(toolInfo.name, toolInfo.zoneName)
            }
            "delete", "batch_delete" -> {
                val toolInstanceId = params.optString("tool_instance_id")
                val toolInfo = getToolInfo(toolInstanceId, context)

                val count = if (operation == "batch_delete") {
                    params.optJSONArray("ids")?.length() ?: 1
                } else 1

                s.shared("action_verbalize_delete_data").format(
                    toolInfo.name,
                    toolInfo.zoneName,
                    count
                )
            }
            else -> s.shared("action_verbalize_unknown")
        }
    }

    /**
     * The tool the entries [params] designate by id belong to (`id`, `ids`, the `id` of each of
     * `entries`), when they all belong to one; null for none found or several.
     */
    private suspend fun entriesTool(params: JSONObject): String? {
        val ids = buildList {
            params.optString("id").takeIf { it.isNotEmpty() }?.let { add(it) }
            params.optJSONArray("ids")?.let { list -> for (i in 0 until list.length()) add(list.optString(i)) }
            params.optJSONArray("entries")?.let { list -> for (i in 0 until list.length()) list.optJSONObject(i)?.optString("id")?.takeIf { it.isNotEmpty() }?.let { add(it) } }
        }
        if (ids.isEmpty()) return null
        val dao = getToolDataDao()
        return ids.mapNotNull { dao.getById(it)?.toolInstanceId }.distinct().singleOrNull()
    }

    /**
     * Helper to get zone_id from tool_instance_id
     */
    private suspend fun getZoneIdForTool(toolInstanceId: String): String? {
        val database = AppDatabase.getDatabase(context)
        val toolInstanceDao = database.toolInstanceDao()
        val toolInstance = toolInstanceDao.getToolInstanceById(toolInstanceId)
        return toolInstance?.zone_id
    }

    /** The tool an entry is written to, as the write path needs it, or why it cannot be written to. */
    private sealed interface WriteTarget {
        /**
         * [schema] is the entry schema generated for the tool: its type's fields and the user's.
         * The field declarations are read once, at their first use, for every write that uses
         * this target (a batch keeps one per tool).
         */
        class Ready(val tool: ToolInstance, val config: JSONObject, val schema: Schema, context: Context) : WriteTarget {
            /** The core fields and the tool type's, as its type declares them for [config]. */
            val entryFields: EntryFields? by lazy { ToolTypeManager.getToolType(tool.tooltype)?.getEntryFields(config, context) }

            /** The fields the tool type declares in the entries' data. */
            val declaredFields: List<FieldDefinition> by lazy { entryFields?.data?.map { it.definition } ?: emptyList() }

            /** The user's fields, from the config's extra_fields. */
            val userFields: List<FieldDefinition> by lazy { config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList() }

            /** The same tool with [config], its schema generated anew. */
            fun withConfig(config: JSONObject, context: Context): Ready = Ready(
                tool, config, schema.copy(content = BaseSchemas.getEntrySchema(ToolTypeManager.getToolType(tool.tooltype)!!, config, context)), context
            )

            /** The tool to store with [grownConfig], or null when the config did not grow. */
            fun grown(grownConfig: JSONObject?): ToolInstance? =
                grownConfig?.let { tool.copy(config_json = it.toString(), updated_at = System.currentTimeMillis()) }
        }
        class Refused(val error: String) : WriteTarget
    }

    private fun WriteTarget.Ready.withConfig(config: JSONObject) = withConfig(config, context)

    /** A value read from JSON as the fields read it: a list for an array, as is otherwise. */
    private fun plainValue(value: Any): Any = if (value is org.json.JSONArray) JsonUtils.toList(value) else value

    /**
     * The tool's config once the new values an entry gives to its open CHOICE fields have joined
     * their options, or null when there are none. The user's fields keep their options in
     * extra_fields; a tool type's own open field, in the config it says (configWithOptionsAdded).
     */
    private fun configWithNewOptions(target: WriteTarget.Ready, dataJson: String, extraJson: String?): JSONObject? {
        var config = target.config
        var grown = false

        val extraValues = extraJson?.let { JSONObject(it) }
        val userFields = config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()
        val grownFields = userFields.map { field ->
            if (field.type != FieldType.CHOICE) return@map field
            val added = ChoiceSettings.fromConfig(field.config).newOptionsIn(extraValues?.opt(field.name)?.let { plainValue(it) })
            if (added.isEmpty()) field else field.withOptionsAdded(added).also { grown = true }
        }
        if (grown) config = JSONObject(config.toString()).put("extra_fields", grownFields.toJsonArray())

        val toolType = ToolTypeManager.getToolType(target.tool.tooltype) ?: return if (grown) config else null
        val dataValues = JSONObject(dataJson)
        toolType.getEntryFields(target.config, context).data.map { it.definition }
            .filter { it.type == FieldType.CHOICE }
            .forEach { field ->
                val added = ChoiceSettings.fromConfig(field.config).newOptionsIn(dataValues.opt(field.name)?.let { plainValue(it) })
                if (added.isNotEmpty()) {
                    config = toolType.configWithOptionsAdded(config, field.name, added)
                    grown = true
                }
            }

        return if (grown) config else null
    }



    /** Load a tool and its entry schema, read straight from the database and its config. */
    private suspend fun loadWriteTarget(toolInstanceId: String): WriteTarget {
        val tool = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(toolInstanceId)
            ?: return WriteTarget.Refused(s.shared("service_error_tool_instance_not_found"))
        val config = JSONObject(tool.config_json)
        val toolType = ToolTypeManager.getToolType(tool.tooltype)
            ?: return WriteTarget.Refused(s.shared("service_error_data_schema_not_found").format("", tool.tooltype))
        // A tool that shows others' entries keeps none of its own
        if (!toolType.keepsEntries()) return WriteTarget.Refused(s.shared("service_error_tool_keeps_no_entries").format(toolType.getDisplayName(context)))
        return WriteTarget.Ready(
            tool, config, Schema(
                id = "entries:${tool.id}",
                displayName = tool.tooltype,
                description = "",
                category = app.treelune.core.validation.SchemaCategory.TOOL_DATA,
                content = BaseSchemas.getEntrySchema(toolType, config, context)
            ),
            context
        )
    }

    /**
     * An entry's data and extra on their way to the database, read once for its images: as they
     * came when no copy changed an id, rewritten otherwise.
     */
    private class PlannedValues(private val dataJson: String, private val extraJson: String?) {
        val data = JSONObject(dataJson)
        val extra = extraJson?.let { JSONObject(it) }
        fun dataJson(images: OwnedFiles) = if (images.rewritten) data.toString() else dataJson
        fun extraJson(images: OwnedFiles) = if (images.rewritten) extra?.toString() else extraJson
    }

    /** What writing entry [entryId] of [target] with [values] does to its files (OwnedFiles). */
    private suspend fun imagesOf(target: WriteTarget.Ready, entryId: String, values: PlannedValues): OwnedFiles.Plan =
        OwnedFiles.plan(context, OwnedFiles.Owner.Entry(entryId), OwnedFiles.entrySlots(values.data, declaredFields(target), values.extra, userFields(target)) +
            OwnedFiles.configSlots(target.entryFields?.structure.orEmpty(), values.data), s::shared)

    /** The fields the tool type declares in the entries' data, for [target]'s config. */
    private fun declaredFields(target: WriteTarget.Ready): List<FieldDefinition> = target.declaredFields

    /**
     * The refusal of a write of the AI, a routine or an AI come through the MCP server that holds
     * fields the AI only reads (AiReadOnly), in [data] or [extra]; null for any other write. The
     * whole write is refused: written without them, the AI would take its values for recorded.
     */
    private suspend fun aiReadOnlyRefusal(target: WriteTarget.Ready, data: JSONObject?, extra: JSONObject?): String? {
        if (!AiReadOnly.refuses(app.treelune.core.coordinator.currentOrigin())) return null
        val held = AiReadOnly.held(data, declaredFields(target)) + AiReadOnly.held(extra, userFields(target))
        return if (held.isEmpty()) null else s.shared("service_error_ai_read_only").format(AiReadOnly.named(held) { s.shared(it) })
    }

    /**
     * The refusal of the user's fields [given] written by the AI, a routine or an outside client,
     * as the tool type rules them (ToolTypeContract.refuseUserFields), the entry's data [data]
     * and its user's fields [before] the write; null for any other write.
     */
    private suspend fun userFieldsRefusal(target: WriteTarget.Ready, data: JSONObject, before: JSONObject?, given: JSONObject?): String? {
        if (given == null || given.length() == 0 || !AiReadOnly.refuses(app.treelune.core.coordinator.currentOrigin())) return null
        val type = ToolTypeManager.getToolType(target.tool.tooltype) ?: return null
        return type.refuseUserFields(target.config, JsonUtils.toMap(data), JsonUtils.toMap(before), JsonUtils.toMap(given), context)
    }

    /** The user's fields of [target], from its config's extra_fields. */
    private fun userFields(target: WriteTarget.Ready): List<FieldDefinition> = target.userFields

    /**
     * Check an entry exactly as it is about to be stored: against its tool's data schema, custom
     * fields included, then against the value rules a schema cannot state (a RANGE's start <= end).
     *
     * Every write goes through here, whoever makes it -- a screen, the AI, the scheduler, a batch
     * -- so nothing the schema refuses can be stored.
     *
     * @return The error to hand back, or null when the entry is valid
     */
    private suspend fun validateEntry(
        target: WriteTarget.Ready,
        name: String?,
        timestamp: Long?,
        dataJson: String,
        extraJson: String?,
        stateJson: String?
    ): String? {
        val data = JsonUtils.toMap(dataJson)
        val extra = extraJson?.let { JsonUtils.toMap(it) }?.takeIf { it.isNotEmpty() }
        val state = stateJson?.let { JsonUtils.toMap(it) }?.takeIf { it.isNotEmpty() }
        val entry = mutableMapOf<String, Any?>(
            "tool_instance_id" to target.tool.id,
            "tooltype" to target.tool.tooltype,
            "data" to data
        )
        timestamp?.let { entry["timestamp"] = it }
        name?.let { entry["name"] = it }
        extra?.let { entry["extra"] = it }
        state?.let { entry["state"] = it }

        val result = SchemaValidator.validate(target.schema, entry, context)
        if (!result.isValid) return result.errorMessage ?: s.shared("service_error_validation_failed").format("")

        // What the schema cannot say, field by field: the tool type's fields and the user's
        for ((fields, values) in listOf(declaredFields(target) to data, userFields(target) to extra)) {
            for (field in fields) {
                val fieldResult = FieldValueValidator.validate(field, values?.get(field.name), context)
                if (!fieldResult.isValid) {
                    return s.shared("error_custom_field_validation_failed").format(field.displayName, fieldResult.errorMessage ?: "")
                }
            }
        }
        // What only the tool type knows across its fields (a whole day has no duration)
        return ToolTypeManager.getToolType(target.tool.tooltype)?.refuseEntry(target.config, data, state.orEmpty(), context)
    }

    /**
     * Check that each REFERENCE value an entry is given designates something that exists, and for
     * an entry, one of a tool instance the field takes. Only the values that change are checked:
     * a reference whose target was deleted since keeps its address, and the entry holding it stays
     * writable ([before], the entry as stored, null for a new one).
     *
     * @return The error to hand back, or null when every reference holds
     */
    private suspend fun checkReferences(target: WriteTarget.Ready, dataJson: String, extraJson: String?, before: ToolDataEntity?): String? {
        val containers = listOf(
            Triple(declaredFields(target), JsonUtils.toMap(dataJson), before?.data?.let { JsonUtils.toMap(it) }),
            Triple(userFields(target), extraJson?.let { JsonUtils.toMap(it) } ?: emptyMap<String, Any?>(), before?.extra?.let { JsonUtils.toMap(it) })
        )
        for ((fields, values, previous) in containers) {
            // Each reference of a multiple field, those it already held left unchecked
            for (field in fields.filter { it.type == FieldType.REFERENCE }) for (reference in ReferenceTarget.referencesOf(values[field.name])) {
                if (reference in ReferenceTarget.referencesOf(previous?.get(field.name))) continue
                app.treelune.core.fields.ReferenceCheck.refusal(field, reference, context, s)?.let { return it }
            }
        }
        return null
    }

    /**
     * [stored] with the keys of [sent] merged in: a key sent overwrites, a key absent is kept,
     * a key sent as null is removed. Null when nothing is left, an empty object saying nothing
     * a missing one does not.
     */
    private fun mergeObject(stored: String?, sent: JSONObject?): String? {
        if (sent == null) return stored
        val merged = JSONObject(stored ?: "{}")
        sent.keys().forEach { key ->
            if (sent.isNull(key)) merged.remove(key) else merged.put(key, sent.get(key))
        }
        return merged.takeIf { it.length() > 0 }?.toString()
    }

    /**
     * Helper data class for tool information
     */
    private data class ToolInfo(val name: String, val zoneName: String)

    /**
     * Helper to retrieve tool and zone information
     */
    private suspend fun getToolInfo(toolInstanceId: String, context: Context): ToolInfo {
        val s = Strings.`for`(context = context)
        val defaultName = s.shared("content_unnamed")

        if (toolInstanceId.isBlank()) {
            return ToolInfo(defaultName, defaultName)
        }

        val coordinator = Coordinator(context)

        // Get tool instance
        val toolResult = coordinator.processUserAction("tools.get", mapOf(
            "tool_instance_id" to toolInstanceId
        ))

        val toolName = if (toolResult.status == CommandStatus.SUCCESS) {
            val tool = toolResult.data?.get("tool_instance") as? Map<*, *>
            tool?.get("name") as? String ?: defaultName
        } else defaultName

        // Get zone name
        val zoneId = if (toolResult.status == CommandStatus.SUCCESS) {
            val tool = toolResult.data?.get("tool_instance") as? Map<*, *>
            tool?.get("zone_id") as? String
        } else null

        val zoneName = if (zoneId != null) {
            val zoneResult = coordinator.processUserAction("zones.get", mapOf("zone_id" to zoneId))
            if (zoneResult.status == CommandStatus.SUCCESS) {
                val zone = zoneResult.data?.get("zone") as? Map<*, *>
                zone?.get("name") as? String ?: defaultName
            } else defaultName
        } else defaultName

        return ToolInfo(toolName, zoneName)
    }

    /**
     * Filter entry fields according to requested fields list
     *
     * Where each path points is decided by FieldPatternGrammar, which is also what the
     * validation reads, so both ends agree on what a path means.
     *
     * @param entry Full entry map with all fields
     * @param requestedFields List of field paths to include
     * @return Filtered entry map with only requested fields
     */
    private fun filterEntryFields(entry: Map<String, Any?>, requestedFields: List<String>): Map<String, Any?> {
        val filtered = mutableMapOf<String, Any?>()
        val parsed = FieldPatternGrammar.parse(requestedFields)

        // Include requested root fields
        for (field in parsed.root) {
            if (entry.containsKey(field)) {
                filtered[field] = entry[field]
            }
        }

        parsed.inside.forEach { (container, keys) ->
            filterJsonField(entry, container, keys)?.let { filtered[container] = it }
        }

        return filtered
    }

    /**
     * Keep only the requested keys of one object field of an entry.
     *
     * Returns null when nothing was requested inside that field or the entry does not carry it,
     * so the caller leaves the field out of the result entirely.
     */
    private fun filterJsonField(
        entry: Map<String, Any?>,
        fieldName: String,
        requestedKeys: List<String>
    ): Map<String, Any?>? {
        if (requestedKeys.isEmpty()) return null

        @Suppress("UNCHECKED_CAST")
        val source = entry[fieldName] as? Map<String, Any?> ?: return null

        return source.filterKeys { it in requestedKeys }
    }
}
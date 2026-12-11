package app.treelune.core.services

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.LongOperation
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.transaction
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.CoreFields
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.fields.toJson
import app.treelune.core.imports.ColumnTarget
import app.treelune.core.imports.CsvReader
import app.treelune.core.imports.ImportPlanner
import app.treelune.core.imports.ImportTable
import app.treelune.core.imports.ImportTargets
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * The core's import (docs/DATA.md, « Import »), into any tool, the same for the screen and, later,
 * the AI and an API: lines of text values named by their column.
 *
 * The lines come from `csv`, the file's text, or from `file`, the id of a file joined to a message
 * (the files service), which the AI imports from without reading its lines.
 *
 * - detect: `tool_instance_id`, `csv` or `file`: a declaration to confirm, column by column (target, type,
 *   writing, an example read), with the ambiguities to settle and the lines that would be refused;
 *   `missing`, what apply would refuse in it as it stands (no column for a required name...), and
 *   how the tool takes a name (`unique_name`, `name_required`)
 * - apply: `tool_instance_id`, `csv` or `file`, `columns` (a complete declaration): the new fields created
 *   in the order of the columns, then each line written — an entry found by its key updated, the
 *   others created; a cell that does not read, or a line the service refuses, refuses that line
 *   alone. Refused whole: an incomplete declaration, naming what is missing, a key twice in the file.
 */
class ImportService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)
    private val coordinator = Coordinator(context)

    /** Writing a file's lines: never with another import, the demo or a backup. */
    override val longOperations = setOf("apply")

    /**
     * Off the main thread: a file of thousands of lines is read cell by cell, which on the screen's
     * thread freezes it until Android closes the app.
     */
    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { run(operation, params, token) }

    private suspend fun run(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        val toolInstanceId = params.optString("tool_instance_id").takeIf { it.isNotEmpty() }
            ?: return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val text = params.optString("file").takeIf { it.isNotEmpty() }?.let { fileId ->
            app.treelune.core.files.Files.textOf(context, fileId)
                ?: return OperationResult.error(s.shared("file_error_not_found").format(fileId))
        } ?: params.optString("csv")
        val table = try {
            CsvReader.read(text) { s.shared(it) }
        } catch (e: IllegalArgumentException) {
            return OperationResult.error(s.shared("import_error_file").format(e.message ?: ""))
        }
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        val toolInstance = tool.data?.get("tool_instance") as? Map<*, *> ?: return OperationResult.error(tool.error ?: s.shared("service_error_tool_instance_not_found"))
        @Suppress("UNCHECKED_CAST")
        val config = JsonUtils.toJSONObject(toolInstance["config"] as Map<String, Any?>)
        val toolType = ToolTypeManager.getToolType(toolInstance["tooltype"] as String)
            ?: return OperationResult.error(s.shared("service_error_tool_instance_not_found"))
        val entryFields = toolType.getEntryFields(config, context)
        val uniqueName = entryFields.nameUnique
        val nameRequired = entryFields.name == CoreFieldUsage.REQUIRED
        // What a column may fill, and the fields the app writes itself, as tool_data says it writes them
        val targets = try {
            ImportTargets.read(coordinator, toolInstanceId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            return OperationResult.error(e.message ?: "")
        }
        val zone = AppConfigManager.getDateTimeConfig().getZoneId()

        return when (operation) {
            "detect" -> {
                val proposals = ImportPlanner.detect(table, targets.fields, targets.notWritten, uniqueName, zone)
                OperationResult.success(mapOf(
                    "columns" to proposals.map { proposal ->
                        JsonUtils.toMap(proposal.declaration.toJson()) + mapOf(
                            "ambiguous" to proposal.ambiguous.map { it.name },
                            "example" to proposal.example?.let { (cell, read) -> mapOf("cell" to cell, "read" to read) },
                            "unreadable_lines" to proposal.unreadable,
                            "app_written" to proposal.appWritten?.let { mapOf("path" to it, "display_name" to targets.notWritten[it]) }
                        )
                    },
                    "lines" to table.rows.size,
                    // What the proposal still lacks, said as apply would refuse it, before anyone declares
                    "missing" to ImportPlanner.missing(table, proposals.map { it.declaration }, targets.fields, targets.notWritten, uniqueName, nameRequired) { s.shared(it) },
                    // How the tool takes a name, for a screen that checks its declaration as it changes
                    "unique_name" to uniqueName,
                    "name_required" to nameRequired
                ))
            }
            "apply" -> apply(toolInstanceId, config, table, params.optJSONArray("columns") ?: JSONArray(), targets, uniqueName, nameRequired, zone)
            else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
    }

    private suspend fun apply(
        toolInstanceId: String,
        config: JSONObject,
        table: ImportTable,
        columns: JSONArray,
        targets: ImportTargets,
        uniqueName: Boolean,
        nameRequired: Boolean,
        zone: java.time.ZoneId
    ): OperationResult {
        val declarations = try {
            ImportPlanner.declarationsOf(columns)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return OperationResult.error(s.shared("import_error_declaration").format(e.message ?: ""))
        }
        ImportPlanner.missing(table, declarations, targets.fields, targets.notWritten, uniqueName, nameRequired) { s.shared(it) }.takeIf { it.isNotEmpty() }
            ?.let { return OperationResult.error(s.shared("import_error_declaration").format(it.joinToString("; "))) }
        ImportPlanner.duplicateKeys(table, declarations).takeIf { it.isNotEmpty() }
            ?.let { return OperationResult.error(s.shared("import_error_duplicate_keys").format(it.joinToString(", "))) }
        val plan = ImportPlanner.plan(table, declarations, zone)

        // The new fields and every line in one transaction: a failure on the way writes nothing.
        // A line the service refuses is an answer, counted, and the others go on
        val report = try {
            AppDatabase.getDatabase(context).transaction {
                // The new fields, in the order of their columns, before the lines that fill them
                val added = declarations.filter { it.target == ColumnTarget.NEW }
                val newPaths = if (added.isEmpty()) emptyMap() else {
                    // The fields there kept as stored, what else an element holds included (a question's condition)
                    val extra = JSONArray((config.optJSONArray("extra_fields") ?: JSONArray()).toString()).apply { added.forEach { put(it.newField!!.toJson()) } }
                    val updated = coordinator.processUserAction("tools.update", mapOf(
                        "tool_instance_id" to toolInstanceId,
                        "config" to JsonUtils.toMap(JSONObject(config.toString()).put("extra_fields", extra))
                    ))
                    if (!updated.isSuccess) throw Refused(updated.error ?: "")
                    // The names the service gave them, the new fields being the last ones, in order
                    val reread = ToolFields.filterable(toolInstanceId, context, s).keys.filter { it.startsWith("extra.") }
                    val created = reread.takeLast(added.size)
                    added.map { it.column }.zip(created).toMap()
                }

                // The entries already there, found by their name when names are unique
                val existing = if (!uniqueName) emptyMap() else {
                    val result = coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to toolInstanceId, "fields" to listOf("id", "name")))
                    (result.data?.get("entries") as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<*, *>>()
                        .mapNotNull { e -> (e["name"] as? String)?.let { CoreFields.uniqueKey(it) to e["id"] as String } }.toMap()
                }

                // The lines in two batches, entries to create and entries to update, each read
                // once by the service; a line refused comes back by its place in its batch
                val creates = mutableListOf<Pair<Int, Map<String, Any>>>()
                val updates = mutableListOf<Pair<Int, Map<String, Any>>>()
                val refused = plan.refused.map { mapOf("line" to it.line, "column" to it.column, "cell" to it.cell, "reason" to s.shared("import_refused_cell").format(it.cell, s.shared("import_writing_${it.reason.lowercase()}"))) }.toMutableList()
                for (line in plan.lines) {
                    val data = mutableMapOf<String, Any>()
                    val extra = mutableMapOf<String, Any>()
                    var timestamp: Any? = null
                    (line.values + line.newValues.mapKeys { newPaths.getValue(it.key) }).forEach { (path, value) ->
                        when {
                            path == "timestamp" -> timestamp = value
                            path.startsWith("data.") -> data[path.removePrefix("data.")] = value
                            path.startsWith("extra.") -> extra[path.removePrefix("extra.")] = value
                        }
                    }
                    val entry = mutableMapOf<String, Any>("data" to data)
                    line.name?.let { entry["name"] = it }
                    if (extra.isNotEmpty()) entry["extra"] = extra
                    timestamp?.let { entry["timestamp"] = it }
                    val found = line.name?.let { existing[CoreFields.uniqueKey(it)] }
                    if (found != null) updates.add(line.line to entry + ("id" to found)) else creates.add(line.line to entry)
                }

                // The lines written so far, said as the operation's step, slice after slice
                val total = creates.size + updates.size
                var done = 0
                LongOperation.at(s.shared("import_progress").format(done.toString(), total.toString()))

                /**
                 * Writes [lines] by [operation], in slices of [SLICE] lines, each saying how far the
                 * import is; the number written, the refusals added to the report by line.
                 */
                suspend fun write(operation: String, countKey: String, lines: List<Pair<Int, Map<String, Any>>>): Int =
                    lines.chunked(SLICE).sumOf { batch ->
                        val result = coordinator.processUserAction(operation, mapOf("tool_instance_id" to toolInstanceId, "entries" to batch.map { it.second }))
                        // Every entry of the slice refused: the import as a whole, with what the service said
                        if (!result.isSuccess) throw Refused(result.error ?: "")
                        (result.data?.get("refusals") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().forEach { refusal ->
                            refused.add(mapOf("line" to batch[(refusal["index"] as Number).toInt()].first, "reason" to (refusal["error"] as? String ?: "")))
                        }
                        done += batch.size
                        LongOperation.at(s.shared("import_progress").format(done.toString(), total.toString()))
                        (result.data?.get(countKey) as? Number)?.toInt() ?: 0
                    }
                val created = write("tool_data.batch_create", "created_count", creates)
                val updated = write("tool_data.batch_update", "updated_count", updates)
                mapOf(
                    "created" to created,
                    "updated" to updated,
                    "refused" to refused.sortedBy { it["line"] as Int },
                    "new_fields" to newPaths.values.toList()
                )
            }
        } catch (refused: Refused) {
            return OperationResult.error(refused.message ?: "")
        }
        return OperationResult.success(report)
    }

    /** A refusal that undoes the whole import. */
    private class Refused(message: String) : Exception(message)

    private companion object {
        /** The lines written by one call of the service, between two steps said. */
        const val SLICE = 500
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        if (operation == "detect") return s.shared("action_verbalize_imports_detect")
        // A joined file is named, with its lines and the tool it goes into, for the validation card
        val file = params.optString("file").takeIf { it.isNotEmpty() }?.let { AppDatabase.getDatabase(context).fileDao().getById(it) }?.takeIf { it.lineCount != null }
            ?: return s.shared("action_verbalize_imports_apply")
        val tool = Coordinator(context).processUserAction("tools.get", mapOf("tool_instance_id" to params.optString("tool_instance_id")))
        @Suppress("UNCHECKED_CAST")
        val toolName = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.get("name") as? String
            ?: return s.shared("action_verbalize_imports_apply")
        return s.shared("action_verbalize_imports_apply_file").format(file.name, file.lineCount, toolName)
    }
}

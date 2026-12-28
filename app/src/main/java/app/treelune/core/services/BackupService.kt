package app.treelune.core.services

import app.treelune.core.files.FileEntity
import app.treelune.core.files.Files
import app.treelune.core.files.fileFormat
import app.treelune.core.files.isLinked
import android.content.Context
import app.treelune.core.utils.LogManager
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.strings.Strings
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.*
import app.treelune.core.ai.database.*
import app.treelune.core.database.transaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.treelune.core.ai.data.MessageSender
import app.treelune.core.ai.data.SessionType
import app.treelune.core.versioning.ChoiceOptionsAtV37
import app.treelune.core.versioning.FieldsAtV36
import app.treelune.core.versioning.NumericDecimalsAtV38
import app.treelune.core.versioning.ToolConfigsAtV39
import app.treelune.core.versioning.CatchUpAtV41
import app.treelune.core.versioning.FormatNullsAtV42
import app.treelune.core.versioning.TrackingUnitAtV43
import app.treelune.core.versioning.PointerAtV44
import app.treelune.core.versioning.EnrichmentTextAtV45
import app.treelune.core.versioning.PointerAtV46
import app.treelune.core.versioning.VariableValidationAtV49
import app.treelune.core.versioning.ScheduleDatesAtV51
import app.treelune.core.versioning.ConditionsAtV52
import app.treelune.core.versioning.GridAtV53
import app.treelune.core.versioning.ZoneGridAtV54
import app.treelune.core.versioning.UiAppearanceAtV55
import app.treelune.core.versioning.UiSizeStepAtV56
import app.treelune.core.versioning.UiThemeModeAtV57
import app.treelune.core.versioning.UiHueShiftAtV58
import app.treelune.core.versioning.TextLengthAtV61
import app.treelune.core.versioning.GroupsAtV62
import app.treelune.core.database.entities.VariableEntity
import app.treelune.core.versioning.JsonTransformers
import app.treelune.core.versioning.KeyCaseRenames
import org.json.JSONObject
import org.json.JSONArray
import app.treelune.core.ai.data.LegacyCatchUp

/**
 * Backup service - handles export, import and reset operations
 *
 * A backup is a zip: `backup.json`, every table as JSON, and `files/<id>.<extension>`, the kept
 * files (docs/DATA.md, « FILE »), copied file by file without going through the JSON — 200
 * photos in base64 would not fit in memory beside it. An export writes into the app's folder; an
 * import reads the file the user chose (SAF), given by its `uri`.
 *
 * Operations:
 * - export: the backup of all data, written into the app's folder (AppFolder) under
 *   `treelune_backup` and the minute. Or, given `selection` (PartSelection's stored form), the
 *   part of the app ticked (BackupPart, docs/DATA.md, « A part of the app »), under the name of its zone when
 *   there is one, `treelune_share` otherwise; refused while an element kept names one left out
 *   (PartLinks, a blocking link). Answer: `file_name`, `uri`, `elements`, `entries`,
 *   `missing_files`
 * - tree: what the app holds, its zones and their elements with every link between them
 *   (PartTree's stored form under `tree`), for the export's screen; given `uri`, what the backup
 *   there holds, for the import's, with `partial`, `taken_variable_names` and `identities`, each
 *   identity of the file the app holds by its id, `same` or `different` (Identity.sameAs), and
 *   `look_unknown`, what a restore would replace in the interface's look, in words (BackupLook)
 *   and, when the file carries session recipes, `recipe_arrivals` (recipeArrivals), read in the
 *   GitHub repository
 * - recipes: the session recipes of the GitHub repository, for the export's screen, asked apart
 *   as they come over the network: `names`, and `set`, false when no repository is set
 * - auto: the automatic backup's copy (AutoBackup), into the folder chosen, rolled; none when the
 *   data did not change since the last one. Answer: `written`
 * - import_part: `uri`, `selection`, `arrivals`, `replace_identities`?, `replace_apis`?,
 *   `replace_recipes`?, `recipe_providers`? (the session recipes an AI provider is made for): a part of the backup
 *   there added to the app (performImportPart, PartImport), one step of the history; an identity
 *   the app holds kept unless listed in `replace_identities`. Answer: `zones` (the new ones),
 *   `elements`, `entries`, `renamed` (each variable's name in the file and the one it took),
 *   `link_ids` and `links` (the links that arrived and the search for their files, LinkSearch),
 *   `files_missing`, `identities_added`, `identities_replaced`
 * - import: `uri`: data restored from a backup there (with version migrations): a zip, or the
 *   `.json` of the backups made before files, still readable. Answer: `links_unreachable`,
 *   `look_unknown` (what the app does not have of the backup's look, replaced, in words)
 * - reset: Wipe all data and restore defaults
 */
class BackupService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)
    private val database = AppDatabase.getDatabase(context)

    companion object {
        /** The tables, in the zip */
        private const val BACKUP_JSON = "backup.json"
        /** The icon packs, under the backup's data: each `{"id", "files": {name: text}}` */
        const val ICON_PACKS = "icon_packs"

        /** The pictures of a pack, in its object: each file's name and its hash */
        private const val PICTURES = "pictures"

        /** The pictures of the icon packs, in the zip: `icon_packs/<pack>/<file>` */
        private const val PACKS_DIR = "icon_packs/"

        /** The files' folder, in the zip */
        private const val FILES_DIR = "files/"
        /** The folder a backup before v92 held its images in, read as the files' */
        private const val FORMER_IMAGES_DIR = "images/"

        /** A routine as a backup's [item] holds it, in the form of the current schema. */
        fun routineOf(item: JSONObject): RoutineEntity = RoutineEntity(
            id = item.getString("id"),
            name = item.getString("name"),
            zoneId = item.getString("zone_id"),
            seedSessionId = item.getString("seed_session_id"),
            scheduleJson = item.optString("schedule_json", null),
            // Absent from a backup made before version 100: started by nothing but its schedule
            triggersJson = item.optString("triggers_json", "[]"),
            // Absent from a backup made before version 102, or without one
            emitEvent = item.optString("emit_event").ifEmpty { null },
            // A backup older than v41 is brought to this form first (CatchUpAtV41)
            catchUp = item.optString("catch_up").takeIf { it.isNotEmpty() },
            catchUpWindow = if (item.has("catch_up_window")) item.getLong("catch_up_window") else null,
            dismissOlderInstances = item.getBoolean("dismiss_older_instances"),
            providerId = if (item.isNull("provider_id")) null else item.getString("provider_id"),
            // Absent from a backup made before version 129
            fallbackProviderId = item.nullableString("fallback_provider_id"),
            isEnabled = item.getBoolean("is_enabled"),
            createdAt = item.getLong("created_at"),
            updatedAt = System.currentTimeMillis(), // Always now on import - prevents executing missed periods
            lastExecutionId = item.optString("last_execution_id", null),
            executionHistoryJson = item.optString("execution_history_json", "[]"),
            group = item.optString("group", null),
            // Absent from a backup made before version 70: a routine reaching everything
            accessJson = item.optString("access_json", "[]"),
            // Absent from a backup made before version 76: every run signalled, as the migration does
            notifyEnd = item.optString("notify_end", app.treelune.core.ai.data.RoutineSettings.NOTIFY_ALWAYS),
            // Absent from a backup made before version 77: the app's own AI, as the migration does
            identityId = item.nullableString("identity_id"),
            // A backup older than v89 is brought to this form first (RoutinesAtV89)
            description = item.nullableString("description"),
            iconName = item.getString("icon_name"),
            iconColor = item.nullableString("icon_color"),
            texture = item.nullableString("texture"),
            tileSize = item.getString("tile_size"),
            tileShow = item.getString("tile_show"),
            gridX = item.getInt("grid_x"),
            gridY = item.getInt("grid_y"),
            hidden = item.getBoolean("hidden"),
            // Absent from a backup made before version 115: run alone and opened as a conversation
            usage = item.optString(app.treelune.core.ai.data.RoutineSettings.USAGE).ifEmpty { app.treelune.core.ai.data.RoutineSettings.USAGE_ALONE_OR_CONVERSATION }
        )

        /** A Task as a backup's [item] holds it, in the form of the current schema. */
        fun taskOf(item: JSONObject): app.treelune.core.tasks.TaskEntity = app.treelune.core.tasks.TaskEntity(
            id = item.getString("id"),
            zoneId = item.getString("zone_id"),
            name = item.getString("name"),
            description = item.nullableString("description"),
            iconName = item.getString("icon_name"),
            iconColor = item.nullableString("icon_color"),
            texture = item.nullableString("texture"),
            tileSize = item.getString("tile_size"),
            tileShow = item.getString("tile_show"),
            group = item.nullableString("group"),
            gridX = item.getInt("grid_x"),
            gridY = item.getInt("grid_y"),
            hidden = item.getBoolean("hidden"),
            isEnabled = item.getBoolean("is_enabled"),
            scheduleJson = item.nullableString("schedule_json"),
            catchUp = item.nullableString("catch_up"),
            catchUpWindow = if (item.isNull("catch_up_window")) null else item.getLong("catch_up_window"),
            dismissOlderInstances = item.getBoolean("dismiss_older_instances"),
            notifyEnd = item.getString("notify_end"),
            stepsJson = item.getString("steps_json"),
            createdAt = item.getLong("created_at"),
            updatedAt = item.getLong("updated_at"),
            // Absent from a backup made before version 99: started by nothing but its schedule
            triggersJson = item.nullableString("triggers_json"),
            // Absent from a backup made before version 102: it emits nothing
            emitEvent = item.nullableString("emit_event")
        )

        /** A readout as a backup and a part carry it: its row, its settings as stored. */
        fun readoutJson(readout: app.treelune.core.readouts.ReadoutEntity): JSONObject = JSONObject().apply {
            put("id", readout.id)
            put("zone_id", readout.zoneId)
            put("name", readout.name)
            put("description", readout.description ?: JSONObject.NULL)
            put("icon_name", readout.iconName)
            put("icon_color", readout.iconColor ?: JSONObject.NULL)
            put("texture", readout.texture ?: JSONObject.NULL)
            put("tile_size", readout.tileSize)
            put("tile_show", readout.tileShow)
            put("group", readout.group ?: JSONObject.NULL)
            put("grid_x", readout.gridX)
            put("grid_y", readout.gridY)
            put("hidden", readout.hidden)
            put("settings_json", readout.settingsJson)
            put("created_at", readout.createdAt)
            put("updated_at", readout.updatedAt)
        }

        fun readoutOf(item: JSONObject): app.treelune.core.readouts.ReadoutEntity = app.treelune.core.readouts.ReadoutEntity(
            id = item.getString("id"),
            zoneId = item.getString("zone_id"),
            name = item.getString("name"),
            description = item.nullableString("description"),
            iconName = item.getString("icon_name"),
            iconColor = item.nullableString("icon_color"),
            texture = item.nullableString("texture"),
            tileSize = item.getString("tile_size"),
            tileShow = item.getString("tile_show"),
            group = item.nullableString("group"),
            gridX = item.getInt("grid_x"),
            gridY = item.getInt("grid_y"),
            hidden = item.getBoolean("hidden"),
            settingsJson = item.getString("settings_json"),
            createdAt = item.getLong("created_at"),
            updatedAt = item.getLong("updated_at")
        )
    }

    /** Both read or rewrite the whole base: never with another, the demo or an import. */
    override val longOperations = setOf("export", "import", "import_part", "auto")

    override suspend fun execute(
        operation: String,
        params: JSONObject,
        token: CancellationToken
    ): OperationResult {
        return withContext(Dispatchers.IO) {
            when (operation) {
                "export" -> if (params.has("selection")) performExportPart(params, token) else performExport(token)
                "tree" -> performTree(params, token)
                "recipes" -> performRecipes()
                "auto" -> performAuto(token)
                "import" -> performImport(params.optString("uri"), token)
                "import_part" -> performImportPart(params, token)
                "reset" -> performReset(token)
                else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
            }
        }
    }

    /** All data written as a backup zip to [uri]: the tables as JSON, then each image's file. */
    /** The whole app, written into the app's folder (writeIntoFolder). */
    private suspend fun performExport(token: CancellationToken): OperationResult {
        val folder = when (val read = folder()) {
            is Folder.Refused -> return OperationResult.error(read.message)
            is Folder.Ready -> read.folder
        }
        LogManager.service("Starting backup export")
        val built = build(token) ?: return OperationResult.cancelled()
        return writeIntoFolder(folder, built, s.shared("backup_file_name"), token)
    }

    /**
     * The part of the app [params]' `selection` ticks, written into the app's folder: built as a
     * whole backup, then cut (BackupPart); its files beside it.
     */
    private suspend fun performExportPart(params: JSONObject, token: CancellationToken): OperationResult {
        val asked = try {
            app.treelune.core.backup.PartSelection.read(params.getJSONObject("selection"))
        } catch (e: org.json.JSONException) {
            return OperationResult.error(s.shared("share_error_selection").format(e.message ?: ""))
        }
        // The folder first: nothing is read for a file that cannot be written
        val folder = when (val read = folder()) {
            is Folder.Refused -> return OperationResult.error(read.message)
            is Folder.Ready -> read.folder
        }
        val whole = build(token) ?: return OperationResult.cancelled()
        // Only what the export's screen would offer: the demo never goes
        // The recipes are the repository's, no backup's: one gone since is said when it is read, below
        val selection = asked.within(app.treelune.core.backup.PartTree.of(whole.json)).copy(recipes = asked.recipes)
        val part = try {
            app.treelune.core.backup.BackupPart.cut(whole.json, selection, app.treelune.core.secrets.SecretSettings.names(app.treelune.core.apis.ApiSettings.nodes(context)), ::holderName)
        } catch (e: IllegalArgumentException) {
            return OperationResult.error(s.shared("share_error_selection").format(e.message ?: ""))
        }
        // An element kept that names one left out would arrive broken: the first such link refuses
        app.treelune.core.backup.PartLinks.of(whole.json, selection).firstOrNull { it.blocking }?.let { link ->
            return OperationResult.error(app.treelune.core.backup.PartLinks.text(link, { app.treelune.core.backup.PartLinks.name(whole.json, it) }, s::shared))
        }
        // An identity arrives as its identity file imports: one that does not make a file stops here, not on the other phone
        // The recipes its APIs name and those ticked go with it, read in the repository as they are now
        try {
            val apis = part.getJSONObject("data").optJSONArray("apis")?.let { rows -> (0 until rows.length()).map { rows.getJSONObject(it) } }.orEmpty()
            app.treelune.core.github.RecipeFiles.read(context, apis, selection.recipes).takeIf { it.length() > 0 }
                ?.let { part.getJSONObject("data").put(app.treelune.core.github.RecipeFiles.KEY, it) }
        } catch (e: app.treelune.core.apis.ApiCall.Failure) {
            return OperationResult.error(s.shared("share_error_recipe").format(s.shared(e.key).format(*e.args)))
        }
        val today = app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis()).today()
        part.getJSONObject("data").getJSONArray("identities").let { rows -> (0 until rows.length()).map { app.treelune.core.backup.BackupPart.identity(rows.getJSONObject(it)) } }.forEach { identity ->
            try {
                app.treelune.core.identities.IdentityFile.write(identity, today)
            } catch (e: app.treelune.core.identities.IdentityFile.Refused) {
                return OperationResult.error(s.shared("share_error_identity").format(identity.name, s.shared(e.key).format(*e.args)))
            }
        }
        val kept = app.treelune.core.backup.BackupPart.fileIds(part)
        val built = Built(part, whole.files.filter { it.id in kept }, whole.missingIds intersect kept)

        // Named after its zone when it holds one, the share's name otherwise
        val zones = part.getJSONObject("data").getJSONArray("zones")
        val title = if (zones.length() == 1) zones.getJSONObject(0).getString("name") else s.shared("share_file_name")
        return writeIntoFolder(folder, built, title, token)
    }

    /** The name of a zone shared without its details (BackupPart.cut): numbered when it is one of several. */
    private fun holderName(number: Int?): String =
        number?.let { s.shared("share_zone_holder_numbered").format(it) } ?: s.shared("share_zone_holder")

    /** The app's folder ready to write in, or why not. */
    private sealed class Folder {
        class Ready(val folder: android.net.Uri) : Folder()
        class Refused(val message: String) : Folder()
    }

    private suspend fun folder(): Folder = when (val read = app.treelune.core.exports.AppFolder.read(context)) {
        app.treelune.core.exports.AppFolder.Read.NoFolder -> Folder.Refused(s.shared("export_error_no_folder"))
        app.treelune.core.exports.AppFolder.Read.Lost -> Folder.Refused(s.shared("export_error_folder_lost"))
        is app.treelune.core.exports.AppFolder.Read.Ready -> Folder.Ready(read.folder)
    }

    /**
     * [built] written into [folder] as a backup zip named after [title] and the minute, never over
     * another file (AppFolder). Answer: `file_name`, `uri`, `elements` (its tools, variables,
     * routines and identities, as the export's screen counts them), `entries`, `missing_images`.
     */
    private fun writeIntoFolder(folder: android.net.Uri, built: Built, title: String, token: CancellationToken): OperationResult {
        val zone = app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()
        val minute = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm").format(java.time.Instant.now().atZone(zone))
        val base = try {
            "${app.treelune.core.utils.FileNames.clean(title)}_$minute"
        } catch (e: IllegalArgumentException) {
            return OperationResult.error(s.shared("share_error_file_name").format(title))
        }
        val written = try {
            // Stopped midway, the half-written file is removed (AppFolder.write)
            app.treelune.core.exports.AppFolder.write(context, folder, base, "zip") { output ->
                if (!writeZip(output, built, token)) throw java.util.concurrent.CancellationException()
            }
        } catch (e: java.util.concurrent.CancellationException) {
            return OperationResult.cancelled()
        } catch (e: Exception) {
            LogManager.service("Backup: $base not written: ${e.message}", "ERROR", e)
            return OperationResult.error(s.shared("export_error_write").format(base))
        }

        val data = built.json.getJSONObject("data")
        val elements = listOf("tool_instances", "variables", "routines", "identities", "tasks", "apis", "readouts").sumOf { data.optJSONArray(it)?.length() ?: 0 } +
            app.treelune.core.github.RecipeFiles.sessionsIn(data).size
        val entries = data.optJSONArray("tool_data")?.length() ?: 0
        LogManager.service("Backup: ${written.second} written, $elements elements, $entries entries, ${built.files.size} files, ${built.missing} without their file")
        return OperationResult.success(mapOf(
            "file_name" to written.second,
            "uri" to written.first.toString(),
            "elements" to elements,
            "entries" to entries,
            "missing_files" to built.missing
        ))
    }

    /**
     * What the app holds, as the export's screen ticks it (PartTree); or, given `uri`, what the
     * backup there holds, as the import's screen ticks it, with whether it is a part and the
     * variables' names the app already has (a variable of the file under a taken name arrives
     * under another, PartImport.arrivalNames).
     */
    private suspend fun performTree(params: JSONObject, token: CancellationToken): OperationResult {
        if (!params.has("uri")) {
            val built = build(token) ?: return OperationResult.cancelled()
            return OperationResult.success(mapOf("tree" to app.treelune.core.utils.JsonUtils.toMap(app.treelune.core.backup.PartTree.of(built.json).toJson())))
        }
        val staging = Files.importDir(context)
        return try {
            val document = when (val opened = open(params.getString("uri"), staging)) {
                is Opened.Refused -> return OperationResult.error(opened.message)
                is Opened.Read -> opened.document
            }
            OperationResult.success(mapOf(
                "tree" to app.treelune.core.utils.JsonUtils.toMap(app.treelune.core.backup.PartTree.of(document).toJson()),
                "partial" to app.treelune.core.backup.BackupPart.isPartial(document),
                "look_unknown" to app.treelune.core.backup.BackupLook.unknown(document.getJSONObject("data"), context).map { it.text(context) },
                "taken_variable_names" to database.variableDao().getAll().map { it.name },
                "identities" to (document.getJSONObject("data").optJSONArray("identities") ?: JSONArray()).let { rows ->
                    (0 until rows.length()).map { app.treelune.core.backup.BackupPart.identity(rows.getJSONObject(it)) }
                }.mapNotNull { identity ->
                    database.identityDao().getById(identity.id)?.let { held -> identity.id to if (held.toIdentity().sameAs(identity)) "same" else "different" }
                }.toMap(),
                // Each API of the file the app holds, whether it is the same but for the key, which never comes
                "apis" to (document.getJSONObject("data").optJSONArray("apis") ?: JSONArray()).let { rows ->
                    val secrets = app.treelune.core.secrets.SecretSettings.names(app.treelune.core.apis.ApiSettings.nodes(context))
                    fun withoutKey(config: String) = app.treelune.core.utils.JsonUtils.toMap(JSONObject(config).apply { secrets.forEach { remove(it) } })
                    (0 until rows.length()).map { rows.getJSONObject(it) }.mapNotNull { api ->
                        database.apiDao().get(api.getString("id"))?.let { held ->
                            api.getString("id") to if (held.name == api.getString("name") && withoutKey(held.configJson) == withoutKey(api.getString("config_json"))) "same" else "different"
                        }
                    }.toMap()
                },
                "taken_api_names" to database.apiDao().getAll().map { it.name },
                // Each pack of the file the app holds, whether its files are the same
                "icon_packs" to (document.getJSONObject("data").optJSONArray(ICON_PACKS) ?: JSONArray()).let { rows ->
                    val store = app.treelune.core.icons.Icons.packs(context)
                    val held = store.all().map { it.packs.single().id }.toSet()
                    (0 until rows.length()).map { rows.getJSONObject(it) }.filter { it.getString("id") in held }.associate { pack ->
                        val own = iconPackJson(pack.getString("id"))
                        pack.getString("id") to if (texts(pack, "files") == texts(own, "files") && texts(pack, PICTURES) == texts(own, PICTURES)) "same" else "different"
                    }
                },
                // Each scene and lot of the file the app holds, whether its files are the same
                "backgrounds" to app.treelune.core.background.BackgroundBackup.held(document.getJSONObject("data").optJSONArray(app.treelune.core.background.BackgroundBackup.LIBRARY),
                    app.treelune.core.background.Backgrounds.library(context), { s.shared(it) }).mapValues { if (it.value) "same" else "different" },
                "recipe_arrivals" to recipeArrivals(document.getJSONObject("data")),
                // The secrets each API's recipe asks for, by the API's id
                "api_secrets" to (document.getJSONObject("data").optJSONArray("apis") ?: JSONArray()).let { rows ->
                    (0 until rows.length()).map { rows.getJSONObject(it) }.mapNotNull { api ->
                        val config = JSONObject(api.getString("config_json"))
                        val spec = config.optString(app.treelune.core.apis.ApiSettings.RECIPE_SPEC)
                        if (!app.treelune.core.apis.ApiSettings.isRecipe(config) || spec.isEmpty()) null
                        else api.getString("id") to app.treelune.core.github.RecipeSecret.of(JSONObject(spec)).map { it.toMap() }
                    }.toMap()
                }
            ))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.service("Backup not read: ${e.message}", "ERROR", e)
            OperationResult.error(s.shared("backup_invalid_file"))
        } finally {
            staging.deleteRecursively()
            packsImportDir().deleteRecursively(); app.treelune.core.background.BackgroundBackup.importDir(context.filesDir).deleteRecursively()
        }
    }

    /** The session recipes of the repository Settings › GitHub holds, none when it holds none. */
    private suspend fun performRecipes(): OperationResult = try {
        val repo = app.treelune.core.github.GitHubRepo.of(context)
        OperationResult.success(mapOf("set" to true, "names" to app.treelune.core.github.RecipeFiles.sessions(repo).map { it.first }))
    } catch (e: app.treelune.core.apis.ApiCall.Failure) {
        if (e.key == "github_error_unset") OperationResult.success(mapOf("set" to false, "names" to emptyList<String>()))
        else OperationResult.error(s.shared(e.key).format(*e.args))
    }

    /**
     * How the session recipes of [data] would arrive: `recipes`, by name, each with the `secrets`
     * it asks for, whether an AI provider already runs it (`answering`) and, beside the one of
     * the repository, its `state` (`new`, `same`, `different`); `unread`, why the repository
     * cannot be read, none of them then having a state nor being able to arrive. Nothing is asked
     * of GitHub for a file without any.
     */
    private suspend fun recipeArrivals(data: JSONObject): Map<String, Any> {
        val sessions = app.treelune.core.github.RecipeFiles.sessionsIn(data)
        if (sessions.isEmpty()) return mapOf("recipes" to emptyMap<String, Any>())
        val answering = database.aiDao().getAllProviderConfigs().filter { it.kind == app.treelune.core.ai.providers.GitHubRecipeProvider.KIND }
            .map { JSONObject(it.configJson).optString("model") }.toSet()
        val states = try {
            Result.success(app.treelune.core.github.RecipeFiles.held(app.treelune.core.github.GitHubRepo.of(context), data.optJSONArray(app.treelune.core.github.RecipeFiles.KEY), sessions.keys))
        } catch (e: app.treelune.core.apis.ApiCall.Failure) {
            Result.failure(IllegalStateException(s.shared(e.key).format(*e.args)))
        }
        return buildMap {
            put("recipes", sessions.mapValues { (name, spec) -> buildMap<String, Any> {
                put("secrets", app.treelune.core.github.RecipeSecret.of(spec).map { it.toMap() })
                put("answering", name in answering)
                states.getOrNull()?.get(name)?.let { put("state", it.name.lowercase()) }
            } })
            states.exceptionOrNull()?.let { put("unread", it.message ?: "") }
        }
    }

    /**
     * What the session recipes of [data], just arrived, still need: `secrets_missing`, those they
     * ask for and the repository lacks, with the page where they are set (`secrets_page`), or why
     * it cannot be read (`secrets_unread`): the import is done whatever it says.
     */
    private suspend fun secretsLeft(data: JSONObject): Map<String, Any> {
        val asked = app.treelune.core.github.RecipeFiles.sessionsIn(data).values.flatMap { app.treelune.core.github.RecipeSecret.of(it) }.distinctBy { it.name }
        if (asked.isEmpty()) return emptyMap()
        return try {
            val repo = app.treelune.core.github.GitHubRepo.of(context)
            val held = repo.secretNames()
            mapOf("secrets_missing" to asked.filter { it.name !in held }.map { it.toMap() }, "secrets_page" to repo.secretsPage)
        } catch (e: app.treelune.core.apis.ApiCall.Failure) {
            mapOf("secrets_unread" to s.shared(e.key).format(*e.args))
        }
    }

    /**
     * The automatic backup's copy: when one is due in a folder still writable, the backup built,
     * and written only if its data differ from the last copy's. The new copy is written first,
     * under the hour's name; the older ones roll after (AutoBackupRotation), so a copy that fails
     * midway leaves the folder as it was, its half-written file removed.
     */
    private suspend fun performAuto(token: CancellationToken): OperationResult {
        val state = app.treelune.core.backup.AutoBackup.state(context) as? app.treelune.core.backup.AutoBackup.State.Ready
            ?: return OperationResult.success(mapOf("written" to false))
        val now = System.currentTimeMillis()
        val existing = state.copies.mapValues { it.value.at }
        if (!app.treelune.core.backup.AutoBackup.due(context, now, state.copies)) return OperationResult.success(mapOf("written" to false))

        val built = build(token) ?: return OperationResult.cancelled()
        // The data hashed as they are written, never held whole as one text
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val hashed = object : java.io.OutputStream() {
            override fun write(b: Int) = digest.update(b.toByte())
            override fun write(b: ByteArray, off: Int, len: Int) = digest.update(b, off, len)
        }
        app.treelune.core.utils.JsonUtils.write(built.json.getJSONObject("data"), hashed.writer(Charsets.UTF_8))
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (hash == app.treelune.core.backup.AutoBackup.lastHash(context)) {
            app.treelune.core.backup.AutoBackup.unchanged(context, now)
            return OperationResult.success(mapOf("written" to false))
        }

        val resolver = context.contentResolver
        val zone = app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(state.folder, android.provider.DocumentsContract.getTreeDocumentId(state.folder))
        val name = app.treelune.core.backup.AutoBackupRotation.name(app.treelune.core.backup.AutoBackupRotation.Slot.HOUR, now, zone)
        val document = android.provider.DocumentsContract.createDocument(resolver, parent, "application/zip", name)
            ?: return OperationResult.error(s.shared("auto_backup_error_write").format(name))
        val written = try {
            writeZip(resolver.openOutputStream(document) ?: throw IllegalStateException(name), built, token)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.provider.DocumentsContract.deleteDocument(resolver, document)
            LogManager.service("Auto backup: $name not written: ${e.message}", "ERROR", e)
            return OperationResult.error(s.shared("auto_backup_error_write").format(name))
        }
        if (!written) {
            android.provider.DocumentsContract.deleteDocument(resolver, document)
            return OperationResult.cancelled()
        }

        // The older copies roll, each going down or out, from the bottom up
        val steps = app.treelune.core.backup.AutoBackupRotation.plan(now, existing)
        LogManager.service("Auto backup: copies found ${existing.keys.joinToString { it.key }.ifEmpty { "none" }}, ${state.extra.size} in excess, rolling $steps", "DEBUG")
        steps.forEach { step ->
            when (step) {
                is app.treelune.core.backup.AutoBackupRotation.Step.Delete ->
                    android.provider.DocumentsContract.deleteDocument(resolver, state.copies.getValue(step.slot).document)
                is app.treelune.core.backup.AutoBackupRotation.Step.MoveDown -> {
                    val copy = state.copies.getValue(step.from)
                    android.provider.DocumentsContract.renameDocument(resolver, copy.document, app.treelune.core.backup.AutoBackupRotation.name(step.to, copy.at, zone))
                }
            }
        }
        // The files of the rolling in excess, left by a rolling that did not run: one copy per slot is kept
        state.extra.forEach { android.provider.DocumentsContract.deleteDocument(resolver, it.document) }
        app.treelune.core.backup.AutoBackup.copied(context, hash)
        LogManager.service("Auto backup: $name written in ${System.currentTimeMillis() - now} ms, ${built.files.size} files")
        return OperationResult.success(mapOf("written" to true))
    }

    /** A backup ready to write: its JSON, the rows whose files go beside it, how many had none and which. */
    internal class Built(val json: JSONObject, val files: List<FileEntity>, val missingIds: Set<String>) {
        val missing: Int get() = missingIds.size
    }

    /** The packs [ids] as a backup holds them ([iconPackJson]). */
    internal fun iconPacksJson(ids: List<String>): JSONArray = JSONArray(ids.map { iconPackJson(it) })

    /**
     * The pack [id] as a backup holds it: its id, its files that are text (pack.json, SVGs) in
     * `files`, and the names of its pictures in `pictures`, each with its hash, the files themselves
     * entries of the zip. A pack without pictures says nothing of them.
     */
    private fun iconPackJson(id: String): JSONObject {
        val (pictures, texts) = app.treelune.core.icons.Icons.packs(context).files(id).entries.partition { app.treelune.core.icons.PictureFiles.isStored(it.key) }
        val json = JSONObject().put("id", id).put("files", JSONObject(texts.associate { it.key to it.value.toString(Charsets.UTF_8) }))
        if (pictures.isNotEmpty()) json.put(PICTURES, JSONObject(pictures.associate { it.key to sha256(it.value) }))
        return json
    }

    private fun sha256(bytes: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** The texts of the object [key] of [json] by name, none when it has no such object. */
    private fun texts(json: JSONObject, key: String): Map<String, String> =
        json.optJSONObject(key)?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } }.orEmpty()

    /** The pictures the packs of [data] name, each its pack's id and its file. */
    private fun packPictures(data: JSONObject): List<Pair<String, String>> = data.optJSONArray(ICON_PACKS)?.let { rows ->
        (0 until rows.length()).map { rows.getJSONObject(it) }.flatMap { pack -> texts(pack, PICTURES).keys.map { pack.getString("id") to it } }
    }.orEmpty()

    /** Where the pictures of a backup's packs wait while it is imported, a folder per pack: beside its other files, which take the files' folder's place. */
    private fun packsImportDir(): java.io.File = java.io.File(context.filesDir, "${app.treelune.core.icons.Icons.PACKS}.import")

    /**
     * The packs [packs] holds written in the app, their pictures from [packsImportDir], each
     * replacing the one of its id when [replace] holds for it, kept otherwise; the vocabulary read
     * again.
     */
    internal fun writeIconPacks(packs: JSONArray?, replace: (String) -> Boolean) {
        packs ?: return
        val store = app.treelune.core.icons.Icons.packs(context)
        val have = store.all().map { it.packs.single().id }.toSet()
        for (i in 0 until packs.length()) {
            val pack = packs.getJSONObject(i)
            val id = pack.getString("id")
            if (id in have && !replace(id)) continue
            val files = texts(pack, "files").mapValues { it.value.toByteArray(Charsets.UTF_8) } +
                texts(pack, PICTURES).keys.associateWith { java.io.File(java.io.File(packsImportDir(), id), it).readBytes() }
            store.import(files, null, replace = true) { s.shared(it) }
        }
        app.treelune.core.icons.Icons.changed()
    }

    /** Every table read into a backup's JSON, the files listed; null when [token] stops it. */
    internal suspend fun build(token: CancellationToken): Built? {
            // Query all tables in dependency order
            val appSettings = database.appSettingsCategoryDao().getAllSettings()
            val zones = database.zoneDao().getAllZones()
            val toolInstances = database.toolInstanceDao().getAllToolInstances()
            val toolData = database.toolDataDao().getAllEntries()

            val aiSessions = database.aiDao().getAllSessions()
            val aiMessages = mutableListOf<SessionMessageEntity>()
            aiSessions.forEach { session ->
                aiMessages.addAll(database.aiDao().getMessagesForSession(session.id))
            }

            val aiProviderConfigs = database.aiDao().getAllProviderConfigs()
            val routines = database.aiDao().getAllRoutines()
            val variables = database.variableDao().getAll()
            val identities = database.identityDao().getAll()
            val apis = database.apiDao().getAll()
            val tasks = database.taskDao().getAll()
            val events = database.eventDao().getAll()
            val readouts = database.readoutDao().getAll()
            // The files of messages, entries and tools: their rows in the JSON, their files beside it.
            // A row whose file is missing is an error the backup copies as it is, neither
            // hidden nor repaired: its row goes, named in missing_files, and the export says how many
            // A linked file's row goes alone: the file is the phone's, not the app's (docs/DATA.md, « Linked files »)
            val allFiles = database.fileDao().getAll()
            val files = allFiles.filter { !it.isLinked }
            val missingFiles = files.filter { !Files.file(context, it).exists() }
            missingFiles.forEach { LogManager.service("Backup export: the file of ${it.id} (${it.sessionId?.let { s -> "session $s" } ?: it.entryId?.let { e -> "entry $e" } ?: "tool ${it.toolInstanceId}"}) is missing", "WARN") }

            // Check cancellation before building JSON
            if (token.isCancelled) return null

            // Build JSON structure
            val backupJson = JSONObject().apply {
                put("metadata", JSONObject().apply {
                    put("app_version", app.treelune.BuildConfig.VERSION_NAME)
                    put("export_version", app.treelune.BuildConfig.VERSION_CODE)
                    put("db_schema_version", AppDatabase.VERSION)
                    put("export_timestamp", System.currentTimeMillis())
                })

                put("data", JSONObject().apply {
                    // App settings
                    put("app_settings_categories", JSONArray().apply {
                        appSettings.forEach { setting ->
                            put(JSONObject().apply {
                                put("category", setting.category)
                                put("settings", setting.settings)
                                put("updated_at", setting.updatedAt)
                            })
                        }
                    })

                    // Zones
                    put("zones", JSONArray().apply {
                        zones.forEach { zone ->
                            put(JSONObject().apply {
                                put("id", zone.id)
                                put("name", zone.name)
                                put("description", zone.description)
                                put("icon_name", zone.icon_name)
                                put("icon_color", zone.icon_color)
                                put("texture", zone.texture)
                                put("active", zone.active)
                                put("tile_size", zone.tile_size)
                                put("validate", zone.validate)
                                put("grid_x", zone.grid_x)
                                put("grid_y", zone.grid_y)
                                put("hidden", zone.hidden)
                                put("created_at", zone.created_at)
                                put("updated_at", zone.updated_at)
                                if (zone.tool_groups != null) {
                                    put("tool_groups", zone.tool_groups)
                                }
                                if (zone.group != null) {
                                    put("group", zone.group)
                                }
                                put("readout_columns", zone.readout_columns ?: JSONObject.NULL)
                                put("tile_parts", zone.tile_parts)
                            })
                        }
                    })

                    // Tool instances
                    put("tool_instances", JSONArray().apply {
                        toolInstances.forEach { instance ->
                            put(JSONObject().apply {
                                put("id", instance.id)
                                put("zone_id", instance.zone_id)
                                put("tooltype", instance.tooltype)
                                put("config_json", instance.config_json)
                                put("enabled", instance.enabled)
                                put("grid_x", instance.grid_x)
                                put("grid_y", instance.grid_y)
                                put("hidden", instance.hidden)
                                put("created_at", instance.created_at)
                                put("updated_at", instance.updated_at)
                            })
                        }
                    })

                    // Tool data
                    put("tool_data", JSONArray().apply {
                        toolData.forEach { data ->
                            put(JSONObject().apply {
                                put("id", data.id)
                                put("tool_instance_id", data.toolInstanceId)
                                put("tooltype", data.tooltype)
                                put("name", data.name)
                                put("timestamp", data.timestamp)
                                put("data", data.data)
                                if (data.extra != null) {
                                    put("extra", data.extra)
                                }
                                if (data.state != null) {
                                    put("state", data.state)
                                }
                                put("created_at", data.createdAt)
                                put("updated_at", data.updatedAt)
                            })
                        }
                    })

                    // AI sessions
                    put("ai_sessions", JSONArray().apply {
                        aiSessions.forEach { session ->
                            put(JSONObject().apply {
                                put("id", session.id)
                                put("name", session.name)
                                put("type", session.type)
                                put("validate_app", session.validateApp)
                                put("validate_zones", session.validateZones)
                                put("validate_data", session.validateData)
                                put("reasoning_thinking_off", session.reasoningThinkingOff ?: JSONObject.NULL)
                                put("reasoning_effort", session.reasoningEffort ?: JSONObject.NULL)
                                put("phase", session.phase)
                                put("total_roundtrips", session.totalRoundtrips)
                                put("last_event_time", session.lastEventTime)
                                put("last_user_interaction_time", session.lastUserInteractionTime)
                                put("routine_id", session.routineId)
                                put("scheduled_execution_time", session.scheduledExecutionTime)
                                put("provider_id", session.providerId ?: JSONObject.NULL)
                                put("fallback_provider_id", session.fallbackProviderId ?: JSONObject.NULL)
                                put("provider_session_id", session.providerSessionId)
                                put("created_at", session.createdAt)
                                put("last_activity", session.lastActivity)
                                put("is_active", session.isActive)
                                put("end_reason", session.endReason)
                                put("seen_at", session.seenAt ?: JSONObject.NULL)
                                put("summary", session.summary ?: JSONObject.NULL)
                                put("identity_id", session.identityId ?: JSONObject.NULL)
                                put("triggered_by", session.triggeredBy ?: JSONObject.NULL)
                                // Not its chain (chain_id): the trace of a moment, a restored run starting its own
                                if (session.appStateSnapshot != null) {
                                    put("app_state_snapshot", session.appStateSnapshot)
                                }
                            })
                        }
                    })

                    // AI messages
                    put("session_messages", JSONArray().apply {
                        aiMessages.forEach { message ->
                            put(JSONObject().apply {
                                put("id", message.id)
                                put("session_id", message.sessionId)
                                put("timestamp", message.timestamp)
                                put("sender", message.sender.name)
                                put("rich_content_json", message.richContentJson)
                                put("text_content", message.textContent)
                                put("ai_message_json", message.aiMessageJson)
                                put("ai_message_parsed_json", message.aiMessageParsedJson)
                                put("system_message_json", message.systemMessageJson)
                                put("execution_metadata_json", message.executionMetadataJson)
                                put("exclude_from_prompt", message.excludeFromPrompt)
                                put("input_tokens", message.inputTokens)
                                put("cache_write_tokens", message.cacheWriteTokens)
                                put("cache_read_tokens", message.cacheReadTokens)
                                put("output_tokens", message.outputTokens)
                                put("model_id", message.modelId)
                                put("input_price", message.inputPrice)
                                put("cache_write_price", message.cacheWritePrice)
                                put("cache_read_price", message.cacheReadPrice)
                                put("output_price", message.outputPrice)
                                put("usage_unknown", message.usageUnknown)
                            })
                        }
                    })

                    // AI provider configs
                    put("ai_provider_configs", JSONArray().apply {
                        aiProviderConfigs.forEach { config ->
                            put(JSONObject().apply {
                                put("id", config.id)
                                put("kind", config.kind)
                                put("name", config.name)
                                put("config_json", config.configJson)
                                put("is_default", config.isDefault)
                                put("is_fallback", config.isFallback)
                                put("created_at", config.createdAt)
                                put("updated_at", config.updatedAt)
                            })
                        }
                    })

                    // Routines
                    put("routines", JSONArray().apply {
                        routines.forEach { routine ->
                            put(JSONObject().apply {
                                put("id", routine.id)
                                put("name", routine.name)
                                put("zone_id", routine.zoneId)
                                put("seed_session_id", routine.seedSessionId)
                                put("schedule_json", routine.scheduleJson)
                                put("triggers_json", routine.triggersJson)
                                routine.emitEvent?.let { put("emit_event", it) }
                                routine.catchUp?.let { put("catch_up", it) }
                                routine.catchUpWindow?.let { put("catch_up_window", it) }
                                put("dismiss_older_instances", routine.dismissOlderInstances)
                                put("provider_id", routine.providerId ?: JSONObject.NULL)
                                put("fallback_provider_id", routine.fallbackProviderId ?: JSONObject.NULL)
                                put("is_enabled", routine.isEnabled)
                                put("created_at", routine.createdAt)
                                put("updated_at", routine.updatedAt)
                                put("last_execution_id", routine.lastExecutionId)
                                put("execution_history_json", routine.executionHistoryJson)
                                put("access_json", routine.accessJson)
                                put("notify_end", routine.notifyEnd)
                                put("identity_id", routine.identityId ?: JSONObject.NULL)
                                routine.description?.let { put("description", it) }
                                put("icon_name", routine.iconName)
                                routine.iconColor?.let { put("icon_color", it) }
                                routine.texture?.let { put("texture", it) }
                                put("tile_size", routine.tileSize)
                                put("tile_show", routine.tileShow)
                                put("grid_x", routine.gridX)
                                put("grid_y", routine.gridY)
                                put("hidden", routine.hidden)
                                put(app.treelune.core.ai.data.RoutineSettings.USAGE, routine.usage)
                                if (routine.group != null) {
                                    put("group", routine.group)
                                }
                            })
                        }
                    })

                    // Variables
                    put("variables", JSONArray().apply {
                        variables.forEach { variable ->
                            put(JSONObject().apply {
                                put("id", variable.id)
                                put("zone_id", variable.zoneId)
                                put("name", variable.name)
                                put("label", variable.label)
                                variable.description?.let { put("description", it) }
                                variable.group?.let { put("group", it) }
                                put("icon_name", variable.iconName)
                                variable.iconColor?.let { put("icon_color", it) }
                                variable.texture?.let { put("texture", it) }
                                put("tile_size", variable.tileSize)
                                put("tile_show", variable.tileShow)
                                put("grid_x", variable.gridX)
                                put("grid_y", variable.gridY)
                                put("hidden", variable.hidden)
                                put("item_width", variable.itemWidth ?: JSONObject.NULL)
                                put("definition_json", variable.definitionJson)
                                put("created_at", variable.createdAt)
                                put("updated_at", variable.updatedAt)
                            })
                        }
                    })

                    // Identities
                    put("identities", JSONArray().apply {
                        identities.forEach { identity ->
                            put(JSONObject().apply {
                                put("id", identity.id)
                                put("name", identity.name)
                                put("icon_name", identity.iconName)
                                put("icon_color", identity.iconColor ?: JSONObject.NULL)
                                put("language", identity.language)
                                put("languages_json", identity.languagesJson)
                                put("published_at", identity.publishedAt ?: JSONObject.NULL)
                                put("imported_at", identity.importedAt ?: JSONObject.NULL)
                                put("created_at", identity.createdAt)
                                put("updated_at", identity.updatedAt)
                            })
                        }
                    })

                    // APIs, their key sealed as a provider's: it opens on this phone alone
                    put("apis", JSONArray().apply {
                        apis.forEach { api ->
                            put(JSONObject().apply {
                                put("id", api.id)
                                put("name", api.name)
                                put("config_json", api.configJson)
                                put("created_at", api.createdAt)
                                put("updated_at", api.updatedAt)
                            })
                        }
                    })

                    // Tasks, without their runs: a run is the trace of one phone's day
                    put("tasks", JSONArray().apply {
                        tasks.forEach { task ->
                            put(JSONObject().apply {
                                put("id", task.id)
                                put("zone_id", task.zoneId)
                                put("name", task.name)
                                put("description", task.description ?: JSONObject.NULL)
                                put("icon_name", task.iconName)
                                put("icon_color", task.iconColor ?: JSONObject.NULL)
                                put("texture", task.texture ?: JSONObject.NULL)
                                put("tile_size", task.tileSize)
                                put("tile_show", task.tileShow)
                                put("group", task.group ?: JSONObject.NULL)
                                put("grid_x", task.gridX)
                                put("grid_y", task.gridY)
                                put("hidden", task.hidden)
                                put("is_enabled", task.isEnabled)
                                put("schedule_json", task.scheduleJson ?: JSONObject.NULL)
                                put("catch_up", task.catchUp ?: JSONObject.NULL)
                                put("catch_up_window", task.catchUpWindow ?: JSONObject.NULL)
                                put("dismiss_older_instances", task.dismissOlderInstances)
                                put("notify_end", task.notifyEnd)
                                put("steps_json", task.stepsJson)
                                put("triggers_json", task.triggersJson ?: JSONObject.NULL)
                                put("emit_event", task.emitEvent ?: JSONObject.NULL)
                                put("created_at", task.createdAt)
                                put("updated_at", task.updatedAt)
                            })
                        }
                    })

                    // The events of the zones: wiring, kept with what listens to it and emits it
                    put("events", JSONArray().apply {
                        events.forEach { event ->
                            put(JSONObject().apply {
                                put("id", event.id)
                                put("zone_id", event.zoneId)
                                put("name", event.name)
                                put("values_json", event.valuesJson)
                                put("description", event.description ?: JSONObject.NULL)
                                put("created_at", event.createdAt)
                                put("updated_at", event.updatedAt)
                            })
                        }
                    })

                    // The readouts of the zones
                    put("readouts", JSONArray().apply { readouts.forEach { put(readoutJson(it)) } })

                    // Every icon pack imported (iconPackJson): a backup takes them all
                    put(ICON_PACKS, iconPacksJson(app.treelune.core.icons.Icons.packs(context).all().map { it.packs.single().id }))

                    // The tiles' backgrounds, their states, and the whole library of scenes and lots (BackgroundBackup)
                    app.treelune.core.background.BackgroundBackup.rows(database).let { (rows, states) -> put(app.treelune.core.background.BackgroundBackup.ROWS, rows); put(app.treelune.core.background.BackgroundBackup.STATES, states) }
                    put(app.treelune.core.background.BackgroundBackup.LIBRARY, app.treelune.core.background.BackgroundBackup.library(app.treelune.core.background.Backgrounds.library(context), { s.shared(it) }))

                    // The files whose file was missing at the export: their rows go without one
                    put("missing_files", JSONArray(missingFiles.map { it.id }))

                    // Files of messages, entries and tools: their files are entries of the zip
                    put("files", JSONArray().apply {
                        allFiles.forEach { file ->
                            put(JSONObject().apply {
                                put("id", file.id)
                                file.sessionId?.let { put("session_id", it) }
                                file.entryId?.let { put("entry_id", it) }
                                file.toolInstanceId?.let { put("tool_instance_id", it) }
                                put("kind", file.kind)
                                put("format", file.format)
                                file.name?.let { put("name", it) }
                                put("size_bytes", file.sizeBytes)
                                file.width?.let { put("width", it) }
                                file.height?.let { put("height", it) }
                                file.durationMs?.let { put("duration_ms", it) }
                                file.lineCount?.let { put("line_count", it) }
                                put("created_at", file.createdAt)
                                file.uri?.let { put("uri", it) }
                                if (file.linked) put("linked", true)
                            })
                        }
                    })

                })
            }

            return Built(backupJson, files - missingFiles.toSet(), missingFiles.map { it.id }.toSet())
    }

    /** [built] written to [output] as a backup zip, closed after; false when [token] stopped it midway. */
    internal fun writeZip(output: java.io.OutputStream, built: Built, token: CancellationToken): Boolean {
        java.util.zip.ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry(BACKUP_JSON))
            // Written into the entry as it goes, never held whole as one text: a backup of tens of
            // megabytes beside the tree it comes from is more than the app's memory
            app.treelune.core.utils.JsonUtils.write(built.json, zip.writer(Charsets.UTF_8), indent = "  ")
            zip.closeEntry()
            for (file in built.files) {
                if (token.isCancelled) return false
                zip.putNextEntry(java.util.zip.ZipEntry("$FILES_DIR${file.fileFormat.fileName(file.id)}"))
                Files.file(context, file).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            val packs = app.treelune.core.icons.Icons.packs(context)
            for ((id, pictures) in packPictures(built.json.getJSONObject("data")).groupBy({ it.first }, { it.second })) {
                if (token.isCancelled) return false
                val files = packs.files(id)
                pictures.forEach { name ->
                    zip.putNextEntry(java.util.zip.ZipEntry("$PACKS_DIR$id/$name"))
                    zip.write(files.getValue(name))
                    zip.closeEntry()
                }
            }
            // The images of the backgrounds' library
            for ((entry, file) in app.treelune.core.background.BackgroundBackup.pictures(built.json.getJSONObject("data").optJSONArray(app.treelune.core.background.BackgroundBackup.LIBRARY), app.treelune.core.background.Backgrounds.library(context))) {
                if (token.isCancelled) return false
                file ?: continue
                zip.putNextEntry(java.util.zip.ZipEntry(entry))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return true
    }

    /**
     * Import data from the backup at [uri]: a zip, whose files are set aside in a folder of their
     * own until the tables are in, or the `.json` of an older backup, which has none.
     * Validates version and applies transformations if needed
     */
    private suspend fun performImport(uri: String, token: CancellationToken): OperationResult {
        val staging = Files.importDir(context)
        return try {
            LogManager.service("Starting backup import")

            val data = when (val opened = open(uri, staging)) {
                is Opened.Refused -> return OperationResult.error(opened.message)
                // A part restored whole would empty the app of all it does not hold
                is Opened.Read -> if (app.treelune.core.backup.BackupPart.isPartial(opened.document)) {
                    return OperationResult.error(s.shared("share_error_restore_part"))
                } else opened.document.getJSONObject("data")
            }

            // Check cancellation
            if (token.isCancelled) {
                return OperationResult.error("Operation cancelled")
            }

            // Before anything is wiped: a look the app does not have would keep it from starting
            val lookUnknown = app.treelune.core.backup.BackupLook.settle(data, context)
            if (lookUnknown.isNotEmpty()) LogManager.service("Backup's look not in this app, replaced: " + lookUnknown.joinToString(", ") { "${it.key} '${it.value}' by '${it.taken}'" }, "WARN")

            // An entry's or a tool's file, not a message's
            val ownedByEntries = data.optJSONArray("files")?.let { files ->
                (0 until files.length()).map { files.getJSONObject(it) }.filter { !it.has("session_id") }
                    .map { app.treelune.core.files.FileFormat.valueOf(it.getString("format")).fileName(it.getString("id")) }
            }.orEmpty()
            // An entry's or a tool's file goes into the entries' folder, a message's stays flat
            Files.sortImport(staging, ownedByEntries)

            // Wipe all tables in reverse dependency order, then insert data
            // This operation is wrapped in a Room transaction for atomicity
            database.transaction {
                // Delete in reverse dependency order
                wipeAllTables()

                // Check cancellation
                if (token.isCancelled) {
                    throw Exception("Operation cancelled")
                }

                // Insert data in dependency order (preserving original IDs)
                insertImportedData(data)

                // The files' folder emptied and given the backup's, in the same move as the
                // tables: left to the next sweep, hundreds of files would be orphans
                Files.replaceDir(context, staging)
            }

            // The packs restored are the backup's: those it does not hold go, those it holds come
            // back as they were; a backup from before the packs, which says nothing of them, leaves them
            data.optJSONArray(ICON_PACKS)?.let { restored ->
                val keptIds = (0 until restored.length()).map { restored.getJSONObject(it).getString("id") }.toSet()
                val store = app.treelune.core.icons.Icons.packs(context)
                store.all().map { it.packs.single().id }.filter { it !in keptIds }.forEach { store.delete(it) }
                writeIconPacks(restored) { true }
            }
            // The library restored is the backup's, as the packs; a backup from before the backgrounds leaves it
            app.treelune.core.background.BackgroundBackup.restore(data.optJSONArray(app.treelune.core.background.BackgroundBackup.LIBRARY), app.treelune.core.background.Backgrounds.library(context), context.filesDir, { s.shared(it) }, only = true) { _, _ -> true }
            app.treelune.core.background.Backgrounds.libraryChanged()

            // The links kept as they were: those this phone does not have, said (docs/DATA.md, « Linked files »)
            val unreachable = app.treelune.core.files.LinkedFiles.unreachable(context)
            LogManager.service("Backup import completed successfully, $unreachable linked files not found on this phone")
            OperationResult.success(mapOf("message" to s.shared("backup_import_success"), "links_unreachable" to unreachable,
                "look_unknown" to lookUnknown.map { it.text(context) }))

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.service("Backup import failed: ${e.message}", "ERROR", e)
            OperationResult.error("Import failed: ${e.message}")
        } finally {
            staging.deleteRecursively()
            packsImportDir().deleteRecursively(); app.treelune.core.background.BackgroundBackup.importDir(context.filesDir).deleteRecursively()
        }
    }

    /**
     * A part of the backup at [params]' `uri` brought into the app (PartImport): `selection`
     * (PartSelection's stored form) what is taken of it, `arrivals` the app's zone each of its
     * zones goes into, a zone left out going into a new one. Refused when the selection keeps a
     * blocking link (PartLinks). A whole backup or a part, the same way.
     */
    private suspend fun performImportPart(params: JSONObject, token: CancellationToken): OperationResult {
        val staging = Files.importDir(context)
        return try {
            val document = when (val opened = open(params.optString("uri"), staging)) {
                is Opened.Refused -> return OperationResult.error(opened.message)
                is Opened.Read -> opened.document
            }
            val selection = try {
                app.treelune.core.backup.PartSelection.read(params.getJSONObject("selection"))
                    .within(app.treelune.core.backup.PartTree.of(document))
            } catch (e: org.json.JSONException) {
                return OperationResult.error(s.shared("share_error_selection").format(e.message ?: ""))
            }
            val replacedBackgrounds = params.optJSONArray("replace_backgrounds")?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() }.orEmpty()
            val arrivals = params.optJSONObject("arrivals")?.let { given -> given.keys().asSequence().associateWith { given.getString(it) } }.orEmpty()
            val replaced = params.optJSONArray("replace_identities")?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() }.orEmpty()
            val replacedApis = params.optJSONArray("replace_apis")?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() }.orEmpty()
            val replacedPacks = params.optJSONArray("replace_packs")?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() }.orEmpty()
            fun recipes(key: String) = params.optJSONArray(key)?.let { names -> (0 until names.length()).map { names.getString(it) }.toSet() }.orEmpty()
            val part = try {
                app.treelune.core.backup.BackupPart.cut(document, selection, app.treelune.core.secrets.SecretSettings.names(app.treelune.core.apis.ApiSettings.nodes(context)), ::holderName)
            } catch (e: IllegalArgumentException) {
                return OperationResult.error(s.shared("share_error_selection").format(e.message ?: ""))
            }
            app.treelune.core.backup.PartLinks.of(document, selection).firstOrNull { it.blocking }?.let { link ->
                return OperationResult.error(app.treelune.core.backup.PartLinks.text(link, { app.treelune.core.backup.PartLinks.name(document, it) }, s::shared))
            }
            if (token.isCancelled) return OperationResult.cancelled()

            val linksBefore = AppDatabase.getDatabase(context).fileDao().getLinked().map { it.id }.toSet()
            // The scenes and lots ticked or used, before what is checked against them: one the app
            // lacks added, one it holds kept unless chosen to be replaced; all of it put back as it
            // was when the import is refused
            val library = app.treelune.core.background.Backgrounds.library(context)
            fun held() = library.scenes { s.shared(it) }.map { it.id }.toSet() to library.lots { s.shared(it) }.map { it.id }.toSet()
            val libraryBefore = held()
            val arriving = part.getJSONObject("data").optJSONArray(app.treelune.core.background.BackgroundBackup.LIBRARY)
            val heldBackgrounds = app.treelune.core.background.BackgroundBackup.held(arriving, library) { s.shared(it) }.keys
            val formerFiles = (heldBackgrounds intersect replacedBackgrounds).map { key -> key.substringAfter('/').let { if (key.startsWith("scene/")) library.sceneFiles(it) else library.lotFiles(it) } }
            app.treelune.core.background.BackgroundBackup.restore(arriving, library, context.filesDir, { s.shared(it) }, only = false) { kind, id -> "$kind/$id" in replacedBackgrounds }
            app.treelune.core.background.Backgrounds.libraryChanged()
            // The packs ticked, before what names their icons: one the app lacks added, one it holds
            // kept unless chosen to be replaced; put back as they were when the import is refused
            val store = app.treelune.core.icons.Icons.packs(context)
            val heldPacks = store.all().map { it.packs.single().id }.toSet()
            val arrivingPacks = part.getJSONObject("data").optJSONArray(ICON_PACKS) ?: JSONArray()
            val packIds = (0 until arrivingPacks.length()).map { arrivingPacks.getJSONObject(it).getString("id") }
            val formerPacks = packIds.filter { it in heldPacks && it in replacedPacks }.map { store.files(it) }
            writeIconPacks(arrivingPacks) { it in replacedPacks }
            // A slash is written escaped by Android's JSON, twice in a JSON kept as a string
            val packsNamed = Regex("\"icon(?:_name)?\\\\?\":\\\\?\"([a-z0-9-]+)\\\\*/[a-z0-9-]+").findAll(part.getJSONObject("data").toString()).map { it.groupValues[1] }.toSet()
            val report = try {
                app.treelune.core.icons.Icons.awaiting(packsNamed) { app.treelune.core.backup.PartImport(context).run(part, staging, arrivals, replaced, replacedApis,
                    recipes("replace_recipes"), recipes("recipe_providers")) }
            } catch (e: app.treelune.core.backup.PartImport.Refused) {
                LogManager.service("Part import refused: ${e.message}", "ERROR")
                held().let { (scenes, lots) -> (scenes - libraryBefore.first).forEach { library.deleteScene(it) }; (lots - libraryBefore.second).forEach { library.deleteLot(it) } }
                formerFiles.forEach { library.import(it, replace = true) { key -> s.shared(key) } }
                packIds.filter { it !in heldPacks }.forEach { store.delete(it) }
                formerPacks.forEach { store.import(it, null, replace = true) { key -> s.shared(key) } }
                app.treelune.core.icons.Icons.changed()
                app.treelune.core.background.Backgrounds.libraryChanged()
                return OperationResult.error(s.shared("share_import_refused").format(e.message ?: ""))
            }
            // The packs what arrived uses and the app still lacks, by their ids, named in the report:
            // their icons show as two letters until they come, their stored names already right
            val nowHeld = store.all().map { it.packs.single().id }.toSet()
            val packsMissing = packsNamed.filter { it !in nowHeld }

            // The links that arrived look for their files; the import is done whatever they find
            val arrivedLinks = AppDatabase.getDatabase(context).fileDao().getLinked().map { it.id }.filter { it !in linksBefore }
            val links = if (arrivedLinks.isEmpty()) null
                else app.treelune.core.files.LinkSearch.run(context, arrivedLinks.toSet()) { token.isCancelled }
            app.treelune.core.utils.DataChangeNotifier.notifyZonesChanged()
            LogManager.service("Part imported: ${report.zones} new zones, ${report.elements} elements, ${report.entries} entries, ${report.renamed.size} variables renamed, ${report.filesMissing} files missing, ${report.identitiesAdded} identities added, ${report.identitiesReplaced} replaced")
            OperationResult.success(mapOf(
                "zones" to report.zones,
                "elements" to report.elements,
                "entries" to report.entries,
                "renamed" to report.renamed,
                "files_missing" to report.filesMissing,
                "identities_added" to report.identitiesAdded,
                "identities_replaced" to report.identitiesReplaced,
                "apis_added" to report.apisAdded,
                "apis_replaced" to report.apisReplaced,
                "packs_added" to packIds.count { it !in heldPacks },
                "packs_replaced" to packIds.count { it in heldPacks && it in replacedPacks },
                "packs_missing" to packsMissing,
                "backgrounds_added" to (arriving?.length() ?: 0) - heldBackgrounds.size,
                "backgrounds_replaced" to formerFiles.size,
                "other_names" to report.otherNames,
                "recipes_added" to report.recipesAdded.size,
                "recipes_replaced" to report.recipesReplaced.size,
                "providers_made" to report.providersMade,
                "link_ids" to arrivedLinks
            ) + secretsLeft(part.getJSONObject("data")) + (links?.let { mapOf("links" to it.toMap()) } ?: emptyMap()))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.service("Part import failed: ${e.message}", "ERROR", e)
            OperationResult.error(s.shared("share_import_refused").format(e.message ?: ""))
        } finally {
            staging.deleteRecursively()
            packsImportDir().deleteRecursively(); app.treelune.core.background.BackgroundBackup.importDir(context.filesDir).deleteRecursively()
        }
    }

    /** A backup file opened: its document at the current version, or why it cannot be. */
    private sealed class Opened {
        class Read(val document: JSONObject) : Opened()
        class Refused(val message: String) : Opened()
    }

    /**
     * The backup at [uri] read, its files into [staging] emptied first: refused when it is no
     * backup, comes from a newer app, or names a file absent though the export did not say it was
     * missing (a zip cut short); otherwise brought to the current version (transformBackupData),
     * whose failure throws. A text a backup before v92 held in its JSON is written into its file
     * there (FilesAtV92).
     */
    private fun open(uri: String, staging: java.io.File): Opened {
        staging.deleteRecursively()
        packsImportDir().deleteRecursively(); app.treelune.core.background.BackgroundBackup.importDir(context.filesDir).deleteRecursively()
        val jsonData = readBackup(android.net.Uri.parse(uri), staging) ?: return Opened.Refused(s.shared("backup_invalid_file"))
        val backupJson = JSONObject(jsonData)
        val metadata = backupJson.optJSONObject("metadata") ?: return Opened.Refused(s.shared("backup_invalid_file"))

        // Get versions for validation and transformations
        val exportVersion = metadata.optInt("export_version", -1)
        val dbSchemaVersion = metadata.optInt("db_schema_version", -1)
        if (exportVersion == -1 || dbSchemaVersion == -1) return Opened.Refused(s.shared("backup_invalid_file"))

        // Check app version compatibility (export_version is the app version)
        if (exportVersion > app.treelune.BuildConfig.VERSION_CODE) return Opened.Refused(s.shared("backup_version_too_recent"))

        // Apply JSON transformations based on DB schema version
        // (db_schema_version determines data structure, not app version)
        val document = if (dbSchemaVersion < AppDatabase.VERSION) {
            LogManager.service("Applying JSON transformations from DB schema v$dbSchemaVersion to v${AppDatabase.VERSION}", "INFO")
            transformBackupData(backupJson, dbSchemaVersion, AppDatabase.VERSION)
        } else {
            LogManager.service("No JSON transformations needed (DB schema v$dbSchemaVersion)", "DEBUG")
            backupJson
        }

        // Every file the tables name is there, unless the export said it was missing then
        val data = document.getJSONObject("data")
        val missingAtExport = data.optJSONArray("missing_files")?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() } ?: emptySet()
        data.optJSONArray("files")?.let { files ->
            for (i in 0 until files.length()) {
                val file = files.getJSONObject(i)
                val id = file.getString("id")
                val target = java.io.File(staging, app.treelune.core.files.FileFormat.valueOf(file.getString("format")).fileName(id))
                if (file.has(app.treelune.core.versioning.FilesAtV92.CONTENT)) {
                    staging.mkdirs()
                    Files.write(target, (file.remove(app.treelune.core.versioning.FilesAtV92.CONTENT) as String).toByteArray(Charsets.UTF_8))
                }
                // A linked file has none in the zip: its row is its link
                if (id !in missingAtExport && !app.treelune.core.files.LinkedFiles.isLinkRow(file) && !target.exists()) {
                    return Opened.Refused(s.shared("backup_import_file_missing").format(id))
                }
            }
        }
        packPictures(data).firstOrNull { (id, name) -> !java.io.File(java.io.File(packsImportDir(), id), name).exists() }?.let { (id, name) ->
            return Opened.Refused(s.shared("backup_import_file_missing").format("$id/$name"))
        }
        app.treelune.core.background.BackgroundBackup.missing(data.optJSONArray(app.treelune.core.background.BackgroundBackup.LIBRARY), context.filesDir)?.let { return Opened.Refused(s.shared("backup_import_file_missing").format(it)) }
        return Opened.Read(document)
    }

    /**
     * The JSON of the backup at [uri], its files written into [staging]: a zip holds `backup.json`
     * and `files/<id>.<extension>` (`images/` before v92), and the pictures of its icon packs, set
     * aside in [packsImportDir]; anything else in it refuses it; a file that is not a zip is the
     * JSON itself. Null when the file cannot be read or holds no JSON.
     */
    private fun readBackup(uri: android.net.Uri, staging: java.io.File): String? {
        val input = context.contentResolver.openInputStream(uri)?.buffered() ?: return null
        return input.use { stream ->
            stream.mark(4)
            val head = ByteArray(4).also { stream.read(it) }
            stream.reset()
            // A zip begins with its local file header, "PK\u0003\u0004"
            if (!head.contentEquals(byteArrayOf(0x50, 0x4B, 0x03, 0x04))) return stream.bufferedReader(Charsets.UTF_8).readText()
            var json: String? = null
            staging.mkdirs()
            java.util.zip.ZipInputStream(stream).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    val name = entry.name
                    when {
                        name == BACKUP_JSON -> json = zip.readBytes().toString(Charsets.UTF_8)
                        // An image of the backgrounds' library, set aside
                        name.startsWith(app.treelune.core.background.BackgroundBackup.ZIP_DIR) -> app.treelune.core.background.BackgroundBackup.stage(name, context.filesDir, zip)
                        name.startsWith(PACKS_DIR) -> {
                            val pack = name.removePrefix(PACKS_DIR).substringBefore('/')
                            val file = name.removePrefix(PACKS_DIR).substringAfter('/', "")
                            if (pack.isEmpty() || app.treelune.core.icons.IconPacks.keyOf(pack) != pack || !app.treelune.core.icons.PictureFiles.isStored(file)) {
                                throw IllegalArgumentException("Unexpected entry in the backup: $name")
                            }
                            val target = java.io.File(java.io.File(packsImportDir(), pack).apply { mkdirs() }, file)
                            target.outputStream().use { zip.copyTo(it) }
                        }
                        else -> {
                            val dir = listOf(FILES_DIR, FORMER_IMAGES_DIR).firstOrNull { name.startsWith(it) }
                            val file = dir?.let { name.removePrefix(it) }
                            if (file == null || '/' in file || app.treelune.core.files.FileFormat.ofExtension(file.substringAfterLast('.')) == null) {
                                throw IllegalArgumentException("Unexpected entry in the backup: $name")
                            }
                            java.io.File(staging, file).outputStream().use { zip.copyTo(it) }
                        }
                    }
                }
            }
            json
        }
    }

    /**
     * Reset all data - wipe database and restore defaults
     */
    private suspend fun performReset(token: CancellationToken): OperationResult {
        return try {
            LogManager.service("Starting database reset")

            // Check cancellation
            if (token.isCancelled) {
                return OperationResult.error("Operation cancelled")
            }

            // Wipe all tables and restore defaults in a transaction
            database.transaction {
                wipeAllTables()

                // Check cancellation
                if (token.isCancelled) {
                    throw Exception("Operation cancelled")
                }

                insertDefaultAppConfig()

                // No session nor entry is left, so no file either
                Files.replaceDir(context, null)
            }

            LogManager.service("Database reset completed successfully")
            OperationResult.success(mapOf("message" to s.shared("backup_reset_success")))

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.service("Database reset failed: ${e.message}", "ERROR", e)
            OperationResult.error("Reset failed: ${e.message}")
        }
    }

    /**
     * Wipe all tables but the widgets'
     * Must be called within a Room transaction
     */
    private suspend fun wipeAllTables() {
        // The widgets of the phone's home screen kept as they are: the launcher still holds them,
        // and the things they name keep their ids across a restoration (WidgetEntity)
        val widgets = database.widgetDao().getAll()
        // Every table Room knows, the history of writes among them: restored data has no history
        // that could undo it (docs/DATA.md, « History of writes »)
        database.clearAllTables()
        database.widgetDao().upsertAll(widgets)
    }

    /**
     * Insert default app configuration
     * Called after reset to ensure app has valid defaults
     */
    private suspend fun insertDefaultAppConfig() {
        app.treelune.core.config.AppSettingsDefaults.CATEGORIES.forEach { category ->
            database.appSettingsCategoryDao().insertOrUpdateSettings(
                AppSettingsCategory(
                    category = category,
                    settings = app.treelune.core.config.AppSettingsDefaults.forCategory(category, context)
                )
            )
        }
    }

    /**
     * Insert imported data from JSON
     * Must be called within a Room transaction
     * Data is inserted in dependency order to respect foreign keys
     */
    private suspend fun insertImportedData(data: JSONObject) {
        // App settings
        data.optJSONArray("app_settings_categories")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.appSettingsCategoryDao().insertOrUpdateSettings(
                    AppSettingsCategory(
                        category = item.getString("category"),
                        settings = item.getString("settings"),
                        updatedAt = item.getLong("updated_at")
                    )
                )
            }
        }

        // Zones
        data.optJSONArray("zones")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.zoneDao().insertZone(
                    Zone(
                        id = item.getString("id"),
                        name = item.getString("name"),
                        description = item.optString("description", null),
                        icon_name = item.optString("icon_name", null),
                        // Absent from a backup made before version 63: a neutral icon
                        icon_color = item.optString("icon_color", null),
                        // Absent from a backup made before version 75: no texture
                        texture = item.optString("texture", null),
                        active = item.optBoolean("active", true),
                        tile_size = item.getString("tile_size"),
                        grid_x = item.getInt("grid_x"),
                        grid_y = item.getInt("grid_y"),
                        hidden = item.getBoolean("hidden"),
                        created_at = item.getLong("created_at"),
                        updated_at = item.getLong("updated_at"),
                        tool_groups = item.optString("tool_groups", null),
                        group = item.optString("group", null),
                        // Given to a backup made before version 69 by ValidationAtV69
                        validate = item.getBoolean("validate"),
                        // Absent from a backup made before version 111: the home screen's, as the migration does
                        readout_columns = item.nullableString("readout_columns"),
                        // Absent from a backup made before version 119: none, as the migration does
                        tile_parts = item.getString("tile_parts")
                    )
                )
            }
        }

        // Tool instances
        data.optJSONArray("tool_instances")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.toolInstanceDao().insertToolInstance(
                    ToolInstance(
                        id = item.getString("id"),
                        zone_id = item.getString("zone_id"),
                        tooltype = item.getString("tooltype"),
                        config_json = item.getString("config_json"),
                        enabled = item.optBoolean("enabled", true),
                        grid_x = item.getInt("grid_x"),
                        grid_y = item.getInt("grid_y"),
                        hidden = item.getBoolean("hidden"),
                        created_at = item.getLong("created_at"),
                        updated_at = item.getLong("updated_at")
                    )
                )
            }
        }

        // Tool data
        data.optJSONArray("tool_data")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.toolDataDao().insert(
                    ToolDataEntity(
                        id = item.getString("id"),
                        toolInstanceId = item.getString("tool_instance_id"),
                        tooltype = item.getString("tooltype"),
                        timestamp = item.optLong("timestamp", 0).let { if (it == 0L) null else it },
                        name = item.optString("name", null),
                        data = item.getString("data"),
                        extra = item.optString("extra", null),
                        state = item.optString("state", null),
                        createdAt = item.getLong("created_at"),
                        updatedAt = item.getLong("updated_at")
                    )
                )
            }
        }

        // AI provider configs
        data.optJSONArray("ai_provider_configs")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.aiDao().insertProviderConfig(
                    // A backup made before version 80 is brought to this form first (ProvidersAtV80)
                    AIProviderConfigEntity(
                        id = item.getString("id"),
                        kind = item.getString("kind"),
                        name = item.getString("name"),
                        configJson = item.getString("config_json"),
                        isDefault = item.getBoolean("is_default"),
                        // Absent from a backup made before version 129: no fallback
                        isFallback = item.optBoolean("is_fallback", false),
                        createdAt = item.getLong("created_at"),
                        updatedAt = item.getLong("updated_at")
                    )
                )
            }
        }

        // Tasks, after their zones: absent from a backup made before version 97
        data.optJSONArray("tasks")?.let { array ->
            for (i in 0 until array.length()) database.taskDao().insert(taskOf(array.getJSONObject(i)))
        }

        // Events: absent from a backup made before version 101
        data.optJSONArray("events")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.eventDao().insert(app.treelune.core.events.EventEntity(
                    id = item.getString("id"),
                    zoneId = item.getString("zone_id"),
                    name = item.getString("name"),
                    valuesJson = item.getString("values_json"),
                    createdAt = item.getLong("created_at"),
                    updatedAt = item.getLong("updated_at"),
                    // Absent from a backup made before version 103
                    description = if (item.has("description") && !item.isNull("description")) item.getString("description") else null
                ))
            }
        }

        // The tiles' backgrounds and their states: absent from a backup made before version 138
        data.optJSONArray(app.treelune.core.background.BackgroundBackup.ROWS)?.let { rows ->
            for (i in 0 until rows.length()) database.backgroundDao().upsert(app.treelune.core.background.BackgroundBackup.entity(rows.getJSONObject(i)))
        }
        app.treelune.core.background.BackgroundBackup.insertStates(database, data)

        // Readouts, after their zones: absent from a backup made before version 109
        data.optJSONArray("readouts")?.let { array ->
            for (i in 0 until array.length()) database.readoutDao().insert(readoutOf(array.getJSONObject(i)))
        }

        // APIs: absent from a backup made before version 96
        data.optJSONArray("apis")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.apiDao().insert(app.treelune.core.apis.ApiEntity(
                    id = item.getString("id"),
                    name = item.getString("name"),
                    configJson = item.getString("config_json"),
                    createdAt = item.getLong("created_at"),
                    updatedAt = item.getLong("updated_at")
                ))
            }
        }

        // AI sessions
        data.optJSONArray("ai_sessions")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.aiDao().insertSession(
                    AISessionEntity(
                        id = item.getString("id"),
                        name = item.getString("name"),
                        type = SessionType.valueOf(item.getString("type")),
                        // Given to a backup made before version 69 by ValidationAtV69
                        validateApp = item.getBoolean("validate_app"),
                        validateZones = item.getBoolean("validate_zones"),
                        validateData = item.getBoolean("validate_data"),
                        // A backup made before version 74 has none: its sessions follow their provider
                        reasoningThinkingOff = if (item.isNull("reasoning_thinking_off")) null else item.getBoolean("reasoning_thinking_off"),
                        reasoningEffort = if (item.isNull("reasoning_effort")) null else item.getString("reasoning_effort"),
                        phase = item.getString("phase"),
                        totalRoundtrips = item.getInt("total_roundtrips"),
                        lastEventTime = item.getLong("last_event_time"),
                        lastUserInteractionTime = item.getLong("last_user_interaction_time"),
                        routineId = item.optString("routine_id", null),
                        scheduledExecutionTime = item.optLong("scheduled_execution_time", 0).let { if (it == 0L) null else it },
                        providerId = if (item.isNull("provider_id")) null else item.getString("provider_id"),
                        fallbackProviderId = item.nullableString("fallback_provider_id"),
                        providerSessionId = item.getString("provider_session_id"),
                        createdAt = item.getLong("created_at"),
                        lastActivity = item.getLong("last_activity"),
                        isActive = item.getBoolean("is_active"),
                        endReason = item.optString("end_reason", null),
                        // A backup made before version 76 has neither: its sessions seen at their
                        // last activity, as the migration does; present and null, a run that waits
                        seenAt = if (!item.has("seen_at")) item.getLong("last_activity") else if (item.isNull("seen_at")) null else item.getLong("seen_at"),
                        summary = if (item.isNull("summary")) null else item.getString("summary"),
                        // Absent from a backup made before version 77: the app's own AI, as the migration does
                        identityId = item.nullableString("identity_id"),
                        // Absent from a backup made before version 90: a run taken as planned, as the migration does
                        triggeredBy = if (item.has("triggered_by")) item.nullableString("triggered_by")
                            else if (item.getString("type") == SessionType.ROUTINE_RUN.name) app.treelune.core.ai.data.ExecutionTrigger.SCHEDULED.name else null,
                        appStateSnapshot = item.optString("app_state_snapshot", null)
                    )
                )
            }
        }

        // AI messages
        data.optJSONArray("session_messages")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.aiDao().insertMessage(
                    SessionMessageEntity(
                        id = item.getString("id"),
                        sessionId = item.getString("session_id"),
                        timestamp = item.getLong("timestamp"),
                        sender = MessageSender.valueOf(item.getString("sender")),
                        richContentJson = item.optString("rich_content_json", null),
                        textContent = item.optString("text_content", null),
                        aiMessageJson = item.optString("ai_message_json", null),
                        aiMessageParsedJson = item.optString("ai_message_parsed_json", null),
                        systemMessageJson = item.optString("system_message_json", null),
                        executionMetadataJson = item.optString("execution_metadata_json", null),
                        excludeFromPrompt = item.optBoolean("exclude_from_prompt", false),
                        inputTokens = item.optInt("input_tokens", 0),
                        cacheWriteTokens = item.optInt("cache_write_tokens", 0),
                        cacheReadTokens = item.optInt("cache_read_tokens", 0),
                        outputTokens = item.optInt("output_tokens", 0),
                        // Absent from backups before v35: the prices of those calls are unknown
                        modelId = item.optString("model_id", null),
                        inputPrice = item.optPrice("input_price"),
                        cacheWritePrice = item.optPrice("cache_write_price"),
                        cacheReadPrice = item.optPrice("cache_read_price"),
                        outputPrice = item.optPrice("output_price"),
                        usageUnknown = item.optBoolean("usage_unknown", false)
                    )
                )
            }
        }

        // Routines
        data.optJSONArray("routines")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.aiDao().insertRoutine(routineOf(item))
            }
        }

        // Identities; absent before v77
        data.optJSONArray("identities")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.identityDao().upsert(app.treelune.core.identities.IdentityEntity.of(app.treelune.core.backup.BackupPart.identity(item)))
            }
        }

        // Variables, after the zones they live in
        data.optJSONArray("variables")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.variableDao().insert(
                    VariableEntity(
                        id = item.getString("id"),
                        zoneId = item.getString("zone_id"),
                        name = item.getString("name"),
                        label = item.getString("label"),
                        description = item.optString("description").takeIf { it.isNotEmpty() },
                        group = item.optString("group").takeIf { it.isNotEmpty() },
                        iconName = item.getString("icon_name"),
                        iconColor = item.optString("icon_color").takeIf { it.isNotEmpty() },
                        texture = item.optString("texture").takeIf { it.isNotEmpty() },
                        tileSize = item.getString("tile_size"),
            tileShow = item.getString("tile_show"),
                        gridX = item.getInt("grid_x"),
                        gridY = item.getInt("grid_y"),
                        hidden = item.getBoolean("hidden"),
                        // Absent from a backup made before v125: the default layout
                        itemWidth = item.optString("item_width").takeIf { !item.isNull("item_width") && it.isNotEmpty() },
                        definitionJson = item.getString("definition_json"),
                        createdAt = item.getLong("created_at"),
                        updatedAt = item.getLong("updated_at")
                    )
                )
            }
        }

        // Files of messages, entries and tools, after the sessions, entries and tools they belong
        // to; absent before v59. Their files are already set aside (performImport)
        data.optJSONArray("files")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                database.fileDao().insert(
                    FileEntity(
                        id = item.getString("id"),
                        sessionId = item.optString("session_id").takeIf { it.isNotEmpty() },
                        entryId = item.optString("entry_id").takeIf { it.isNotEmpty() },
                        toolInstanceId = item.optString("tool_instance_id").takeIf { it.isNotEmpty() },
                        kind = item.getString("kind"),
                        format = item.getString("format"),
                        name = item.optString("name").takeIf { it.isNotEmpty() },
                        sizeBytes = item.getLong("size_bytes"),
                        width = if (item.has("width") && !item.isNull("width")) item.getInt("width") else null,
                        height = if (item.has("height") && !item.isNull("height")) item.getInt("height") else null,
                        durationMs = if (item.has("duration_ms") && !item.isNull("duration_ms")) item.getLong("duration_ms") else null,
                        lineCount = if (item.has("line_count") && !item.isNull("line_count")) item.getInt("line_count") else null,
                        createdAt = item.getLong("created_at"),
                        uri = item.optString("uri").takeIf { it.isNotEmpty() },
                        // Absent from a backup made before it: a link is what has an address
                        linked = app.treelune.core.files.LinkedFiles.isLinkRow(item)
                    )
                )
            }
        }

    }

    /**
     * Transform backup data from old version to current version
     * Applies sequential JSON transformations to all config and data fields
     *
     * This function calls JsonTransformers for:
     * - Tool instance config_json (per tooltype)
     * - Tool data entries (per tooltype)
     * - App settings (per category)
     */
    private fun transformBackupData(
        jsonData: JSONObject,
        fromVersion: Int,
        toVersion: Int
    ): JSONObject {
        try {
            // Up to schema 27 the keys could still be written in camelCase: before 26 across the
            // board, and at 27 inside any document a model wrapped in a markdown fence. tool_type
            // also named what is now tooltype. Everything below reads the current names, so the
            // whole document is normalized first, with the same map the database migration uses.
            val document = if (fromVersion < 28) {
                JSONObject(KeyCaseRenames.rename(jsonData.toString()))
            } else {
                jsonData
            }
            val data = document.getJSONObject("data")
            // The JSON a column holds is a string in the document, which renaming it whole does
            // not reach: the columns the database migration renames, renamed one by one
            if (fromVersion < 28) KeyCaseRenames.backup(data) { table, column, reason ->
                LogManager.service("Backup import: a value of $table.$column left as is, its keys not renamed ($reason)", "WARN")
            }

            // The column transformations run up to v35. From there an entry changes as a whole
            // (columns renamed, state moved out of data, tracking reshaped against its tool's
            // config), which FieldsAtV36 does on the document.
            val columnsTo = minOf(toVersion, 35)

            // Transform tool instance configurations
            data.optJSONArray("tool_instances")?.let { array ->
                for (i in 0 until array.length()) {
                    val instance = array.getJSONObject(i)
                    val tooltype = instance.getString("tooltype")
                    val configJson = instance.getString("config_json")

                    // Apply JSON transformations to config
                    val transformedConfig = JsonTransformers.transformToolConfig(
                        configJson,
                        tooltype,
                        fromVersion,
                        columnsTo
                    )
                    instance.put("config_json", transformedConfig)
                }
            }

            // Transform tool data entries
            data.optJSONArray("tool_data")?.let { array ->
                for (i in 0 until array.length()) {
                    val entry = array.getJSONObject(i)
                    val tooltype = entry.getString("tooltype")
                    val dataJson = entry.getString("data")

                    // Apply JSON transformations to data
                    var transformedData = JsonTransformers.transformToolData(
                        dataJson,
                        tooltype,
                        fromVersion,
                        columnsTo
                    )

                    // Also fix SchedulePattern types if present (for Messages tool)
                    transformedData = JsonTransformers.fixSchedulePatternTypes(transformedData)

                    entry.put("data", transformedData)
                }
            }

            if (fromVersion < 36 && toVersion >= 36) {
                FieldsAtV36.backup(data)
            }
            if (fromVersion < 37 && toVersion >= 37) {
                ChoiceOptionsAtV37.backup(data)
            }
            if (fromVersion < 38 && toVersion >= 38) {
                NumericDecimalsAtV38.backup(data)
            }
            if (fromVersion < 39 && toVersion >= 39) {
                ToolConfigsAtV39.backup(data)
            }
            if (fromVersion < 41 && toVersion >= 41) {
                CatchUpAtV41.backup(data)
            }
            if (fromVersion < 43 && toVersion >= 43) {
                TrackingUnitAtV43.backup(data)
            }
            if (fromVersion < 44 && toVersion >= 44) {
                PointerAtV44.backup(data)
            }
            if (fromVersion < 45 && toVersion >= 45) {
                EnrichmentTextAtV45.backup(data)
            }
            if (fromVersion < 46 && toVersion >= 46) {
                PointerAtV46.backup(data, context)
            }
            if (fromVersion < 49 && toVersion >= 49) {
                VariableValidationAtV49.backup(data)
            }
            if (fromVersion < 51 && toVersion >= 51) {
                ScheduleDatesAtV51.backup(data)
            }
            if (fromVersion < 52 && toVersion >= 52) {
                ConditionsAtV52.backup(data)
            }
            if (fromVersion < 53 && toVersion >= 53) {
                GridAtV53.backup(data)
            }
            if (fromVersion < 54 && toVersion >= 54) {
                ZoneGridAtV54.backup(data)
            }
            if (fromVersion < 55 && toVersion >= 55) {
                UiAppearanceAtV55.backup(data)
            }
            if (fromVersion < 56 && toVersion >= 56) {
                UiSizeStepAtV56.backup(data)
            }
            if (fromVersion < 57 && toVersion >= 57) {
                UiThemeModeAtV57.backup(data)
            }
            if (fromVersion < 58 && toVersion >= 58) {
                UiHueShiftAtV58.backup(data)
            }
            if (fromVersion < 61 && toVersion >= 61) {
                TextLengthAtV61.backup(data)
            }
            if (fromVersion < 62 && toVersion >= 62) {
                GroupsAtV62.backup(data)
            }
            if (fromVersion < 65 && toVersion >= 65) {
                app.treelune.core.versioning.QuestionnaireStateAtV65.backup(data)
            }
            if (fromVersion < 69 && toVersion >= 69) {
                app.treelune.core.versioning.ValidationAtV69.backup(data)
            }
            if (fromVersion < 73 && toVersion >= 73) {
                app.treelune.core.versioning.CounterAtV73.backup(data)
            }
            if (fromVersion < 78 && toVersion >= 78) {
                app.treelune.core.versioning.IdentitiesAtV78.backup(data)
            }
            if (fromVersion < 79 && toVersion >= 79) {
                app.treelune.core.versioning.GoalTimingAtV79.backup(data)
            }
            if (fromVersion < 82 && toVersion >= 82) {
                app.treelune.core.versioning.ImagesAtV82.backup(data)
            }
            if (fromVersion < 85 && toVersion >= 85) {
                app.treelune.core.versioning.AllDayAtV85.backup(data)
            }
            if (fromVersion < 86 && toVersion >= 86) {
                app.treelune.core.versioning.DurationUnitsAtV86.backup(data)
            }
            if (fromVersion < 88 && toVersion >= 88) {
                app.treelune.core.versioning.VariablesAtV88.backup(data)
            }
            if (fromVersion < 89 && toVersion >= 89) {
                app.treelune.core.versioning.RoutinesAtV89.backup(data)
            }
            if (fromVersion < 91 && toVersion >= 91) {
                app.treelune.core.versioning.NumericStepAtV91.backup(data)
            }
            if (fromVersion < 92 && toVersion >= 92) {
                app.treelune.core.versioning.FilesAtV92.backup(data)
            }
            if (fromVersion < 93 && toVersion >= 93) {
                app.treelune.core.versioning.FileFieldAtV93.backup(data)
            }
            if (fromVersion < 94 && toVersion >= 94) {
                app.treelune.core.versioning.StepFilesAtV94.backup(data)
            }
            if (fromVersion < 95 && toVersion >= 95) {
                app.treelune.core.versioning.StepEndsAtV95.backup(data)
            }
            if (fromVersion < 105 && toVersion >= 105) {
                app.treelune.core.versioning.GoalLaunchAtV105.backup(data)
            }
            if (fromVersion < 106 && toVersion >= 106) {
                app.treelune.core.versioning.MonthlyDaysAtV106.backup(data)
            }
            if (fromVersion < 107 && toVersion >= 107) {
                app.treelune.core.versioning.RoutinesAtV107.backup(data)
            }
            if (fromVersion < 108 && toVersion >= 108) {
                app.treelune.core.versioning.RunRoutineBlocksAtV108.backup(data)
            }
            if (fromVersion < 110 && toVersion >= 110) {
                app.treelune.core.versioning.ReadoutCoreAtV110.backup(data)
            }
            if (fromVersion < 112 && toVersion >= 112) {
                app.treelune.core.versioning.QuestionnaireAiMessageAtV112.backup(data)
            }
            if (fromVersion < 114 && toVersion >= 114) {
                app.treelune.core.versioning.ApiKindAtV114.backup(data)
            }
            if (fromVersion < 116 && toVersion >= 116) {
                app.treelune.core.versioning.SelectionSortAtV116.backup(data)
            }
            if (fromVersion < 117 && toVersion >= 117) {
                app.treelune.core.versioning.TileSizesAtV117.backup(data)
            }
            if (fromVersion < 118 && toVersion >= 118) {
                app.treelune.core.versioning.RoutineUsagesAtV118.backup(data)
            }
            if (fromVersion < 120 && toVersion >= 120) {
                app.treelune.core.versioning.ReadoutTilePiecesAtV120.backup(data)
                // Every zone's tile drew its pieces in text
                data.optJSONArray("zones")?.let { zones -> for (i in 0 until zones.length()) zones.getJSONObject(i).put(app.treelune.core.versioning.TilePartsAtV134.PIECES_ICONS, false) }
            }
            if (fromVersion < 121 && toVersion >= 121) {
                app.treelune.core.versioning.SeriesViewAtV121.backup(data)
            }
            if (fromVersion < 122 && toVersion >= 122) {
                app.treelune.core.versioning.SchemaFoldAtV122.backup(data)
            }
            if (fromVersion < 123 && toVersion >= 123) {
                // No tile was hidden
                listOf("zones", "tool_instances", "routines", "variables", "tasks", "readouts").forEach { key ->
                    data.optJSONArray(key)?.let { rows -> for (i in 0 until rows.length()) rows.getJSONObject(i).put("hidden", false) }
                }
            }
            if (fromVersion < 124 && toVersion >= 124) {
                app.treelune.core.versioning.VariableValuesAtV124.backup(data)
            }
            if (fromVersion < 127 && toVersion >= 127) {
                app.treelune.core.versioning.TilePieceFormsAtV127.backup(data)
            }
            if (fromVersion < 130 && toVersion >= 130) {
                app.treelune.core.versioning.PathRunsAtV130.backup(data)
            }
            if (fromVersion < 131 && toVersion >= 131) {
                app.treelune.core.versioning.PathDefaultStateAtV131.backup(data)
            }
            if (fromVersion < 132 && toVersion >= 132) {
                app.treelune.core.versioning.GoalRemovedAtV132.backup(data)
            }
            if (fromVersion < 133 && toVersion >= 133) {
                app.treelune.core.versioning.SchemaFoldAtV133.backup(data)
            }
            if (fromVersion < 134 && toVersion >= 134) {
                app.treelune.core.versioning.TilePartsAtV134.backup(data)
            }
            if (fromVersion < 135 && toVersion >= 135) {
                app.treelune.core.versioning.DayAtAtV135.backup(data)
            }
            if (fromVersion < 136 && toVersion >= 136) {
                app.treelune.core.versioning.TileShowAtV136.backup(data)
            }
            if (fromVersion < 137 && toVersion >= 137) {
                app.treelune.core.versioning.ZoneTitleAtV137.backup(data)
                app.treelune.core.versioning.ReadoutBodyAtV137.backup(data)
            }
            if (fromVersion < 139 && toVersion >= 139) {
                app.treelune.core.versioning.StudyAtV139.backup(data)
            }
            if (fromVersion < 140 && toVersion >= 140) {
                app.treelune.core.versioning.TileShowAtV140.backup(data)
            }
            if (fromVersion < 142 && toVersion >= 142) {
                app.treelune.core.versioning.StudyListsAtV142.backup(data)
            }
            if (fromVersion < 143 && toVersion >= 143) {
                app.treelune.core.versioning.StudyShortcutsAtV143.backup(data)
            }
            if (fromVersion < 144 && toVersion >= 144) {
                app.treelune.core.versioning.StudyRhythmAtV144.backup(data)
            }
            if (fromVersion < 145 && toVersion >= 145) {
                app.treelune.core.versioning.WholeDaysAtV145.backup(data)
            }

            // Transform app settings
            data.optJSONArray("app_settings_categories")?.let { array ->
                for (i in 0 until array.length()) {
                    val category = array.getJSONObject(i)
                    val settingsJson = category.getString("settings")

                    // Apply JSON transformations to app config
                    val transformedSettings = JsonTransformers.transformAppConfig(
                        settingsJson,
                        category.getString("category"),
                        fromVersion,
                        toVersion,
                        context  // Pass context for system detection in migrations
                    )
                    category.put("settings", transformedSettings)
                }
            }

            // After the category transformations above, which read the older forms
            if (fromVersion < 42 && toVersion >= 42) {
                FormatNullsAtV42.backup(data)
            }
            if (fromVersion < 72 && toVersion >= 72) {
                app.treelune.core.versioning.SecretsAtV72.backup(data, app.treelune.core.secrets.SecretBox.of())
            }
            // After SecretsAtV72, which reads the providers in their former form
            if (fromVersion < 80 && toVersion >= 80) {
                app.treelune.core.versioning.ProvidersAtV80.backup(data)
            }

            // Transform routine schedules (fix SchedulePattern types for v10 → v11)
            data.optJSONArray("routines")?.let { array ->
                for (i in 0 until array.length()) {
                    val routine = array.getJSONObject(i)
                    val scheduleJson = routine.optString("schedule_json", null)
                    if (scheduleJson != null) {
                        // Apply SchedulePattern type fix transformation
                        val transformedSchedule = JsonTransformers.fixSchedulePatternTypes(scheduleJson)
                        routine.put("schedule_json", transformedSchedule)
                    }
                }
            }

            // Update metadata to reflect transformed version
            document.getJSONObject("metadata").apply {
                put("export_version", toVersion)
                put("db_schema_version", AppDatabase.VERSION)
            }

            return document

        } catch (e: Exception) {
            // The import wipes every table before inserting, so handing back the untransformed
            // document would destroy what is there and replace it with data in a format the
            // current schema does not read. Failing here happens before the wipe, and leaves the
            // database exactly as it was.
            LogManager.service("Backup transformation failed: ${e.message}", "ERROR", e)
            throw IllegalStateException("Backup transformation failed: ${e.message}", e)
        }
    }

    /**
     * Verbalize backup operation
     * Backup operations are typically not exposed to AI
     */
    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "export" -> s.shared("action_verbalize_backup_export")
            "tree" -> s.shared("action_verbalize_backup_tree")
            "recipes" -> s.shared("action_verbalize_backup_recipes")
            "import" -> s.shared("action_verbalize_backup_import")
            "import_part" -> s.shared("action_verbalize_backup_import_part")
            "reset" -> s.shared("action_verbalize_backup_reset")
            "auto" -> s.shared("action_verbalize_backup_auto")
            else -> s.shared("action_verbalize_unknown")
        }
    }
}

/** The text under [key], or null when absent or null. */
private fun JSONObject.nullableString(key: String): String? =
    if (has(key) && !isNull(key)) getString(key) else null

/** A price stored in a backup, or null when absent: an unknown price, never 0. */
private fun JSONObject.optPrice(key: String): Double? =
    if (has(key) && !isNull(key)) getDouble(key) else null

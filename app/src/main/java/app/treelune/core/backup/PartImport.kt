package app.treelune.core.backup

import android.content.Context
import app.treelune.core.ai.data.RoutineMessage
import app.treelune.core.ai.data.RoutineSettings
import app.treelune.core.ai.data.RichMessage
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.GivenId
import app.treelune.core.coordinator.Source
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.fields.ConfigFieldValues
import app.treelune.core.files.FileFormat
import app.treelune.core.files.Files
import app.treelune.core.grid.Grid
import app.treelune.core.grid.ZonePositions
import app.treelune.core.grid.HomeGroups
import app.treelune.core.grid.ToolPositions
import app.treelune.core.scheduling.SchedulersHeld
import app.treelune.core.services.BackupService
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.LogManager
import app.treelune.core.variables.Formula
import java.io.File
import java.util.UUID
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * A part of a backup brought into the app (docs/DATA.md, « A part of the app »): everything is
 * added, nothing replaced, through the ordinary services as the app itself, so that what arrives
 * is checked as anything written.
 *
 * Every element gets a new id before anything is written, each id replaced in the whole part at
 * once (IdWords): what arrives names itself under its new ids from the start, whatever the order
 * of creation, and the services take them as given (GivenId.Made). A zone goes into a new zone, or
 * into one of the app's, whose id then takes its place. A variable whose name is taken arrives
 * under `_2`, `_3`…; a routine arrives switched off, without provider. An image the file says was
 * already missing at its export is taken out of its entry.
 *
 * An identity keeps its id, shared with whoever wrote it: one the app lacks is added, one it holds
 * is kept, or replaced whole when asked, as an identity file of it imports (IdentityFile), its
 * texts then marked imported. A new zone and a routine speak as the identity the part gives them;
 * a zone going into one of the app's leaves the app's zone as it speaks.
 *
 * An API keeps its id too, and arrives without its key: one the app holds is kept, or replaced when
 * asked, its key kept, before the Tasks that call it and put back as it was if the part is refused; one whose name another holds arrives under « Name (2) ». A Task arrives
 * switched off. An event is made before what may name it, without the values that are a tool's,
 * given back once the tools are made; its name taken in its zone, under « Name (2) ».
 *
 * A session recipe ticked goes into the user's GitHub repository, once everything else but the
 * identities replaced is written, and after the AI provider made for it when asked: GitHub
 * refusing then takes all the rest out again.
 *
 * The part arrives whole or not at all: a step refused removes what was written before it, and the
 * refusal names the step. The schedulers are held off meanwhile (SchedulersHeld).
 */
class PartImport(private val context: Context) {

    /** A step refused by its service, or a part that cannot arrive; the message says which. */
    class Refused(message: String) : Exception(message)

    /**
     * What arrived.
     *
     * @property renamed Each variable's name in the file, and the one it arrived under when taken
     * @property filesMissing The files taken out of their entries and tools, missing already at the export
     * @property identitiesAdded The identities the app did not hold
     * @property identitiesReplaced The identities it held, replaced
     * @property apisAdded The APIs the app did not hold
     * @property apisReplaced The APIs it held, replaced
     * @property recipesAdded The session recipes the repository did not hold
     * @property recipesReplaced The session recipes it held, replaced
     * @property providersMade The names of the AI providers made for them
     * @property otherNames Each API's and event's name in the file, and the one it arrived under when taken
     */
    data class Report(val zones: Int, val elements: Int, val entries: Int, val renamed: Map<String, String>, val filesMissing: Int,
        val identitiesAdded: Int, val identitiesReplaced: Int, val apisAdded: Int = 0, val apisReplaced: Int = 0,
        val otherNames: Map<String, String> = emptyMap(),
        val recipesAdded: List<String> = emptyList(), val recipesReplaced: List<String> = emptyList(), val providersMade: List<String> = emptyList())

    private val coordinator = Coordinator(context)
    private val database = AppDatabase.getDatabase(context)

    /**
     * [part], a backup at the current version cut to what is brought and holding no blocking link
     * (PartLinks), written into the app; its images' files are in [staging], named after their ids.
     *
     * @param arrivals For a zone of the part, the id of the app's zone it goes into; a zone left
     *   out goes into a new zone
     * @param replaced The identities of the part the app holds that replace its own; the others it
     *   holds are kept
     * @param replacedApis The APIs of the part the app holds that replace its own, as [replaced]
     * @param replacedRecipes The session recipes of the part the repository holds that replace its
     *   own, as [replaced]
     * @param providers The session recipes of the part an AI provider is made for, unless one
     *   already runs it
     * @throws Refused when a zone of arrival is gone, an identity of the part does not make a file,
     *   or a service refuses a step
     */
    suspend fun run(part: JSONObject, staging: File, arrivals: Map<String, String>, replaced: Set<String>, replacedApis: Set<String> = emptySet(),
        replacedRecipes: Set<String> = emptySet(), providers: Set<String> = emptySet()): Report {
        val data = JSONObject(part.getJSONObject("data").toString())
        arrivals.values.firstOrNull { database.zoneDao().getZoneById(it) == null }?.let { throw Refused("No zone $it to arrive in") }

        // The images already missing at the export, taken out of the entries and the tools that held them
        val missing = data.optJSONArray("missing_files")?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() }.orEmpty()
        val filesMissing = rows(data, "tool_data").sumOf { withoutImages(it, missing) } +
            rows(data, "tool_instances").sumOf { withoutConfigImages(it, missing) }

        // A new id for each thing brought, the zone of arrival's for a zone going into one
        val ids = HashMap<String, String>()
        rows(data, "zones").forEach { zone -> ids[zone.getString("id")] = arrivals[zone.getString("id")] ?: newId() }
        listOf("tool_instances", "tool_data", "variables", "routines", "tasks", "events", "readouts").forEach { table -> rows(data, table).forEach { ids[it.getString("id")] = newId() } }
        val images = rows(data, "files").filter { !it.has("session_id") && it.getString("id") !in missing }
        images.forEach { ids[it.getString("id")] = newId() }
        val former = images.associate { ids.getValue(it.getString("id")) to it.getString("id") }
        IdWords.replace(data, ids)
        // An API keeps its id: the one the app lacks is made under it
        val newApis = rows(data, "apis").map { it.getString("id") }.filter { database.apiDao().get(it) == null }.toSet()
        val made = ids.filterKeys { it !in arrivals }.values.toSet() + newApis

        val written = Written()
        return try {
            withContext(GivenId.Made(made)) {
                SchedulersHeld.during { write(data, staging, former, arrivals.values.toSet(), replaced, replacedApis, newApis, replacedRecipes, providers, written) }
            }.copy(filesMissing = filesMissing)
        } catch (e: Refused) {
            undo(written)
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            undo(written)
            LogManager.service("Part import failed: ${e.message}", "ERROR", e)
            throw Refused(e.message ?: e::class.simpleName.orEmpty())
        } finally {
            images.forEach { image -> pending(image).delete() }
        }
    }

    /** What was written so far, for [undo]. */
    private class Written {
        val homeGroups = mutableListOf<String>()
        val identities = mutableListOf<String>()
        val apis = mutableListOf<String>()
        /** The APIs the app held that the part replaced: each as it was, the params of its update back */
        val replacedApis = mutableListOf<JSONObject>()
        val zones = mutableListOf<String>()
        /** The app's zones whose tool groups grew, with the ones they had */
        val toolGroups = mutableMapOf<String, String?>()
        /** Each thing created in a zone of the app: its operation of deletion and its params */
        val inExisting = mutableListOf<Pair<String, JSONObject>>()
        /** The owners whose background was written */
        val backgrounds = mutableListOf<String>()
        /** The AI providers made, by their ids */
        val providers = mutableListOf<String>()
    }

    private suspend fun write(data: JSONObject, staging: File, former: Map<String, String>, existing: Set<String>, replaced: Set<String>,
        replacedApis: Set<String>, newApis: Set<String>, replacedRecipes: Set<String>, providers: Set<String>, written: Written): Report {
        val zones = rows(data, "zones")
        val newZones = zones.filter { it.getString("id") !in existing }

        // The identities, each as its file, all written before anything is: a replacement, made
        // last, then fails on nothing of its own. The file holds the language it speaks (IdentityFile.write)
        val today = app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis()).today()
        val identities = rows(data, "identities").map { BackupPart.identity(it) }.map { identity ->
            val text = try {
                app.treelune.core.identities.IdentityFile.write(identity, today)
            } catch (e: app.treelune.core.identities.IdentityFile.Refused) {
                throw Refused("identity ${identity.name}: ${e.key} ${e.args.joinToString()}")
            }
            Arrival(identity, text, identity.language)
        }
        val held = identities.filter { database.identityDao().getById(it.identity.id) != null }.map { it.identity.id }.toSet()
        // One the app lacks before the zones and routines that speak as it
        identities.filter { it.identity.id !in held }.forEach { arrival ->
            run("identities.import", arrival.params(replace = false))
            written.identities += arrival.identity.id
        }

        // A new zone in its group of the home screen, added when missing
        written.homeGroups += HomeGroups(::run).add(newZones.mapNotNull { it.optString("group").takeIf { g -> g.isNotEmpty() } })
        newZones.forEach { zone ->
            run("zones.create", JSONObject().apply {
                put("id", zone.getString("id"))
                listOf("name", "description", "icon_name", "icon_color", "texture", "tile_size", "group", "readout_columns").forEach { key ->
                    if (zone.has(key) && !zone.isNull(key)) put(key, zone.get(key))
                }
                // Its own parts: its pieces' things are made after it
                put(app.treelune.core.look.TileParts.KEY, JSONArray(app.treelune.core.look.TileParts.write(
                    app.treelune.core.look.TileParts.read(zone.getString(app.treelune.core.look.TileParts.KEY)).filter { it.thing == null })))
                put("validate", zone.optBoolean("validate", false))
                zone.optString("tool_groups").takeIf { it.isNotEmpty() }?.let { put("tool_groups", JSONArray(it)) }
            })
            written.zones += zone.getString("id")
        }
        placeNewZones(newZones)
        // A zone of the app receiving tools gets the tool groups they stand in, added at its end
        zones.filter { it.getString("id") in existing }.forEach { zone ->
            val id = zone.getString("id")
            val held = ToolPositions.zoneGroups(zone.optString("tool_groups").takeIf { it.isNotEmpty() })
            val stored = database.zoneDao().getZoneById(id)!!.tool_groups
            val has = ToolPositions.zoneGroups(stored)
            val missing = held.filter { it !in has }
            if (missing.isEmpty()) return@forEach
            run("zones.update", JSONObject().put("zone_id", id).put("tool_groups", JSONArray(has + missing)))
            written.toolGroups[id] = stored
        }

        // The recipes the APIs created or replaced name, written into the repository first: an
        // API of a recipe reads it there when it is saved
        fun recipesOf(ids: Set<String>) = rows(data, "apis").filter { it.getString("id") in ids }
            .map { JSONObject(it.getString("config_json")) }.filter { app.treelune.core.apis.ApiSettings.isRecipe(it) }
            .map { it.getString(app.treelune.core.apis.ApiSettings.RECIPE) }.toSet()
        recipesWritten {
            app.treelune.core.github.RecipeFiles.write(context, data.optJSONArray(app.treelune.core.github.RecipeFiles.KEY), recipesOf(newApis), recipesOf(replacedApis))
        }

        // The APIs the app lacks, under a free name, without their key; one it holds kept, or
        // replaced, below
        val otherNames = linkedMapOf<String, String>()
        val apiNames = database.apiDao().getAll().map { it.name }.toMutableList()
        rows(data, "apis").filter { it.getString("id") in newApis }.forEach { api ->
            val name = freeName(api.getString("name"), apiNames)
            if (name != api.getString("name")) otherNames[api.getString("name")] = name
            apiNames += name
            run("apis.create", JSONObject().put("id", api.getString("id")).put("name", name).put("config", JSONObject(api.getString("config_json"))))
            written.apis += api.getString("id")
        }
        // The APIs it held, replaced before the Tasks, whose steps are checked against the API
        // they call (its inputs, their types); each keeps its key, which is this phone's, and its
        // config as it was is kept for undo to put back
        val replacingApis = rows(data, "apis").filter { it.getString("id") !in newApis && it.getString("id") in replacedApis }
        replacingApis.forEach { api ->
            val held = database.apiDao().get(api.getString("id"))!!
            val secrets = app.treelune.core.secrets.SecretSettings.names(app.treelune.core.apis.ApiSettings.nodes(context))
            val opened = app.treelune.core.secrets.SecretSettings.open(secrets, JSONObject(held.configJson), app.treelune.core.secrets.SecretBox.of()).settings
            val replacement = JSONObject().put("api_id", held.id).put("name", held.name)
                .put("config", JSONObject(api.getString("config_json")).apply { secrets.forEach { name -> opened.opt(name)?.let { put(name, it) } } })
            run("apis.update", replacement)
            written.replacedApis += JSONObject().put("api_id", held.id).put("name", held.name).put("config", opened)
        }

        // The events, before what may name them, without the values that are a tool's, which
        // name what is not made yet; under a free name in their zone
        val events = rows(data, "events")
        val eventNames = HashMap<String, MutableList<String>>()
        events.forEach { event ->
            val zone = event.getString("zone_id")
            val taken = eventNames.getOrPut(zone) { database.eventDao().getByZone(zone).map { it.name }.toMutableList() }
            val name = freeName(event.getString("name"), taken)
            if (name != event.getString("name")) otherNames[event.getString("name")] = name
            taken += name
            val values = JSONArray(event.getString("values_json"))
            run("events.create", JSONObject()
                .put("id", event.getString("id"))
                .put("zone_id", zone)
                .put(app.treelune.core.events.EventValues.NAME, name)
                .put(app.treelune.core.events.EventValues.VALUES, JSONArray((0 until values.length()).map { values.getJSONObject(it) }
                    .filter { !it.has(app.treelune.core.events.EventValues.TOOL) }))
                .apply { if (!event.isNull("description")) put(app.treelune.core.events.EventValues.DESCRIPTION, event.getString("description")) })
            if (zone in existing) written.inExisting += "events.delete" to JSONObject().put("event_id", event.getString("id"))
        }

        // The images of the entries and the tools waiting where a form leaves one, which their
        // owner then takes
        val fileRows = rows(data, "files").filter { !it.has("session_id") && it.getString("id") in former }
        fileRows.forEach { image ->
            // A link waits as a link prepared: the phone's file is not in the part (docs/DATA.md, « Linked files »)
            if (app.treelune.core.files.LinkedFiles.isLinkRow(image)) app.treelune.core.files.LinkedFiles.pendAs(context, image.getString("id"), image)
            else {
                val format = FileFormat.valueOf(image.getString("format"))
                Files.copy(File(staging, format.fileName(former.getValue(image.getString("id")))), pending(image))
            }
        }

        // The tools and the variables, each after what it reads, a variable whose name is taken
        // under the next free one
        val variables = rows(data, "variables")
        val names = arrivalNames(variables.map { it.getString("id") to it.getString("name") }, database.variableDao().getAll().map { it.name }.toSet())
        val renamed = variables.filter { names.getValue(it.getString("id")) != it.getString("name") }
            .associateTo(linkedMapOf()) { it.getString("name") to names.getValue(it.getString("id")) }
        val elements = rows(data, "tool_instances") + rows(data, "variables")
        // The tools whose config holds values of their fields, created without them: a value may
        // designate an entry, which comes after the tools (ConfigFieldValues), given back below
        val withFieldValues = mutableListOf<JSONObject>()
        for (element in ordered(elements)) {
            val zone = element.getString("zone_id")
            if (element.has("tooltype")) {
                val config = JSONObject(element.getString("config_json"))
                val toolType = ToolTypeManager.getToolType(element.getString("tooltype")) ?: throw Refused("tools.create ${element.getString("id")}: unknown tooltype ${element.getString("tooltype")}")
                val without = ConfigFieldValues.without(ToolConfigSettings.nodes(toolType, context), config)
                if (without.toString() != config.toString()) withFieldValues += element
                run("tools.create", JSONObject()
                    .put("id", element.getString("id"))
                    .put("zone_id", zone)
                    .put("tooltype", element.getString("tooltype"))
                    .put("config", without))
                if (zone in existing) written.inExisting += "tools.delete" to JSONObject().put("tool_instance_id", element.getString("id"))
            } else {
                run("variables.create", JSONObject()
                    .put("id", element.getString("id"))
                    .put("zone_id", zone)
                    .put("name", names.getValue(element.getString("id")))
                    .apply {
                        listOf("label", "description", "group", "icon_name", "icon_color", "texture", "tile_size").forEach { key ->
                            element.optString(key).takeIf { it.isNotEmpty() }?.let { put(key, it) }
                        }
                        put(app.treelune.core.look.TileShow.KEY, JSONObject(element.getString(app.treelune.core.look.TileShow.KEY)))
                    }
                    .put("definition", given(JSONObject(element.getString("definition_json")), names)))
                if (zone in existing) written.inExisting += "variables.delete" to JSONObject().put("variable_id", element.getString("id"))
            }
        }
        // The events whole, the tools their values are now made
        events.filter { event -> JSONArray(event.getString("values_json")).let { values -> (0 until values.length()).any { values.getJSONObject(it).has(app.treelune.core.events.EventValues.TOOL) } } }
            .forEach { event ->
                run("events.update", JSONObject().put("event_id", event.getString("id"))
                    .put(app.treelune.core.events.EventValues.VALUES, JSONArray(event.getString("values_json"))))
            }

        // The routines, off, with the providers of the settings, and the identity the part gives them
        val messages = rows(data, "session_messages").groupBy { it.getString("session_id") }
        rows(data, "routines").forEach { routine ->
            val seed = messages[routine.getString("seed_session_id")].orEmpty().firstOrNull { it.optString("sender") == "USER" }
            val message = seed?.optString("rich_content_json")?.takeIf { it.isNotEmpty() }?.let { RichMessage.fromJson(it) }
            run("routines.create", RoutineSettings.of(BackupService.routineOf(routine)).apply {
                put("id", routine.getString("id"))
                put("zone_id", routine.getString("zone_id"))
                put(RoutineSettings.PROVIDER_ID, JSONObject.NULL)
                put(RoutineSettings.FALLBACK_PROVIDER_ID, JSONObject.NULL)
                put(RoutineSettings.IDENTITY_ID, BackupPart.identityOf(routine) ?: JSONObject.NULL)
                put("is_enabled", false)
                put("access", JSONArray(routine.optString("access_json", "[]")))
                message?.let { put("message", RoutineMessage.toBlocks(it)) }
            })
            if (routine.getString("zone_id") in existing) written.inExisting += "routines.delete" to JSONObject().put("routine_id", routine.getString("id"))
        }

        // The backgrounds of what arrives, under the new ids, before the Tasks that launch programs on
        // them; a zone arriving into one of the app's keeps that zone's own
        val dao = database.backgroundDao()
        rows(data, app.treelune.core.background.BackgroundBackup.ROWS).filter { row -> row.getString("owner").let { owner -> !owner.startsWith("zone:") || owner.removePrefix("zone:") !in existing } }.forEach { row ->
            app.treelune.core.history.Writes(context).putBackground(app.treelune.core.background.BackgroundEntity(row.getString("owner"), row.getString("background"), System.currentTimeMillis()))
            written.backgrounds += row.getString("owner")
            rows(data, app.treelune.core.background.BackgroundBackup.STATES).firstOrNull { it.getString("owner") == row.getString("owner") }?.let { dao.putState(app.treelune.core.background.BackgroundStateEntity(it.getString("owner"), it.getString("state"))) }
        }
        app.treelune.core.background.Backgrounds.changed(null)

        // The Tasks, off, after all their steps may name
        rows(data, "tasks").forEach { task ->
            run("tasks.create", app.treelune.core.tasks.TaskSettings.of(BackupService.taskOf(task)).apply {
                put("id", task.getString("id"))
                put("zone_id", task.getString("zone_id"))
                put("is_enabled", false)
                put("steps", JSONArray(task.getString("steps_json")))
            })
            if (task.getString("zone_id") in existing) written.inExisting += "tasks.delete" to JSONObject().put("task_id", task.getString("id"))
        }

        // The readouts, after the tools and variables they read and open
        rows(data, "readouts").forEach { readout ->
            run("readouts.create", app.treelune.core.readouts.ReadoutSettings.of(BackupService.readoutOf(readout)).apply {
                put("id", readout.getString("id"))
                put("zone_id", readout.getString("zone_id"))
            })
            if (readout.getString("zone_id") in existing) written.inExisting += "readouts.delete" to JSONObject().put("readout_id", readout.getString("id"))
        }

        // The tools, the variables, the routines, the Tasks and the readouts of a new zone at the places they
        // had, section by section, its hidden part a grid of its own (Section); a row left empty by what does
        // not come is closed as the grid closes them
        val tiles = rows(data, "tool_instances").map { it to JSONObject(it.getString("config_json")).let { c -> c.optString("group") to c.getString("tile_size") } } +
            rows(data, "variables").map { it to (it.optString("group") to it.getString("tile_size")) } +
            rows(data, "routines").map { it to (it.optString("group") to it.getString("tile_size")) } +
            // A Task's row holds no group as null, which optString would read as "null"
            rows(data, "tasks").map { it to ((if (it.isNull("group")) "" else it.getString("group")) to it.getString("tile_size")) } +
            rows(data, "readouts").map { it to ((if (it.isNull("group")) "" else it.getString("group")) to it.getString("tile_size")) }
        tiles.filter { (item, _) -> item.getString("zone_id") !in existing }
            .groupBy({ (item, look) -> item.getString("zone_id") to look.first.takeIf { it.isNotEmpty() } }, { (item, look) -> item to look.second })
            .forEach { (section, items) ->
                // Both parts together: each tile was created shown, one hidden crosses into the hidden part
                val parts = items.groupBy { (item, _) -> item.getBoolean("hidden") }.map { (hidden, tiles) ->
                    val placed = Grid.closeEmptyRows(tiles.map { (item, mode) ->
                        val size = app.treelune.core.look.TileSize.ofStored(mode).cells
                        Grid.Tile(item.getString("id"), item.getInt("grid_x"), item.getInt("grid_y"), size.width, size.height)
                    })
                    JSONObject().apply { section.second?.let { put("group", it) } }
                        .put("hidden", hidden)
                        .put("places", JSONObject().apply { placed.forEach { put(it.id, JSONObject().put("grid_x", it.column).put("grid_y", it.row)) } })
                }
                // The shown part first, named even when all its tiles leave it
                val shown = parts.firstOrNull { !it.getBoolean("hidden") }
                    ?: JSONObject().apply { section.second?.let { put("group", it) } }.put("hidden", false).put("places", JSONObject())
                run("zones.place_section", JSONObject()
                    .put("zone_id", section.first)
                    .put("sections", JSONArray(listOf(shown) + parts.filter { it.getBoolean("hidden") })))
            }

        // A new zone's tile takes its pieces, now that their things are made
        newZones.forEach { zone ->
            val key = app.treelune.core.look.TileParts.KEY
            val parts = app.treelune.core.look.TileParts.read(zone.getString(key))
            if (parts.any { it.thing != null }) run("zones.update", JSONObject().put("zone_id", zone.getString("id")).put(key, JSONArray(zone.getString(key))))
        }

        // The entries, each after the ones it designates, a tool's together
        val entries = ordered(rows(data, "tool_data"))
        var start = 0
        while (start < entries.size) {
            val tool = entries[start].getString("tool_instance_id")
            val end = (start until entries.size).firstOrNull { entries[it].getString("tool_instance_id") != tool } ?: entries.size
            val batch = run("tool_data.batch_create", JSONObject()
                .put("tool_instance_id", tool)
                .put("entries", JSONArray(entries.subList(start, end).map { entry ->
                    JSONObject().apply {
                        put("id", entry.getString("id"))
                        put("data", JSONObject(entry.getString("data")))
                        if (!entry.isNull("name") && entry.has("name")) put("name", entry.getString("name"))
                        if (!entry.isNull("timestamp") && entry.has("timestamp")) put("timestamp", entry.getLong("timestamp"))
                        if (!entry.isNull("extra") && entry.has("extra")) put("extra", JSONObject(entry.getString("extra")))
                        if (!entry.isNull("state") && entry.has("state")) put("state", JSONObject(entry.getString("state")))
                    }
                })))
            if (((batch["failed_count"] as? Number)?.toInt() ?: 0) > 0) throw Refused("tool_data.batch_create $tool: ${batch["refusals"]}")
            start = end
        }

        // The values of the tools' fields, the entries they may designate now made
        withFieldValues.forEach { tool ->
            run("tools.update", JSONObject().put("tool_instance_id", tool.getString("id")).put("config", JSONObject(tool.getString("config_json"))))
        }

        // The AI providers of the session recipes, then the recipes themselves: what GitHub
        // refuses leaves nothing in the app, when a recipe already written would stay in the repository
        val sessions = app.treelune.core.github.RecipeFiles.sessionsIn(data)
        val providersMade = mutableListOf<String>()
        if (sessions.isNotEmpty()) {
            val kind = app.treelune.core.ai.providers.GitHubRecipeProvider.KIND
            val stored = database.aiDao().getAllProviderConfigs()
            val answering = stored.filter { it.kind == kind }.map { JSONObject(it.configJson).optString("model") }.toSet()
            sessions.filterKeys { it in providers && it !in answering }.forEach { (recipe, spec) ->
                val name = freeName(recipe, stored.map { it.name } + providersMade)
                written.providers += run("ai_provider_config.create", JSONObject().put("kind", kind).put("name", name)
                    .put("config", app.treelune.core.ai.providers.GitHubRecipeProvider.configOf(recipe, spec)))["provider_id"] as String
                providersMade += name
            }
        }
        val (recipesAdded, recipesReplaced) = recipesWritten {
            app.treelune.core.github.RecipeFiles.writeSessions(context, data.optJSONArray(app.treelune.core.github.RecipeFiles.KEY), sessions.keys, replacedRecipes)
        }

        // The identities the app held, replaced last
        val replacing = identities.filter { it.identity.id in held && it.identity.id in replaced }
        replacing.forEach { run("identities.import", it.params(replace = true)) }

        return Report(newZones.size, elements.size + rows(data, "routines").size + rows(data, "tasks").size + rows(data, "readouts").size, entries.size, renamed, 0,
            written.identities.size, replacing.size, written.apis.size, replacingApis.size, otherNames, recipesAdded, recipesReplaced, providersMade)
    }

    /** [write] done in the GitHub repository; its refusal is the import's, in words. */
    private suspend fun <T> recipesWritten(write: suspend () -> T): T = try {
        write()
    } catch (e: app.treelune.core.apis.ApiCall.Failure) {
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        throw Refused(s.shared("share_error_recipe_import").format(s.shared(e.key).format(*e.args)))
    }

    /** An identity of the part, as the file it imports from and the language it speaks. */
    private class Arrival(val identity: app.treelune.core.identities.Identity, val text: String, val language: String) {
        fun params(replace: Boolean): JSONObject = JSONObject()
            .put("text", text)
            .put("language", language)
            .put("icon_name", identity.iconName)
            .apply { identity.iconColor?.let { put(app.treelune.core.themes.IconColor.KEY, it) } }
            .put("replace", replace)
    }

    companion object {
        /** [name], or when [taken] holds it whatever its case, the first of « name (2) », « name (3) »… that is free. */
        fun freeName(name: String, taken: Collection<String>): String {
            val used = taken.map { it.lowercase() }.toSet()
            return (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "$name ($it)" }).first { it.lowercase() !in used }
        }

        /**
         * The name each variable of [variables] (id and name, in order) arrives under: its own, or
         * when [taken] by the app or by one before it, the first of `_2`, `_3`… that is free.
         */
        fun arrivalNames(variables: List<Pair<String, String>>, taken: Set<String>): Map<String, String> {
            val used = taken.toMutableSet()
            return variables.associate { (id, name) ->
                val free = (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "${name}_$it" }).first { it !in used }
                used += free
                id to free
            }
        }
    }

    /**
     * [definition] stored, in the form a create takes: the variables' values its formulas read as
     * `name.key`, the variables brought under the name they arrive with. A constant has no formula.
     */
    private fun given(definition: JSONObject, names: Map<String, String>): JSONObject {
        val values = definition.optJSONArray(app.treelune.core.variables.VariableDefinition.VALUES) ?: return definition
        for (i in 0 until values.length()) {
            val value = values.optJSONObject(i) ?: continue
            val formula = value.optString(app.treelune.core.variables.VariableDefinition.FORMULA).takeIf { it.isNotEmpty() } ?: continue
            val read = Formula.parse(formula) as? Formula.Parsed.Read ?: throw Refused("Formula not read: $formula")
            value.put(app.treelune.core.variables.VariableDefinition.FORMULA, read.formula.text({ ref ->
                (names[ref.id] ?: throw Refused("Variable ${ref.id} read by a formula and not brought")) + "." + ref.key }))
        }
        return definition
    }

    /** What was written taken out again, the last first: the part arrives whole or not at all. */
    private suspend fun undo(written: Written) {
        try {
            // The last first: the one that became the default, made first, goes alone
            written.providers.asReversed().forEach { run("ai_provider_config.delete", JSONObject().put("provider_id", it)) }
            written.inExisting.asReversed().forEach { (action, params) -> run(action, params) }
            written.zones.asReversed().forEach { run("zones.delete", JSONObject().put("zone_id", it)) }
            // Once nothing speaks as them, nor calls them, any more
            written.identities.forEach { run("identities.delete", JSONObject().put("identity_id", it)) }
            written.apis.forEach { run("apis.delete", JSONObject().put("api_id", it)) }
            // The APIs replaced, as they were, once the Tasks of the part calling them are gone
            written.replacedApis.forEach { run("apis.update", it) }
            written.toolGroups.forEach { (zone, groups) ->
                run("zones.update", JSONObject().put("zone_id", zone).put("tool_groups", groups?.let { JSONArray(it) } ?: JSONObject.NULL))
            }
            HomeGroups(::run).remove(written.homeGroups.toSet())
            // A background outlives its owner (an undo finds it again): these never had one
            written.backgrounds.forEach { owner ->
                app.treelune.core.history.Writes(context).deleteBackground(owner)
                database.backgroundDao().deleteState(owner)
            }
            app.treelune.core.background.Backgrounds.changed(null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.service("Part import: what it wrote not all taken out again: ${e.message}", "ERROR", e)
        }
    }

    /**
     * [rows] ordered so that each comes after those whose ids it names, in their order otherwise.
     * Two naming each other keep their order: the service refuses the first, naming why.
     */
    private fun ordered(rows: List<JSONObject>): List<JSONObject> {
        val index = rows.withIndex().associate { (i, row) -> row.getString("id") to i }
        val needs = rows.map { row -> IdWords.words(row).mapNotNull { index[it] }.filter { it != index[row.getString("id")] }.toSet() }
        val waiting = needs.map { it.size }.toIntArray()
        val neededBy = Array(rows.size) { mutableListOf<Int>() }
        needs.forEachIndexed { i, need -> need.forEach { neededBy[it].add(i) } }
        // The first ready in the rows' order each time; what a loop leaves, in its order at the end
        val ready = java.util.PriorityQueue<Int>().apply { addAll(rows.indices.filter { waiting[it] == 0 }) }
        val done = mutableListOf<Int>()
        val placed = BooleanArray(rows.size)
        while (ready.isNotEmpty()) {
            val i = ready.poll()!!
            done += i
            placed[i] = true
            neededBy[i].forEach { if (--waiting[it] == 0) ready.add(it) }
        }
        return (done + rows.indices.filter { !placed[it] }).map { rows[it] }
    }

    /** The ids of [missing] taken out of [entry]'s image fields (a list of ids); how many. */
    private fun withoutImages(entry: JSONObject, missing: Set<String>): Int {
        if (missing.isEmpty()) return 0
        var removed = 0
        listOf("data", "extra").filter { entry.has(it) && !entry.isNull(it) }.forEach { column ->
            val values = JSONObject(entry.getString(column))
            values.keys().asSequence().toList().forEach { key ->
                val list = values.optJSONArray(key) ?: return@forEach
                val kept = (0 until list.length()).map { list.get(it) }.filter { it !is String || it !in missing }
                if (kept.size != list.length()) {
                    removed += list.length() - kept.size
                    values.put(key, JSONArray(kept))
                }
            }
            entry.put(column, values.toString())
        }
        return removed
    }

    /**
     * [tool]'s config without the ids of [missing], wherever its lists hold them (a step's
     * images); how many it held.
     */
    private fun withoutConfigImages(tool: JSONObject, missing: Set<String>): Int {
        if (missing.isEmpty()) return 0
        var removed = 0
        fun clean(value: Any?): Any? = when (value) {
            is JSONObject -> value.apply { keys().asSequence().toList().forEach { put(it, clean(get(it))) } }
            is JSONArray -> {
                val kept = (0 until value.length()).map { value.get(it) }.filter { it !is String || it !in missing }
                removed += value.length() - kept.size
                JSONArray(kept.map { clean(it) })
            }
            else -> value
        }
        tool.put("config_json", clean(JSONObject(tool.getString("config_json"))).toString())
        return removed
    }

    /** Where [image]'s file waits for its owner. */
    private fun pending(image: JSONObject): File =
        File(Files.pendingDir(context).apply { mkdirs() }, FileFormat.valueOf(image.getString("format")).fileName(image.getString("id")))

    /** Runs [action] as the app itself, its data on success; a refusal stops the import, naming the step. */
    /**
     * The new zones of each section of the home screen as one block under that section's last
     * row, keeping their arrangement in the file: their columns, their order down, the rows left
     * empty by the zones the part does not bring closed (Grid.closeEmptyRows); the zones already
     * there stay where they are, its hidden part untouched: a zone arrives shown, those hidden in the
     * file under those shown, their rows counted apart there. Each created zone
     * arrived alone on a row of its own, in column 0.
     */
    private suspend fun placeNewZones(newZones: List<JSONObject>) {
        if (newZones.isEmpty()) return
        val groups = app.treelune.core.services.AppConfigService(context).getZoneGroups()
        val stored = database.zoneDao().getAllZones()
        val newIds = newZones.map { it.getString("id") }.toSet()
        val sections = newZones.groupBy { ZonePositions.section(it.optString("group").takeIf { g -> g.isNotEmpty() }, groups) }.map { (section, arriving) ->
            val there = stored.filter { it.id !in newIds && ZonePositions.part(it, groups) == app.treelune.core.grid.Section(section) }.map { ZonePositions.tile(it) }
            fun tile(zone: JSONObject, down: Int): Grid.Tile {
                val size = app.treelune.core.look.TileSize.ofStored(zone.getString("tile_size")).cells
                return Grid.Tile(zone.getString("id"), zone.getInt("grid_x"), zone.getInt("grid_y") + down, size.width, size.height)
            }
            val (hidden, visible) = arriving.partition { it.getBoolean("hidden") }
            val shown = visible.map { tile(it, 0) }
            val block = shown + hidden.map { tile(it, shown.maxOfOrNull { above -> above.row + above.height } ?: 0) }
            val places = JSONObject()
            Grid.blockUnder(there, block).forEach { places.put(it.id, JSONObject().put("grid_x", it.column).put("grid_y", it.row)) }
            JSONObject().apply { section?.let { put("group", it) } }.put("places", places)
        }
        run("zones.place", JSONObject().put("sections", JSONArray(sections)))
    }

    private suspend fun run(action: String, params: JSONObject): Map<String, Any?> {
        val result = coordinator.process(Source.SYSTEM, action, JsonUtils.toMap(params))
        if (!result.isSuccess) throw Refused("$action ${params.optString("id")}: ${result.error}")
        return result.data ?: emptyMap()
    }

    private fun newId(): String = UUID.randomUUID().toString()

    private fun rows(data: JSONObject, table: String): List<JSONObject> =
        data.optJSONArray(table)?.let { array -> (0 until array.length()).map { array.getJSONObject(it) } }.orEmpty()
}

package app.treelune.core.background

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.database.AppDatabase
import app.treelune.core.history.CoveredTable
import app.treelune.core.history.Rows
import app.treelune.core.history.Writes
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * The backgrounds of the tiles and their pages (docs/design/tile-background.md), for their screen,
 * the AI and a Task. A background is under its owner (BackgroundOwner): `zone:<id>`, `tool:<id>`,
 * `variable:<id>`, `routine:<id>`, `task:<id>`, `readout:<id>`, `home`. Facing the caller, a piece
 * is named by its name, in a setting's key (`ghost.x`) as in the composition.
 *
 * Operations:
 * - backgrounds.library: the scenes and the lots, each with its dimensions, its layers or its pieces
 * - .import (uris, replace): a scene, a lot or both from a `.zip`
 * - .delete_scene (scene) / .delete_lot (lot): refused while a background uses it
 * - .get (owner): what it holds (`background`), its dimensions, each setting with its base value,
 *   its default and the value it shows now, the programs running or waiting, the lines of its
 *   programs whose target is missing
 * - .set (owner, background): what it holds, checked and written (history); a key left out stays
 * - .set_base (owner or `all`, values): base values set at once; on every background, each takes
 *   those it has
 * - .launch (owner or `all`, name | program, launched_by): a program kept, by its name, or one
 *   written on the moment, a passenger; on every background, written on the moment, naming only
 *   dimensions and the tile's and the page's numbers, each taking the lines it has; a program
 *   written without a name takes `default_name` (a Task's)
 * - .stop (owner, name): a program running or waiting stopped
 * - .keep (owner, name, as): a passenger kept among the programs, under [as] when given
 */
class BackgroundService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)
    private val words: (String) -> String = { s.shared(it) }
    private val database by lazy { AppDatabase.getDatabase(context) }
    private val dao by lazy { database.backgroundDao() }

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        return try {
            when (operation) {
                "library" -> library()
                "import" -> import(params)
                "delete_scene" -> deleteScene(params.getString("scene"))
                "delete_lot" -> deleteLot(params.getString("lot"))
                "get" -> get(owner(params))
                "set" -> set(owner(params), params.optJSONObject("background") ?: JSONObject())
                "set_base" -> setBase(params)
                "launch" -> launch(params)
                "stop" -> stop(owner(params), params.getString("name"))
                "keep" -> keep(owner(params), params.getString("name"), params.optString("as").takeIf { it.isNotBlank() })
                else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
            }
        } catch (e: BackgroundRefused) {
            OperationResult.error(e.message ?: s.shared("message_validation_error_simple"))
        }
    }

    // ---------------------------------------------------------------------------------- owners

    private fun owner(params: JSONObject): String {
        val owner = params.optString("owner")
        if (!BackgroundOwner.valid(owner)) throw BackgroundRefused(s.shared("background_error_owner").format(owner))
        return owner
    }

    /** Whether the thing [owner] names exists. */
    private suspend fun exists(owner: String): Boolean {
        val (kind, id) = BackgroundOwner.parts(owner) ?: return owner == BackgroundOwner.HOME
        val table = when (kind) {
            "zone" -> CoveredTable.ZONES
            "tool" -> CoveredTable.TOOL_INSTANCES
            "variable" -> CoveredTable.VARIABLES
            "routine" -> CoveredTable.ROUTINES
            "task" -> CoveredTable.TASKS
            else -> CoveredTable.READOUTS
        }
        return Rows.read(database, table, id) != null
    }

    /** The size (`2x2`) and the colour of [owner]'s tile, as its look stores them, each null without one; none for the home screen. */
    private suspend fun look(owner: String): Map<String, Any> {
        val row = BackgroundOwner.parts(owner)?.let { (kind, id) ->
            val table = when (kind) {
                "zone" -> CoveredTable.ZONES
                "tool" -> return@let Rows.read(database, CoveredTable.TOOL_INSTANCES, id)?.optString("config_json")?.let { JSONObject(it) }
                "variable" -> CoveredTable.VARIABLES
                "routine" -> CoveredTable.ROUTINES
                "task" -> CoveredTable.TASKS
                else -> CoveredTable.READOUTS
            }
            Rows.read(database, table, id)
        }
        return listOf("tile_size", "icon_color").associateWith { key -> row?.takeIf { !it.isNull(key) }?.optString(key)?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL }
    }

    private suspend fun existing(owner: String) {
        if (!exists(owner)) throw BackgroundRefused(s.shared("background_error_owner_unknown").format(owner))
    }

    // ---------------------------------------------------------------------------------- library

    private fun library(): OperationResult = OperationResult.success(mapOf(
        "scenes" to Backgrounds.scenes(context).values.sortedBy { it.name.lowercase() }.map { scene ->
            mapOf("id" to scene.id, "name" to scene.name, "credit" to scene.credit, "size" to listOf(scene.width, scene.height), "cell" to scene.cell,
                "render" to scene.render.stored, "dimensions" to scene.dimensions.map { dimensionMap(it) },
                "layers" to scene.layers.map { mapOf("name" to it.name, "moves" to (it.frames > 1)) }) + (scene.description?.let { mapOf("description" to it) } ?: emptyMap())
        },
        "lots" to Backgrounds.lots(context).values.sortedBy { it.name.lowercase() }.map { lot ->
            mapOf("id" to lot.id, "name" to lot.name, "credit" to lot.credit, "dimensions" to lot.dimensions.map { dimensionMap(it) },
                "pieces" to lot.pieces.map { p -> mapOf("name" to p.name, "kind" to p.kind.stored, "spots" to p.spots.map { it.stored }, "moves" to (p.frames > 1)) }) + (lot.description?.let { mapOf("description" to it) } ?: emptyMap())
        }
    ))

    private fun dimensionMap(d: Dimension) = mapOf("name" to d.name, "values" to d.values, "start" to d.start)

    /** The files of `uris` by name, a `.zip` opened, read through the content resolver the picker granted. */
    private fun read(params: JSONObject): Map<String, ByteArray> {
        val uris = params.getJSONArray("uris")
        val out = linkedMapOf<String, ByteArray>()
        for (i in 0 until uris.length()) {
            val uri = android.net.Uri.parse(uris.getString(i))
            val stream = context.contentResolver.openInputStream(uri) ?: throw BackgroundRefused(s.shared("background_error_read").format(uri.lastPathSegment.orEmpty()))
            stream.use { out += BackgroundLibrary.unzip(it) }
        }
        return out
    }

    private fun import(params: JSONObject): OperationResult = try {
        val imported = Backgrounds.library(context).import(read(params), params.optBoolean("replace")) { s.shared(it) }
        Backgrounds.libraryChanged()
        DataChangeNotifier.notifyBackgroundsChanged(null)
        OperationResult.success(mapOf("scene" to (imported.scene?.id ?: JSONObject.NULL), "lot" to (imported.lot?.id ?: JSONObject.NULL)).filterValues { it != JSONObject.NULL })
    } catch (e: BackgroundLibrary.Exists) {
        OperationResult.error(e.message ?: "", mapOf("existing" to e.id))
    } catch (e: java.io.IOException) {
        OperationResult.error(s.shared("background_error_read").format(e.message))
    }

    /** The owners whose background uses [uses]. */
    private suspend fun users(uses: (Background) -> Boolean): List<String> =
        dao.getAll().filter { uses(BackgroundJson.read(JSONObject(it.background))) }.map { it.owner }

    private suspend fun deleteScene(id: String): OperationResult {
        users { it.scene == id }.takeIf { it.isNotEmpty() }?.let { return OperationResult.error(s.shared("background_error_scene_used").format(id, it.size)) }
        Backgrounds.library(context).deleteScene(id)
        Backgrounds.libraryChanged()
        return OperationResult.success()
    }

    private suspend fun deleteLot(id: String): OperationResult {
        users { b -> b.pieces.any { it.lot == id } }.takeIf { it.isNotEmpty() }?.let { return OperationResult.error(s.shared("background_error_lot_used").format(id, it.size)) }
        Backgrounds.library(context).deleteLot(id)
        Backgrounds.libraryChanged()
        return OperationResult.success()
    }

    // ---------------------------------------------------------------------------------- a background

    private fun now() = System.currentTimeMillis()

    /** A setting's key as the caller reads it, a piece by its name. */
    private fun named(loaded: Backgrounds.Loaded, key: String) = BackgroundSettings.renamed(key, loaded.background, toName = true)

    private suspend fun get(owner: String): OperationResult {
        val loaded = Backgrounds.settle(context, owner, now())
            ?: return OperationResult.success(mapOf("background" to JsonUtils.toMap(BackgroundJson.write(Background.NONE, byName = true)), "found" to false) + look(owner))
        val shown = loaded.runs.shown(loaded.state, loaded.settings, now())
        return OperationResult.success(mapOf(
            "found" to true,
            "background" to JsonUtils.toMap(BackgroundJson.write(loaded.background, byName = true)),
            "dimensions" to loaded.dimensions.map { dimensionMap(it) },
            "settings" to loaded.settings.map { key ->
                val holder = loaded.state.holder(key)
                mapOf(
                    "key" to named(loaded, key),
                    "base" to BackgroundJson.setting(loaded.runs.base(loaded.state, key)).let { if (it is JSONObject) JsonUtils.toMap(it) else it },
                    "now" to BackgroundJson.setting(shown.getValue(key).atProgress()).let { if (it is JSONObject) JsonUtils.toMap(it) else it }
                ) + (holder?.let { mapOf("held_by" to it.program.name) } ?: emptyMap())
            },
            "runs" to loaded.state.runs.map { run ->
                mapOf("name" to run.program.name, "state" to if (run.waiting) "waiting" else "running", "transient" to run.program.transient,
                    "held" to run.program.held.map { named(loaded, it) }, "started_at" to run.startedAt) +
                    (run.launchedBy?.let { mapOf("launched_by" to it) } ?: emptyMap())
            },
            "missing" to missing(loaded),
            "launchers" to launchers(owner, loaded.background)
        ) + look(owner))
    }

    /**
     * The Tasks that launch a program on [owner]'s background, on it or on every one: each Task's
     * name, the program's (written in the step or kept), and the settings it names, pieces by their names.
     */
    private suspend fun launchers(owner: String, background: Background?): List<Map<String, Any>> =
        database.taskDao().getAll().flatMap { task ->
            val steps = JSONArray(task.stepsJson)
            (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }.filter { step ->
                step.optString(app.treelune.core.tasks.TaskSteps.KIND) == app.treelune.core.tasks.TaskSteps.BACKGROUND &&
                    step.optString(app.treelune.core.tasks.TaskSteps.ACTION) != app.treelune.core.tasks.TaskSteps.STOP &&
                    step.optString(app.treelune.core.tasks.TaskSteps.OWNER).let { it == owner || it == ALL }
            }.map { step ->
                val written = step.optJSONObject(app.treelune.core.tasks.TaskSteps.PROGRAM)
                val name = written?.optString("name")?.takeIf { it.isNotBlank() } ?: step.optString(app.treelune.core.tasks.TaskSteps.NAME).ifBlank { task.name }
                val settings = if (written != null) namedIn(written)
                    else background?.programs?.firstOrNull { it.name == name }?.named?.map { BackgroundSettings.renamed(it, background, toName = true) }.orEmpty()
                mapOf("task" to task.name, "program" to name, "settings" to settings.distinct(), "all" to (step.optString(app.treelune.core.tasks.TaskSteps.OWNER) == ALL))
            }
        }

    /** The settings a program written names, in its start values and its steps. */
    private fun namedIn(program: JSONObject): List<String> {
        val holders = listOfNotNull(program.optJSONObject("start")) + (program.optJSONArray("steps") ?: JSONArray()).let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.flatMap { listOfNotNull(it.optJSONObject("go"), it.optJSONObject(BackgroundJson.BASE)) }
        }
        return holders.flatMap { it.keys().asSequence().toList() }
    }

    /** The lines of [loaded]'s programs whose setting it no longer has: each program's name and the setting. */
    private fun missing(loaded: Backgrounds.Loaded): List<Map<String, String>> =
        loaded.background.programs.flatMap { p -> p.named.filter { loaded.kind(it) == null }.map { mapOf("program" to p.name, "setting" to it) } }

    private suspend fun set(owner: String, given: JSONObject): OperationResult {
        existing(owner)
        val before = dao.get(owner)?.let { BackgroundJson.read(JSONObject(it.background)) }
        val background = BackgroundJson.check(given, before, Backgrounds.lookup(context), words) { java.util.UUID.randomUUID().toString().take(8) }
        Writes(context).putBackground(BackgroundEntity(owner, BackgroundJson.write(background).toString(), now()))
        Backgrounds.changed(owner)
        DataChangeNotifier.notifyBackgroundsChanged(owner)
        val loaded = Backgrounds.load(context, owner)!!
        // A scene changed: the dimensions it lacks are said, the lines that set them left out when played
        val gone = before?.let { b -> BackgroundSettings.dimensions(b.scene?.let { Backgrounds.scenes(context)[it] }, b.pieces.mapNotNull { Backgrounds.lots(context)[it.lot] }) }
            .orEmpty().map { it.name }.filter { name -> loaded.dimensions.none { it.name == name } }
        // And the Tasks that still set them, named
        val touched = if (gone.isEmpty()) emptyList() else launchers(owner, background).filter { l -> (l["settings"] as List<*>).any { it in gone } }.map { it["task"].toString() }.distinct()
        return OperationResult.success(mapOf("background" to JsonUtils.toMap(BackgroundJson.write(background, byName = true)), "dimensions_gone" to gone,
            "tasks_touched" to touched, "missing" to missing(loaded)))
    }

    /** The owners a command reaches: [owner], or every background for `all`. */
    private suspend fun targets(params: JSONObject): List<String> =
        if (params.optString("owner") == ALL) (dao.getAll().map { it.owner }) else listOf(owner(params).also { existing(it) })

    private suspend fun setBase(params: JSONObject): OperationResult {
        val all = params.optString("owner") == ALL
        val values = params.optJSONObject("values") ?: throw BackgroundRefused(s.shared("background_error_values"))
        var reached = 0
        targets(params).forEach { owner ->
            val loaded = Backgrounds.load(context, owner) ?: if (all) return@forEach else throw BackgroundRefused(s.shared("background_error_none").format(owner))
            val set = values.keys().asSequence().mapNotNull { key ->
                val kind = BackgroundSettings.kind(key, loaded.background, loaded.dimensions, { loaded.lots[it] }, byName = true)
                    ?: if (all) return@mapNotNull null else throw BackgroundRefused(s.shared("background_error_setting_none").format(key))
                BackgroundSettings.renamed(key, loaded.background, toName = false) to BackgroundJson.baseValue(values.get(key), kind, key, words)
            }.toMap()
            if (set.isEmpty()) return@forEach
            Backgrounds.putState(context, loaded, loaded.runs.setBase(loaded.state, set, now()))
            DataChangeNotifier.notifyBackgroundsChanged(owner)
            reached++
        }
        return OperationResult.success(mapOf("backgrounds" to reached))
    }

    private suspend fun launch(params: JSONObject): OperationResult {
        val all = params.optString("owner") == ALL
        val by = params.optString("launched_by").takeIf { it.isNotBlank() }
        val written = params.optJSONObject("program")
        val name = params.optString("name").takeIf { it.isNotBlank() }
        if (written == null && name == null) throw BackgroundRefused(s.shared("background_error_launch_what"))
        if (all && written == null) throw BackgroundRefused(s.shared("background_error_launch_all_name"))
        if (all) written!!.let { p ->
            // On every background, only what every one may have: dimensions and the tile's and the page's numbers
            (listOfNotNull(p.optJSONObject("start")) + (p.optJSONArray("steps") ?: JSONArray()).let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.flatMap { listOfNotNull(it.optJSONObject("go"), it.optJSONObject(BackgroundJson.BASE)) }
            }).flatMap { it.keys().asSequence().toList() }.firstOrNull { key ->
                val owner = key.substringBeforeLast('.', "")
                owner.isNotEmpty() && owner != BackgroundSettings.TILE && owner != BackgroundSettings.PAGE
            }?.let { throw BackgroundRefused(s.shared("background_error_launch_all_piece").format(it)) }
        }
        var reached = 0
        targets(params).forEach { owner ->
            val loaded = Backgrounds.settle(context, owner, now()) ?: if (all) return@forEach else throw BackgroundRefused(s.shared("background_error_none").format(owner))
            val program = if (written != null) {
                val given = JSONObject(written.toString())
                // Named by its step, or else by the Task that launches it
                if (!given.has("name") || given.optString("name").isBlank())
                    given.put("name", params.optString("default_name").takeIf { it.isNotBlank() } ?: throw BackgroundRefused(s.shared("background_error_program_name")))
                val read = BackgroundJson.program(given, loaded.background, loaded.dimensions, Backgrounds.lookup(context), words, byName = true, lenient = all).copy(transient = true)
                if (read.named.isEmpty()) { if (all) return@forEach else throw BackgroundRefused(s.shared("background_error_program_empty").format(read.name)) }
                // A passenger takes a number when its name runs already on the tile
                val taken = loaded.state.runs.map { it.program.name }.toSet() + loaded.background.programs.map { it.name }
                read.copy(name = generateSequence(1) { it + 1 }.map { if (it == 1) read.name else "${read.name} $it" }.first { it !in taken })
            } else loaded.background.programs.firstOrNull { it.name == name } ?: throw BackgroundRefused(s.shared("background_error_program_unknown").format(name))
            Backgrounds.putState(context, loaded, loaded.runs.launch(loaded.state, program, now(), kotlin.random.Random.nextLong(), by))
            DataChangeNotifier.notifyBackgroundsChanged(owner)
            reached++
        }
        if (all && reached == 0) throw BackgroundRefused(s.shared("background_error_launch_none"))
        return OperationResult.success(mapOf("backgrounds" to reached))
    }

    private suspend fun stop(owner: String, name: String): OperationResult {
        val loaded = Backgrounds.settle(context, owner, now()) ?: throw BackgroundRefused(s.shared("background_error_none").format(owner))
        if (loaded.state.runs.none { it.program.name == name }) throw BackgroundRefused(s.shared("background_error_not_running").format(name))
        Backgrounds.putState(context, loaded, loaded.runs.stop(loaded.state, name, now()))
        DataChangeNotifier.notifyBackgroundsChanged(owner)
        return OperationResult.success()
    }

    private suspend fun keep(owner: String, name: String, `as`: String?): OperationResult {
        val loaded = Backgrounds.settle(context, owner, now()) ?: throw BackgroundRefused(s.shared("background_error_none").format(owner))
        val run = loaded.state.runs.firstOrNull { it.program.name == name && it.program.transient }
            ?: throw BackgroundRefused(s.shared("background_error_not_passenger").format(name))
        val kept = `as` ?: name
        if (loaded.background.programs.any { it.name == kept }) throw BackgroundRefused(s.shared("background_error_keep_taken").format(kept))
        val program = run.program.copy(name = kept, transient = false)
        val background = loaded.background.copy(programs = loaded.background.programs + program)
        Writes(context).putBackground(BackgroundEntity(owner, BackgroundJson.write(background).toString(), now()))
        Backgrounds.changed(owner)
        val reloaded = Backgrounds.load(context, owner)!!
        Backgrounds.putState(context, reloaded, reloaded.state.copy(runs = reloaded.state.runs.map { if (it == run) it.copy(program = program) else it }))
        DataChangeNotifier.notifyBackgroundsChanged(owner)
        return OperationResult.success(mapOf("name" to kept))
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "launch" -> s.shared("background_verbalize_launch").format(params.optString("name").ifBlank { params.optJSONObject("program")?.optString("name").orEmpty() })
            "stop" -> s.shared("background_verbalize_stop").format(params.optString("name"))
            "set_base" -> s.shared("background_verbalize_base")
            "import" -> s.shared("background_verbalize_import")
            "keep" -> s.shared("background_verbalize_keep").format(params.optString("name"))
            else -> s.shared("background_verbalize_set")
        }
    }

    companion object {
        /** The owner a command names to reach every background. */
        const val ALL = "all"
    }
}

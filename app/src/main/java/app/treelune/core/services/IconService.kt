package app.treelune.core.services

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.icons.Icons
import app.treelune.core.strings.Strings
import org.json.JSONArray
import org.json.JSONObject

/**
 * The icon vocabulary, as the AI queries it through the ICONS command, and its packs, which the
 * user manages in Settings › Icons (docs/reference.md, « Icons »).
 *
 * - overview: how many icons there are, the packs with their size, the categories with theirs,
 *   and how many results a search returns at most. No icon is listed: that is what a search is for.
 * - search: the best icons for `categories` and/or `query`, both lists, within `pack` when given
 *   (an id, `lucide` for the built-in one), with the total and its spread by category and by
 *   pack, so a search too wide to list says where to narrow it.
 * - packs: each pack, Lucide first: its id, name, credit, count, restyle and pixel grid.
 * - import_pack: a pack made of `uris` (a .zip, or SVGs chosen together), named `name` when its
 *   pack.json does not; an id the app has refused unless `replace`, the refusal giving it
 *   (`existing_pack`). Says each file refused.
 * - rename_pack, set_restyle, add_icons, remove_icon, delete_pack: a pack changed by hand.
 * - uses: what employs `icon_name`, or any icon of `pack_id`, by kind and name: what a deletion
 *   says first.
 *
 * The search is IconIndex's, the one the icon picker runs: the same words find the same icons
 * for the user and for the model.
 */
class IconService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        return when (operation) {
            "overview" -> overview()
            "search" -> search(params)
            "packs" -> OperationResult.success(mapOf("packs" to Icons.index(context).packs.map { packMap(it) }))
            "import_pack" -> importPack(params)
            "rename_pack" -> write { Icons.packs(context).rename(packId(params), params.getString("name")) { s.shared(it) }; emptyMap() }
            "set_restyle" -> write { Icons.packs(context).setRestyle(packId(params), params.getBoolean("restyle")) { s.shared(it) }; emptyMap() }
            "add_icons" -> write { mapOf("refused" to Icons.packs(context).addIcons(packId(params), read(params)) { s.shared(it) }.map { refusalMap(it) }) }
            "remove_icon" -> {
                val name = params.getString("icon_name")
                write { Icons.packs(context).removeIcon(name.substringBefore('/'), name.substringAfter('/')) { s.shared(it) }; emptyMap() }
            }
            "delete_pack" -> write { Icons.packs(context).delete(packId(params)); emptyMap() }
            "uses" -> uses(params)
            else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
    }

    private fun overview(): OperationResult {
        val index = Icons.index(context)
        return OperationResult.success(mapOf(
            "total" to index.icons.size,
            "packs" to index.packs.map { mapOf("id" to it.id, "name" to it.name, "count" to it.count) },
            "categories" to index.categories.map { mapOf("id" to it.id, "count" to it.count) },
            "max_results" to MAX_RESULTS
        ))
    }

    private fun search(params: JSONObject): OperationResult {
        val categories = stringList(params, "categories")
            ?: return OperationResult.error(s.shared("service_error_icons_param_not_list").format("categories"))
        val query = stringList(params, "query")
            ?: return OperationResult.error(s.shared("service_error_icons_param_not_list").format("query"))

        val index = Icons.index(context)
        categories.firstOrNull { !index.isCategory(it) }?.let {
            return OperationResult.error(s.shared("service_error_icons_unknown_category").format(it))
        }
        val pack = params.optString("pack").takeIf { it.isNotEmpty() }
        if (pack != null && index.packs.none { it.id == pack }) return OperationResult.error(s.shared("icon_pack_error_unknown").format(pack))

        val result = index.search(query, categories, MAX_RESULTS, listOfNotNull(pack))
        return OperationResult.success(mapOf(
            "total" to result.total,
            "truncated" to result.truncated,
            "icons" to result.matches.map { mapOf("name" to it.name, "tags" to it.tags) },
            "count_by_category" to result.countByCategory,
            "count_by_pack" to result.countByPack
        ))
    }

    private fun packMap(pack: app.treelune.core.icons.IconIndex.Pack): Map<String, Any> = buildMap {
        put("id", pack.id); put("name", pack.name); put("credit", pack.credit); put("count", pack.count); put("restyle", pack.restyle)
        pack.pixel?.let { put("pixel", it) }
    }

    private fun refusalMap(refusal: app.treelune.core.icons.IconPacks.Refusal) = mapOf("file" to refusal.file, "reason" to refusal.reason)

    private fun packId(params: JSONObject): String = params.getString("pack_id")

    /**
     * The files of `uris`, as text by name: a .zip opened, an SVG as it is. Read through the
     * content resolver, which the picker granted.
     */
    private fun read(params: JSONObject): Map<String, String> {
        val uris = params.getJSONArray("uris")
        val out = linkedMapOf<String, String>()
        for (i in 0 until uris.length()) {
            val uri = android.net.Uri.parse(uris.getString(i))
            val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment.orEmpty()
            val stream = context.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException(s.shared("icon_pack_error_read").format(name))
            stream.use {
                if (name.endsWith(".zip", ignoreCase = true)) out += app.treelune.core.icons.IconPacks.unzip(it)
                else out[name] = it.readBytes().toString(Charsets.UTF_8)
            }
        }
        return out
    }

    private fun importPack(params: JSONObject): OperationResult = try {
        val imported = Icons.packs(context).import(read(params), params.optString("name").takeIf { it.isNotBlank() }, params.optBoolean("replace")) { s.shared(it) }
        Icons.changed()
        OperationResult.success(mapOf("pack" to packMap(imported.pack), "refused" to imported.refused.map { refusalMap(it) }))
    } catch (e: app.treelune.core.icons.IconPacks.Exists) {
        OperationResult.error(e.message ?: s.shared("message_validation_error_simple"), mapOf("existing_pack" to e.id))
    } catch (e: IllegalArgumentException) {
        OperationResult.error(e.message ?: s.shared("message_validation_error_simple"))
    } catch (e: java.io.IOException) {
        OperationResult.error(e.message ?: s.shared("message_validation_error_simple"))
    }

    /** A change of a pack, then the vocabulary read again; what [change] gives is returned. */
    private fun write(change: () -> Map<String, Any>): OperationResult = try {
        val data = change()
        Icons.changed()
        OperationResult.success(data)
    } catch (e: IllegalArgumentException) {
        OperationResult.error(e.message ?: s.shared("message_validation_error_simple"))
    } catch (e: org.json.JSONException) {
        OperationResult.error(e.message ?: s.shared("message_validation_error_simple"))
    }

    /**
     * What employs the icon `icon_name`, or any icon of `pack_id`: the zones, tools, variables,
     * readouts, Tasks, routines and identities that name it, by kind, each by its name. A tool
     * names it under any key of its config that says an icon (its icon, a kind's, a box's).
     */
    private suspend fun uses(params: JSONObject): OperationResult {
        val icon = params.optString("icon_name").takeIf { it.isNotEmpty() }
        val pack = params.optString("pack_id").takeIf { it.isNotEmpty() }
        fun names(value: String?): Boolean = value != null && (value == icon || (pack != null && value.startsWith("$pack/")))
        val database = app.treelune.core.database.AppDatabase.getDatabase(context)
        // A tool's config names an icon under a key that says so, as a whole JSON string: a name
        // such as « calendar » may be any other value there
        val alternatives = listOfNotNull(pack?.let { Regex.escape("$it/") + "[^\"]+" }, icon?.let { Regex.escape(it) })
        val named = Regex("\"icon(?:_name)?\"\\s*:\\s*\"(" + alternatives.joinToString("|") + ")\"")
        return OperationResult.success(mapOf(
            "zones" to database.zoneDao().getAllZones().filter { names(it.icon_name) }.map { it.name },
            "tools" to database.toolInstanceDao().getAllToolInstances().filter { alternatives.isNotEmpty() && named.containsMatchIn(it.config_json) }
                .map { JSONObject(it.config_json).optString("name") },
            "variables" to database.variableDao().getAll().filter { names(it.iconName) }.map { it.label },
            "readouts" to database.readoutDao().getAll().filter { names(it.iconName) }.map { it.name },
            "tasks" to database.taskDao().getAll().filter { names(it.iconName) }.map { it.name },
            "routines" to database.aiDao().getAllRoutines().filter { names(it.iconName) }.map { it.name },
            "identities" to database.identityDao().getAll().filter { names(it.iconName) }.map { it.name }
        ))
    }

    /** The list under [key]: empty when absent, null when present but not a list of strings. */
    private fun stringList(params: JSONObject, key: String): List<String>? {
        if (!params.has(key)) return emptyList()
        val array = params.opt(key) as? JSONArray ?: return null
        return (0 until array.length()).map { array.opt(it) as? String ?: return null }
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "overview" -> s.shared("action_verbalize_icons_overview")
            "search" -> s.shared("action_verbalize_icons_search")
            "packs", "uses" -> s.shared("action_verbalize_icon_packs_read")
            "import_pack", "rename_pack", "set_restyle", "add_icons", "remove_icon", "delete_pack" -> s.shared("action_verbalize_icon_packs_write")
            else -> s.shared("action_verbalize_unknown")
        }
    }

    companion object {
        /** Results one search returns at most. */
        const val MAX_RESULTS = 30
    }
}

package app.treelune.core.versioning

import org.json.JSONObject

/**
 * Brings a Schema's config to its v133 form: a box's `fold` is `folded` or `open`, the app never
 * folding a box for the schema to fit (docs/design/path-folding.md). A box's `fit`, folded by the
 * app only for the schema to fit, is taken out: the box is then open, the default.
 *
 * Shared by the database migration, the backup import and the history's copies.
 */
object SchemaFoldAtV133 {

    private const val TOOLTYPE = "schema"
    private const val NODES = "nodes"
    private const val FOLD = "fold"
    private const val FIT = "fit"

    /** A tool's [config] as it stands at v133, null when nothing in it changes. */
    fun toolConfig(tooltype: String, config: String): String? {
        if (tooltype != TOOLTYPE) return null
        val json = JSONObject(config)
        val nodes = json.optJSONArray(NODES) ?: return null
        var changed = false
        for (i in 0 until nodes.length()) {
            val node = nodes.optJSONObject(i) ?: continue
            if (node.optString(FOLD) != FIT) continue
            node.remove(FOLD)
            changed = true
        }
        return if (changed) json.toString() else null
    }

    /** A copy the history keeps of a tool's row (column -> value), as it stands at v133. */
    fun historyCopy(copy: JSONObject): JSONObject {
        copy.optString("config_json").takeIf { it.isNotEmpty() }?.let { config ->
            toolConfig(copy.optString("tooltype"), config)?.let { copy.put("config_json", it) }
        }
        return copy
    }

    /** Rewrites the backup document's tools in place. */
    fun backup(data: JSONObject) {
        data.optJSONArray("tool_instances")?.let { instances ->
            for (i in 0 until instances.length()) {
                val instance = instances.getJSONObject(i)
                toolConfig(instance.getString("tooltype"), instance.getString("config_json"))?.let { instance.put("config_json", it) }
            }
        }
    }
}

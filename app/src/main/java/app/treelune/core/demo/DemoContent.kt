package app.treelune.core.demo

import org.json.JSONArray
import org.json.JSONObject

/**
 * The demo as the app ships it: `assets/demo/structure.json` holds the
 * parameters of the operations that build it — identities, zones, tools, variables, events, APIs, Tasks, routines — under ids the app gives
 * and with no text of its own: a string written `@key` is a text, given by
 * `assets/demo/texts-<lang>.json` in the phone's language. Pure: the service reads the files and
 * hands them here, and runs what comes back through the services.
 *
 * A zone, or any tile of one, may carry its place in its grid section beside its parameters, as
 * `grid_x` and `grid_y`, and `hidden` when it stands in the section's hidden part; the installer
 * places them once everything is built, those without a place at the end of their section.
 *
 * @property group The name of the home screen's zone group the demo's zones stand in
 * @property identities The `identities.create` parameters of each identity, with `texts`, the
 *           `identities.update` parameters that write its voice, mind, portrait and bagage, beside them
 * @property zones The `zones.create` parameters of each zone, with its place
 * @property tools The `tools.create` parameters of each tool, with its place, in the order they
 *           are created: a tool another one names comes before it
 * @property variables The `variables.create` parameters of each variable, in the order they are
 *           created: a variable another one names comes before it
 * @property routines The `routines.create` parameters of each routine, with `seed`, the
 *           text of its seed session's message, beside them
 * @property events The `events.create` parameters of each event
 * @property apis The `apis.create` parameters of each API
 * @property tasks The `tasks.create` parameters of each Task
 * @property readouts The `readouts.create` parameters of each readout
 */
class DemoContent(
    val group: String,
    val identities: List<JSONObject>,
    val zones: List<JSONObject>,
    val tools: List<JSONObject>,
    val variables: List<JSONObject>,
    val routines: List<JSONObject>,
    val events: List<JSONObject> = emptyList(),
    val apis: List<JSONObject> = emptyList(),
    val tasks: List<JSONObject> = emptyList(),
    val readouts: List<JSONObject> = emptyList()
) {

    /** What stands on the zones' pages, in the order each is created. */
    val tiles: List<JSONObject> get() = tools + variables + tasks + readouts + routines

    companion object {

        /** What every id the demo writes starts with, and how a reinstall finds what to remove. */
        const val PREFIX = "demo-"

        /** What every variable name of the demo ends with: a variable's name is unique in the app. */
        const val VARIABLE_SUFFIX = "_demo"

        /** The keys of a tile's place, which are no parameter of its create. */
        val PLACE = listOf("grid_x", "grid_y", "hidden")

        /** On a tile that stands in its section's hidden part: what works behind the page. */
        const val HIDDEN = "hidden"

        /** The group of a zone [item] stands in, a tool's in its config; null for none. */
        fun groupOf(item: JSONObject): String? = (item.optJSONObject("config")?.takeIf { item.has("tooltype") } ?: item).optString("group").takeIf { it.isNotEmpty() }

        /** The key of an image shipped in assets/demo/images, by its file's name, in an entry's IMAGE field. */
        const val IMAGE = "demo_image"

        /**
         * The demo read from [structure], its texts given by [texts].
         *
         * @throws IllegalStateException when a text key has no text, an id lacks the prefix or a
         *         variable's name the suffix: a demo half named is not installed
         */
        fun read(structure: JSONObject, texts: JSONObject): DemoContent {
            val resolved = resolve(structure, texts) as JSONObject
            fun list(key: String) = resolved.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
            val zones = list("zones")
            val tools = list("tools")
            val variables = list("variables")
            val routines = list("routines")
            val identities = list("identities")
            val events = list("events")
            val apis = list("apis")
            val tasks = list("tasks")
            val readouts = list("readouts")
            ((identities + zones + tools + variables + routines + events + apis + tasks + readouts).map { it.getString("id") } + routines.map { it.getString("seed_session_id") }).forEach { id ->
                check(id.startsWith(PREFIX)) { "Demo id '$id' lacks the prefix $PREFIX" }
            }
            variables.forEach { variable ->
                val name = variable.getString("name")
                check(name.endsWith(VARIABLE_SUFFIX)) { "Demo variable '$name' lacks the suffix $VARIABLE_SUFFIX" }
            }
            return DemoContent(resolved.getString("zone_group"), identities, zones, tools, variables, routines, events, apis, tasks, readouts)
        }

        /**
         * [value] with each string `@key` replaced by the text of key, and each `{"@": key, "args": […]}`
         * by that text with its values put in (`%1$s`…), themselves resolved first, at any depth; a key
         * `@key` too, the name of a variable's term.
         *
         * @throws IllegalStateException when a key has no text
         */
        fun resolve(value: Any?, texts: JSONObject): Any? = when (value) {
            is JSONObject -> if (value.has("@")) {
                val args = value.optJSONArray("args")?.let { a -> (0 until a.length()).map { resolve(a.get(it), texts).toString() } } ?: emptyList()
                text(value.getString("@"), texts).format(*args.toTypedArray())
            } else JSONObject().also { out -> value.keys().forEach { out.put(resolve(it, texts) as String, resolve(value.get(it), texts)) } }
            is JSONArray -> JSONArray().also { out -> (0 until value.length()).forEach { out.put(resolve(value.get(it), texts)) } }
            is String -> if (value.startsWith("@")) text(value.substring(1), texts) else value
            else -> value
        }

        private fun text(key: String, texts: JSONObject): String =
            texts.optString(key).takeIf { it.isNotEmpty() } ?: error("Demo text '$key' missing")

        /**
         * [value] with each `{"demo_image": "tomato.jpg"}` replaced by the id [prepare] gives that
         * image once prepared for an entry, at any depth.
         */
        suspend fun pictured(value: Any?, prepare: suspend (String) -> String): Any? = when (value) {
            is JSONObject -> if (value.has(IMAGE)) prepare(value.getString(IMAGE))
                else JSONObject().also { out -> value.keys().forEach { out.put(it, pictured(value.get(it), prepare)) } }
            is JSONArray -> JSONArray().also { out -> (0 until value.length()).forEach { out.put(pictured(value.get(it), prepare)) } }
            else -> value
        }

        /** Whether the config of the tool [item] names a variable, which is then created before it: a term `{"variable": …}`, or a designation `{"kind": "VARIABLE", …}` (a Schema's box). */
        fun namesVariable(item: JSONObject): Boolean = hasVariable(item.getJSONObject("config"))

        private fun hasVariable(value: Any?): Boolean = when (value) {
            is JSONObject -> value.has("variable") || value.optString("kind") == "VARIABLE" || value.keys().asSequence().any { hasVariable(value.get(it)) }
            is JSONArray -> (0 until value.length()).any { hasVariable(value.get(it)) }
            else -> false
        }

        /** The tools among [entries], the demo's entries by tool, that hold an entry the config of one of [tools] names (a shortcut's card). */
        fun namedEntries(tools: List<JSONObject>, entries: Map<String, List<JSONObject>>): Set<String> {
            val named = mutableSetOf<String>()
            fun walk(value: Any?) {
                when (value) {
                    is JSONObject -> {
                        if (value.optString("kind") == "ENTRY") named += value.optString("id")
                        value.keys().forEach { walk(value.get(it)) }
                    }
                    is JSONArray -> (0 until value.length()).forEach { walk(value.get(it)) }
                }
            }
            tools.forEach { walk(it.getJSONObject("config")) }
            return entries.filterValues { list -> list.any { it.getString("id") in named } }.keys
        }

        /** [item] without its place: the parameters of its create. */
        fun paramsOf(item: JSONObject): JSONObject =
            JSONObject(item.toString()).apply { PLACE.forEach { remove(it) } }
    }
}

package app.treelune.core.fields.settings

import app.treelune.core.utils.JsonNulls
import org.json.JSONArray
import org.json.JSONObject

/**
 * Parts of a config written alone, each by where it stands (docs/DATA.md, « Settings »): the rest
 * is left as it is, so that a long config is never sent back whole to change a word of it; what
 * comes out is then checked as a whole config is.
 *
 * Their stored form, `changes` of a tool's update, is a list applied in its order, all or none:
 * each a `path`, the names met going down the config, an element of a list named by its
 * [identity], never by its rank; and one of `value`, what stands there from now on, `add`, one more element
 * of the list that stands there, last or `before` another, `remove` true. Nothing is taken out by
 * being left out, and a path that leads nowhere is refused with what there is.
 */
object ConfigChanges {

    const val PATH = "path"
    const val VALUE = "value"
    const val ADD = "add"
    const val BEFORE = "before"
    const val REMOVE = "remove"

    /** What names an element of a list: the first of these it holds. */
    private val IDENTITIES = listOf("id", "key", "name")

    /** The config changed, or why it is not. */
    sealed interface Applied {
        /** @property places Where what each change wrote stands in [config], names and ranks; null for one that removes, or whose value a later one took out */
        data class Config(val config: JSONObject, val places: List<List<Any>?>) : Applied
        data class Refused(val message: String) : Applied
    }

    /** What stands at a path, or why nothing does. */
    sealed interface Found {
        data class Value(val value: Any) : Found
        data class Refused(val message: String) : Found
    }

    /** The name and the value of what designates [element] in its list; null when nothing does. */
    fun identity(element: Any?): Pair<String, String>? = (element as? JSONObject)?.let { held ->
        IDENTITIES.firstNotNullOfOrNull { name -> (held.opt(name) as? String)?.takeIf { it.isNotEmpty() }?.let { name to it } }
    }

    private class Refusal(message: String) : Exception(message)

    /** Where a change wrote: the object and its key, or the list and the element. */
    private class Written(val container: Any, val key: String?, val element: Any?)

    /** [config] with [changes] applied; [shared] gives the app's texts by their key. */
    fun apply(config: JSONObject, changes: JSONArray, shared: (String) -> String): Applied = try {
        val next = JSONObject(config.toString())
        if (changes.length() == 0) throw Refusal(shared("service_error_config_change_form").format("[]"))
        val written = (0 until changes.length()).map { one(next, changes.opt(it), shared) }
        Applied.Config(next, written.map { it?.let { place(next, it) } })
    } catch (e: Refusal) {
        Applied.Refused(e.message!!)
    }

    /** What stands at [path] in [config]. */
    fun find(config: JSONObject, path: JSONArray, shared: (String) -> String): Found = try {
        Found.Value(down(config, steps(path) ?: throw Refusal(shared("service_error_config_change_form").format(path.toString())), shared))
    } catch (e: Refusal) {
        Found.Refused(e.message!!)
    }

    /** What stands in [config] at [place], names and ranks as [Applied.Config.places] gives them; null when nothing does. */
    fun at(config: JSONObject, place: List<Any>): Any? = place.fold(config as Any?) { node, step ->
        when {
            node is JSONObject && step is String -> node.opt(step)
            node is JSONArray && step is Int -> node.opt(step)
            else -> null
        }
    }

    /**
     * The paths of [node], which stands at [path], each with how many characters it holds and, for
     * an element, its name: what to read of a long config, a part shorter than [SHORT] being left whole.
     */
    fun outline(node: Any, path: List<String> = emptyList()): List<Map<String, Any>> {
        val children: List<Pair<String, Any>> = when (node) {
            is JSONObject -> node.keys().asSequence().map { it to node.get(it) }.toList()
            // An element nothing names, or that shares its name, is only reached with its list
            is JSONArray -> (0 until node.length()).mapNotNull { i -> identity(node.get(i))?.let { it.second to node.get(i) } }
                .let { named -> named.filter { (name, _) -> named.count { it.first == name } == 1 } }
            else -> emptyList()
        }
        return children.flatMap { (name, child) ->
            val here = path + name
            val size = child.toString().length
            val label = (child as? JSONObject)?.takeIf { node is JSONArray }?.let { it.opt("display_name") ?: it.opt("name") ?: it.opt("label") } as? String
            listOf(buildMap<String, Any> {
                put(PATH, here)
                label?.takeIf { it != name && it.isNotBlank() }?.let { put("name", it) }
                put("chars", size)
            }) + if (size < SHORT) emptyList() else outline(child, here)
        }
    }

    private fun steps(path: JSONArray?): List<String>? =
        path?.let { given -> (0 until given.length()).map { given.opt(it) as? String ?: return null } }?.takeIf { it.isNotEmpty() }

    private fun one(config: JSONObject, change: Any?, shared: (String) -> String): Written? {
        fun form(): Nothing = throw Refusal(shared("service_error_config_change_form").format(change.toString()))
        val given = change as? JSONObject ?: form()
        val path = steps(given.optJSONArray(PATH)) ?: form()
        val asked = listOf(VALUE, ADD, REMOVE).filter { given.has(it) }.singleOrNull() ?: form()
        if (given.isNull(asked) || (asked == REMOVE && given.opt(REMOVE) != true) || (asked != ADD && given.has(BEFORE))) form()
        val holder = down(config, path.dropLast(1), shared)
        val last = path.last()
        if (asked == ADD) {
            // A list not written yet starts with this element
            if (holder is JSONObject && (!holder.has(last) || holder.isNull(last))) holder.put(last, JSONArray())
            val list = down(config, path, shared) as? JSONArray ?: throw Refusal(shared("service_error_config_change_list").format(said(path)))
            val value = copy(given.get(ADD))
            val at = if (given.has(BEFORE)) rank(list, given.opt(BEFORE) as? String ?: form(), path, shared) else list.length()
            rewrite(list, elements(list).apply { add(at, value) })
            return Written(list, null, value)
        }
        if (holder is JSONArray) {
            val at = rank(holder, last, path.dropLast(1), shared)
            if (asked == REMOVE) {
                rewrite(holder, elements(holder).apply { removeAt(at) })
                return null
            }
            val value = copy(given.get(VALUE))
            // An element given without what names it keeps it
            identity(holder.get(at))?.let { (name, id) -> (value as? JSONObject)?.let { if (!it.has(name)) it.put(name, id) } }
            holder.put(at, value)
            return Written(holder, null, value)
        }
        if (holder !is JSONObject) throw nowhere(path, last, emptyList(), shared)
        if (asked == REMOVE) {
            if (!holder.has(last)) throw nowhere(path.dropLast(1), last, holder.keys().asSequence().toList(), shared)
            holder.remove(last)
            return null
        }
        holder.put(last, copy(given.get(VALUE)))
        return Written(holder, last, null)
    }

    /** What stands at [path], going down from [config]. */
    private fun down(config: JSONObject, path: List<String>, shared: (String) -> String): Any {
        var node: Any = config
        path.forEachIndexed { i, step ->
            val above = path.take(i)
            node = when (val held = node) {
                is JSONObject -> held.opt(step).takeIf { it != null && it != JSONObject.NULL } ?: throw nowhere(above, step, held.keys().asSequence().toList(), shared)
                is JSONArray -> held.get(rank(held, step, above, shared))
                else -> throw nowhere(above, step, emptyList(), shared)
            }
        }
        return node
    }

    /** The rank in [list], which stands at [path], of the one element [name] designates. */
    private fun rank(list: JSONArray, name: String, path: List<String>, shared: (String) -> String): Int {
        val names = elements(list).map { identity(it)?.second }
        if (names.isNotEmpty() && names.all { it == null }) throw Refusal(shared("service_error_config_change_unnamed").format(said(path)))
        val found = names.indices.filter { names[it] == name }
        if (found.size > 1) throw Refusal(shared("service_error_config_change_several").format(said(path), name))
        return found.singleOrNull() ?: throw nowhere(path, name, names.filterNotNull(), shared)
    }

    private fun nowhere(path: List<String>, step: String, there: List<String>, shared: (String) -> String) =
        Refusal(shared("service_error_config_change_path").format(step, said(path), there.joinToString(", ").ifEmpty { "-" }))

    private fun said(path: List<String>): String = JSONArray(path).toString()

    private fun copy(value: Any): Any = when (value) {
        is JSONObject -> JsonNulls.withoutNullKeys(value)
        is JSONArray -> JSONArray(value.toString())
        else -> value
    }

    private fun elements(list: JSONArray): MutableList<Any> = (0 until list.length()).map { list.get(it) }.toMutableList()

    /** [list] made of [elements], the same list for whoever holds it. */
    private fun rewrite(list: JSONArray, elements: List<Any>) {
        while (list.length() > 0) list.remove(list.length() - 1)
        elements.forEach { list.put(it) }
    }

    /** Where [written] stands in [config] once every change is applied; null when a later one took it out. */
    private fun place(config: JSONObject, written: Written): List<Any>? {
        fun search(node: Any, path: List<Any>): List<Any>? {
            if (node === written.container) return when {
                node is JSONObject -> written.key?.takeIf { node.has(it) }?.let { path + it }
                // An object is found as itself, a plain value by what it is, the last of its equals
                else -> elements(node as JSONArray).indexOfLast { if (written.element is JSONObject) it === written.element else it.toString() == written.element.toString() }
                    .takeIf { it >= 0 }?.let { path + it }
            }
            return when (node) {
                is JSONObject -> node.keys().asSequence().firstNotNullOfOrNull { search(node.get(it), path + it) }
                is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { search(node.get(it), path + it) }
                else -> null
            }
        }
        return search(config, emptyList())
    }

    /** Under how many characters a part of an outline is not told in its own parts. */
    private const val SHORT = 400
}

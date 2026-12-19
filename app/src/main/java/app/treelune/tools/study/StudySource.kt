package app.treelune.tools.study

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.EntrySort
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.OptionValues
import app.treelune.core.fields.ToolFields
import app.treelune.core.reading.FieldReading
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * What a Study tool's cards are made of, read through tool_data.get: the lines of its source, as it
 * filters, orders and counts them, or its own entries, the questions written in it; in the order
 * its new cards come, the order added by default.
 *
 * @property name The tool they are read in
 * @property fields Its fields, by path
 * @property entries The entries read, by id, as tool_data gives them
 */
class StudySource(
    val name: String,
    val fields: Map<String, FieldDefinition>,
    val things: List<StudyDue.Thing>,
    val entries: Map<String, Map<String, Any?>>
) {
    /** The values of [path] present among what is studied, in the order its tiles stand. */
    fun valuesOf(path: String): List<String> =
        OptionValues.ordered(fields.getValue(path), things.flatMap { it.values[path].orEmpty() }.toSet())

    /** The values of [paths] in the line [id], in their order. */
    fun values(id: String, paths: List<String>): List<Pair<String, Any?>> {
        val entry = entries[id] ?: return emptyList()
        return paths.map { it to FieldReading.valueAt(entry, it) }
    }

    /** The questions written in the entry [id]. */
    fun data(id: String): JSONObject? = (entries[id]?.get("data") as? Map<*, *>)?.let { data ->
        JsonUtils.toJSONObject(data.entries.associate { it.key.toString() to it.value })
    }

    companion object {
        /**
         * What the tool [toolId] studies, its source's filters resolved at [now].
         *
         * @throws IllegalStateException when it cannot be read, or lacks a field the config names,
         *   the error naming it: never a card left blank
         */
        suspend fun read(context: Context, toolId: String, deck: StudyDeck, now: Long): StudySource {
            val s = Strings.`for`(tool = "study", context = context)
            val coordinator = Coordinator(context)
            val readId = if (deck.readsLines) deck.sourceId else toolId
            val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to readId))
            val name = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("name") as? String)
                ?: throw IllegalStateException(s.tool("error_source_gone"))
            val fields = ToolFields.filterable(readId, context, s)
            deck.refusedField({ fields[it]?.type }, name, s::tool)?.let { throw IllegalStateException(it) }
            val result = coordinator.processUserAction("tool_data.get", buildMap {
                put("tool_instance_id", readId)
                deck.source?.let { source ->
                    put("filters", JsonUtils.toList(source.storedFilters(fields, TimeResolver.at(now)) { s.shared(it) }))
                    // Its order and its count choose the lines kept; the lines then go in the order of the new cards
                    putAll(source.orderParams())
                }
            })
            if (!result.isSuccess) throw IllegalStateException(result.error ?: s.shared("service_error_operation_failed"))
            @Suppress("UNCHECKED_CAST")
            val added = (result.data?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<String, Any?>>()
                .sortedWith(compareBy({ (it["created_at"] as Number).toLong() }, { it["id"] as String }))
            val entries = EntrySort.ordered(added, deck.newOrder, fields, TimeResolver.at(now))
            val things = entries.map { entry ->
                StudyDue.Thing(
                    id = entry["id"] as String,
                    values = deck.filterFields.associateWith { OptionValues.of(FieldReading.valueAt(entry, it)).toSet() },
                    asks = if (deck.readsLines) deck.directions.filter { d -> d.front.firstOrNull()?.let { FieldReading.valueAt(entry, it) } != null }.map { it.key }
                        else StudyQuestions.items(JsonUtils.toJSONObject((entry["data"] as Map<*, *>).entries.associate { it.key.toString() to it.value })).map { it.id }
                )
            }
            return StudySource(name, fields, things, entries.associateBy { it["id"] as String })
        }
    }
}

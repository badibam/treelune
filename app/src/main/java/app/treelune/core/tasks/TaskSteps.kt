package app.treelune.core.tasks

import android.content.Context
import app.treelune.core.apis.ApiSettings
import app.treelune.core.database.AppDatabase
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.json
import app.treelune.core.strings.StringsContext
import app.treelune.core.terms.Term
import app.treelune.core.tools.ToolOperations
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.fields.settings.SettingNode
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Task's steps (docs/CORE.md, « Tasks »), stored as a list, each an object naming its kind:
 *
 * - `call_api`: `api_id`, `inputs` (by the API's input name, an input each); an input of type list
 *   is filled by entries, `{"selection": {"target", "period", "filters", "fields"}}` (an Entry
 *   selection of a tool, its fields kept, `id` the entry's own): read in the order they happened
 *   (their date, or their creation for a tool whose entries have none),
 *   one field kept gives its values, several give an object per entry, each by the last part of
 *   its path (`extra.element` as `element`), an entry designated by its id.
 * - `create_entry`: `tool_instance_id`, `values` (by the field's path: `name`, `timestamp`, `data.x`, `extra.x`);
 *   `existing`, `{"field", "then"}`: when an entry of the tool already holds, in that field (one
 *   of the values), the value the step writes there, `skip` leaves it as it is and `update`
 *   changes it with the values; the step gives that entry. Without it, an entry is always created.
 * - `update_entry`, and `create_entry` changing an entry already there: `append`, the paths of
 *   text fields among the values whose value is added on a line of its own after what the field
 *   holds, rather than put in its place.
 * - `update_entry`: `tool_instance_id`, `entry` (an input giving an entry), `values` as above
 * - `tool_operation`: `tool_instance_id`, `operation` (one the tool type declares), `params` (by name)
 * - `run_routine`: `routine_id`, `blocks` (what joins its run's message: StepBlocks)
 * - `emit_event`: `event_id`, `inputs` (by the value's name the event declares, every one given)
 * - `assemble`: `object`, keys the user names each holding a text, a pointer, an entry, a value, an
 *   identity or more keys (StepObject); it writes nothing and gives the object made, `object`, of type object
 * - `background`: `owner` (a background's owner, `zone:<id>`…, or `all`), `action` (`launch` or
 *   `stop`), `name` (a program kept, to launch or stop) or `program` (one written on the moment, a
 *   passenger named by its `name` or else by the Task's): docs/BACKGROUNDS.md
 *
 * Any of them may hold `when`, conditions on its inputs that all hold for it to run (StepConditions),
 * and `for_each`, an input giving a list an earlier API answered (`{"result": {"step", "value"}}`):
 * the step is then made once per element, its inputs and conditions reading the element's fields
 * as `{"item": {"field": "pt"}}` — or the entries of a tool (`{"selection": …}`, in its order and
 * its count), each read by its fields' paths, the computed ones too (`{"item": {"field":
 * "computed.age"}}`), and by `id` as the entry itself —, all its writes one step of the history, undone whole when one
 * element fails; what it gives is read by no step after it.
 *
 * An input is a Term (`{"constant"}`, `{"variable"}`, `{"reading"}`, and, where a number, a scale, a
 * duration, a date, a time or a choice goes, `{"draw"}`, drawn at random at each run, FieldDraw), or what an earlier step gave:
 * `{"result": {"step": 0, "value": "temperature"}}` for a value of an API's answer,
 * `{"result": {"step": 1}}` for the entry a step created; or what a trigger gave the run
 * (Triggers): `{"received": {}}` for the entry written, `{"received": {"field": "data.x"}}` for
 * one of its fields, read as the entry is when the step runs, `{"received": {"value": "fiche"}}`
 * for a value the event emitted carried, and, when that value is an entry, one of its fields by a
 * path after its name, `{"received": {"value": "fiche.data.person"}}`, read as the entry is then. An entry given as a constant is a
 * Reference (`{"kind": "ENTRY", "id"}`). An instant may also be a time of day placed in the app's
 * day of another, by the rule of TimePoint.DayTime, as a formula's `day_at()` places it:
 * `{"day_at": {"time": <input>, "from": <input>, "offset": -1}}`, the time any input giving a time
 * of day (a questionnaire's answer, a variable's Time value, `{"constant": "18:00"}`), `from` any
 * input giving an instant (`{"received": {"field": "state.planned_at"}}`), `offset` a whole number
 * of days away from its day, 0 when absent.
 */
object TaskSteps {

    const val CALL_API = "call_api"
    const val CREATE_ENTRY = "create_entry"
    const val UPDATE_ENTRY = "update_entry"
    const val TOOL_OPERATION = "tool_operation"
    const val RUN_ROUTINE = "run_routine"
    const val EMIT_EVENT = "emit_event"
    const val ASSEMBLE = "assemble"
    const val BACKGROUND = "background"

    val KINDS = listOf(CALL_API, CREATE_ENTRY, UPDATE_ENTRY, TOOL_OPERATION, RUN_ROUTINE, EMIT_EVENT, ASSEMBLE, BACKGROUND)

    /** A background step's keys: whose background, launch or stop, a program kept by its name or one written. */
    const val OWNER = "owner"
    const val ACTION = "action"
    const val LAUNCH = "launch"
    const val NAME = "name"
    const val PROGRAM = "program"

    const val KIND = "kind"
    const val API_ID = "api_id"
    const val INPUTS = "inputs"
    const val TOOL_INSTANCE_ID = "tool_instance_id"
    const val VALUES = "values"
    const val ENTRY = "entry"
    const val OPERATION = "operation"
    const val PARAMS = "params"
    const val ROUTINE_ID = "routine_id"
    const val EVENT_ID = "event_id"

    const val RESULT = "result"
    const val STEP = "step"
    const val VALUE = "value"
    const val RECEIVED = "received"
    const val FIELD = "field"
    const val FOR_EACH = "for_each"
    const val EXISTING = "existing"
    const val THEN = "then"
    const val SKIP = "skip"
    const val UPDATE = "update"
    /** The run ends there, done: what a step does once per entry received */
    const val STOP = "stop"
    const val APPEND = "append"
    /** The types of field a step may add to rather than replace: a text by a line, files by the files after */
    val APPENDED = setOf(app.treelune.core.fields.FieldType.TEXT, app.treelune.core.fields.FieldType.FILE)
    const val SELECTION = "selection"
    const val DAY_AT = "day_at"
    const val TIME = "time"
    const val FROM = "from"
    const val OFFSET = "offset"

    /** The id of an entry, a field a selection read as a list keeps beside the tool's. */
    const val ENTRY_ID = "id"

    /** The key a field kept by a selection read as a list goes under: the last part of its path. */
    fun keyOf(path: String): String = path.substringAfterLast('.')
    const val ITEM = "item"

    /** The paths of an entry a step writes, beside its fields under data and extra. */
    private val WRITTEN_TOP = setOf("name", "timestamp")

    /**
     * [steps] with the step at [from] put at [to], what each step reads of another
     * (`{"result": {"step"}}`) following the step it reads to its new place.
     */
    fun moved(steps: JSONArray, from: Int, to: Int): JSONArray {
        val order = (0 until steps.length()).toMutableList().apply { add(to, removeAt(from)) }
        val placeOf = order.withIndex().associate { (place, old) -> old to place }
        return JSONArray(order.map { renumbered(steps.get(it), placeOf) })
    }

    /**
     * [steps] without the step at [index], what the steps after it read of another following the
     * step it reads one place up; what read the removed step is emptied, never left to read the
     * step that takes its place: its input is then empty, which the editor shows and saving refuses;
     * a step repeated for each element of its list keeps its `for_each`, on no step, which saving
     * refuses too, rather than being made once without a word.
     */
    fun removed(steps: JSONArray, index: Int): JSONArray {
        val placeOf = (0 until steps.length()).filter { it != index }.withIndex().associate { (place, old) -> old to place }
        return JSONArray((0 until steps.length()).filter { it != index }.map { renumbered(steps.get(it), placeOf) })
    }

    /**
     * [json] with each step it reads (`{"result": {"step": n}}`, at any depth) given its place in
     * [placeOf]; a read of a step [placeOf] does not hold is taken out, from its object or its list,
     * but for a `for_each`, kept on step -1.
     */
    private fun renumbered(json: Any?, placeOf: Map<Int, Int>): Any? = when (json) {
        is JSONObject -> JSONObject().also { copy ->
            for (key in json.keys()) {
                val value = json.get(key)
                if (value is JSONObject && readsGone(value, placeOf)) {
                    if (key == FOR_EACH) copy.put(key, JSONObject(value.toString()).apply { getJSONObject(RESULT).put(STEP, -1) })
                    continue
                }
                copy.put(key, renumbered(value, placeOf))
            }
            json.optJSONObject(RESULT)?.takeIf { it.has(STEP) }?.let { result ->
                copy.put(RESULT, JSONObject(result.toString()).put(STEP, placeOf.getValue(result.getInt(STEP))))
            }
        }
        is JSONArray -> JSONArray().also { copy ->
            for (i in 0 until json.length()) {
                val value = json.get(i)
                if (value is JSONObject && readsGone(value, placeOf)) continue
                copy.put(renumbered(value, placeOf))
            }
        }
        else -> json
    }

    /**
     * [steps] with the step at [index] replaced by [next]. When both make an object (`assemble`),
     * what the steps after it read of its keys (`{"result": {"step", "value": "<key>"}}`) follows
     * a key renamed in its place, and what read a key removed is emptied, as for a step removed:
     * the editor shows it, saving refuses it.
     */
    fun replaced(steps: JSONArray, index: Int, next: JSONObject): JSONArray {
        val before = steps.optJSONObject(index)
        val out = JSONArray(steps.toString()).put(index, next)
        if (before?.optString(KIND) != ASSEMBLE || next.optString(KIND) != ASSEMBLE) return out
        val old = before.optJSONObject(StepObject.OBJECT)?.keys()?.asSequence()?.toList().orEmpty()
        val now = next.optJSONObject(StepObject.OBJECT)?.keys()?.asSequence()?.toList().orEmpty()
        val gone = old.filter { it !in now }
        if (gone.isEmpty()) return out
        // One key gone and another standing in its place, as many keys: it was renamed
        val renamed = gone.singleOrNull()?.takeIf { old.size == now.size }?.let { mapOf(it to now[old.indexOf(it)]) }.orEmpty()
        val removed = gone.toSet() - renamed.keys
        for (later in index + 1 until out.length()) out.put(later, rekeyed(out.get(later), index, renamed, removed))
        return out
    }

    /**
     * [json] with each read of step [step]'s keys (at any depth) following [renamed]; a read of a
     * key [removed] taken out, from its object or its list, but for a `for_each`, kept on step -1.
     */
    private fun rekeyed(json: Any?, step: Int, renamed: Map<String, String>, removed: Set<String>): Any? = when (json) {
        is JSONObject -> JSONObject().also { copy ->
            for (key in json.keys()) {
                val value = json.get(key)
                if (value is JSONObject && readsKey(value, step, removed)) {
                    if (key == FOR_EACH) copy.put(key, JSONObject(value.toString()).apply { getJSONObject(RESULT).put(STEP, -1) })
                    continue
                }
                copy.put(key, rekeyed(value, step, renamed, removed))
            }
            json.optJSONObject(RESULT)?.takeIf { readsKey(json, step, renamed.keys) }?.let { result ->
                copy.put(RESULT, JSONObject(result.toString()).put(VALUE, renamed.getValue(result.getString(VALUE))))
            }
        }
        is JSONArray -> JSONArray().also { copy ->
            for (i in 0 until json.length()) {
                val value = json.get(i)
                if (value is JSONObject && readsKey(value, step, removed)) continue
                copy.put(rekeyed(value, step, renamed, removed))
            }
        }
        else -> json
    }

    /** Whether [json] reads one of [keys] of step [step]. */
    private fun readsKey(json: JSONObject, step: Int, keys: Set<String>): Boolean =
        json.optJSONObject(RESULT)?.let { it.optInt(STEP, -1) == step && it.optString(VALUE) in keys } ?: false

    /** Whether [json] reads a step that [placeOf] no longer holds. */
    private fun readsGone(json: JSONObject, placeOf: Map<Int, Int>): Boolean =
        json.optJSONObject(RESULT)?.takeIf { it.has(STEP) }?.let { it.getInt(STEP) !in placeOf } ?: false

    /** Whether the path [path] of an entry is one a step may write. */
    fun writable(path: String): Boolean = path in WRITTEN_TOP || path.startsWith("data.") || path.startsWith("extra.")

    /** An input as stored: a term, or what an earlier step gave. */
    sealed interface Input {
        data class Of(val term: Term) : Input
        /** [value] of step [step]'s answer; null for the entry it created */
        data class Result(val step: Int, val value: String?) : Input
        /**
         * What a trigger gave the run: the entry written, or its [field] by path; or [value], one
         * an event carried by name
         */
        data class Received(val field: String?, val value: String? = null) : Input
        /** The [field] of the element a step repeated for each element of a list stands at (`for_each`) */
        data class Item(val field: String) : Input
        /** Entries, read as a list for an API's input that takes one */
        data class Selection(val selection: app.treelune.core.selection.EntrySelection) : Input
        /**
         * The time of day [time] gives placed in the app's day [offset] days away from the one the
         * instant [from] gives falls in (TimePoint.DayTime): an instant
         */
        data class DayAt(val time: Input, val from: Input, val offset: Int) : Input
    }

    /**
     * The input [json] holds; [name] says where, for the error.
     *
     * @throws IllegalArgumentException naming what does not read
     */
    fun input(json: JSONObject, name: String, text: (String) -> String): Input {
        json.optJSONObject(RECEIVED)?.let { return Input.Received(it.optString(FIELD).ifEmpty { null }, it.optString(VALUE).ifEmpty { null }) }
        json.optJSONObject(DAY_AT)?.let { placed ->
            val time = placed.optJSONObject(TIME) ?: throw IllegalArgumentException(text("task_error_day_at_part").format(name, TIME))
            val from = placed.optJSONObject(FROM) ?: throw IllegalArgumentException(text("task_error_day_at_part").format(name, FROM))
            // A whole number written there, never read from the data
            val offset = when (val raw = placed.opt(OFFSET)) {
                null -> 0
                is Int -> raw
                is Long -> raw.toInt().takeIf { it.toLong() == raw && kotlin.math.abs(raw) <= 36_500 }
                is Double -> raw.takeIf { it % 1.0 == 0.0 && kotlin.math.abs(it) <= 36_500 }?.toInt()
                else -> null
            } ?: throw IllegalArgumentException(text("task_error_day_at_offset").format(name, placed.opt(OFFSET).toString()))
            return Input.DayAt(input(time, "$name › $TIME", text), input(from, "$name › $FROM", text), offset)
        }
        json.optJSONObject(SELECTION)?.let { return Input.Selection(app.treelune.core.selection.EntrySelection.fromJson(it, text)) }
        json.optJSONObject(ITEM)?.let { item ->
            return Input.Item(item.optString(FIELD).ifEmpty { throw IllegalArgumentException(text("task_error_input").format(name)) })
        }
        json.optJSONObject(RESULT)?.let { result ->
            if (!result.has(STEP)) throw IllegalArgumentException(text("task_error_input").format(name))
            return Input.Result(result.getInt(STEP), result.optString(VALUE).ifEmpty { null })
        }
        return Input.Of(Term.fromJson(json, name, text))
    }

    /**
     * A value read by a path (`answer.session.title`): its first part names a value a step gives
     * ([head]), the rest goes into it, an object's keys and a list's indexes joined by dots ([rest]),
     * as an API's answer is read (ApiCall.at). A value's name holds no dot (ApiSettings.NAME_FORM,
     * an object's keys), so the first dot parts them. What the rest names is never declared: it is
     * checked when read, a path that holds nothing failing the step that reads it.
     */
    object ValuePath {
        fun head(path: String): String = path.substringBefore('.')
        fun rest(path: String): String? = path.substringAfter('.', "").ifEmpty { null }

        /** What [value] holds at [path]; null when it holds nothing there. */
        fun at(value: Any?, path: String): Any? {
            var here = value
            for (step in path.replace("[", ".").replace("]", "").split('.').filter { it.isNotEmpty() }) {
                here = when (here) {
                    is Map<*, *> -> here[step]
                    is List<*> -> step.toIntOrNull()?.let { here.getOrNull(it) }
                    else -> null
                }
                if (here == null) return null
            }
            return here
        }
    }

    /** The type of a value read by a path into another: unknown until read, any input takes it (ValuePath). */
    const val ANY = "any"

    /**
     * One value a step gives the ones after it: its name (null for an entry created), its type for
     * the screen; a list's, the fields of its elements, [items].
     */
    data class Output(val value: String?, val type: String, val items: List<Output> = emptyList())

    /** The type of what [input] gives, when it is what an earlier step gave ([given], by step); null otherwise. */
    private fun givenType(input: JSONObject?, given: List<List<Output>>): String? {
        val result = input?.optJSONObject(RESULT) ?: return null
        val value = result.optString(VALUE).ifEmpty { null }
        // Read by a path into it: what is there is known when read alone
        if (value != null && ValuePath.rest(value) != null) return ANY
        return given.getOrNull(result.optInt(STEP, -1))?.firstOrNull { it.value == value }?.type
    }

    /** Whether [result] reads a whole value, or by a path into one that is an object or a list (ValuePath). */
    private fun pathInto(result: Input.Result, given: List<List<Output>>): Boolean {
        val value = result.value ?: return true
        if (ValuePath.rest(value) == null) return true
        val type = given.getOrNull(result.step)?.firstOrNull { it.value == ValuePath.head(value) }?.type
        return type == ApiSettings.OBJECT || type == ApiSettings.LIST
    }

    /** Whether [step] is made once per element of a list (`for_each`). */
    fun repeats(step: JSONObject?): Boolean = step?.optJSONObject(FOR_EACH) != null

    /**
     * The fields of the element the repeated [step] stands at, by name, from what the steps
     * before it give ([given], by step); null when it is not repeated, or its list does not read,
     * which refusal names.
     */
    suspend fun itemFields(step: JSONObject, given: List<List<Output>>, context: Context, s: StringsContext): Map<String, FieldDefinition>? {
        entriesRepeated(step)?.let { return entryItemFields(it, context, s) }
        val source = step.optJSONObject(FOR_EACH)?.optJSONObject(RESULT) ?: return null
        val list = given.getOrNull(source.optInt(STEP, -1))?.firstOrNull { it.value == source.optString(VALUE) && it.type == ApiSettings.LIST } ?: return null
        return list.items.mapNotNull { item -> StepConditions.outputField(item, s)?.let { item.value!! to it } }.toMap()
    }

    /** The selection of entries [step] repeats over, in its stored form; null when it repeats over a list or not at all. */
    fun entriesRepeated(step: JSONObject?): JSONObject? = step?.optJSONObject(FOR_EACH)?.optJSONObject(SELECTION)

    /**
     * The fields a step repeated over the entries of [selection] reads of each, by path: the
     * tool's, computed ones included, those the selection keeps alone when it names some, and
     * the entry itself under [ENTRY_ID]; a view's own fields where it names one, whose rows are
     * no entries; null when the selection or its tool does not read.
     */
    private suspend fun entryItemFields(selection: JSONObject, context: Context, s: StringsContext): Map<String, FieldDefinition>? = try {
        val read = app.treelune.core.selection.EntrySelection.fromJson(selection) { s.shared(it) }
        if (read.view != null) app.treelune.core.views.Views.of(read.target, read.view, context, s).fields.filterKeys { path -> read.fields?.let { path in it } ?: true }
        else read.target.id?.let { toolId ->
            val fields = ToolFields.readable(toolId, context, s).filterKeys { path -> read.fields?.let { path in it } ?: true }
            mapOf(ENTRY_ID to entryOf(ENTRY_ID, s.shared("task_input_item_entry"), toolId)) + fields
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: IllegalStateException) {
        null
    }

    /** A field designating an entry of the tool [toolId]. */
    private fun entryOf(name: String, label: String, toolId: String) = FieldDefinition(name, label, null, app.treelune.core.fields.FieldType.REFERENCE, false,
        mapOf(app.treelune.core.fields.ReferenceTarget.TARGET to mapOf(
            app.treelune.core.fields.ReferenceTarget.KINDS to listOf(app.treelune.core.selection.ReferenceKind.ENTRY.name),
            app.treelune.core.fields.ReferenceTarget.TOOL_INSTANCES to listOf(toolId))))

    /** The names of the computed fields the inputs and conditions of [step] read of the element it stands at. */
    fun computedItems(step: JSONObject): Set<String> {
        val paths = mutableSetOf<String>()
        fun visit(json: Any?) {
            when (json) {
                is JSONObject -> {
                    json.optJSONObject(ITEM)?.optString(FIELD)?.let { paths += it }
                    json.keys().forEach { visit(json.get(it)) }
                }
                is JSONArray -> for (i in 0 until json.length()) visit(json.get(i))
            }
        }
        visit(step)
        return app.treelune.core.fields.ComputedFields.named(paths)
    }

    /**
     * What each of [steps] gives the steps after it, read without running them, in their order: a
     * repeated step nothing, read by no step after it.
     */
    suspend fun allOutputs(steps: List<JSONObject>, context: Context): List<List<Output>> =
        steps.fold(emptyList()) { given, step -> given + listOf(if (repeats(step)) emptyList() else outputs(step, given, context)) }

    /**
     * What step [step] gives the steps after it, read without running it, [given] being what the
     * steps before it give: an API's values; the entry a step creates; an object made, `object`,
     * then each key of its first level under its own name, of the type of its part (StepObject.keyTypes).
     */
    suspend fun outputs(step: JSONObject, given: List<List<Output>>, context: Context): List<Output> = when (step.optString(KIND)) {
        CALL_API -> AppDatabase.getDatabase(context).apiDao().get(step.optString(API_ID))?.let { api ->
            ApiSettings.values(JSONObject(api.configJson)).let { values ->
                values.map { value ->
                    Output(value.getString(ApiSettings.NAME), value.optString(ApiSettings.TYPE, ApiSettings.TEXT),
                        value.optJSONArray(ApiSettings.ITEMS)?.let { items -> (0 until items.length()).map { items.getJSONObject(it) } }.orEmpty()
                            .map { Output(it.getString(ApiSettings.NAME), it.optString(ApiSettings.TYPE, ApiSettings.TEXT)) })
                }
            } + Output(ApiSettings.ANSWER, ApiSettings.OBJECT)
        }.orEmpty()
        CREATE_ENTRY -> listOf(Output(null, ENTRY))
        ASSEMBLE -> listOf(Output(StepObject.OUTPUT, ApiSettings.OBJECT)) + (step.optJSONObject(StepObject.OBJECT)?.let { json ->
            val s = app.treelune.core.strings.Strings.`for`(context = context)
            // An object that does not read is refused when the step is saved, naming it: its whole object meanwhile
            val parts = try { StepObject.read(json, { s.shared(it) }) } catch (e: IllegalArgumentException) { null }
            parts?.filterKeys { it != StepObject.OUTPUT }?.let { StepObject.keyTypes(it, given, context, s) }?.map { (key, type) -> Output(key, type) }
        }.orEmpty())
        else -> emptyList()
    }

    /** [entry] as a path reads it (FieldReading.valueAt): its columns, data, extra and state as objects. */
    fun entryMap(entry: app.treelune.core.database.entities.ToolDataEntity): Map<String, Any?> = mapOf(
        "id" to entry.id,
        "name" to entry.name,
        "timestamp" to entry.timestamp,
        "data" to app.treelune.core.utils.JsonUtils.toMap(JSONObject(entry.data)),
        "extra" to entry.extra?.let { app.treelune.core.utils.JsonUtils.toMap(JSONObject(it)) },
        "state" to entry.state?.let { app.treelune.core.utils.JsonUtils.toMap(JSONObject(it)) }
    )

    /**
     * The fields of the entry a trigger gives a run of the Task whose [triggers] they are, by
     * path: those every tool listened to has, the entry being any of theirs; null when no trigger
     * gives an entry.
     */
    suspend fun receivedFields(triggers: List<app.treelune.core.triggers.Triggers.Trigger>, context: Context, s: StringsContext): Map<String, FieldDefinition>? {
        val tools = triggers.filterIsInstance<app.treelune.core.triggers.Triggers.Trigger.EntryWritten>().map { it.toolInstanceId }.distinct()
        if (tools.isEmpty()) return null
        val each = tools.map { id ->
            try {
                ToolFields.filterable(id, context, s)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                emptyMap()
            }
        }
        return each.first().filterKeys { path -> each.all { path in it } }
    }

    /**
     * The values a trigger gives a run of the Task whose [triggers] they are, by name, as the
     * field each is entered as: an event's, those it declares; a condition's, the sides read
     * (ConditionTriggers.values); a value that is an entry gives its fields too, each by its path
     * after the value's name (`fiche.data.person`). Those every such trigger gives with one type;
     * null when no trigger gives values.
     */
    suspend fun receivedValues(triggers: List<app.treelune.core.triggers.Triggers.Trigger>, context: Context): Map<String, FieldDefinition>? {
        val dao = AppDatabase.getDatabase(context).eventDao()
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        val events = triggers.filterIsInstance<app.treelune.core.triggers.Triggers.Trigger.EventEmitted>().map { it.eventId }.distinct().map { id ->
            val declared = dao.get(id)?.let { app.treelune.core.events.EventValues.read(it.valuesJson) }.orEmpty()
            declared.associate { it.name to app.treelune.core.events.EventValues.field(it) } +
                declared.filter { it.toolInstanceId != null }.flatMap { value ->
                    val fields = try {
                        ToolFields.filterable(value.toolInstanceId!!, context, s)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: IllegalStateException) {
                        emptyMap()
                    }
                    fields.map { (path, field) -> "${value.name}.$path".let { it to field.copy(name = it, displayName = "${value.name} › ${field.displayName}") } }
                }
        }
        val conditions = triggers.filterIsInstance<app.treelune.core.triggers.Triggers.Trigger.ConditionBecameTrue>().distinctBy { it.key }
            .map { app.treelune.core.triggers.ConditionTriggers.values(context, it.condition) }
        val each = events + conditions
        if (each.isEmpty()) return null
        return each.first().filter { (name, field) -> each.all { it[name] == field } }
    }

    /** The tools whose entries' fields [steps] read through an entry an event of [triggers] carries (`fiche.data.person`). */
    private suspend fun carriedRead(steps: JSONArray, triggers: List<app.treelune.core.triggers.Triggers.Trigger>, context: Context): Set<String> {
        val read = mutableSetOf<String>()
        fun visit(json: Any?) {
            when (json) {
                is JSONObject -> {
                    json.optJSONObject(RECEIVED)?.optString(VALUE)?.let { read += it }
                    json.keys().forEach { visit(json.get(it)) }
                }
                is JSONArray -> for (i in 0 until json.length()) visit(json.get(i))
            }
        }
        visit(steps)
        val dao = AppDatabase.getDatabase(context).eventDao()
        return triggers.filterIsInstance<app.treelune.core.triggers.Triggers.Trigger.EventEmitted>().map { it.eventId }.distinct()
            .flatMap { id -> dao.get(id)?.let { app.treelune.core.events.EventValues.read(it.valuesJson) }.orEmpty() }
            .filter { value -> value.toolInstanceId != null && read.any { it.startsWith("${value.name}.") } }
            .map { it.toolInstanceId!! }.toSet()
    }

    /**
     * A background step checked: its owner one the app has, or `all`; launch or stop; a program kept
     * by its name on its background, or one written that reads there (on every background, naming
     * only dimensions and the tile's and the page's numbers, each taking the lines it has); a stop
     * names a program.
     */
    private suspend fun backgroundRefusal(step: JSONObject, number: String, context: Context, s: StringsContext): String? {
        val owner = step.optString(OWNER)
        val all = owner == app.treelune.core.background.BackgroundService.ALL
        if (!all && !app.treelune.core.background.BackgroundOwner.valid(owner)) return s.shared("task_error_background_owner").format(number, owner)
        val action = step.optString(ACTION)
        if (action != LAUNCH && action != STOP) return s.shared("task_error_background_action").format(number, action)
        val name = step.optString(NAME).takeIf { it.isNotBlank() }
        val program = step.optJSONObject(PROGRAM)
        if (action == STOP) return if (name == null) s.shared("task_error_background_name").format(number) else null
        if (name == null && program == null) return s.shared("task_error_background_what").format(number)
        if (all && program == null) return s.shared("task_error_background_all").format(number)
        if (all) return null
        val loaded = app.treelune.core.background.Backgrounds.load(context, owner) ?: return s.shared("task_error_background_none").format(number, owner)
        if (program == null) return if (loaded.background.programs.none { it.name == name }) s.shared("task_error_background_program").format(number, name) else null
        return try {
            val given = JSONObject(program.toString()).apply { if (optString("name").isBlank()) put("name", "-") }
            app.treelune.core.background.BackgroundJson.program(given, loaded.background, loaded.dimensions, app.treelune.core.background.Backgrounds.lookup(context), { s.shared(it) }, byName = true)
            null
        } catch (e: app.treelune.core.background.BackgroundRefused) {
            "$number › ${e.message}"
        }
    }

    /** The fields a step may write in the entries of [toolInstanceId], by path. */
    suspend fun writableFields(toolInstanceId: String, context: Context, s: StringsContext): Map<String, FieldDefinition> =
        ToolFields.filterable(toolInstanceId, context, s).filterKeys { writable(it) }

    /** The parameters of [operation] of the tool type of [toolInstanceId] a step may fill: its fields, a value each. */
    suspend fun operationParams(toolInstanceId: String, operation: String, context: Context): List<FieldDefinition>? {
        val tool = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(toolInstanceId) ?: return null
        val type = ToolTypeManager.getToolType(tool.tooltype) ?: return null
        return ToolOperations.find(type, operation, context)?.params?.filterIsInstance<SettingNode.Field>()?.map { it.definition }
    }

    /**
     * The fields the inputs of [step] fill, by input name: a tool's entry fields, an operation's
     * parameters, an API's inputs, an event's values.
     *
     * @throws IllegalStateException when its tool does not read
     */
    suspend fun inputFields(step: JSONObject, context: Context, s: StringsContext): Map<String, FieldDefinition> = when (step.optString(KIND)) {
        CREATE_ENTRY, UPDATE_ENTRY -> step.optString(TOOL_INSTANCE_ID).ifEmpty { null }?.let { writableFields(it, context, s) }.orEmpty()
        TOOL_OPERATION -> operationParams(step.optString(TOOL_INSTANCE_ID), step.optString(OPERATION), context)?.associateBy { it.name }.orEmpty()
        CALL_API -> AppDatabase.getDatabase(context).apiDao().get(step.optString(API_ID))
            ?.let { api -> ApiSettings.inputFields(JSONObject(api.configJson)).associateBy { it.name } }.orEmpty()
        EMIT_EVENT -> AppDatabase.getDatabase(context).eventDao().get(step.optString(EVENT_ID))
            ?.let { event -> app.treelune.core.events.EventValues.read(event.valuesJson).associate { it.name to app.treelune.core.events.EventValues.field(it) } }.orEmpty()
        else -> emptyMap()
    }

    /** What a time placed in a day is (Input.DayAt). */
    fun timeField(s: StringsContext) = FieldDefinition(TIME, s.shared("task_day_at_time"), null, app.treelune.core.fields.FieldType.TIME, false, null)

    /** The terms the groups of the reading [input] stands for are compared with; none for anything else. */
    private fun keepTerms(input: JSONObject): List<Term> = try {
        (Term.fromJson(input, "", { it }) as? Term.Reading)?.keepTerms() ?: emptyList()
    } catch (e: IllegalArgumentException) {
        emptyList()
    }

    /**
     * What [step] reaches, as the operations it runs and the reads its inputs make
     * (AccessRules.reach): an entry written or an operation, its tool used; a routine run, its zone
     * used; a reading or a variable, read; an API, nothing of the app.
     */
    fun reaches(step: JSONObject, tooltypeOf: (String) -> String?, isToolType: (String) -> Boolean): List<app.treelune.core.access.Reach> {
        fun reach(action: String, params: Map<String, Any?>) = action.split('.', limit = 2).let { (resource, operation) ->
            app.treelune.core.access.AccessRules.reach(resource, operation, params, isToolType)
        }
        val tool = step.optString(TOOL_INSTANCE_ID)
        val own = when (step.optString(KIND)) {
            CREATE_ENTRY, UPDATE_ENTRY -> reach("tool_data.create", mapOf("tool_instance_id" to tool))
            TOOL_OPERATION -> reach("${tooltypeOf(tool) ?: "?"}.${step.optString(OPERATION)}", mapOf("tool_instance_id" to tool))
            // The things its pointers name are read with its message
            RUN_ROUTINE -> reach("routines.execute_manual", mapOf("routine_id" to step.optString(ROUTINE_ID),
                "joined" to blocksOf(step).let { blocks -> StepBlocks.fixedPointers(blocks).map { JSONObject().put(StepBlocks.TYPE, StepBlocks.POINTER).put(StepBlocks.POINTER, it) } }
                    .map { app.treelune.core.utils.JsonUtils.toMap(it) }))
            EMIT_EVENT -> reach("events.emit", mapOf("event_id" to step.optString(EVENT_ID)))
            BACKGROUND -> reach("backgrounds.launch", mapOf("owner" to step.optString(OWNER)))
            // Its pointers read the entries they name, its identities the identities
            ASSEMBLE -> objectParts(step).filterIsInstance<StepObject.Part.Pointer>().flatMap { part ->
                reach("tool_data.get", mapOf("tool_instance_id" to (part.pointer.selection.target.id ?: "")))
            } + objectParts(step).filterIsInstance<StepObject.Part.Identity>().flatMap { part ->
                reach("identities.read", mapOf("identity_id" to part.identityId))
            }
            else -> emptyList()
        }
        val reads = listOf(INPUTS, VALUES, PARAMS).mapNotNull { step.optJSONObject(it) }
            .flatMap { holder -> holder.keys().asSequence().mapNotNull { holder.optJSONObject(it) }.toList() } +
            listOfNotNull(step.optJSONObject(ENTRY)) +
            // The entries it repeats over
            listOfNotNull(step.optJSONObject(FOR_EACH)) +
            // An object's entries and values are read as its inputs are
            objectParts(step).mapNotNull { (it as? StepObject.Part.Entry)?.input ?: (it as? StepObject.Part.Value)?.input } +
            blocksOf(step).mapNotNull { block ->
                when (block) {
                    is StepBlocks.Block.Entry -> block.input
                    is StepBlocks.Block.Value -> block.input
                    is StepBlocks.Block.Fixed -> null
                }
            } +
            // Its conditions' sides are read as its inputs are
            step.optJSONArray(StepConditions.WHEN).let { list ->
                (0 until (list?.length() ?: 0)).mapNotNull { list!!.optJSONObject(it) }.flatMap { condition ->
                    listOfNotNull(condition.optJSONObject(app.treelune.core.conditions.Conditions.LEFT)) +
                        when (val right = condition.opt(app.treelune.core.conditions.Conditions.RIGHT)) {
                            is JSONObject -> listOf(right)
                            is JSONArray -> (0 until right.length()).mapNotNull { right.optJSONObject(it) }
                            else -> emptyList()
                        }
                }
            }
        return own + reads.flatMap { input ->
            when {
                input.has(Term.Kind.READING.key) -> reach("readings.read", mapOf("selection" to
                    app.treelune.core.utils.JsonUtils.toMap(input.getJSONObject(Term.Kind.READING.key).optJSONObject("selection") ?: JSONObject()))) +
                    // What its groups are compared with is read too
                    keepTerms(input).flatMap { term ->
                        when (term) {
                            is Term.Reading -> reach("readings.read", mapOf("selection" to app.treelune.core.utils.JsonUtils.toMap(term.selection.toJson())))
                            is Term.Variable -> reach("variables.evaluate", mapOf("variable_id" to term.id))
                            is Term.Constant, is Term.Self, is Term.Drawn -> emptyList()
                        }
                    }
                input.has(Term.Kind.VARIABLE.key) -> reach("variables.evaluate", mapOf("variable_id" to input.getString(Term.Kind.VARIABLE.key)))
                // Entries sent as a list are read
                input.has(SELECTION) -> reach("readings.read", mapOf("selection" to app.treelune.core.utils.JsonUtils.toMap(input.getJSONObject(SELECTION))))
                else -> emptyList()
            }
        }
    }

    /** The blocks of [step], none when they do not read: the step's refusal says so (refusal). */
    /** Every part of an `assemble` step's object, down every level; none for another step, or one that does not read (refusal says it). */
    private fun objectParts(step: JSONObject): List<StepObject.Part> = try {
        step.optJSONObject(StepObject.OBJECT)?.takeIf { step.optString(KIND) == ASSEMBLE }?.let { StepObject.flat(StepObject.read(it, { k -> k })).map { it.second } }.orEmpty()
    } catch (e: IllegalArgumentException) {
        emptyList()
    }

    private fun blocksOf(step: JSONObject): List<StepBlocks.Block> = try {
        StepBlocks.of(step)
    } catch (e: IllegalArgumentException) {
        emptyList()
    }

    /**
     * Why [steps], written by whoever [scope] holds to a mask (an AI), reach further than it; null
     * when each of them is one it could take itself. The entries an event of [triggers] carries
     * are read when a step reads their fields.
     */
    suspend fun reachRefusal(steps: JSONArray, triggers: List<app.treelune.core.triggers.Triggers.Trigger>, scope: app.treelune.core.access.AccessScope, context: Context, s: StringsContext): String? {
        val tools = AppDatabase.getDatabase(context).toolInstanceDao()
        val lookups = app.treelune.core.access.DatabaseAccessLookups(context)
        val tooltypes = (0 until steps.length()).mapNotNull { steps.optJSONObject(it)?.optString(TOOL_INSTANCE_ID)?.ifEmpty { null } }
            .associateWith { tools.getToolInstanceById(it)?.tooltype }
        val reaches = (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }.flatMap { reaches(it, { id -> tooltypes[id] }, lookups::isToolType) } +
            carriedRead(steps, triggers, context).flatMap { app.treelune.core.access.AccessRules.reach("tool_data", "get", mapOf("tool_instance_id" to it), lookups::isToolType) }
        return app.treelune.core.access.AccessRules.refusal(scope.mask, scope.holder, reaches, lookups, s::shared)
    }

    /**
     * Why [steps] cannot be stored; null when they can. Each step of a kind it knows, naming what
     * exists (an API, a tool, an operation of its type, a routine), and each input readable and
     * naming an earlier step that gives what it reads, or a field of the entry a trigger gives
     * ([received], receivedFields; null when no trigger gives one).
     */
    suspend fun refusal(steps: JSONArray, context: Context, s: StringsContext, received: Map<String, FieldDefinition>? = null, values: Map<String, FieldDefinition>? = null): String? {
        val database = AppDatabase.getDatabase(context)
        val given = mutableListOf<List<Output>>()
        for (index in 0 until steps.length()) {
            val step = steps.optJSONObject(index) ?: return s.shared("task_error_step").format(index + 1)
            val number = index + 1
            // The fields of the element a repeated step stands at, by name; null when it is not repeated
            val items: Map<String, FieldDefinition>? = if (!repeats(step)) null else entriesRepeated(step)?.let { selection ->
                selectionRefusal(selection, "$number › $FOR_EACH", context, s, whole = true)?.let { return it }
                itemFields(step, given, context, s) ?: return s.shared("task_error_for_each").format(number)
            } ?: run {
                val source = try {
                    input(step.getJSONObject(FOR_EACH), "$number › $FOR_EACH") { s.shared(it) }
                } catch (e: IllegalArgumentException) {
                    return e.message
                }
                val result = source as? Input.Result
                val list = result?.let { given.getOrNull(it.step)?.firstOrNull { output -> output.value == it.value && output.type == ApiSettings.LIST } }
                // A list read by a path into a value: its elements' fields are known when read alone
                val byPath = result?.value?.let { ValuePath.rest(it) != null } == true && pathInto(result, given)
                if (list == null && !byPath) return s.shared("task_error_for_each").format(number)
                list?.items?.mapNotNull { item -> StepConditions.outputField(item, s)?.let { item.value!! to it } }?.toMap()
            }
            // Whether a repeated step's elements are read by fields no declaration names (a list found by a path)
            val anyItem = repeats(step) && items == null
            // What each input of this step fills, for a value drawn to be one it takes
            val filled = try {
                inputFields(step, context, s)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                // Its tool does not read: refused below, named
                emptyMap()
            }
            // One input as it may stand in this step, filling [field] when it fills one; a time placed in a day, each of its parts
            fun checked(input: Input, key: String, field: FieldDefinition? = null): String? {
                if (input is Input.DayAt) return checked(input.time, "$key › $TIME", timeField(s)) ?: checked(input.from, "$key › $FROM")
                ((input as? Input.Of)?.term as? Term.Drawn)?.let { drawn ->
                    field ?: return s.shared("draw_error_field").format("$number › $key")
                    try {
                        app.treelune.core.terms.FieldDraw.read(drawn, field, app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis())) { s.shared(it) }
                    } catch (e: app.treelune.core.terms.Draw.Refused) {
                        return "$number › $key › ${e.message}"
                    }
                }
                if (input is Input.Received && input.value != null) {
                    values ?: return s.shared("task_error_received_untriggered").format(number)
                    if (input.value !in values) return s.shared("task_error_received_value").format(number, input.value, values.keys.joinToString(", ").ifEmpty { "-" })
                } else if (input is Input.Received) {
                    received ?: return s.shared("task_error_received_untriggered").format(number)
                    if (input.field != null && input.field !in received) return s.shared("task_error_received_field").format(number, input.field, received.keys.joinToString(", "))
                }
                if (input is Input.Selection && step.optString(KIND) != CALL_API) return s.shared("task_error_list_input").format(number, key)
                if (input is Input.Item && !anyItem) {
                    items ?: return s.shared("task_error_item_unrepeated").format(number)
                    if (input.field !in items) return s.shared("task_error_item_field").format(number, input.field, items.keys.joinToString(", "))
                }
                // What a repeated step gave is many things: none is read
                if (input is Input.Result && input.step < index && repeats(steps.optJSONObject(input.step))) {
                    return s.shared("task_error_result_repeated").format(number, input.step + 1)
                }
                if (input is Input.Result) {
                    val earlier = given.getOrNull(input.step) ?: return s.shared("task_error_result_step").format(number, input.step + 1)
                    val head = input.value?.let { ValuePath.head(it) }
                    if (earlier.none { it.value == head }) return s.shared("task_error_result_value").format(number, input.step + 1, head ?: s.shared("task_output_entry"))
                    // A path goes into an object or a list alone; what it names is checked when read
                    if (input.value != null && !pathInto(input, given)) return s.shared("task_error_result_path").format(number, input.value)
                }
                return null
            }
            fun inputs(holder: JSONObject?, allowed: Set<String>?): String? {
                holder ?: return null
                for (key in holder.keys()) {
                    if (allowed != null && key !in allowed) return s.shared("task_error_input_unknown").format(number, key, allowed.joinToString(", ").ifEmpty { "-" })
                    val json = holder.optJSONObject(key) ?: return s.shared("task_error_input").format("$number › $key")
                    val input = try {
                        input(json, "$number › $key") { s.shared(it) }
                    } catch (e: IllegalArgumentException) {
                        return e.message
                    }
                    // A holder whose keys are checked is the step's own, its inputs by what they fill
                    checked(input, key, if (allowed != null) filled[key] else null)?.let { return it }
                }
                return null
            }
            when (step.optString(KIND)) {
                CALL_API -> {
                    val api = database.apiDao().get(step.optString(API_ID)) ?: return s.shared("task_error_api").format(number, step.optString(API_ID))
                    // A deferred call waits on its one job: repeated, it would wait on several
                    if (repeats(step) && ApiSettings.deferred(JSONObject(api.configJson))) {
                        return s.shared("task_error_for_each_deferred").format(number)
                    }
                    val declared = ApiSettings.inputs(JSONObject(api.configJson)).map { it.getString(ApiSettings.NAME) }
                    inputs(step.optJSONObject(INPUTS), declared.toSet())?.let { return it }
                    // An object goes to an input of type object, and such an input takes an object alone
                    val types = ApiSettings.inputs(JSONObject(api.configJson)).associate { it.getString(ApiSettings.NAME) to it.optString(ApiSettings.TYPE, ApiSettings.TEXT) }
                    step.optJSONObject(INPUTS)?.let { holder ->
                        for (name in holder.keys()) {
                            val gives = givenType(holder.optJSONObject(name), given)
                            // A list an object made holds (a pointer's entries) goes into an object alone, as JSON: a list input takes entries chosen
                            val made = holder.optJSONObject(name)?.optJSONObject(RESULT)?.let { steps.optJSONObject(it.optInt(STEP, -1))?.optString(KIND) == ASSEMBLE } == true
                            if (made && gives == ApiSettings.LIST) {
                                if (types[name] != ApiSettings.OBJECT) return s.shared("task_error_list_key_input").format(number, name)
                            } else if ((gives == ApiSettings.OBJECT) != (types[name] == ApiSettings.OBJECT)) return s.shared("task_error_object_input").format(number, name)
                        }
                    }
                    // A list is filled by entries, and entries fill a list alone
                    val lists = ApiSettings.listInputs(JSONObject(api.configJson))
                    step.optJSONObject(INPUTS)?.let { given ->
                        for (name in given.keys()) {
                            val selection = given.optJSONObject(name)?.optJSONObject(SELECTION)
                            if ((name in lists) != (selection != null)) return s.shared("task_error_list_input").format(number, name)
                            if (selection != null) selectionRefusal(selection, "$number › $name", context, s)?.let { return it }
                        }
                    }
                }
                CREATE_ENTRY, UPDATE_ENTRY -> {
                    val toolId = step.optString(TOOL_INSTANCE_ID)
                    database.toolInstanceDao().getToolInstanceById(toolId) ?: return s.shared("task_error_tool").format(number, toolId)
                    val fields = try {
                        writableFields(toolId, context, s)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: IllegalStateException) {
                        return s.shared("task_error_tool").format(number, toolId)
                    }
                    inputs(step.optJSONObject(VALUES), fields.keys)?.let { return it }
                    // An object is written into a JSON field alone
                    step.optJSONObject(VALUES)?.let { holder ->
                        for (path in holder.keys()) {
                            if (givenType(holder.optJSONObject(path), given) == ApiSettings.OBJECT && fields[path]?.json() != true) return s.shared("task_error_object_field").format(number, path)
                        }
                    }
                    // The entry already there is found by a value the step writes
                    step.optJSONObject(EXISTING)?.let { existing ->
                        if (step.optString(KIND) != CREATE_ENTRY) return s.shared("task_error_input_unknown").format(number, EXISTING, VALUES)
                        val field = existing.optString(FIELD)
                        if (step.optJSONObject(VALUES)?.has(field) != true) {
                            return s.shared("task_error_existing_field").format(number, field, step.optJSONObject(VALUES)?.keys()?.asSequence()?.joinToString(", ").orEmpty().ifEmpty { "-" })
                        }
                        if (existing.optString(THEN) !in setOf(SKIP, UPDATE, STOP)) return s.shared("task_error_existing_then").format(number, existing.optString(THEN), "$SKIP, $UPDATE")
                    }
                    // Added after what a text or a file field holds, on a change alone
                    step.optJSONArray(APPEND)?.let { append ->
                        if (step.optString(KIND) == CREATE_ENTRY && step.optJSONObject(EXISTING)?.optString(THEN) != UPDATE) return s.shared("task_error_append_create").format(number)
                        (0 until append.length()).map { append.optString(it) }.forEach { path ->
                            if (step.optJSONObject(VALUES)?.has(path) != true || fields[path]?.type !in APPENDED) return s.shared("task_error_append_field").format(number, path)
                        }
                    }
                    if (step.optString(KIND) == UPDATE_ENTRY) {
                        val entry = step.optJSONObject(ENTRY) ?: return s.shared("task_error_entry").format(number)
                        inputs(JSONObject().put(ENTRY, entry), null)?.let { return it }
                    }
                }
                TOOL_OPERATION -> {
                    val toolId = step.optString(TOOL_INSTANCE_ID)
                    database.toolInstanceDao().getToolInstanceById(toolId) ?: return s.shared("task_error_tool").format(number, toolId)
                    val params = operationParams(toolId, step.optString(OPERATION), context)
                        ?: return s.shared("task_error_operation").format(number, step.optString(OPERATION))
                    inputs(step.optJSONObject(PARAMS), params.map { it.name }.toSet())?.let { return it }
                }
                RUN_ROUTINE -> {
                    database.aiDao().getRoutineById(step.optString(ROUTINE_ID))
                        ?: return s.shared("task_error_routine").format(number, step.optString(ROUTINE_ID))
                    blocksRefusal(step, number, s, received, values, ::inputs)?.let { return it }
                }
                EMIT_EVENT -> {
                    val event = database.eventDao().get(step.optString(EVENT_ID))
                        ?: return s.shared("task_error_event").format(number, step.optString(EVENT_ID))
                    val declared = app.treelune.core.events.EventValues.read(event.valuesJson).map { it.name }
                    inputs(step.optJSONObject(INPUTS), declared.toSet())?.let { return it }
                    declared.firstOrNull { step.optJSONObject(INPUTS)?.has(it) != true }?.let { return s.shared("task_error_event_value").format(number, it, event.name) }
                }
                ASSEMBLE -> {
                    val parts = try {
                        StepObject.read(step.optJSONObject(StepObject.OBJECT) ?: return s.shared("task_error_object_empty").format(number), { s.shared(it) })
                    } catch (e: IllegalArgumentException) {
                        return "$number › ${e.message}"
                    }
                    if (parts.isEmpty()) return s.shared("task_error_object_empty").format(number)
                    // Each key is read by its name beside the whole object, which takes this one
                    if (parts.containsKey(StepObject.OUTPUT)) return s.shared("task_error_object_key_reserved").format(number, StepObject.OUTPUT)
                    val flat = StepObject.flat(parts)
                    inputs(JSONObject().apply {
                        flat.forEach { (path, part) -> ((part as? StepObject.Part.Entry)?.input ?: (part as? StepObject.Part.Value)?.input)?.let { put(path, it) } }
                    }, null)?.let { return it }
                    flat.forEach { (path, part) -> if (part is StepObject.Part.Pointer) StepObject.pointerRefusal("$number › $path", part, context, s)?.let { return it } }
                    flat.forEach { (path, part) -> if (part is StepObject.Part.Identity) StepObject.identityRefusal("$number › $path", part, context, s)?.let { return it } }
                }
                BACKGROUND -> backgroundRefusal(step, number.toString(), context, s)?.let { return it }
                else -> return s.shared("task_error_kind").format(number, step.optString(KIND), KINDS.joinToString(", "))
            }
            StepConditions.refusal(step, number, given, received, values, items, context, s, ::inputs)?.let { return it }
            dayAtRefusal(step, number, given, received, values, items, context, s)?.let { return it }
            given += if (repeats(step)) emptyList() else outputs(step, given, context)
        }
        return null
    }

    /**
     * Why a time placed in a day somewhere in [step], number [number], cannot be stored; null when
     * it can: its time a time of day, its `from` an instant, as far as their types are known
     * without running (StepConditions.fieldOf); a constant time written as a Time field stores it,
     * « 18:00 ». A type unknown until the run (a path into an API's answer) is checked when read.
     */
    private suspend fun dayAtRefusal(step: JSONObject, number: Int, given: List<List<Output>>, received: Map<String, FieldDefinition>?, values: Map<String, FieldDefinition>?,
                                     items: Map<String, FieldDefinition>?, context: Context, s: StringsContext): String? {
        for (json in dayAts(step)) {
            val label = "$number › $DAY_AT"
            val placed = try {
                input(json, label) { s.shared(it) } as Input.DayAt
            } catch (e: IllegalArgumentException) {
                return e.message
            }
            val time = placed.time
            if (time is Input.Of && time.term is Term.Constant) {
                if (dayTime(time.term.value) == null) return s.shared("task_error_day_at_time").format(label, time.term.value.toString())
            // A time drawn was checked as any input
            } else if (time !is Input.Of || time.term !is Term.Drawn) {
                // A variable's Time value, refused alone (TermFields.notATime), is what goes here
                val field = try {
                    if (time is Input.Of && time.term is Term.Variable) app.treelune.core.conditions.AppConditionSources(context, null).let { sources ->
                        app.treelune.core.terms.TermFields.of(time.term, label, s::shared, sources::targetFields, sources::variableField)
                    } else StepConditions.fieldOf(time, given, received, values, items, context, s, label)
                } catch (e: IllegalArgumentException) {
                    return e.message
                }
                if (field != null && field.type != app.treelune.core.fields.FieldType.TIME) return s.shared("task_error_day_at_time").format(label, field.displayName)
            }
            val from = placed.from
            if (from is Input.Of && from.term is Term.Constant) return s.shared("task_error_day_at_from").format(label, from.term.value.toString())
            val field = try { StepConditions.fieldOf(from, given, received, values, items, context, s, label) } catch (e: IllegalArgumentException) { return e.message }
            if (field != null && field.type != app.treelune.core.fields.FieldType.DATETIME) return s.shared("task_error_day_at_from").format(label, field.displayName)
        }
        return null
    }

    /** Every `{"day_at"}` input [json] holds, at any depth, outermost first. */
    fun dayAts(json: Any?): List<JSONObject> = when (json) {
        is JSONObject -> (if (json.optJSONObject(DAY_AT) != null) listOf(json) else emptyList()) +
            json.keys().asSequence().toList().flatMap { dayAts(json.opt(it)) }
        is JSONArray -> (0 until json.length()).flatMap { dayAts(json.opt(it)) }
        else -> emptyList()
    }

    /** A time of day as a Time field stores it, « 18:00 »; null when [value] is not one. */
    fun dayTime(value: Any?): java.time.LocalTime? = (value as? String)?.let {
        try { java.time.LocalTime.parse(it, java.time.format.DateTimeFormatter.ofPattern("HH:mm")) } catch (e: java.time.format.DateTimeParseException) { null }
    }

    /** Why the period of [selection] cannot be read on a tool's entries of [fields]: they have no date; null when it can. */
    fun undatedPeriod(selection: app.treelune.core.selection.EntrySelection, fields: Map<String, FieldDefinition>, s: StringsContext): String? =
        if (!selection.period.isEmpty && "timestamp" !in fields) s.shared("selection_period_undated") else null

    /**
     * Why the entries [json] gives an API's list input, or a step repeated over them ([name] says
     * which), cannot be read; null when they can: a tool's, its fields kept being the tool's or the
     * entry's id, one at least unless each entry is read [whole], its order naming fields with an
     * order of the tool. One of the tool's views may be read, its fields then the view's; a period
     * takes entries that have a date.
     */
    private suspend fun selectionRefusal(json: JSONObject, name: String, context: Context, s: StringsContext, whole: Boolean = false): String? {
        val selection = try {
            app.treelune.core.selection.EntrySelection.fromJson(json) { s.shared(it) }
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        val toolId = selection.target.id
        if (selection.target.kind != app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE || toolId == null) return s.shared("task_error_list_selection").format(name)
        selection.problem(views = true, viewFields = true) { s.shared(it) }?.let { return "$name: $it" }
        val view = try {
            selection.view?.let { app.treelune.core.views.Views.of(selection.target, it, context, s) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            return "$name: ${e.message}"
        }
        view?.let { app.treelune.core.views.Views.periodProblem(it, selection, s) }?.let { return "$name: $it" }
        val fields = view?.fields ?: try {
            if (whole) ToolFields.readable(toolId, context, s) else ToolFields.filterable(toolId, context, s)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            return s.shared("task_error_tool").format(name, toolId)
        }
        if (view == null) undatedPeriod(selection, fields, s)?.let { return "$name: $it" }
        val kept = selection.fields.orEmpty()
        if (kept.isEmpty() && !whole) return s.shared("task_error_list_fields").format(name)
        kept.firstOrNull { it != ENTRY_ID && it !in fields }?.let { return s.shared("condition_error_field").format(name, it, fields.keys.joinToString(", ")) }
        // Its order, written whole (its default given at the writing, SelectionOrder), and its count
        selection.unordered { s.shared(it) }?.let { return "$name: $it" }
        val sortable = view?.fields ?: try { ToolFields.filterable(toolId, context, s, sortKeys = true) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { return s.shared("task_error_tool").format(name, toolId) }
        (app.treelune.core.fields.EntrySort.parse(app.treelune.core.fields.EntrySort.toJson(selection.sort), sortable) { s.shared(it) } as? app.treelune.core.fields.EntrySort.Parsed.Refused)
            ?.let { return "$name: ${it.error}" }
        return null
    }

    /**
     * Why the blocks of the `run_routine` [step] (number [number]) cannot be stored; null when they
     * can. A text or a pointer reads as a routine's block does (RoutineMessage); an entry's input
     * gives an entry — the one a trigger gave, one an event carried, the one a step created, one
     * designated —, a value's gives anything else; each checked as any input ([inputs]).
     */
    private fun blocksRefusal(step: JSONObject, number: Int, s: StringsContext, received: Map<String, FieldDefinition>?, values: Map<String, FieldDefinition>?,
                              inputs: (JSONObject?, Set<String>?) -> String?): String? {
        if (step.has(INPUTS)) return s.shared("task_error_input_unknown").format(number, INPUTS, StepBlocks.BLOCKS)
        val stored = step.optJSONArray(StepBlocks.BLOCKS) ?: JSONArray()
        for (i in 0 until stored.length()) {
            fun refused(why: String) = s.shared("task_error_block").format(number, i + 1, why)
            val block = try {
                StepBlocks.read(JSONArray().put(stored.opt(i))).single()
            } catch (e: IllegalArgumentException) {
                return refused(stored.opt(i).toString())
            }
            when (block) {
                is StepBlocks.Block.Fixed -> when (block.json.optString(StepBlocks.TYPE)) {
                    StepBlocks.TEXT -> if (!block.json.has(StepBlocks.TEXT)) return refused(block.json.toString())
                    else -> {
                        val pointer = try {
                            app.treelune.core.ai.enrichments.PointerConfig.fromJson(block.json.optJSONObject(StepBlocks.POINTER) ?: return refused(block.json.toString())) { s.shared(it) }
                        } catch (e: Exception) {
                            return refused(e.message ?: block.json.toString())
                        }
                        pointer.problem { s.shared(it) }?.let { return refused(it) }
                    }
                }
                is StepBlocks.Block.Entry, is StepBlocks.Block.Value -> {
                    val json = if (block is StepBlocks.Block.Entry) block.input else (block as StepBlocks.Block.Value).input
                    // Named by its place among the blocks, the step's number put before by inputs
                    inputs(JSONObject().put("${i + 1}", json), null)?.let { return it }
                    val input = input(json, "$number › ${i + 1}") { s.shared(it) }
                    // An event's value is an entry when the event declares it so
                    val entry = StepBlocks.designatesEntry(input) || (input is Input.Received && input.value != null &&
                        values?.get(input.value)?.type == app.treelune.core.fields.FieldType.REFERENCE)
                    if (block is StepBlocks.Block.Entry && !entry) return s.shared("task_error_block_entry").format(number, i + 1)
                    if (block is StepBlocks.Block.Value && entry) return s.shared("task_error_block_value").format(number, i + 1)
                }
            }
        }
        return null
    }
}

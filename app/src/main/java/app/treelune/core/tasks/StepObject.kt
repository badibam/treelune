package app.treelune.core.tasks

import android.content.Context
import app.treelune.core.ai.enrichments.PointerConfig
import app.treelune.core.apis.ApiSettings
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.DurationUnit
import app.treelune.core.fields.Durations
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FileField
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.formatValue
import app.treelune.core.reading.FieldReading
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.StringsContext
import app.treelune.core.utils.JsonUtils
import app.treelune.core.views.ViewRows
import app.treelune.core.views.Views
import org.json.JSONObject

/**
 * The object an `assemble` step makes (docs/CORE.md, « Tasks »): keys the user names, each
 * holding one part, stored under `object` as `{"<key>": <part>}`, a part being one of
 *
 * - `{"text": "…"}`, a text as written;
 * - `{"pointer": {"selection", "attach": {"config", "entries"}, "rendering"}}`, entries of a tool
 *   (its order and its count included) or one entry, rendered Readable or Technical;
 * - `{"entry": <input>}`, an entry the run gives (the one a trigger gave, the one a step created),
 *   rendered as a pointer to it;
 * - `{"value": <input>}`, a value the run reads or was given, as it is; read where there is no
 *   entry (an average over an empty period), its key is left out, the others sent;
 * - `{"identity": {"identity_id", "pieces"}}`, an identity of the app, in the language it speaks:
 *   its `name` and its `language` (a code, `fr`, `pt-BR`) always, then the [PIECES] chosen, each under its own key, `resources` a list of
 *   `{title, description, content}`; a piece it has not written left out;
 * - `{"object": {…}}`, more keys, the same rule at each level.
 *
 * The step gives the object under [OUTPUT], of type object (ApiSettings.OBJECT), to the steps after
 * it: an API's input of type object, a JSON field (TextLength.JSON). It writes nothing.
 *
 * Rendered **Readable**, a pointer's entries keep each field under its label, a value as the app
 * says it (a scale with its legend, a choice by its option, a reference by the name of what it
 * designates, a date as a person reads it), the empty fields left out, each entry's id always and
 * nothing else technical; its config attached, the tool comes down to its name, its description
 * and what each field kept means. Rendered **Technical**, each field goes under the last part of
 * its path with its stored value, as an API's list receives it; its config attached, whole.
 */
object StepObject {

    const val OBJECT = "object"
    const val TEXT = "text"
    const val POINTER = "pointer"
    const val ENTRY = "entry"
    const val VALUE = "value"
    const val RENDERING = "rendering"
    const val READABLE = "readable"
    const val TECHNICAL = "technical"
    const val IDENTITY = "identity"
    const val IDENTITY_ID = "identity_id"
    const val IDENTITY_PIECES = "pieces"
    const val RESOURCES = "resources"

    /** What an identity part may send, beside its name; all of it by default. */
    val PIECES = app.treelune.core.identities.IdentityLanguage.PIECES + RESOURCES

    /**
     * The name the step's object goes under, for the steps after it (`{"result": {"step", "value": "object"}}`);
     * each key of its first level goes under its own name beside it, which makes `object` a name no key takes.
     */
    const val OUTPUT = "object"

    /** What a value gives when what it reads has no entry: its key is left out. */
    object NoEntry

    sealed interface Part {
        data class Text(val text: String) : Part
        data class Pointer(val pointer: PointerConfig, val readable: Boolean) : Part
        data class Entry(val input: JSONObject) : Part
        data class Value(val input: JSONObject) : Part
        /** An identity, [identityId] empty until one is chosen (refused when the step is saved) */
        data class Identity(val identityId: String, val pieces: List<String>) : Part
        data class Obj(val parts: Map<String, Part>) : Part
    }

    /**
     * The parts [json] stores, by key, in their order.
     *
     * @throws IllegalArgumentException naming the first key, by its path, that does not read
     */
    fun read(json: JSONObject, text: (String) -> String, path: String = ""): Map<String, Part> =
        json.keys().asSequence().toList().associateWith { key ->
            val at = if (path.isEmpty()) key else "$path › $key"
            if (key.isBlank()) throw IllegalArgumentException(text("task_error_object_key").format(at))
            val part = json.optJSONObject(key) ?: throw IllegalArgumentException(text("task_error_object_part").format(at))
            when {
                part.has(TEXT) -> Part.Text(part.optString(TEXT))
                part.has(POINTER) -> {
                    val pointer = part.optJSONObject(POINTER) ?: throw IllegalArgumentException(text("task_error_object_part").format(at))
                    Part.Pointer(PointerConfig.fromJson(pointer, text), pointer.optString(RENDERING, READABLE) != TECHNICAL)
                }
                part.has(ENTRY) -> Part.Entry(part.optJSONObject(ENTRY) ?: throw IllegalArgumentException(text("task_error_object_part").format(at)))
                part.has(VALUE) -> Part.Value(part.optJSONObject(VALUE) ?: throw IllegalArgumentException(text("task_error_object_part").format(at)))
                part.has(IDENTITY) -> {
                    val identity = part.optJSONObject(IDENTITY) ?: throw IllegalArgumentException(text("task_error_object_part").format(at))
                    val pieces = identity.optJSONArray(IDENTITY_PIECES)?.let { list -> (0 until list.length()).map { list.optString(it) } }
                    if (pieces == null || pieces.isEmpty() || pieces.any { it !in PIECES } || pieces.distinct().size != pieces.size) {
                        throw IllegalArgumentException(text("task_error_object_identity_pieces").format(at, PIECES.joinToString(", ")))
                    }
                    Part.Identity(identity.optString(IDENTITY_ID), pieces)
                }
                part.has(OBJECT) -> Part.Obj(read(part.optJSONObject(OBJECT) ?: throw IllegalArgumentException(text("task_error_object_part").format(at)), text, at))
                else -> throw IllegalArgumentException(text("task_error_object_part").format(at))
            }
        }

    /**
     * The type each key of [parts], the first level of an object, gives the steps after it, read
     * without running (TaskSteps.outputs), [given] being what the steps before give: a text a
     * text; an identity, an object, an entry (a pointer to it) an object; a pointer an object when
     * it designates one entry or attaches its config, a list of entries otherwise; a value the type
     * of what it reads — an earlier step's value as that step declares it, a reading or a variable
     * as its field, a written value as it is written, a text otherwise (what a trigger gives, the
     * element of a list).
     */
    suspend fun keyTypes(parts: Map<String, Part>, given: List<List<TaskSteps.Output>>, context: Context, s: StringsContext): Map<String, String> =
        parts.mapValues { (_, part) ->
            when (part) {
                is Part.Text -> ApiSettings.TEXT
                is Part.Identity, is Part.Obj, is Part.Entry -> ApiSettings.OBJECT
                is Part.Pointer -> if (part.pointer.config || part.pointer.selection.target.kind == ReferenceKind.ENTRY) ApiSettings.OBJECT else ApiSettings.LIST
                is Part.Value -> valueType(part.input, given, context, s)
            }
        }

    /** The type of what a value's [input] reads, as [keyTypes] says it. */
    private suspend fun valueType(input: JSONObject, given: List<List<TaskSteps.Output>>, context: Context, s: StringsContext): String {
        // An input that does not read is refused when the step is saved, naming it: a text meanwhile
        val read = try { TaskSteps.input(input, TaskSteps.VALUE) { s.shared(it) } } catch (e: IllegalArgumentException) { return ApiSettings.TEXT }
        return when (read) {
            is TaskSteps.Input.Result -> read.value?.let { value -> given.getOrNull(read.step)?.firstOrNull { it.value == value }?.type } ?: ApiSettings.TEXT
            is TaskSteps.Input.Of -> when (val term = read.term) {
                is app.treelune.core.terms.Term.Constant -> when (term.value) {
                    is Boolean -> ApiSettings.BOOLEAN
                    is Number -> ApiSettings.NUMBER
                    else -> ApiSettings.TEXT
                }
                else -> {
                    val sources = app.treelune.core.conditions.AppConditionSources(context, null)
                    // A reading that does not read is refused when the step is saved, as the input above
                    val field = try {
                        app.treelune.core.terms.TermFields.of(term, TaskSteps.VALUE, s::shared, sources::targetFields, sources::variableField)
                    } catch (e: IllegalArgumentException) {
                        null
                    }
                    when (field?.type) {
                        FieldType.NUMERIC, FieldType.SCALE -> ApiSettings.NUMBER
                        FieldType.BOOLEAN -> ApiSettings.BOOLEAN
                        FieldType.FILE -> ApiSettings.FILE
                        else -> ApiSettings.TEXT
                    }
                }
            }
            else -> ApiSettings.TEXT
        }
    }

    /** Every part of [parts] with its path, down every object. */
    fun flat(parts: Map<String, Part>, path: String = ""): List<Pair<String, Part>> = parts.flatMap { (key, part) ->
        val at = if (path.isEmpty()) key else "$path › $key"
        listOf(at to part) + ((part as? Part.Obj)?.let { flat(it.parts, at) } ?: emptyList())
    }

    /**
     * Why a pointer of the object cannot be rendered; null when it can: entries of a tool or the
     * rows of one of its views, in their order, or one entry; a period on what has a date; Readable, no two fields it keeps under one label — one key would
     * hide the other.
     */
    suspend fun pointerRefusal(path: String, part: Part.Pointer, context: Context, s: StringsContext): String? {
        val selection = part.pointer.selection
        if (selection.target.kind != ReferenceKind.TOOL_INSTANCE && selection.target.kind != ReferenceKind.ENTRY) {
            return s.shared("task_error_object_pointer_target").format(path)
        }
        (selection.problem(views = true, viewFields = true) { s.shared(it) } ?: selection.unordered { s.shared(it) })?.let { return "$path: $it" }
        val toolId = toolOf(selection.target, context) ?: return s.shared("service_error_entry_not_found").format(selection.target.id)
        val fields = try {
            val all = if (selection.view == null) ToolFields.filterable(toolId, context, s).also { all -> TaskSteps.undatedPeriod(selection, all, s)?.let { return "$path: $it" } }
                else Views.of(selection.target, selection.view, context, s).let { view -> Views.periodProblem(view, selection, s)?.let { return "$path: $it" }; view.fields }
            selection.fields?.firstOrNull { it !in all }?.let { return s.shared("condition_error_field").format(path, it, all.keys.joinToString(", ")) }
            shown(all, selection.fields)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            return "$path: ${e.message}"
        }
        if (!part.readable) return null
        return fields.values.groupBy { it.displayName.trim().lowercase() }.values.firstOrNull { it.size > 1 }
            ?.let { same -> s.shared("task_error_object_labels").format(path, same.first().displayName) }
    }

    /** Why an identity part cannot be rendered; null when it can: an identity chosen, and still there. */
    suspend fun identityRefusal(path: String, part: Part.Identity, context: Context, s: StringsContext): String? = when {
        part.identityId.isEmpty() -> s.shared("task_error_object_identity_none").format(path)
        app.treelune.core.database.AppDatabase.getDatabase(context).identityDao().getById(part.identityId) == null ->
            s.shared("task_error_object_identity").format(path, part.identityId)
        else -> null
    }

    /**
     * The identities the steps [stepsJson] name, in their `assemble` steps' objects at every level:
     * read from the stored form alone, as a part of the app or a deletion asks it.
     */
    fun identitiesOf(stepsJson: String): Set<String> {
        fun within(holder: JSONObject?): List<String> = holder?.keys()?.asSequence()?.toList().orEmpty().flatMap { key ->
            val part = holder!!.optJSONObject(key) ?: return@flatMap emptyList()
            listOfNotNull(part.optJSONObject(IDENTITY)?.optString(IDENTITY_ID)?.takeIf { it.isNotEmpty() }) + within(part.optJSONObject(OBJECT))
        }
        val steps = org.json.JSONArray(stepsJson)
        return (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }
            .filter { it.optString(TaskSteps.KIND) == TaskSteps.ASSEMBLE }
            .flatMap { within(it.optJSONObject(OBJECT)) }.toSet()
    }

    /**
     * The object [parts] make at this run: [resolve] reads a value's input, [entryOf] gives the id
     * of the entry an entry's input designates. A key whose value is [NoEntry] is left out, its
     * path told to [leftOut].
     *
     * @throws IllegalStateException said in words, a source that cannot be read
     */
    suspend fun render(parts: Map<String, Part>, at: Long, context: Context, s: StringsContext,
                       resolve: suspend (JSONObject) -> Any?, entryOf: suspend (JSONObject) -> String, leftOut: (String) -> Unit, path: String = ""): Map<String, Any?> = buildMap {
        parts.forEach { (key, part) ->
            val keyPath = if (path.isEmpty()) key else "$path › $key"
            val value = when (part) {
                is Part.Text -> part.text
                is Part.Pointer -> pointer(part.pointer, part.readable, at, context, s)
                is Part.Entry -> pointer(PointerConfig(EntrySelection(Reference(ReferenceKind.ENTRY, entryOf(part.input))), entries = true), readable = true, at, context, s)
                is Part.Value -> resolve(part.input)
                is Part.Identity -> identity(part, context, s)
                is Part.Obj -> render(part.parts, at, context, s, resolve, entryOf, leftOut, keyPath)
            }
            if (value === NoEntry) leftOut(keyPath) else put(key, value)
        }
    }

    /**
     * An identity as it is now, in the language it speaks: its name and that language's code, then
     * each piece chosen it has written, under its key.
     *
     * @throws IllegalStateException the identity deleted since the step was saved
     */
    private suspend fun identity(part: Part.Identity, context: Context, s: StringsContext): Map<String, Any?> {
        val identity = app.treelune.core.database.AppDatabase.getDatabase(context).identityDao().getById(part.identityId)?.toIdentity()
            ?: throw IllegalStateException(s.shared("task_error_object_identity_gone").format(part.identityId))
        val spoken = identity.spoken
        return buildMap {
            put("name", identity.name)
            put("language", identity.language)
            part.pieces.forEach { piece ->
                when (piece) {
                    app.treelune.core.identities.IdentityLanguage.VOICE -> spoken.voice?.let { put(piece, it.content) }
                    app.treelune.core.identities.IdentityLanguage.MIND -> spoken.mind?.let { put(piece, it.content) }
                    app.treelune.core.identities.IdentityLanguage.PORTRAIT -> spoken.portrait?.let { put(piece, it.content) }
                    RESOURCES -> spoken.resources.values.takeIf { it.isNotEmpty() }?.let { resources ->
                        put(piece, resources.map { mapOf("title" to it.title, "description" to it.description, "content" to it.content) })
                    }
                }
            }
        }
    }

    /** The tool of [target]: itself, or one entry's. */
    private suspend fun toolOf(target: Reference, context: Context): String? = when (target.kind) {
        ReferenceKind.ENTRY -> app.treelune.core.database.AppDatabase.getDatabase(context).toolDataDao().getById(target.id!!)?.toolInstanceId
        else -> target.id
    }

    /**
     * The fields a pointer shows, by path: those it keeps, or every field a person reads of an
     * entry (its name, its date, the tool type's and the user's), never its state nor when it was
     * created or changed unless kept.
     */
    private fun shown(fields: Map<String, FieldDefinition>, kept: List<String>?): Map<String, FieldDefinition> =
        if (kept != null) kept.mapNotNull { path -> fields[path]?.let { path to it } }.toMap()
        else fields.filterKeys { it == "name" || it == "timestamp" || it.startsWith("data.") || it.startsWith("extra.") }

    /** The entries of [toolId] a pointer's [selection] reads at [at], [one] designated or those it keeps, with the tool's fields. */
    private suspend fun entries(selection: EntrySelection, toolId: String, one: Boolean, at: Long, context: Context, s: StringsContext): Pair<Map<String, FieldDefinition>, List<Map<String, Any?>>> {
        val all = ToolFields.filterable(toolId, context, s)
        val filters = if (one) org.json.JSONArray().put(app.treelune.core.conditions.Conditions.onField(app.treelune.core.fields.EntryFilters.ID, "=", selection.target.id))
            else selection.storedFilters(all, TimeResolver.at(at)) { s.shared(it) }
        val read = Coordinator(context).processTaskStep("tool_data.get", mapOf(
            "tool_instance_id" to toolId,
            "filters" to JsonUtils.toList(filters),
            "reference" to at
        ) + (if (one) emptyMap() else selection.orderParams()))
        if (!read.isSuccess) throw IllegalStateException(read.error ?: s.shared("error_unknown"))
        @Suppress("UNCHECKED_CAST")
        return all to (read.data?.get("entries") as? List<Map<String, Any?>>).orEmpty()
    }

    /** A pointer's entries, or its view's rows, rendered, with its tool when its config is attached. */
    private suspend fun pointer(pointer: PointerConfig, readable: Boolean, at: Long, context: Context, s: StringsContext): Any? {
        val selection = pointer.selection
        val toolId = toolOf(selection.target, context) ?: throw IllegalStateException(s.shared("service_error_entry_not_found").format(selection.target.id))
        val one = selection.target.kind == ReferenceKind.ENTRY
        val (all, rows) = if (selection.view != null) ViewRows.of(context, selection, at, s) else entries(selection, toolId, one, at, context, s)
        val fields = shown(all, selection.fields)
        val names = if (readable) referenceNames(rows, fields, context) else emptyMap()
        val files = if (readable) files(rows, fields, context) else emptyMap()
        val entries = rows.map { row -> if (readable) readableEntry(row, fields, names, files, context, s) else technicalEntry(row, fields) }
        val body: Any? = if (one) entries.firstOrNull() else entries
        if (!pointer.config) return body
        val tool = Coordinator(context).processTaskStep("tools.get", mapOf("tool_instance_id" to toolId)).data?.get("tool_instance") as? Map<*, *>
            ?: throw IllegalStateException(s.shared("service_error_tool_instance_not_found"))
        val config = tool["config"] as? Map<*, *> ?: emptyMap<String, Any?>()
        return if (readable) buildMap {
            put(s.shared("task_object_tool"), config["name"] ?: tool["name"])
            (config["description"] as? String)?.takeIf { it.isNotBlank() }?.let { put(s.shared("task_object_description"), it) }
            fields.values.mapNotNull { field -> meaning(field, s)?.let { field.displayName to it } }.toMap().takeIf { it.isNotEmpty() }
                ?.let { put(s.shared("task_object_fields"), it) }
            put(s.shared(if (one) "task_object_entry" else "task_object_entries"), body)
        } else mapOf("tool" to tool["name"], "config" to config, "entries" to body)
    }

    /** What a field says to whoever reads it: its description, or what its values mean (a scale's bounds, a choice's options). */
    private fun meaning(field: FieldDefinition, s: StringsContext): String? {
        val config = field.config.orEmpty()
        val values = when (field.type) {
            FieldType.SCALE -> s.shared("task_object_scale").format(
                config["min"]?.toString().orEmpty() + ((config["min_label"] as? String)?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""),
                config["max"]?.toString().orEmpty() + ((config["max_label"] as? String)?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""))
            FieldType.CHOICE, FieldType.IMAGE_ZONE -> ChoiceSettings.fromConfig(config).let { choice -> choice.options.joinToString(", ") { choice.labelOf(it) } }.takeIf { it.isNotEmpty() }
            else -> null
        }
        return listOfNotNull(field.description?.takeIf { it.isNotBlank() }, values).joinToString(" ").takeIf { it.isNotEmpty() }
    }

    /** The names of what the references of [rows] designate, read once. */
    private suspend fun referenceNames(rows: List<Map<String, Any?>>, fields: Map<String, FieldDefinition>, context: Context): Map<Reference, String> {
        val paths = fields.filterValues { it.type == FieldType.REFERENCE }.keys
        return app.treelune.core.fields.referenceValueTexts(rows.flatMap { row -> paths.map { FieldReading.valueAt(row, it) } }, context)
    }

    /** The files the FILE fields of [rows] hold, by their id, read once. */
    private suspend fun files(rows: List<Map<String, Any?>>, fields: Map<String, FieldDefinition>, context: Context): Map<String, app.treelune.core.files.FileEntity> {
        val paths = fields.filterValues { it.type == FieldType.FILE }.keys
        val ids = rows.flatMap { row -> paths.flatMap { FileField.ids(FieldReading.valueAt(row, it)) } }.ifEmpty { return emptyMap() }
        return app.treelune.core.database.AppDatabase.getDatabase(context).fileDao().getByIds(ids).associateBy { it.id }
    }

    /** What a file says of itself without being opened: its name, and how long a sound or a video lasts; null when it has neither. */
    private fun said(file: app.treelune.core.files.FileEntity?, s: StringsContext): String? = listOfNotNull(file?.name,
        file?.durationMs?.let { Durations.format(it, Durations.between(DurationUnit.HOUR, DurationUnit.SECOND), s) }).joinToString(" · ").ifEmpty { null }

    /** One entry, Readable: its id, then each field it fills under its label, as the app says it; a file by its name and its length ([files]). */
    private fun readableEntry(row: Map<String, Any?>, fields: Map<String, FieldDefinition>, names: Map<Reference, String>, files: Map<String, app.treelune.core.files.FileEntity>, context: Context, s: StringsContext): Map<String, Any?> =
        buildMap {
            put("id", row["id"])
            fields.forEach { (path, field) ->
                val value = FieldReading.valueAt(row, path) ?: return@forEach
                put(field.displayName, when (field.type) {
                    // A text as it was written, its marks kept
                    FieldType.TEXT -> value.toString()
                    FieldType.REFERENCE -> ReferenceTarget.referencesOf(value).map { names[it] ?: s.shared("pointer_target_deleted") }
                        .let { list -> if (ReferenceTarget.isMultiple(field.config)) list else list.firstOrNull() }
                    FieldType.FILE -> FileField.ids(value).map { said(files[it], s) }.let { said -> if (null in said) field.formatValue(value, context) else said.joinToString(", ") }
                    else -> field.formatValue(value, context)
                })
            }
        }

    /** One entry, Technical: its id, then each field it fills under the last part of its path, its stored value. */
    private fun technicalEntry(row: Map<String, Any?>, fields: Map<String, FieldDefinition>): Map<String, Any?> = buildMap {
        put("id", row["id"])
        fields.keys.forEach { path -> FieldReading.valueAt(row, path)?.let { put(TaskSteps.keyOf(path), it) } }
    }
}

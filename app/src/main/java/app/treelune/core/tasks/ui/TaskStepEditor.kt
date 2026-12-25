package app.treelune.core.tasks.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.apis.ApiSettings
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.TextLength
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.tasks.StepBlocks
import app.treelune.core.tasks.StepConditions
import app.treelune.core.tasks.TaskSteps
import app.treelune.core.terms.Term
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.selectors.ReadingContext
import app.treelune.core.ui.selectors.TermPicker
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/** What the steps before one give, by step index: what its inputs may take from them. */
internal typealias Earlier = List<Pair<Int, List<TaskSteps.Output>>>

/**
 * What a trigger gives the Task's runs, which an input may take: the fields of the entry written
 * by path (TaskSteps.receivedFields), the values of the event emitted by name
 * (TaskSteps.receivedValues); each null when no trigger gives it.
 */
internal data class Receivable(val entry: Map<String, FieldDefinition>?, val values: Map<String, FieldDefinition>?)

internal val LocalReceived = androidx.compose.runtime.staticCompositionLocalOf { Receivable(null, null) }

/** The fields of the element a repeated step stands at, by name (TaskSteps.itemFields); null when it is not repeated. */
private val LocalItems = androidx.compose.runtime.staticCompositionLocalOf<Map<String, FieldDefinition>?> { null }

/** Whether the step repeats over a list found by a path (TaskSteps.ValuePath): its elements' fields are named by hand, no declaration giving them. */
private val LocalAnyItem = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * The form of one step, [step] in its stored form (TaskSteps), its kind already chosen: what it
 * names (an API, a tool, an operation, a routine), then each of its inputs (StepInput).
 */
@Composable
internal fun StepEditor(step: JSONObject, earlier: Earlier, onChange: (JSONObject) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    fun with(change: JSONObject.() -> Unit) = onChange(JSONObject(step.toString()).apply(change))
    // Those of an entry ask its tool; read again as what the step repeats over changes
    val repeated = step.optJSONObject(TaskSteps.FOR_EACH)?.toString()
    var items by remember { mutableStateOf<Map<String, FieldDefinition>?>(null) }
    LaunchedEffect(repeated, earlier) { items = TaskSteps.itemFields(step, earlier.map { it.second }, context, s) }
    val anyItem = TaskSteps.repeats(step) && items == null && TaskSteps.entriesRepeated(step) == null
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        ForEach(step, earlier, s, ::with)
        androidx.compose.runtime.CompositionLocalProvider(LocalItems provides items, LocalAnyItem provides anyItem) {
            when (step.optString(TaskSteps.KIND)) {
                TaskSteps.CALL_API -> CallApi(step, earlier, s, ::with)
                TaskSteps.CREATE_ENTRY, TaskSteps.UPDATE_ENTRY -> WriteEntry(step, earlier, s, ::with)
                TaskSteps.TOOL_OPERATION -> ToolOperation(step, earlier, s, ::with)
                TaskSteps.RUN_ROUTINE -> RunRoutine(step, earlier, s, ::with)
                TaskSteps.EMIT_EVENT -> EmitEvent(step, earlier, s, ::with)
                TaskSteps.ASSEMBLE -> AssembleEditor(step, earlier, s, ::with)
                TaskSteps.BACKGROUND -> BackgroundStep(step, s, ::with)
            }
            if (step.optString(TaskSteps.KIND).isNotEmpty()) StepWhen(step, earlier, s, ::with)
        }
    }
}

/**
 * Whether the step is made once, once per entry of a tool's selection, or once per element of a
 * list an earlier step's API answers, when one does (`for_each`). Another list leaves the fields read of the element as
 * they are: the check names one the new list's elements do not have.
 */
@Composable
private fun ForEach(step: JSONObject, earlier: Earlier, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    // A declared list, or an object holding one at a path (an API's answer)
    val lists = earlier.flatMap { (index, outputs) ->
        outputs.filter { it.type == ApiSettings.LIST || it.type == ApiSettings.OBJECT }.map { output ->
            JSONObject().put(TaskSteps.RESULT, JSONObject().put(TaskSteps.STEP, index).put(TaskSteps.VALUE, output.value)).toString() to
                s.shared("task_input_result").format(index + 1, outputName(output, s))
        }
    }
    val chosen = step.optJSONObject(TaskSteps.FOR_EACH)
    // The list chosen, by its value without the path, which the field under it holds
    val value = chosen?.optJSONObject(TaskSteps.RESULT)?.optString(TaskSteps.VALUE)
    val selection = TaskSteps.entriesRepeated(step)
    val shown = if (selection != null) ENTRIES else chosen?.let { JSONObject(it.toString()).apply { value?.let { v -> optJSONObject(TaskSteps.RESULT)?.put(TaskSteps.VALUE, TaskSteps.ValuePath.head(v)) } }.toString() } ?: ONCE
    Choice(s.shared("task_for_each"), listOf(ONCE to s.shared("task_for_each_once"), ENTRIES to s.shared("task_for_each_entries")) + lists, shown) { key ->
        with {
            when (key) {
                ONCE -> remove(TaskSteps.FOR_EACH)
                ENTRIES -> if (selection == null) put(TaskSteps.FOR_EACH, JSONObject().put(TaskSteps.SELECTION, JSONObject()))
                else -> put(TaskSteps.FOR_EACH, JSONObject(key))
            }
        }
    }
    if (selection != null) {
        // Each entry is read whole: no field to keep
        app.treelune.core.ui.selectors.SelectionSetting(s.shared("task_for_each_entries"), selection.takeIf { it.length() > 0 }, s.shared("task_reference_run"), { picked ->
            with { put(TaskSteps.FOR_EACH, JSONObject().put(TaskSteps.SELECTION, picked?.apply { remove("fields") } ?: JSONObject())) }
        }, offerPeriod = true, offerFields = false)
        return
    }
    val type = chosen?.optJSONObject(TaskSteps.RESULT)?.let { result ->
        earlier.firstOrNull { it.first == result.optInt(TaskSteps.STEP, -1) }?.second?.firstOrNull { it.value == value?.let { v -> TaskSteps.ValuePath.head(v) } }?.type
    }
    if (type == ApiSettings.OBJECT && value != null) PathField(value, s) { next ->
        with { optJSONObject(TaskSteps.FOR_EACH)?.optJSONObject(TaskSteps.RESULT)?.put(TaskSteps.VALUE, next) }
    }
}

/**
 * The path into the object [value] names (TaskSteps.ValuePath, `answer.session.title`): its
 * first part kept, the rest typed; empty, the object whole.
 */
@Composable
private fun PathField(value: String, s: StringsContext, onChange: (String) -> Unit) {
    val head = TaskSteps.ValuePath.head(value)
    UI.FormField(label = s.shared("task_input_path"), value = TaskSteps.ValuePath.rest(value).orEmpty(),
        onChange = { rest -> onChange(rest.trim().trim('.').let { if (it.isEmpty()) head else "$head.$it" }) }, required = false)
}

/** What an earlier step gives, as the screen names it: a value by its name, an API's whole answer and an entry created by theirs. */
private fun outputName(output: TaskSteps.Output, s: StringsContext): String = when (output.value) {
    null -> s.shared("task_output_entry")
    app.treelune.core.apis.ApiSettings.ANSWER -> s.shared("task_output_answer")
    else -> output.value
}

/** A choice among [options] (id to label), [selected] by its id. */
@Composable
private fun Choice(label: String, options: List<Pair<String, String>>, selected: String?, onSelect: (String) -> Unit) {
    UI.FormSelection(label = label, options = options.map { it.second }, selected = options.firstOrNull { it.first == selected }?.second ?: "",
        onSelect = { chosen -> options.firstOrNull { it.second == chosen }?.let { onSelect(it.first) } }, required = true)
}

@Composable
private fun CallApi(step: JSONObject, earlier: Earlier, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val context = LocalContext.current
    var apis by remember { mutableStateOf<List<Map<*, *>>>(emptyList()) }
    LaunchedEffect(Unit) {
        apis = (Coordinator(context).processUserAction("apis.list").data?.get("apis") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
    }
    val apiId = step.optString(TaskSteps.API_ID).ifEmpty { null }
    Choice(s.shared("task_step_api"), apis.map { it["id"] as String to it["name"] as String }, apiId) { id ->
        with { put(TaskSteps.API_ID, id); put(TaskSteps.INPUTS, JSONObject()) }
    }
    if (apiId == null) return
    // The API's inputs, each of its type; a list's filled by entries
    var inputs by remember(apiId) { mutableStateOf<List<FieldDefinition>>(emptyList()) }
    var lists by remember(apiId) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(apiId) {
        @Suppress("UNCHECKED_CAST")
        val config = (Coordinator(context).processUserAction("apis.get", mapOf("api_id" to apiId)).data?.get("config") as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
        inputs = config?.let { ApiSettings.inputFields(it) }.orEmpty()
        lists = config?.let { ApiSettings.listInputs(it) }.orEmpty()
    }
    val given = step.optJSONObject(TaskSteps.INPUTS) ?: JSONObject()
    Inputs(given, inputs.filter { it.name !in lists }, earlier, s, described = true) { next ->
        // The lists stay as they are beside the others
        with { put(TaskSteps.INPUTS, JSONObject(next.toString()).apply { lists.forEach { name -> given.optJSONObject(name)?.let { put(name, it) } } }) }
    }
    lists.forEach { name ->
        ListInput(name, given.optJSONObject(name)?.optJSONObject(TaskSteps.SELECTION), s) { selection ->
            with { put(TaskSteps.INPUTS, JSONObject(given.toString()).apply { if (selection == null) remove(name) else put(name, JSONObject().put(TaskSteps.SELECTION, selection)) }) }
        }
    }
}

/**
 * An API's input [name] that takes a list (`selection`): a tool's entries or one of its views, their period and
 * filters, the fields of each sent, and whether each goes with its id.
 */
@Composable
private fun ListInput(name: String, selection: JSONObject?, s: StringsContext, onChange: (JSONObject?) -> Unit) {
    val fields = selection?.optJSONArray("fields")?.let { list -> (0 until list.length()).map { list.optString(it) } }.orEmpty()
    val withId = TaskSteps.ENTRY_ID in fields
    app.treelune.core.ui.selectors.SelectionSetting(name, selection?.let { JSONObject(it.toString()).apply {
        // The picker knows the tool's fields: the entry's id is chosen beside it
        put("fields", org.json.JSONArray(fields - TaskSteps.ENTRY_ID))
    } }, s.shared("task_reference_run"), { picked ->
        onChange(picked?.apply { if (withId) put("fields", (optJSONArray("fields") ?: org.json.JSONArray()).put(TaskSteps.ENTRY_ID)) })
    }, offerPeriod = true, offerViews = true, offerViewFields = true)
    if (selection != null) UI.Checkbox(checked = withId, onCheckedChange = { on ->
        val next = if (on) fields + TaskSteps.ENTRY_ID else fields - TaskSteps.ENTRY_ID
        onChange(JSONObject(selection.toString()).put("fields", org.json.JSONArray(next)))
    }, label = s.shared("task_list_with_id"))
}

/** A tool, chosen through the browser among the app's. */
@Composable
private fun ToolChoice(step: JSONObject, s: StringsContext, onChoose: (String) -> Unit) {
    val context = LocalContext.current
    val id = step.optString(TaskSteps.TOOL_INSTANCE_ID).ifEmpty { null }
    FieldInput(
        FieldDefinition("tool", s.shared("task_step_tool"), null, FieldType.REFERENCE, false,
            mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.TOOL_INSTANCE.name)))),
        id?.let { mapOf("kind" to ReferenceKind.TOOL_INSTANCE.name, "id" to it) },
        { value -> ReferenceTarget.referenceOf(value)?.id?.let(onChoose) },
        context, required = true
    )
}

/** An entry of tool [toolId], given as a constant (the browser) or the entry an earlier step created. */
private fun entryField(toolId: String, s: StringsContext) = FieldDefinition(TaskSteps.ENTRY, s.shared("task_step_entry"), null, FieldType.REFERENCE, false,
    mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.ENTRY.name), ReferenceTarget.TOOL_INSTANCES to listOf(toolId))))

@Composable
private fun WriteEntry(step: JSONObject, earlier: Earlier, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val context = LocalContext.current
    ToolChoice(step, s) { id -> with { put(TaskSteps.TOOL_INSTANCE_ID, id); put(TaskSteps.VALUES, JSONObject()); remove(TaskSteps.ENTRY) } }
    val toolId = step.optString(TaskSteps.TOOL_INSTANCE_ID).ifEmpty { return }
    if (step.optString(TaskSteps.KIND) == TaskSteps.UPDATE_ENTRY) {
        StepInput(step.optJSONObject(TaskSteps.ENTRY), entryField(toolId, s), earlier, s, optional = false) { input ->
            with { if (input == null) remove(TaskSteps.ENTRY) else put(TaskSteps.ENTRY, input) }
        }
    }
    var fields by remember(toolId) { mutableStateOf<List<FieldDefinition>>(emptyList()) }
    LaunchedEffect(toolId) {
        fields = try {
            TaskSteps.writableFields(toolId, context, s).map { (path, field) -> field.copy(name = path) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            emptyList()
        }
    }
    Inputs(step.optJSONObject(TaskSteps.VALUES) ?: JSONObject(), fields, earlier, s) { with { put(TaskSteps.VALUES, it) } }
    if (step.optString(TaskSteps.KIND) == TaskSteps.CREATE_ENTRY) Existing(step, fields, s, with)
    Append(step, fields, s, with)
}

/**
 * The text fields whose value is added on a line after what they hold (`append`), rather than
 * put in its place: on a step that changes an entry, `update_entry` or `create_entry` changing
 * one already there.
 */
@Composable
private fun Append(step: JSONObject, fields: List<FieldDefinition>, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val changes = step.optString(TaskSteps.KIND) == TaskSteps.UPDATE_ENTRY || step.optJSONObject(TaskSteps.EXISTING)?.optString(TaskSteps.THEN) == TaskSteps.UPDATE
    val given = step.optJSONObject(TaskSteps.VALUES) ?: JSONObject()
    val texts = fields.filter { it.type == FieldType.TEXT && given.has(it.name) }
    val append = step.optJSONArray(TaskSteps.APPEND)?.let { list -> (0 until list.length()).map { list.optString(it) } }.orEmpty()
    // Nothing changed, nothing added to
    LaunchedEffect(changes) { if (!changes && append.isNotEmpty()) with { remove(TaskSteps.APPEND) } }
    if (!changes) return
    if (texts.isEmpty()) return
    UI.Text(s.shared("task_append"), TextType.LABEL)
    texts.forEach { field ->
        UI.Checkbox(checked = field.name in append, onCheckedChange = { on ->
            val next = if (on) append + field.name else append - field.name
            with { if (next.isEmpty()) remove(TaskSteps.APPEND) else put(TaskSteps.APPEND, org.json.JSONArray(next)) }
        }, label = field.displayName)
    }
}

/**
 * What a `create_entry` step does when an entry of its tool already holds, in a field it writes,
 * the value it writes there (`existing`): nothing chosen, it always creates one; otherwise it
 * leaves that entry as it is, or changes it.
 */
@Composable
private fun Existing(step: JSONObject, fields: List<FieldDefinition>, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val given = step.optJSONObject(TaskSteps.VALUES) ?: JSONObject()
    val offered = fields.filter { given.has(it.name) }
    val existing = step.optJSONObject(TaskSteps.EXISTING)
    if (offered.isEmpty() && existing == null) return
    Choice(s.shared("task_existing"), listOf(ALWAYS to s.shared("task_existing_none")) + offered.map { it.name to it.displayName },
        existing?.optString(TaskSteps.FIELD) ?: ALWAYS) { key ->
        with {
            if (key == ALWAYS) remove(TaskSteps.EXISTING)
            else put(TaskSteps.EXISTING, JSONObject().put(TaskSteps.FIELD, key).put(TaskSteps.THEN, existing?.optString(TaskSteps.THEN)?.ifEmpty { null } ?: TaskSteps.SKIP))
        }
    }
    if (existing == null) return
    Choice(s.shared("task_existing_then"), listOf(TaskSteps.SKIP to s.shared("task_existing_skip"), TaskSteps.UPDATE to s.shared("task_existing_update"), TaskSteps.STOP to s.shared("task_existing_stop")),
        existing.optString(TaskSteps.THEN)) { then -> with { put(TaskSteps.EXISTING, JSONObject(existing.toString()).put(TaskSteps.THEN, then)) } }
}

private const val ALWAYS = "always"

@Composable
private fun ToolOperation(step: JSONObject, earlier: Earlier, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val context = LocalContext.current
    ToolChoice(step, s) { id -> with { put(TaskSteps.TOOL_INSTANCE_ID, id); remove(TaskSteps.OPERATION); put(TaskSteps.PARAMS, JSONObject()) } }
    val toolId = step.optString(TaskSteps.TOOL_INSTANCE_ID).ifEmpty { return }
    var tooltype by remember(toolId) { mutableStateOf<String?>(null) }
    LaunchedEffect(toolId) {
        tooltype = (Coordinator(context).processUserAction("tools.get", mapOf("tool_instance_id" to toolId)).data?.get("tool_instance") as? Map<*, *>)?.get("tooltype") as? String
    }
    val type = tooltype?.let { ToolTypeManager.getToolType(it) } ?: return
    val operations = remember(type) { type.getOperations(context) }
    if (operations.isEmpty()) {
        UI.Text(s.shared("task_step_no_operation"), TextType.CAPTION)
        return
    }
    val chosen = step.optString(TaskSteps.OPERATION).ifEmpty { null }
    Choice(s.shared("task_step_operation"), operations.map { it.name to it.description }, chosen) { name ->
        with { put(TaskSteps.OPERATION, name); put(TaskSteps.PARAMS, JSONObject()) }
    }
    val operation = operations.firstOrNull { it.name == chosen } ?: return
    // An entry's id is chosen as an entry of the tool, never typed
    val params = operation.params.filterIsInstance<app.treelune.core.fields.settings.SettingNode.Field>().map { node ->
        if (node.definition.name == "id") entryField(toolId, s).copy(name = "id", displayName = node.definition.displayName) else node.definition
    }
    Inputs(step.optJSONObject(TaskSteps.PARAMS) ?: JSONObject(), params, earlier, s) { with { put(TaskSteps.PARAMS, it) } }
}

@Composable
private fun RunRoutine(step: JSONObject, earlier: Earlier, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val context = LocalContext.current
    var routines by remember { mutableStateOf<List<Map<*, *>>>(emptyList()) }
    LaunchedEffect(Unit) {
        routines = (Coordinator(context).processUserAction("routines.list_all").data?.get("routines") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
    }
    Choice(s.shared("task_step_routine"), routines.map { it["id"] as String to it["name"] as String }, step.optString(TaskSteps.ROUTINE_ID).ifEmpty { null }) { id ->
        with { put(TaskSteps.ROUTINE_ID, id) }
    }
    UI.Text(s.shared("task_step_blocks"), TextType.LABEL)
    UI.Text(s.shared("task_step_blocks_help"), TextType.CAPTION)
    StepBlocksEditor(step, earlier, s) { blocks -> with { put(StepBlocks.BLOCKS, StepBlocks.toJson(blocks)) } }
}

/**
 * What a `run_routine` step joins to its routine's message (StepBlocks), in the frame of a
 * routine's own blocks (BlockCard), reordered by their handle: a text, a pointer to a thing
 * chosen, an entry the run gives — joined whole or only mentioned —, a value it reads.
 */
@Composable
private fun StepBlocksEditor(step: JSONObject, earlier: Earlier, s: StringsContext, onChange: (List<StepBlocks.Block>) -> Unit) {
    // Each block with an id of the screen's alone, for the reorder to follow it
    var items by remember {
        mutableStateOf(try { StepBlocks.of(step) } catch (e: IllegalArgumentException) { emptyList() }.map { java.util.UUID.randomUUID().toString() to it })
    }
    fun update(next: List<Pair<String, StepBlocks.Block>>) {
        items = next
        onChange(next.map { it.second })
    }
    fun replace(id: String, block: StepBlocks.Block) = update(items.map { if (it.first == id) id to block else it })
    var pointing by remember { mutableStateOf(false) }
    val received = LocalReceived.current

    UI.ReorderableColumn(
        items = items,
        key = { it.first },
        spacing = UI.Space.S,
        onMove = { from, to -> update(items.toMutableList().apply { add(to, removeAt(from)) }) }
    ) { _, (id, block) ->
        app.treelune.core.ai.ui.components.BlockCard(
            isActive = false,
            onActivate = {},
            onDelete = { update(items.filter { it.first != id }) },
            bar = { end -> DragBar(end) }
        ) {
            when (block) {
                is StepBlocks.Block.Fixed -> if (block.json.optString(StepBlocks.TYPE) == StepBlocks.TEXT) {
                    UI.FormField(required = false, label = "", labelAbove = false, value = block.json.optString(StepBlocks.TEXT),
                        onChange = { text -> replace(id, StepBlocks.Block.Fixed(JSONObject().put(StepBlocks.TYPE, StepBlocks.TEXT).put(StepBlocks.TEXT, text))) },
                        fieldType = app.treelune.core.ui.FieldType.TEXT_UNLIMITED)
                } else {
                    // A pointer is chosen anew to be changed, as in a routine's message
                    app.treelune.core.ai.ui.components.EnrichmentBlockContent(
                        app.treelune.core.ai.data.MessageSegment.EnrichmentBlock(app.treelune.core.ai.data.EnrichmentType.POINTER,
                            block.json.optJSONObject(StepBlocks.POINTER)?.toString() ?: "{}"),
                        onEdit = { pointing = true }
                    )
                }
                is StepBlocks.Block.Entry -> Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    StepInput(block.input.takeIf { it.length() > 0 }, blockEntryField(s), earlier, s, optional = false) { input ->
                        replace(id, block.copy(input = input ?: JSONObject()))
                    }
                    Choice(s.shared("task_block_attach"), listOf(ATTACHED to s.shared("task_block_attached"), MENTIONED to s.shared("task_block_mentioned")),
                        if (block.attach) ATTACHED else MENTIONED) { chosen -> replace(id, block.copy(attach = chosen == ATTACHED)) }
                }
                is StepBlocks.Block.Value -> StepInput(block.input.takeIf { it.length() > 0 }, blockValueField(s), earlier, s, optional = false) { input ->
                    replace(id, StepBlocks.Block.Value(input ?: JSONObject()))
                }
            }
        }
    }

    // What a block can be, each added at the end
    Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        UI.Button(type = ButtonType.DEFAULT, onClick = {
            update(items + (java.util.UUID.randomUUID().toString() to StepBlocks.Block.Fixed(JSONObject().put(StepBlocks.TYPE, StepBlocks.TEXT).put(StepBlocks.TEXT, ""))))
        }) { UI.Text(s.shared("task_block_text"), TextType.LABEL) }
        UI.Button(type = ButtonType.DEFAULT, onClick = { pointing = true }) { UI.Text(s.shared("task_block_pointer"), TextType.LABEL) }
        UI.Button(type = ButtonType.DEFAULT, onClick = {
            // The entry a trigger gives, when one does
            val input = if (received.entry != null) JSONObject().put(TaskSteps.RECEIVED, JSONObject()) else JSONObject()
            update(items + (java.util.UUID.randomUUID().toString() to StepBlocks.Block.Entry(input, attach = true)))
        }) { UI.Text(s.shared("task_block_entry"), TextType.LABEL) }
        UI.Button(type = ButtonType.DEFAULT, onClick = {
            update(items + (java.util.UUID.randomUUID().toString() to StepBlocks.Block.Value(JSONObject())))
        }) { UI.Text(s.shared("task_block_value"), TextType.LABEL) }
    }

    if (pointing) app.treelune.core.ui.selectors.PointerSelector(
        reference = s.shared("task_reference_run"),
        onDismiss = { pointing = false },
        onConfirm = { config ->
            pointing = false
            update(items + (java.util.UUID.randomUUID().toString() to StepBlocks.Block.Fixed(
                JSONObject().put(StepBlocks.TYPE, StepBlocks.POINTER).put(StepBlocks.POINTER, JSONObject(config)))))
        }
    )
}

/** The field an entry block's input fills: an entry, of any tool. */
internal fun blockEntryField(s: StringsContext) = FieldDefinition(StepBlocks.ENTRY, s.shared("task_block_entry"), null, FieldType.REFERENCE, false,
    mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.ENTRY.name))))

/** The field a value block's input fills: a text, as long as it is. */
internal fun blockValueField(s: StringsContext) = FieldDefinition(StepBlocks.VALUE, s.shared("task_block_value"), null, FieldType.TEXT, false,
    mapOf("length" to TextLength.UNLIMITED.name))

private const val ATTACHED = "attached"
private const val MENTIONED = "mentioned"

/**
 * The event a step emits, chosen through the app's browser, in its zone — two events of one name
 * told apart, a new one made there (« New event… ») —, then each value it carries.
 */
@Composable
private fun EmitEvent(step: JSONObject, earlier: Earlier, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val context = LocalContext.current
    val chosen = step.optString(TaskSteps.EVENT_ID).ifEmpty { null }
    FieldInput(
        FieldDefinition("event", s.shared("task_step_event"), null, FieldType.REFERENCE, false,
            mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.EVENT.name)))),
        chosen?.let { mapOf("kind" to ReferenceKind.EVENT.name, "id" to it) },
        { value -> ReferenceTarget.referenceOf(value)?.id?.let { id -> with { put(TaskSteps.EVENT_ID, id); remove(TaskSteps.INPUTS) } } },
        context, required = true
    )
    // Read again as the choice changes: the event may have just been made in the browser
    var events by remember { mutableStateOf<List<Map<*, *>>>(emptyList()) }
    LaunchedEffect(chosen) {
        events = (Coordinator(context).processUserAction("events.list").data?.get("events") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
    }
    val event = events.firstOrNull { it["id"] == chosen } ?: return
    val values = remember(event) { app.treelune.core.events.EventValues.read(JsonUtils.toJSONArray(event["values"] as? List<*> ?: emptyList<Any>()).toString()) }
    // Every value it declares is given: none is left out
    val inputs = step.optJSONObject(TaskSteps.INPUTS) ?: JSONObject()
    values.forEach { value ->
        val field = app.treelune.core.events.EventValues.field(value)
        StepInput(inputs.optJSONObject(value.name), field, earlier, s, optional = false) { input ->
            with { put(TaskSteps.INPUTS, JSONObject(inputs.toString()).apply { if (input == null) remove(value.name) else put(value.name, input) }) }
        }
    }
}

/**
 * The inputs of [fields], each its own input in [inputs] by name; one left empty is not given.
 * [described], each says under its name what its field's description does.
 */
@Composable
private fun Inputs(inputs: JSONObject, fields: List<FieldDefinition>, earlier: Earlier, s: StringsContext, described: Boolean = false, onChange: (JSONObject) -> Unit) {
    fields.forEach { field ->
        StepInput(inputs.optJSONObject(field.name), field, earlier, s, optional = true, help = field.description.takeIf { described }) { input ->
            onChange(JSONObject(inputs.toString()).apply { if (input == null) remove(field.name) else put(field.name, input) })
        }
    }
}

/**
 * One input of a step (TaskSteps.Input): nothing when [optional], a term — a value of [field]'s
 * type, a reading, a variable (TermPicker), among [termKinds] —, or what an earlier step gave. A
 * file is never a value written here: it is followed in an entry, or comes from an API. An instant
 * may also be a time placed in the day of another (DayAtInput), unless [placing] says this input
 * is already the instant such a time is placed by. A value may be drawn at random at each run where
 * [field] takes one (FieldDraw), but where it is [judged], a side of a condition. [help], when
 * given, says under its name what goes in it.
 */
@Composable
internal fun StepInput(input: JSONObject?, field: FieldDefinition, earlier: Earlier, s: StringsContext, optional: Boolean,
                       termKinds: Set<Term.Kind>? = null, placing: Boolean = false, judged: Boolean = false, help: String? = null, onChange: (JSONObject?) -> Unit) {
    val results = earlier.flatMap { (index, outputs) ->
        // A list is what a step repeats over, never a value
        outputs.filter { (it.value == null) == (field.type == FieldType.REFERENCE) && it.type != ApiSettings.LIST }.map { output ->
            JSONObject().put(TaskSteps.RESULT, JSONObject().put(TaskSteps.STEP, index).apply { output.value?.let { put(TaskSteps.VALUE, it) } }) to
                s.shared("task_input_result").format(index + 1, outputName(output, s))
        }
    }
    // A value of its type, or a number where a text goes
    fun fits(read: FieldDefinition) = read.type == field.type || (field.type == FieldType.TEXT && read.type == FieldType.NUMERIC)
    // The entry a trigger gives, for an entry; its fields of the same type
    val given = LocalReceived.current
    val receivable = when {
        given.entry == null -> emptyList()
        else -> listOfNotNull((JSONObject().put(TaskSteps.RECEIVED, JSONObject()) to s.shared("task_input_received_entry")).takeIf { field.type == FieldType.REFERENCE }) +
            given.entry.filterValues { fits(it) }.map { (path, definition) ->
                JSONObject().put(TaskSteps.RECEIVED, JSONObject().put(TaskSteps.FIELD, path)) to s.shared("task_input_received_field").format(definition.displayName)
            }
    } + given.values.orEmpty().filterValues { fits(it) }.map { (name, definition) ->
        JSONObject().put(TaskSteps.RECEIVED, JSONObject().put(TaskSteps.VALUE, name)) to s.shared("task_input_received_value").format(definition.displayName)
    }
    // The fields of the element a repeated step stands at, of the same type; named by hand for a list found by a path
    val anyItem = LocalAnyItem.current
    val items = if (anyItem) listOf(JSONObject().put(TaskSteps.ITEM, JSONObject().put(TaskSteps.FIELD, "")) to s.shared("task_input_item"))
        else LocalItems.current.orEmpty().filterValues { fits(it) }.map { (name, definition) ->
            JSONObject().put(TaskSteps.ITEM, JSONObject().put(TaskSteps.FIELD, name)) to s.shared("task_input_item_field").format(definition.displayName)
        }
    val sources = listOfNotNull(
        (NONE to s.shared("task_input_none")).takeIf { optional },
        (ITEM to s.shared("task_input_item")).takeIf { items.isNotEmpty() },
        TERM to s.shared(if (field.type == FieldType.REFERENCE) "task_input_entry" else "task_input_term"),
        (RESULT to s.shared("task_input_from_step")).takeIf { results.isNotEmpty() },
        (RECEIVED to s.shared("task_input_received")).takeIf { receivable.isNotEmpty() },
        (DAY_AT to s.shared("task_input_day_at")).takeIf { field.type == FieldType.DATETIME && !placing }
    )
    val source = when {
        input == null -> if (optional) NONE else TERM
        input.has(TaskSteps.RESULT) -> RESULT
        input.has(TaskSteps.RECEIVED) -> RECEIVED
        input.has(TaskSteps.ITEM) -> ITEM
        input.has(TaskSteps.DAY_AT) -> DAY_AT
        else -> TERM
    }
    UI.Text(field.displayName, TextType.LABEL)
    help?.let { UI.Text(it, TextType.CAPTION) }
    if (sources.size > 1) Choice(s.shared("task_input_source"), sources, source) { chosen ->
        onChange(when (chosen) {
            NONE -> null
            RESULT -> results.first().first
            RECEIVED -> receivable.first().first
            ITEM -> items.first().first
            // Placed by default in the day of the first instant the run gives, the trigger's first
            DAY_AT -> JSONObject().put(TaskSteps.DAY_AT, JSONObject().put(TaskSteps.TIME, JSONObject())
                .put(TaskSteps.FROM, receivable.firstOrNull()?.first ?: results.firstOrNull()?.first ?: JSONObject()))
            else -> JSONObject()
        })
    }
    when (source) {
        RESULT -> {
            // The value chosen, by its name without the path, which the field under it holds
            val result = input!!.getJSONObject(TaskSteps.RESULT)
            val value = result.optString(TaskSteps.VALUE).ifEmpty { null }
            val shown = JSONObject(input.toString()).apply { value?.let { getJSONObject(TaskSteps.RESULT).put(TaskSteps.VALUE, TaskSteps.ValuePath.head(it)) } }
            Choice(s.shared("task_input_from_step"), results.map { it.first.toString() to it.second }, shown.toString()) { onChange(JSONObject(it)) }
            val type = earlier.firstOrNull { it.first == result.optInt(TaskSteps.STEP, -1) }?.second?.firstOrNull { it.value == value?.let { v -> TaskSteps.ValuePath.head(v) } }?.type
            if (type == ApiSettings.OBJECT && value != null) PathField(value, s) { next ->
                onChange(JSONObject(input.toString()).apply { getJSONObject(TaskSteps.RESULT).put(TaskSteps.VALUE, next) })
            }
        }
        RECEIVED -> Choice(s.shared("task_input_received"), receivable.map { it.first.toString() to it.second }, input.toString()) { onChange(JSONObject(it)) }
        ITEM -> if (anyItem) UI.FormField(label = s.shared("task_input_item_path"), value = input?.optJSONObject(TaskSteps.ITEM)?.optString(TaskSteps.FIELD).orEmpty(),
            onChange = { onChange(JSONObject().put(TaskSteps.ITEM, JSONObject().put(TaskSteps.FIELD, it.trim()))) }, required = true)
            else Choice(s.shared("task_input_item"), items.map { it.first.toString() to it.second }, input.toString()) { onChange(JSONObject(it)) }
        DAY_AT -> DayAtInput(input!!.getJSONObject(TaskSteps.DAY_AT), earlier, s) { onChange(JSONObject().put(TaskSteps.DAY_AT, it)) }
        TERM -> if (field.type == FieldType.REFERENCE) {
            // An entry designated: stored as a constant, read as its id when the step runs
            val context = LocalContext.current
            FieldInput(field, input?.opt(Term.Kind.CONSTANT.key)?.let { JsonUtils.toValue(it) }, { value -> onChange(value?.let { Term.Constant(it).toJson() }) }, context, required = true)
        } else TermPicker(input ?: JSONObject(), field, { onChange(it) }, s, ReadingContext(s.shared("task_reference_run")),
            kinds = termKinds ?: if (field.type == FieldType.FILE) setOf(Term.Kind.READING) else Term.Kind.entries.toSet() - (if (judged) setOf(Term.Kind.DRAW) else emptySet()))
    }
}

/**
 * A time of day placed in the app's day of an instant (TaskSteps.Input.DayAt), [placed] its
 * stored body: the time, any input of a Time field; the instant whose day it is, any input of an
 * instant but a constant, which says no moment of the run; the day, so many days away from that
 * one, the day itself by default.
 */
@Composable
private fun DayAtInput(placed: JSONObject, earlier: Earlier, s: StringsContext, onChange: (JSONObject) -> Unit) {
    fun with(change: JSONObject.() -> Unit) = onChange(JSONObject(placed.toString()).apply(change))
    val time = remember { FieldDefinition(TaskSteps.TIME, s.shared("task_day_at_time"), null, FieldType.TIME, false, null) }
    val from = remember { FieldDefinition(TaskSteps.FROM, s.shared("task_day_at_from"), null, FieldType.DATETIME, false, null) }
    StepInput(placed.optJSONObject(TaskSteps.TIME)?.takeIf { it.length() > 0 }, time, earlier, s, optional = false) { input ->
        with { put(TaskSteps.TIME, input ?: JSONObject()) }
    }
    StepInput(placed.optJSONObject(TaskSteps.FROM)?.takeIf { it.length() > 0 }, from, earlier, s, optional = false,
        termKinds = setOf(Term.Kind.READING), placing = true) { input ->
        with { put(TaskSteps.FROM, input ?: JSONObject()) }
    }
    // A week either way, and whatever the AI wrote beyond it
    val offset = placed.optInt(TaskSteps.OFFSET, 0)
    val offsets = ((-7..7) + offset).distinct().sorted()
    Choice(s.shared("task_day_at_offset"), offsets.map { it.toString() to dayOffsetLabel(it, s) }, offset.toString()) { key ->
        with { if (key.toInt() == 0) remove(TaskSteps.OFFSET) else put(TaskSteps.OFFSET, key.toInt()) }
    }
}

/** The day so many days away from another, as said: the day itself, the day before, 3 days after. */
private fun dayOffsetLabel(offset: Int, s: StringsContext): String = when {
    offset == 0 -> s.shared("task_day_at_same_day")
    offset == -1 -> s.shared("task_day_at_day_before")
    offset == 1 -> s.shared("task_day_at_day_after")
    offset < 0 -> s.shared("task_day_at_days_before").format(-offset)
    else -> s.shared("task_day_at_days_after").format(offset)
}

private const val NONE = "none"
private const val TERM = "term"
private const val RESULT = "result"
private const val RECEIVED = "received"
private const val ITEM = "item"
private const val DAY_AT = "day_at"
private const val ONCE = "once"
private const val ENTRIES = "entries"

/**
 * The conditions of [step] (StepConditions), « Only if »: each what the step reads on the left —
 * a field of the entry or a value a trigger gives, a value an earlier step gave, a variable or a
 * reading —, the operators its type takes, then the side or two on the right, an input of that
 * type (StepInput). All holding, the step runs, or at least one, the list then kept as one
 * element `{"any": […]}` (Conditions); added by +, removed by its delete button. A combination deeper than
 * that, the AI's, is said, not drawn.
 */
@Composable
private fun StepWhen(step: JSONObject, earlier: Earlier, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val stored = step.optJSONArray(StepConditions.WHEN) ?: org.json.JSONArray()
    val Conditions = app.treelune.core.conditions.Conditions
    // At least one: the list held in one element {"any": […]}
    val anyOne = stored.length() == 1 && stored.optJSONObject(0)?.has(Conditions.ANY) == true
    val list = if (anyOne) stored.getJSONObject(0).getJSONArray(Conditions.ANY) else stored
    UI.Text(s.shared("task_when"), TextType.LABEL)
    UI.Text(s.shared("task_when_help"), TextType.CAPTION)
    if ((0 until list.length()).any { list.optJSONObject(it)?.let { c -> Conditions.isCombined(c) } == true }) {
        UI.Text(s.shared("condition_nested"), TextType.CAPTION)
        return
    }
    fun put(next: org.json.JSONArray, any: Boolean = anyOne) = with {
        when {
            next.length() == 0 -> remove(StepConditions.WHEN)
            any && next.length() > 1 -> put(StepConditions.WHEN, org.json.JSONArray().put(JSONObject().put(Conditions.ANY, next)))
            else -> put(StepConditions.WHEN, next)
        }
    }
    if (list.length() > 1) {
        Choice(s.shared("condition_join"), listOf(Conditions.ALL to s.shared("condition_join_all"), Conditions.ANY to s.shared("condition_join_any")),
            if (anyOne) Conditions.ANY else Conditions.ALL) { key -> put(org.json.JSONArray(list.toString()), any = key == Conditions.ANY) }
    }
    for (index in 0 until list.length()) {
        val condition = list.optJSONObject(index) ?: JSONObject()
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(modifier = androidx.compose.ui.Modifier.weight(1f)) {
                    UI.Text(s.shared("task_when_line").format(index + 1), TextType.STRONG)
                }
                UI.ActionButton(action = app.treelune.core.ui.ButtonAction.DELETE, display = app.treelune.core.ui.ButtonDisplay.ICON, size = app.treelune.core.ui.Size.S, onClick = {
                    put(org.json.JSONArray().apply { for (i in 0 until list.length()) if (i != index) put(list.get(i)) })
                })
            }
            StepCondition(condition, earlier, s) { next -> put(org.json.JSONArray(list.toString()).put(index, next)) }
        }
    }
    UI.Button(type = ButtonType.DEFAULT, onClick = { put(org.json.JSONArray(list.toString()).put(JSONObject())) }) {
        UI.Text(s.shared("task_when_add"), TextType.LABEL)
    }
}

/** One condition of a step: its left side chosen among what the step reads, its operator, its right side. */
@Composable
private fun StepCondition(condition: JSONObject, earlier: Earlier, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val given = LocalReceived.current
    // What the left side may be, each with the field it is a value of
    val read: List<Triple<JSONObject, String, FieldDefinition?>> =
        given.entry.orEmpty().map { (path, field) ->
            Triple(JSONObject().put(TaskSteps.RECEIVED, JSONObject().put(TaskSteps.FIELD, path)), s.shared("task_input_received_field").format(field.displayName), field)
        } + given.values.orEmpty().map { (name, field) ->
            Triple(JSONObject().put(TaskSteps.RECEIVED, JSONObject().put(TaskSteps.VALUE, name)), s.shared("task_input_received_value").format(field.displayName), field)
        } + LocalItems.current.orEmpty().map { (name, field) ->
            Triple(JSONObject().put(TaskSteps.ITEM, JSONObject().put(TaskSteps.FIELD, name)), s.shared("task_input_item_field").format(field.displayName), field)
        } + earlier.flatMap { (index, outputs) ->
            outputs.filter { it.type != ApiSettings.LIST }.map { output ->
                Triple(JSONObject().put(TaskSteps.RESULT, JSONObject().put(TaskSteps.STEP, index).apply { output.value?.let { put(TaskSteps.VALUE, it) } }),
                    s.shared("task_input_result").format(index + 1, outputName(output, s)),
                    if (output.value == null) StepConditions.entryField(s) else StepConditions.outputField(output, s))
            }
        }
    val left = condition.optJSONObject(app.treelune.core.conditions.Conditions.LEFT)
    val chosen = read.firstOrNull { left != null && it.first.toString() == left.toString() }
    val isTerm = left != null && chosen == null
    val options = read.map { it.first.toString() to it.second } + (TERM to s.shared("task_when_term"))
    // Another left side is another type: its operator and right side start over
    Choice(s.shared("task_when_left"), options, if (isTerm) TERM else chosen?.first?.toString()) { key ->
        onChange(JSONObject().put(app.treelune.core.conditions.Conditions.LEFT,
            if (key == TERM) JSONObject().put("reading", JSONObject().put("selection", JSONObject()).put("reduction", app.treelune.core.reading.Reduction.COUNT.name)) else JSONObject(key)))
    }
    if (left == null) return
    val termField = if (isTerm) {
        TermPicker(left, remember { FieldDefinition("left", s.shared("task_when_left"), null, FieldType.NUMERIC, false, null) }, { term ->
            onChange(JSONObject().put(app.treelune.core.conditions.Conditions.LEFT, term))
        }, s, ReadingContext(s.shared("task_reference_run")), kinds = setOf(Term.Kind.READING, Term.Kind.VARIABLE))
        app.treelune.core.ui.selectors.rememberTermField(left)
    } else null
    val field = chosen?.third ?: termField ?: return

    val ops = app.treelune.core.fields.EntryFilters.operatorsFor(field).toList()
    val op = app.treelune.core.fields.FilterOperator.of(condition.optString(app.treelune.core.conditions.Conditions.OP))?.takeIf { it in ops }
    fun with(change: JSONObject.() -> Unit) = onChange(JSONObject(condition.toString()).apply(change))
    Choice(s.shared("pointer_filter_condition"), ops.map { it.key to app.treelune.core.ui.selectors.PointerDescription.operator(it, s) }, op?.key) { key ->
        val next = ops.first { it.key == key }
        with {
            put(app.treelune.core.conditions.Conditions.OP, next.key)
            // The right side keeps its shape when the new operator takes the same
            when (next) {
                app.treelune.core.fields.FilterOperator.ABSENT, app.treelune.core.fields.FilterOperator.PRESENT -> remove(app.treelune.core.conditions.Conditions.RIGHT)
                app.treelune.core.fields.FilterOperator.BETWEEN -> if (opt(app.treelune.core.conditions.Conditions.RIGHT) !is org.json.JSONArray)
                    put(app.treelune.core.conditions.Conditions.RIGHT, org.json.JSONArray().put(JSONObject()).put(JSONObject()))
                else -> if (opt(app.treelune.core.conditions.Conditions.RIGHT) !is JSONObject) put(app.treelune.core.conditions.Conditions.RIGHT, JSONObject())
            }
        }
    }
    val sideField = field.copy(displayName = s.shared("variable_value"))
    when (val right = condition.opt(app.treelune.core.conditions.Conditions.RIGHT)) {
        is JSONObject -> StepInput(right.takeIf { it.length() > 0 }, sideField, earlier, s, optional = false, judged = true) { input ->
            with { put(app.treelune.core.conditions.Conditions.RIGHT, input ?: JSONObject()) }
        }
        is org.json.JSONArray -> (0 until right.length()).forEach { i ->
            StepInput(right.optJSONObject(i)?.takeIf { it.length() > 0 }, field.copy(displayName = s.shared(if (i == 0) "filter_low" else "filter_high")), earlier, s, optional = false, judged = true) { input ->
                with { put(app.treelune.core.conditions.Conditions.RIGHT, org.json.JSONArray(right.toString()).put(i, input ?: JSONObject())) }
            }
        }
        else -> Unit
    }
}

/**
 * A step that launches or stops a program on a background (docs/BACKGROUNDS.md): whose
 * background, a thing's, the home screen's or every one; launch or stop; a program kept, by its
 * name, or one written here, a passenger. On every background, a program is written here and
 * sets only dimensions and the tile's and the page's numbers.
 */
@Composable
private fun BackgroundStep(step: JSONObject, s: StringsContext, with: (JSONObject.() -> Unit) -> Unit) {
    val context = LocalContext.current
    val owner = step.optString(TaskSteps.OWNER)
    val all = owner == app.treelune.core.background.BackgroundService.ALL
    val home = owner == app.treelune.core.background.BackgroundOwner.HOME
    val whose = listOf("thing", "home", "all")
    UI.Tabs(whose.map { s.shared("task_background_owner_$it") }, when { all -> 2; home -> 1; else -> 0 }) { i ->
        with {
            put(TaskSteps.OWNER, when (i) { 1 -> app.treelune.core.background.BackgroundOwner.HOME; 2 -> app.treelune.core.background.BackgroundService.ALL; else -> "" })
            remove(TaskSteps.NAME)
            if (i == 2) remove(TaskSteps.NAME)
        }
    }
    if (!all && !home) {
        val parts = app.treelune.core.background.BackgroundOwner.parts(owner)
        val kind = when (parts?.first) { "zone" -> ReferenceKind.ZONE; "tool" -> ReferenceKind.TOOL_INSTANCE; "variable" -> ReferenceKind.VARIABLE; else -> null }
        FieldInput(
            FieldDefinition("owner", s.shared("task_background_thing"), null, FieldType.REFERENCE, false,
                mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.ZONE.name, ReferenceKind.TOOL_INSTANCE.name, ReferenceKind.VARIABLE.name)))),
            if (parts != null && kind != null) mapOf("kind" to kind.name, "id" to parts.second) else null,
            { value ->
                ReferenceTarget.referenceOf(value)?.let { ref ->
                    val k = when (ref.kind) { ReferenceKind.ZONE -> "zone"; ReferenceKind.TOOL_INSTANCE -> "tool"; ReferenceKind.VARIABLE -> "variable"; else -> null }
                    if (k != null && ref.id != null) with { put(TaskSteps.OWNER, app.treelune.core.background.BackgroundOwner.of(k, ref.id!!)); remove(TaskSteps.NAME) }
                }
            },
            context, required = true
        )
    }
    val actions = listOf(TaskSteps.LAUNCH, TaskSteps.STOP)
    val action = step.optString(TaskSteps.ACTION, TaskSteps.LAUNCH)
    UI.Tabs(actions.map { s.shared("task_background_$it") }, actions.indexOf(action).coerceAtLeast(0)) { i -> with { put(TaskSteps.ACTION, actions[i]) } }
    // What the background holds: its programs kept, its settings and dimensions for one written here
    var data by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var library by remember { mutableStateOf<Map<String, Any?>?>(null) }
    LaunchedEffect(owner) {
        data = if (owner.isNotEmpty() && !all) Coordinator(context).processUserAction("backgrounds.get", mapOf("owner" to owner)).data else null
        library = Coordinator(context).processUserAction("backgrounds.library").data
    }
    val kept = (data?.get("background") as? Map<*, *>)?.get("programs").let { it as? List<*> }.orEmpty().mapNotNull { (it as? Map<*, *>)?.get("name")?.toString() }
    val written = step.optJSONObject(TaskSteps.PROGRAM)
    if (action == TaskSteps.STOP) {
        UI.FormField(label = s.shared("task_background_name"), value = step.optString(TaskSteps.NAME), onChange = { t: String -> with { put(TaskSteps.NAME, t) } }, required = true)
        return
    }
    if (!all) {
        val modes = listOf("kept", "written")
        UI.Tabs(modes.map { s.shared("task_background_program_$it") }, if (written != null) 1 else 0) { i ->
            with { if (i == 0) remove(TaskSteps.PROGRAM) else { remove(TaskSteps.NAME); put(TaskSteps.PROGRAM, app.treelune.core.background.ui.ProgramEditing.blank(s, "")) } }
        }
        if (written == null) {
            if (kept.isEmpty()) UI.Text(s.shared("task_background_none_kept"), TextType.CAPTION)
            else UI.FormSelection(label = s.shared("task_background_name"), options = kept, selected = step.optString(TaskSteps.NAME), onSelect = { with { put(TaskSteps.NAME, it) } }, required = true)
            return
        }
    }
    // A program written here, on one background with its settings, on all with the tile's and the page's numbers and the library's dimensions
    val program = written ?: app.treelune.core.background.ui.ProgramEditing.blank(s, "")
    val dimensions = if (all) (library?.get("scenes") as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("dimensions") as? List<*> }.flatten().mapNotNull { it as? Map<*, *> }.distinctBy { it["name"] }
        else (data?.get("dimensions") as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
    val keys = if (all) app.treelune.core.background.BackgroundSettings.surfaceKeys(app.treelune.core.background.BackgroundSettings.TILE) +
            app.treelune.core.background.BackgroundSettings.surfaceKeys(app.treelune.core.background.BackgroundSettings.PAGE) + dimensions.map { it["name"].toString() }
        else (data?.get("settings") as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("key")?.toString() }
    var editing by remember { mutableStateOf(false) }
    UI.Text(program.optString("name").ifBlank { s.shared("task_background_unnamed") }, TextType.STRONG)
    UI.Text(s.shared("task_background_steps").format(program.optJSONArray("steps")?.length() ?: 0), TextType.CAPTION)
    UI.Button(type = ButtonType.DEFAULT, onClick = { editing = true }) { UI.Text(s.shared("task_background_write"), TextType.LABEL) }
    if (editing) app.treelune.core.background.ui.ProgramEditor(program, keys, dimensions, s,
        onSave = { saved -> editing = false; with { put(TaskSteps.PROGRAM, saved) } }, onCancel = { editing = false })
}

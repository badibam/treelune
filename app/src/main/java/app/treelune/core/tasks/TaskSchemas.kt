package app.treelune.core.tasks

import android.content.Context
import app.treelune.core.ai.prompts.ModelValues
import app.treelune.core.apis.ApiSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldValueSchema
import app.treelune.core.fields.settings.SettingsSchemaGenerator
import app.treelune.core.strings.Strings
import app.treelune.core.terms.Draw
import app.treelune.core.terms.FieldDraw
import app.treelune.core.terms.Term
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.JsonUtils
import app.treelune.core.validation.Schema
import app.treelune.core.validation.SchemaCategory
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the AI reads and writes of a Task (docs/AI.md): its config, read by TASK_CONFIG and written
 * by CREATE_TASK and UPDATE_TASK in the same shape — its zone, its settings (TaskSettings) and its
 * steps (TaskSteps). Its settings' instants and durations are marked and pass through ModelValues;
 * a step's constant is converted as the field it fills says (a date or a duration in ISO 8601),
 * known from the tool's fields or the API's inputs, never from the look of the value.
 */
object TaskSchemas {

    const val CONFIG_ID = "task_config"

    /** The keys of a run kept for the AI, as the Tasks service names them (TaskService.runOf). */
    val RUN_KEYS = listOf("id", "trigger", "scheduled_at", "started_at", "ended_at", "state", "step", "results", "next_poll_at", "last_poll_at", "last_poll_error", "condition_said")

    /**
     * A Task's runs (TASK_RUNS, TASK_RUN): what started each, when it was due, began and ended, its
     * state, the step it stands at, each step's result (its values, the raw answer, its error, when
     * it ran), and a job waited on, when asked next and when last. Its instants marked, they reach
     * the AI in ISO 8601 (ModelValues).
     */
    fun runsContent(): JSONObject {
        fun instant() = JSONObject().put("type", JSONArray().put("integer").put("null")).put("format", FieldValueSchema.EPOCH_MILLIS)
        val result = JSONObject().put("type", "object").put("properties", JSONObject().put("at", instant()))
        val run = JSONObject().put("type", "object").put("properties", JSONObject()
            .put("scheduled_at", instant()).put("started_at", instant()).put("ended_at", instant())
            .put("next_poll_at", instant()).put("last_poll_at", instant())
            .put("results", JSONObject().put("type", "array").put("items", result)))
        return JSONObject().put("type", "object").put("properties", JSONObject().put("runs", JSONObject().put("type", "array").put("items", run)))
    }

    fun config(context: Context): Schema {
        val s = Strings.`for`(context = context)
        val content = JSONObject()
            .put("type", "object")
            .put("properties", JSONObject()
                .put("zone_id", JSONObject().put("type", "string"))
                .put("settings", SettingsSchemaGenerator.generate(TaskSettings.nodes(context), s::shared))
                .put("steps", JSONObject().put("type", "array").put("description", s.shared("task_schema_steps"))
                    .put("items", JSONObject().put("type", "object").put("required", JSONArray().put(TaskSteps.KIND)))))
            .put("additionalProperties", false)
        return Schema(CONFIG_ID, s.shared("task_display_name"), "", SchemaCategory.TASK_CONFIG, content.toString())
    }

    /**
     * [steps] as the AI wrote them, their constants in their stored form; [triggers], those of the
     * Task's settings, say what a condition on what a trigger gives compares.
     */
    suspend fun stepsToStored(steps: JSONArray, triggers: List<app.treelune.core.triggers.Triggers.Trigger>, context: Context): JSONArray =
        convert(steps, triggers, context) { value, field -> ModelValues.fromModel(value, field, zone()) }

    /** [steps] as stored, their constants as the AI writes them. */
    suspend fun stepsToModel(steps: JSONArray, triggers: List<app.treelune.core.triggers.Triggers.Trigger>, context: Context): JSONArray =
        convert(steps, triggers, context) { value, field -> ModelValues.toModel(value, field, zone()) }

    /** [task], a Task as tasks.get gives it, in the form the AI writes it back. */
    @Suppress("UNCHECKED_CAST")
    suspend fun forModel(task: Map<*, *>, context: Context): Map<String, Any?> {
        val schema = JSONObject(config(context).content)
        val settings = ModelValues.toModel(task["settings"], schema.getJSONObject("properties").getJSONObject("settings"), zone())
        return mapOf(
            "id" to task["id"],
            "zone_id" to task["zone_id"],
            "settings" to settings,
            "steps" to JsonUtils.toList(stepsToModel(JsonUtils.toJSONArray(task["steps"] as List<*>),
                app.treelune.core.triggers.Triggers.read(app.treelune.core.triggers.Triggers.of(JsonUtils.toJSONObject(task["settings"] as Map<String, Any?>))), context))
        )
    }

    private fun zone() = AppConfigManager.getDateTimeConfig().getZoneId()

    /**
     * [steps] with each constant of an input converted by [convert], given the schema of the field
     * it fills; a constant of a condition (StepConditions) as the field it is compared with.
     */
    private suspend fun convert(steps: JSONArray, triggers: List<app.treelune.core.triggers.Triggers.Trigger>, context: Context, convert: (Any?, JSONObject) -> Any?): JSONArray {
        val s = Strings.`for`(context = context)
        val received = TaskSteps.receivedFields(triggers, context, s)
        val values = TaskSteps.receivedValues(triggers, context)
        val given = mutableListOf<List<TaskSteps.Output>>()
        val out = JSONArray()
        for (index in 0 until steps.length()) {
            val step = steps.optJSONObject(index)?.let { JSONObject(it.toString()) }
            if (step == null) {
                out.put(steps.opt(index))
                given += emptyList<TaskSteps.Output>()
                continue
            }
            whenConstants(step, index, given, received, values, context, s, convert)
            val fields = try {
                // An event's values are stored as they are written
                if (step.optString(TaskSteps.KIND) == TaskSteps.EMIT_EVENT) emptyMap() else TaskSteps.inputFields(step, context, s)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                // A tool that does not read leaves the step as it is: the service refuses it, naming it
                emptyMap()
            }
            listOf(TaskSteps.INPUTS, TaskSteps.VALUES, TaskSteps.PARAMS).forEach { key ->
                val holder = step.optJSONObject(key) ?: return@forEach
                holder.keys().asSequence().toList().forEach { name ->
                    val input = holder.optJSONObject(name)
                    val field = fields[name]
                    input?.let { drawn(it, field, s, convert) }
                    if (input != null && field != null && input.has(Term.Kind.CONSTANT.key) && !input.isNull(Term.Kind.CONSTANT.key)) {
                        val converted = convert(JsonUtils.toValue(input.get(Term.Kind.CONSTANT.key)), FieldValueSchema.of(field))
                        // A list or an object comes back in Kotlin's form, put back in JSON's
                        input.put(Term.Kind.CONSTANT.key, if (converted is Map<*, *> || converted is List<*>) JsonUtils.toJSONObject(mapOf("v" to converted)).get("v") else converted)
                    }
                }
            }
            out.put(step)
            given += if (TaskSteps.repeats(step)) emptyList() else TaskSteps.outputs(step, given, context)
        }
        return out
    }

    /**
     * The constants of the conditions of [step] (StepConditions) converted by [convert], in place,
     * as the first side that has a type; a condition that does not read is left as it is, for the
     * service to refuse it, naming it.
     */
    private suspend fun whenConstants(step: JSONObject, index: Int, given: List<List<TaskSteps.Output>>, received: Map<String, FieldDefinition>?, values: Map<String, FieldDefinition>?,
                                      context: Context, s: app.treelune.core.strings.StringsContext, convert: (Any?, JSONObject) -> Any?) {
        val list = step.optJSONArray(StepConditions.WHEN) ?: return
        // Each comparison of each element, a combination's parts in place (Conditions)
        for (i in 0 until list.length()) for (condition in list.optJSONObject(i)?.let { app.treelune.core.conditions.Conditions.comparisons(it) }.orEmpty()) {
            val label = StepConditions.label(index + 1, i, s)
            val sides = listOfNotNull(condition.optJSONObject(app.treelune.core.conditions.Conditions.LEFT)) +
                when (val right = condition.opt(app.treelune.core.conditions.Conditions.RIGHT)) {
                    is JSONObject -> listOf(right)
                    is JSONArray -> (0 until right.length()).mapNotNull { right.optJSONObject(it) }
                    else -> emptyList()
                }
            val field = try {
                sides.firstNotNullOfOrNull { StepConditions.fieldOf(TaskSteps.input(it, label) { key -> s.shared(key) }, given, received, values, TaskSteps.itemFields(step, given, context, s), context, s, label) }
            } catch (e: IllegalArgumentException) {
                null
            } ?: continue
            sides.filter { it.has(Term.Kind.CONSTANT.key) && !it.isNull(Term.Kind.CONSTANT.key) }.forEach { side ->
                val converted = convert(JsonUtils.toValue(side.get(Term.Kind.CONSTANT.key)), FieldValueSchema.of(field))
                side.put(Term.Kind.CONSTANT.key, if (converted is Map<*, *> || converted is List<*>) JsonUtils.toJSONObject(mapOf("v" to converted)).get("v") else converted)
            }
        }
    }

    /**
     * The values a draw of [input] holds (FieldDraw), its bounds and its step, converted by [convert],
     * in place, as what it fills ([field]) says; a time drawn to be placed in a day too.
     */
    private fun drawn(input: JSONObject, field: FieldDefinition?, s: app.treelune.core.strings.StringsContext, convert: (Any?, JSONObject) -> Any?) {
        input.optJSONObject(TaskSteps.DAY_AT)?.optJSONObject(TaskSteps.TIME)?.let { return drawn(it, TaskSteps.timeField(s), s, convert) }
        val draw = input.optJSONObject(Term.DRAW)?.takeIf { field != null } ?: return
        draw.optJSONArray(Draw.BETWEEN)?.let { bounds ->
            for (i in 0 until bounds.length()) if (!bounds.isNull(i)) bounds.put(i, convert(JsonUtils.toValue(bounds.get(i)), FieldValueSchema.of(field!!)))
        }
        if (draw.has(Draw.STEP) && FieldDraw.stepsInTime(field!!.type)) {
            draw.put(Draw.STEP, convert(JsonUtils.toValue(draw.get(Draw.STEP)), JSONObject().put("type", "integer").put("format", FieldValueSchema.DURATION_MILLIS)))
        }
    }
}

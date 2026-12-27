package app.treelune.core.ai.processing

import android.content.Context
import app.treelune.core.ai.prompts.ModelValues
import app.treelune.core.conditions.AppConditionSources
import app.treelune.core.fields.settings.ConfigChanges
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.tools.ToolTypeContract
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * A tool's config in its two forms: as stored, its dates and durations in milliseconds, and as the
 * model reads and writes it, in ISO 8601 — where its schema marks them (ModelValues), where a
 * condition's other side is one (ConditionValues), and in the values of the user's fields it holds
 * (FieldValuesForModel).
 */
class ConfigForms(private val context: Context) {

    private val s = Strings.`for`(context = context)
    private val zone = AppConfigManager.getDateTimeConfig().getZoneId()

    private fun schema(toolType: ToolTypeContract, tooltype: String) = JSONObject(ToolConfigSettings.schema(toolType, "${tooltype}_config", context).content)

    private fun conditions(toolType: ToolTypeContract, config: JSONObject) =
        ConditionValues(toolType.conditionSources(AppConditionSources(context, toolType.getRowFields()), config, context), zone) { s.shared(it) }

    /**
     * [config] as the model wrote it, in its stored form; null when it is not an object.
     *
     * @throws IllegalArgumentException on a value that does not read
     */
    suspend fun toStored(config: Any, toolType: ToolTypeContract, tooltype: String): Map<String, Any?>? {
        @Suppress("UNCHECKED_CAST")
        val values = ModelValues.fromModel(config, schema(toolType, tooltype), zone) as? Map<String, Any?> ?: return null
        val nodes = ToolConfigSettings.nodes(toolType, context)
        val written = JsonUtils.toJSONObject(values)
        return JsonUtils.toMap(FieldValuesForModel.toStored(nodes, conditions(toolType, written).toStored(nodes, written), zone))
    }

    /** The stored [config] as the model reads it. */
    suspend fun toModel(config: JSONObject, toolType: ToolTypeContract, tooltype: String): Any? {
        val nodes = ToolConfigSettings.nodes(toolType, context)
        val values = FieldValuesForModel.toModel(nodes, conditions(toolType, config).toModel(nodes, config), zone)
        return ModelValues.toModel(JsonUtils.toMap(values), schema(toolType, tooltype), zone)
    }

    /** Changes of a config as the model wrote them, in their stored form, and the config they make. */
    class Changed(val changes: List<Any?>, val config: Map<String, Any?>)

    /**
     * [changes] (ConfigChanges) of the stored [config], in their stored form: what a value is, its
     * place in the whole config says, a field another change adds included. So they are applied to
     * the config as the model reads it, that one put in its stored form, and what each wrote read
     * there. The rest of the config is not handed on: the service has it, exact. Null when they
     * do not apply, for the service to refuse them and say why.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun changesToStored(changes: List<*>, config: JSONObject, toolType: ToolTypeContract, tooltype: String): Changed? {
        val read = JsonUtils.toJSONObject(toModel(config, toolType, tooltype) as Map<String, Any?>)
        val given = JSONArray(changes.map { JSONObject.wrap(it) })
        val applied = ConfigChanges.apply(read, given) { s.shared(it) } as? ConfigChanges.Applied.Config ?: return null
        val stored = toStored(JsonUtils.toMap(applied.config), toolType, tooltype) ?: return null
        val written = JsonUtils.toJSONObject(stored)
        return Changed(changes.mapIndexed { i, change ->
            val value = applied.places[i]?.let { ConfigChanges.at(written, it) } ?: return@mapIndexed change
            val key = if ((change as Map<*, *>).containsKey(ConfigChanges.ADD)) ConfigChanges.ADD else ConfigChanges.VALUE
            change + (key to JsonUtils.toValue(value))
        }, stored)
    }
}

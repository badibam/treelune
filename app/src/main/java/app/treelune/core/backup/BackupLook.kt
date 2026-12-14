package app.treelune.core.backup

import android.content.Context
import app.treelune.core.config.AppSettings
import app.treelune.core.config.AppSettingsDefaults
import app.treelune.core.database.entities.AppSettingCategories
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.strings.Strings
import org.json.JSONObject

/**
 * The choices of a backup's interface settings this app does not have: a theme of a modified copy
 * of the app, a mode, a strength of the textures. The app draws nothing without its look and would
 * not start on one it does not know, so a restore takes a new app's value in its place, and says
 * so before and after (backup.tree, backup.import).
 */
object BackupLook {

    /** A setting whose value the app does not have, by its label, and the label of the one taken in its place. */
    data class Unknown(val key: String, val setting: String, val value: String, val taken: String, val takenLabel: String) {
        fun text(context: Context): String = Strings.`for`(context = context).shared("backup_look_unknown").format(value, setting, takenLabel)
    }

    /** What [data], a backup's tables at the current version, asks for and the app does not have. */
    fun unknown(data: JSONObject, context: Context): List<Unknown> {
        val settings = row(data)?.let { JSONObject(it.getString("settings")) } ?: return emptyList()
        val defaults = JSONObject(AppSettingsDefaults.forCategory(AppSettingCategories.UI, context))
        return AppSettings.nodes(AppSettingCategories.UI, context).filterIsInstance<SettingNode.Field>().map { it.definition }
            .filter { it.type == FieldType.CHOICE && settings.has(it.name) }
            .mapNotNull { field ->
                val choice = ChoiceSettings.fromConfig(field.config)
                val value = settings.getString(field.name)
                val taken = defaults.getString(field.name)
                if (value in choice.options) null else Unknown(field.name, field.displayName, value, taken, choice.labelOf(taken))
            }
    }

    /** [data] with a new app's value in place of each it does not have, which are given back. */
    fun settle(data: JSONObject, context: Context): List<Unknown> {
        val unknown = unknown(data, context)
        if (unknown.isNotEmpty()) row(data)!!.let { row ->
            row.put("settings", JSONObject(row.getString("settings")).apply { unknown.forEach { put(it.key, it.taken) } }.toString())
        }
        return unknown
    }

    private fun row(data: JSONObject): JSONObject? = data.optJSONArray("app_settings_categories")
        ?.let { rows -> (0 until rows.length()).map { rows.getJSONObject(it) }.firstOrNull { it.getString("category") == AppSettingCategories.UI } }
}

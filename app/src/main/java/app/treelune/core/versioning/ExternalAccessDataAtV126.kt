package app.treelune.core.versioning

import app.treelune.core.config.AppSettings
import app.treelune.core.database.entities.AppSettingCategories
import org.json.JSONObject

/**
 * Brings the external access settings to their v126 form: the connector's data threshold left at
 * the former default, 200 000 characters, becomes 90 000, under the limit outside clients were seen
 * to hit on an answer (98 000), so that a long read goes in slices instead of being cut by the
 * client. Any other value was chosen by the user and stays.
 *
 * Written here as decided at v126, not read from AppSettings, whose default may change later
 * without changing what this migration did. Shared by the database migration and the backup
 * import (JsonTransformers.transformAppConfig).
 */
object ExternalAccessDataAtV126 {

    /** [settings] of [category], the threshold at the former default lowered. */
    fun rewrite(category: String, settings: JSONObject): JSONObject {
        if (category != AppSettingCategories.EXTERNAL_ACCESS) return settings
        val out = JSONObject(settings.toString())
        if ((out.opt(AppSettings.MCP_MAX_DATA_CHARS) as? Number)?.toInt() == 200_000) out.put(AppSettings.MCP_MAX_DATA_CHARS, 90_000)
        return out
    }
}

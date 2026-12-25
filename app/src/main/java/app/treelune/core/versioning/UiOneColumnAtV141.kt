package app.treelune.core.versioning

import app.treelune.core.database.entities.AppSettingCategories
import org.json.JSONObject

/**
 * Brings the interface settings to their v141 form: « One column » leaves them. The places of the
 * tiles were always those of the grid, which every screen now shows.
 *
 * Shared by the database migration and the backup import (JsonTransformers.transformAppConfig).
 */
object UiOneColumnAtV141 {

    /** [settings] of [category], without the one-column setting. */
    fun rewrite(category: String, settings: JSONObject): JSONObject =
        if (category != AppSettingCategories.UI) settings
        else JSONObject(settings.toString()).apply { remove(UiOneColumnAtV67.KEY) }
}

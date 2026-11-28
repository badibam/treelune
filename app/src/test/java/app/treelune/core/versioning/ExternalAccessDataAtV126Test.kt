package app.treelune.core.versioning

import app.treelune.core.config.AppSettings
import app.treelune.core.database.entities.AppSettingCategories
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The external access settings at v126: the connector's threshold left at the former default is lowered, a value chosen stays. */
class ExternalAccessDataAtV126Test {

    @Test
    fun theFormerDefault_becomesTheNewOne() {
        val v125 = JSONObject().put(AppSettings.MCP_MAX_DATA_CHARS, 200_000).put(AppSettings.ACCESS_MODE, AppSettings.ACCESS_MODE_RELAY)
        val rewritten = ExternalAccessDataAtV126.rewrite(AppSettingCategories.EXTERNAL_ACCESS, v125)
        assertEquals(90_000, rewritten.getInt(AppSettings.MCP_MAX_DATA_CHARS))
        assertEquals(AppSettings.ACCESS_MODE_RELAY, rewritten.getString(AppSettings.ACCESS_MODE))
    }

    @Test
    fun aValueChosen_andOtherCategories_stayAsTheyAre() {
        val chosen = JSONObject().put(AppSettings.MCP_MAX_DATA_CHARS, 300_000)
        assertEquals(300_000, ExternalAccessDataAtV126.rewrite(AppSettingCategories.EXTERNAL_ACCESS, chosen).getInt(AppSettings.MCP_MAX_DATA_CHARS))
        assertFalse(ExternalAccessDataAtV126.rewrite(AppSettingCategories.UI, JSONObject()).has(AppSettings.MCP_MAX_DATA_CHARS))
    }
}

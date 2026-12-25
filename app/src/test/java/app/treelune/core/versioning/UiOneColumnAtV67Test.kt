package app.treelune.core.versioning

import app.treelune.core.config.AppSettings
import app.treelune.core.database.entities.AppSettingCategories
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The interface settings at v67: an install or a backup from before shows its grids as it did. */
class UiOneColumnAtV67Test {

    @Test
    fun theInterfaceSettings_gainOneColumn_off() {
        val v66 = JSONObject().put(AppSettings.UI_THEME, "retro").put(AppSettings.UI_SIZE_STEP, 1)
        val rewritten = UiOneColumnAtV67.rewrite(AppSettingCategories.UI, v66)
        assertFalse(rewritten.getBoolean(UiOneColumnAtV67.KEY))
        assertEquals("retro", rewritten.getString(AppSettings.UI_THEME))
    }

    @Test
    fun aSettingAlreadyThere_andOtherCategories_stayAsTheyAre() {
        val set = JSONObject().put(UiOneColumnAtV67.KEY, true)
        assertEquals(true, UiOneColumnAtV67.rewrite(AppSettingCategories.UI, set).getBoolean(UiOneColumnAtV67.KEY))
        val format = JSONObject().put("x", 1)
        assertFalse(UiOneColumnAtV67.rewrite(AppSettingCategories.FORMAT, format).has(UiOneColumnAtV67.KEY))
    }

    @Test
    fun atV141_itLeavesTheInterfaceSettings_theOthersKept() {
        val set = JSONObject().put(AppSettings.UI_THEME, "retro").put(UiOneColumnAtV67.KEY, true)
        val rewritten = UiOneColumnAtV141.rewrite(AppSettingCategories.UI, set)
        assertFalse(rewritten.has(UiOneColumnAtV67.KEY))
        assertEquals("retro", rewritten.getString(AppSettings.UI_THEME))
    }
}

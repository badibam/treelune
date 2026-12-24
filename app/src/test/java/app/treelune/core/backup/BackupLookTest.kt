package app.treelune.core.backup

import android.content.Context
import android.net.Uri
import app.treelune.core.config.AppSettings
import app.treelune.core.config.AppSettingsDefaults
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.AppSettingCategories
import app.treelune.core.services.AppConfigService
import app.treelune.core.services.BackupService
import app.treelune.core.themes.Appearance
import app.treelune.core.themes.CurrentTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** A backup whose look the app does not have: restored with a new app's in its place, and said. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupLookTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val before get() = File(context.cacheDir, "before_look.zip")

    @Before
    fun backUp() = write(before) {}

    @After
    fun restore() = runBlocking {
        val restored = Coordinator(context).processUserAction("backup.import", mapOf("uri" to Uri.fromFile(before).toString()))
        assertTrue(restored.error, restored.isSuccess)
    }

    /** The app written as a backup, its interface settings [changed]. */
    private fun write(file: File, changed: JSONObject.() -> Unit) = runBlocking {
        AppConfigService(context).getUIAppearance() // its row written, on a new base
        val service = BackupService(context)
        val token = CancellationToken()
        val built = service.build(token)!!
        val rows = built.json.getJSONObject("data").getJSONArray("app_settings_categories")
        (0 until rows.length()).map { rows.getJSONObject(it) }.single { it.getString("category") == AppSettingCategories.UI }
            .let { it.put("settings", JSONObject(it.getString("settings")).apply(changed).toString()) }
        assertTrue(service.writeZip(file.outputStream(), built, token))
    }

    @Test
    fun `a theme the app does not have is said before the restore, replaced, and the app draws`() = runBlocking {
        val file = File(context.cacheDir, "look.zip")
        write(file) { put(AppSettings.UI_THEME, "sunset"); put(AppSettings.UI_HUE_SHIFT, 30) }
        val uri = mapOf("uri" to Uri.fromFile(file).toString())

        val tree = Coordinator(context).processUserAction("backup.tree", uri)
        val said = (tree.data!!["look_unknown"] as List<*>).single() as String
        assertTrue(said, "sunset" in said)

        val restored = Coordinator(context).processUserAction("backup.import", uri)
        assertTrue(restored.error, restored.isSuccess)
        assertEquals(listOf(said), restored.data!!["look_unknown"])

        val look = AppConfigService(context).getUIAppearance()
        assertEquals(app.treelune.core.themes.ThemeScanner.FIRST_THEME, look.theme)
        assertEquals("the rest of the look is the backup's", 30, look.hueShift)
        CurrentTheme.apply(look, CurrentTheme.Reason.STORED)
    }

    @Test
    fun `an unknown mode and texture strength are replaced, a look the app has is left as it is`() {
        val defaults = JSONObject(AppSettingsDefaults.forCategory(AppSettingCategories.UI, context))
        fun data(settings: JSONObject) = JSONObject().put("app_settings_categories",
            JSONArray().put(JSONObject().put("category", AppSettingCategories.UI).put("settings", settings.toString())))
        fun settings(data: JSONObject) = JSONObject(data.getJSONArray("app_settings_categories").getJSONObject(0).getString("settings"))

        val strange = data(JSONObject(defaults.toString()).put(AppSettings.UI_MODE, "DUSK").put(AppSettings.UI_TEXTURE_INTENSITY, "LOUD"))
        assertEquals(setOf("DUSK", "LOUD"), BackupLook.settle(strange, context).map { it.value }.toSet())
        assertEquals(Appearance.from(defaults), Appearance.from(settings(strange)))

        val known = JSONObject(defaults.toString()).put(AppSettings.UI_THEME, "retro")
        val kept = data(known)
        assertEquals(emptyList<BackupLook.Unknown>(), BackupLook.settle(kept, context))
        assertEquals("retro", settings(kept).getString(AppSettings.UI_THEME))
        assertEquals(emptyList<BackupLook.Unknown>(), BackupLook.settle(JSONObject(), context))
    }
}

package app.treelune.core.background

import android.net.Uri
import app.treelune.core.backup.BackupPart
import app.treelune.core.backup.PartSelection
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.icons.JavaPictureCodec
import app.treelune.core.icons.Pixels
import app.treelune.core.services.BackupService
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A background as it travels (docs/BACKGROUNDS.md): a zone shared arrives with its background, its
 * library, and the Task that launches a program on it, a refused import leaving none of them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackgroundPartTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private lateinit var zoneId: String
    private val owner get() = "zone:$zoneId"

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = Coordinator(context).processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data.orEmpty()
    }

    private fun png() = JavaPictureCodec.encode(Pixels(4, 4, IntArray(16) { Pixels.argbOf(255, 200, 100, 0) }))

    @Before
    fun setUp() = runBlocking {
        val pack = File(context.cacheDir, "scene.zip")
        ZipOutputStream(pack.outputStream()).use { zip ->
            mapOf("scene.json" to """{"id": "plain", "size": [4, 4], "cell": 4, "render": "pixels", "dimensions": [{"name": "time", "values": ["day", "night"]}],
                "layers": [{"name": "ground", "images": [{"file": "day.png", "when": {"time": "day"}}, {"file": "night.png", "when": {"time": "night"}}]}]}""".toByteArray(),
                "day.png" to png(), "night.png" to png()).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
        ok("backgrounds.import", mapOf("uris" to listOf(Uri.fromFile(pack).toString()), "replace" to true))
        zoneId = ok("zones.create", mapOf("name" to "Plain"))["zone_id"] as String
        ok("backgrounds.set", mapOf("owner" to owner, "background" to mapOf("scene" to "plain", "tile" to true, "page" to false)))
        ok("backgrounds.set", mapOf("owner" to owner, "background" to mapOf("programs" to listOf(
            mapOf("name" to "Dusk", "steps" to listOf(mapOf("go" to mapOf("time" to "night"), "duration" to 1_000)), "then" to "stop")))))
        Unit
    }

    @Test
    fun aZoneShared_arrivesWithItsBackground_andTheTaskThatMovesIt_aRefusalLeavingNothing() = runBlocking {
        val task = ok("tasks.create", mapOf("zone_id" to zoneId, "name" to "Evening", "steps" to listOf(
            mapOf("kind" to "background", "owner" to owner, "action" to "launch", "name" to "Dusk"))))["task_id"] as String
        val service = BackupService(context)
        val token = CancellationToken()
        val selection = PartSelection(setOf(zoneId), emptyMap(), emptySet(), emptySet(), emptySet(), setOf(task), emptySet(), setOf(zoneId))
        val part = BackupPart.cut(service.build(token)!!.json, selection, emptyList()) { "Zone" }
        fun written(name: String, json: JSONObject) = File(context.cacheDir, name).also { service.writeZip(it.outputStream(), BackupService.Built(json, emptyList(), emptySet()), token) }
        val good = written("good.zip", part)
        // A Task that names a program its background lacks
        val bad = written("bad.zip", JSONObject(part.toString()).apply { getJSONObject("data").getJSONArray("tasks").getJSONObject(0).let { it.put("steps_json", it.getString("steps_json").replace("Dusk", "Dawn")) } })

        // The other phone: neither the zone nor the scene
        ok("zones.delete", mapOf("zone_id" to zoneId))
        ok("backgrounds.set", mapOf("owner" to "home", "background" to mapOf("scene" to null)))
        Backgrounds.library(context).deleteScene("plain")
        Backgrounds.libraryChanged()
        val dao = AppDatabase.getDatabase(context).backgroundDao()
        val before = dao.getAll().map { it.owner }.toSet()
        suspend fun import(file: File) = Coordinator(context).processUserAction("backup.import_part", mapOf("uri" to Uri.fromFile(file).toString(), "selection" to JsonUtils.toMap(selection.toJson())))

        assertFalse(import(bad).isSuccess)
        assertEquals(before, dao.getAll().map { it.owner }.toSet())
        assertTrue(Backgrounds.scenes(context).isEmpty())

        import(good).let { assertTrue(it.error, it.isSuccess) }
        val arrived = AppDatabase.getDatabase(context).zoneDao().getAllZones().single { it.name == "Plain" }.id
        assertEquals("plain", Backgrounds.load(context, "zone:$arrived")!!.scene!!.id)
        assertTrue(AppDatabase.getDatabase(context).taskDao().getAll().single { it.zoneId == arrived }.stepsJson.contains("zone:$arrived"))
    }
}

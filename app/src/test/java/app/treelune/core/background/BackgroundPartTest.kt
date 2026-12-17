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
 * library, and the Task that launches a program on it, a refused import leaving none of them; a
 * scene ticked goes alone, and replaces the one of its id only when asked; a thing whose icon is a
 * pack's arrives with it, the pack ticked or not.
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

    @Test
    fun aSceneTicked_goesAlone_andReplacesTheOneHeldOnlyWhenAsked() = runBlocking {
        val service = BackupService(context)
        val token = CancellationToken()
        val alone = PartSelection(emptySet(), emptyMap(), emptySet(), emptySet(), emptySet(), backgrounds = setOf("scene/plain"))
        assertEquals(alone, PartSelection.read(alone.toJson()))
        val whole = service.build(token)!!.json
        assertEquals(listOf("scene/plain"), app.treelune.core.backup.PartTree.of(whole).backgrounds.map { it.id })
        val part = BackupPart.cut(whole, alone, emptyList()) { "Zone" }
        assertEquals(0, part.getJSONObject("data").getJSONArray("zones").length())
        val file = File(context.cacheDir, "scene-part.zip").also { service.writeZip(it.outputStream(), BackupService.Built(part, emptyList(), emptySet()), token) }

        // The scene held, changed since
        val library = Backgrounds.library(context)
        fun name() = library.scenes { it }.single { it.id == "plain" }.name
        library.import(library.sceneFiles("plain").mapValues { (name, bytes) -> if (name == "scene.json") String(bytes).replace("\"size\"", "\"name\": \"Mine\", \"size\"").toByteArray() else bytes }, replace = true) { it }
        Backgrounds.libraryChanged()
        assertEquals(mapOf("scene/plain" to "different"), ok("backup.tree", mapOf("uri" to Uri.fromFile(file).toString()))["backgrounds"])
        val params = mapOf("uri" to Uri.fromFile(file).toString(), "selection" to JsonUtils.toMap(alone.toJson()))
        assertEquals(0, ok("backup.import_part", params)["backgrounds_replaced"])
        assertEquals("Mine", name())
        assertEquals(1, ok("backup.import_part", params + ("replace_backgrounds" to listOf("scene/plain")))["backgrounds_replaced"])
        assertEquals("plain", name())
        library.deleteScene("plain")
        Backgrounds.libraryChanged()
        assertEquals(1, ok("backup.import_part", params)["backgrounds_added"])
        assertEquals("plain", name())
    }

    @Test
    fun aZoneWithAPacksIcon_arrivesWhereThePackIsNot_withItOrWithout() = runBlocking {
        val pack = File(context.cacheDir, "pack.zip")
        ZipOutputStream(pack.outputStream()).use { zip ->
            mapOf("pack.json" to """{"id": "harbour", "name": "Harbour"}""".toByteArray(), "hut.png" to JavaPictureCodec.encode(Pixels(16, 16, IntArray(256) { Pixels.argbOf(255, it, 100, 0) }))).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
        ok("icons.import_pack", mapOf("uris" to listOf(Uri.fromFile(pack).toString()), "replace" to true))
        val home = ok("zones.create", mapOf("name" to "Harbour", "icon_name" to "harbour/hut"))["zone_id"] as String
        val service = BackupService(context)
        val token = CancellationToken()
        val selection = PartSelection(setOf(home), emptyMap(), emptySet(), emptySet(), emptySet(), zoneDetails = setOf(home), packs = setOf("harbour"))
        // Left out, the pack is said to be used
        assertEquals(listOf("harbour"), app.treelune.core.backup.PartLinks.of(service.build(token)!!.json, selection.copy(packs = emptySet())).map { it.to.id })
        val file = File(context.cacheDir, "harbour.zip").also { service.writeZip(it.outputStream(), BackupService.Built(BackupPart.cut(service.build(token)!!.json, selection, emptyList()) { "Zone" }, emptyList(), emptySet()), token) }
        ok("zones.delete", mapOf("zone_id" to home))

        suspend fun arrived(selection: PartSelection): Map<String, Any?> {
            ok("icons.delete_pack", mapOf("pack_id" to "harbour"))
            val report = ok("backup.import_part", mapOf("uri" to Uri.fromFile(file).toString(), "selection" to JsonUtils.toMap(selection.toJson())))
            assertEquals("harbour/hut", AppDatabase.getDatabase(context).zoneDao().getAllZones().last { it.name == "Harbour" }.icon_name)
            return report
        }
        arrived(selection).let { assertEquals(1, it["packs_added"]); assertEquals(emptyList<String>(), it["packs_missing"]) }
        assertEquals(listOf("harbour"), arrived(selection.copy(packs = emptySet()))["packs_missing"])
        // Outside an import, an icon the app has not is refused as before
        assertFalse(Coordinator(context).processUserAction("zones.create", mapOf("name" to "Other", "icon_name" to "harbour/boat")).isSuccess)
    }
}

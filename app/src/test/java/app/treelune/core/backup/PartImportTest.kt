package app.treelune.core.backup

import android.net.Uri
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.demo.DemoContent
import app.treelune.core.demo.DemoFixture
import app.treelune.core.files.Files
import app.treelune.core.services.BackupService
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipInputStream

/**
 * What taking a part of a backup back promises (docs/DATA.md, « A part of the app »): the demo,
 * exported whole then brought back whole, arrives a second time through the services, each thing
 * under a new id that the things reading it follow, a variable whose name is taken under `_2`, a
 * routine off without provider; its identities, which the app holds, under their own ids, the one
 * retouched in the app said different and replaced when asked, the zones and routines speaking as
 * them; one step of the history, undone at once, the identity replaced back as it was; and a step
 * refused leaves nothing behind.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PartImportTest {

    /** What the demo's ids start with in the file these tests import: the user's own (demoExported). */
    private val OWN = "own-"

    private val context get() = RuntimeEnvironment.getApplication()
    private val database get() = AppDatabase.getDatabase(context)

    /**
     * The demo installed, then the whole app written into a file as the export writes it (the
     * app's folder, a document tree, has no stand-in here): its uri.
     */
    /**
     * The app's backup, the demo installed, its things given ids of the user's own (OWN): a part
     * never carries the demo (PartTree.withoutDemo), and these tests need a rich one to bring
     * back. Its identities and APIs keep their ids, held by the app, which the tests compare.
     */
    private suspend fun demoExported(): Uri {
        DemoFixture.installed(context)
        val built = File(context.cacheDir, "built.zip")
        val service = BackupService(context)
        val token = CancellationToken()
        assertTrue(service.writeZip(built.outputStream(), service.build(token)!!, token))
        val file = File(context.cacheDir, "backup.zip")
        ZipInputStream(built.inputStream()).use { input ->
            java.util.zip.ZipOutputStream(file.outputStream()).use { output ->
                generateSequence { input.nextEntry }.forEach { entry ->
                    val bytes = input.readBytes()
                    if (entry.name == "backup.json") {
                        val document = JSONObject(bytes.toString(Charsets.UTF_8))
                        val data = document.getJSONObject("data")
                        val kept = listOf("identities", "apis").flatMap { table ->
                            data.getJSONArray(table).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
                        }.toSet()
                        val ids = IdWords.words(document).filter { it.startsWith(DemoContent.PREFIX) && it !in kept }.distinct()
                            .associateWith { OWN + it.removePrefix(DemoContent.PREFIX) }
                        IdWords.replace(document, ids)
                        hideSome(data)
                        output.putNextEntry(java.util.zip.ZipEntry(entry.name))
                        output.write(document.toString().toByteArray(Charsets.UTF_8))
                    } else {
                        output.putNextEntry(java.util.zip.ZipEntry(entry.name))
                        output.write(bytes)
                    }
                    output.closeEntry()
                }
            }
        }
        return Uri.fromFile(file)
    }

    /**
     * A zone and a tool of it hidden in the file, each at the first place of its hidden part,
     * which a shown tile holds in the visible one: two grids, each counting its own places.
     */
    private fun hideSome(data: JSONObject) {
        fun rows(table: String) = data.getJSONArray(table).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val zone = rows("zones").first { it.getString("id") == OWN + "course" }
        val tool = rows("tool_instances").first { it.getString("zone_id") == zone.getString("id") && it.getInt("grid_y") > 0 }
        assertTrue(rows("tool_instances").any { it != tool && it.getString("zone_id") == zone.getString("id") })
        val shown = rows("zones").first { it.getString("id") != zone.getString("id") && it.optString("group") == zone.optString("group") }
        zone.put("hidden", true).put("grid_x", shown.getInt("grid_x")).put("grid_y", shown.getInt("grid_y"))
        tool.put("hidden", true).put("grid_x", 0).put("grid_y", 0)
        hiddenTool = JSONObject(tool.getString("config_json")).getString("name")
    }

    private var hiddenTool = ""

    /** The backup's document read from the file at [uri]. */
    private fun document(uri: Uri): JSONObject = ZipInputStream(File(uri.path!!).inputStream()).use { zip ->
        generateSequence { zip.nextEntry }.first { it.name == "backup.json" }
        JSONObject(zip.readBytes().toString(Charsets.UTF_8))
    }

    /**
     * Everything of the demo's ticked, by their ids of the user's own (OWN), each tool with its
     * entries, its Tasks and its APIs, and the identities its zones and routines speak as.
     */
    private fun everything(document: JSONObject): PartSelection {
        val data = document.getJSONObject("data")
        fun rows(table: String) = data.getJSONArray(table).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.filter { it.getString("id").startsWith(OWN) || (table == "apis" && it.getString("id").startsWith(DemoContent.PREFIX)) }
        fun ids(table: String) = rows(table).map { it.getString("id") }
        val spoken = (rows("zones") + rows("routines")).mapNotNull { BackupPart.identityOf(it) }.toSet()
        return PartSelection(ids("zones").toSet(), ids("tool_instances").associateWith { true }, ids("variables").toSet(), ids("routines").toSet(), spoken,
            ids("tasks").toSet(), ids("apis").toSet(), ids("zones").toSet())
    }

    // One test, the demo being installed once: a refused import first, then the whole one
    @Test
    fun `the demo's things as the user's own, brought back whole, arrive a second time under new ids, one step undone at once, a refused step leaving nothing`() = runBlocking {
        val uri = demoExported()

        // A step refused takes out what was written before it
        val whole = document(uri)
        val part = BackupPart.cut(whole, everything(whole), listOf("key")) { "Shared zone" }
        // The last tool of a type the app does not know: its creation is refused, after the others
        val tools = part.getJSONObject("data").getJSONArray("tool_instances")
        tools.getJSONObject(tools.length() - 1).put("tooltype", "nothing_such")
        val zones = database.zoneDao().getAllZones().size
        val tool = database.toolInstanceDao().getAllToolInstances().size
        val groups = database.appSettingsCategoryDao().getAllSettings().map { it.category to it.settings }

        val refused = try {
            PartImport(context).run(part, Files.importDir(context), emptyMap(), emptySet())
            null
        } catch (e: PartImport.Refused) {
            e
        }
        assertNotNull(refused)
        assertEquals(zones, database.zoneDao().getAllZones().size)
        assertEquals(tool, database.toolInstanceDao().getAllToolInstances().size)
        assertEquals(groups, database.appSettingsCategoryDao().getAllSettings().map { it.category to it.settings })

        // The whole demo brought back, one of its identities retouched in the app since, and replaced
        val selection = everything(document(uri))
        assertTrue(selection.identities.isNotEmpty())
        assertTrue(selection.tasks.isNotEmpty())
        assertTrue(selection.apis.isNotEmpty())
        val tasksBefore = database.taskDao().getAll()
        val eventsBefore = database.eventDao().getAll().size
        val apisBefore = database.apiDao().getAll().size
        val retouched = selection.identities.first()
        val original = database.identityDao().getById(retouched)!!.name
        assertTrue(Coordinator(context).processUserAction("identities.update", mapOf("identity_id" to retouched, "name" to "Retouched")).isSuccess)
        @Suppress("UNCHECKED_CAST")
        val held = Coordinator(context).processUserAction("backup.tree", mapOf("uri" to uri.toString())).data!!["identities"] as Map<String, String>
        assertEquals("different", held[retouched])
        (selection.identities - retouched).forEach { assertEquals(it, "same", held[it]) }
        val identitiesBefore = database.identityDao().getAll().size
        val zonesBefore = database.zoneDao().getAllZones().size
        val entriesBefore = database.toolDataDao().getAllEntries().size
        val variablesBefore = database.variableDao().getAll()

        // The name the import's screen says each variable arrives under, from what backup.tree reads
        val read = Coordinator(context).processUserAction("backup.tree", mapOf("uri" to uri.toString()))
        assertTrue("tree: ${read.error}", read.isSuccess)
        @Suppress("UNCHECKED_CAST")
        val tree = PartTree.read(JsonUtils.toJSONObject(read.data!!["tree"] as Map<String, Any?>))
        @Suppress("UNCHECKED_CAST")
        val said = PartImport.arrivalNames(
            tree.elements.filter { it.kind == PartElement.Kind.VARIABLE && it.id in selection.variables }.map { it.id to it.name },
            (read.data!!["taken_variable_names"] as List<String>).toSet()
        )

        val imported = Coordinator(context).processUserAction("backup.import_part", mapOf("uri" to uri.toString(), "selection" to selection.toJson(),
            "replace_identities" to listOf(retouched)))
        assertTrue("import: ${imported.error}", imported.isSuccess)
        assertEquals(0, imported.data!!["identities_added"])
        assertEquals(1, imported.data!!["identities_replaced"])
        assertEquals(identitiesBefore, database.identityDao().getAll().size)
        val replaced = database.identityDao().getById(retouched)!!.toIdentity()
        assertEquals(original, replaced.name)
        assertTrue(replaced.retouched().isEmpty())

        // Every zone, tool and entry a second time, the variables under a free name
        assertEquals(zonesBefore + selection.zones.size, database.zoneDao().getAllZones().size)
        assertEquals(2 * entriesBefore, database.toolDataDao().getAllEntries().size)
        val variables = database.variableDao().getAll()
        assertEquals(2 * variablesBefore.size, variables.size)
        variablesBefore.forEach { variable -> assertTrue(variable.name, variables.any { it.name == "${variable.name}_2" }) }
        // Each under the name the screen said, which the import's window says again
        assertEquals(said.values.toSet(), variables.filter { !it.id.startsWith(DemoContent.PREFIX) }.map { it.name }.toSet())
        @Suppress("UNCHECKED_CAST")
        assertEquals(
            said.mapKeys { (id, _) -> tree.elements.first { it.id == id }.name }.filter { (name, arrived) -> name != arrived },
            imported.data!!["renamed"] as Map<String, String>
        )

        // The readouts, which go with their zone when what they read goes too, a second time
        val readouts = database.readoutDao().getAll().filter { !it.id.startsWith(DemoContent.PREFIX) }
        assertEquals(database.readoutDao().getAll().count { it.id.startsWith(DemoContent.PREFIX) }, readouts.size)

        // A tool hidden arrives hidden, alone in its hidden part, the shown ones apart; a zone arrives shown
        val hidden = database.toolInstanceDao().getAllToolInstances().filter { !it.id.startsWith(DemoContent.PREFIX) && it.hidden }
        assertEquals(listOf(hiddenTool), hidden.map { JSONObject(it.config_json).getString("name") })
        assertEquals(0 to 0, hidden.single().let { it.grid_x to it.grid_y })
        assertTrue(database.zoneDao().getAllZones().none { it.hidden })

        // What the import's window counts: the zones created, the elements, the entries
        assertEquals(selection.zones.size, imported.data!!["zones"])
        assertEquals(selection.tools.size + selection.variables.size + selection.routines.size + selection.tasks.size + readouts.size, imported.data!!["elements"])
        assertEquals(entriesBefore, imported.data!!["entries"])

        // Each Task a second time, off, under a new id; the APIs, held already, kept as they are;
        // the events the Tasks, routines and tools name, a second time
        val tasks = database.taskDao().getAll().filter { !it.id.startsWith(DemoContent.PREFIX) }
        assertEquals(tasksBefore.size, tasks.size)
        tasks.forEach { task -> assertFalse(task.name, task.isEnabled) }
        assertEquals(tasksBefore.map { it.name }.sorted(), tasks.map { it.name }.sorted())
        assertEquals(0, imported.data!!["apis_added"])
        assertEquals(apisBefore, database.apiDao().getAll().size)
        assertTrue(database.eventDao().getAll().size > eventsBefore)

        // What arrived names nothing of the demo: each link followed its thing to its new id
        val demoIds = (selection.zones + selection.tools.keys + selection.variables + selection.routines + selection.tasks +
            database.eventDao().getAll().filter { it.id.startsWith(DemoContent.PREFIX) }.map { it.id } +
            database.toolDataDao().getAllEntries().filter { it.id.startsWith(DemoContent.PREFIX) }.map { it.id }).toSet()
        tasks.forEach { task -> assertFalse(task.stepsJson, IdWords.words(task.stepsJson).any { it in demoIds }) }
        val arrived = database.toolInstanceDao().getAllToolInstances().filter { !it.id.startsWith(DemoContent.PREFIX) }
        assertTrue(arrived.isNotEmpty())
        arrived.forEach { tool -> assertFalse(tool.config_json, IdWords.words(JSONObject(tool.config_json)).any { it in demoIds }) }
        database.toolDataDao().getAllEntries().filter { !it.id.startsWith(DemoContent.PREFIX) }.forEach { entry ->
            assertFalse(entry.data, IdWords.words(entry.data).any { it in demoIds })
        }
        variables.filter { !it.id.startsWith(DemoContent.PREFIX) }.forEach { variable ->
            assertFalse(variable.definitionJson, IdWords.words(variable.definitionJson).any { it in demoIds })
        }

        // A routine arrives off, without provider, speaking as its identity
        val demoRoutines = database.aiDao().getAllRoutines().filter { it.id.startsWith(DemoContent.PREFIX) }
        val routines = database.aiDao().getAllRoutines().filter { !it.id.startsWith(DemoContent.PREFIX) }
        assertEquals(selection.routines.size, routines.size)
        routines.forEach { routine ->
            assertFalse(routine.isEnabled)
            assertNull(routine.providerId)
            assertEquals(routine.name, demoRoutines.first { it.name == routine.name }.identityId, routine.identityId)
        }

        // One step of the history, which undoes it all
        @Suppress("UNCHECKED_CAST")
        val step = (Coordinator(context).processUserAction("history.list", mapOf("limit" to 1)).data!!["steps"] as List<Map<String, Any?>>).single()
        val undone = Coordinator(context).processUserAction("history.undo", mapOf("id" to step["id"]))
        assertTrue("undo: ${undone.error}", undone.isSuccess)
        assertEquals(zonesBefore, database.zoneDao().getAllZones().size)
        assertEquals(entriesBefore, database.toolDataDao().getAllEntries().size)
        assertEquals(tasksBefore.size, database.taskDao().getAll().size)
        assertEquals(eventsBefore, database.eventDao().getAll().size)
        assertEquals("Retouched", database.identityDao().getById(retouched)!!.name)
    }
}

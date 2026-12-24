package app.treelune.core.triggers

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.Source
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.tasks.TaskRun
import app.treelune.core.variables.VariableTools
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** What follows a write (docs/CORE.md, « Triggers »): behind a gesture on a screen, in order, none lost; waited for by any other writer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AfterWritesTest {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private lateinit var zoneId: String
    private lateinit var notesId: String

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        coordinator = Coordinator(context)
        zoneId = ok("zones.create", mapOf("name" to "Home"))["zone_id"] as String
        notesId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Notes")))["tool_instance_id"] as String
        // Something listens, or nothing would follow
        ok("tasks.create", mapOf("zone_id" to zoneId, "name" to "Listener", "triggers" to listOf(mapOf("kind" to Triggers.ENTRY_WRITTEN, "entries" to
            mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to notesId)), "writes" to listOf("deleted")))))
        Unit
    }

    @After
    fun tearDown() { AfterWrites.onScreen = false }

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    @Test
    fun `behind a gesture on screen, in the order of the writes`() = runBlocking {
        AfterWrites.onScreen = true
        val order = CopyOnWriteArrayList<Int>()
        val gate = CompletableDeferred<Unit>()
        AfterWrites.follow(context, byScreen = true) { gate.await(); order += 1; emptyList() }
        AfterWrites.follow(context, byScreen = true) { order += 2; emptyList() }
        // Both given back while the first still waits
        assertEquals(emptyList<Int>(), order)
        gate.complete(Unit)
        withTimeout(5_000) { while (order.size < 2) delay(5) }
        assertEquals(listOf(1, 2), order)
    }

    @Test
    fun `waited for by any other writer, and by a gesture off screen`() = runBlocking {
        for ((onScreen, byScreen) in listOf(true to false, false to true)) {
            AfterWrites.onScreen = onScreen
            var followed = false
            AfterWrites.follow(context, byScreen) { delay(50); followed = true; emptyList() }
            assertTrue(followed)
        }
    }

    @Test
    fun `behind the app's own write that asks for it, off screen too, done once settled`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var followed = false
        withTimeout(5_000) { withContext(AfterWrites.Behind) { AfterWrites.follow(context, byScreen = false) { gate.await(); followed = true; emptyList() } } }
        assertFalse(followed)
        gate.complete(Unit)
        withTimeout(5_000) { AfterWrites.settled() }
        assertTrue(followed)
    }

    @Test
    fun `an operation of the app gives back before what listens to it, slow as it is`() = runBlocking {
        val runs = AppDatabase.getDatabase(context).taskDao()
        val task = runs.getAll().last { it.name == "Listener" && it.zoneId == zoneId }
        val note = ok("tool_data.create", mapOf("tool_instance_id" to notesId, "data" to mapOf("content" to "x")))["id"]
        val gate = CompletableDeferred<Unit>()
        withContext(AfterWrites.Behind) {
            AfterWrites.follow(context, byScreen = false) { gate.await(); emptyList() }
            withTimeout(5_000) { assertTrue(coordinator.process(Source.SYSTEM, "tool_data.delete", mapOf("id" to note)).isSuccess) }
        }
        assertEquals(0, runs.getRuns(task.id, 10).size)
        gate.complete(Unit)
        withTimeout(10_000) { AfterWrites.settled() }
        assertEquals(1, runs.getRuns(task.id, 10).size)
    }

    @Test
    fun `a note deleted on screen still starts the Task that listens`() = runBlocking {
        val task = AppDatabase.getDatabase(context).taskDao().getAll().single { it.name == "Listener" }
        AfterWrites.onScreen = true
        val note = ok("tool_data.create", mapOf("tool_instance_id" to notesId, "data" to mapOf("content" to "x")))["id"]
        ok("tool_data.delete", mapOf("id" to note))
        withTimeout(10_000) { while (AppDatabase.getDatabase(context).taskDao().getRuns(task.id, 10).isEmpty()) delay(20) }
        assertEquals(TaskRun.Trigger.ENTRY.key, AppDatabase.getDatabase(context).taskDao().getRuns(task.id, 10).single().trigger)
    }

    @Test
    fun `the tools a variable reads are kept until a variable changes`() = runBlocking {
        fun counting(tool: String) = mapOf("terms" to mapOf("n" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool)), "reduction" to "COUNT"))),
            "values" to listOf(mapOf("key" to "value", "formula" to "n")))
        val other = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Other")))["tool_instance_id"] as String
        val variable = ok("variables.create", mapOf("zone_id" to zoneId, "name" to "count", "label" to "Count", "definition" to counting(notesId)))["variable_id"] as String
        val known = VariableTools.now(context)
        assertEquals(setOf(notesId), known.of(context, variable))
        ok("tool_data.create", mapOf("tool_instance_id" to notesId, "data" to mapOf("content" to "x")))
        assertSame(known, VariableTools.now(context))
        ok("variables.update", mapOf("variable_id" to variable, "definition" to counting(other)))
        assertNotSame(known, VariableTools.now(context))
        assertEquals(setOf(other), VariableTools.now(context).of(context, variable))
    }
}

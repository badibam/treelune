package app.treelune.core.tasks

import android.content.Context
import app.treelune.core.access.AccessGrant
import app.treelune.core.access.AccessLevel
import app.treelune.core.access.AccessMask
import app.treelune.core.access.AccessScope
import app.treelune.core.commands.CommandResult
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.triggers.Triggers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * What a step reads of entries (docs/CORE.md, « Tasks »): repeated once per entry of a selection,
 * each read by its fields, the computed ones too; the fields of an entry an event carried, a
 * Reference copied as it is stored.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StepEntriesTest {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private lateinit var zoneId: String
    private lateinit var peopleId: String

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private val today: LocalDate = LocalDate.now(ZoneId.systemDefault())

    private suspend fun table(name: String, vararg more: Pair<String, Any?>): String =
        ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "structured", "config" to mapOf("name" to name) + more))["tool_instance_id"] as String

    private suspend fun person(name: String, born: LocalDate, told: Boolean): String = ok("tool_data.create", mapOf("tool_instance_id" to peopleId, "name" to name,
        "data" to emptyMap<String, Any>(), "extra" to mapOf("born" to born.toString(), "tell_me" to told)))["id"] as String

    private fun reference(tool: String, multiple: Boolean) =
        mapOf("target" to mapOf("kinds" to listOf("ENTRY"), "tool_instances" to listOf(mapOf("kind" to "TOOL_INSTANCE", "id" to tool)))) + (if (multiple) mapOf("multiple" to true) else emptyMap())

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        coordinator = Coordinator(context)
        zoneId = ok("zones.create", mapOf("name" to "People"))["zone_id"] as String
        peopleId = table("Sheets",
            "extra_fields" to listOf(mapOf("display_name" to "Born", "type" to "DATE"), mapOf("display_name" to "Tell me", "type" to "BOOLEAN")),
            "computed_fields" to listOf(mapOf("display_name" to "Age", "type" to "NUMERIC", "formula" to "years(born, now())", "config" to mapOf("decimals" to 0))))
    }

    private fun item(field: String) = mapOf("item" to mapOf("field" to field))

    /** The sheets ticked whose birthday is today. */
    private val birthdays get() = mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to peopleId), "filters" to listOf(
        mapOf("left" to mapOf("field" to "extra.tell_me"), "op" to "=", "right" to mapOf("constant" to true)),
        mapOf("left" to mapOf("field" to "extra.born", "part" to "MONTH_DAY"), "op" to "=", "right" to mapOf("constant" to today.toString())))))

    private suspend fun create(steps: List<Map<String, Any?>>, triggers: List<Map<String, Any?>>? = null): CommandResult =
        coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Task ${java.util.UUID.randomUUID()}", "steps" to steps) + (triggers?.let { mapOf("triggers" to it) } ?: emptyMap()))

    private suspend fun run(steps: List<Map<String, Any?>>): TaskRunEntity {
        val made = create(steps)
        assertTrue(made.error, made.isSuccess)
        val dao = AppDatabase.getDatabase(context).taskDao()
        val run = dao.getRun(TaskRunner.start(context, dao.get(made.data!!["task_id"] as String)!!, TaskRun.Trigger.MANUAL, System.currentTimeMillis(), awaited = true))!!
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        return run
    }

    private suspend fun entries(toolId: String): List<Map<*, *>> =
        (ok("tool_data.get", mapOf("tool_instance_id" to toolId))["entries"] as List<*>).map { it as Map<*, *> }

    @Test
    fun aMessagePerEntryOfASelection_isSentAtOnce_withItsNameAndItsAge() = runBlocking {
        person("Ana", today.minusYears(34), told = true)
        person("Rui", today.minusYears(40), told = false)
        person("Eva", today.minusYears(20).plusDays(3), told = true)
        val messages = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "messages", "config" to mapOf("name" to "Birthdays", "enabled" to true)))["tool_instance_id"] as String

        val run = run(listOf(mapOf("kind" to TaskSteps.TOOL_OPERATION, "tool_instance_id" to messages, "operation" to "execute", "for_each" to birthdays,
            "params" to mapOf("title" to item("name"), "content" to item("computed.age")))))

        assertEquals(1, TaskRun.results(run.resultsJson).single().repeated)
        val sent = entries(messages).single()
        assertEquals("Ana" to "34", (sent["data"] as Map<*, *>).let { it["title"] to it["content"] })
        assertFalse("pending" == (sent["state"] as Map<*, *>)["status"])
    }

    @Test
    fun eachEntry_isChangedByItsId_inTheSelectionsCount() = runBlocking {
        listOf("Ana", "Rui", "Eva").forEach { person(it, today, told = false) }
        val firstTwo = mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to peopleId),
            "sort" to listOf(mapOf("field" to "name", "direction" to "asc")), "limit" to 2))
        run(listOf(mapOf("kind" to TaskSteps.UPDATE_ENTRY, "tool_instance_id" to peopleId, "entry" to item("id"), "for_each" to firstTwo,
            "values" to mapOf("extra.tell_me" to mapOf("constant" to true)))))
        assertEquals(setOf("Ana", "Eva"), entries(peopleId).filter { (it["extra"] as Map<*, *>)["tell_me"] == true }.map { it["name"] }.toSet())
    }

    @Test
    fun anEntrysCondition_isJudgedOnItsFields() = runBlocking {
        person("Ana", today, told = true)
        person("Rui", today, told = false)
        val notes = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Notes")))["tool_instance_id"] as String
        run(listOf(mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notes, "values" to mapOf("data.content" to item("name")),
            "for_each" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to peopleId))),
            "when" to listOf(mapOf("left" to item("extra.tell_me"), "op" to "=", "right" to mapOf("constant" to true))))))
        assertEquals(listOf("Ana"), entries(notes).map { (it["data"] as Map<*, *>)["content"] })
    }

    @Test
    fun aFieldTheEntriesDoNotHave_orAToolGone_isRefusedWhenWritten() = runBlocking {
        fun step(selection: Map<String, Any?>, field: String) = listOf(mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to peopleId, "for_each" to selection, "values" to mapOf("name" to item(field))))
        assertFalse(create(step(birthdays, "extra.height")).isSuccess)
        assertFalse(create(step(mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to "gone"))), "name")).isSuccess)
        assertFalse(create(step(mapOf("selection" to emptyMap<String, Any>()), "name")).isSuccess)
    }

    /** A leaf per person, and what its touch says: an event carrying the leaf; the steps copying its person, held by one, into « With », which holds several. */
    private suspend fun leaves(): Triple<String, String, String> {
        val leaves = table("Leaves", "extra_fields" to listOf(mapOf("display_name" to "Person", "type" to "REFERENCE", "config" to reference(peopleId, multiple = false))))
        val contacts = table("Contacts", "extra_fields" to listOf(mapOf("display_name" to "With", "type" to "REFERENCE", "config" to reference(peopleId, multiple = true))))
        val event = ok("events.create", mapOf("zone_id" to zoneId, "name" to "Contact", "values" to listOf(
            mapOf("name" to "leaf", "type" to "entry", "tool_instance_id" to mapOf("kind" to "TOOL_INSTANCE", "id" to leaves)))))["event_id"] as String
        return Triple(leaves, contacts, event)
    }

    private fun copying(contacts: String, field: String) = listOf(mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to contacts,
        "values" to mapOf("name" to mapOf("constant" to "Contact"), "extra.with" to mapOf("received" to mapOf("value" to field)))))

    private fun listening(event: String) = listOf(mapOf("kind" to Triggers.EVENT, "event" to mapOf("kind" to "EVENT", "id" to event)))

    @Test
    fun aReferenceOfTheEntryAnEventCarried_isCopiedAsStored() = runBlocking {
        val (leaves, contacts, event) = leaves()
        val ana = person("Ana", today, told = false)
        val leaf = ok("tool_data.create", mapOf("tool_instance_id" to leaves, "name" to "Leaf", "data" to emptyMap<String, Any>(),
            "extra" to mapOf("person" to mapOf("kind" to "ENTRY", "id" to ana))))["id"] as String
        assertFalse(create(copying(contacts, "leaf.extra.height"), listening(event)).isSuccess)
        val made = create(copying(contacts, "leaf.extra.person"), listening(event))
        assertTrue(made.error, made.isSuccess)

        ok("events.emit", mapOf("event_id" to event, "values" to mapOf("leaf" to leaf)))
        repeat(100) { if (entries(contacts).isEmpty()) delay(50) }

        val with = (entries(contacts).single()["extra"] as Map<*, *>)["with"] as List<*>
        assertEquals(listOf(ana), with.map { (it as Map<*, *>)["id"] })
    }

    @Test
    fun anAiHeldToAMask_readsNeitherEntriesNorTheirFields_beyondIt() = runBlocking {
        val (_, contacts, event) = leaves()
        fun scope(vararg tools: String) = AccessScope(AccessMask(listOf(AccessGrant(Reference(ReferenceKind.TOOL_INSTANCE, contacts), AccessLevel.USE)) +
            tools.map { AccessGrant(Reference(ReferenceKind.TOOL_INSTANCE, it), AccessLevel.READ) }), "Weekly")
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        val triggers = Triggers.read(app.treelune.core.utils.JsonUtils.toJSONArray(listening(event)).toString())
        val leavesId = app.treelune.core.events.EventValues.read(AppDatabase.getDatabase(context).eventDao().get(event)!!.valuesJson).single().toolInstanceId!!
        suspend fun refused(steps: List<Map<String, Any?>>, scope: AccessScope) =
            withContext(scope) { TaskSteps.reachRefusal(app.treelune.core.utils.JsonUtils.toJSONArray(steps), triggers, scope, context, s) } != null

        val carried = copying(contacts, "leaf.extra.person")
        assertTrue(refused(carried, scope()))
        assertFalse(refused(carried, scope(leavesId)))
        val repeated = listOf(mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to contacts, "for_each" to birthdays, "values" to mapOf("name" to item("name"))))
        assertTrue(refused(repeated, scope()))
        assertFalse(refused(repeated, scope(peopleId)))
    }
}

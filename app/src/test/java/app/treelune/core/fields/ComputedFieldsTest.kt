package app.treelune.core.fields

import app.treelune.core.access.AccessGrant
import app.treelune.core.access.AccessLevel
import app.treelune.core.access.AccessMask
import app.treelune.core.access.AccessScope
import app.treelune.core.commands.CommandResult
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The fields of an entry computed on its others (ComputedFields), through the dispatcher: declared
 * in the config and checked there, computed at each read, through a reference, never stored; a
 * field missing named, never a 0; refused where an entry is written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComputedFieldsTest {

    private val coordinator by lazy { Coordinator(RuntimeEnvironment.getApplication()) }
    private lateinit var zone: String
    private lateinit var foods: String
    private lateinit var rice: String

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private fun number(name: String) = mapOf("display_name" to name, "type" to "NUMERIC", "config" to mapOf("decimals" to 1))

    @Before
    fun setUp() = runBlocking {
        zone = ok("zones.create", mapOf("name" to "Food"))["zone_id"] as String
        foods = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "structured", "config" to mapOf("name" to "Foods", "extra_fields" to listOf(number("Kcal")))))["tool_instance_id"] as String
        rice = ok("tool_data.create", mapOf("tool_instance_id" to foods, "name" to "Rice", "data" to emptyMap<String, Any>(), "extra" to mapOf("kcal" to 130)))["id"] as String
    }

    private fun meals(vararg computed: Map<String, Any?>) = mapOf("name" to "Meals", "extra_fields" to listOf(number("Grams"),
        mapOf("display_name" to "Food", "type" to "REFERENCE", "config" to mapOf("target" to mapOf("kinds" to listOf("ENTRY"), "tool_instances" to listOf(mapOf("kind" to "TOOL_INSTANCE", "id" to foods))))),
        mapOf("display_name" to "Born", "type" to "DATE"), mapOf("display_name" to "Time", "type" to "DURATION")), "computed_fields" to computed.toList())

    private fun computed(label: String, formula: String, type: String = "NUMERIC") =
        mapOf("display_name" to label, "formula" to formula, "type" to type) + (if (type == "NUMERIC") mapOf("config" to mapOf("decimals" to 0, "unit" to "kcal")) else emptyMap())

    private suspend fun create(vararg fields: Map<String, Any?>): CommandResult =
        coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "structured", "config" to meals(*fields)))

    private val energy = computed("Energy", "grams × food.kcal ÷ 100")

    private suspend fun entry(tool: String, extra: Map<String, Any?>): String =
        ok("tool_data.create", mapOf("tool_instance_id" to tool, "name" to "Meal", "data" to emptyMap<String, Any>(), "extra" to extra))["id"] as String

    @Suppress("UNCHECKED_CAST")
    private suspend fun read(tool: String, fields: List<String>? = null): List<Map<String, Any?>> =
        ok("tool_data.get", mapOf("tool_instance_id" to tool) + (fields?.let { mapOf("fields" to it) } ?: emptyMap()))["entries"] as List<Map<String, Any?>>

    private fun energyOf(entry: Map<*, *>): Int = ((entry["computed"] as Map<*, *>)["energy"] as Number).toInt()

    private val lunch get() = mapOf("grams" to 250, "food" to mapOf("kind" to "ENTRY", "id" to rice))

    @Test
    fun `a formula through a reference is computed at each read, following what it reads, and stored nowhere`() = runBlocking {
        val tool = create(energy).let { assertTrue(it.error, it.isSuccess); it.data!!["tool_instance_id"] as String }
        val id = entry(tool, lunch)
        assertEquals(325, energyOf(read(tool).single()))
        ok("tool_data.update", mapOf("id" to rice, "extra" to mapOf("kcal" to 100)))
        assertEquals(250, energyOf(read(tool).single()))
        assertEquals(250, energyOf(ok("tool_data.get_single", mapOf("entry_id" to id))["entry"] as Map<*, *>))
        val stored = app.treelune.core.database.AppDatabase.getDatabase(RuntimeEnvironment.getApplication()).toolDataDao().getById(id)!!
        assertFalse("energy" in stored.extra!! || "energy" in stored.data)
        // Asked for by its path, or not at all
        val asked = read(tool, listOf("id", "computed.energy")).single()
        assertEquals(setOf("id", "computed"), asked.keys)
        assertEquals(250, energyOf(asked))
        assertEquals(mapOf("id" to id), read(tool, listOf("id")).single())
    }

    @Test
    fun `what is missing leaves no value and is named`() = runBlocking {
        val tool = create(energy, computed("Age", "years(born, now())"), computed("Ratio", "grams / (grams - grams)")).data!!["tool_instance_id"] as String
        entry(tool, lunch - "food")
        val read = read(tool).single()
        assertEquals(emptyMap<String, Any>(), read["computed"])
        // Divided by zero, it lacks no field
        assertEquals(mapOf("energy" to "food", "age" to "born"), read["computed_missing"])
        assertEquals(ComputedFields.Missing("food"), ComputedFields.shown(read)["energy"])
    }

    @Test
    fun `a duration is kept as one, a pace included, and refused as a number`() = runBlocking {
        val tool = create(computed("Pace", "time / grams", "DURATION")).let { assertTrue(it.error, it.isSuccess); it.data!!["tool_instance_id"] as String }
        entry(tool, mapOf("time" to 3_000_000L, "grams" to 10))
        assertEquals(mapOf("pace" to 300_000L), read(tool).single()["computed"])
        assertFalse(create(computed("Total", "time + time")).isSuccess)
        assertTrue(create(computed("Hours", "hours(time)")).isSuccess)
    }

    @Test
    fun `a formula is checked when the config is written, and so is the removal of a field it reads`() = runBlocking {
        listOf("grams +", "weight * 2", "food.protein", "born * 2", "name", "{var:x.value}").forEach { assertFalse(it, create(computed("Wrong", it)).isSuccess) }
        val tool = create(energy).data!!["tool_instance_id"] as String
        @Suppress("UNCHECKED_CAST")
        val config = (ok("tools.get", mapOf("tool_instance_id" to tool))["tool_instance"] as Map<*, *>)["config"] as Map<String, Any?>
        val field = (config["computed_fields"] as List<*>).single() as Map<*, *>
        assertEquals("energy" to "grams × food.kcal ÷ 100", field["name"] to field["formula"])
        val without = config + ("extra_fields" to (config["extra_fields"] as List<*>).filter { (it as Map<*, *>)["name"] != "grams" })
        val refused = coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to tool, "config" to without, "confirm_migration" to true))
        assertTrue(refused.error, !refused.isSuccess && "grams" in refused.error!!)
        // Written as a value of the entry, it is no field of it
        assertFalse(coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to tool, "name" to "Meal", "data" to emptyMap<String, Any>(), "extra" to mapOf("energy" to 3))).isSuccess)
        // Read by the schema of its entries, as the app's alone
        val schema = org.json.JSONObject(app.treelune.core.tools.BaseSchemas.getEntrySchema(app.treelune.tools.structured.StructuredToolType, tool, RuntimeEnvironment.getApplication()))
        assertTrue(schema.getJSONObject("properties").getJSONObject("computed").getBoolean("system_managed"))
    }

    @Test
    fun `a reader whose mask does not reach the entry referred to reads no value of it`() = runBlocking {
        val elsewhere = ok("zones.create", mapOf("name" to "Elsewhere"))["zone_id"] as String
        val tool = ok("tools.create", mapOf("zone_id" to elsewhere, "tooltype" to "structured", "config" to meals(energy)))["tool_instance_id"] as String
        entry(tool, lunch)
        val scope = AccessScope(AccessMask(listOf(AccessGrant(Reference(ReferenceKind.ZONE, elsewhere), AccessLevel.READ))), "Routine")
        val read = withContext(scope) { read(tool) }.single()
        assertNull((read["computed"] as Map<*, *>)["energy"])
    }
}

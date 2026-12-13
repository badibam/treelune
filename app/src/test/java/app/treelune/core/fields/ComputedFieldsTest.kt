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
        ok("tool_data.get", mapOf("tool_instance_id" to tool) + (fields?.let { mapOf("fields" to it) } ?: mapOf("computed" to true)))["entries"] as List<Map<String, Any?>>

    private fun energyOf(entry: Map<*, *>): Int = ((entry["computed"] as Map<*, *>)["energy"] as Number).toInt()

    private val lunch get() = mapOf("grams" to 250, "food" to mapOf("kind" to "ENTRY", "id" to rice))

    @Test
    fun `a formula through a reference is computed at each read, following what it reads, and stored nowhere`() = runBlocking {
        val tool = create(energy).let { assertTrue(it.error, it.isSuccess); it.data!!["tool_instance_id"] as String }
        val id = entry(tool, lunch)
        assertEquals(325, energyOf(read(tool).single()))
        ok("tool_data.update", mapOf("id" to rice, "extra" to mapOf("kcal" to 100)))
        assertEquals(250, energyOf(read(tool).single()))
        assertEquals(250, energyOf(ok("tool_data.get_single", mapOf("entry_id" to id, "computed" to true))["entry"] as Map<*, *>))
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

    private suspend fun journal(config: Map<String, Any?>): CommandResult = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "notes", "config" to config))

    private suspend fun note(tool: String, at: Long, extra: Map<String, Any?>): String =
        ok("tool_data.create", mapOf("tool_instance_id" to tool, "timestamp" to at, "data" to mapOf("content" to "x"), "extra" to extra))["id"] as String

    private val day = 24 * 3600_000L

    /** A variable reading the latest target noted, up to the instant it is read at. */
    private suspend fun target(name: String): String {
        val targets = journal(mapOf("name" to "Targets", "extra_fields" to listOf(number("Target")))).data!!["tool_instance_id"] as String
        val now = System.currentTimeMillis()
        note(targets, now - 10 * day, mapOf("target" to 2000))
        note(targets, now - 3 * day, mapOf("target" to 2500))
        return ok("variables.create", mapOf("zone_id" to zone, "name" to name, "label" to "Target", "definition" to mapOf(
            "terms" to mapOf("read" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to targets),
                "period" to mapOf("end" to mapOf("relative" to "NOW"))), "field" to "extra.target", "reduction" to "FIRST"))),
            "values" to listOf(mapOf("formula" to "read")))))["variable_id"] as String
    }

    private fun share(target: String, at: String? = null) = mapOf("name" to "Plates", "extra_fields" to listOf(number("Eaten")), "computed_fields" to listOf(
        mapOf("display_name" to "Share", "formula" to "eaten / $target * 100", "type" to "NUMERIC", "config" to mapOf("decimals" to 0)) + (at?.let { mapOf("variables_at" to it) } ?: emptyMap())))

    private fun shares(read: List<Map<String, Any?>>) = read.map { ((it["computed"] as Map<*, *>)["share"] as Number).toInt() }

    @Test
    fun `a variable is read at the entry's moment, or as of now when the field says so`() = runBlocking {
        target("target_then")
        val now = System.currentTimeMillis()
        val then = journal(share("target_then")).let { assertTrue(it.error, it.isSuccess); it.data!!["tool_instance_id"] as String }
        val today = journal(share("target_then", "NOW")).data!!["tool_instance_id"] as String
        for (tool in listOf(then, today)) { note(tool, now - 5 * day, mapOf("eaten" to 500)); note(tool, now - day, mapOf("eaten" to 500)) }
        // Newest first: 500 of 2500, then 500 of the 2000 of that day
        assertEquals(listOf(20, 25), shares(read(then)))
        assertEquals(listOf(20, 20), shares(read(today)))
    }

    @Test
    fun `entries are put in order by a computed field, those without a value last, a page taken after`() = runBlocking {
        val tool = create(energy).data!!["tool_instance_id"] as String
        for (grams in listOf(200, 50, 400)) entry2(tool, "Plate $grams", lunch + ("grams" to grams))
        entry2(tool, "Unknown", emptyMap())
        suspend fun names(vararg more: Pair<String, Any>) = (ok("tool_data.get", mapOf("tool_instance_id" to tool, "sort" to listOf(mapOf("field" to "computed.energy", "direction" to "desc"))) + more)["entries"] as List<*>)
            .map { (it as Map<*, *>)["name"] }
        assertEquals(listOf("Plate 400", "Plate 200", "Plate 50", "Unknown"), names())
        assertEquals(listOf("Plate 50", "Unknown"), names("limit" to 2, "page" to 2))
        // No filter takes one
        assertFalse(coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to tool,
            "filters" to listOf(mapOf("left" to mapOf("field" to "computed.energy"), "op" to ">", "right" to mapOf("constant" to 1))))).isSuccess)
    }

    private suspend fun entry2(tool: String, name: String, extra: Map<String, Any?>) =
        ok("tool_data.create", mapOf("tool_instance_id" to tool, "name" to name, "data" to emptyMap<String, Any>(), "extra" to extra))

    private fun reading(tool: String, field: String, reduction: String) =
        mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool), "sort" to listOf(mapOf("field" to "name", "direction" to "asc"))), "field" to field, "reduction" to reduction)

    @Test
    fun `a reading takes a computed field as any other, in full, at each instant, and fails on an entry without it`() = runBlocking {
        val tool = create(computed("Third", "grams / 3"), computed("Age", "years(born, now())")).data!!["tool_instance_id"] as String
        repeat(3) { entry2(tool, "Plate $it", mapOf("grams" to 1, "born" to "1990-09-16")) }
        val sum = ok("readings.read", reading(tool, "computed.third", "SUM") + ("reference" to System.currentTimeMillis()))
        // Three thirds, shown without decimals, are one, not three zeros
        assertEquals(1.0, (sum["value"] as Number).toDouble(), 1e-6)
        fun at(year: Int) = java.time.LocalDate.of(year, 12, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() + day / 2
        val ages = (ok("readings.read", reading(tool, "computed.age", "MAX") + ("at" to listOf(at(2020), at(2026))))["values"] as List<*>).map { ((it as Map<*, *>)["value"] as Number).toInt() }
        assertEquals(listOf(30, 36), ages)
        entry2(tool, "Empty", emptyMap())
        assertTrue("failure" in ok("readings.read", reading(tool, "computed.third", "SUM") + ("reference" to System.currentTimeMillis())))
    }

    @Test
    fun `a variable and a computed field that would read each other are refused, from either side`() = runBlocking {
        val target = target("target_loop")
        val plates = journal(share("target_loop")).data!!["tool_instance_id"] as String
        suspend fun reads(name: String, field: String?, reduction: String) = coordinator.processUserAction("variables.create", mapOf("zone_id" to zone, "name" to name, "label" to name, "definition" to mapOf(
            "terms" to mapOf("read" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to plates)), "reduction" to reduction) + (field?.let { mapOf("field" to it) } ?: emptyMap()))),
            "values" to listOf(mapOf("formula" to "read")))))
        // A variable on the share, then the target made to read it
        val total = reads("total_share", "computed.share", "SUM").let { assertTrue(it.error, it.isSuccess); it.data!!["variable_id"] as String }
        assertFalse(coordinator.processUserAction("variables.update", mapOf("variable_id" to target, "definition" to mapOf("values" to listOf(mapOf("formula" to "total_share"))))).isSuccess)
        // The field made to read a variable on itself
        @Suppress("UNCHECKED_CAST")
        val config = (ok("tools.get", mapOf("tool_instance_id" to plates))["tool_instance"] as Map<*, *>)["config"] as Map<String, Any?>
        fun with(formula: String) = config + ("computed_fields" to (config["computed_fields"] as List<*>).map { (it as Map<*, *>) + ("formula" to formula) })
        assertFalse(coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to plates, "config" to with("eaten / total_share"))).isSuccess)
        // One that only counts the entries reads no computed field: no loop, and none when it runs
        val count = reads("count_plates", null, "COUNT").data!!["variable_id"] as String
        ok("tools.update", mapOf("tool_instance_id" to plates, "config" to with("eaten / count_plates")))
        note(plates, System.currentTimeMillis() - day, mapOf("eaten" to 10))
        assertEquals(listOf(10), shares(read(plates)))
        // What the total reads: the plates, and through the share's formula what its variable reads
        val read = ((ok("variables.get", mapOf("variable_id" to total))["variable"] as Map<*, *>)["tools_read"] as List<*>)
        assertTrue(plates in read && count.isNotEmpty())
    }
}

package app.treelune.core.demo

import app.treelune.core.coordinator.GivenId
import app.treelune.core.coordinator.Source
import app.treelune.core.fields.FieldNameGenerator
import app.treelune.core.grid.Grid
import app.treelune.core.grid.ZonePositions
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Covers the demo the app ships, read from its assets as the service reads
 * them: the same text keys in both languages, every key the structure asks for given, the prefix on every id and the suffix on every variable, ids unique, the zones and
 * each section of tools laid out on their grid, the user's field names kept as given, and the
 * given ids accepted from the app alone.
 */
class DemoContentTest {

    private fun asset(name: String) = JSONObject(File("src/main/assets/demo/$name").readText(Charsets.UTF_8))

    private val structure = asset("structure.json")
    /** The zones made anew (docs/design/demo.md), whose tiles of every kind are placed by hand. */
    private val rebuilt = setOf("demo-course", "demo-work", "demo-kitchen")
    private val languages = listOf("texts-en.json", "texts-fr.json")

    private fun read(language: String = "texts-en.json") = DemoContent.read(structure, asset(language))

    @Test
    fun `both languages give the same text keys`() {
        val (en, fr) = languages.map { asset(it).keys().asSequence().toSet() }
        assertEquals(en, fr)
    }

    @Test
    fun `the demo reads whole in each language, every id prefixed and unique, every variable suffixed`() {
        for (language in languages) {
            val content = read(language)
            val ids = (content.zones + content.tools + content.variables).map { it.getString("id") }
            assertEquals(ids.size, ids.toSet().size)
            content.zones.forEach { assertEquals(content.group, it.getString("group")) }
        }
    }

    @Test
    fun `a text missing refuses the demo`() {
        val texts = asset("texts-en.json").apply { remove("course_name") }
        assertTrue(runCatching { DemoContent.read(structure, texts) }.isFailure)
    }

    @Test
    fun `the zones take the four sizes without a body, and lie on the grid without overlapping`() {
        val zones = read().zones
        assertEquals(setOf("4x1", "4x2", "4x3", "2x2"), zones.map { it.getString("tile_size") }.toSet())
        assertTrue(Grid.isLaidOut(zones.map { tile(it, it.getString("tile_size")) }))
    }

    @Test
    fun `each section of tools lies on its grid, in a group its zone has`() {
        val content = read()
        val groups = content.zones.associate { it.getString("id") to it.getJSONArray("tool_groups").strings() }
        content.tools.groupBy { it.getString("zone_id") to it.getJSONObject("config").optString("group") }.forEach { (section, tools) ->
            if (section.second.isNotEmpty()) assertTrue(section.toString(), section.second in groups.getValue(section.first))
            if (section.first !in rebuilt) assertTrue(section.toString(), Grid.isLaidOut(tools.map { tile(it, it.getJSONObject("config").getString("tile_size")) }))
        }
    }

    @Test
    fun `the user's fields are named as given, the generator keeping each name`() {
        read().tools.forEach { tool ->
            val fields = tool.getJSONObject("config").optJSONArray("extra_fields") ?: return@forEach
            (0 until fields.length()).map { fields.getJSONObject(it).getString("name") }.forEach { name ->
                assertEquals(name, FieldNameGenerator.generateName(name, emptyList()))
            }
        }
    }

    @Test
    fun `every id a config names exists, and a tool another one reads is created before it`() {
        val content = read()
        // As the service creates them: the zones, the tools naming no variable, the variables, the others
        fun configs(tools: List<JSONObject>) = tools.map { it.getString("id") to it.getJSONObject("config") }
        val (namingVariables, others) = content.tools.partition { DemoContent.namesVariable(it) }
        val order = content.zones.map { it.getString("id") to JSONObject() } + configs(others) +
            content.variables.map { it.getString("id") to it.getJSONObject("definition") } + configs(namingVariables)
        // An entry's id is there once its tool is, its entries written with it (DemoContent.namedEntries)
        val held = asset("entries.json").let { hand -> hand.keys().asSequence().filter { it.startsWith("demo-") }.associateWith { tool -> hand.getJSONArray(tool).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } } }.toMap() }
        val all = order.map { it.first } + held.values.flatten()
        val created = mutableSetOf<String>()
        for ((id, body) in order) {
            Regex("\"(demo-[a-z0-9-]+)\"").findAll(body.toString()).map { it.groupValues[1] }.forEach { named ->
                assertTrue("$id names $named, which the demo does not create", named in all)
                assertTrue("$id names $named, not created before it", named in created)
            }
            created.add(id)
            created += held[id].orEmpty()
        }
    }

    @Test
    fun `the demo shows every tool type`() {
        assertEquals(app.treelune.core.tools.ToolTypeScanner.scanForToolTypes().keys, read().tools.map { it.getString("tooltype") }.toSet())
    }

    @Test
    fun `each tile is placed by hand in its section, the hidden ones apart, none over another`() {
        val content = read()
        content.tiles.filter { it.getString("zone_id") in rebuilt }
            .groupBy { Triple(it.getString("zone_id"), DemoContent.groupOf(it), it.optBoolean(DemoContent.HIDDEN)) }.forEach { (section, tiles) ->
                assertTrue(section.toString(), Grid.isLaidOut(tiles.map { tile(it, it.optString("tile_size").ifEmpty { it.getJSONObject("config").getString("tile_size") }) }))
            }
    }

    @Test
    fun `the routines are off, each with its instruction, a catch-up with a schedule only, in a group its zone has`() {
        for (language in languages) {
            val content = read(language)
            assertTrue(content.routines.isNotEmpty())
            val groups = content.zones.associate { it.getString("id") to it.getJSONArray("tool_groups").strings() }
            content.routines.forEach { routine ->
                assertFalse(routine.getBoolean("is_enabled"))
                assertTrue(routine.getString("seed").isNotBlank())
                // Its pointers read as the routine's screen reads one
                routine.optJSONArray("pointers")?.let { pointers ->
                    (0 until pointers.length()).forEach {
                        val pointer = app.treelune.core.ai.enrichments.PointerConfig.fromJson(pointers.getJSONObject(it)) { key -> key }
                        assertEquals(null, pointer.selection.problem { key -> key })
                    }
                }
                assertEquals(routine.has("schedule"), routine.has("catch_up"))
                routine.optString("group").takeIf { it.isNotEmpty() }?.let { assertTrue(it in groups.getValue(routine.getString("zone_id"))) }
            }
        }
    }

    @Test
    fun `a Task that calls an API is off, sending nothing out of the phone before one switches it on, and a catch-up with a schedule only`() {
        for (language in languages) {
            val content = read(language)
            assertTrue(content.tasks.isNotEmpty())
            content.tasks.forEach { task ->
                val steps = task.getJSONArray("steps")
                val calls = (0 until steps.length()).any { steps.getJSONObject(it).getString("kind") == "call_api" }
                if (calls) assertFalse(task.getString("id"), task.getBoolean("is_enabled"))
                assertEquals(task.has("schedule"), task.has("catch_up"))
            }
        }
    }

    @Test
    fun `no tool is always sent, which would put the demo's data in every prompt of whoever installs it, and Giulia speaks in a conversation routine`() {
        val content = read()
        assertTrue(content.tools.none { it.getJSONObject("config").optBoolean("always_send") })
        val identities = content.identities.map { it.getString("id") }.toSet()
        assertTrue(content.routines.any { it.optString("identity_id") in identities && it.optString("usage") == "conversation" })
        // Routines held to an access
        assertTrue(content.routines.all { it.has("access") })
    }

    @Test
    fun `a chart's columns are named as the chart takes them, in each language, and each one folded is one of its layer`() {
        for (language in languages) {
            fun layers(value: Any?): List<JSONObject> = when (value) {
                is JSONObject -> (if (value.has("columns") && value.has("mark")) listOf(value) else emptyList()) + value.keys().asSequence().flatMap { layers(value.get(it)) }
                is JSONArray -> (0 until value.length()).flatMap { layers(value.get(it)) }
                else -> emptyList()
            }
            read(language).tools.filter { it.getString("tooltype") == "chart" }.flatMap { layers(it.getJSONObject("config")) }.forEach { layer ->
                val names = layer.getJSONArray("columns").let { c -> (0 until c.length()).map { c.getJSONObject(it).getString("name") } }
                names.forEach { assertTrue("$language: $it", app.treelune.core.services.VariableService.NAME.matches(it)) }
                layer.optJSONArray("transform")?.let { t -> (0 until t.length()).mapNotNull { t.getJSONObject(it).optJSONArray("fold") } }
                    ?.forEach { fold -> (0 until fold.length()).forEach { assertTrue("$language: ${fold.getString(it)}", fold.getString(it) in names) } }
            }
        }
    }

    @Test
    fun `a filter on a choice of the user's takes the operators a choice takes`() {
        val content = read()
        val choices = content.tools.associate { tool ->
            tool.getString("id") to (tool.getJSONObject("config").optJSONArray("extra_fields")?.let { f ->
                (0 until f.length()).map { f.getJSONObject(it) }.filter { it.getString("type") == "CHOICE" }.map { "extra." + it.getString("name") }
            } ?: emptyList()).toSet()
        }
        fun walk(value: Any?) {
            when (value) {
                is JSONObject -> {
                    val target = value.optJSONObject("target")?.optString("id")
                    value.optJSONArray("filters")?.takeIf { target != null }?.let { filters ->
                        (0 until filters.length()).map { filters.getJSONObject(it) }.forEach { filter ->
                            val field = filter.optJSONObject("left")?.optString("field")
                            if (field in choices[target].orEmpty()) assertTrue("$target $field ${filter.getString("op")}", filter.getString("op") in setOf("in", "absent", "present"))
                        }
                    }
                    value.keys().forEach { walk(value.get(it)) }
                }
                is JSONArray -> (0 until value.length()).forEach { walk(value.get(it)) }
            }
        }
        (content.tools + content.variables).forEach(::walk)
    }

    @Test
    fun `a field whose type has no settings carries no config`() {
        read().tools.forEach { tool ->
            val fields = tool.getJSONObject("config").optJSONArray("extra_fields") ?: return@forEach
            (0 until fields.length()).map { fields.getJSONObject(it) }.forEach { field ->
                val type = app.treelune.core.fields.FieldType.valueOf(field.getString("type"))
                if (app.treelune.core.fields.settings.FieldTypeSettings.configNodes(type) { it }.isEmpty())
                    assertFalse("${tool.getString("id")} ${field.getString("name")}", field.has("config"))
            }
        }
    }

    @Test
    fun `names and descriptions keep within their lengths, in each language`() {
        val short = app.treelune.core.validation.FieldLimits.SHORT_LENGTH
        val medium = app.treelune.core.validation.FieldLimits.MEDIUM_LENGTH
        for (language in languages) {
            val content = read(language)
            fun check(what: String, text: String, limit: Int) = assertTrue("$language $what: ${text.length} > $limit", text.length <= limit)
            content.zones.forEach { check(it.getString("id"), it.getString("name"), short); check(it.getString("id"), it.getString("description"), medium) }
            content.tools.forEach { tool ->
                val config = tool.getJSONObject("config")
                check(tool.getString("id"), config.getString("name"), short)
                check(tool.getString("id"), config.getString("description"), medium)
                config.optJSONArray("extra_fields")?.let { f -> (0 until f.length()).forEach { check(tool.getString("id"), f.getJSONObject(it).getString("display_name"), short) } }
            }
            content.routines.forEach { check(it.getString("id"), it.getString("name"), short) }
        }
    }

    @Test
    fun `an id is given by the app alone, with the demo's prefix`() {
        assertTrue(GivenId.isAccepted("demo-course", Source.SYSTEM))
        assertFalse(GivenId.isAccepted("demo-course", Source.AI))
        assertFalse(GivenId.isAccepted("demo-course", Source.USER))
        assertFalse(GivenId.isAccepted("course", Source.SYSTEM))
    }

    private fun tile(item: JSONObject, mode: String): Grid.Tile {
        val size = app.treelune.core.look.TileSize.ofStored(mode).cells
        return Grid.Tile(item.getString("id"), item.getInt("grid_x"), item.getInt("grid_y"), size.width, size.height)
    }

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    @Test
    fun `every photo the entries name is shipped, every one shipped is named, each with its source`() {
        val named = mutableSetOf<String>()
        fun walk(value: Any?) {
            when (value) {
                is JSONObject -> if (value.has(DemoContent.IMAGE)) named += value.getString(DemoContent.IMAGE) else value.keys().forEach { walk(value.get(it)) }
                is JSONArray -> (0 until value.length()).forEach { walk(value.get(it)) }
            }
        }
        walk(asset("entries.json"))
        val shipped = File("src/main/assets/demo/images").list()!!.toSet()
        val sourced = JSONObject(File("src/main/java/app/treelune/core/demo/image-sources.json").readText(Charsets.UTF_8)).getJSONObject("images")
        assertTrue(named.isNotEmpty())
        assertEquals(shipped, named)
        assertEquals(shipped, sourced.keys().asSequence().toSet())
        sourced.keys().forEach { assertEquals("CC0", sourced.getJSONObject(it).getString("licence")) }
    }
}

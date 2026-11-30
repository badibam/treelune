package app.treelune.tools.path

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.settings.ElementKeys
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.readouts.ReadoutSettings
import app.treelune.core.tools.ToolConfigSettings
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A Path's config as its screen writes it (docs/design/path-flow.md, « Les clés »): no key is
 * ever typed; what is designated keeps the key it was designated by; a new Path can be saved as
 * it comes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PathConfigTest {

    private val context = RuntimeEnvironment.getApplication()

    /** Every field the form draws, and every list of values. */
    private fun fields(nodes: List<SettingNode>): List<Pair<String, SettingNode.KeyOf?>> = nodes.flatMap { node ->
        when (node) {
            is SettingNode.Field -> if (node.systemWritten || node.icon || node.definition.type != FieldType.TEXT) emptyList() else listOf(node.definition.name to node.keyOf)
            is SettingNode.Group -> fields(node.nodes)
            is SettingNode.Section -> fields(node.nodes + node.element?.nodes.orEmpty())
            is SettingNode.Variant -> node.cases.values.flatMap { fields(it) }
            is SettingNode.ListOf -> when (val item = node.item) {
                is SettingNode.Item.Value -> listOf(node.name to item.keyOf)
                is SettingNode.Item.Of -> if (node.fieldDefinitions) emptyList() else fields(item.onScreen)
            }
            else -> emptyList()
        }
    }

    @Test
    fun `no text of the config is a key to type`() {
        val written = setOf("name", "label", ReadoutSettings.CORE, ReadoutSettings.GAUGE, "days", "times", "dates")
        val typed = fields(PathToolType.getConfigSettings(context).filterNot { it is SettingNode.Section && it.page == "runs" })
            .filter { (name, keyOf) -> name !in written && keyOf == null }
        assertEquals(emptyList<Any>(), typed)
    }

    @Test
    fun `a state designated before the save keeps its key when it is renamed, one that is not takes its new name`() {
        val config = JSONObject("""{"root_kind": "run", "kinds": [{"key": "run", "name": "Run", "contains": []},
            {"name": "Level", "states": [{"name": "Fait", "manual": true}, {"name": "Autre", "manual": true}]}]}""")
        // Offered by its name, with the key it is to have
        val states = SettingNode.KeyOf(listOf("kinds", "states"))
        assertEquals(listOf("fait" to "Fait", "autre" to "Autre"), states.offered(config))
        assertEquals(listOf("level" to "Level"), SettingNode.KeyOf(listOf("kinds"), without = "root_kind").offered(config))

        config.getJSONArray("kinds").getJSONObject(0).put("effects", JSONArray().put(JSONObject().put("set", JSONObject().put("state", "fait"))))
        val settled = PathToolType.settledDraft(config)
        val level = settled.getJSONArray("kinds").getJSONObject(1)
        assertEquals("fait", level.getJSONArray("states").getJSONObject(0).getString("key"))
        assertTrue(!level.getJSONArray("states").getJSONObject(1).has("key"))

        level.getJSONArray("states").getJSONObject(0).put("name", "Fini")
        level.getJSONArray("states").getJSONObject(1).put("name", "Encore")
        val saved = PathToolType.completeConfig(PathToolType.settledDraft(settled), null).getJSONArray("kinds").getJSONObject(1)
        assertEquals(listOf("fait", "encore"), ElementKeys.objects(saved.getJSONArray("states")).map { it.getString("key") })
        assertEquals("level", saved.getString("key"))
    }

    @Test
    fun `a new Path is saved as it comes, its whole aside from its kinds`() = runBlocking {
        val config = PathToolType.newConfig(ToolConfigSettings.defaults(PathToolType, context), context).put("name", "New")
        val coordinator = Coordinator(context)
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Z")).data!!["zone_id"] as String
        val made = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to app.treelune.core.utils.JsonUtils.toMap(config)))
        assertTrue(made.error, made.isSuccess)
        val grammar = PathGrammar.fromJson(config)
        assertEquals("run", grammar.rootKind)
        assertEquals(listOf("brick"), grammar.kind("run")!!.contains)
        assertEquals(listOf("done", "todo"), grammar.kind("brick")!!.states.map { it.key })
        assertEquals("todo", grammar.kind("brick")!!.defaultState)
        // The default is offered among the states of its own kind
        assertEquals(listOf("done", "todo"), SettingNode.KeyOf(listOf("states"), beside = true).offered(config.getJSONArray("kinds").getJSONObject(1)).map { it.first })
        val whole = PathToolType.getConfigSettings(context).filterIsInstance<SettingNode.Section>().single { it.element != null }
        assertEquals(0, whole.element!!.indexIn(config))
    }
}

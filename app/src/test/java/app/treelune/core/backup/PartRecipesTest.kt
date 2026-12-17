package app.treelune.core.backup

import android.net.Uri
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.github.RecipeFiles
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * What a part promises of the session recipes (docs/design/github-worker.md, « Partager une
 * recette »): they are listed beside the zones, an API's recipe is not, one ticked goes alone; on
 * arrival, what it asks for is said before anything is taken, and a repository that cannot be
 * written leaves nothing of the part in the app, the AI provider made for the recipe included.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PartRecipesTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun recipe(name: String, spec: JSONObject) = JSONObject().put("recipe", name).put("files", JSONArray().put(
        JSONObject().put("path", "recipe.json").put("mode", "100644").put("content", Base64.getEncoder().encodeToString(spec.toString().toByteArray()))))

    private val opus = recipe("claude-opus", JSONObject().put("session", true).put("command", "python3 session.py").put("reads_images", true)
        .put("secrets", JSONArray().put("TOKEN")).put("secrets_help", JSONObject().put("TOKEN", "From your account")))
    private val hypnogen = recipe("hypnogen", JSONObject().put("command", "./run recipe"))

    private fun document() = JSONObject()
        .put("metadata", JSONObject().put("export_version", app.treelune.BuildConfig.VERSION_CODE).put("db_schema_version", AppDatabase.VERSION).put("partial", true))
        .put("data", JSONObject().put("zones", JSONArray()).put("identities", JSONArray()).put(RecipeFiles.KEY, JSONArray().put(opus).put(hypnogen)))

    private val ticked = PartSelection(emptySet(), emptyMap(), emptySet(), emptySet(), emptySet(), recipes = setOf("claude-opus"))

    private fun file(): String = File(context.cacheDir, "recipes.zip").also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(document().toString().toByteArray())
            zip.closeEntry()
        }
    }.let { Uri.fromFile(it).toString() }

    @Test
    fun `the tree lists the session recipes, an API's recipe left to its API`() {
        val tree = PartTree.of(document())
        assertEquals(listOf("claude-opus"), tree.recipes.map { it.name })
        assertEquals(tree.recipes, PartTree.read(tree.toJson()).recipes)
    }

    @Test
    fun `a recipe ticked goes alone, none unticked`() {
        fun kept(selection: PartSelection) = BackupPart.cut(document(), selection, emptyList()) { "Zone" }.getJSONObject("data").optJSONArray(RecipeFiles.KEY)
        assertEquals(listOf("claude-opus"), kept(ticked)!!.let { list -> (0 until list.length()).map { list.getJSONObject(it).getString("recipe") } })
        assertEquals(null, kept(ticked.copy(recipes = emptySet())))
        assertFalse(ticked.isEmpty)
        assertTrue(ticked.copy(recipes = emptySet()).isEmpty)
    }

    @Test
    fun `a selection keeps its recipes, one written before them has none`() {
        assertEquals(ticked, PartSelection.read(ticked.toJson()))
        assertTrue(PartSelection.read(ticked.toJson().apply { remove("recipes") }).recipes.isEmpty())
    }

    @Test
    fun `a file says what its recipe asks for, and why it cannot arrive without a repository`() = runBlocking {
        val read = Coordinator(context).processUserAction("backup.tree", mapOf("uri" to file()))
        assertTrue(read.error, read.isSuccess)
        val arrivals = read.data!!["recipe_arrivals"] as Map<*, *>
        val recipe = (arrivals["recipes"] as Map<*, *>)["claude-opus"] as Map<*, *>
        assertEquals(listOf(mapOf("name" to "TOKEN", "help" to "From your account")), recipe["secrets"])
        assertEquals(false, recipe["answering"])
        assertFalse(recipe.containsKey("state"))
        assertTrue((arrivals["unread"] as String).isNotEmpty())
    }

    @Test
    fun `without a repository the export's section is not shown`() = runBlocking {
        val result = Coordinator(context).processUserAction("backup.recipes")
        assertTrue(result.error, result.isSuccess)
        assertEquals(false, result.data!!["set"])
    }

    @Test
    fun `a repository that cannot be written leaves no provider behind`() = runBlocking {
        val result = Coordinator(context).processUserAction("backup.import_part", mapOf(
            "uri" to file(), "selection" to JsonUtils.toMap(ticked.toJson()), "recipe_providers" to listOf("claude-opus")))
        assertFalse(result.isSuccess)
        assertTrue(AppDatabase.getDatabase(context).aiDao().getAllProviderConfigs().isEmpty())
    }

    @Test
    fun `the provider made runs the recipe, and reads images when it does`() = runBlocking {
        val spec = RecipeFiles.sessionsIn(document().getJSONObject("data")).getValue("claude-opus")
        val config = app.treelune.core.ai.providers.GitHubRecipeProvider.configOf("claude-opus", spec)
        val made = Coordinator(context).processUserAction("ai_provider_config.create", mapOf("kind" to "github", "name" to "claude-opus", "config" to JsonUtils.toMap(config)))
        assertTrue(made.error, made.isSuccess)
        val arrivals = Coordinator(context).processUserAction("backup.tree", mapOf("uri" to file())).data!!["recipe_arrivals"] as Map<*, *>
        assertEquals(true, ((arrivals["recipes"] as Map<*, *>)["claude-opus"] as Map<*, *>)["answering"])
        assertEquals(true, config.getBoolean("reads_images"))
    }
}

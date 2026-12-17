package app.treelune.core.github

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A part's recipe never overwrites a different folder of the same name in the repository of whoever
 * imports it; an identical one is left as it is. What « identical » means: the same files, each of
 * the same mode and bytes. A recipe that runs something outside its folder is seen, and a secret
 * says what the recipe's author wrote of it.
 */
class RecipeFilesTest {

    private fun file(text: String, mode: String = "100644") = GitHubRepo.RepoFile(mode, text.toByteArray())

    @Test
    fun theSameFiles_areTheSameRecipe() {
        assertTrue(RecipeFiles.same(mapOf("run" to file("a", "100755"), "recipe.json" to file("{}")),
            mapOf("recipe.json" to file("{}"), "run" to file("a", "100755"))))
    }

    @Test
    fun aFileChanged_added_orNoLongerRunnable_isAnotherRecipe() {
        val held = mapOf("run" to file("a", "100755"), "recipe.json" to file("{}"))
        assertFalse(RecipeFiles.same(held, mapOf("run" to file("b", "100755"), "recipe.json" to file("{}"))))
        assertFalse(RecipeFiles.same(held, held + ("notes.md" to file("x"))))
        assertFalse(RecipeFiles.same(held, mapOf("run" to file("a"), "recipe.json" to file("{}"))))
    }

    private fun spec(command: String, setup: String? = null) = JSONObject().put("command", command).apply { setup?.let { put("setup", it) } }

    @Test
    fun aRecipeRunningAnotherFolder_isSeen_itsOwnFilesAreNot() {
        assertTrue(RecipeFiles.leavesItsFolder(spec("python3 -u ../claude-session/session.py opus")))
        assertTrue(RecipeFiles.leavesItsFolder(spec("./run", setup = "cd .. && make")))
        assertFalse(RecipeFiles.leavesItsFolder(spec("./run recipe", setup = "./run setup")))
        assertFalse(RecipeFiles.leavesItsFolder(spec("python3 -u session.py opus")))
        assertFalse(RecipeFiles.leavesItsFolder(spec("seq 1..9")))
    }

    @Test
    fun aSecret_carriesWhatItsAuthorSaysOfIt_orItsNameAlone() {
        val spec = JSONObject("""{"secrets": ["TOKEN", "KEY"], "secrets_help": {"TOKEN": "From your account", "KEY": " ", "OTHER": "Not asked for"}}""")
        val secrets = RecipeSecret.of(spec)
        assertEquals(listOf(RecipeSecret("TOKEN", "From your account"), RecipeSecret("KEY", null)), secrets)
        assertEquals(secrets, RecipeSecret.read(secrets.map { it.toMap() }))
        assertEquals(emptyList<RecipeSecret>(), RecipeSecret.of(JSONObject()))
    }
}

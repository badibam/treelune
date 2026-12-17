package app.treelune.core.github.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.github.RecipeSecret
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/** The [secrets] a recipe asks for, each with what its author says of it, before the recipe is taken. */
@Composable
fun AskedSecrets(secrets: List<RecipeSecret>) = Secrets(secrets, "recipe_secret_asked", TextType.BODY)

/**
 * The [secrets] the repository lacks, each with what the recipe's author says of it, and the
 * button that opens [page], the repository's secrets on GitHub, where the user sets them.
 */
@Composable
fun MissingSecrets(secrets: List<RecipeSecret>, page: String?) {
    if (secrets.isEmpty()) return
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    Secrets(secrets, "api_secrets_missing", TextType.WARNING)
    page?.let {
        UI.Button(type = ButtonType.DEFAULT, onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { UI.Text(s.shared("recipe_secrets_open"), TextType.LABEL) }
    }
}

@Composable
private fun Secrets(secrets: List<RecipeSecret>, key: String, type: TextType) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    secrets.forEach { secret ->
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            UI.Text(s.shared(key).format(secret.name), type)
            secret.help?.let { UI.Text(it, TextType.CAPTION) }
        }
    }
}

package app.treelune.core.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/** The published formats of what the app imports and never makes: whoever makes a pack, outside the app, follows one. */
enum class PackFormat(val url: String) {
    ICONS("https://github.com/badibam/treelune/blob/main/docs/ICON_PACK.md"),
    BACKGROUNDS("https://github.com/badibam/treelune/blob/main/docs/BACKGROUND_PACK.md")
}

/** The button that opens [format] in the browser, beside the one that imports a pack. */
@Composable
fun PackFormatButton(format: PackFormat) {
    val context = LocalContext.current
    UI.Button(type = ButtonType.DEFAULT, onClick = {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(format.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }) { UI.Text(Strings.`for`(context = context).shared("pack_format"), TextType.LABEL) }
}

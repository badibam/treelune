package app.treelune.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.themes.IconColor
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.tools.ToolTypeContract
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import org.json.JSONObject

/**
 * A page whose content is being read, nothing of it known yet: its header, so that one can already
 * go back, and the waiting mark under it.
 */
@Composable
fun LoadingPage(onBack: () -> Unit) = Column(
    modifier = Modifier.fillMaxWidth().padding(vertical = UI.Space.L),
    verticalArrangement = Arrangement.spacedBy(UI.Space.L)
) {
    UI.PageHeader(title = "", leftButton = ButtonAction.BACK, onLeftClick = onBack)
    UI.LoadingIndicator()
}

/** The tool whose page is shown, as the stack read it before the page itself reads anything (ToolPlace). */
class ToolPage(val type: ToolTypeContract, val config: JSONObject, val onBack: () -> Unit, val onConfigure: () -> Unit)

val LocalToolPage = compositionLocalOf<ToolPage?> { null }

/**
 * A tool's page while it reads what it shows: its header whole, name, icon and buttons, the waiting
 * mark under it, or [problem] when the reading failed. Laid in a column that has its margins when
 * [inside] one, with its own otherwise.
 */
@Composable
fun ToolPageLoading(problem: String? = null, inside: Boolean = false) {
    val page = requireNotNull(LocalToolPage.current) { "A tool's page outside its place" }
    val context = LocalContext.current
    val settings = ToolConfigSettings.read(page.type, page.config, context)
    Column(
        modifier = Modifier.fillMaxWidth().let { if (inside) it else it.padding(vertical = UI.Space.L) },
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(
            title = settings.string("name").orEmpty(),
            subtitle = page.type.pageSubtitle(context, settings.string("description")),
            icon = settings.string("icon_name"),
            iconColor = IconColor.of(settings.string(IconColor.KEY)),
            leftButton = ButtonAction.BACK,
            rightButton = ButtonAction.CONFIGURE,
            onLeftClick = page.onBack,
            onRightClick = page.onConfigure
        )
        if (problem != null) UI.Text(problem, TextType.ERROR) else UI.LoadingIndicator()
    }
}

package app.treelune.tools.sequence.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import app.treelune.core.fields.ValidationException
import app.treelune.core.fields.settings.SectionDrawing
import app.treelune.core.fields.settings.SectionForm
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.strings.Strings
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.tools.sequence.SequenceGroups

/** The box that groups the list by its sort (SequenceGroups), always offered; under it, once ticked, what the sort lacks for it. */
class GroupBySortSetting(private val box: SettingNode.Field) : SectionDrawing {
    @Composable
    override fun Draw(form: SectionForm) {
        val s = Strings.`for`(tool = "sequence", context = form.context)
        val refusal by produceState<String?>(null, form.config.toString()) {
            value = try {
                SequenceGroups.refusal(SequenceGroups.of(form.context, form.config, s), s)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                // The source's fields not read: the settings that choose among them say why
                null
            } catch (e: ValidationException) {
                // A program field being written, without its type yet
                null
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            form.Nodes(listOf(box))
            refusal?.let { UI.Text(it, TextType.CAPTION) }
        }
    }
}

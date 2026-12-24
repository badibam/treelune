package app.treelune.tools.chart.ui

import androidx.compose.runtime.Composable
import app.treelune.core.fields.settings.RowConditionSetting
import app.treelune.core.fields.settings.SectionDrawing
import app.treelune.core.fields.settings.SectionForm
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.fitting.FitMethod
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.tools.chart.ChartFits
import app.treelune.tools.chart.ChartKeys
import app.treelune.tools.chart.ChartLines
import app.treelune.tools.chart.ChartToolType
import org.json.JSONObject

/**
 * A transform that draws a line through the rows: its method, the smooth curve among the others
 * though Vega-Lite makes it a transform of its own, the shape it draws in a sentence, then what
 * that method takes.
 */
object FitSettings : SectionDrawing {
    @Composable
    override fun Draw(form: SectionForm) {
        val s = Strings.`for`(tool = "chart", context = form.context)
        val method = ChartLines.methodOf(form.config)
        // Another transform being written is no line
        if (method == null && (form.config.has(ChartKeys.FILTER) || turns(form.config))) return
        form.Card(s.tool("section_fit")) {
            val names = FitMethod.entries.associateWith { s.tool("fit_method_${it.key}") }
            UI.FormSelection(
                label = s.tool("field_fit_method"),
                options = names.values.toList(),
                selected = method?.let { names[it] } ?: "",
                onSelect = { picked -> form.change(ChartLines.withMethod(form.config, names.entries.first { it.value == picked }.key)) },
                required = method != null
            )
            if (method == null) return@Card
            UI.Text(s.tool("fit_shape_${method.key}"), TextType.CAPTION)
            val along = form.rowFields()?.get(form.config.optString(ChartKeys.ON))
            val dated = along?.let(ChartFits::isDated) == true
            if (dated && method.positiveX) UI.Text(s.tool("error_fit_date").format(names[method]), TextType.ERROR)
            val shown = buildSet {
                add(if (method == FitMethod.LOESS) ChartKeys.LOESS else ChartKeys.REGRESSION)
                add(ChartKeys.ON)
                add(ChartKeys.GROUPBY)
                if (method == FitMethod.POLY) add(ChartKeys.ORDER)
                if (method == FitMethod.LOESS) add(ChartKeys.BANDWIDTH)
                // Prolonged to a date or to a number, as x is written; one left from another x shows, to be emptied
                else if (along != null) {
                    if (dated || form.config.has(ChartKeys.EXTENT_DATE)) add(ChartKeys.EXTENT_DATE)
                    if (!dated || form.config.has(ChartKeys.EXTENT)) add(ChartKeys.EXTENT)
                }
            }
            form.Nodes(ChartToolType.fitNodes(form.context).filter { node ->
                when (node) {
                    is SettingNode.Field -> node.definition.name in shown
                    is SettingNode.ListOf -> node.name in shown
                    is SettingNode.Instant -> node.name in shown
                    else -> false
                }
            })
        }
    }
}

/** Whether [transform] is a fold or a flatten being written. */
private fun turns(transform: JSONObject) = listOf(ChartKeys.FOLD, ChartKeys.FLATTEN).any { (transform.optJSONArray(it)?.length() ?: 0) > 0 }

/** A transform that keeps some of the rows: its condition, not shown on another transform's page. */
object FilterSettings : SectionDrawing {
    @Composable
    override fun Draw(form: SectionForm) {
        if (turns(form.config) || ChartLines.methodOf(form.config) != null) return
        form.Card(Strings.`for`(tool = "chart", context = form.context).tool("field_filter")) { form.Nodes(listOf(ChartToolType.filterNode(form.context))) }
    }
}

/**
 * On a layer's page: a button adding a line over its points, already filled in (ChartLines.withLine),
 * which opens it; on the layer of a line, its method, which opens its settings, the points it goes
 * through when not all of them (a period), and a warning when they are not among the points drawn.
 */
object LayerLine : SectionDrawing {
    @Composable
    override fun Draw(form: SectionForm) {
        val s = Strings.`for`(tool = "chart", context = form.context)
        val line = ChartLines.lineOf(form.config)
        if (line != null) {
            val method = ChartLines.methodOf(form.config.getJSONArray(ChartKeys.TRANSFORM).getJSONObject(line))!!
            form.Card(s.tool("section_fit")) {
                UI.Text(s.tool("fit_method_${method.key}"), TextType.BODY)
                if (ChartLines.apartFromPoints(form.root, form.path)) UI.Text(s.tool("fit_apart"), TextType.WARNING)
                UI.Button(type = ButtonType.DEFAULT, onClick = { form.open(ChartKeys.TRANSFORM, line) }) { UI.Text(s.tool("fit_configure"), TextType.LABEL) }
                val chosen = ChartLines.pointsOf(form.config)
                UI.Text(s.tool("fit_points_hint"), TextType.CAPTION)
                RowConditionSetting(s.tool("fit_points"), chosen, form.rowFields(), form.context) { form.change(ChartLines.withPoints(form.config, it)) }
                if (chosen != null) UI.Button(type = ButtonType.DEFAULT, onClick = { form.change(ChartLines.withPoints(form.config, null)) }) { UI.Text(s.tool("fit_points_all"), TextType.LABEL) }
            }
            return
        }
        val columns = form.rowFields() ?: return
        if (!ChartLines.takesLine(form.config, columns)) return
        form.Card(s.tool("section_fit")) {
            UI.Text(s.tool("fit_add_hint"), TextType.CAPTION)
            UI.Button(type = ButtonType.DEFAULT, onClick = {
                val (root, index) = ChartLines.withLine(form.root, form.path, columns, s.tool("fit_layer_description"))
                form.changeRoot(root)
                form.openBeside(index)
            }) { UI.Text(s.tool("fit_add"), TextType.LABEL) }
        }
    }
}

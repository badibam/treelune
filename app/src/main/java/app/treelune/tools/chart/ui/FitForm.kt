package app.treelune.tools.chart.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import app.treelune.core.fields.FieldDefinition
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
import app.treelune.tools.chart.ChartRowFields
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

/**
 * A transform that keeps some of the rows, on its own page: one written already, the layer's page
 * being where one is added ([LayerFilter]).
 */
object FilterSettings : SectionDrawing {
    @Composable
    override fun Draw(form: SectionForm) {
        if (!form.config.has(ChartKeys.FILTER)) return
        form.Card(Strings.`for`(tool = "chart", context = form.context).tool("field_filter")) { form.Nodes(listOf(ChartToolType.filterNode(form.context))) }
    }
}

/**
 * On every layer's page: the rows it keeps, by a condition on the columns it has once its rows
 * are made, those its line goes through when it draws one. The place among the transforms is the
 * app's to find (ChartLines.withFilter).
 */
object LayerFilter : SectionDrawing {
    @Composable
    override fun Draw(form: SectionForm) {
        val s = Strings.`for`(tool = "chart", context = form.context)
        // The columns before the line, which leaves only those it joins
        val at = form.path + ChartKeys.TRANSFORM + ChartLines.filterPlace(form.config)
        val columns by produceState<Map<String, FieldDefinition>?>(null, ChartRowFields.dependsOn(form.root, at)) {
            value = ChartRowFields.at(form.root, at, form.context) - ChartKeys.REPEAT
        }
        if (columns?.isEmpty() == true) return
        val kept = ChartLines.filterOf(form.config)
        form.Card(s.tool("field_filter")) {
            UI.Text(s.tool("filter_hint"), TextType.CAPTION)
            RowConditionSetting(s.tool("field_test"), kept, columns, form.context) { form.change(ChartLines.withFilter(form.config, it)) }
            if (kept != null) UI.Button(type = ButtonType.DEFAULT, onClick = { form.change(ChartLines.withFilter(form.config, null)) }) { UI.Text(s.tool("filter_none"), TextType.LABEL) }
        }
    }
}

/**
 * On a layer's page: a button adding a line over its points, already filled in (ChartLines.withLine),
 * which opens it; on the layer of a line, its method, which opens its settings, and a warning when
 * the points it goes through are not among those drawn.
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

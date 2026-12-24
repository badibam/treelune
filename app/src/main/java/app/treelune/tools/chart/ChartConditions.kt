package app.treelune.tools.chart

import app.treelune.core.conditions.Condition
import app.treelune.core.conditions.ConditionJudge
import app.treelune.core.conditions.Conditions
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.selection.TimeResolver
import app.treelune.core.terms.Term
import org.json.JSONObject

/** A condition put on a layer's rows, its fields the row's columns: a channel's value, a filter. */
object ChartConditions {

    /**
     * Whether [test] holds on [row], a combination (all, any) judged comparison by comparison,
     * its relative dates against [calendar]. What cannot be judged, a value missing, does not hold.
     */
    fun holds(test: JSONObject, row: Row, columns: Map<String, FieldDefinition>, calendar: TimeResolver, text: (String) -> String): Boolean {
        fun side(side: Condition.Side): Any? = when (side) {
            is Condition.Side.Field -> row.value(side.path)
            is Condition.Side.Of -> (side.term as? Term.Constant)?.value
        }
        return Conditions.holdsNow(test) { comparison ->
            val read = runCatching { Condition.fromJson(comparison, ChartKeys.TEST, text) }.getOrNull() ?: return@holdsNow null
            val left = read.left as? Condition.Side.Field ?: return@holdsNow null
            val field = columns[left.path] ?: return@holdsNow null
            runCatching { ConditionJudge.holds(field, read.op, side(read.left), read.right.map { side(it) }, calendar, text) }.getOrNull()
        } == true
    }
}

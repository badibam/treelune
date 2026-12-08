package app.treelune.core.versioning

import org.json.JSONObject

/**
 * Brings a variable's formulas to their v135 form (docs/DATA.md, « Variables »): the function that
 * places a time of day in a day takes the instant whose day it is, `today_at(t)` becoming
 * `day_at(t, now())`, the same instant, the day read.
 *
 * A variable's values alone hold one: a formula computed in each entry and a readout's gauge
 * refused it. Frozen: the names are those of v135. Shared by the database migration, the backup
 * import and the history's copies.
 */
object DayAtAtV135 {

    private const val BEFORE = "today_at("
    private const val AFTER = "day_at("
    private const val REFERENCE = ", now()"

    /** [formula] with each `today_at(t)` written `day_at(t, now())`, its argument kept as written. */
    fun formula(formula: String): String {
        val out = StringBuilder()
        var at = 0
        while (true) {
            val found = call(formula, at)
            if (found < 0) return out.append(formula, at, formula.length).toString()
            // The closing parenthesis of this call, past those its argument opens
            var depth = 0
            var close = found + BEFORE.length
            while (close < formula.length) {
                when (formula[close]) {
                    '(' -> depth++
                    ')' -> if (depth == 0) break else depth--
                }
                close++
            }
            // A call left open does not read: kept as it is, the formula failing as before
            if (close >= formula.length) return out.append(formula, at, formula.length).toString()
            out.append(formula, at, found).append(AFTER).append(formula, found + BEFORE.length, close).append(REFERENCE)
            at = close
        }
    }

    /** Where the next `today_at(` stands from [from], as a whole name, -1 when none. */
    private fun call(formula: String, from: Int): Int {
        var at = formula.indexOf(BEFORE, from)
        while (at >= 0) {
            val before = formula.getOrNull(at - 1)
            if (before == null || !(before.isLetterOrDigit() || before == '_' || before == '.')) return at
            at = formula.indexOf(BEFORE, at + 1)
        }
        return -1
    }

    /** A variable's definition at v135, null when nothing changed. */
    fun definition(json: String): String? {
        val definition = JSONObject(json)
        val values = definition.optJSONArray("values") ?: return null
        var changed = false
        for (i in 0 until values.length()) {
            val value = values.optJSONObject(i) ?: continue
            val before = value.optString("formula").takeIf { value.has("formula") && !value.isNull("formula") } ?: continue
            val after = formula(before)
            if (after != before) {
                value.put("formula", after)
                changed = true
            }
        }
        return if (changed) definition.toString() else null
    }

    /** A row (column -> value) of the variables table at v135. */
    fun row(row: JSONObject): JSONObject {
        row.optString("definition_json").takeIf { it.isNotEmpty() && !row.isNull("definition_json") }?.let { d -> definition(d)?.let { row.put("definition_json", it) } }
        return row
    }

    /** Rewrites the backup document's variables in place. */
    fun backup(data: JSONObject) {
        val rows = data.optJSONArray("variables") ?: return
        for (i in 0 until rows.length()) rows.optJSONObject(i)?.let { row(it) }
    }
}

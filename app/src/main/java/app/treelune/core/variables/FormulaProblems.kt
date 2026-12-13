package app.treelune.core.variables

import app.treelune.core.strings.StringsContext

/** What stops a formula's types (FormulaType) in words, the same for a variable and a computed field. */
object FormulaProblems {

    /** What [problem] says, [written] giving its part of the formula as the user reads it. */
    fun text(problem: FormulaType.Problem, s: StringsContext, written: (Formula) -> String): String = when (problem) {
        is FormulaType.Problem.InstantMisused -> s.shared("variable_error_instant_misused").format(written(problem.part))
        is FormulaType.Problem.NotAnInstant -> s.shared("variable_error_not_an_instant").format(written(problem.part), s.shared("formula_function_years"), s.shared("formula_function_days"))
        is FormulaType.Problem.DateExpected -> s.shared("variable_error_date_expected").format(written(problem.part), s.shared("formula_function_now"))
        is FormulaType.Problem.TimeMisused -> s.shared("variable_error_time_misused").format(written(problem.part), s.shared("formula_function_day_at"), s.shared("formula_function_now"))
        is FormulaType.Problem.TimeExpected -> s.shared("variable_error_time_expected").format(written(problem.part))
        is FormulaType.Problem.DayExpected -> s.shared("variable_error_day_expected").format(written(problem.part), s.shared("formula_function_now"))
        FormulaType.Problem.InstantResult -> s.shared("variable_error_instant_result")
    }
}

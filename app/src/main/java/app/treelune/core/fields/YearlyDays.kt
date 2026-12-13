package app.treelune.core.fields

/**
 * Days compared whatever their year (FieldPart.MONTH_DAY): whether the anniversary of a date falls
 * between two whole dates, both included. The dates of the span keep their year, which says
 * whether it crosses the new year: from 28 December to 3 January holds a 1 January; it runs
 * forward, one that ends before it starts holds nothing. An anniversary of 29 February falls on
 * the 28th in a year without one.
 *
 * Days are « 2026-12-08 », as a DATE is stored. One span ([of]) serves the judge ([Span.holds])
 * and the filter in SQL ([Span.sql]), so that both compare alike.
 */
object YearlyDays {

    /** The config key that marks the field a day of the year reads as, its values whole dates. */
    const val KEY = "yearly"

    /** Whether [field] compares its dates whatever their year. */
    fun isYearly(field: FieldDefinition): Boolean = field.config?.get(KEY) == true

    /** The days of the year, « 12-08 », from [first] to [last]; [crossing], those from [first] and those up to [last]. */
    sealed interface Span {
        data object None : Span
        data object All : Span
        data class Days(val first: String, val last: String, val crossing: Boolean) : Span

        fun holds(day: String): Boolean = when (this) {
            None -> false
            All -> true
            is Days -> monthDay(day).let { if (crossing) it >= first || it <= last else it in first..last }
        }

        /** [holds] in SQL on [monthDay], an expression worth « 12-08 », read once and whose arguments are [args], bound after the span's. */
        fun sql(monthDay: String, args: List<Any>): SqlCondition = when (this) {
            None -> SqlCondition("0", emptyList())
            All -> SqlCondition("$monthDay IS NOT NULL", args)
            is Days -> SqlCondition("(SELECT CASE WHEN ${if (crossing) "yearly.day >= ? OR yearly.day <= ?" else "yearly.day BETWEEN ? AND ?"} THEN 1 ELSE 0 END FROM (SELECT $monthDay AS day) AS yearly)", listOf(first, last) + args)
        }
    }

    /** The span of the days from [low] to [high], two whole dates. */
    fun of(low: String, high: String): Span {
        val years = high.take(4).toInt() - low.take(4).toInt()
        return when {
            low > high -> Span.None
            years >= 2 -> Span.All
            else -> Span.Days(monthDay(low), lastDay(high), crossing = years == 1)
        }
    }

    /** « 12-08 » of « 2026-12-08 ». */
    private fun monthDay(day: String): String = day.substring(5)

    /** The last day of the year a span ending on [high] holds: 28 February holds the 29th in a year without one. */
    private fun lastDay(high: String): String =
        if (monthDay(high) == "02-28" && !java.time.Year.isLeap(high.take(4).toLong())) "02-29" else monthDay(high)
}

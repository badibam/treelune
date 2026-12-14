package app.treelune.core.selection

/**
 * A selection read at several instants with one read of its entries: when its filters on values
 * do not move with the instant (EntrySelection.filtersMove), only its period does, and the entries
 * of every period are read at once — from the earliest start to the latest end — each instant
 * then keeping those its own period takes. What a reading at several instants (ReadingService)
 * and a variable's entries per term (VariableService) both do. A limit is of each instant's own
 * period: the entries are read without it, in the selection's order, and each instant keeps its
 * first ones.
 *
 * @property union The period that holds every instant's: a side without limit at one instant is
 *   without limit for all
 * @property ranges Each instant with its own period's bounds, in the order given
 */
class SharedRead private constructor(val union: EntryPeriod, val ranges: List<Pair<Long, Pair<Long?, Long?>>>) {

    /** The rows of the union [rows] that the period of the instant at [index] takes, by their timestamp, the first [limit] when given. */
    fun <T : Map<String, Any?>> at(index: Int, rows: List<T>, limit: Int? = null): List<T> {
        val (start, end) = ranges[index].second
        val own = rows.filter { row ->
            // An entry without a date is in no period but the one without bounds, as in the base
            val timestamp = (row["timestamp"] as? Number)?.toLong()
            (start == null || (timestamp != null && timestamp >= start)) && (end == null || (timestamp != null && timestamp <= end))
        }
        return limit?.let { own.take(it) } ?: own
    }

    companion object {
        /** The instants from which one read of a whole tool costs less than a read of a few entries at each. */
        private const val WHOLE_TOOL_PAYS_FROM = 10

        /**
         * Whether [selection] is better read once for [count] instants. Always without a limit, the
         * entries being all needed. With one, the entries past it are read for nothing: few when the
         * period has a start, the whole tool when it has none, which takes enough instants to pay
         * (measured on a computer: a read costs about 10 ms, an entry 0.015 ms).
         */
        fun pays(selection: EntrySelection, count: Int): Boolean =
            selection.limit == null || selection.period.start != null || count >= WHOLE_TOOL_PAYS_FROM

        /** [period] at each of [instants], and the period that holds them all. */
        fun of(period: EntryPeriod, instants: List<Long>): SharedRead {
            val ranges = instants.map { at -> at to period.instants(TimeResolver.at(at)) }
            val union = EntryPeriod(
                start = ranges.map { it.second.first }.takeIf { starts -> starts.none { it == null } }?.minOfOrNull { it!! }?.let { TimePoint.Fixed(it) },
                end = ranges.map { it.second.second }.takeIf { ends -> ends.none { it == null } }?.maxOfOrNull { it!! }?.let { TimePoint.Fixed(it) }
            )
            return SharedRead(union, ranges)
        }
    }
}

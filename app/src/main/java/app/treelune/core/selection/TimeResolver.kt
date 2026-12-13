package app.treelune.core.selection

import app.treelune.core.fields.FieldType
import app.treelune.core.utils.AppConfigManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * What a relative date resolves against: the reference its context gives (a routine's
 * scheduled time, the instant a variable is read at, the clock where
 * there is none), and the user's calendar (timezone, the hour a day starts, the first day of a
 * week).
 */
data class TimeResolver(
    val reference: Long,
    val zone: ZoneId,
    val dayStartHour: Int,
    val weekStartDay: String
) {

    /** The instant [point] designates, in milliseconds; an end is the last millisecond of its period. */
    fun instant(point: TimePoint): Long = when (point) {
        is TimePoint.Fixed -> (point.value as? Number)?.toLong()
            ?: throw IllegalArgumentException("a fixed instant is milliseconds, not ${point.value}")
        TimePoint.Now -> reference
        is TimePoint.Relative -> {
            val start = resolveRelativePeriod(RelativePeriod(point.offset, point.unit), point.from ?: reference, dayStartHour, weekStartDay, zone)
            if (point.edge == Edge.START) start.timestamp else getPeriodEndTimestamp(start, dayStartHour, weekStartDay, zone)
        }
        is TimePoint.Shift -> shifted(point)
        is TimePoint.DayTime -> dayTime(point)
    }

    /**
     * [point]'s time within its day of the app: on that day's date, or on the next date when the
     * time comes before the hour days start (with days starting at 4:00, 2:00 of Tuesday is
     * Wednesday 2:00 on the calendar), the clock's time kept across a change of hour.
     */
    private fun dayTime(point: TimePoint.DayTime): Long {
        val day = dateOf(point.from ?: reference).plusDays(point.offset.toLong())
        val date = if (point.time.hour < dayStartHour) day.plusDays(1) else day
        return date.atTime(point.time).atZone(zone).toInstant().toEpochMilli()
    }

    /**
     * [point] on the calendar of the zone: the reference moved by its units, its time of day kept
     * across a change of hour (the day before at 14:30 is 14:30, not 24 hours before), or the day
     * moved and set at its hour. An instant at a time of the clock is the calendar's, as every
     * instant the user writes: the day before at 18:00 of a flight at 01:30 on Thursday is
     * Wednesday at 18:00, though the day of the app the flight is in is Wednesday. Only a day
     * read from it ([day]) is the app's.
     */
    private fun shifted(point: TimePoint.Shift): Long {
        val from = Instant.ofEpochMilli(point.from ?: reference).atZone(zone)
        val at = point.at
        if (at != null) return from.toLocalDate().plusDays(point.offset.toLong()).atTime(at).atZone(zone).toInstant().toEpochMilli()
        val unit = when (point.unit) {
            ShiftUnit.MINUTE -> ChronoUnit.MINUTES
            ShiftUnit.HOUR -> ChronoUnit.HOURS
            ShiftUnit.DAY -> ChronoUnit.DAYS
            ShiftUnit.WEEK -> ChronoUnit.WEEKS
            ShiftUnit.MONTH -> ChronoUnit.MONTHS
            ShiftUnit.YEAR -> ChronoUnit.YEARS
        }
        return from.plus(point.offset.toLong(), unit).toInstant().toEpochMilli()
    }

    /**
     * The day [point] designates, "2026-09-15", as the user set days: now, or a shift, is the day
     * of the app the instant is in (at 0:30 on Wednesday, with days starting at 4:00, today is
     * Tuesday). A period's start is the day it starts in; its end, the eve of the day the next
     * period starts in: with days starting at 4:00, a day runs to 3:59 the day after, and is still
     * one day.
     */
    fun day(point: TimePoint): String = when (point) {
        is TimePoint.Fixed -> point.value as? String
            ?: throw IllegalArgumentException("a fixed day is \"yyyy-MM-dd\", not ${point.value}")
        TimePoint.Now -> dateOf(reference).toString()
        is TimePoint.Relative -> {
            val anchor = point.from ?: reference
            val start = resolveRelativePeriod(RelativePeriod(point.offset, point.unit), anchor, dayStartHour, weekStartDay, zone)
            val first = dayOf(start.timestamp)
            if (point.edge == Edge.START) first.toString()
            else {
                val next = resolveRelativePeriod(RelativePeriod(point.offset + 1, point.unit), anchor, dayStartHour, weekStartDay, zone)
                maxOf(first, dayOf(next.timestamp).minusDays(1)).toString()
            }
        }
        is TimePoint.Shift -> dateOf(shifted(point)).toString()
        is TimePoint.DayTime -> dateOf(point.from ?: reference).plusDays(point.offset.toLong()).toString()
    }

    /** The day [millis] belongs to, as the user set days: with days starting at 4:00, 2:00 belongs to the day before. */
    fun dateOf(millis: Long): LocalDate = dayOf(normalizeTimestampWithConfig(millis, PeriodType.DAY, dayStartHour, weekStartDay, zone))

    /**
     * [time], a time of day « H:mm », in the order of the user's day: minutes from midnight, a time
     * before the hour days start counted after the day's last (with days starting at 4:00, 2:00
     * is 26 × 60, after 23:00), so that from [dayStartHour] the minutes only grow. What compares a
     * time of day anywhere (a filter, a condition, a sort, the earliest and the latest, a chart's
     * axis) compares this, never the clock's, which would cut the day at midnight. Its value
     * modulo 24 × 60 is the clock's. Null for a text that is no time of day.
     */
    fun minuteOfDay(time: String): Int? = TIME_OF_DAY.find(time)?.destructured?.let { (h, m) -> inDayOrder(h.toInt() * 60 + m.toInt()) }

    /** [minuteOfDay] in SQL, on [clockMinutes], an SQL expression worth the clock's minutes from midnight. */
    fun minuteOfDaySql(clockMinutes: String): String = "((($clockMinutes) - $dayStartMinute + $DAY_MINUTES) % $DAY_MINUTES + $dayStartMinute)"

    private val dayStartMinute get() = dayStartHour * 60

    /** The day of the week of the user's day [millis] belongs to: at 0:30 on a Wednesday, with days starting at 4:00, a Tuesday. */
    fun weekdayOf(millis: Long): java.time.DayOfWeek = dateOf(millis).dayOfWeek

    /** The day of the week of the day [day], « 2026-12-08 ». */
    fun weekdayOfDay(day: String): java.time.DayOfWeek = LocalDate.parse(day).dayOfWeek

    /** The time of day of [millis] on the clock of the zone, « 01:30 », as a time field stores it. */
    fun timeOf(millis: Long): String = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime().let { "%02d:%02d".format(it.hour, it.minute) }

    /**
     * The day of the week, 1 (Monday) to 7, of the user's day the instant [millis] belongs to, in
     * SQL: the instant moved to the zone's clock ([zoneOffsetSql]), back by the hour days start,
     * counted in whole days from 1970-01-01, a Thursday. [millis] is read once.
     */
    fun weekdaySql(millis: String): String =
        "(SELECT (((shifted.at - ((shifted.at % $DAY_MILLIS) + $DAY_MILLIS) % $DAY_MILLIS) / $DAY_MILLIS % 7 + 7) % 7 + 3) % 7 + 1 " +
            "FROM (SELECT instant.at + ${zoneOffsetSql("instant.at")} - ${dayStartHour * HOUR_MILLIS} AS at FROM (SELECT $millis AS at) AS instant) AS shifted)"

    /** The day of the week, 1 (Monday) to 7, of a day « 2026-12-08 » in SQL; [day] is read once. */
    fun weekdayOfDaySql(day: String): String = "((CAST(strftime('%w', $day) AS INTEGER) + 6) % 7 + 1)"

    /** The day and the month, « 12-08 », of the user's day the instant [millis] belongs to, in SQL, as [weekdaySql] finds that day; [millis] is read once. */
    fun monthDaySql(millis: String): String =
        "(SELECT strftime('%m-%d', (shifted.at - ((shifted.at % $DAY_MILLIS) + $DAY_MILLIS) % $DAY_MILLIS) / 1000, 'unixepoch') " +
            "FROM (SELECT instant.at + ${zoneOffsetSql("instant.at")} - ${dayStartHour * HOUR_MILLIS} AS at FROM (SELECT $millis AS at) AS instant) AS shifted)"

    /** The clock's minutes from midnight of the instant [millis] in the zone, in SQL, as [minuteOfDaySql] takes them; [millis] is read once. */
    fun clockMinutesSql(millis: String): String =
        "(SELECT (((instant.at + ${zoneOffsetSql("instant.at")}) % $DAY_MILLIS + $DAY_MILLIS) % $DAY_MILLIS) / 60000 FROM (SELECT $millis AS at) AS instant)"

    /**
     * The zone's offset from UTC at the instant [millis], in milliseconds, in SQL: a search among
     * the zone's changes of offset from 1900 to 2100, which SQLite cannot read itself (its
     * `localtime` is the phone's zone, not the app's). Before 1900 the offset of 1900, after 2100
     * that of 2100. [millis] is a name read several times, never an expression with arguments.
     */
    private fun zoneOffsetSql(millis: String): String {
        val rules = zone.rules
        val from = Instant.parse("1900-01-01T00:00:00Z")
        val to = Instant.parse("2100-01-01T00:00:00Z")
        val changes = generateSequence(rules.nextTransition(from)) { rules.nextTransition(it.instant) }
            .takeWhile { it.instant.isBefore(to) }.toList()
        // The offset of each stretch, the first before the first change
        val offsets = listOf(rules.getOffset(from).totalSeconds * 1000L) + changes.map { it.offsetAfter.totalSeconds * 1000L }
        val starts = changes.map { it.instant.toEpochMilli() }
        // A balanced search, a few comparisons per row however many changes the zone made
        fun search(lo: Int, hi: Int): String = if (lo == hi) "${offsets[lo]}"
            else ((lo + hi + 1) / 2).let { mid -> "(CASE WHEN $millis < ${starts[mid - 1]} THEN ${search(lo, mid - 1)} ELSE ${search(mid, hi)} END)" }
        return search(0, offsets.size - 1)
    }

    private fun inDayOrder(clockMinutes: Int): Int = (clockMinutes - dayStartMinute + DAY_MINUTES) % DAY_MINUTES + dayStartMinute

    /** The day of the app the reference is in: at 0:30, with days starting at 4:00, the day before. */
    fun today(): LocalDate = dateOf(reference)

    /** The instant the day [date] starts at, as the user set days: [dayStartHour] on that date. */
    fun startOf(date: LocalDate): Long = date.atTime(dayStartHour, 0).atZone(zone).toInstant().toEpochMilli()

    /**
     * [start] moved by [duration] as a delay on the calendar reads: its whole days at the same
     * time of the clock, the rest in elapsed time. A week from Monday 8:00 is Monday 8:00 across a
     * change of hour, not 7:00 or 9:00; 36 h is the next day at the same time, then 12 hours.
     */
    fun after(start: Long, duration: Long): Long {
        val days = duration / app.treelune.core.fields.DurationUnit.DAY.millis
        val rest = duration % app.treelune.core.fields.DurationUnit.DAY.millis
        return Instant.ofEpochMilli(start).atZone(zone).plusDays(days).toInstant().toEpochMilli() + rest
    }

    /** [point] in the stored form of a field of [type]: a day for a DATE, milliseconds otherwise. */
    fun resolve(point: TimePoint, type: FieldType): Any = if (type == FieldType.DATE) day(point) else instant(point)

    private fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    companion object {
        private const val DAY_MINUTES = 24 * 60
        private const val HOUR_MILLIS = 3_600_000L
        private const val DAY_MILLIS = 86_400_000L

        /** A time of day as a field stores it, « 9:05 » as well as « 09:05 ». */
        private val TIME_OF_DAY = Regex("^([01]?[0-9]|2[0-3]):([0-5][0-9])$")

        /** Against [reference], with the calendar the user set, read in [zone]: the app's unless given. */
        fun at(reference: Long, zone: ZoneId = AppConfigManager.getDateTimeConfig().getZoneId()) = TimeResolver(
            reference = reference,
            zone = zone,
            dayStartHour = AppConfigManager.getDayStartHour(),
            weekStartDay = AppConfigManager.getWeekStartDay()
        )
    }
}

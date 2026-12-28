package app.treelune.tools.agenda

import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.ScheduleCalculator
import app.treelune.core.utils.SchedulePattern
import app.treelune.core.utils.StoredSchedule
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * An event of a calendar as its entry holds it (docs/TOOLS.md, « Agenda »): its
 * start is the entry's timestamp, for a whole day the start of the user's day on its date; in data, its duration, or for a whole day the number of days;
 * in state, its status, the series that gave it and when, and the reminders already sent.
 *
 * @property seriesAt The time of its series it was given for, which the next one counts from:
 *   an occurrence moved by hand keeps it, and a whole day's, which starts at the start of its day,
 *   keeps the schedule's time of day
 * @property remindedUntil The latest reminder sent, every one up to it being sent
 * @property remindedFor The start those reminders were sent for: a start moved makes them due anew
 * @property day The first date of a whole day, which stands whatever the time zone and the hour the day starts become
 * @property dayFor The start [day] was kept with: a start since written elsewhere says another date
 */
data class AgendaEvent(
    val id: String,
    val name: String,
    val start: Long,
    val duration: Long?,
    val allDay: Boolean,
    val days: Int,
    val status: String,
    val series: String?,
    val seriesAt: Long?,
    val remindedUntil: Long?,
    val remindedFor: Long?,
    val extra: Map<String, Any?>,
    /** What its computed fields give (ComputedFields.shown) */
    val computed: Map<String, Any?> = emptyMap(),
    val day: LocalDate? = null,
    val dayFor: Long? = null
) {
    val isPlanned get() = status == AgendaToolType.Status.PLANNED
    val isRemoved get() = status == AgendaToolType.Status.REMOVED

    /**
     * Its end: the last millisecond of its last day for a whole day, the day as the user set it
     * ([calendar]: past midnight, still that day until it starts again); its start moved by its
     * duration on the calendar otherwise, its whole days at the same time of the clock across a
     * change of hour (TimeResolver.after) — its start itself without one.
     */
    fun end(calendar: TimeResolver): Long =
        if (allDay) calendar.startOf(date(calendar.zone).plusDays(days.toLong())) - 1
        else calendar.after(start, duration ?: 0L)

    /** [end] in the app's calendar, read in [zone]. */
    fun end(zone: ZoneId): Long = end(AgendaToolType.calendar(zone))

    /** The date a whole day is on: the one kept with its start, else its start's. */
    fun date(zone: ZoneId): LocalDate = day?.takeIf { dayFor == start } ?: Instant.ofEpochMilli(start).atZone(zone).toLocalDate()

    /** The event as [calendar] has it: a whole day starting where its date does, its reminders' mark with it. */
    fun placed(calendar: TimeResolver): AgendaEvent {
        if (!allDay) return this
        val date = date(calendar.zone)
        val at = calendar.startOf(date)
        // The same day started elsewhere is no other event: what was sent for it stays sent
        val sentFor = if (remindedFor != null && remindedFor == dayFor && day == date) at else remindedFor
        return copy(start = at, remindedFor = sentFor, day = date, dayFor = at)
    }

    /** Whether it is going on at [now]: begun and not ended. */
    fun isOngoing(now: Long, calendar: TimeResolver) = start <= now && now <= end(calendar)

    /** [isOngoing] in the app's calendar, read in [zone]. */
    fun isOngoing(now: Long, zone: ZoneId) = isOngoing(now, AgendaToolType.calendar(zone))

    companion object {
        /** An event read from an entry as the services give it (ToolDataEntries.toMap). */
        fun of(entry: Map<*, *>): AgendaEvent {
            val data = entry["data"] as? Map<*, *> ?: emptyMap<String, Any?>()
            val state = entry["state"] as? Map<*, *> ?: emptyMap<String, Any?>()
            @Suppress("UNCHECKED_CAST")
            return AgendaEvent(
                id = entry["id"] as String,
                name = entry["name"] as? String ?: "",
                start = (entry["timestamp"] as Number).toLong(),
                duration = (data[AgendaToolType.DURATION] as? Number)?.toLong(),
                allDay = data[AgendaToolType.ALL_DAY] == true,
                days = (data[AgendaToolType.DAYS] as? Number)?.toInt() ?: 1,
                status = state[AgendaToolType.STATUS] as? String ?: AgendaToolType.Status.PLANNED,
                series = state[AgendaToolType.SERIES] as? String,
                seriesAt = (state[AgendaToolType.SERIES_AT] as? Number)?.toLong(),
                remindedUntil = (state[AgendaToolType.REMINDED_UNTIL] as? Number)?.toLong(),
                remindedFor = (state[AgendaToolType.REMINDED_FOR] as? Number)?.toLong(),
                extra = (entry["extra"] as? Map<String, Any?>) ?: emptyMap(),
                computed = app.treelune.core.fields.ComputedFields.shown(entry),
                day = (state[AgendaToolType.DAY] as? String)?.let { LocalDate.parse(it) },
                dayFor = (state[AgendaToolType.DAY_FOR] as? Number)?.toLong()
            )
        }

        /** An event read from its stored row. */
        fun of(entity: ToolDataEntity): AgendaEvent = of(mapOf(
            "id" to entity.id,
            "name" to entity.name,
            "timestamp" to entity.timestamp,
            "data" to JsonUtils.toMap(entity.data),
            "extra" to entity.extra?.let { JsonUtils.toMap(it) },
            "state" to entity.state?.let { JsonUtils.toMap(it) }
        ))
    }
}

/**
 * A series of a calendar's config (« Les séries »): what its occurrences are given — their name,
 * their time by its schedule, their duration or whole days. Its key, given at its creation
 * (AgendaToolType.completeConfig), is what its occurrences name in their state.
 */
data class AgendaSeries(
    val key: String,
    val name: String,
    val schedule: JSONObject?,
    val duration: Long?,
    val allDay: Boolean,
    val days: Int
) {
    /** Whether [other] gives its occurrences other times: another schedule, or whole days or not. */
    fun timesDifferFrom(other: AgendaSeries): Boolean =
        allDay != other.allDay || !sameSchedule(schedule, other.schedule)

    /** The start of the occurrence given for the time [at]: for whole days, the start of the user's day on its date. */
    fun startOf(at: Long, calendar: TimeResolver): Long =
        if (allDay) calendar.startOf(Instant.ofEpochMilli(at).atZone(calendar.zone).toLocalDate()) else at

    companion object {
        /** The series of [config], in their order; one without a key yet is not read (completeConfig gives it one). */
        fun of(config: JSONObject): List<AgendaSeries> {
            val list = config.optJSONArray(AgendaToolType.SERIES_LIST) ?: return emptyList()
            return (0 until list.length()).mapNotNull { i ->
                val item = list.optJSONObject(i) ?: return@mapNotNull null
                val key = item.optString("key").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                AgendaSeries(
                    key = key,
                    name = item.optString("name"),
                    schedule = item.optJSONObject("schedule"),
                    duration = item.opt(AgendaToolType.DURATION).let { (it as? Number)?.toLong() },
                    allDay = item.optBoolean(AgendaToolType.ALL_DAY, false),
                    days = item.optInt(AgendaToolType.DAYS, 1)
                )
            }
        }

        /** Two schedules alike, both absent included. */
        private fun sameSchedule(a: JSONObject?, b: JSONObject?): Boolean =
            if (a == null || b == null) a == b else JsonUtils.toMap(a.toString()) == JsonUtils.toMap(b.toString())
    }
}

/** The rules between a calendar's series, its occurrences, its reminders and the clock. */
object AgendaRules {

    /** How far ahead a series gives its occurrences, the next one always given. */
    const val HORIZON = 90L * 24 * 60 * 60 * 1000

    /** At most this many occurrences given to one series in one pass. */
    const val MAX_PER_PASS = 400

    /**
     * The times of [series] to give an occurrence at [now]: those after the last one given
     * ([lastGiven], and never before now: a series does not fill the past) up to [HORIZON] ahead,
     * and at least the next one while none to come exists ([hasComing]).
     */
    fun timesToGive(pattern: SchedulePattern, lastGiven: Long?, hasComing: Boolean, now: Long, zone: ZoneId): List<Long> {
        var cursor = maxOf(lastGiven ?: now, now)
        val times = mutableListOf<Long>()
        while (times.size < MAX_PER_PASS) {
            val next = ScheduleCalculator.calculateNextExecution(pattern, cursor, zone) ?: break
            if (next <= cursor) break
            if (next > now + HORIZON && (times.isNotEmpty() || hasComing)) break
            times.add(next)
            cursor = next
        }
        return times
    }

    /** The pattern of a stored schedule, null when it has none or does not read (the scheduler says so). */
    fun pattern(schedule: JSONObject?): StoredSchedule = StoredSchedule.of(JSONObject().apply { schedule?.let { put("schedule", it) } })

    /** The instants of [event]'s reminders, [reminders] resolved against its start ([resolve]). */
    fun reminderTimes(event: AgendaEvent, reminders: List<TimePoint>, resolve: (reference: Long, point: TimePoint) -> Long): List<Long> =
        reminders.map { resolve(event.start, it) }.sorted()

    /**
     * The reminders of [event] due at [now] and not sent yet: their time come, the event not
     * ended, still planned. Those sent for another start count for nothing (remindedFor).
     */
    fun dueReminders(event: AgendaEvent, times: List<Long>, now: Long, calendar: TimeResolver): List<Long> {
        if (!event.isPlanned || now > event.end(calendar)) return emptyList()
        val sentUntil = event.remindedUntil.takeIf { event.remindedFor == event.start }
        return times.filter { it <= now && (sentUntil == null || it > sentUntil) }
    }

    /** The next reminder of [event] after [now], null when none is left to send. */
    fun nextReminder(event: AgendaEvent, times: List<Long>, now: Long, calendar: TimeResolver): Long? {
        if (!event.isPlanned) return null
        val end = event.end(calendar)
        return times.firstOrNull { it > now && it <= end }
    }

    /**
     * The occurrences to come of the series whose times change with [config] ([previous] as it
     * was), or which it no longer has: whatever they became, moved, cancelled, removed, they go,
     * and the series gives them again. The past is never touched. By series, as it was, in its
     * order, those without such occurrences left out.
     */
    fun removedByConfig(previous: JSONObject, config: JSONObject, entries: List<ToolDataEntity>, now: Long): List<SeriesRemoval> {
        val after = AgendaSeries.of(config).associateBy { it.key }
        return AgendaSeries.of(previous).mapNotNull { old ->
            val next = after[old.key]
            if (next != null && !next.timesDifferFrom(old)) return@mapNotNull null
            val coming = entries.filter { entry -> AgendaEvent.of(entry).let { it.series == old.key && it.start > now } }
            coming.takeIf { it.isNotEmpty() }?.let { SeriesRemoval(old, gone = next == null, it) }
        }
    }

    /** The occurrences to come of [series] that a config change removes: with it ([gone]), or to be given again at its new times. */
    data class SeriesRemoval(val series: AgendaSeries, val gone: Boolean, val entries: List<ToolDataEntity>)

    /**
     * The occurrences to come of the series whose times stay but whose name, duration or days
     * change with [config]: each value still the series' former one takes the new one, a value
     * changed by hand stays.
     */
    fun updatedByConfig(previous: JSONObject, config: JSONObject, entries: List<ToolDataEntity>, now: Long): List<ToolDataEntity> {
        val before = AgendaSeries.of(previous).associateBy { it.key }
        val after = AgendaSeries.of(config).associateBy { it.key }
        return entries.mapNotNull { entry ->
            val event = AgendaEvent.of(entry)
            val key = event.series ?: return@mapNotNull null
            val old = before[key] ?: return@mapNotNull null
            val new = after[key] ?: return@mapNotNull null
            if (event.start <= now || new.timesDifferFrom(old)) return@mapNotNull null
            val data = JSONObject(entry.data)
            var changed = false
            var name = entry.name
            if (old.name != new.name && entry.name == old.name) { name = new.name; changed = true }
            if (!new.allDay && old.duration != new.duration && event.duration == old.duration) {
                if (new.duration == null) data.remove(AgendaToolType.DURATION) else data.put(AgendaToolType.DURATION, new.duration)
                changed = true
            }
            if (new.allDay && old.days != new.days && event.days == old.days) {
                data.put(AgendaToolType.DAYS, new.days)
                changed = true
            }
            if (changed) entry.copy(name = name, data = data.toString()) else null
        }
    }

    /**
     * [entry] with its date kept and at the start of the user's day on it ([calendar]) when it
     * takes whole days (AgendaEvent.placed) — written at midnight, made whole days from a time, or
     * placed in another time zone; without a date when it no longer takes any; null when it holds.
     */
    fun settleAllDay(entry: ToolDataEntity, calendar: TimeResolver): ToolDataEntity? {
        entry.timestamp ?: return null
        val event = AgendaEvent.of(entry)
        val state = JSONObject(entry.state ?: "{}")
        if (!event.allDay) {
            if (!state.has(AgendaToolType.DAY) && !state.has(AgendaToolType.DAY_FOR)) return null
            state.remove(AgendaToolType.DAY)
            state.remove(AgendaToolType.DAY_FOR)
            return entry.copy(state = state.toString())
        }
        val placed = event.placed(calendar)
        if (placed == event) return null
        state.put(AgendaToolType.DAY, placed.day.toString()).put(AgendaToolType.DAY_FOR, placed.start)
        placed.remindedFor?.let { state.put(AgendaToolType.REMINDED_FOR, it) }
        return entry.copy(timestamp = placed.start, state = state.toString())
    }

    /** [entry] without its reminders' mark when they were sent for another start; null when it holds or there is none. */
    fun settleReminded(entry: ToolDataEntity): ToolDataEntity? {
        val state = JSONObject(entry.state ?: return null)
        if (!state.has(AgendaToolType.REMINDED_FOR)) return null
        if (state.optLong(AgendaToolType.REMINDED_FOR) == entry.timestamp) return null
        state.remove(AgendaToolType.REMINDED_FOR)
        state.remove(AgendaToolType.REMINDED_UNTIL)
        return entry.copy(state = state.toString())
    }

    /** The reminders of [config]: its list for whole days, or for events at a time. */
    fun reminders(config: JSONObject, allDay: Boolean, text: (String) -> String): List<TimePoint> {
        val list: JSONArray = config.optJSONArray(if (allDay) AgendaToolType.ALL_DAY_REMINDERS else AgendaToolType.REMINDERS) ?: return emptyList()
        return (0 until list.length()).map { TimePoint.read(list.get(it), text) }
    }
}

package app.treelune.core.ai.prompts

import app.treelune.core.selection.TimeResolver
import app.treelune.core.utils.DateTimeConverter

/**
 * The line that tells an AI when it is, the same for the app's AI (buildDatetimeMessage) and for
 * an AI outside the app (the connector's answers, AppMcpBackend.dateLine): the current instant in
 * ISO 8601 in the app's timezone, the timezone's name, and the user's calendar, the hour a day
 * starts and the first day of a week, with the day it is in the app's days and its weekday. At
 * 00:30 with days starting at 4:00, the AI reads that it is still the day before: it judges a
 * bedtime after midnight, or writes a time of day, without guessing where a day ends.
 */
object CurrentDateLine {

    /** The line at [now], its words from [text] (a key of the shared strings). */
    fun at(now: Long, text: (String) -> String): String {
        val calendar = TimeResolver.at(now)
        val today = calendar.dateOf(now)
        return text("ai_prompt_current_datetime").format(
            DateTimeConverter.timestampToISO(now, calendar.zone),
            calendar.zone.id,
            "%02d:00".format(calendar.dayStartHour),
            text("day_of_week_${java.time.DayOfWeek.valueOf(calendar.weekStartDay.uppercase()).value}"),
            today.toString(),
            text("day_of_week_${today.dayOfWeek.value}")
        )
    }
}

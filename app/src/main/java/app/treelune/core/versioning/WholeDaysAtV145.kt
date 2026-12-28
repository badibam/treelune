package app.treelune.core.versioning

import org.json.JSONObject
import java.time.Instant

/**
 * Keeps the date of an Agenda's whole-day events in their state (`day`), with the start it is
 * kept with (`day_for`), read from that start in the time zone the app is in: the date then
 * stands when the zone or the hour the day starts changes, and the start follows it.
 *
 * Frozen: the names are the ones of v145. Shared by the database migration and the backup import.
 * The history's copies ask nothing: both are the app's bookkeeping, which it never copies.
 */
object WholeDaysAtV145 {

    /** The state of the entry starting at [timestamp] with [data], its date kept; null when it takes no whole days or keeps one already. */
    fun state(timestamp: Long, data: JSONObject, state: String?, calendar: PointerAtV44.Calendar): String? {
        if (data.opt("all_day") != true) return null
        val next = JSONObject(state ?: "{}")
        if (next.has("day")) return null
        return next.put("day", Instant.ofEpochMilli(timestamp).atZone(calendar.zone).toLocalDate().toString()).put("day_for", timestamp).toString()
    }

    /** Rewrites the backup document's whole-day events in place. */
    fun backup(data: JSONObject) {
        val entries = data.optJSONArray("tool_data") ?: return
        val calendar = PointerAtV44.Calendar.of(PointerAtV44.backupFormat(data))
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            if (entry.optString("tooltype") != "agenda" || entry.isNull("timestamp")) continue
            val state = if (entry.isNull("state")) null else entry.getString("state")
            state(entry.getLong("timestamp"), JSONObject(entry.getString("data")), state, calendar)?.let { entry.put("state", it) }
        }
    }
}

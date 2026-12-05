package app.treelune.core.versioning

import app.treelune.core.database.MigrationDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * Takes the Goal tool type out at v132, the Path standing in for it: every Goal goes, with its
 * entries (its attempts) and the files they or it own, nothing carried over into a Path. What
 * read a Goal (a readout, a variable, a Task, a tile's piece) reads a tool that no longer exists,
 * as after the person deleted it.
 *
 * The history's steps that hold a copy of a Goal or of one of its entries go whole: undone, they
 * would write back a tool of a type the app no longer knows, and a step is undone whole or not at
 * all.
 *
 * Shared by the database migration and the backup import.
 */
object GoalRemovedAtV132 {

    const val TOOLTYPE = "goal"

    /** Counts of what [migrate] took out. */
    data class Removed(val tools: Int, val entries: Int, val steps: Int)

    /**
     * Takes every Goal out of [database], with its entries, their files and the history's steps
     * that hold a copy of any of them. Deleted child first, foreign keys being possibly off.
     */
    fun migrate(database: MigrationDatabase): Removed {
        val goals = ids(database, "SELECT id FROM tool_instances WHERE tooltype = ?")
        // Goals the history alone still knows (deleted since, their step undoable)
        val copied = ids(database, "SELECT row_id FROM history_rows WHERE table_name = 'tool_instances' AND " +
            "(json_extract(before, '$.tooltype') = ? OR json_extract(after, '$.tooltype') = ?)", 2)
        val tools = goals + copied
        val entries = ids(database, "SELECT id FROM tool_data WHERE tooltype = ?")

        val steps = mutableSetOf<String>()
        if (tools.isNotEmpty()) {
            val marks = tools.joinToString(", ") { "?" }
            database.query(
                "SELECT DISTINCT step_id FROM history_rows WHERE tool_instance_id IN ($marks) OR (table_name = 'tool_instances' AND row_id IN ($marks))",
                (tools.toList() + tools.toList()).toTypedArray<Any?>()
            ).use { cursor -> while (cursor.moveToNext()) steps += cursor.getString(0) }
        }
        steps.forEach { step ->
            database.execSQL("DELETE FROM history_rows WHERE step_id = ?", arrayOf<Any?>(step))
            database.execSQL("DELETE FROM history_steps WHERE id = ?", arrayOf<Any?>(step))
        }

        database.execSQL("DELETE FROM files WHERE entry_id IN (SELECT id FROM tool_data WHERE tooltype = ?)", arrayOf<Any?>(TOOLTYPE))
        database.execSQL("DELETE FROM files WHERE tool_instance_id IN (SELECT id FROM tool_instances WHERE tooltype = ?)", arrayOf<Any?>(TOOLTYPE))
        database.execSQL("DELETE FROM tool_data WHERE tooltype = ?", arrayOf<Any?>(TOOLTYPE))
        database.execSQL("DELETE FROM tool_instances WHERE tooltype = ?", arrayOf<Any?>(TOOLTYPE))
        return Removed(goals.size, entries.size, steps.size)
    }

    /** The first column of [sql]'s rows, [TOOLTYPE] bound to each of its [marks] parameters. */
    private fun ids(database: MigrationDatabase, sql: String, marks: Int = 1): Set<String> =
        database.query(sql, Array<Any?>(marks) { TOOLTYPE }).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    /**
     * Takes the Goals out of a backup's or a part's document in place: the tools, their entries,
     * and the rows of the files they own (the zip's bytes of those files are then never read).
     */
    fun backup(data: JSONObject) {
        val tools = data.optJSONArray("tool_instances") ?: return
        val goals = (0 until tools.length()).map { tools.getJSONObject(it) }
            .filter { it.optString("tooltype") == TOOLTYPE }.map { it.getString("id") }.toSet()
        if (goals.isEmpty()) return
        data.put("tool_instances", without(tools) { it.getString("id") in goals })
        val entries = data.optJSONArray("tool_data")?.let { rows ->
            val gone = (0 until rows.length()).map { rows.getJSONObject(it) }
                .filter { it.optString("tool_instance_id") in goals }.map { it.getString("id") }.toSet()
            data.put("tool_data", without(rows) { it.getString("id") in gone })
            gone
        } ?: emptySet()
        data.optJSONArray("files")?.let { rows ->
            data.put("files", without(rows) { it.optString("tool_instance_id") in goals || it.optString("entry_id") in entries })
        }
    }

    /** [rows] without those [gone] says. */
    private fun without(rows: JSONArray, gone: (JSONObject) -> Boolean): JSONArray =
        JSONArray().apply { for (i in 0 until rows.length()) rows.getJSONObject(i).let { if (!gone(it)) put(it) } }
}

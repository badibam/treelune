package app.treelune.core.triggers

import android.content.Context
import androidx.sqlite.db.SimpleSQLiteQuery
import app.treelune.core.database.AppDatabase
import app.treelune.core.fields.EntryFilters
import app.treelune.core.fields.ToolFields
import app.treelune.core.history.CoveredTable
import app.treelune.core.history.Step
import app.treelune.core.strings.Strings
import org.json.JSONArray
import org.json.JSONObject

/**
 * The entries a step of the history wrote (docs/DATA.md, « History of writes »), read from its
 * copies: what a trigger on an entry written listens to. An entry whose journal alone was written (a
 * Study card answered) is one too, though the history does not keep it (Step.journaled); a note the
 * app keeps for itself (a reminder marked sent) is not.
 */
object EntryWrites {

    /**
     * An entry written: [row], its copy as written, or as it was for a deletion; [write], what
     * became of it over the whole step — created then changed is created; [before], its copy as
     * it was before the step, null when the step created it.
     */
    data class EntryWrite(val entryId: String, val toolInstanceId: String, val write: Triggers.Write, val row: JSONObject, val before: JSONObject? = null)

    /** What [step], just done, wrote of the entries: what the history keeps of it, then the entries whose journal alone it wrote. */
    suspend fun ofStep(context: Context, step: Step): List<EntryWrite> {
        val kept = ofStep(context, step.id)
        val known = kept.map { it.entryId }.toSet()
        return kept + step.journaled.filter { it.entryId !in known }.groupBy { it.entryId }.map { (id, touched) ->
            EntryWrite(id, touched.last().after.getString("tool_instance_id"), Triggers.Write.UPDATED, touched.last().after, touched.first().before)
        }
    }

    /**
     * What the step [stepId] wrote of the entries, as the history keeps it, one per entry, in the order they were first
     * touched; [undone] reads it backwards, as its undo writes it.
     */
    suspend fun ofStep(context: Context, stepId: String, undone: Boolean = false): List<EntryWrite> {
        val rows = AppDatabase.getDatabase(context).historyDao().getRows(stepId).filter { it.tableName == CoveredTable.TOOL_DATA.tableName }
        return rows.groupBy { it.rowId }.mapNotNull { (id, touched) ->
            val first = touched.first().before?.let { JSONObject(it) }
            val last = touched.last().after?.let { JSONObject(it) }
            val (before, after) = if (undone) last to first else first to last
            when {
                before == null && after == null -> null
                before == null -> EntryWrite(id, after!!.getString("tool_instance_id"), Triggers.Write.CREATED, after)
                after == null -> EntryWrite(id, before.getString("tool_instance_id"), Triggers.Write.DELETED, before)
                else -> EntryWrite(id, after.getString("tool_instance_id"), Triggers.Write.UPDATED, after, before)
            }
        }
    }

    /**
     * Whether [write]'s entry passes [filters], judged on its copy as SQL judges the tool's
     * entries (EntryFilters): the copy stands for the table, so a deleted entry is judged as it
     * was. A filter compared with a variable or a reading reads it now (FilterTerms). Filters that
     * no longer read (a field removed since, a term without a value) pass nothing.
     */
    suspend fun passes(context: Context, write: EntryWrite, filters: JSONArray): Boolean = passes(context, write.toolInstanceId, write.row, filters)

    /** Whether [row], a copy of an entry of [toolInstanceId], passes [filters], judged as [passes] judges a write. */
    suspend fun passes(context: Context, toolInstanceId: String, row: JSONObject, filters: JSONArray): Boolean {
        if (filters.length() == 0) return true
        val s = Strings.`for`(context = context)
        val fields = ToolFields.filterable(toolInstanceId, context, s)
        val given = try {
            app.treelune.core.fields.FilterTerms.resolved(filters, System.currentTimeMillis(), context) { s.shared(it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            app.treelune.core.utils.LogManager.service("Trigger filters on ${toolInstanceId} not read: ${e.message}", "WARN")
            return false
        }
        val parsed = EntryFilters.parse(given, fields) { s.shared(it) } as? EntryFilters.Parsed.Ready ?: return false
        val count = EntryFilters.count(toolInstanceId, parsed.filters, fields, app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis()))
        val columns = row.keys().asSequence().toList()
        // The copy, under the table's name, which the query reads in its place
        val copy = "WITH tool_data AS (SELECT ${columns.joinToString { "? AS `$it`" }}) "
        val args = columns.map { row.opt(it).takeUnless { value -> value == JSONObject.NULL } } + count.args
        return AppDatabase.getDatabase(context).toolDataDao().countFiltered(SimpleSQLiteQuery(copy + count.clause, args.toTypedArray())) > 0
    }
}

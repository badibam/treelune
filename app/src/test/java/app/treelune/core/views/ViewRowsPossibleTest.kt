package app.treelune.core.views

import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.fields.EntryFilter
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FilterOperator
import app.treelune.core.reading.ReadingScope
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The rows spared to SQL (ViewRows.Computed.possible) are ones it refuses: never one it keeps,
 * whatever the case, the accents, a value missing, null, empty or of another shape.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ViewRowsPossibleTest {

    private val context = RuntimeEnvironment.getApplication()
    private val s = Strings.`for`(context = context)

    private val options = mapOf("options" to listOf("a", "b", "É").map { mapOf("value" to it, "label" to it) })
    private val fields = mapOf(
        "data.text" to FieldDefinition("text", "Text", null, FieldType.TEXT, false, null),
        "data.flag" to FieldDefinition("flag", "Flag", null, FieldType.BOOLEAN, false, null),
        "data.one" to FieldDefinition("one", "One", null, FieldType.CHOICE, false, options),
        "data.many" to FieldDefinition("many", "Many", null, FieldType.CHOICE, false, options + ("multiple" to true))
    )

    private val values = listOf(null, JSONObject.NULL, "", "a", "A", "b", "É", "é", "xAy", "12", 12, true, false, JSONArray(listOf("a")), JSONArray())
    private val rows = fields.keys.flatMap { path -> values.map { path to it } }.mapIndexed { i, (path, value) ->
        ToolDataEntity(id = "r$i", toolInstanceId = "t", tooltype = "study", timestamp = null, name = null,
            data = JSONObject().apply { value?.let { put(path.removePrefix("data."), it) } }.toString(), createdAt = 0, updatedAt = 0)
    }

    private fun filter(path: String, op: String, value: Any?) =
        JSONObject().put("left", JSONObject().put("field", path)).put("op", op).apply { value?.let { put("right", JSONObject().put("constant", it)) } }

    /** The rows [filter] keeps, as a view of them is read. */
    private suspend fun kept(filter: JSONObject, at: Long): List<String> {
        val view = object : View {
            override val fields = this@ViewRowsPossibleTest.fields
            override val period = ViewPeriod.NONE
            override suspend fun rows(start: Long?, end: Long?, at: Long) = this@ViewRowsPossibleTest.rows
        }
        val selection = EntrySelection(Reference(ReferenceKind.TOOL_INSTANCE, "t"), view = "v")
        return ViewRows.read(context, view, "t", selection, null, null, JSONArray().put(filter), at, s).map { it["id"] as String }
    }

    @Test
    fun `what is spared to SQL is what it refuses`() = runBlocking {
        val cases = listOf("a", "A", "É", "é", "x", "12").map { Triple("data.text", "contains", it as Any) } +
            listOf(true, false).map { Triple("data.flag", "=", it as Any) } +
            listOf("data.one", "data.many").flatMap { path -> listOf(listOf("a"), listOf("a", "É"), listOf("b")).map { Triple(path, "in", JSONArray(it) as Any) } }
        for ((path, op, value) in cases) {
            val operator = FilterOperator.of(op)!!
            val stored = if (value is JSONArray) (0 until value.length()).map { value.getString(it) } else value
            val possible = ViewRows.Computed(rows).possible(listOf(EntryFilter(path, operator, stored)), fields).map { it.id }.toSet()
            // Sent one by one to SQL, unfiltered beforehand
            val select = app.treelune.core.fields.EntryFilters.select("t", listOf(EntryFilter(path, operator, stored)), fields, null, 0, app.treelune.core.selection.TimeResolver.at(0))
            val dao = app.treelune.core.database.AppDatabase.getDatabase(context).toolDataDao()
            val columns = listOf("id", "tool_instance_id", "tooltype", "timestamp", "name", "data", "created_at", "updated_at", "extra", "state")
            val sql = rows.filter { row ->
                val table = "SELECT ${columns.joinToString { "? AS `$it`" }}"
                val args = listOf(row.id, row.toolInstanceId, row.tooltype, row.timestamp, row.name, row.data, row.createdAt, row.updatedAt, row.extra, row.state) + select.args
                dao.getFiltered(androidx.sqlite.db.SimpleSQLiteQuery("WITH tool_data AS ($table) " + select.clause, args.toTypedArray())).isNotEmpty()
            }.map { it.id }
            assertEquals("$path $op $value: spared a row SQL keeps", emptyList<String>(), sql.filter { it !in possible })
            assertEquals("$path $op $value", sql.toSet(), ReadingScope.around { kept(filter(path, op, value), 0) }.toSet())
        }
    }
}

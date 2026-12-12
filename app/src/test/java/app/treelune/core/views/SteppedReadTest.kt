package app.treelune.core.views

import android.content.Context
import app.treelune.core.conditions.Conditions
import app.treelune.core.fields.CoreFields
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.SortKey
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.reading.FieldReading
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.variables.VariableSeries
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A view computed step by step (docs/BRICKS.md, « View ») read no further than its result needs:
 * the slices it computes, and the same rows as the whole computed. The steps here are 1 to 100,
 * each worth its own number, those that end in 5 without a value.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SteppedReadTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    /** The steps computed, slice by slice. */
    private val computed = mutableListOf<List<Long>>()

    private val view = object : SteppedView {
        override val fields = mapOf(
            "timestamp" to CoreFields.timestamp { it },
            "data.value" to FieldDefinition("value", "Value", null, FieldType.NUMERIC, false, mapOf("decimals" to 0))
        )
        override val period = ViewPeriod.NEEDS_START
        override fun steps(start: Long?, end: Long?, at: Long) = (1L..100L).toList()
        override suspend fun rowsOf(steps: List<Long>): List<ToolDataEntity> {
            computed += steps
            return steps.filter { it % 10 != 5L }.map { VariableSeries.entry("v", it, mapOf("value" to it.toInt())) }
        }
    }

    private fun read(sort: SortKey, limit: Int?, filters: JSONArray = JSONArray(), enough: ((List<Map<String, Any?>>) -> Boolean)? = null): List<Int> = runBlocking {
        computed.clear()
        val selection = EntrySelection(Reference(ReferenceKind.VARIABLE, "v"), sort = listOf(sort), limit = limit, view = Views.SERIES)
        ViewRows.read(context, view, "v", selection, 1, 100, filters, 100, Strings.`for`(context = context), enough)
            .map { (FieldReading.valueAt(it, "data.value") as Number).toInt() }
    }

    private val newest = SortKey("timestamp", ascending = false)
    private fun under(value: Int) = JSONArray().put(Conditions.onField("data.value", "<", value))

    @Test
    fun `a limit reached stops the slices, from the end the sort keeps`() {
        assertEquals(listOf(100, 99, 98), read(newest, 3))
        assertEquals(listOf((100L downTo 71L).toList()), computed)

        assertEquals(listOf(1, 2, 3), read(SortKey("timestamp", ascending = true), 3))
        assertEquals(listOf((1L..30L).toList()), computed)

        // A step without a value is not one of those kept: a slice of the limit's size falls short
        assertEquals(40, read(newest, 40).size)
        assertEquals(listOf(40, 60), computed.map { it.size })
    }

    @Test
    fun `a filter that keeps little is followed to the start of the period, each step computed once`() {
        // Fewer than the limit: the start of the period is the bound
        assertEquals(listOf(2, 1), read(newest, 3, under(3)))
        assertEquals((100L downTo 1L).toList(), computed.flatten())
        assertEquals(listOf(30, 70), computed.map { it.size })
    }

    @Test
    fun `sorted by a value, or without a limit, the whole period is computed at once`() {
        assertEquals(listOf(100, 99), read(SortKey("data.value", ascending = false), 2))
        assertEquals(listOf(100), computed.map { it.size })
        assertEquals(90, read(newest, null).size)
        assertEquals(listOf(100), computed.map { it.size })
    }

    @Test
    fun `a reader with enough stops the slices`() {
        val rows = read(newest, null) { read -> read.any { (FieldReading.valueAt(it, "data.value") as Number).toInt() <= 90 } }
        assertEquals(listOf(30), computed.map { it.size })
        assertEquals((100 downTo 71).filter { it % 10 != 5 }, rows)
    }

    @Test
    fun `a limit past every step computes each once`() {
        assertEquals(90, read(newest, Int.MAX_VALUE).size)
        assertEquals(listOf(100), computed.map { it.size })
    }
}

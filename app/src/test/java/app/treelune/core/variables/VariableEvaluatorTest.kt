package app.treelune.core.variables

import app.treelune.core.terms.Term
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.reading.Reduction
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A variable computed at an instant: its terms read at that instant, another variable read at the
 * same one, a formula per entry reading through a reference -- and every missing piece a failure
 * that names its term and its entries, never a 0 or a partial total.
 */
class VariableEvaluatorTest {

    private fun field(type: FieldType, config: Map<String, Any>? = mapOf("decimals" to 0)) = FieldDefinition("v", "v", null, type, false, config)

    private val meals = EntrySelection(Reference(ReferenceKind.TOOL_INSTANCE, "meals"))
    private val sport = EntrySelection(Reference(ReferenceKind.TOOL_INSTANCE, "sport"))

    /** Readings by tool, the instant they were asked at recorded. */
    private val readings = mutableMapOf<String, Outcome>()
    private val readAt = mutableListOf<Long>()
    private val variables = mutableMapOf<String, StoredVariable>()
    private val entries = mutableMapOf<String, List<Map<String, Any?>>>()
    private val sheets = mutableMapOf<String, Map<String, Any?>>()

    private val evaluator = VariableEvaluator(object : VariableSources {
        override suspend fun variable(id: String) = variables[id]
        override suspend fun read(term: Term.Reading, at: Long): Outcome {
            readAt.add(at)
            return readings.getValue(term.selection.target.id!!)
        }
        override suspend fun entries(selection: EntrySelection, at: Long) = entries[selection.target.id!!]
        override suspend fun entry(id: String) = sheets[id]
        override fun instant(point: app.treelune.core.selection.TimePoint, at: Long) =
            calendar(at).instant(point)
        override fun calendar(at: Long) = app.treelune.core.selection.TimeResolver(at, paris, dayStartHour = 4, weekStartDay = "MONDAY")
    })

    private fun formula(name: String, text: String, terms: Map<String, Term>, type: FieldType = FieldType.NUMERIC) =
        StoredVariable(name, name, "z", VariableDefinition(terms, listOf(VariableDefinition.Value("value", null, field(type), VariableDefinition.Expression.Computed(text)))))

    private fun constant(name: String, value: Double) =
        StoredVariable(name, name, "z", VariableDefinition(emptyMap(), listOf(VariableDefinition.Value("value", null, field(FieldType.NUMERIC), VariableDefinition.Expression.Constant(value)))))

    private fun value(variable: StoredVariable, at: Long = 1000L, key: String = "value"): Any =
        (runBlocking { evaluator.evaluate(variable, key, at) } as VariableValue.Value).value

    private fun causes(variable: StoredVariable): List<Cause> =
        (runBlocking { evaluator.evaluate(variable, "value", 1000L) } as VariableValue.Failed).causes

    private val paris = java.time.ZoneId.of("Europe/Paris")
    private fun paris(day: Int, hour: Int, minute: Int) = java.time.LocalDateTime.of(2026, 9, day, hour, minute).atZone(paris).toInstant().toEpochMilli()

    /** The instant [day], « 2026-12-13 », starts at, as a day read reaches a formula. */
    private fun day(day: String) = app.treelune.core.selection.TimeResolver(0L, paris, 4, "MONDAY").startOf(java.time.LocalDate.parse(day))

    @Test
    fun `years() and days() count whole years and days from one of the user's days to another`() {
        fun between(function: String, from: String, at: Long): Any {
            readings["meals"] = Outcome.Value(day(from).toDouble())
            return value(formula("$function $from $at", "$function(born, now())", mapOf("born" to Term.Reading(meals, "extra.born", Reduction.FIRST))), at)
        }
        // An age: complete on the birthday, not the day before, nor at 1:30 that night, still the day before for the app
        assertEquals(35.0, between("years", "1990-09-16", paris(15, 23, 0)))
        assertEquals(35.0, between("years", "1990-09-16", paris(16, 1, 30)))
        assertEquals(36.0, between("years", "1990-09-16", paris(16, 12, 0)))
        // Born a 29 February: the 28th in a year without one
        assertEquals(22.0, between("years", "2004-02-29", day("2027-02-27")))
        assertEquals(23.0, between("years", "2004-02-29", day("2027-02-28")))
        assertEquals(23.0, between("years", "2004-02-29", day("2028-02-28")))
        // Whole days, across a change of hour, below 0 once past
        assertEquals(10.0, between("days", "2026-09-06", paris(16, 12, 0)))
        assertEquals(31.0, between("days", "2026-10-01", day("2026-11-01")))
        assertEquals(-4.0, between("days", "2026-09-20", paris(16, 12, 0)))
        assertEquals(-1.0, between("years", "2027-09-16", paris(16, 12, 0)))
        assertEquals(0.0, between("years", "2027-09-15", paris(16, 12, 0)))
    }

    @Test
    fun `a formula per entry counts the days to a day it reads, and names the entry without one`() {
        entries["meals"] = listOf(mapOf("id" to "a", "extra" to mapOf("expiry" to "2026-09-20")), mapOf("id" to "b", "extra" to mapOf("expiry" to "2026-09-18")))
        val left = formula("left", "left", mapOf("left" to Term.Reading(meals, null, Reduction.MIN, perEntry = "days(now(), expiry)")))
        assertEquals(2.0, value(left, at = paris(16, 12, 0)))
        entries["sport"] = listOf(mapOf("id" to "a", "extra" to mapOf("expiry" to "2026-09-20")), mapOf("id" to "b", "extra" to emptyMap<String, Any>()))
        val missing = formula("missing", "left", mapOf("left" to Term.Reading(sport, null, Reduction.MIN, perEntry = "days(now(), expiry)")))
        assertEquals(listOf("b"), causes(missing).single().entries)
    }

    /**
     * « Bedtime − 22:00 of the day read », read after midnight (still Tuesday for the app, days
     * starting at 4:00) and at Tuesday's last millisecond, a series' step: both against Tuesday 22:00.
     */
    @Test
    fun `a relative date in a formula is placed against the instant read, a time of the app's day included`() {
        readings["meals"] = Outcome.Value(paris(15, 23, 30).toDouble())
        val evening = Term.Constant(mapOf("relative" to mapOf("unit" to "DAY", "offset" to 0, "edge" to mapOf("time" to "22:00"))))
        val late = formula("late", "bedtime - evening", mapOf("bedtime" to Term.Reading(meals, "timestamp", Reduction.MAX), "evening" to evening), FieldType.DURATION)
        assertEquals(90 * 60_000L, value(late, at = paris(16, 0, 30)))
        assertEquals(90 * 60_000L, value(late, at = paris(16, 3, 59)))
    }

    /**
     * The bedtime expected kept among the season's expectations, « 22:00 », placed in the day
     * read: after midnight and at the day's last millisecond, Tuesday 22:00 all the same.
     */
    @Test
    fun `a time of day is a written value, shown as stored, and day_at() with now() places it in the day read`() {
        val expected = bedtime()
        assertEquals("22:00", value(expected, key = "bedtime"))
        readings["meals"] = Outcome.Value(paris(15, 23, 30).toDouble())
        val late = formula("late", "bedtime - day_at({var:expected.bedtime}, now())", mapOf("bedtime" to Term.Reading(meals, "timestamp", Reduction.MAX)), FieldType.DURATION)
        assertEquals(90 * 60_000L, value(late, at = paris(16, 0, 30)))
        assertEquals(90 * 60_000L, value(late, at = paris(16, 3, 59)))
    }

    /**
     * The same time placed in the day of an instant read rather than the day read: a bedtime noted
     * Wednesday at 0:30, still Tuesday for the app, read on Thursday, is against Tuesday 22:00; the
     * day before's, Monday 22:00.
     */
    @Test
    fun `day_at() places a time in the app's day of the instant it is given, so many days away`() {
        bedtime()
        readings["meals"] = Outcome.Value(paris(16, 0, 30).toDouble())
        val terms = mapOf("bedtime" to Term.Reading(meals, "timestamp", Reduction.MAX))
        val sameDay = formula("same", "bedtime - day_at({var:expected.bedtime}, bedtime)", terms, FieldType.DURATION)
        assertEquals(150 * 60_000L, value(sameDay, at = paris(17, 12, 0)))
        val dayBefore = formula("before", "bedtime - day_at({var:expected.bedtime}, bedtime, -1)", terms, FieldType.DURATION)
        assertEquals((24 * 60 + 150) * 60_000L, value(dayBefore, at = paris(17, 12, 0)))
    }

    private fun bedtime(): StoredVariable {
        val time = FieldDefinition("v", "v", null, FieldType.TIME, false, null)
        val expected = StoredVariable("expected", "expected", "z", VariableDefinition(emptyMap(),
            listOf(VariableDefinition.Value("bedtime", null, time, VariableDefinition.Expression.Constant(22 * 3_600_000.0)))))
        variables["expected"] = expected
        return expected
    }

    @Test
    fun `a variable of several values reads the terms they share once per instant, each value by its key`() {
        readings["meals"] = Outcome.Value(2000.0)
        readings["sport"] = Outcome.Value(80.0)
        fun computed(key: String, label: String, text: String) = VariableDefinition.Value(key, label, field(FieldType.NUMERIC), VariableDefinition.Expression.Computed(text))
        val intake = StoredVariable("intake", "intake", "z", VariableDefinition(
            mapOf("kcal" to Term.Reading(meals, "data.kcal", Reduction.SUM), "protein" to Term.Reading(sport, "data.protein", Reduction.SUM)),
            listOf(computed("calories", "Calories", "kcal"), computed("protein", "Protein", "protein"), computed("protein_share", "Protein share", "protein × 4 ÷ kcal × 100"))
        ))
        assertEquals(2000.0, value(intake, key = "calories"))
        assertEquals(16.0, value(intake, key = "protein_share"))
        // Each term read once at that instant for all three values
        assertEquals(listOf(1000L, 1000L), readAt)
        // Another variable reads one of them by its key; a key it has not fails, said
        assertEquals(80.0, value(formula("p", "{var:intake.protein}", emptyMap()).also { variables["intake"] = intake }))
        assertEquals(Cause.UNKNOWN_VALUE, (runBlocking { evaluator.evaluate(intake, "fat", 1000L) } as VariableValue.Failed).causes.single().reason)
    }

    @Test
    fun `a variable read by several others is computed once per instant, its entries read once`() {
        readings["meals"] = Outcome.Value(400.0)
        readings["sport"] = Outcome.Value(100.0)
        variables["eaten"] = formula("eaten", "m", mapOf("m" to Term.Reading(meals, "data.kcal", Reduction.SUM)))
        variables["spent"] = formula("spent", "s", mapOf("s" to Term.Reading(sport, "data.kcal", Reduction.SUM)))
        // Two shares of one total, as a chart's columns read them
        val eatenShare = formula("eaten_share", "{var:eaten.value} / ({var:eaten.value} + {var:spent.value}) * 100", emptyMap())
        val spentShare = formula("spent_share", "{var:spent.value} / ({var:eaten.value} + {var:spent.value}) * 100", emptyMap())
        assertEquals(80.0, value(eatenShare))
        assertEquals(20.0, value(spentShare))
        // Each reading once at that instant, however many formulas name its variable
        assertEquals(listOf(1000L, 1000L), readAt)
        // Another instant is computed again
        value(eatenShare, at = 2000L)
        assertEquals(listOf(1000L, 1000L, 2000L, 2000L), readAt)
    }

    @Test
    fun `a constant is its value, a formula its terms read at the instant`() {
        assertEquals(2100.0, value(constant("goal", 2100.0)))
        readings["meals"] = Outcome.Value(1800.0)
        readings["sport"] = Outcome.Value(300.0)
        val bilan = formula("bilan", "mange - depense", mapOf(
            "mange" to Term.Reading(meals, "data.kcal", Reduction.SUM),
            "depense" to Term.Reading(sport, "data.kcal", Reduction.SUM)
        ))
        assertEquals(1500.0, value(bilan, at = 42L))
        assertEquals(listOf(42L, 42L), readAt)
    }

    @Test
    fun `now() is the instant the variable is read at, not the clock`() {
        readings["meals"] = Outcome.Value(600.0)
        val fast = formula("jeune", "now() - dernier", mapOf("dernier" to Term.Reading(meals, "timestamp", Reduction.MAX)), FieldType.DURATION)
        assertEquals(400L, value(fast, at = 1000L))
        assertEquals(1400L, value(fast, at = 2000L))
    }

    @Test
    fun `another variable is read at the same instant, by its id`() {
        readings["meals"] = Outcome.Value(1800.0)
        variables["mange"] = formula("mange", "total", mapOf("total" to Term.Reading(meals, "data.kcal", Reduction.SUM)))
        variables["goal"] = constant("goal", 2100.0)
        assertEquals(300.0, value(formula("reste", "{var:goal.value} - {var:mange.value}", emptyMap())))
    }

    @Test
    fun `a duration stays whole milliseconds`() {
        readings["sport"] = Outcome.Value(5_400_001.0)
        assertEquals(2_700_001L, value(formula("half", "t / 2", mapOf("t" to Term.Reading(sport, "data.duration", Reduction.SUM)), FieldType.DURATION)))
    }

    @Test
    fun `a failing term fails the value, named by its term`() {
        readings["meals"] = Outcome.Failed(listOf(Cause("NO_ENTRY", field = "data.kcal")))
        readings["sport"] = Outcome.Value(300.0)
        val bilan = formula("bilan", "mange - depense", mapOf(
            "mange" to Term.Reading(meals, "data.kcal", Reduction.FIRST),
            "depense" to Term.Reading(sport, "data.kcal", Reduction.SUM)
        ))
        assertEquals(listOf(Cause("NO_ENTRY", term = "mange", field = "data.kcal")), causes(bilan))
    }

    @Test
    fun `a variable deleted or reached again fails, never loops`() {
        assertEquals(Cause.VARIABLE_DELETED, causes(formula("x", "{var:gone.value} + 1", emptyMap())).single().reason)
        variables["a"] = formula("a", "{var:b.value}", emptyMap())
        variables["b"] = formula("b", "{var:a.value}", emptyMap())
        assertEquals(Cause.LOOP, causes(variables.getValue("a")).single().reason)
    }

    @Test
    fun `a formula per entry reads through a reference and sums`() {
        sheets["apple"] = mapOf("id" to "apple", "data" to emptyMap<String, Any?>(), "extra" to mapOf("kcal_100g" to 52))
        sheets["bread"] = mapOf("id" to "bread", "data" to emptyMap<String, Any?>(), "extra" to mapOf("kcal_100g" to 250))
        entries["meals"] = listOf(
            mapOf("id" to "m1", "data" to mapOf("quantity" to 200), "extra" to mapOf("food" to mapOf("kind" to "ENTRY", "id" to "apple"))),
            mapOf("id" to "m2", "data" to mapOf("quantity" to 100), "extra" to mapOf("food" to mapOf("kind" to "ENTRY", "id" to "bread")))
        )
        val kcal = formula("kcal", "mange", mapOf("mange" to Term.Reading(meals, null, Reduction.SUM, perEntry = "quantity × food.kcal_100g / 100")))
        assertEquals(354.0, value(kcal))
    }

    @Test
    fun `an entry without its food or its quantity fails the sum, naming the entries`() {
        entries["meals"] = listOf(
            mapOf("id" to "m1", "data" to mapOf("quantity" to 200), "extra" to mapOf("food" to mapOf("kind" to "ENTRY", "id" to "gone"))),
            mapOf("id" to "m2", "data" to emptyMap<String, Any?>(), "extra" to null),
            mapOf("id" to "m3", "data" to emptyMap<String, Any?>(), "extra" to null)
        )
        val kcal = formula("kcal", "mange", mapOf("mange" to Term.Reading(meals, null, Reduction.SUM, perEntry = "quantity × food.kcal_100g / 100")))
        val found = causes(kcal).associateBy { it.reason }
        assertEquals(listOf("m1", "m2", "m3"), found.getValue(Cause.REFERENCE_BROKEN).entries)
        assertEquals(listOf("m2", "m3"), found.getValue("MISSING_VALUE").entries)
    }

    @Test
    fun `no meal is a sum of zero, not a failure`() {
        entries["meals"] = emptyList()
        assertEquals(0.0, value(formula("kcal", "mange", mapOf("mange" to Term.Reading(meals, null, Reduction.SUM, perEntry = "quantity")))))
    }
}

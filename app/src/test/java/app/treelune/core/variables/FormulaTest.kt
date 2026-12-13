package app.treelune.core.variables

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A formula is read from its text, never run as code: the four operations with their usual
 * precedence, parentheses, names, a variable by its id, and the functions that turn a duration
 * into a number. A term that fails, or a division by zero, fails the whole, never gives 0.
 */
class FormulaTest {

    /** The French names of the functions, as the screen gives them in French. */
    private val french = mapOf("heures" to Formula.Function.HOURS, "minutes" to Formula.Function.MINUTES, "secondes" to Formula.Function.SECONDS,
        "maintenant" to Formula.Function.NOW, "jour_a" to Formula.Function.DAY_AT, "annees" to Formula.Function.YEARS, "jours" to Formula.Function.DAYS)

    private fun read(text: String): Formula = (Formula.parse(text, french) as Formula.Parsed.Read).formula

    private fun unreadable(text: String): Formula.Parsed.Unreadable = Formula.parse(text, french) as Formula.Parsed.Unreadable

    private fun value(text: String, names: Map<String, Double> = emptyMap()): Double =
        (read(text).evaluate { leaf -> Outcome.Value(names.getValue((leaf as Formula.Name).name)) } as Outcome.Value).number

    @Test
    fun `products bind tighter than sums, parentheses first`() {
        assertEquals(7.0, value("1 + 2 * 3"), 0.0)
        assertEquals(9.0, value("(1 + 2) × 3"), 0.0)
        assertEquals(2.0, value("8 ÷ 2 / 2"), 0.0)
        assertEquals(-1.0, value("-(3 - 2)"), 0.0)
        assertEquals(5.0, value("10 - 2 - 3"), 0.0)
    }

    @Test
    fun `names with accents and dots read, and compute from what is given for them`() {
        assertEquals(listOf("quantité", "aliment.kcal_100g"), read("quantité × aliment.kcal_100g / 100").names())
        assertEquals(157.5, value("quantité × aliment.kcal_100g / 100", mapOf("quantité" to 150.0, "aliment.kcal_100g" to 105.0)), 1e-9)
    }

    @Test
    fun `a duration becomes a number of hours, minutes or seconds`() {
        assertEquals(10.0, value("km / heures(temps)", mapOf("km" to 15.0, "temps" to 5_400_000.0)), 1e-9)
        assertEquals(90.0, value("minutes(temps)", mapOf("temps" to 5_400_000.0)), 1e-9)
    }

    @Test
    fun `a variable is stored by its id and written back under its current name`() {
        val stored = read("mange - depense").mapNames { if (it == "depense") Formula.VariableRef("v42", "value") else null }
        val text = stored.text({ Formula.stored(it) })
        assertEquals("mange - {var:v42.value}", text)
        assertEquals(listOf(Formula.VariableRef("v42", "value")), read(text).variableRefs())
        assertEquals("mange - sport", read(text).text({ "sport" }))
        // A key always there: a reference without one does not read
        assertEquals(Formula.Problem.UNEXPECTED, (Formula.parse("{var:v42}") as Formula.Parsed.Unreadable).problem)
    }

    @Test
    fun `written back, the parentheses that matter stay and a function takes its English name, or the screen's`() {
        assertEquals("(mange - depense) ÷ 7", read("(mange-depense)/7").text({ Formula.stored(it) }))
        assertEquals("a - (b - c)", read("a - (b - c)").text({ Formula.stored(it) }))
        assertEquals("km ÷ hours(temps)", read("km / heures(temps)").text({ Formula.stored(it) }))
        assertEquals("km ÷ heures(temps)", read("km / hours(temps)").text({ Formula.stored(it) }, { f -> french.entries.first { it.value == f }.key }))
        assertEquals(Formula.Problem.UNKNOWN_FUNCTION, (Formula.parse("heures(t)") as Formula.Parsed.Unreadable).problem)
    }

    @Test
    fun `what does not read says where and why`() {
        assertEquals(Formula.Problem.EMPTY, unreadable("  ").problem)
        assertEquals(Formula.Problem.MISSING_CLOSING, unreadable("(a + b").problem)
        assertEquals(Formula.Problem.MISSING_OPERAND, unreadable("a + ").problem)
        assertEquals(Formula.Problem.UNKNOWN_FUNCTION, unreadable("racine(a)").problem)
        assertEquals(6, unreadable("a + b c").position)
    }

    @Test
    fun `a failing term fails the whole with the causes of both sides, and so does a division by zero`() {
        val failed = read("a + b").evaluate { leaf -> Outcome.Failed(listOf(Cause("NO_ENTRY", term = (leaf as Formula.Name).name))) }
        assertEquals(listOf("a", "b"), (failed as Outcome.Failed).causes.map { it.term })
        val byZero = read("a / 0").evaluate { Outcome.Value(1.0) } as Outcome.Failed
        assertEquals(Cause.DIVISION_BY_ZERO, byZero.causes.single().reason)
    }

    // Deduction of the value's type

    private fun field(type: FieldType, config: Map<String, Any>? = null) = FieldDefinition("f", "f", null, type, false, config)

    private val kcal = field(FieldType.NUMERIC, mapOf("decimals" to 0, "unit" to "kcal"))
    private val km = field(FieldType.NUMERIC, mapOf("decimals" to 1, "unit" to "km"))
    private val duration = field(FieldType.DURATION)

    private fun deduce(text: String, fields: Map<String, FieldDefinition>) =
        FormulaType.deduce(read(text)) { leaf -> fields[(leaf as Formula.Name).name] }

    @Test
    fun `an operation keeps what its sides share, a written number takes the other side's`() {
        assertEquals(FormulaType.Deduced(FieldType.NUMERIC, kcal.config), deduce("(mange - depense) / 7", mapOf("mange" to kcal, "depense" to kcal)))
        assertEquals(FormulaType.Deduced(FieldType.DURATION, null), deduce("temps * 2", mapOf("temps" to duration)))
    }

    @Test
    fun `anything else is a bare number`() {
        assertEquals(FormulaType.BARE, deduce("km / heures(temps)", mapOf("km" to km, "temps" to duration)))
        assertEquals(FormulaType.BARE, deduce("km + mange", mapOf("km" to km, "mange" to kcal)))
        assertTrue(deduce("3 + 4", emptyMap()) == FormulaType.BARE)
    }

    private val instant = FieldDefinition("repas", "repas", null, FieldType.DATETIME, false, null)
    private val day = FieldDefinition("jour", "jour", null, FieldType.DATE, false, null)
    private val time = FieldDefinition("prevu", "prevu", null, FieldType.TIME, false, null)

    private fun problem(text: String) = FormulaType.problem(read(text)) { leaf ->
        mapOf("repas" to instant, "coucher" to instant, "jour" to day, "temps" to duration, "prevu" to time)[(leaf as Formula.Name).name]
    }

    @Test
    fun `a time of day is read placed in the day of an instant alone, which gives an instant, written back under its English name`() {
        assertEquals("coucher - day_at(prevu, now())", read("coucher - jour_a(prevu, maintenant())").text({ Formula.stored(it) }))
        assertEquals(null, problem("coucher - jour_a(prevu, maintenant())"))
        assertEquals(null, problem("coucher - day_at(prevu, repas, -1)"))
        assertEquals(FormulaType.Deduced(FieldType.DURATION, null), deduce("coucher - day_at(prevu, now())", mapOf("coucher" to instant, "prevu" to time)))
        assertEquals(FormulaType.Problem.InstantResult, problem("day_at(prevu, now())"))
        assertTrue(read("min(1, -day_at(prevu, now()))").calls(Formula.Function.DAY_AT))
    }

    @Test
    fun `a time of day anywhere else is refused, and day_at() takes a time, then an instant, then a whole number of days written`() {
        listOf("prevu", "prevu + 1", "coucher - prevu", "heures(prevu)", "-prevu", "min(prevu, prevu)").forEach { text ->
            assertTrue(text, problem(text) is FormulaType.Problem.TimeMisused)
        }
        listOf("day_at(coucher, now())", "day_at(3, now())", "day_at(temps, now())").forEach { text ->
            assertTrue(text, problem(text) is FormulaType.Problem.TimeExpected)
        }
        listOf("day_at(prevu, 3)", "day_at(prevu, temps)", "day_at(prevu, prevu)", "day_at(prevu, now() - repas)").forEach { text ->
            assertTrue(text, problem(text) is FormulaType.Problem.DayExpected)
        }
        listOf("day_at(prevu)", "day_at(prevu, now(), 1.5)", "day_at(prevu, now(), temps)", "day_at(prevu, now(), 1 + 1)", "day_at(prevu, now(), 1, 2)").forEach { text ->
            assertEquals(text, Formula.Problem.ARGUMENTS, unreadable(text).problem)
        }
        assertEquals(-1, Formula.dayOffset(read("-1")))
    }

    @Test
    fun `a day without a time is read by years() and days() alone, which give a whole number`() {
        assertEquals("years(jour, now())", read("annees(jour, maintenant())").text({ Formula.stored(it) }))
        assertEquals(null, problem("annees(jour, maintenant())"))
        assertEquals(null, problem("days(repas, jour) + 1"))
        assertEquals(FormulaType.Deduced(FieldType.NUMERIC, mapOf("decimals" to 0)), deduce("years(jour, now())", mapOf("jour" to day)))
        listOf("jour", "maintenant() - jour", "heures(jour)", "min(jour, jour)").forEach { text ->
            assertTrue(text, problem(text) is FormulaType.Problem.NotAnInstant)
        }
        listOf("years(3, now())", "days(temps, now())", "days(now(), now() - repas)").forEach { text ->
            assertTrue(text, problem(text) is FormulaType.Problem.DateExpected)
        }
        listOf("years(jour)", "days(jour, jour, 1)").forEach { text -> assertEquals(text, Formula.Problem.ARGUMENTS, unreadable(text).problem) }
        assertEquals(2, read("1 + years(jour, now())").dayArguments().size)
    }

    @Test
    fun `now() reads in either language, takes nothing, and is written back under its English name`() {
        assertEquals(Formula.Binary(Formula.Operator.MINUS, Formula.Now, Formula.Name("repas")), read("maintenant() - repas"))
        assertEquals("now() - repas", read("maintenant() - repas").text({ Formula.stored(it) }))
        assertEquals(Formula.Problem.MISSING_CLOSING, unreadable("now(3)").problem)
    }

    @Test
    fun `an instant minus an instant is a duration, the time between them`() {
        assertEquals(null, problem("now() - repas"))
        assertEquals(FormulaType.Deduced(FieldType.DURATION, null), deduce("now() - repas", mapOf("repas" to instant)))
        assertEquals(null, problem("heures(repas - coucher) / 2"))
        assertEquals(FormulaType.Deduced(FieldType.DURATION, null), deduce("(now() - repas) / 2", mapOf("repas" to instant)))
    }

    @Test
    fun `anything else done with an instant is refused, naming the part`() {
        listOf("now() + repas", "repas - 3", "repas * 2", "heures(repas)", "-repas", "now() - temps").forEach { text ->
            assertTrue(text, problem(text) is FormulaType.Problem.InstantMisused)
        }
        assertEquals(FormulaType.Problem.InstantMisused(read("repas * 2")), problem("(repas * 2) - now()"))
        assertEquals(FormulaType.Problem.InstantResult, problem("now()"))
        assertEquals(FormulaType.Problem.InstantResult, problem("repas"))
        assertEquals(FormulaType.Problem.NotAnInstant(Formula.Name("jour")), problem("now() - jour"))
    }

    @Test
    fun `min and max take two values or more, and a value capped at what was expected leaves no surplus`() {
        // 6 showers out of 4 expected count 100 %, without making up for the 1 of 2 walks
        assertEquals(75.0, value("(min(douches, 4) / 4 + min(marches, 2) / 2) × 50", mapOf("douches" to 6.0, "marches" to 1.0)), 1e-9)
        assertEquals(3.0, value("max(1, 3, 2)"), 0.0)
        assertEquals(-2.0, value("min(-2, 0)"), 0.0)
        assertEquals("min(fait, attendu)", read("min( fait ,attendu )").text({ Formula.stored(it) }))
        assertEquals(Formula.Problem.ARGUMENTS, unreadable("min(fait)").problem)
        assertEquals(Formula.Problem.ARGUMENTS, unreadable("heures(a, b)").problem)
    }

    @Test
    fun `min of a failing value fails, with its causes`() {
        val outcome = read("min(fait, 4)").evaluate { Outcome.Failed(listOf(Cause("NO_ENTRY", term = "fait"))) }
        assertEquals(Outcome.Failed(listOf(Cause("NO_ENTRY", term = "fait"))), outcome)
    }

    @Test
    fun `min and max keep what their values share, and of instants give an instant`() {
        assertEquals(FormulaType.Deduced(FieldType.NUMERIC, kcal.config), deduce("max(mange, 1800)", mapOf("mange" to kcal)))
        assertEquals(FormulaType.BARE, deduce("max(mange, km)", mapOf("mange" to kcal, "km" to km)))
        assertEquals(null, problem("now() - max(repas, coucher)"))
        assertTrue(problem("max(repas, temps)") is FormulaType.Problem.InstantMisused)
        assertEquals(FormulaType.Problem.InstantResult, problem("min(repas, coucher)"))
    }
}

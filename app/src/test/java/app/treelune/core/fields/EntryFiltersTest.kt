package app.treelune.core.fields

import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * The value filters of tool_data.get, run in a real SQLite against a tool_data table of the
 * app's shape: what each condition keeps, what counts as no answer, and what is refused.
 */
class EntryFiltersTest {

    private val text: (String) -> String = { it }
    private lateinit var db: Connection

    /** A calendar whose days start at midnight, where the clock's order is the day's. */
    private val midnight = app.treelune.core.selection.TimeResolver(0L, java.time.ZoneOffset.UTC, 0, "monday")

    private fun field(name: String, type: FieldType, config: Map<String, Any>? = null) =
        FieldDefinition(name, name, null, type, false, config)

    private fun options(vararg values: String) = values.map { mapOf("value" to it) }

    private val fields = mapOf(
        "timestamp" to field("timestamp", FieldType.DATETIME),
        "name" to field("name", FieldType.TEXT),
        "data.weight" to field("weight", FieldType.NUMERIC),
        "data.sleep" to field("sleep", FieldType.DURATION),
        "data.bedtime" to field("bedtime", FieldType.TIME),
        "extra.due" to field("due", FieldType.DATE),
        "extra.note" to field("note", FieldType.TEXT),
        "extra.place" to field("place", FieldType.CHOICE, mapOf("options" to options("home", "work", "away"))),
        "extra.tags" to field("tags", FieldType.CHOICE, mapOf("options" to options("sport", "late", "sick"), "multiple" to true)),
        "extra.span" to field("span", FieldType.RANGE),
        "state.read" to field("read", FieldType.BOOLEAN)
    )

    @Before
    fun setUp() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().execute(
            "CREATE TABLE tool_data (id TEXT, tool_instance_id TEXT, tooltype TEXT, timestamp INTEGER, name TEXT, " +
                "data TEXT, created_at INTEGER, updated_at INTEGER, extra TEXT, state TEXT)"
        )
        entry("a", 1000, "Morning", """{"weight": 72.5, "sleep": 25200000, "bedtime": "22:30"}""",
            """{"due": "2026-09-10", "note": "Felt Great", "place": "home", "tags": ["sport"]}""", """{"read": true}""")
        entry("b", 2000, "Evening", """{"weight": 80, "sleep": 18000000, "bedtime": "9:05"}""",
            """{"due": "2026-09-20", "note": "", "place": "work", "tags": ["late", "sick"]}""", """{"read": false}""")
        entry("c", 3000, null, """{"weight": 76}""", """{"tags": []}""", null)
        entry("other", 2000, "Morning", """{"weight": 72.5}""", null, null, tool = "t2")
    }

    @After
    fun tearDown() = db.close()

    private fun entry(id: String, timestamp: Long, name: String?, data: String, extra: String?, state: String?, tool: String = "t1") {
        db.prepareStatement("INSERT INTO tool_data VALUES (?, ?, 'tracking', ?, ?, ?, 0, 0, ?, ?)").apply {
            setString(1, id); setString(2, tool); setLong(3, timestamp); setString(4, name)
            setString(5, data); setString(6, extra); setString(7, state)
            executeUpdate()
        }
    }

    private fun ready(json: String): List<EntryFilter> =
        (EntryFilters.parse(JSONArray(json), fields, text) as EntryFilters.Parsed.Ready).filters

    private fun refused(json: String): String =
        (EntryFilters.parse(JSONArray(json), fields, text) as EntryFilters.Parsed.Refused).error

    private fun run(query: SqlCondition): List<String> {
        val statement = db.prepareStatement(query.clause)
        query.args.forEachIndexed { i, arg -> statement.setObject(i + 1, arg) }
        val rows = statement.executeQuery()
        return buildList { while (rows.next()) add(rows.getString(1)) }
    }

    /** The ids of the entries of t1 the filters keep, newest first. */
    private fun ids(json: String, limit: Int? = null, offset: Int = 0): List<String> =
        run(EntryFilters.select("t1", ready(json), fields, limit, offset, midnight))

    private fun count(json: String): Int =
        run(EntryFilters.count("t1", ready(json), fields, midnight)).single().toInt()

    @Test
    fun `no filter keeps every entry of the tool and none of another`() {
        assertEquals(listOf("c", "b", "a"), ids("[]"))
    }

    @Test
    fun `a period is two filters on timestamp`() {
        assertEquals(listOf("b"), ids("""[{"left": {"field": "timestamp"}, "op": ">=", "right": {"constant": 1500}}, {"left": {"field": "timestamp"}, "op": "<=", "right": {"constant": 2000}}]"""))
        assertEquals(listOf("b", "a"), ids("""[{"left": {"field": "timestamp"}, "op": "between", "right": [{"constant": 1000}, {"constant": 2000}]}]"""))
    }

    @Test
    fun `numbers and durations compare as numbers`() {
        assertEquals(listOf("c", "b"), ids("""[{"left": {"field": "data.weight"}, "op": ">", "right": {"constant": 75}}]"""))
        assertEquals(listOf("a"), ids("""[{"left": {"field": "data.weight"}, "op": "=", "right": {"constant": 72.5}}]"""))
        assertEquals(listOf("b"), ids("""[{"left": {"field": "data.sleep"}, "op": "<", "right": {"constant": 21600000}}]"""))
    }

    @Test
    fun `filters combine with AND`() {
        assertEquals(listOf("b"), ids("""[{"left": {"field": "data.weight"}, "op": ">", "right": {"constant": 75}}, {"left": {"field": "extra.place"}, "op": "in", "right": {"constant": ["work"]}}]"""))
    }

    @Test
    fun `an hour compares by time of day, whether written 9_05 or 09_05`() {
        assertEquals(listOf("b"), ids("""[{"left": {"field": "data.bedtime"}, "op": "<", "right": {"constant": "10:00"}}]"""))
        assertEquals(listOf("a"), ids("""[{"left": {"field": "data.bedtime"}, "op": ">=", "right": {"constant": "21:00"}}]"""))
    }

    @Test
    fun `an hour compares in the user's day, past midnight after the evening when days start later`() {
        entry("d", 2500, null, """{"bedtime": "1:30"}""", null, null)
        val fourOClock = app.treelune.core.selection.TimeResolver(0L, java.time.ZoneOffset.UTC, 4, "monday")
        fun late(json: String) = run(EntryFilters.select("t1", ready(json), fields, null, 0, fourOClock))
        assertEquals(listOf("d", "a"), late("""[{"left": {"field": "data.bedtime"}, "op": ">", "right": {"constant": "22:00"}}]"""))
        assertEquals(listOf("d", "a"), late("""[{"left": {"field": "data.bedtime"}, "op": "between", "right": [{"constant": "22:00"}, {"constant": "2:00"}]}]"""))
        assertEquals(listOf("b"), late("""[{"left": {"field": "data.bedtime"}, "op": "<", "right": {"constant": "22:00"}}]"""))
        // Days starting at midnight, 1:30 is the day's earliest
        assertEquals(listOf("a"), ids("""[{"left": {"field": "data.bedtime"}, "op": ">", "right": {"constant": "22:00"}}]"""))
    }

    @Test
    fun `a weekday and a time of an instant are read in the user's calendar, change of hour included`() {
        fun at(text: String) = java.time.OffsetDateTime.parse(text).toInstant().toEpochMilli()
        // Monday 7 December 2026 at 23:00, Tuesday at 0:30 (still Monday's day), Sunday 6 at 10:00,
        // and in summer Sunday 5 July 2026 at 1:30 (Saturday's day), an hour ahead of winter
        entry("mon", at("2026-12-07T23:00:00+01:00"), null, "{}", null, null, tool = "days")
        entry("tue_night", at("2026-12-08T00:30:00+01:00"), null, "{}", null, null, tool = "days")
        entry("sun", at("2026-12-06T10:00:00+01:00"), null, "{}", null, null, tool = "days")
        entry("summer", at("2026-07-05T01:30:00+02:00"), null, "{}", null, null, tool = "days")
        val paris = app.treelune.core.selection.TimeResolver(0L, java.time.ZoneId.of("Europe/Paris"), 4, "monday")
        fun kept(json: String) = run(EntryFilters.select("days", ready(json), fields, null, 0, paris)).sorted()
        fun weekday(vararg days: String) = """[{"left": {"field": "timestamp", "part": "WEEKDAY"}, "op": "in", "right": {"constant": [${days.joinToString { "\"$it\"" }}]}}]"""
        assertEquals(listOf("mon", "tue_night"), kept(weekday("MONDAY")))
        assertEquals(listOf("sun"), kept(weekday("SUNDAY")))
        assertEquals(listOf("summer"), kept(weekday("SATURDAY")))
        assertEquals(listOf("mon", "summer", "tue_night"), kept(weekday("MONDAY", "SATURDAY")))
        // The time of day, on the clock of the zone, in the order of the user's day
        assertEquals(listOf("mon", "summer", "tue_night"), kept("""[{"left": {"field": "timestamp", "part": "TIME"}, "op": ">=", "right": {"constant": "22:00"}}]"""))
        assertEquals(listOf("summer", "tue_night"), kept("""[{"left": {"field": "timestamp", "part": "TIME"}, "op": "between", "right": [{"constant": "0:00"}, {"constant": "2:00"}]}]"""))
        assertEquals(listOf("sun"), kept("""[{"left": {"field": "timestamp", "part": "TIME"}, "op": "<", "right": {"constant": "12:00"}}]"""))
    }

    @Test
    fun `a weekday of a day is read from the day itself`() {
        // 10 September 2026 is a Thursday, the 20th a Sunday
        assertEquals(listOf("a"), ids("""[{"left": {"field": "extra.due", "part": "WEEKDAY"}, "op": "in", "right": {"constant": ["THURSDAY"]}}]"""))
        assertEquals(listOf("b"), ids("""[{"left": {"field": "extra.due", "part": "WEEKDAY"}, "op": "in", "right": {"constant": ["SUNDAY"]}}]"""))
    }

    @Test
    fun `a day of the year is met whatever the year, across the new year, a 29 February on the 28th without one`() {
        fun born(id: String, day: String) = entry(id, 0, null, "{}", """{"due": "$day"}""", null, tool = "people")
        born("dec", "1984-12-30"); born("jan", "2001-01-02"); born("leap", "1992-02-29"); born("mar", "1970-03-01")
        entry("none", 0, null, "{}", "{}", null, tool = "people")
        val part = """"left": {"field": "extra.due", "part": "MONTH_DAY"}"""
        fun kept(json: String) = run(EntryFilters.select("people", ready(json), fields, null, 0, midnight)).sorted()
        fun on(day: String) = kept("""[{$part, "op": "=", "right": {"constant": "$day"}}]""")
        fun within(low: String, high: String) = kept("""[{$part, "op": "between", "right": [{"constant": "$low"}, {"constant": "$high"}]}]""")
        assertEquals(listOf("dec"), on("2026-12-30"))
        assertEquals(emptyList<String>(), on("2026-12-31"))
        assertEquals(listOf("leap"), on("2027-02-28"))
        assertEquals(emptyList<String>(), on("2028-02-28"))
        assertEquals(listOf("leap"), on("2028-02-29"))
        assertEquals(listOf("dec", "jan"), within("2026-12-28", "2027-01-03"))
        assertEquals(listOf("leap", "mar"), within("2027-02-20", "2027-03-01"))
        assertEquals(listOf("mar"), within("2027-03-01", "2027-03-05"))
        assertEquals(listOf("dec", "jan", "leap", "mar"), within("2026-12-13", "2027-12-13"))
        assertEquals(emptyList<String>(), within("2027-01-03", "2026-12-28"))
        assertEquals(listOf("none"), kept("""[{$part, "op": "absent"}]"""))
        assertTrue(refused("""[{$part, "op": "<", "right": {"constant": "2026-12-30"}}]""").startsWith("service_error_filter_operator"))

        // An instant, by the user's day it falls in: 1 January at 1:30 is still 31 December's, days starting at 4:00
        entry("eve", java.time.OffsetDateTime.parse("2020-01-01T01:30:00+01:00").toInstant().toEpochMilli(), null, "{}", null, null, tool = "nights")
        entry("old", java.time.OffsetDateTime.parse("1965-07-14T12:00:00+01:00").toInstant().toEpochMilli(), null, "{}", null, null, tool = "nights")
        val paris = app.treelune.core.selection.TimeResolver(0L, java.time.ZoneId.of("Europe/Paris"), 4, "monday")
        fun night(day: String) = run(EntryFilters.select("nights", ready("""[{"left": {"field": "timestamp", "part": "MONTH_DAY"}, "op": "=", "right": {"constant": "$day"}}]"""), fields, null, 0, paris))
        assertEquals(listOf("eve"), night("2026-12-31"))
        assertEquals(emptyList<String>(), night("2026-01-01"))
        assertEquals(listOf("old"), night("2026-07-14"))
    }

    @Test
    fun `a day of the year is judged once as it is filtered, a relative date resolved first`() {
        // Sunday 13 December 2026
        val now = java.time.OffsetDateTime.parse("2026-12-13T10:00:00Z").toInstant().toEpochMilli()
        val calendar = app.treelune.core.selection.TimeResolver(now, java.time.ZoneOffset.UTC, 0, "monday")
        fun relative(offset: Int) = """{"constant": {"relative": {"unit": "DAY", "offset": $offset, "edge": "START"}}}"""
        val (_, field) = FieldPart.read("MONTH_DAY", fields.getValue("extra.due"), "extra.due", text)
        fun judged(day: String, op: FilterOperator, vararg offsets: Int) = app.treelune.core.conditions.ConditionJudge.holds(field, op, day,
            offsets.map { app.treelune.core.utils.JsonUtils.toMap(relative(it))["constant"] }, calendar, text)
        assertEquals(true, judged("1990-12-14", FilterOperator.EQUAL, 1))
        assertEquals(false, judged("1990-12-13", FilterOperator.EQUAL, 1))
        assertEquals(true, judged("1990-01-04", FilterOperator.BETWEEN, 0, 30))
        assertEquals(false, judged("1990-02-04", FilterOperator.BETWEEN, 0, 30))

        // A selection's relative dates become days before the query, as on a whole date
        val selection = app.treelune.core.selection.EntrySelection.fromJson(org.json.JSONObject(
            """{"target": {"kind": "TOOL_INSTANCE", "id": "t1"}, "filters": [{"left": {"field": "extra.due", "part": "MONTH_DAY"}, "op": "=", "right": ${relative(1)}}]}"""), text)
        val stored = selection.storedFilters(fields, calendar, text).getJSONObject(0)
        assertEquals("2026-12-14", stored.getJSONObject("right").getString("constant"))
    }

    @Test
    fun `a part is refused where the field has none, and a day that is no day`() {
        assertTrue(refused("""[{"left": {"field": "extra.due", "part": "TIME"}, "op": "<", "right": {"constant": "12:00"}}]""").startsWith("field_part_error"))
        assertTrue(refused("""[{"left": {"field": "data.weight", "part": "WEEKDAY"}, "op": "in", "right": {"constant": ["MONDAY"]}}]""").startsWith("field_part_error"))
        assertTrue(refused("""[{"left": {"field": "timestamp", "part": "WEEKDAY"}, "op": "in", "right": {"constant": ["Lundi"]}}]""").startsWith("field_part_error_day"))
        assertTrue(refused("""[{"left": {"field": "timestamp", "part": "WEEKDAY"}, "op": "<", "right": {"constant": "MONDAY"}}]""").startsWith("service_error_filter_operator"))
    }

    @Test
    fun `a day compares as a day`() {
        assertEquals(listOf("b"), ids("""[{"left": {"field": "extra.due"}, "op": "between", "right": [{"constant": "2026-09-15"}, {"constant": "2026-09-30"}]}]"""))
    }

    @Test
    fun `a text is matched whole or by a part, whatever the case`() {
        assertEquals(listOf("a"), ids("""[{"left": {"field": "extra.note"}, "op": "contains", "right": {"constant": "great"}}]"""))
        assertEquals(listOf("b"), ids("""[{"left": {"field": "name"}, "op": "=", "right": {"constant": "Evening"}}]"""))
    }

    @Test
    fun `a choice matches one of the options given, a multiple one by any option it holds`() {
        assertEquals(listOf("b", "a"), ids("""[{"left": {"field": "extra.place"}, "op": "in", "right": {"constant": ["home", "work"]}}]"""))
        assertEquals(listOf("b"), ids("""[{"left": {"field": "extra.tags"}, "op": "in", "right": {"constant": ["sick", "nothing"]}}]"""))
    }

    @Test
    fun `a boolean is true or false, and an entry without it is neither`() {
        assertEquals(listOf("a"), ids("""[{"left": {"field": "state.read"}, "op": "=", "right": {"constant": true}}]"""))
        assertEquals(listOf("b"), ids("""[{"left": {"field": "state.read"}, "op": "=", "right": {"constant": false}}]"""))
    }

    @Test
    fun `no answer is a missing value, an empty text or an empty list`() {
        assertEquals(listOf("c", "b"), ids("""[{"left": {"field": "extra.note"}, "op": "absent"}]"""))
        assertEquals(listOf("c"), ids("""[{"left": {"field": "extra.tags"}, "op": "absent"}]"""))
        assertEquals(listOf("c"), ids("""[{"left": {"field": "state.read"}, "op": "absent"}]"""))
        assertEquals(listOf("c"), ids("""[{"left": {"field": "name"}, "op": "absent"}]"""))
        assertEquals(listOf("b", "a"), ids("""[{"left": {"field": "extra.place"}, "op": "present"}]"""))
    }

    @Test
    fun `the count is that of the filtered entries, and a page is taken among them`() {
        val heavy = """[{"left": {"field": "data.weight"}, "op": ">", "right": {"constant": 70}}]"""
        assertEquals(3, count(heavy))
        assertEquals(listOf("b"), ids(heavy, limit = 1, offset = 1))
    }

    @Test
    fun `a field is compared through a bound key, never written into the SQL`() {
        val query = EntryFilters.select("t1", ready("""[{"left": {"field": "extra.note"}, "op": "=", "right": {"constant": "x"}}]"""), fields, null, 0, midnight)
        assertTrue("note" !in query.clause)
    }

    @Test
    fun `a filter on a field the entries do not have is refused, naming the ones they have`() {
        val error = refused("""[{"left": {"field": "data.mood"}, "op": "=", "right": {"constant": 3}}]""")
        assertTrue(error.startsWith("service_error_filter_unknown_field"))
    }

    @Test
    fun `a condition the field's type does not take is refused`() {
        assertTrue(refused("""[{"left": {"field": "data.weight"}, "op": "contains", "right": {"constant": "7"}}]""").startsWith("service_error_filter_operator"))
        assertTrue(refused("""[{"left": {"field": "extra.place"}, "op": "=", "right": {"constant": "home"}}]""").startsWith("service_error_filter_operator"))
        assertTrue(refused("""[{"left": {"field": "extra.span"}, "op": ">", "right": {"constant": 3}}]""").startsWith("service_error_filter_operator"))
    }

    @Test
    fun `a value that does not suit the field or the condition is refused`() {
        listOf(
            """{"left": {"field": "data.weight"}, "op": "<", "right": {"constant": "heavy"}}""",
            """{"left": {"field": "data.bedtime"}, "op": "<", "right": {"constant": "25:00"}}""",
            """{"left": {"field": "extra.due"}, "op": "<", "right": {"constant": "15/09/2026"}}""",
            """{"left": {"field": "timestamp"}, "op": "between", "right": {"constant": [1000]}}""",
            """{"left": {"field": "extra.place"}, "op": "in", "right": {"constant": []}}""",
            """{"left": {"field": "extra.note"}, "op": "absent", "right": {"constant": "x"}}"""
        ).forEach { filter ->
            assertTrue(filter, refused("[$filter]").startsWith("service_error_filter_value"))
        }
    }

    @Test
    fun `a text field's values are the tool's own, most frequent first, without no answer nor empty text`() {
        entry("d", 4000, "Morning", "{}", """{"note": "Tired"}""", null)
        entry("e", 5000, "Night", "{}", """{"note": "Tired"}""", null)

        // Tired twice, Felt Great once; entry b's empty note and entry c's missing one are left out
        assertEquals(listOf("Tired", "Felt Great"), run(EntryFilters.values("t1", "extra.note", 20)))
        // A column reads as itself, and entry other, of another tool, is not counted
        assertEquals(listOf("Morning", "Evening", "Night"), run(EntryFilters.values("t1", "name", 20)))
        assertEquals(listOf("Morning"), run(EntryFilters.values("t1", "name", 1)))
    }

    @Test
    fun `a filter that is not an object is refused`() {
        assertTrue(refused("""["timestamp > 3"]""").startsWith("service_error_filter_unreadable"))
    }

    @Test
    fun `the fields offered are the core's used ones, the tool type's, the user's and the filterable state`() {
        val declared = EntryFields(
            name = CoreFieldUsage.ABSENT,
            data = listOf(FixedField(field("value", FieldType.NUMERIC))),
            state = listOf(
                StateField(field("read", FieldType.BOOLEAN), filterable = true),
                StateField(field("position", FieldType.NUMERIC), filterable = false)
            )
        )
        val offered = EntryFilters.filterableFields(declared, listOf(field("mood", FieldType.TEXT)), text).keys
        assertEquals(setOf("timestamp", "created_at", "updated_at", "data.value", "extra.mood", "state.read"), offered)
    }
}

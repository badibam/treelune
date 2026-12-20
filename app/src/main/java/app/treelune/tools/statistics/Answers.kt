package app.treelune.tools.statistics

import android.content.Context
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fitting.Fit
import app.treelune.core.fitting.FitMethod
import app.treelune.core.fitting.FitPoint
import app.treelune.core.fitting.FitResult
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.DateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The answers to the questions of a Statistics tool, computed from its tables: what the screen
 * shows and the AI reads, and what a frozen question keeps as it is — names and values in words,
 * so that nothing changed later changes it.
 *
 * A clear link is one chance gives no more than one time in twenty (Chance.THRESHOLD). Facing the
 * calendar — the weekday, the month, the date —, the answer shows and judges nothing.
 */
class Answers(private val context: Context, private val tables: Tables, private val now: Long) {

    private val s = Strings.`for`(tool = "statistics", context = context)
    private val said = Said(context, s)
    private val calendar = TimeResolver.at(now)
    private val known = tables.followed.associate { it.key to it.name }

    /** What [question] is called when no one named it: « Mood by Sport ». */
    fun title(question: Question): String {
        fun name(key: String?) = when (key) {
            null -> "?"
            in Question.CALENDAR -> s.tool("calendar_$key")
            Question.SINCE -> s.tool("calendar_since").format(question.since?.let { DateUtils.formatIsoDate(it) } ?: "?")
            else -> known[key] ?: key
        }
        return when (question.type) {
            Question.SUMMARY -> name(question.b)
            Question.AROUND -> s.tool("title_around").format(name(question.b))
            Question.EXPERIMENT -> s.tool("title_experiment").format(question.sides[0], question.sides[1], name(question.b))
            else -> s.tool(if (question.lag > 0) "title_link_lag_${question.lines.unit.key}" else "title_link").format(name(question.b), name(question.a), question.lag)
        }
    }

    /**
     * The answer to [question], a summary, a link or what goes with one of the data; [drawn], with
     * what its drawing is made of.
     *
     * @throws IllegalStateException when it cannot be computed, with what to say
     */
    suspend fun of(question: Question, drawn: Boolean): Map<String, Any?> {
        val fields = tables.fields()
        question.problem(fields, known, s, calendar)?.let { throw IllegalStateException(it) }
        // What the question names must read: the cause said by the read itself
        question.named.filter { it !in fields }.forEach { key -> tables.field(tables.followed.first { it.key == key }) }
        return mapOf(TYPE to question.type, TITLE to title(question)) + when (question.type) {
            Question.SUMMARY -> summary(question, fields.getValue(question.b!!), drawn)
            Question.LINK -> link(question, fields, drawn)
            Question.AROUND -> around(question, fields)
            else -> error("an experiment is answered by its draws")
        }
    }

    // -----------------------------------------------------------------------------------------
    // One data
    // -----------------------------------------------------------------------------------------

    private suspend fun summary(question: Question, field: FieldDefinition, drawn: Boolean): Map<String, Any?> {
        val values = tables.read(question.lines, listOf(question.b!!)).columns.getValue(question.b)
        return describe(values, field, drawn)
    }

    /** [values] of [field] summed up: for numbers where they stand and how they spread, the share of each answer otherwise. */
    suspend fun describe(values: List<Any?>, field: FieldDefinition, drawn: Boolean): Map<String, Any?> = withContext(Dispatchers.Default) {
        if (!Kinds.isRead(field)) throw IllegalStateException(s.tool("error_not_read").format(field.displayName))
        val present = values.filterNotNull()
        val counts = mapOf(LINES to present.size, "without_value" to values.size - present.size)
        if (Kinds.isGroups(field)) {
            val shares = options(field).mapNotNull { option -> present.count { it.toString() == option }.takeIf { it > 0 }?.let { option to it } }
                .map { (option, count) -> mapOf(LABEL to said.option(option, field), LINES to count, SHARE to count.toDouble() / present.size, VALUE to s.tool("share").format(Math.round(100.0 * count / present.size))) }
            // A yes or no says its yes alone, every option of a choice otherwise
            val short = (if (field.type == FieldType.BOOLEAN) present.count { it == true }.let { if (present.isEmpty()) null else s.tool("share").format(Math.round(100.0 * it / present.size)) }
                else shares.joinToString(" · ") { "${it[LABEL]} ${it[VALUE]}" }.ifEmpty { null })
            return@withContext counts + mapOf(SHARES to shares, SHORT to (short ?: s.tool("no_value")))
        }
        val described = Describe.of(present.mapNotNull { Kinds.number(it, field, calendar) }, Said.steps(field)) ?: return@withContext counts + (SHORT to s.tool("no_value"))
        fun text(number: Double) = said.value(number, field)
        counts + mapOf(
            "mean" to text(described.mean), "median" to text(described.median),
            "middle_half" to listOf(text(described.low), text(described.high)), "smallest" to text(described.min), "largest" to text(described.max),
            "variation" to said.distance(described.variation, field),
            SHORT to s.tool("short_mean").format(text(described.mean))
        ) + if (!drawn) emptyMap() else mapOf(BARS to described.bars.map { bar ->
            mapOf(LABEL to text(bar.from), "to" to text(bar.to).takeIf { bar.to > bar.from }, LINES to bar.count)
        })
    }

    private fun options(field: FieldDefinition): List<String> =
        if (field.type == FieldType.BOOLEAN) listOf("true", "false") else ChoiceSettings.fromConfig(field.config).options

    // -----------------------------------------------------------------------------------------
    // What varies, as the computation takes it
    // -----------------------------------------------------------------------------------------

    /** What varies on the lines: its [cause], what its groups are called, and for numbers the field they are of. */
    private class Varying(val cause: Cause, val groups: List<String>, val field: FieldDefinition?)

    private fun grouped(of: List<String?>, order: List<String>, label: (String) -> String): Varying {
        val places = order.withIndex().associate { it.value to it.index }
        return Varying(Cause.Groups(IntArray(of.size) { i -> of[i]?.let { places[it] } ?: Cause.NONE }, order.size), order.map(label), null)
    }

    /** The data or the part of the calendar [key] over [table], cut in two at [threshold] when there is one. */
    private fun varying(key: String, table: Table, fields: Map<String, FieldDefinition>, threshold: Any?, since: String?): Varying = when (key) {
        Question.WEEKDAY -> {
            val first = java.time.DayOfWeek.valueOf(AppConfigManager.getWeekStartDay().uppercase())
            grouped(table.at.map { at -> at?.let { calendar.weekdayOf(it).value.toString() } }, (0L until 7).map { first.plus(it).value.toString() }) { s.shared("day_of_week_$it") }
        }
        Question.MONTH -> grouped(table.at.map { at -> at?.let { calendar.dateOf(it).monthValue.toString() } }, (1..12).map { it.toString() }) { s.shared("month_" + java.time.Month.of(it.toInt()).name.lowercase()) }
        Question.DATE -> Varying(Cause.Numbers(DoubleArray(table.size) { table.at[it]?.toDouble() ?: Double.NaN }), emptyList(),
            FieldDefinition(Question.DATE, s.tool("calendar_date"), null, FieldType.DATETIME, false, null))
        Question.SINCE -> calendar.startOf(java.time.LocalDate.parse(since!!)).let { start ->
            grouped(table.at.map { at -> at?.let { if (it < start) "before" else "after" } }, listOf("before", "after")) { s.tool("since_$it").format(DateUtils.formatIsoDate(since)) }
        }
        else -> {
            val field = fields.getValue(key)
            val values = table.columns.getValue(key)
            if (Kinds.isGroups(field)) grouped(values.map { it?.toString() }, options(field)) { said.option(it, field) }
            else {
                val numbers = DoubleArray(values.size) { Kinds.number(values[it], field, calendar) ?: Double.NaN }
                val cut = threshold?.let { Kinds.number(it, field, calendar) }
                if (cut == null) Varying(Cause.Numbers(numbers), emptyList(), field)
                else said.value(cut, field).let { text ->
                    Varying(Cause.Groups(IntArray(numbers.size) { if (numbers[it].isNaN()) Cause.NONE else if (numbers[it] >= cut) 0 else 1 }, 2), listOf("${field.displayName} ≥ $text", "${field.displayName} < $text"), null)
                }
            }
        }
    }

    private fun measured(key: String, table: Table, fields: Map<String, FieldDefinition>): DoubleArray =
        table.columns.getValue(key).let { values -> DoubleArray(values.size) { Kinds.number(values[it], fields.getValue(key), calendar) ?: Double.NaN } }

    // -----------------------------------------------------------------------------------------
    // A link
    // -----------------------------------------------------------------------------------------

    private suspend fun link(question: Question, fields: Map<String, FieldDefinition>, drawn: Boolean): Map<String, Any?> {
        // Those tried beside it, when it was found among them: gone since, they are no longer tried
        val among = question.among.filter { it in known && it != question.b && it in fields && Kinds.isRead(fields.getValue(it)) }
        val table = tables.read(question.lines, (listOfNotNull(question.a, question.b, question.context).filter { it in known } + among).distinct())
        return withContext(Dispatchers.Default) {
            val b = measured(question.b!!, table, fields)
            val varying = varying(question.a!!, table, fields, question.threshold, question.since)
            val cause = if (question.lag > 0) varying.cause.earlier(question.lag) else varying.cause
            val rows = Links.Rows(cause, b)
            val of = fields.getValue(question.b)
            val judged = question.a !in Question.CALENDAR
            val found = if (among.isEmpty()) null else tried(among, question.b, table, fields, question.lines.unit.isStep)
            buildMap {
                put(LINES, rows.count)
                put("without_value", rows.size - rows.count)
                putAll(size(rows, varying, of, judged))
                if (judged) {
                    val chance = if (found != null && question.threshold == null && question.context == null) {
                        // Held to the strongest of those tried, itself among them
                        val place = found.indexOfFirst { it.key == question.a && it.lag == question.lag }
                        Links.chances(found.map { it.cause } + (if (place < 0) listOf(cause) else emptyList()), b, table.inTime)[if (place < 0) found.size else place]
                    } else Links.chance(rows, table.inTime)
                    putAll(verdict(chance, rows.count))
                    if (found != null) put("found_among_links", found.size)
                    question.context?.let { key -> put(CONTEXT, atEqual(key, question, rows, varying, of, table, fields)) }
                    put(PROOF, if (question.a == Question.SINCE) "before_after" else "observed")
                }
                put(SHORT, short(this, judged))
                if (drawn) put(DRAWING, drawing(rows, varying, of))
            }
        }
    }

    /** The link at equal context: each line freed of what its context [key] gives in the mean. */
    private fun atEqual(key: String, question: Question, rows: Links.Rows, varying: Varying, of: FieldDefinition, table: Table, fields: Map<String, FieldDefinition>): Map<String, Any?> {
        val context = varying(key, table, fields, question.contextThreshold, null)
        val equal = Links.Rows(rows.a, rows.b, context.cause as Cause.Groups)
        val name = if (key in Question.CALENDAR) s.tool("calendar_$key") else known.getValue(key)
        val size = Links.size(equal) ?: return mapOf("name" to name, "nothing_to_compare" to true)
        return mapOf("name" to name, LINES to equal.count, (if (varying.field == null) GAP else SLOPE) to sized(size, rows, varying, of)) + verdict(Links.chance(equal, table.inTime), equal.count)
    }

    private fun sized(size: Double, rows: Links.Rows, varying: Varying, of: FieldDefinition): String =
        if (varying.field == null) said.distance(size, of)
        else (rows.a as Cause.Numbers).values.filterIndexed { i, _ -> rows.known(i) }.let { said.slope(size, it.max() - it.min(), varying.field, of) }

    /** The mean of each group and the gap between them, or the slope. */
    private fun size(rows: Links.Rows, varying: Varying, of: FieldDefinition, judged: Boolean): Map<String, Any?> = buildMap {
        (rows.a as? Cause.Groups)?.let { a ->
            put(GROUPS, varying.groups.mapIndexedNotNull { group, label ->
                val values = (0 until rows.size).filter { a.of[it] == group && rows.known(it) }.map { rows.b[it] }
                if (values.isEmpty()) null else mapOf(LABEL to label, "mean" to said.value(values.average(), of), LINES to values.size)
            })
        }
        // Facing the calendar, the means alone, or the slope of time
        if (judged || varying.field != null) Links.size(rows)?.let { put(if (varying.field == null) GAP else SLOPE, sized(it, rows, varying, of)) }
    }

    /** What chance gives, in words, with the word « clear » or « not clear »: too few lines give none. */
    private fun verdict(chance: Chance?, lines: Int): Map<String, Any?> = when {
        chance == null -> mapOf(WORD to s.tool("word_nothing"), CHANCE to s.tool("chance_nothing"))
        !chance.enough -> mapOf(WORD to s.tool("word_few"), CHANCE to s.tool("chance_few").format(lines))
        else -> mapOf(CLEAR to chance.clear, CHANCE_SHARE to chance.share, WORD to s.tool(if (chance.clear) "word_clear" else "word_unclear"), CHANCE to chanceText(chance.share))
    }

    private fun chanceText(share: Double): String = (share * 100).let { of100 ->
        when { of100 < 1 -> s.tool("chance_under"); of100 < 1.5 -> s.tool("chance_once"); else -> s.tool("chance_times").format(Math.round(of100)) }
    }

    /** One line of an answer, for a list. */
    private fun short(answer: Map<String, Any?>, judged: Boolean): String {
        val size = answer[GAP]?.let { s.tool("short_gap").format(it) } ?: answer[SLOPE]?.let { s.tool("short_slope").format(it) }
        return when {
            answer[LINES] == 0 -> s.tool("no_value")
            judged -> listOfNotNull(size, answer[WORD]).joinToString(" · ")
            size != null -> size
            else -> (answer[GROUPS] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().joinToString(" · ") { "${it[LABEL]} ${it["mean"]}" }
        }
    }

    // -----------------------------------------------------------------------------------------
    // What goes with one of the data
    // -----------------------------------------------------------------------------------------

    /** One link tried: the data [key], [lag] lines before. */
    private class Tried(val key: String, val lag: Int, val cause: Cause, val varying: Varying)

    private fun tried(keys: List<String>, target: String, table: Table, fields: Map<String, FieldDefinition>, steps: Boolean): List<Tried> = keys.filter { it != target }.flatMap { key ->
        val varying = varying(key, table, fields, null, null)
        listOf(Tried(key, 0, varying.cause, varying)) + if (steps) listOf(Tried(key, 1, varying.cause.earlier(1), varying)) else emptyList()
    }

    private suspend fun around(question: Question, fields: Map<String, FieldDefinition>): Map<String, Any?> {
        val target = question.b!!
        val keys = fields.filter { (key, field) -> key != target && Kinds.isRead(field) }.keys.toMutableList()
        // Over entries, a data of none of them is left out, and said
        val columns = mutableMapOf<String, List<Any?>>()
        var table = tables.read(question.lines, listOf(target))
        columns += table.columns
        val unread = mutableListOf<String>()
        if (question.lines.unit.isStep) table = tables.read(question.lines, listOf(target) + keys)
        else {
            for (key in keys.toList()) try {
                columns += tables.read(question.lines, listOf(key)).columns
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) {
                keys -= key
                unread += known.getValue(key)
            }
            table = Table(table.at, table.ids, columns)
        }
        return withContext(Dispatchers.Default) {
            val b = measured(target, table, fields)
            val links = tried(keys, target, table, fields, question.lines.unit.isStep)
            val chances = Links.chances(links.map { it.cause }, b, table.inTime)
            val listed = links.mapIndexedNotNull { i, link ->
                val strength = Links.strength(link.cause, b) ?: return@mapIndexedNotNull null
                val rows = Links.Rows(link.cause, b)
                mapOf(
                    Question.A to link.key, "name" to known.getValue(link.key), Question.LAG to link.lag,
                    LABEL to known.getValue(link.key).let { if (link.lag > 0) s.tool("around_before_${question.lines.unit.key}").format(it) else it },
                    LINES to rows.count, "strength" to strength, "strength_word" to s.tool(when { strength >= STRONG -> "strength_strong"; strength >= MEDIUM -> "strength_medium"; else -> "strength_weak" })
                ) + size(rows, link.varying, fields.getValue(target), true) - GROUPS + verdict(chances[i], rows.count)
            }.sortedByDescending { it.getValue("strength") as Double }
            val compared = listed.map { it.getValue("name") }.toSet()
            mapOf(
                LINES to b.count { !it.isNaN() }, "links" to listed, "links_tried" to links.size, Question.AMONG to keys.toList(),
                "nothing_to_compare" to keys.map { known.getValue(it) }.filter { it !in compared } + unread,
                SHORT to (listed.firstOrNull()?.let { "${it[LABEL]} · ${it["strength_word"]} · ${it[WORD]}" } ?: s.tool("around_nothing"))
            )
        }
    }

    // -----------------------------------------------------------------------------------------
    // An experiment
    // -----------------------------------------------------------------------------------------

    /**
     * The verdict of an experiment: the mean of [values] on each of its [sides] ([first] for a line
     * drawn on the first), each line on the side it was drawn even when the draw was not followed,
     * and what drawing again thousands of times gives.
     */
    suspend fun drawn(first: BooleanArray, values: DoubleArray, sides: List<String>, of: FieldDefinition): Map<String, Any?> = withContext(Dispatchers.Default) {
        val used = values.indices.filter { !values[it].isNaN() }
        val gap = Links.drawnGap(first, values)
        val answer = buildMap {
            put(LINES, used.size)
            put("without_value", values.size - used.size)
            put(GROUPS, sides.mapIndexedNotNull { side, label ->
                used.filter { first[it] == (side == 0) }.map { values[it] }.takeIf { it.isNotEmpty() }?.let { mapOf(LABEL to label, "mean" to said.value(it.average(), of), LINES to it.size) }
            })
            gap?.let { put(GAP, said.distance(it, of)) }
            putAll(verdict(Links.redrawn(first, values, kotlin.random.Random.Default), used.size))
            if (gap != null) put(DRAWING, groupsDrawing(sides, used.map { (if (first[it]) 0 else 1) to values[it] }, said.marks(used.minOf { values[it] }, used.maxOf { values[it] }, of)))
        }
        answer + (SHORT to short(answer, judged = true))
    }

    // -----------------------------------------------------------------------------------------
    // The drawing
    // -----------------------------------------------------------------------------------------

    /** What a link's drawing is made of: a point per line, in columns or as a cloud with its line, and the marks of its axes. */
    private fun drawing(rows: Links.Rows, varying: Varying, of: FieldDefinition): Map<String, Any?>? {
        val used = (0 until rows.size).filter { rows.known(it) }
        if (used.isEmpty()) return null
        val low = used.minOf { rows.b[it] }
        val high = used.maxOf { rows.b[it] }
        val vertical = said.marks(low, high, of)
        return when (val a = rows.a) {
            is Cause.Groups -> {
                val present = used.map { a.of[it] }.distinct().sorted()
                val place = present.withIndex().associate { it.value to it.index }
                groupsDrawing(present.map { varying.groups[it] }, used.map { place.getValue(a.of[it]) to rows.b[it] }, vertical)
            }
            is Cause.Numbers -> {
                val points = used.map { FitPoint(a.values[it], rows.b[it]) }
                val from = points.minOf { it.x }
                val to = points.maxOf { it.x }
                val line = (Fit.of(points, FitMethod.LINEAR) as? FitResult.Line)?.let { line -> listOf(listOf(from, line.at(from)), listOf(to, line.at(to))) }
                mapOf(POINTS to points.map { listOf(it.x, it.y) }, LINE to line, "across" to across(from, to, varying.field!!).map { listOf(it.first, it.second) }, "up" to vertical.map { listOf(it.first, it.second) })
            }
        }
    }

    /** The marks of the axis of what varies; of an instant, its first day, its middle and its last. */
    private fun across(from: Double, to: Double, field: FieldDefinition): List<Pair<Double, String>> =
        if (field.type != FieldType.DATETIME) said.marks(from, to, field)
        else listOf(from, (from + to) / 2, to).distinct().map { it to DateUtils.formatDateForDisplay(it.toLong()) }

    companion object {
        const val TYPE = "type"
        const val TITLE = "title"
        /** One line that says the answer, for a list and a tile */
        const val SHORT = "short"
        const val LINES = "lines"
        const val LABEL = "label"
        const val VALUE = "text"
        const val SHARE = "share"
        const val SHARES = "shares"
        const val BARS = "bars"
        const val GROUPS = "groups"
        const val GAP = "gap"
        const val SLOPE = "slope"
        const val CLEAR = "clear"
        const val WORD = "word"
        const val CHANCE = "chance"
        const val CHANCE_SHARE = "chance_share"
        const val CONTEXT = "at_equal"
        const val PROOF = "proof"
        const val DRAWING = "drawing"
        const val POINTS = "points"
        const val LINE = "line"

        /** A link is strong from 0.8 of the usual variation, medium from 0.5. */
        private const val STRONG = 0.8
        private const val MEDIUM = 0.5

        /** The drawing of groups in columns, [points] each its column's place and its height. */
        fun groupsDrawing(labels: List<String>, points: List<Pair<Int, Double>>, up: List<Pair<Double, String>>): Map<String, Any?> = mapOf(
            POINTS to points.map { (column, y) -> listOf(column, y) },
            "columns" to labels.mapIndexed { i, label -> mapOf(LABEL to label, "mean" to points.filter { it.first == i }.map { it.second }.average()) },
            "up" to up.map { listOf(it.first, it.second) }
        )
    }
}

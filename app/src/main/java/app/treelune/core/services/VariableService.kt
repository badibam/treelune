package app.treelune.core.services

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.VariableEntity
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ToolFields
import app.treelune.core.fields.toFieldDefinition
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.database.transaction
import app.treelune.core.grid.Groups
import app.treelune.core.grid.SectionItem
import app.treelune.core.look.Looks
import app.treelune.core.variables.VariableLook
import app.treelune.core.themes.IconColor
import app.treelune.core.themes.Texture
import app.treelune.core.grid.ToolPositions
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.JsonUtils
import app.treelune.core.variables.Cause
import app.treelune.core.variables.Formula
import app.treelune.core.variables.FormulaType
import app.treelune.core.variables.Outcome
import app.treelune.core.variables.StoredVariable
import app.treelune.core.terms.Term
import app.treelune.core.terms.TermFields
import app.treelune.core.variables.VariableDefinition
import app.treelune.core.variables.VariableEvaluator
import app.treelune.core.variables.VariableSources
import app.treelune.core.variables.VariableValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * The variables of the core (docs/DATA.md, « Variables »), for the screen and the AI alike.
 *
 * - create: `zone_id`, `name`, `definition` (its `values`, each a constant or a formula written
 *   with names, and the `terms` they share),
 *   `group`?, and its look (VariableLook): `label`, `description`?, `icon_name` (`variable` when
 *   left out), `icon_color`?, `texture`?, `tile_size` (LINE when left out); it arrives at the
 *   end of its section's grid
 * - update: `variable_id`, and any of `name`, `definition`, `group`, `zone_id` and its look's
 *   settings (null empties a description, a colour or a texture); a change of section or of
 *   size moves it in the grids (SectionGrid)
 * - delete: `variable_id`; a formula naming it then fails, "variable deleted"; the tiles after
 *   the rows it leaves empty move up
 * - get, list (`zone_id`), list_all: each variable with its formula written with the current
 *   names, its terms and its field; never its value, which a list would freeze
 * - evaluate: `variable_id` or `name`, `at` (a list of instants, milliseconds), `value` (one key)
 *   or every value: under `results`, each value asked with a value or a failure per instant, in
 *   the same order
 *
 * A write is checked as the screen checks it: a name unique in the app that a formula can write,
 * every name of a formula a term or a variable's value (`name` for a variable of one value,
 * `name.key` for one of several), every term readable, no variable reading itself through others;
 * a formula's field, when not given, is deduced from what it reads.
 */
class VariableService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)
    private val dao = AppDatabase.getDatabase(context).variableDao()
    private val writes = app.treelune.core.history.Writes(context)
    private val sections = app.treelune.core.grid.SectionGrid(context)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        return try {
            when (operation) {
                "create" -> create(params)
                "update" -> update(params)
                "delete" -> delete(params)
                "get" -> get(params)
                "list" -> OperationResult.success(mapOf("variables" to dao.getByZone(params.optString("zone_id")).map { describe(it) }))
                "list_all" -> OperationResult.success(mapOf("variables" to dao.getAll().map { describe(it) }))
                "evaluate" -> app.treelune.core.reading.ReadingScope.around { evaluate(params) }
                else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
            }
        } catch (e: Refused) {
            OperationResult.error(e.message ?: "")
        }
    }

    /** A write refused, with what to say. */
    private class Refused(message: String) : Exception(message)

    private suspend fun create(params: JSONObject): OperationResult {
        // A selection written without its order gets its default, stored whole (SelectionOrder)
        app.treelune.core.selection.SelectionOrder.complete(params, context)
        val zoneId = params.optString("zone_id").takeIf { it.isNotEmpty() } ?: throw Refused(s.shared("variable_error_param").format("zone_id"))
        val zone = AppDatabase.getDatabase(context).zoneDao().getZoneById(zoneId) ?: throw Refused(s.shared("service_error_zone_not_found"))
        // One of its zone's tool groups, or none
        val group = Groups.held(params)
        Groups.refusal(group, ToolPositions.zoneGroups(zone.tool_groups), s)?.let { throw Refused(it) }
        // The app's own demo gives its ids; every other caller gets one made here
        val id = when (val given = app.treelune.core.coordinator.GivenId.read(params)) {
            app.treelune.core.coordinator.GivenId.Read.None -> UUID.randomUUID().toString()
            is app.treelune.core.coordinator.GivenId.Read.Accepted -> given.id
            is app.treelune.core.coordinator.GivenId.Read.Refused -> throw Refused(s.shared("service_error_id_not_given").format(given.id))
        }
        val name = checkName(params.optString("name"), id)
        val definition = checkDefinition(params.optJSONObject("definition") ?: throw Refused(s.shared("variable_error_param").format("definition")), name, id)
        val (tile, icon) = lookOf(params, null)
        val now = System.currentTimeMillis()
        val variable = VariableEntity(
            id = id, zoneId = zoneId, name = name, label = tile.name, description = tile.description,
            group = group,
            iconName = tile.iconName!!, iconColor = tile.iconColor, texture = tile.texture, tileSize = tile.tileSize.stored, tileShow = app.treelune.core.look.TileShow.stored(tile),
            gridX = 0, gridY = 0,
            definitionJson = definition.toJson().toString(),
            createdAt = now, updatedAt = now,
            itemWidth = itemWidthOf(params, null)
        )
        AppDatabase.getDatabase(context).transaction {
            val place = sections.arrive(SectionItem.of(variable), zone.tool_groups)
            writes.insertVariable(variable.copy(gridX = place.column, gridY = place.row))
        }
        DataChangeNotifier.notifyVariablesChanged()
        return OperationResult.success(mapOf("variable_id" to id, "name" to name) + icon.report())
    }

    private suspend fun update(params: JSONObject): OperationResult {
        // A selection written without its order gets its default, stored whole (SelectionOrder)
        app.treelune.core.selection.SelectionOrder.complete(params, context)
        val existing = dao.getById(params.optString("variable_id")) ?: throw Refused(s.shared("variable_error_not_found").format(params.optString("variable_id")))
        val name = if (params.has("name")) checkName(params.optString("name"), existing.id) else existing.name
        val definition = params.optJSONObject("definition")?.let { checkDefinition(it, name, existing.id) }
        val zoneId = params.optString("zone_id").takeIf { it.isNotEmpty() } ?: existing.zoneId
        val zone = AppDatabase.getDatabase(context).zoneDao().getZoneById(zoneId) ?: throw Refused(s.shared("service_error_zone_not_found"))
        // One of its zone's tool groups, or none. A variable changing zone without a group given
        // leaves its group behind.
        val moved = zoneId != existing.zoneId
        val group = when {
            params.has("group") -> Groups.held(params)
            moved -> null
            else -> existing.group
        }
        val emptiedGroup = existing.group?.takeIf { moved && !params.has("group") }
        Groups.refusal(group, ToolPositions.zoneGroups(zone.tool_groups), s)?.let { throw Refused(it) }
        val (tile, icon) = lookOf(params, existing)
        val changed = existing.copy(
            name = name,
            label = tile.name,
            description = tile.description,
            zoneId = zoneId,
            group = group,
            iconName = tile.iconName!!, iconColor = tile.iconColor, texture = tile.texture, tileSize = tile.tileSize.stored, tileShow = app.treelune.core.look.TileShow.stored(tile),
            definitionJson = definition?.toJson()?.toString()
                // A rename alone leaves the definition, whose field carries the name
                ?: existing.definitionJson,
            itemWidth = itemWidthOf(params, existing.itemWidth),
            updatedAt = System.currentTimeMillis()
        )
        // Its section or its size changed, it moves in the grids, the tiles around with it
        val oldZone = if (moved) AppDatabase.getDatabase(context).zoneDao().getZoneById(existing.zoneId) else zone
        AppDatabase.getDatabase(context).transaction {
            val place = sections.move(SectionItem.of(existing), SectionItem.of(changed), oldZone?.tool_groups, zone.tool_groups)
            writes.updateVariable(changed.copy(gridX = place.column, gridY = place.row))
        }
        DataChangeNotifier.notifyVariablesChanged()
        return OperationResult.success(mapOf("variable_id" to existing.id, "name" to name) + icon.report()
            + (emptiedGroup?.let { mapOf("group_emptied" to it) } ?: emptyMap()))
    }

    private suspend fun delete(params: JSONObject): OperationResult {
        val existing = dao.getById(params.optString("variable_id")) ?: throw Refused(s.shared("variable_error_not_found").format(params.optString("variable_id")))
        // What reads it named before it goes, to anyone but a person (Dependents)
        Dependents.refusal(existing.label, params.optBoolean(Dependents.CONFIRM, false), s) { Dependents.of(context, Dependents.Target.Variable(existing.id)) }
            ?.let { throw Refused(it) }
        val zone = AppDatabase.getDatabase(context).zoneDao().getZoneById(existing.zoneId)
        AppDatabase.getDatabase(context).transaction {
            sections.leave(SectionItem.of(existing), zone?.tool_groups)
            writes.deleteVariable(existing.id)
        }
        DataChangeNotifier.notifyVariablesChanged()
        return OperationResult.success(mapOf("variable_id" to existing.id, "name" to existing.name))
    }

    private suspend fun get(params: JSONObject): OperationResult {
        val existing = dao.getById(params.optString("variable_id")) ?: throw Refused(s.shared("variable_error_not_found").format(params.optString("variable_id")))
        return OperationResult.success(mapOf("variable" to describe(existing)))
    }

    // ========================================================================================
    // Checking a write
    // ========================================================================================

    /** A name a formula can write, unique in the app. */
    /** A variable's look as its columns keep it, for Looks. */
    private fun lookValues(variable: VariableEntity): JSONObject = JSONObject().apply {
        put("label", variable.label)
        variable.description?.let { put(Looks.DESCRIPTION, it) }
        put(Looks.ICON, variable.iconName)
        variable.iconColor?.let { put(IconColor.KEY, it) }
        variable.texture?.let { put(Texture.KEY, it) }
        put(Looks.TILE_SIZE, variable.tileSize)
        put(app.treelune.core.look.TileShow.KEY, org.json.JSONObject(variable.tileShow))
    }

    /**
     * The look [params] give (VariableLook), each setting left out kept from [existing], or its
     * default for a variable being created; the label required, never made from the name.
     */
    private fun lookOf(params: JSONObject, existing: VariableEntity?): Pair<app.treelune.core.look.Look, Looks.Checked.Kept> {
        val before = existing?.let { lookValues(it) }
        val values = JSONObject(before?.toString() ?: "{}").apply { Looks.keys(VariableLook.SPEC).forEach { key -> if (params.has(key)) put(key, params.get(key)) } }
        val kept = when (val checked = Looks.check(VariableLook.SPEC, values, before, context)) {
            is Looks.Checked.Refused -> throw Refused(checked.message)
            is Looks.Checked.Kept -> checked
        }
        val look = Looks.read(VariableLook.SPEC, values)
        if (look.name.isBlank()) throw Refused(s.shared("variable_error_param").format("label"))
        return look.copy(name = look.name.trim()) to kept
    }

    /** How its tile lays its values, `item_width` among VariableLook.ITEMS's widths; [kept] when not given, null emptying it. */
    private fun itemWidthOf(params: JSONObject, kept: String?): String? {
        if (!params.has(app.treelune.core.look.ItemLayout.WIDTH)) return kept
        if (params.isNull(app.treelune.core.look.ItemLayout.WIDTH)) return null
        val given = params.optString(app.treelune.core.look.ItemLayout.WIDTH)
        if (app.treelune.core.look.ItemWidth.of(given) !in VariableLook.ITEMS.widths) throw Refused(s.shared("page_error_value").format(app.treelune.core.look.ItemLayout.WIDTH, given))
        return given
    }

    private suspend fun checkName(name: String, id: String): String {
        val trimmed = name.trim()
        if (!NAME.matches(trimmed)) throw Refused(s.shared("variable_error_name").format(trimmed))
        dao.getAll().firstOrNull { it.name == trimmed && it.id != id }?.let { throw Refused(s.shared("variable_error_name_taken").format(trimmed)) }
        return trimmed
    }

    /**
     * [json] as a definition to store: each value's formula with every variable's value it names
     * by id and key, the terms they share readable, no loop, each field given or deduced. A single
     * value given without a key takes [VariableDefinition.FIRST_KEY].
     */
    private suspend fun checkDefinition(json: JSONObject, name: String, id: String): VariableDefinition {
        json.optJSONArray(VariableDefinition.VALUES)?.takeIf { it.length() == 1 }?.optJSONObject(0)
            ?.takeIf { !it.has(VariableDefinition.KEY) }?.put(VariableDefinition.KEY, VariableDefinition.FIRST_KEY)
        val definition = try {
            VariableDefinition.fromJson(json, name) { s.shared(it) }
        } catch (e: IllegalArgumentException) {
            throw Refused(e.message ?: "")
        }

        val others = dao.getAll().filter { it.id != id }
        val byName = others.associateBy { it.name }
        definition.terms.keys.firstOrNull { it in byName }?.let { throw Refused(s.shared("variable_error_term_name").format(it)) }
        definition.terms.keys.firstOrNull { !NAME.matches(it) }?.let { throw Refused(s.shared("variable_error_name").format(it)) }
        definition.terms.forEach { (termName, term) -> checkTerm(termName, term, others) }

        // A name that is no term, read as a variable's value: `name` for one of one value, `name.key` otherwise
        fun resolve(written: String): Formula? {
            if (written in definition.terms) return null
            byName[written]?.let { variable ->
                val keys = keysOf(variable)
                return Formula.VariableRef(variable.id, keys.singleOrNull()
                    ?: throw Refused(s.shared("variable_error_value_needed").format(written, keys.joinToString(", ") { "$written.$it" })))
            }
            val variable = byName[written.substringBeforeLast('.', "")] ?: return null
            val key = written.substringAfterLast('.')
            if (key !in keysOf(variable)) throw Refused(s.shared("variable_error_value_unknown").format(written, keysOf(variable).joinToString(", ")))
            return Formula.VariableRef(variable.id, key)
        }

        val values = definition.values.map { value ->
            val expression = value.expression as? VariableDefinition.Expression.Computed ?: return@map value
            // The formula as written, then every name that is no term read as a variable's value
            val written = when (val parsed = Formula.parse(expression.formula, aliases)) {
                is Formula.Parsed.Unreadable -> throw Refused(s.shared("variable_error_formula").format(parsed.position + 1, s.shared("formula_problem_${parsed.problem.name.lowercase()}"), parsed.detail))
                is Formula.Parsed.Read -> parsed.formula
            }
            val unknown = written.names().filter { it !in definition.terms && resolve(it) == null }
            if (unknown.isNotEmpty()) {
                throw Refused(s.shared("variable_error_unknown_names").format(unknown.distinct().joinToString(", "),
                    (definition.terms.keys + byName.keys).joinToString(", ")))
            }
            val stored = written.mapNames { resolve(it) }
            stored.variableRefs().filter { ref -> others.none { it.id == ref.id && ref.key in keysOf(it) } }.takeIf { it.isNotEmpty() }
                ?.let { refs -> throw Refused(s.shared("variable_error_not_found").format(refs.joinToString(", ") { "${it.id}.${it.key}" })) }

            // Its instants held to a difference between two, whatever field is given
            val leaves = leafFields(stored, definition.terms, others)
            // A time read from entries is the latest one's (FIRST), of no group: what a time a day places is
            written.names().firstOrNull { n -> (definition.terms[n] as? Term.Reading)?.let { it.reduction != app.treelune.core.reading.Reduction.FIRST || it.group != null } == true &&
                leaves[Formula.Name(n)]?.type == FieldType.TIME }
                ?.let { throw Refused(s.shared("variable_error_time_reading").format(it)) }
            val leaf = { node: Formula -> leaves[node]?.takeIf { f -> f.type in FORMULA_LEAF_TYPES } }
            val given = json.optJSONArray(VariableDefinition.VALUES)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
                ?.firstOrNull { it.optString(VariableDefinition.KEY) == value.key }?.has(VariableDefinition.FIELD) == true
            // A time of day computed: one term alone reading a time, the time it reads; a formula
            // reads it through day_at() alone, as it reads a time written
            val lone = (stored as? Formula.Name)?.takeIf { (definition.terms[it.name] as? Term.Reading) != null && leaves[it]?.type == FieldType.TIME }
            if (value.field.type == FieldType.TIME && given && lone == null) throw Refused(s.shared("variable_error_time_formula").format(value.key))
            if (lone != null) {
                if (given && value.field.type != FieldType.TIME) throw Refused(problemText(FormulaType.Problem.TimeMisused(stored), stored))
                return@map value.copy(field = FieldDefinition(name, name, null, FieldType.TIME, false, null),
                    expression = VariableDefinition.Expression.Computed(stored.text({ Formula.stored(it) })))
            }
            FormulaType.problem(stored, leaf)?.let { throw Refused(problemText(it, stored)) }
            val field = if (given) value.field else FormulaType.deduce(stored, leaf).let { FieldDefinition(name, name, null, it.type, false, it.config) }
            value.copy(field = field, expression = VariableDefinition.Expression.Computed(stored.text({ Formula.stored(it) })))
        }

        // Stored with each function under its English name, a formula per entry too
        val terms = definition.terms.mapValues { (_, term) ->
            if (term is Term.Reading && term.perEntry != null) {
                term.copy(perEntry = (Formula.parse(term.perEntry, aliases) as Formula.Parsed.Read).formula.text({ Formula.stored(it) }))
            } else term
        }
        val checked = definition.copy(terms = terms, values = values)
        // Never computed from itself, through other variables or a view it reads
        app.treelune.core.views.ReadLoops.refusal(context, app.treelune.core.views.ReadLoops.Computed(app.treelune.core.selection.ReferenceKind.VARIABLE, id), name,
            app.treelune.core.views.ReadLoops.ofVariable(checked.toJson()), s)?.let { throw Refused(it) }
        return checked
    }

    /** The keys of a stored variable's values, in their order; none when its definition does not read. */
    private fun keysOf(variable: VariableEntity): List<String> = JSONObject(variable.definitionJson).optJSONArray(VariableDefinition.VALUES)
        ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString(VariableDefinition.KEY)?.takeIf { k -> k.isNotEmpty() } } } ?: emptyList()

    /** The functions under their names in the app's language, which a formula written on screen uses. */
    private val aliases: Map<String, Formula.Function> by lazy { Formula.Function.localized { s.shared(it) } }

    /**
     * A term that can be read: its tool and field, a reduction its type takes, filters whose
     * operators and values their fields take, a variable that exists.
     */
    private suspend fun checkTerm(name: String, term: Term, others: List<VariableEntity>) {
        when (term) {
            // A formula computes on numbers, and on instants placed against the instant read
            is Term.Constant -> if (term.value !is Number) relativeOf(term, name)
            is Term.Variable -> if (others.none { it.id == term.id && term.value in keysOf(it) }) throw Refused(s.shared("variable_error_not_found").format("${term.id}.${term.value}"))
            is Term.Self -> throw Refused(s.shared("term_error_self").format(name))
            is Term.Reading -> {
                fieldOf(term, name)
                if (term.perEntry != null) when (val parsed = Formula.parse(term.perEntry, aliases)) {
                    is Formula.Parsed.Unreadable -> throw Refused(s.shared("variable_error_term").format(name))
                    // An entry's fields hold no time a day places: day_at() is the variable's formula's
                    is Formula.Parsed.Read -> {
                        if (parsed.formula.calls(Formula.Function.DAY_AT)) throw Refused(s.shared("variable_error_day_at_per_entry").format(name, s.shared("formula_function_day_at")))
                        checkDays(parsed.formula, term)
                    }
                }
                // Its filters held to the operators and values their fields take, as the filters
                // of any config are (ConditionCheck): the term stands as a config's term would
                val node = app.treelune.core.fields.settings.SettingNode.Term(name, name, setOf(Term.Kind.READING), reference = "", emptyPeriod = null)
                app.treelune.core.conditions.ConditionCheck(app.treelune.core.conditions.AppConditionSources(context, null)) { s.shared(it) }
                    .refuse(listOf(node), JSONObject().put(name, term.toJson()))?.let { throw Refused(it) }
            }
        }
    }

    /**
     * The fields a formula per entry counts years or days between, refused when one of the entry's
     * own is no date: its number would be read as an instant of 1970. One read through a reference
     * is known only with the entry it leads to.
     */
    private suspend fun checkDays(formula: Formula, term: Term.Reading) {
        val days = formula.dayArguments().filter { it !is Formula.Now }
        if (days.isEmpty()) return
        val fields = ToolFields.ofTarget(term.selection.target, term.selection.view, context, s)
        days.firstOrNull { day ->
            val name = (day as? Formula.Name)?.name ?: return@firstOrNull true
            if ('.' in name) return@firstOrNull false
            val type = (fields["data.$name"] ?: fields["extra.$name"])?.type
            type != null && type != FieldType.DATE && type != FieldType.DATETIME
        }?.let { throw Refused(s.shared("variable_error_date_expected").format(it.text({ ref -> Formula.stored(ref) }, { f -> s.shared("formula_function_${f.canonical}") }), s.shared("formula_function_now"))) }
    }

    /**
     * [term]'s relative date, refused when it is not one or does not read. An hour of the
     * calendar's day (`{"at"}`) is refused too: read at a day's last millisecond, past midnight
     * for the app's day, it would fall on the next day; a time of the app's day is `{"time"}`.
     */
    private fun relativeOf(term: Term.Constant, name: String): app.treelune.core.selection.TimePoint {
        val value = term.value
        if (!app.treelune.core.selection.TimePoint.isRelative(value)) throw Refused(s.shared("variable_error_constant_not_number").format(name, value.toString()))
        val point = try {
            app.treelune.core.selection.TimePoint.read(value) { s.shared(it) }
        } catch (e: IllegalArgumentException) {
            throw Refused(e.message ?: "")
        }
        if (point is app.treelune.core.selection.TimePoint.Shift && point.at != null) throw Refused(s.shared("variable_error_constant_at").format(name))
        return point
    }

    /** The field [term] gives values of (TermFields), refused when it does not read; null for a formula per entry. */
    private suspend fun fieldOf(term: Term.Reading, name: String): FieldDefinition? = try {
        TermFields.of(term, name, { s.shared(it) }, { target, view -> ToolFields.ofTarget(target, view, context, s) }) { _, _ -> null }
    } catch (e: IllegalArgumentException) {
        throw Refused(e.message ?: "")
    }

    /** The variables a stored one reads, by id. */
    private fun readsOf(variable: VariableEntity): List<String> {
        val json = JSONObject(variable.definitionJson)
        val formulas = json.optJSONArray(VariableDefinition.VALUES)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString(VariableDefinition.FORMULA)?.takeIf { f -> f.isNotEmpty() } } }.orEmpty()
            .mapNotNull { (Formula.parse(it) as? Formula.Parsed.Read)?.formula }
        val terms = json.optJSONObject("terms")?.let { t -> t.keys().asSequence().map { t.getJSONObject(it) }.toList() } ?: emptyList()
        val variables = terms.mapNotNull { it.optString("variable").takeIf { v -> v.isNotEmpty() } } +
            terms.flatMap { keepTerms(it) }.filterIsInstance<Term.Variable>().map { it.id } +
            terms.flatMap { app.treelune.core.fields.FilterTerms.variablesRead(it.optJSONObject("reading")?.optJSONObject("selection")?.optJSONArray("filters")) } +
            // A term reading a variable's series reads that variable
            terms.mapNotNull { it.optJSONObject("reading")?.optJSONObject("selection")?.optJSONObject("target")
                ?.takeIf { t -> t.optString("kind") == app.treelune.core.selection.ReferenceKind.VARIABLE.name }?.optString("id")?.takeIf { v -> v.isNotEmpty() } }
        return formulas.flatMap { it.variableIds() } + variables
    }

    /** The terms the groups of the reading [term] stands for are compared with; none for anything else. */
    private fun keepTerms(term: JSONObject): List<Term> = try {
        (Term.fromJson(term, "", { it }) as? Term.Reading)?.keepTerms() ?: emptyList()
    } catch (e: IllegalArgumentException) {
        emptyList()
    }

    /** What [problem] says, its part of the formula written as the user reads it, a variable under its name. */
    private suspend fun problemText(problem: FormulaType.Problem, formula: Formula): String {
        val all = dao.getAll().associateBy { it.id }
        fun written(part: Formula) = part.text({ writtenRef(it, all) }, { f -> s.shared("formula_function_${f.canonical}") })
        return when (problem) {
            is FormulaType.Problem.InstantMisused -> s.shared("variable_error_instant_misused").format(written(problem.part))
            is FormulaType.Problem.NotAnInstant -> s.shared("variable_error_not_an_instant").format(written(problem.part), s.shared("formula_function_years"), s.shared("formula_function_days"))
            is FormulaType.Problem.DateExpected -> s.shared("variable_error_date_expected").format(written(problem.part), s.shared("formula_function_now"))
            is FormulaType.Problem.TimeMisused -> s.shared("variable_error_time_misused").format(written(problem.part), s.shared("formula_function_day_at"), s.shared("formula_function_now"))
            is FormulaType.Problem.TimeExpected -> s.shared("variable_error_time_expected").format(written(problem.part))
            is FormulaType.Problem.DayExpected -> s.shared("variable_error_day_expected").format(written(problem.part), s.shared("formula_function_now"))
            FormulaType.Problem.InstantResult -> s.shared("variable_error_instant_result")
        }
    }

    /** A variable's value as the user and the AI write it: the variable's name, followed by `.key` when it has several values. */
    private fun writtenRef(ref: Formula.VariableRef, all: Map<String, VariableEntity>): String {
        val variable = all[ref.id] ?: return s.shared("pointer_target_deleted")
        return if (keysOf(variable).size == 1) variable.name else "${variable.name}.${ref.key}"
    }

    /** The field each name and variable's value of [formula] reads, null when unknown. */
    private suspend fun leafFields(formula: Formula, terms: Map<String, Term>, others: List<VariableEntity>): Map<Formula, FieldDefinition?> {
        val leaves = mutableMapOf<Formula, FieldDefinition?>()
        fun valueField(id: String, key: String) = others.firstOrNull { it.id == id }?.let { stored(it).definition.value(key)?.field }
        suspend fun fieldOf(leaf: Formula): FieldDefinition? = when (leaf) {
            is Formula.VariableRef -> valueField(leaf.id, leaf.key)
            is Formula.Name -> when (val term = terms[leaf.name]) {
                is Term.Reading -> fieldOf(term, leaf.name)
                is Term.Variable -> valueField(term.id, term.value)
                // A relative date is an instant, which the formula's type follows (FormulaType)
                is Term.Constant -> if (app.treelune.core.selection.TimePoint.isRelative(term.value)) FieldDefinition(leaf.name, leaf.name, null, FieldType.DATETIME, false, null) else null
                else -> null
            }
            else -> null
        }
        (formula.names().map { Formula.Name(it) } + formula.variableRefs()).forEach { leaves[it] = fieldOf(it) }
        return leaves
    }

    // ========================================================================================
    // Reading
    // ========================================================================================

    private fun stored(entity: VariableEntity): StoredVariable =
        StoredVariable(entity.id, entity.name, entity.zoneId, VariableDefinition.fromJson(JSONObject(entity.definitionJson), entity.name) { s.shared(it) })

    /**
     * The tool instances [entity] reads, through the variables it reads too, and for a formula per
     * entry the tools its references lead to: what, changing, changes its value. [ANY_TOOL] when a
     * reference may lead to any entry.
     */
    private suspend fun toolsRead(entity: VariableEntity, all: Map<String, VariableEntity>, seen: MutableSet<String> = mutableSetOf()): Set<String> {
        if (!seen.add(entity.id)) return emptySet()
        val terms = JSONObject(entity.definitionJson).optJSONObject("terms") ?: JSONObject()
        val direct = mutableSetOf<String>()
        for (key in terms.keys()) {
            val reading = terms.getJSONObject(key).optJSONObject("reading") ?: continue
            val target = reading.optJSONObject("selection")?.optJSONObject("target")
            val tool = target?.optString("id")?.takeIf { it.isNotEmpty() } ?: continue
            // A variable's series reads what that variable reads, which readsOf follows
            if (target.optString("kind") == app.treelune.core.selection.ReferenceKind.VARIABLE.name) continue
            direct.add(tool)
            // What its groups are compared with is read too
            keepTerms(terms.getJSONObject(key)).filterIsInstance<Term.Reading>().mapNotNullTo(direct) { it.selection.target.id }
            if (reading.optString("per_entry").isEmpty()) continue
            val config = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(tool)?.config_json?.let { JSONObject(it) } ?: continue
            config.optJSONArray("extra_fields")?.toFieldDefinitions()?.filter { it.type == app.treelune.core.fields.FieldType.REFERENCE }?.forEach { field ->
                val target = app.treelune.core.fields.ReferenceTarget.fromConfig(field.config)
                if (target.toolInstances.isEmpty()) direct.add(ANY_TOOL) else direct.addAll(target.toolInstances)
            }
        }
        return direct + readsOf(entity).mapNotNull { all[it] }.flatMap { toolsRead(it, all, seen) }
    }

    /** A variable as the screen and the AI read it: each value's formula with the current names, never its value. */
    private suspend fun describe(entity: VariableEntity): Map<String, Any?> {
        val definition = JSONObject(entity.definitionJson)
        val all = dao.getAll().associateBy { it.id }
        definition.optJSONArray(VariableDefinition.VALUES)?.let { values ->
            for (i in 0 until values.length()) {
                val value = values.optJSONObject(i) ?: continue
                (Formula.parse(value.optString(VariableDefinition.FORMULA)) as? Formula.Parsed.Read)?.let { read ->
                    value.put(VariableDefinition.FORMULA, read.formula.text({ writtenRef(it, all) }))
                }
            }
        }
        return mapOf(
            "id" to entity.id,
            "name" to entity.name,
            "label" to entity.label,
            "description" to entity.description,
            "zone_id" to entity.zoneId,
            "group" to entity.group,
            "icon_name" to entity.iconName,
            IconColor.KEY to entity.iconColor,
            Texture.KEY to entity.texture,
            "tile_size" to entity.tileSize,
            app.treelune.core.look.TileShow.KEY to app.treelune.core.look.TileShow.toMap(app.treelune.core.look.TileShow.read(entity.tileShow) ?: app.treelune.core.variables.VariableLook.SPEC.defaultShow),
            "grid_x" to entity.gridX,
            "grid_y" to entity.gridY,
            "hidden" to entity.hidden,
            app.treelune.core.look.ItemLayout.WIDTH to VariableLook.items(entity.itemWidth).width.stored,
            "definition" to JsonUtils.toMap(definition),
            "tools_read" to toolsRead(entity, dao.getAll().associateBy { it.id }).toList()
        )
    }

    /**
     * One variable at each instant of `at`, its value of key `value` or all of them; or, with
     * `variable_ids`, several, every value of each, computed by one evaluator: what they share (a
     * total the shares divide by) is computed once per instant, and their results come under
     * `variables`, in the order asked (a chart's columns). A read that fails is the operation's
     * error, never a value's cause.
     */
    private suspend fun evaluate(params: JSONObject): OperationResult {
        val at = params.optJSONArray("at")?.let { a -> (0 until a.length()).map { (a.get(it) as? Number)?.toLong() ?: throw Refused(s.shared("variable_error_param").format("at")) } }
            ?: throw Refused(s.shared("variable_error_param").format("at"))
        val asked = params.optJSONArray("variable_ids")?.let { ids ->
            (0 until ids.length()).map { i -> dao.getById(ids.getString(i)) ?: throw Refused(s.shared("variable_error_not_found").format(ids.getString(i))) }
        } ?: listOf(params.optString("variable_id").takeIf { it.isNotEmpty() }?.let { dao.getById(it) }
            ?: params.optString("name").takeIf { it.isNotEmpty() }?.let { n -> dao.getAll().firstOrNull { it.name == n } }
            ?: throw Refused(s.shared("variable_error_not_found").format(params.optString("variable_id").ifEmpty { params.optString("name") })))
        val key = params.optString("value").takeIf { it.isNotEmpty() && !params.has("variable_ids") }
        // What the reading scope already holds is not read again: the terms are read in one go at
        // the instants still to compute alone (a series' new last step, the days a window has more
        // than the one before)
        val computed = kotlin.coroutines.coroutineContext[app.treelune.core.reading.ReadingScope]!!.values
        val needed = asked.flatMap { entity ->
            val keys = try { stored(entity).definition.values.map { it.key } } catch (e: IllegalArgumentException) { throw Refused(e.message ?: "") }
            keys.filter { key == null || it == key }.map { entity.id to it }
        }
        val pending = at.filter { instant -> needed.any { (id, value) -> Triple(id, value, instant) !in computed } }
        val evaluator = VariableEvaluator(Sources(pending), computed)
        return try {
            if (params.has("variable_ids")) OperationResult.success(mapOf("variables" to asked.map { evaluated(it, at, evaluator, null) }))
            else OperationResult.success(evaluated(asked.single(), at, evaluator, key))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            OperationResult.error(e.message ?: "")
        }
    }

    /**
     * [entity] at each of [at] by [evaluator], as `evaluate` answers it: its value of key [key], or
     * every value, under `results`, each its `key`, `label`, `field` and a value or a failure per instant.
     *
     * @throws IllegalStateException when a read fails
     */
    private suspend fun evaluated(entity: VariableEntity, at: List<Long>, evaluator: VariableEvaluator, key: String?): Map<String, Any> {
        val variable = try { stored(entity) } catch (e: IllegalArgumentException) { throw Refused(e.message ?: "") }
        val asked = if (key == null) variable.definition.values
            else listOf(variable.definition.value(key) ?: throw Refused(s.shared("variable_error_value_unknown").format("${entity.name}.$key", variable.definition.values.joinToString(", ") { it.key })))
        return mapOf(
            "variable_id" to entity.id,
            "name" to entity.name,
            "results" to asked.map { value ->
                mapOf(
                    "key" to value.key,
                    "label" to (value.label ?: entity.label),
                    "on_tile" to value.onTile,
                    "field" to JsonUtils.toMap(VariableDefinition.fieldJson(value.field)),
                    "values" to at.map { instant ->
                        when (val computed = evaluator.evaluate(variable, value.key, instant)) {
                            is VariableValue.Value -> mapOf("at" to instant, "value" to computed.value)
                            is VariableValue.Failed -> mapOf("at" to instant, "failure" to failure(computed.causes))
                        }
                    }
                )
            }
        )
    }

    /** Causes as data, with their words for whoever shows them. */
    private fun failure(causes: List<Cause>): Map<String, Any> = mapOf(
        "causes" to causes.map { mapOf("reason" to it.reason, "term" to it.term, "field" to it.field, "entries" to it.entries) },
        "message" to causes.joinToString(" ; ") { cause ->
            val reason = s.shared("variable_cause_${cause.reason.lowercase()}").format(cause.field ?: "", cause.entries.size)
            listOfNotNull(cause.term, reason).joinToString(" : ")
        }
    )

    /**
     * What the evaluator reads: the variables here, the entries through the core's services. One
     * per evaluation, at all its instants ([instants]): an entry reached through a reference, and
     * whether a thing still exists, are read once in it, however many entries name them; a
     * reading, at all of them at its first read (readings.read with `at`, one read of the entries
     * serving them all), where a chart's 28 days read each term 28 times.
     */
    private inner class Sources(private val instants: List<Long> = emptyList()) : VariableSources {
        private val coordinator = Coordinator(context)
        private val entriesRead = mutableMapOf<String, Map<String, Any?>?>()
        private val goneRead = mutableMapOf<Pair<String, String>, Boolean>()
        private val readingsRead = mutableMapOf<String, Map<Long, Outcome>>()

        private val variablesRead = mutableMapOf<String, StoredVariable?>()

        // Read and decoded once for every instant. Not getOrPut: one gone is kept as null
        override suspend fun variable(id: String): StoredVariable? =
            if (id in variablesRead) variablesRead[id] else dao.getById(id)?.let { stored(it) }.also { variablesRead[id] = it }

        override fun instant(point: app.treelune.core.selection.TimePoint, at: Long): Long = app.treelune.core.selection.TimeResolver.at(at).instant(point)

        override fun calendar(at: Long) = app.treelune.core.selection.TimeResolver.at(at)

        override suspend fun read(term: Term.Reading, at: Long): Outcome {
            // An instant of the evaluation: the term read at them all once; another (a series'
            // step, a variable read elsewhere), alone
            if (at in instants && instants.size > 1) {
                val key = term.params().toString()
                val read = readingsRead[key] ?: readAll(term).also { readingsRead[key] = it }
                read[at]?.let { return it }
            }
            val result = coordinator.processUserAction("readings.read", term.params() + ("reference" to at))
            if (!result.isSuccess) throw IllegalStateException(result.error ?: "readings.read")
            return outcome(term, result.data.orEmpty())
        }

        /** [term] read at every instant of the evaluation, in one call. */
        private suspend fun readAll(term: Term.Reading): Map<Long, Outcome> {
            val result = coordinator.processUserAction("readings.read", term.params() + ("at" to instants))
            if (!result.isSuccess) throw IllegalStateException(result.error ?: "readings.read")
            return (result.data?.get("values") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
                .associate { (it["at"] as Number).toLong() to outcome(term, it) }
        }

        /** A reading's answer at one instant, `value` or `failure`, as the evaluator takes it. */
        private fun outcome(term: Term.Reading, answer: Map<*, *>): Outcome {
            (answer["failure"] as? Map<*, *>)?.let { f ->
                return Outcome.Failed(listOf(Cause(f["reason"] as String, field = f["field"] as? String,
                    entries = (f["entries"] as? List<*>)?.map { it.toString() } ?: emptyList())))
            }
            // A time of day read, « 22:00 », as milliseconds since midnight, which day_at() places
            return (answer["value"] as? Number)?.let { Outcome.Value(it.toDouble()) }
                ?: (answer["value"] as? String)?.let { VariableDefinition.timeMillis(it) }?.let { Outcome.Value(it) }
                // A day read, « 2026-12-13 », as the instant it starts at, which years() and days() count from
                ?: (answer["value"] as? String)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                    ?.let { Outcome.Value(app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis()).startOf(it).toDouble()) }
                ?: Outcome.Failed(listOf(Cause(Cause.NOT_A_NUMBER, field = term.field)))
        }

        override suspend fun entries(selection: EntrySelection, at: Long): List<Map<String, Any?>>? {
            val toolId = selection.target.id ?: return null
            if (gone("TOOL_INSTANCE", toolId)) return null
            val fields = fieldsOf(toolId)
            // An instant of the evaluation, filters that do not move with it: the entries of every
            // instant's period read once, each keeping those of its own (SharedRead)
            val index = instants.indexOf(at)
            // A count is one of each instant's own period: never shared
            if (index >= 0 && instants.size > 1 && !selection.filtersMove && selection.limit == null) {
                val key = selection.toJson().toString()
                val (shared, rows) = sharedRead[key] ?: run {
                    val shared = app.treelune.core.selection.SharedRead.of(selection.period, instants)
                    val read = readEntries(toolId, selection.copy(period = shared.union), fields, instants.first())
                    (shared to read).also { sharedRead[key] = it }
                }
                return shared.at(index, rows)
            }
            return readEntries(toolId, selection, fields, at)
        }

        /** A tool's filterable fields, read once per evaluation rather than at each instant. */
        private suspend fun fieldsOf(toolId: String) = fieldsRead.getOrPut(toolId) { ToolFields.filterable(toolId, context, s) }
        private val fieldsRead = mutableMapOf<String, Map<String, app.treelune.core.fields.FieldDefinition>>()
        private val sharedRead = mutableMapOf<String, Pair<app.treelune.core.selection.SharedRead, List<Map<String, Any?>>>>()

        /** The entries [selection] keeps, in its order and count, its filters resolved at [at]. */
        private suspend fun readEntries(toolId: String, selection: EntrySelection, fields: Map<String, app.treelune.core.fields.FieldDefinition>, at: Long): List<Map<String, Any?>> {
            val result = coordinator.processUserAction("tool_data.get", mapOf(
                "tool_instance_id" to toolId,
                "filters" to JsonUtils.toList(selection.storedFilters(fields, TimeResolver.at(at)) { s.shared(it) }),
                // A filter's variable or reading read at the same instant (FilterTerms)
                "reference" to at
            ) + selection.orderParams())
            if (!result.isSuccess) throw IllegalStateException(result.error ?: "tool_data.get")
            return (result.data?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<String, Any?>>()
        }

        // Not getOrPut: an entry gone is kept as null, which getOrPut would read again
        override suspend fun entry(id: String): Map<String, Any?>? =
            if (id in entriesRead) entriesRead[id] else readEntry(id).also { entriesRead[id] = it }

        private suspend fun readEntry(id: String): Map<String, Any?>? {
            if (gone("ENTRY", id)) return null
            val result = coordinator.processUserAction("tool_data.get_single", mapOf("entry_id" to id))
            if (!result.isSuccess) throw IllegalStateException(result.error ?: "tool_data.get_single")
            @Suppress("UNCHECKED_CAST")
            return result.data?.get("entry") as? Map<String, Any?>
        }

        /**
         * Whether a thing was deleted; its read failing is an error.
         *
         * @throws IllegalStateException when it cannot be read
         */
        private suspend fun gone(kind: String, id: String): Boolean = goneRead.getOrPut(kind to id) { readGone(kind, id) }

        private suspend fun readGone(kind: String, id: String): Boolean {
            val result = coordinator.processUserAction("references.names", mapOf("references" to listOf(mapOf("kind" to kind, "id" to id))))
            if (!result.isSuccess) throw IllegalStateException(result.error ?: "references.names")
            return ((result.data?.get("references") as? List<*>)?.firstOrNull() as? Map<*, *>)?.get("deleted") == true
        }
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        val name = params.optString("name")
        return when (operation) {
            "create" -> s.shared("action_verbalize_variables_create").format(name)
            "update" -> s.shared("action_verbalize_variables_update").format(name.ifEmpty { params.optString("variable_id") })
            "delete" -> s.shared("action_verbalize_variables_delete").format(params.optString("variable_id"))
            "evaluate" -> s.shared("action_verbalize_variables_evaluate").format(name.ifEmpty { params.optString("variable_id") })
            else -> s.shared("action_verbalize_variables_read")
        }
    }

    companion object {
        /** In the tools a variable reads, any tool: a reference it reads through may lead to any entry. */
        const val ANY_TOOL = "*"

        /**
         * The fields a formula's name can read: a variable's types, and the instants it subtracts,
         * a day and a time of day kept for FormulaType to refuse.
         */
        internal val FORMULA_LEAF_TYPES = VariableDefinition.VALUE_TYPES + setOf(FieldType.DATETIME, FieldType.DATE, FieldType.TIME)

        /** A name a formula can write: a letter or `_`, then letters, digits, `_`. */
        val NAME = Regex("^[\\p{L}_][\\p{L}\\p{N}_]*$")
    }
}

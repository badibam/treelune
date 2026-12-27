package app.treelune.tools.path

import android.content.Context
import androidx.compose.runtime.Composable
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.CoreFieldUsage
import app.treelune.core.fields.EntryFields
import app.treelune.core.fields.EntryStart
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FixedField
import app.treelune.core.fields.StateField
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.ElementKeys
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.services.ExecutableService
import app.treelune.core.strings.Strings
import app.treelune.core.themes.TagColor
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolOperation
import app.treelune.core.tools.ToolTile
import app.treelune.core.tools.ToolTypeContract
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Path (docs/TOOLS.md, « Path »): where one stands in something that unfolds in pieces.
 * Its config is a grammar — kinds of stage, their fields, states, marks and effects, link types —;
 * its entries are its stages, each of a run, which its own operations alone write (PathService);
 * their states are computed by replaying their moves (PathReplay), never stored, and read by
 * everything that reads entries through its views `stages` and `moves` (PathViews).
 */
object PathToolType : ToolTypeContract {

    private fun s(context: Context) = Strings.`for`(tool = PathRows.TOOLTYPE, context = context)

    override fun getDisplayName(context: Context): String = s(context).tool("display_name")
    override fun getGuideText(context: Context): String = s(context).tool("guide_text")
    override fun getGuideScreen(context: Context): String = s(context).tool("guide_screen")
    override fun getUsage(context: Context): String = s(context).tool("usage")
    override fun getAIDetail(context: Context): String = s(context).tool("ai_detail")
    override fun getFamily() = app.treelune.core.tools.ToolFamily.PRACTICE

    override fun getDefaultTileSize(): app.treelune.core.look.TileSize = app.treelune.core.look.TileSize.of(4, 4)
    /** Its run's name and status, where they cost its drawing no room. */
    override val tileSummary get() = app.treelune.core.tools.TileSummary.BODY_FIRST

    override fun getItemSpec(): app.treelune.core.look.ItemSpec? = null
    override fun getDefaultShowFieldLabels(): Boolean = true
    override fun getDefaultIconName(): String = "route"
    override fun getSuggestedIcons(): List<String> = listOf("route", "milestone", "footprints", "mountain", "trophy", "list-checks")

    /** Its fields are its kinds', declared in its grammar: none of the user's beside them. */
    override fun takesUserFields(): Boolean = false

    override fun views(): List<app.treelune.core.views.ToolView> = listOf(PathViews.Stages, PathViews.Moves)

    // -----------------------------------------------------------------------------------------
    // The grammar
    // -----------------------------------------------------------------------------------------

    private fun field(name: String, label: String, type: FieldType, description: String, config: Map<String, Any>? = null) =
        FieldDefinition(name, label, description, type, false, config)

    private fun short() = mapOf("length" to TextLength.SHORT.name)

    private fun choice(values: List<String>, labels: (String) -> String): Map<String, Any> =
        mapOf("options" to ChoiceSettings.storedOptions(values, values.associateWith(labels), emptyMap()))

    /** A key given from the name at the save, fixed from then on: what stages, rules and links name. */
    private fun key(context: Context, description: String) =
        SettingNode.Field(field("key", s(context).tool("field_key"), FieldType.TEXT, description, short()), systemWritten = true)

    private fun name(context: Context, description: String) =
        SettingNode.Field(field("name", s(context).tool("field_name"), FieldType.TEXT, description, short()), required = true)

    /** A colour of the palette, the theme's neutral without one: a state's or a mark's paint, a link type's arrows. */
    private fun color(context: Context): SettingNode {
        val s = s(context)
        val shared = Strings.`for`(context = context)
        val colors = TagColor.entries.map { it.name }
        return SettingNode.Field(field("color", s.tool("field_color"), FieldType.CHOICE, s.tool("schema_color"), mapOf("options" to ChoiceSettings.storedOptions(
            colors, colors.associateWith { shared.shared("tag_color_${it.lowercase()}") }, TagColor.entries.associate { it.name to it }))))
    }

    /** How a state or a mark shows on a box: a colour of the palette, full or outlined, faded, folded (`paint`). */
    private fun paint(context: Context): SettingNode {
        val s = s(context)
        return SettingNode.Group("paint", s.tool("field_paint"), listOf(
            color(context),
            SettingNode.Field(field("fill", s.tool("field_fill"), FieldType.CHOICE, s.tool("schema_fill"), choice(listOf("outline", "full")) { s.tool("fill_$it") }), default = "outline"),
            SettingNode.Field(field("faded", s.tool("field_faded"), FieldType.BOOLEAN, s.tool("schema_faded"))),
            SettingNode.Field(field("folded", s.tool("field_folded"), FieldType.BOOLEAN, s.tool("schema_folded")))
        ), description = s.tool("schema_paint"))
    }

    /** A rule judged on a stage, `self` reading it (Term.Self). */
    private fun rule(context: Context, name: String, label: String) =
        SettingNode.Condition(name, label, reference = s(context).tool("reference_judged"), emptyPeriod = null)

    /** The states of a kind, in order; [whole], those of the whole, which may close the run. */
    private fun states(context: Context, whole: Boolean): SettingNode.Item.Of {
        val s = s(context)
        val shared = Strings.`for`(context = context)
        return SettingNode.Item.Of(listOf(
            key(context, s.tool("schema_state_key")),
            name(context, s.tool("schema_state_name")),
            paint(context),
            SettingNode.Field(field("manual", s.tool("field_manual"), FieldType.BOOLEAN, s.tool("schema_manual")), help = SettingNode.Help(s.tool("help_manual"))),
            rule(context, "when", s.tool("field_when")),
            SettingNode.Section(s.tool("section_advanced"), listOfNotNull(
                SettingNode.Field(field("record", s.tool("field_record"), FieldType.BOOLEAN, s.tool("schema_record")), help = SettingNode.Help(s.tool("help_record"))),
                rule(context, "note_if", s.tool("field_note_if")),
                SettingNode.Field(field("closes_run", s.tool("field_closes_run"), FieldType.BOOLEAN, s.tool("schema_closes_run")), help = SettingNode.Help(s.tool("help_closes_run"))).takeIf { whole },
                // What the app says when a stage enters it
                SettingNode.Field(field("notify", s.tool("field_notify"), FieldType.BOOLEAN, s.tool("schema_notify"))),
                app.treelune.core.events.EventPoints.node { shared.shared(it) }
            ), folded = true)
        ), description = s.tool("schema_state"))
    }

    /** What a kind holds; [whole], the whole's, whose states may close the run. */
    private fun kind(context: Context, whole: Boolean): List<SettingNode> {
        val s = s(context)
        val shared = Strings.`for`(context = context)
        val definitions = app.treelune.core.fields.settings.FieldTypeSettings.definitionNodes({ shared.shared(it) })
        val states = states(context, whole)
        val marks = SettingNode.ListOf("marks", s.tool("field_marks"), SettingNode.Item.Of(listOf(
            key(context, s.tool("schema_mark_key")),
            name(context, s.tool("schema_mark_name")),
            rule(context, "when", s.tool("field_when")),
            paint(context)
        ), description = s.tool("schema_mark")), summary = listOf("name"), description = s.tool("schema_marks"), help = SettingNode.Help(s.tool("help_marks")))
        val effects = SettingNode.ListOf("effects", s.tool("field_effects"), SettingNode.Item.Of(listOf(
            SettingNode.Field(field("label", s.tool("field_effect_label"), FieldType.TEXT, s.tool("schema_effect_label"), short()), required = true),
            rule(context, "on", s.tool("field_on")),
            SettingNode.Group("set", s.tool("field_set"), listOf(
                SettingNode.Selection("stages", s.tool("field_set_stages"), reference = s.tool("reference_judged"), required = true, ordered = false),
                SettingNode.Field(field("state", s.tool("field_set_state"), FieldType.TEXT, s.tool("schema_set_state"), short()), required = true,
                    keyOf = SettingNode.KeyOf(listOf(PathGrammar.KINDS, "states")))
            ), required = true, description = s.tool("schema_set"))
        ), description = s.tool("schema_effect")), summary = listOf("label"), description = s.tool("schema_effects"), help = SettingNode.Help(s.tool("help_effects")))
        // A readout computed on each stage of the kind, its values read with self: its short form and its gauge
        val readout = SettingNode.Group("readout", s.tool("field_readout"), listOf(
            SettingNode.ListOf(app.treelune.core.readouts.ReadoutSettings.VALUES, shared.shared("readout_values"), SettingNode.Item.Of(listOf(
                SettingNode.Field(field(app.treelune.core.readouts.ReadoutSettings.NAME, shared.shared("readout_value_name"), FieldType.TEXT, shared.shared("readout_schema_value_name"), short()), required = true),
                SettingNode.Term(app.treelune.core.readouts.ReadoutSettings.VALUE, shared.shared("readout_value_term"),
                    setOf(app.treelune.core.terms.Term.Kind.CONSTANT, app.treelune.core.terms.Term.Kind.VARIABLE, app.treelune.core.terms.Term.Kind.READING, app.treelune.core.terms.Term.Kind.SELF),
                    s.tool("reference_judged"), shared.shared("readout_empty_period"), required = true)
            ), description = shared.shared("readout_schema_value")), summary = listOf(app.treelune.core.readouts.ReadoutSettings.NAME), description = shared.shared("readout_schema_values")),
            SettingNode.Field(field(app.treelune.core.readouts.ReadoutSettings.CORE, shared.shared("readout_core"), FieldType.TEXT, s.tool("schema_readout_core"), short())),
            SettingNode.Field(field(app.treelune.core.readouts.ReadoutSettings.GAUGE, shared.shared("readout_gauge"), FieldType.TEXT, shared.shared("readout_schema_gauge"), short()))
        ), description = s.tool("schema_readout"))
        return listOf(
            key(context, s.tool("schema_kind_key")),
            name(context, s.tool("schema_kind_name")),
            SettingNode.Field(field("icon", s.tool("field_icon"), FieldType.TEXT, s.tool("schema_icon"), short()), icon = true),
            SettingNode.Field(field(app.treelune.core.drawing.diagram.DiagramIconSize.SETTING, shared.shared("diagram_icon_size"), FieldType.CHOICE, s.tool("schema_icon_size"),
                choice(app.treelune.core.drawing.diagram.DiagramIconSize.entries.map { it.key }) { shared.shared("diagram_icon_size_$it") }), default = app.treelune.core.drawing.diagram.DiagramIconSize.DEFAULT.key),
            SettingNode.Field(field(Kind.SHOW_STATE, s.tool("field_show_state"), FieldType.BOOLEAN, s.tool("schema_show_state"))),
            SettingNode.ListOf("contains", s.tool("field_contains"), SettingNode.Item.Value(field("contains", s.tool("field_contains"), FieldType.TEXT, s.tool("schema_contains"), short()),
                keyOf = SettingNode.KeyOf(listOf(PathGrammar.KINDS), without = PathGrammar.ROOT_KIND)), distinct = true, description = s.tool("schema_contains"), help = SettingNode.Help(s.tool("help_contains"))),
            SettingNode.ListOf("states", s.tool("field_states"), states, summary = listOf("name"), description = s.tool("schema_states"), help = SettingNode.Help(s.tool("help_states"))),
            SettingNode.Field(field(PathGrammar.DEFAULT_STATE, s.tool("field_default_state"), FieldType.TEXT, s.tool("schema_default_state"), short()),
                keyOf = SettingNode.KeyOf(listOf("states"), beside = true), help = SettingNode.Help(s.tool("help_default_state"))),
            SettingNode.ListOf("plan_fields", s.tool("field_plan_fields"), SettingNode.Item.Of(definitions), fieldDefinitions = true,
                summary = listOf("display_name", "type"), description = s.tool("schema_plan_fields"), help = SettingNode.Help(s.tool("help_plan_fields"))),
            SettingNode.ListOf("fill_fields", s.tool("field_fill_fields"), SettingNode.Item.Of(definitions), fieldDefinitions = true,
                summary = listOf("display_name", "type"), description = s.tool("schema_fill_fields"), help = SettingNode.Help(s.tool("help_fill_fields"))),
            SettingNode.Section(s.tool("section_advanced"), listOf(
                marks, effects, readout,
                SettingNode.Field(field("layout", s.tool("field_layout"), FieldType.CHOICE, s.tool("schema_layout"), choice(listOf("graph", "parts")) { s.tool("layout_$it") }), default = "graph")
            ), folded = true)
        )
    }

    /**
     * On screen, pages (docs/TOOLS.md, « Path », G): the whole, the kinds of
     * stage, the link types, the runs. The whole is stored as a kind, named by `root_kind`.
     */
    override fun getConfigSettings(context: Context): List<SettingNode> {
        val s = s(context)
        val shared = Strings.`for`(context = context)
        return listOf(
            SettingNode.Section(s.tool("section_whole"), emptyList(), element = SettingNode.Element(PathGrammar.KINDS, PathGrammar.ROOT_KIND, kind(context, whole = true))),
            SettingNode.Section(s.tool("section_kinds"), listOf(
                SettingNode.ListOf(PathGrammar.KINDS, s.tool("field_kinds"), SettingNode.Item.Of(kind(context, whole = true), description = s.tool("schema_kind"), onScreen = kind(context, whole = false)),
                    required = true, minItems = 1, summary = listOf("name"), description = s.tool("schema_kinds"), hides = PathGrammar.ROOT_KIND),
                SettingNode.Field(field(PathGrammar.ROOT_KIND, s.tool("field_root_kind"), FieldType.TEXT, s.tool("schema_root_kind"), short()), required = true, systemWritten = true)
            ), page = "kinds"),
            SettingNode.Section(s.tool("section_links"), listOf(
                SettingNode.ListOf(PathGrammar.LINK_TYPES, s.tool("field_link_types"), SettingNode.Item.Of(listOf(
                    key(context, s.tool("schema_link_type_key")),
                    name(context, s.tool("schema_link_type_name")),
                    SettingNode.Field(field("stroke", s.tool("field_stroke"), FieldType.CHOICE, s.tool("schema_stroke"), choice(app.treelune.core.drawing.diagram.DiagramLine.entries.map { it.key }) { s.tool("stroke_$it") }), default = app.treelune.core.drawing.diagram.DiagramLine.NORMAL.key),
                    color(context)
                ), description = s.tool("schema_link_type")), summary = listOf("name"), description = s.tool("schema_link_types"))
            ), page = "links"),
            SettingNode.Section(s.tool("section_runs"), listOf(
                SettingNode.Field(field(PathGrammar.OPENS, s.tool("field_opens"), FieldType.CHOICE, s.tool("schema_opens"),
                    choice(Opens.entries.map { it.key }) { s.tool("opens_$it") }), default = Opens.MANUAL.key, help = SettingNode.Help(s.tool("help_opens"))),
                SettingNode.Section(s.tool("section_scheduled"), listOf(
                    app.treelune.core.fields.settings.ScheduleSettings.group(s.tool("field_schedule"), shared::shared)
                ), shownWith = SettingNode.ShownWith(PathGrammar.OPENS, Opens.SCHEDULED.key)),
                SettingNode.Field(field(PathGrammar.NEXT_PLAN, s.tool("field_next_plan"), FieldType.CHOICE, s.tool("schema_next_plan"),
                    choice(NextPlan.entries.map { it.key }) { s.tool("next_plan_$it") }), default = NextPlan.COPY.key),
                SettingNode.Field(field(PathGrammar.LASTS, s.tool("field_lasts"), FieldType.DURATION, s.tool("schema_lasts"))),
                SettingNode.Field(field(PathGrammar.CONFIRM, s.tool("field_confirm"), FieldType.BOOLEAN, s.tool("schema_confirm")), help = SettingNode.Help(s.tool("help_confirm"))),
                SettingNode.Field(field(PathGrammar.NOTIFY_VALIDATION, s.tool("field_notify_validation"), FieldType.BOOLEAN, s.tool("schema_notify_validation")))
            ), page = "runs")
        )
    }

    /** A new Path: the whole, called « Run », holding one kind, « Brick », noted done or to do by hand, to do by default. */
    override fun newConfig(defaults: JSONObject, context: Context): JSONObject {
        val s = s(context)
        return JSONObject(defaults.toString())
            .put(PathGrammar.ROOT_KIND, "run")
            .put(PathGrammar.KINDS, JSONArray()
                .put(JSONObject().put("key", "run").put("name", s.tool("new_whole")).put("contains", JSONArray().put("brick")))
                .put(JSONObject().put("key", "brick").put("name", s.tool("new_kind")).put(PathGrammar.DEFAULT_STATE, "todo").put("states", JSONArray()
                    .put(JSONObject().put("key", "done").put("name", s.tool("new_state")).put("manual", true)
                        .put("paint", JSONObject().put("color", TagColor.GREEN.name).put("fill", "full")))
                    .put(JSONObject().put("key", "todo").put("name", s.tool("new_state_todo")).put("manual", true)))))
    }

    /** The lists whose elements others designate, each with its own keys. */
    private fun keyed(config: JSONObject): List<List<JSONObject>> {
        val kinds = ElementKeys.objects(config.optJSONArray(PathGrammar.KINDS))
        return listOf(kinds, ElementKeys.objects(config.optJSONArray(PathGrammar.LINK_TYPES))) +
            kinds.flatMap { listOf(ElementKeys.objects(it.optJSONArray("states")), ElementKeys.objects(it.optJSONArray("marks"))) }
    }

    /** A kind, a state, a mark or a link type designated somewhere keeps the key it was designated by. */
    override fun settledDraft(config: JSONObject): JSONObject {
        val settled = JSONObject(config.toString())
        val designated = designations(settled)
        keyed(settled).forEach { elements ->
            val named = ElementKeys.named(elements)
            elements.forEachIndexed { i, element ->
                val key = named[i].optString("key")
                if (element.optString("key").isEmpty() && element.optString("name").isNotBlank() && key in designated) element.put("key", key)
            }
        }
        return settled
    }

    /** Every text of [json] that may be a key: all but what is written to be read. */
    private fun designations(json: Any?): Set<String> = when (json) {
        is JSONObject -> json.keys().asSequence().filter { it !in READ }.flatMap { designations(json.opt(it)) }.toSet()
        is JSONArray -> (0 until json.length()).flatMap { designations(json.opt(it)) }.toSet()
        is String -> setOf(json)
        else -> emptySet()
    }

    private val READ = setOf("key", "name", "label", "display_name", "description", "icon", "icon_name")

    /**
     * Kinds, states, marks and link types get their keys from their names, fixed from then on;
     * a kind's field written without its `name` gets one from its label, as the core names the
     * user's fields (FieldNameGenerator), which it does only for the lists at a config's first
     * level: unique among the kind's plan and fill fields, never a key `self` reads.
     */
    override fun completeConfig(config: JSONObject, previous: JSONObject?): JSONObject {
        val completed = JSONObject(config.toString())
        keyed(completed).forEach { ElementKeys.complete(it) }
        for (kind in ElementKeys.objects(completed.optJSONArray(PathGrammar.KINDS))) {
            val fields = listOf("plan_fields", "fill_fields").flatMap { ElementKeys.objects(kind.optJSONArray(it)) }
            val taken = (fields.map { it.optString("name") }.filter { it.isNotEmpty() } + PathSelf.RESERVED).toMutableList()
            fields.filter { it.optString("name").isEmpty() && it.optString("display_name").isNotBlank() }.forEach { field ->
                field.put("name", app.treelune.core.fields.FieldNameGenerator.generateName(field.getString("display_name"), taken).also { taken.add(it) })
            }
        }
        return completed
    }

    override suspend fun refuseConfig(config: JSONObject, toolId: String?, context: Context): String? =
        PathCheck.refuse(config) { s(context).tool(it) } ?: toolId?.let {
            app.treelune.core.views.ReadLoops.refusal(context, app.treelune.core.views.ReadLoops.Computed(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, it),
                config.optString("name"), viewReads(config), s(context)) ?: refuseLoops(context, it, config) ?: PathChange.refuse(context, it, config)
        }

    /**
     * What its views' rows are computed from: the rules a replay judges — a state's `when`, a
     * mark's, an effect's `on` and the stages it sets. Not a `record` state's, which the judge
     * alone judges and writes as a move, nor `note_if`, judged when a state is noted.
     */
    override fun viewReads(config: JSONObject): Set<app.treelune.core.views.ReadLoops.Computed> = PathGrammar.fromJson(config).kinds.flatMap { kind ->
        kind.states.filterNot { it.record }.mapNotNull { it.whenRule } + kind.marks.map { it.whenRule } + kind.effects.flatMap { listOf(it.on, it.setFilters) }
    }.flatMap { app.treelune.core.views.ReadLoops.readBy(it) }
        // Its own views, read in the replay under way
        .filterNot { it.id == app.treelune.core.terms.Term.SELF_TOOL }.toSet()

    override suspend fun configConsequences(toolId: String, before: JSONObject, after: JSONObject, context: Context): List<String> =
        PathChange.consequences(context, toolId, before, after)

    /**
     * Why [config] cannot be the grammar of the Path [toolId] as its open runs stand: a rule that
     * comes to read a link type whose links already loop there, the loop named. A closed run is
     * computed no more, its loops harmless.
     */
    private suspend fun refuseLoops(context: Context, toolId: String, config: JSONObject): String? {
        val grammar = PathGrammar.fromJson(config)
        val read = PathOrder.linkTypesRead(grammar)
        if (read.isEmpty()) return null
        val path = PathRead.of(context, toolId, config)
        for (root in (path.runs() + path.prepared()).filter { !path.isDone(it) }) {
            val loop = PathOrder.of(path.stages.filter { it.run == root.id }, read) as? PathOrder.Result.Loop ?: continue
            val types = read.filter { type -> loop.stages.any { stage -> stage.links.any { it.type == type && loop.stages.any { o -> o.id == it.from } } } }
            val names = types.map { type -> grammar.linkTypes.firstOrNull { it.key == type }?.name ?: type }
            return s(context).tool("path_check_loop").format(names.joinToString(", "), loop.stages.joinToString(", ") { it.name })
        }
        return null
    }

    override fun conditionSources(base: app.treelune.core.conditions.ConfigConditions.Sources, config: JSONObject, context: Context): app.treelune.core.conditions.ConfigConditions.Sources =
        PathConditionSources(base, completeConfig(config, null)) { s(context).tool(it) }

    // -----------------------------------------------------------------------------------------
    // The stages
    // -----------------------------------------------------------------------------------------

    /**
     * A stage: its name; its kind's fields in `data` (those of every kind declared, each stage
     * holding its own kind's alone); in `state`, what the Path's operations write.
     */
    override fun getEntryFields(config: JSONObject, context: Context): EntryFields {
        val s = s(context)
        val grammar = PathGrammar.fromJson(config)
        val fields = grammar.kinds.flatMap { it.fields }.distinctBy { it.name }
        return EntryFields(
            name = CoreFieldUsage.REQUIRED,
            timestamp = CoreFieldUsage.ABSENT,
            data = fields.map { FixedField(it) },
            state = listOf(
                StateField(field(PathStages.KIND, s.tool("field_stage_kind"), FieldType.TEXT, s.tool("schema_stage_kind"), short()), filterable = true),
                StateField(field(PathStages.PARENT, s.tool("field_stage_parent"), FieldType.TEXT, s.tool("schema_stage_parent"), short()), filterable = true),
                StateField(field(PathStages.POSITION, s.tool("field_stage_position"), FieldType.NUMERIC, s.tool("schema_stage_position"), mapOf("decimals" to 0)), filterable = false, sortable = true),
                StateField(field(PathStages.ICON, s.tool("param_icon"), FieldType.TEXT, s.tool("schema_param_icon"), short()), filterable = false),
                StateField(field(PathStages.LINKS, s.tool("field_stage_links"), FieldType.TEXT, s.tool("schema_stage_links")), filterable = false, schema = PathStages.LINKS_SCHEMA),
                StateField(field(PathStages.MOVES, s.tool("field_stage_moves"), FieldType.TEXT, s.tool("schema_stage_moves")), filterable = false, schema = PathStages.MOVES_SCHEMA),
                StateField(field(PathStages.FINAL_STATE, s.tool("field_stage_final_state"), FieldType.TEXT, s.tool("schema_stage_final_state"), short()), filterable = true),
                StateField(field(PathStages.PLANNED_END, s.tool("field_stage_planned_end"), FieldType.DATETIME, s.tool("schema_stage_planned_end")), filterable = true),
                StateField(field(PathStages.AWAITING, s.tool("field_stage_awaiting"), FieldType.DATETIME, s.tool("schema_stage_awaiting")), filterable = true),
                StateField(field(PathStages.FROZEN, s.tool("field_stage_frozen"), FieldType.BOOLEAN, s.tool("schema_stage_frozen")), filterable = false),
                StateField(field(PathStages.GRAMMAR, s.tool("field_stage_grammar"), FieldType.TEXT, s.tool("schema_stage_grammar")), filterable = false, schema = PathStages.GRAMMAR_SCHEMA),
                StateField(field(PathStages.MISSED, s.tool("field_stage_missed"), FieldType.DATETIME, s.tool("schema_stage_missed")), filterable = false, bookkeeping = true),
                StateField(field(PathStages.TOLD, s.tool("field_stage_told"), FieldType.TEXT, s.tool("schema_stage_told"), short()), filterable = false, bookkeeping = true),
                StateField(field(PathStages.HELD, s.tool("field_stage_held"), FieldType.TEXT, s.tool("schema_stage_held")), filterable = false, schema = PathStages.HELD_SCHEMA, bookkeeping = true)
            ),
            // Written by the Path's operations alone, the plan holding together
            start = EntryStart(emptyList(), refusal = s.tool("start_refused"), withStatus = false)
        )
    }

    /** A stage of a run done keeps the values and the states it was frozen with, shown with the config its run keeps. */
    override fun keepsItsPast(entry: ToolDataEntity, context: Context): Boolean =
        entry.state?.takeIf { it.isNotBlank() }?.let { JSONObject(it).optBoolean(PathStages.FROZEN, false) } == true

    override fun getEntryMeanings(context: Context): app.treelune.core.fields.EntryMeanings {
        val s = s(context)
        return app.treelune.core.fields.EntryMeanings(name = s.tool("entry_name"), data = s.tool("entry_data"), state = s.tool("entry_state"))
    }

    /** A stage holding others is deleted with them, by the Path's delete. */
    override suspend fun refuseDelete(entry: ToolDataEntity, entries: suspend () -> List<ToolDataEntity>, context: Context): String? {
        val holds = entries().any { other -> other.state?.let { JSONObject(it).optString(PathStages.PARENT) } == entry.id }
        return if (holds) s(context).tool("error_delete_content").format(entry.name ?: "") else null
    }

    override fun getOperations(context: Context): List<ToolOperation> {
        val s = s(context)
        fun text(name: String, required: Boolean = false) = SettingNode.Field(field(name, s.tool("param_$name"), FieldType.TEXT, s.tool("schema_param_$name"), short()), required = required)
        val stage = text("stage", required = true)
        // A stage's own icon, in place of its kind's
        val icon = SettingNode.Field(field("icon", s.tool("param_icon"), FieldType.TEXT, s.tool("schema_param_icon"), short()), icon = true)
        // A stage's fields, the values of its kind's plan_fields, checked by the service against its kind
        val fields = SettingNode.FieldValues("fields", s.tool("param_fields"), "plan_fields", s.tool("schema_param_fields"))
        fun links(from: String) = SettingNode.ListOf("links", s.tool("param_links"), SettingNode.Item.Of(listOf(
            SettingNode.Field(field("from", s.tool("param_link_from"), FieldType.TEXT, s.tool(from), short()), required = true),
            SettingNode.Field(field("type", s.tool("param_link_type"), FieldType.TEXT, s.tool("schema_param_link_type"), short()), required = true)
        ), description = s.tool("schema_param_link")), summary = listOf("from"), description = s.tool("schema_param_links"))
        val linksTo = SettingNode.ListOf("links_to", s.tool("param_links_to"), SettingNode.Item.Of(listOf(
            SettingNode.Field(field("to", s.tool("param_link_to"), FieldType.TEXT, s.tool("schema_param_link_to"), short()), required = true),
            SettingNode.Field(field("type", s.tool("param_link_type"), FieldType.TEXT, s.tool("schema_param_link_type"), short()), required = true)
        ), description = s.tool("schema_param_link_leaving")), summary = listOf("to"), description = s.tool("schema_param_links_to"))
        // The plan sent flat, each stage going into the stage of the send its `under` names
        val planned = SettingNode.ListOf("stages", s.tool("param_stages"), SettingNode.Item.Of(listOf(
            text("key"), text("under"), text("kind", required = true), text("name", required = true), icon, fields, links("schema_param_plan_link_from")
        ), description = s.tool("schema_param_stage_planned")), required = true, minItems = 1, summary = listOf("name"), description = s.tool("schema_param_stages"))
        return listOf(
            ToolOperation("write_plan", s.tool("operation_write_plan"), listOf(text("parent"), planned)),
            ToolOperation("update_stage", s.tool("operation_update_stage"), listOf(stage, text("name"), icon, fields, links("schema_param_stage_link_from"), linksTo)),
            ToolOperation("move_stage", s.tool("operation_move_stage"), listOf(stage, text("parent"),
                SettingNode.Field(field("position", s.tool("param_position"), FieldType.NUMERIC, s.tool("schema_param_position"), mapOf("decimals" to 0))))),
            ToolOperation("delete_stage", s.tool("operation_delete_stage"), listOf(stage)),
            ToolOperation("note", s.tool("operation_note"), listOf(stage, text("state", required = true), text("note"))),
            ToolOperation("prepare", s.tool("operation_prepare"), listOf(text("name"), text("copy"))),
            ToolOperation("start", s.tool("operation_start"), listOf(text("run"))),
            ToolOperation("stop", s.tool("operation_stop"), listOf(text("run"))),
            ToolOperation("validate", s.tool("operation_validate"), listOf(text("run", required = true))),
            ToolOperation("state", s.tool("operation_state"), emptyList())
        )
    }

    /** A run awaiting its validation waits for the user, its root marked (`awaiting`). */
    override fun getWaiting(config: JSONObject): List<JSONObject> =
        listOf(app.treelune.core.conditions.Conditions.onField("state.${PathStages.AWAITING}", "present", null))

    override fun getService(context: Context): ExecutableService = PathService(context)

    /** The judge passes at each tick, a date having perhaps come (PathJudge). */
    override fun getScheduler(): app.treelune.core.tools.ToolScheduler = PathJudge

    /** Its rules read other tools: the judge passes after every step that wrote one. */
    override val hearsWrites: Boolean get() = true

    override suspend fun heard(context: Context, written: Set<String>) = PathJudge.afterWrites(context, written)

    override fun getDatabaseEntities(): List<Class<*>> = listOf(ToolDataEntity::class.java)

    @Composable
    override fun getUsageScreen(toolInstanceId: String, configJson: String, zoneName: String, onNavigateBack: () -> Unit, onLongClick: () -> Unit, openAt: OpenAt?) {
        app.treelune.tools.path.ui.PathScreen(toolInstanceId = toolInstanceId, onNavigateBack = onNavigateBack, onConfigureClick = onLongClick, openAt = openAt)
    }

    /** Its pages (PathParts): the edit of a stage's plan. */
    @Composable
    override fun PartScreen(toolInstanceId: String, configJson: String, part: String, onName: (String) -> Unit, onBack: () -> Unit, onGone: () -> Unit) {
        app.treelune.tools.path.ui.PathParts.editOf(part)?.let { return app.treelune.tools.path.ui.StageEdit(toolInstanceId, it, onName, onBack, onGone) }
        throw IllegalArgumentException("No page '$part' in a Path")
    }

    @Composable
    override fun rememberTile(tool: ToolInstance, open: (OpenAt) -> Unit): ToolTile = app.treelune.tools.path.ui.rememberPathTile(tool)
}

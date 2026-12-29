package app.treelune.core.tools

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.room.migration.Migration
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.services.ExecutableService
import app.treelune.core.validation.ValidationResult
import app.treelune.core.validation.SchemaProvider
import org.json.JSONObject

/**
 * Contract for tool type implementations
 * Defines the mandatory static metadata that each tool type must provide
 * Includes data migration capabilities for autonomous data upgrades
 */
interface ToolTypeContract {

    /**
     * Human-readable display name for this tool type
     * @param context Android context for string resource access
     */
    fun getDisplayName(context: Context): String

    /**
     * The subtitle of a tool's page, under its name: the type of the thing, as every page of a
     * brick says it (a Task's, a routine's, a tool's config), then the tool's description when
     * it has one — "Tracking · One touch per glass".
     */
    fun pageSubtitle(context: Context, description: String?): String =
        listOfNotNull(getDisplayName(context), description?.takeIf { it.isNotBlank() }).joinToString(" · ")

    /**
     * What this tool type is for, what it already does on its own and what it is not for: one
     * text, read by the AI in its prompt (always in English).
     * @param context Android context for string resource access
     */
    fun getUsage(context: Context): String

    /** What only the AI needs besides the usage, written after it in the prompt; none for most types. */
    fun getAIDetail(context: Context): String? = null

    /**
     * The Guide's chapter on this type, in the Guide's markup (Markup): what it is for, when to
     * take another one, where to see it in the demo (docs/GUIDE.md, « The manual »). Its settings
     * explain themselves on its config's screen (SettingNode.Help).
     */
    fun getGuideText(context: Context): String

    /** What the user touches on its screen and its tile, read by the AI in its prompt; none for a type that has nothing to say. */
    fun getGuideScreen(context: Context): String? = null

    /** The family this type's tile stands in, in the add menu of a zone's section. */
    fun getFamily(): ToolFamily

    /** The size a new tool of this type's tile takes in its zone. */
    fun getDefaultTileSize(): app.treelune.core.look.TileSize

    /**
     * What the elements its tile's body lists accept, width and lines, and their defaults
     * (docs/TOOLS.md « User interface »); null for a type whose body is one drawing (a Chart).
     */
    fun getItemSpec(): app.treelune.core.look.ItemSpec?

    /** What the type calls what its tile shows, in its config: a Tracking's body is its shortcuts; null, the app's words. */
    fun getTileWords(context: Context): app.treelune.core.look.TileWords? = null

    /**
     * Whether the user's fields show their names beside their values, until the tool's config
     * says otherwise (show_field_labels): where values speak for themselves, a list item's, no.
     */
    fun getDefaultShowFieldLabels(): Boolean
    
    // Schema Provider Implementation
    // SchemaProvider methods are inherited from SchemaProvider interface
    
    
    
    /**
     * Default icon for this tool type, a Lucide name: given to a tool created without one.
     */
    fun getDefaultIconName(): String
    
    /**
     * Suggested icon names for this tool type (shown first in icon selector)
     * @return List of icon IDs that make sense for this tool type
     */
    fun getSuggestedIcons(): List<String> = emptyList()
    
    /**
     * Create service instance for this tool type
     * Returns null if this tool type doesn't have an associated service
     * @param context Android context for service creation
     */
    fun getService(context: Context): ExecutableService?
    
    /**
     * Get database entities for this tool type
     * Used for Room database setup via discovery
     * @return List of entity classes for this tool type
     */
    fun getDatabaseEntities(): List<Class<*>>
    
    /**
     * Usage screen for this tool type
     * @param toolInstanceId ID of the tool instance
     * @param configJson Configuration JSON of the tool instance
     * @param onNavigateBack Called when user wants to navigate back
     * @param onLongClick Called when user long-clicks for configuration access
     * @param openAt What to open at once (OpenAt): an entry touched on the tile or
     *   named by a notification, or a new one; null for the screen alone, where what waits shows
     */
    @Composable
    fun getUsageScreen(
        toolInstanceId: String,
        configJson: String,
        zoneName: String,
        onNavigateBack: () -> Unit,
        onLongClick: () -> Unit,
        openAt: OpenAt?
    )

    /**
     * A page inside the tool (Place.ToolPart), which its screens open by LocalToolParts with [part],
     * a name of its own making (a Path's stage, its plan). It names itself for the breadcrumb by
     * [onName]; [onGone] takes it off the stack when what it shows is gone (a stage deleted).
     * A tool type that opens none has none.
     */
    @Composable
    fun PartScreen(toolInstanceId: String, configJson: String, part: String, onName: (String) -> Unit, onBack: () -> Unit, onGone: () -> Unit): Unit =
        throw IllegalStateException("${this::class.simpleName} has no page inside it: '$part'")

    /**
     * The gesture a new tile's button plays (TileOffer), one of its closed list whatever its config
     * ([holdsGesture]); null for a type without gestures ([gestures]), whose tile takes no button.
     */
    val tileButton: String? get() = null

    /**
     * Whether its tile has a short value (ToolTile.Value, docs/TOOLS.md « Tiles »): none by
     * default, and « the value » is then not offered.
     */
    val tileValue: Boolean get() = false

    /** Whether its short value counts what waits: its icon then loses its waiting mark beside it, the same thing not read twice. */
    val tileValueWaits: Boolean get() = false

    /**
     * The gestures a piece of it may show (docs/BRICKS.md, « Gesture »), as [config] makes them,
     * each doing something different: none by default. A type with gestures has a [tileButton],
     * and its tile plays them (ToolTile.Gesture).
     */
    fun gestures(config: JSONObject, context: Context): List<app.treelune.core.gestures.Gesture> = emptyList()

    /**
     * The gesture a piece of it receives when it starts to show one, written then and never
     * computed at drawing: the first of [gestures] by default. The first of [gestures] is also
     * the one its own tile in a section shows, which has no piece to hold a choice.
     */
    fun defaultGesture(config: JSONObject, context: Context): app.treelune.core.gestures.Gesture? = gestures(config, context).firstOrNull()

    /**
     * Whether [name] is one of its gestures' closed list, which a piece may store: none by
     * default. Wider than [gestures] when what it offers comes and goes with its config.
     */
    fun holdsGesture(config: JSONObject, name: String): Boolean = false

    /**
     * The button the gesture [name] shows now outside the app's screens, on a widget (docs/UI.md,
     * « Widgets »), which may follow a state (a stopwatch running shown as « stop »); the one it
     * declares by default, null for a name it does not offer now.
     */
    suspend fun gestureNow(tool: app.treelune.core.database.entities.ToolInstance, name: String, context: Context): app.treelune.core.ui.ButtonAction? =
        gestures(JSONObject(tool.config_json), context).firstOrNull { it.name == name }?.action

    /**
     * The gesture [name] played outside the app's screens, for one that opens nothing
     * (Gesture.opens false): its work done through the dispatcher, the sentence that says it
     * done returned (« Expresso noted »). A failure throws, its message the one said. A type whose
     * gestures all open something has none.
     */
    suspend fun playAtOnce(tool: app.treelune.core.database.entities.ToolInstance, name: String, context: Context): String =
        throw IllegalStateException("${this::class.simpleName}: the gesture '$name' opens something, it plays on a screen only")

    /**
     * Whether its tile has a summary (ToolTile.Summary), and which of its summary and its body its
     * tile keeps where a row is left for one only (TileLay.lay): its summary (SUMMARY_FIRST), its
     * body (BODY_FIRST, a drawing that says more than a line: a chart, a path), or no summary at
     * all (NONE, a tool whose body says it all, a schema).
     */
    val tileSummary: TileSummary get() = TileSummary.SUMMARY_FIRST

    /**
     * The tile of [tool] (ToolTile): what each of its parts shows, laid by UI.ToolCard as its
     * parts say (TileParts). Every tool type fills every part it offers: there is no tile by default.
     * [open] opens the tool on one of its entries, as this tool type understands opening one
     * (getUsageScreen's openAt): a tile opens an entry it shows when touched, or a new one from
     * a button that writes one.
     *
     * A tile that shows something the tool's entries hold loads it once for both parts and
     * reloads on their change (DataChangeNotifier).
     */
    @Composable
    fun rememberTile(tool: app.treelune.core.database.entities.ToolInstance, open: (OpenAt) -> Unit): ToolTile

    /**
     * What this tool type offers at the head of its config's root page, beyond settings: actions
     * on the config being edited (a schema's Mermaid import). [onChange] changes that draft, which
     * the form saves or leaves like any other change. Nothing by default.
     */
    @Composable
    fun ConfigTools(config: JSONObject, onChange: (JSONObject) -> Unit) {}

    /**
     * The fields of this tool type's entries, for a tool instance whose config is [config]:
     * how it uses name and timestamp, its fixed fields in data, and the fields of their state.
     * The user's fields come from the config's extra_fields and are not declared here.
     *
     * The data schema of the entries is generated from it (BaseSchemas.getEntrySchema), so a
     * tool type never writes that schema by hand.
     */
    fun getEntryFields(config: JSONObject, context: Context): app.treelune.core.fields.EntryFields

    /**
     * What each common part of an entry is in this type (EntryMeanings), whatever the config: the
     * first level of the entry, which the AI reads with the type's config schema and with a
     * tool's entries schema (EntryDescription). A part left null keeps the core's text.
     */
    fun getEntryMeanings(context: Context): app.treelune.core.fields.EntryMeanings = app.treelune.core.fields.EntryMeanings()

    /**
     * The settings of this tool type's config, beside the ones every tool has
     * (ToolConfigSettings): the config's schema and checking are generated from them.
     */
    fun getConfigSettings(context: Context): List<app.treelune.core.fields.settings.SettingNode>

    /**
     * What the user's fields are called in the config's form, where the type has a word of its
     * own for them (a questionnaire's questions); null, the app's « Extra fields ».
     */
    fun getUserFieldsLabel(context: Context): String? = null

    /**
     * The settings the tool type adds to each of its user's fields, stored in the field's element
     * of `extra_fields` beside its definition and shown on its page: a questionnaire's question's
     * condition. Only the tool type reads them; none by default.
     */
    fun userFieldNodes(context: Context): List<app.treelune.core.fields.settings.SettingNode> = emptyList()

    /**
     * The operations this tool type's service runs on its entries beside the generic writes
     * (ToolOperation). The AI receives them with a tool's entries schema and calls them with
     * TOOL_OPERATION; a type that declares none offers only the generic writes.
     */
    fun getOperations(context: Context): List<ToolOperation> = emptyList()

    /**
     * [config] once [added] have joined the options of the CHOICE field [field] this tool type
     * declares in data, for a field whose vocabulary is open. Only a tool type that declares an
     * open CHOICE in data keeps its options in its config and answers; the service asks no other.
     */
    fun configWithOptionsAdded(config: JSONObject, field: String, added: List<String>): JSONObject =
        throw IllegalStateException("${this::class.simpleName} declares no open choice in data")

    /**
     * Keep a rule that spans the entries of one tool instance, such as a manual order.
     *
     * ToolDataService calls it on every create, update and delete of an entry of this tool type,
     * whoever the caller — screen or AI — and stores its answer in the same transaction as the write.
     *
     * @param entries Every entry of the tool instance as it will stand once the write is done,
     *        read only when called: a tool type with no such rule never pays for reading them
     * @param writtenId The entry just created or updated; null after a delete
     * @return The entries whose content must change, the written one included if it must;
     *         empty when the rule already holds
     */
    suspend fun settleEntries(entries: suspend () -> List<ToolDataEntity>, writtenId: String?): List<ToolDataEntity> = emptyList()

    /**
     * The entries [config] removes among those recorded ([entries]), beyond what its fields
     * lose, in groups that each say why: a list set to remove what is checked removes the items
     * already checked; a calendar whose series changes its schedule, the occurrences to come, to
     * be made again. They join the entries a config change deletes
     * (ToolInstanceService.planMigration), so nothing goes before the user or the AI agrees to it
     * (confirm_migration), told each group's reason.
     *
     * @param previous The config as stored, before the change
     */
    fun entriesRemovedByConfig(previous: JSONObject, config: JSONObject, entries: List<ToolDataEntity>, context: Context): List<RemovedByConfig> = emptyList()

    /**
     * The entries whose content [config] changes, beyond what its fields do to them, written with
     * the config in one transaction (ToolInstanceService.planMigration): a calendar's series hands
     * its new duration to the occurrences to come that still had the former one. Nothing is lost
     * by such a change, which asks for no agreement; one that loses something is a removal.
     *
     * @param previous The config as stored, before the change
     * @param entries The entries as the change of fields leaves them, those it removes left out
     * @return The entries changed, each whole; empty when the config changes none
     */
    fun entriesUpdatedByConfig(previous: JSONObject, config: JSONObject, entries: List<ToolDataEntity>, context: Context): List<ToolDataEntity> = emptyList()

    /**
     * [config] completed with what only this tool type writes, on every create and update of an
     * instance, before it is checked: a Session gives each new program its id, fixed from then on.
     *
     * @param previous The config as stored, null on a create
     */
    fun completeConfig(config: JSONObject, previous: JSONObject?): JSONObject = config

    /**
     * The values a tool of this type gives, beside the entry concerned, to the event it emits where
     * it tells the user something (EventPoints): an experiment's draw, its label and its number.
     * The event chosen declares those it carries. None by default.
     */
    fun eventValues(context: Context): List<app.treelune.core.events.EventPoints.Given> = emptyList()

    /**
     * What waits for the user among an instance's entries (the waiting, docs/BRICKS.md): the
     * conditions an entry passes when it does (Conditions.onField), a questionnaire to fill, an
     * attempt to validate. The core counts them on the instance's tile and its zone's; none,
     * nothing ever waits.
     */
    fun getWaiting(config: JSONObject): List<JSONObject> = emptyList()

    /**
     * How many things wait for the user in [tool], for a tool type that counts them itself rather
     * than by conditions on its entries (getWaiting), what waits not being one entry: a Study tool's
     * cards due today, each the last review of its card, due by the day. Null for a tool type that
     * does not count so; asked only when getWaiting gives no condition. Nothing it counts is an
     * entry to open: the tile and the notification open the tool alone.
     *
     * @throws IllegalStateException when the count cannot be read, which the core logs and leaves out
     */
    suspend fun countWaiting(tool: app.treelune.core.database.entities.ToolInstance, context: Context): Int? = null

    /**
     * Why an entry of a tool of [config] holding [data] and [state] may not be stored, beyond what
     * each field says on its own, or null when it may: a calendar's whole-day event has days, not
     * a duration; a statistics question names data its tool follows.
     * ToolDataService asks it on every create and update, the entry as it will be stored.
     */
    suspend fun refuseEntry(config: JSONObject, data: Map<String, Any?>, state: Map<String, Any?>, context: Context): String? = null

    /**
     * Why [before] may not become [after] in a tool of [config], though [after] could be stored on
     * its own, or null when it may: an experiment whose draws have begun keeps what it compares, a
     * questionnaire is not filled without its mandatory answers. [before] is null for a new entry.
     * ToolDataService asks it on every create and update, whoever the caller.
     */
    suspend fun refuseChange(config: JSONObject, before: ToolDataEntity?, after: ToolDataEntity, context: Context): String? = null

    /**
     * [entry] completed with what only this tool type writes, before it is checked and stored,
     * whoever writes it: the ids of a new question's parts, and what a change takes from its
     * journal (a question gone, its answers). [before] is the entry as stored, null for a new one.
     */
    fun completeEntry(entry: ToolDataEntity, before: ToolDataEntity?): ToolDataEntity = entry

    /**
     * Why the AI, a routine or an outside client may not write the user's fields [given] (their
     * values as sent, null clearing one) of an entry of a tool of [config] whose data will be
     * [data], its user's fields [before] the write; null when they may: a session's fields its
     * program does not ask. ToolDataService asks it on their create and update alone.
     */
    fun refuseUserFields(config: JSONObject, data: Map<String, Any?>, before: Map<String, Any?>, given: Map<String, Any?>, context: Context): String? = null

    /**
     * Why [entry] may not be deleted by an ordinary write, though it may change, or null when it
     * may: a calendar's occurrence of a series is removed by its own operation, a deletion making
     * the series give it again. ToolDataService
     * asks it before every delete.
     *
     * @param entries Every entry of the tool instance, [entry] included, read only when called
     */
    suspend fun refuseDelete(entry: ToolDataEntity, entries: suspend () -> List<ToolDataEntity>, context: Context): String? = null

    /**
     * Whether [entry] keeps the values it was judged or made with when the config changes
     * (docs/DATA.md, « Config change »): a change of config leaves it as it is. A Path's run done, which
     * keeps its copy of the config. None by default.
     */
    fun keepsItsPast(entry: ToolDataEntity, context: Context): Boolean = false

    /**
     * Whether a tool of this type keeps entries of its own. One that shows others' (a chart) has
     * none: no fields of the user's in its config, and every write of an entry is refused.
     */
    fun keepsEntries(): Boolean = true

    /**
     * Whether a tool of this type takes fields of the user's in its entries (extra_fields): any
     * tool that keeps entries, but one whose entries the app alone writes from what the user does
     * elsewhere (a Path's stages), where no one would ever enter them.
     */
    fun takesUserFields(): Boolean = keepsEntries()

    /**
     * The option of one of its settings the user's fields serve, where the config decides whether
     * its entries take any (a Study tool writing its questions, not one reading another tool's
     * lines): the form shows them only then, the type refusing them otherwise (refuseConfig).
     */
    fun userFieldsShownWith(): app.treelune.core.fields.settings.SettingNode.ShownWith? = null

    /**
     * Whether a tool of this type offers fields computed on its entries (ComputedFields): one whose
     * screens show them with the user's fields.
     */
    fun showsComputedFields(): Boolean = false

    /**
     * The views a tool of this type computes besides its entries (core/views): rows read as
     * entries, which a selection names by its `view` (a Study tool's cards). None by default.
     */
    fun views(): List<app.treelune.core.views.ToolView> = emptyList()

    /**
     * The things computed that its views' rows are computed from, for a tool whose config is
     * [config] (a Path's rules reading a variable, another Path's bricks): what a loop is found
     * through (ReadLoops). None for views computed from entries alone.
     */
    fun viewReads(config: JSONObject): Set<app.treelune.core.views.ReadLoops.Computed> = emptySet()

    /**
     * The fields of the rows this tool type's config describes, where a setting chooses among
     * them (SettingNode.Field.rowField): a chart's columns, per layer. Null for a config without
     * rows, which then declares no such setting.
     */
    fun getRowFields(): app.treelune.core.fields.settings.RowFields? = null

    /** What a new tool of this type starts from: [defaults], its declared defaults, unless it starts with elements of its own (a Path's kinds). */
    fun newConfig(defaults: JSONObject, context: Context): JSONObject = defaults

    /**
     * [config] as its screen is writing it, after each change: an element of a list that another
     * setting designates (SettingNode.KeyOf) keeps from then on the key it was designated by,
     * whatever its name becomes before the save.
     */
    fun settledDraft(config: JSONObject): JSONObject = config

    /**
     * Where the conditions of [config] read what they name (ConditionCheck, ConditionValues):
     * [base], the app's, unless this tool type's config judges a thing of its own — a Path's
     * stage, read by `self` (Term.Self) — and reads its own views before the tool exists
     * (Term.SELF_TOOL), which only it knows from the config.
     */
    fun conditionSources(base: app.treelune.core.conditions.ConfigConditions.Sources, config: JSONObject, context: Context): app.treelune.core.conditions.ConfigConditions.Sources = base

    /**
     * Why [config] may not be stored, beyond what its schema says, or null when it may: what only
     * reading the app tells, such as a chart's column that none of its sources gives, or what the
     * tool's own entries say against it ([toolId], null at its creation, when it has none).
     * ToolInstanceService asks it on every create and update, whoever the caller, once the schema
     * holds and the config is complete.
     */
    suspend fun refuseConfig(config: JSONObject, toolId: String?, context: Context): String? = null

    /**
     * What replacing [before] by [after] does to the tool [toolId] beyond its fields' own change,
     * one sentence each, for whoever makes it to agree to (docs/DATA.md, « Config change »): a
     * Path's states that change, its runs that can no longer be copied. ToolInstanceService asks
     * it on every update, with the effect on the entries.
     */
    suspend fun configConsequences(toolId: String, before: JSONObject, after: JSONObject, context: Context): List<String> = emptyList()

    /**
     * Get scheduler instance for this tool type.
     *
     * Discovery pattern: CoreScheduler discovers schedulers via ToolTypeManager,
     * tools with scheduling needs return a ToolScheduler instance.
     *
     * @return ToolScheduler instance if this tool requires periodic scheduling, null otherwise
     */
    fun getScheduler(): ToolScheduler? = null

    /**
     * Whether this tool type judges again what others write (a Path, whose rules read other
     * tools): it is then told of every step's writes (heard).
     */
    val hearsWrites: Boolean get() = false

    /**
     * After a step that wrote the entries of the tools [written], once it is done, inside the
     * writer's context (EntryTriggers): what this tool type judges again. Called only when
     * [hearsWrites]; whatever it writes, it writes as the app, out of the writer's step.
     */
    suspend fun heard(context: Context, written: Set<String>) {}
}

/**
 * Entries a tool type's own rule removes when its config changes (entriesRemovedByConfig), and
 * why, in the words the user reads for how many go: « 12 révisions du sens « Français → Anglais »
 * supprimées ». The count is the service's, once the entries its fields already delete are
 * left out.
 */
data class RemovedByConfig(val entries: List<ToolDataEntity>, val reason: (count: Int) -> String)

package app.treelune.core.ai.data

import android.content.Context
import app.treelune.core.ai.database.RoutineEntity
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.ScheduleSettings
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.fields.settings.SettingsSchemaGenerator
import app.treelune.core.strings.Strings
import app.treelune.core.validation.Schema
import app.treelune.core.validation.SchemaCategory
import org.json.JSONObject

/**
 * A routine's settings, declared with the fields (docs/DATA.md): its look (its name, a
 * description, an icon, a colour, a texture, a tile size; Looks), the providers it runs with, its group, whether it is on, how it is used, which of its runs wait for the user,
 * its schedule, and what it does about the runs it missed. Not its zone (its place), its seed session (its message) nor its history.
 *
 * RoutineService checks every write against the schema generated from here, on the settings
 * as they are about to be stored.
 */
object RoutineSettings {

    /** Catch-up choices: missed runs are caught up to a delay, or whatever their delay. */
    const val LIMITED = "limited"
    const val UNLIMITED = "unlimited"

    /**
     * When a run waits for the user to read it (docs/AI.md, « Summary of the run »), stored under
     * "notify_end": every run, a run with a problem (NOTIFY_ON_PROBLEM, RunEnd.problem), none. Its
     * summary is kept whatever the choice.
     */
    const val NOTIFY_ALWAYS = "always"
    const val NOTIFY_ON_PROBLEM = "on_problem"
    const val NOTIFY_NEVER = "never"

    /**
     * How a routine is used, stored under [USAGE] (docs/AI.md, « Routines »): what its schedule and its triggers do, and what it allows besides.
     * - [USAGE_ALONE]: they run it alone; no conversation button.
     * - [USAGE_ALONE_OR_CONVERSATION] (by default): they run it alone; its tile opens a conversation too.
     * - [USAGE_CONVERSATION_OR_ALONE]: they invite to its conversation (RoutineInvitations); it can
     *   still be run alone, by hand, by the AI or by a Task.
     * - [USAGE_CONVERSATION]: they invite to its conversation; a run alone is refused.
     */
    const val USAGE = "usage"
    const val USAGE_ALONE = "alone"
    const val USAGE_ALONE_OR_CONVERSATION = "alone_or_conversation"
    const val USAGE_CONVERSATION_OR_ALONE = "conversation_or_alone"
    const val USAGE_CONVERSATION = "conversation"

    /** Every usage, in the order they are offered. */
    val USAGES = listOf(USAGE_ALONE, USAGE_ALONE_OR_CONVERSATION, USAGE_CONVERSATION_OR_ALONE, USAGE_CONVERSATION)

    /** Whether a routine of [usage] can be run alone: all but the conversation only. */
    fun runsAlone(usage: String): Boolean = usage != USAGE_CONVERSATION

    /** Whether a routine of [usage] opens as a conversation: all but alone only. */
    fun opensAsConversation(usage: String): Boolean = usage != USAGE_ALONE

    /** Whether the schedule and the triggers of a routine of [usage] invite to its conversation rather than run it. */
    fun invites(usage: String): Boolean = usage == USAGE_CONVERSATION || usage == USAGE_CONVERSATION_OR_ALONE

    const val SCHEMA_ID = "routine_settings"

    const val DEFAULT_ICON = "bot"
    val DEFAULT_SIZE = app.treelune.core.look.TileSize.of(4, 2)

    /** Where the icon picker starts for a routine. */
    val SUGGESTED_ICONS = listOf("bot", "sparkles", "repeat", "alarm-clock", "calendar-clock", "sunrise", "moon", "newspaper", "clipboard-check", "brain")

    /**
     * A routine's look (Looks): an icon always, `bot` until one is chosen; its tile among its
     * section's tools, its state and its buttons, its switch and its last runs in its body
     * (RoutineTile).
     */
    val LOOK = app.treelune.core.look.LookSpec(
        nameKey = "name",
        nameLabel = "label_name",
        schemaPrefix = "routine_schema_",
        defaultSize = DEFAULT_SIZE,
        defaultIcon = DEFAULT_ICON,
        suggestedIcons = SUGGESTED_ICONS,
        // Its state for summary, its switch and its last runs for body, its start or its conversation for buttons
        offer = app.treelune.core.look.TileOffer(app.treelune.core.tools.TileSummary.SUMMARY_FIRST, body = true, value = false, button = app.treelune.core.gestures.Gestures.START)
    )

    /** The provider its runs call first (AIProviderConfigEntity.id); absent for the settings' first choice. */
    const val PROVIDER_ID = "provider_id"

    /** The provider that takes a run over when the first does not answer (ProviderFallback); absent for the settings' fallback choice. */
    const val FALLBACK_PROVIDER_ID = "fallback_provider_id"

    /**
     * The identity setting's key. A creation gives it, null for the app's own AI: the screen
     * shows it preselected with the zone's, and an AI, which sees no preselection, says it.
     */
    const val IDENTITY_ID = "identity_id"

    /**
     * Takes the catch-up out of [settings], a routine's or a Task's, when [params] take its schedule
     * out without a word of it: it only says what to do about the runs of a schedule. One given all
     * the same stays, and is refused.
     */
    fun dropCatchUp(params: org.json.JSONObject, settings: org.json.JSONObject) {
        if (params.has("schedule") && params.isNull("schedule") && !params.has("catch_up")) settings.remove("catch_up")
    }

    /**
     * What a scheduled routine does about the runs it missed, stored under "catch_up": the
     * choice is required, with no default -- an hour and several weeks are equally common --, and a
     * limited catch-up says its delay.
     */
    fun catchUpNodes(context: Context): List<SettingNode> {
        val s = Strings.`for`(context = context)
        val limits = listOf(LIMITED, UNLIMITED)
        return listOf(
            SettingNode.Variant(
                selector = SettingNode.Field(FieldDefinition("limit", s.shared("routine_catch_up_window"), s.shared("routine_schema_catch_up_limit"), FieldType.CHOICE, false,
                    mapOf("options" to ChoiceSettings.storedOptions(limits, mapOf(
                        LIMITED to s.shared("routine_catch_up_limited"),
                        UNLIMITED to s.shared("routine_catch_up_unlimited"))))), required = true, help = SettingNode.Help(s.shared("help_catch_up_window"))),
                cases = mapOf(
                    LIMITED to listOf(SettingNode.Field(FieldDefinition("window", s.shared("routine_catch_up_delay"), s.shared("routine_schema_catch_up_window"), FieldType.DURATION, false,
                        app.treelune.core.fields.DurationUnits.DAY_HOUR_MINUTE.config()), required = true)),
                    UNLIMITED to emptyList()
                ),
                descriptions = mapOf(LIMITED to s.shared("routine_schema_catch_up_limited"), UNLIMITED to s.shared("routine_schema_catch_up_unlimited"))
            ),
            SettingNode.Field(FieldDefinition("dismiss_older_instances", s.shared("routine_catch_up_run_every"), s.shared("routine_schema_dismiss_older"), FieldType.BOOLEAN, false,
                mapOf("true_label" to s.shared("routine_catch_up_latest_only"), "false_label" to s.shared("routine_catch_up_every_occurrence"))),
                default = false, help = SettingNode.Help(s.shared("help_catch_up_which")))
        )
    }

    fun nodes(context: Context): List<SettingNode> = head(context) + whenNodes(context) + endNodes(context) + advancedNodes(context)

    /** Its look and its group: the config's first part, above its message (RoutineConfigScreen). */
    fun head(context: Context): List<SettingNode> {
        val s = Strings.`for`(context = context)
        return app.treelune.core.look.Looks.nodes(LOOK, s::shared) +
            // One of the tool groups of the routine's zone
            SettingNode.Field(FieldDefinition("group", s.shared("label_group"), s.shared("routine_schema_group"), FieldType.TEXT, false,
                mapOf("length" to TextLength.SHORT.name)))
    }

    /** The rest, under its message, in the config's sections: what starts it, its end, the rest. */
    fun sections(context: Context): List<SettingNode> {
        val s = Strings.`for`(context = context)
        return listOf(
            SettingNode.Section(s.shared("config_section_when"), whenNodes(context)),
            SettingNode.Section(s.shared("config_section_end"), endNodes(context)),
            SettingNode.Section(s.shared("config_section_advanced"), advancedNodes(context))
        )
    }

    private fun whenNodes(context: Context): List<SettingNode> {
        val s = Strings.`for`(context = context)
        return listOf(
            // Above what starts it: the same schedule runs it or invites to its conversation
            SettingNode.Field(FieldDefinition(USAGE, s.shared("routine_usage"), s.shared("routine_schema_usage"), FieldType.CHOICE, false,
                mapOf("options" to ChoiceSettings.storedOptions(USAGES, USAGES.associateWith { s.shared("routine_usage_$it") }))), default = USAGE_ALONE_OR_CONVERSATION, help = SettingNode.Help(s.shared("help_routine_usage"))),
            // Absent: the routine runs on demand only
            ScheduleSettings.group(s.shared("routine_schedule"), s::shared),
            // Present with the schedule, and only with it (RoutineService)
            SettingNode.Group("catch_up", s.shared("routine_catch_up_title"), catchUpNodes(context), description = s.shared("routine_schema_catch_up")),
            // What starts it beside its schedule: an entry written
            app.treelune.core.triggers.Triggers.node(s::shared)
        )
    }

    private fun endNodes(context: Context): List<SettingNode> {
        val s = Strings.`for`(context = context)
        return listOf(
            // A new routine's runs all wait: one wants to see what a routine just made does
            SettingNode.Field(FieldDefinition("notify_end", s.shared("routine_notify_end"), s.shared("routine_schema_notify_end"), FieldType.CHOICE, false,
                mapOf("options" to ChoiceSettings.storedOptions(listOf(NOTIFY_ALWAYS, NOTIFY_ON_PROBLEM, NOTIFY_NEVER), mapOf(
                    NOTIFY_ALWAYS to s.shared("routine_notify_end_always"),
                    NOTIFY_ON_PROBLEM to s.shared("routine_notify_end_on_problem"),
                    NOTIFY_NEVER to s.shared("routine_notify_end_never"))))), default = NOTIFY_ALWAYS),
            // What a run that ends well emits
            app.treelune.core.events.EventPoints.node(s::shared)
        )
    }

    private fun advancedNodes(context: Context): List<SettingNode> {
        val s = Strings.`for`(context = context)
        return listOf(
            // Each one of the providers the user created, absent for the settings' choice of the
            // same name; checked to exist by the service, as the identity
            SettingNode.Field(FieldDefinition(PROVIDER_ID, s.shared("ai_provider_first_choice"), s.shared("routine_schema_provider_id"), FieldType.TEXT, false,
                mapOf("length" to TextLength.SHORT.name))),
            SettingNode.Field(FieldDefinition(FALLBACK_PROVIDER_ID, s.shared("ai_provider_fallback_choice"), s.shared("routine_schema_fallback_provider_id"), FieldType.TEXT, false,
                mapOf("length" to TextLength.SHORT.name))),
            // The identity its runs speak as, absent for the app's own AI; checked to exist by the service
            SettingNode.Field(FieldDefinition(IDENTITY_ID, s.shared("label_identity"), s.shared("routine_schema_identity_id"), FieldType.TEXT, false,
                mapOf("length" to TextLength.SHORT.name)), help = SettingNode.Help(s.shared("help_routine_identity"))),
            SettingNode.Field(FieldDefinition("is_enabled", s.shared("routine_is_enabled"), s.shared("routine_schema_is_enabled"), FieldType.BOOLEAN, false, null), default = true, help = SettingNode.Help(s.shared("help_enabled")))
        )
    }

    fun schema(context: Context): Schema {
        val s = Strings.`for`(context = context)
        return Schema(
            id = SCHEMA_ID,
            displayName = s.shared("routine_display_name"),
            description = "",
            category = SchemaCategory.ROUTINE_CONFIG,
            content = SettingsSchemaGenerator.generate(nodes(context), s::shared).toString()
        )
    }

    /** The settings [entity] stores, as their declaration describes them: the form create and update take. */
    fun of(entity: RoutineEntity): JSONObject = JSONObject().apply {
        put("name", entity.name)
        entity.description?.let { put(app.treelune.core.look.Looks.DESCRIPTION, it) }
        put(app.treelune.core.look.Looks.ICON, entity.iconName)
        entity.iconColor?.let { put(app.treelune.core.themes.IconColor.KEY, it) }
        entity.texture?.let { put(app.treelune.core.themes.Texture.KEY, it) }
        put(app.treelune.core.look.Looks.TILE_SIZE, entity.tileSize)
        put(app.treelune.core.look.TileShow.KEY, org.json.JSONObject(entity.tileShow))
        entity.providerId?.let { put(PROVIDER_ID, it) }
        entity.fallbackProviderId?.let { put(FALLBACK_PROVIDER_ID, it) }
        entity.identityId?.let { put(IDENTITY_ID, it) }
        entity.group?.let { put("group", it) }
        put("is_enabled", entity.isEnabled)
        put("notify_end", entity.notifyEnd)
        put(USAGE, entity.usage)
        entity.scheduleJson?.let { put("schedule", JSONObject(it)) }
        org.json.JSONArray(entity.triggersJson).takeIf { it.length() > 0 }?.let { put(app.treelune.core.triggers.Triggers.KEY, it) }
        app.treelune.core.events.EventPoints.stored(entity.emitEvent)?.let { put(app.treelune.core.events.EventPoints.KEY, it) }
        entity.catchUp?.let { limit ->
            put("catch_up", JSONObject().apply {
                put("limit", limit)
                entity.catchUpWindow?.let { put("window", it) }
                put("dismiss_older_instances", entity.dismissOlderInstances)
            })
        }
    }
}

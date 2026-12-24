package app.treelune.core.events

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.StringsContext
import app.treelune.core.utils.LogManager
import org.json.JSONObject

/**
 * The places where the app tells the user something (docs/CORE.md, « Events »): an Agenda's
 * reminder, a List's due date passed, a Path's brick entering a state, a Questionnaire's
 * invitation, a Sequence's planned session, a Message sent. Each may also emit an event, chosen in
 * its config under `emit_event` (`{"kind": "EVENT", "id"}`), which carries any of what the place
 * gives, or nothing: the entry concerned, an entry of that very tool, and the values its tool type
 * declares beside it (ToolTypeContract.eventValues), each received by the event's value of its name,
 * or by the only one of its type. The budget's alert threshold may too, an event
 * carrying nothing (AILimitsConfig.budgetAlertEvent).
 */
object EventPoints {

    const val KEY = "emit_event"

    /** The setting's stored value for the event [id], as a column keeps it; null for none. */
    fun stored(id: String?): JSONObject? = id?.let { JSONObject().put("kind", ReferenceKind.EVENT.name).put("id", it) }

    /** The event's id the setting in [settings] holds, as a column keeps it; null for none. */
    fun idIn(settings: JSONObject): String? = ReferenceTarget.referenceOf(settings.opt(KEY))?.id

    /** The setting, beside what the place tells. */
    fun node(text: (String) -> String): SettingNode = SettingNode.Field(FieldDefinition(KEY, text("event_point"), text("event_point_schema"), FieldType.REFERENCE, false,
        mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.EVENT.name)))), help = SettingNode.Help(text("help_emit_event")))

    /**
     * A value a place gives beside the entry concerned.
     *
     * @property name Its name, a key in snake_case: what an event's value is called to receive it
     *   where the place gives several of one type
     * @property meaning What it is, for the refusal of an event asking for something else
     */
    data class Given(val name: String, val type: EventValues.Type, val meaning: String)

    /**
     * What each value of an event receives among what a place gives: by the event's value's name,
     * the [Given], null for the entry concerned. Null when one receives nothing: a type the place
     * does not give, an entry of another tool, two values for a same one, several givens of its
     * type and none of its name.
     */
    internal fun matched(declared: List<EventValues.Value>, given: List<Given>, toolInstanceId: String?): Map<String, Given?>? {
        val received = declared.associate { value ->
            value.name to if (value.type == EventValues.Type.ENTRY) {
                if (toolInstanceId == null || value.toolInstanceId != toolInstanceId) return null
                null
            } else {
                val ofType = given.filter { it.type == value.type }
                ofType.firstOrNull { it.name == value.name } ?: ofType.singleOrNull() ?: return null
            }
        }
        return received.takeIf { it.values.toSet().size == it.size }
    }

    /**
     * Why the event [config] names cannot be emitted by the tool [toolInstanceId] (null while it is
     * created), which gives [given] beside its entry; null when it can, or names none: it exists,
     * and every value it carries is one the place gives.
     */
    suspend fun refusal(config: JSONObject, toolInstanceId: String?, context: Context, s: StringsContext, given: List<Given> = emptyList()): String? {
        val reference = ReferenceTarget.referenceOf(config.opt(KEY)) ?: return null
        val event = AppDatabase.getDatabase(context).eventDao().get(reference.id ?: "") ?: return s.shared("trigger_error_event").format(reference.id)
        if (matched(EventValues.read(event.valuesJson), given, toolInstanceId) != null) return null
        return if (given.isEmpty()) s.shared("event_point_error").format(event.name)
            else s.shared("event_point_error_given").format(event.name, given.joinToString(", ") { "${it.name} (${s.shared("event_value_type_${it.type.key}")}, ${it.meaning})" })
    }

    /**
     * Why the event [chosen] designates (the stored value of a setting) cannot be emitted where no
     * entry is concerned, as the budget's alert; null when it can, or none is chosen: it exists, and
     * carries nothing.
     */
    suspend fun refusalCarryingNothing(chosen: Any?, context: Context, s: StringsContext): String? {
        val reference = ReferenceTarget.referenceOf(chosen) ?: return null
        val event = AppDatabase.getDatabase(context).eventDao().get(reference.id ?: "") ?: return s.shared("trigger_error_event").format(reference.id)
        return if (EventValues.read(event.valuesJson).isEmpty()) null else s.shared("event_point_error_values").format(event.name)
    }

    /**
     * The event [config] names emitted, each value it declares filled with what the place gives:
     * [entryId] for an entry, [values] by the names of [given]; nothing when it names none. A
     * failure is logged: what the place tells goes on all the same.
     */
    suspend fun emit(context: Context, config: JSONObject, entryId: String?, given: List<Given> = emptyList(), values: Map<String, Any> = emptyMap()) =
        emit(context, config.opt(KEY), entryId, given, values)

    /** The event [chosen] designates (the stored value of the setting) emitted, as [emit] says. */
    suspend fun emit(context: Context, chosen: Any?, entryId: String?, given: List<Given> = emptyList(), values: Map<String, Any> = emptyMap()) {
        val reference = ReferenceTarget.referenceOf(chosen) ?: return
        val event = AppDatabase.getDatabase(context).eventDao().get(reference.id ?: "") ?: run {
            LogManager.service("EventPoints: event ${reference.id} gone, not emitted", "WARN")
            return
        }
        // The entry's tool was checked when the event was chosen; what no longer matches is refused by the emission, and logged
        val carried = EventValues.read(event.valuesJson).associate { value ->
            value.name to if (value.type == EventValues.Type.ENTRY) entryId
                else given.filter { it.type == value.type }.let { ofType -> ofType.firstOrNull { it.name == value.name } ?: ofType.singleOrNull() }?.let { values[it.name] }
        }
        val emitted = Coordinator(context).processScheduledTask("events.emit", mapOf("event_id" to event.id, "values" to carried))
        if (!emitted.isSuccess) LogManager.service("EventPoints: ${event.name} not emitted: ${emitted.error}", "ERROR")
    }
}

package app.treelune.tools.sequence

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FileField
import app.treelune.core.fields.ReferenceName
import app.treelune.core.fields.formatValue
import app.treelune.core.fields.loadReferenceNames
import app.treelune.core.reading.FieldReading
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.StringsContext
import app.treelune.core.terms.Term
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * What makes a session, as its config's variant says (docs/TOOLS.md, « Session (Sequence) »):
 * its steps and blocks; a timer, its length asked at launch; the sounds or videos, played one
 * after another, of an entry chosen at launch among a selection's, in the field the config names; or one of its
 * programs, each with its own steps, chosen at launch.
 *
 * To the user a timer and a medium have no steps to write. Here a timer makes a single step, and
 * a medium one per file, out of what was answered at launch ([Answer]), and everything after runs as for steps: the run, the gestures,
 * the service that plays it screen off, what the entry keeps. [steps] is the one place that
 * turns an answer into steps; starting and `complete` (« Done » on a planned session) both go through it.
 */
object SequenceVariants {

    // Config
    const val VARIANT = "variant"
    const val STEPS = "steps"
    const val TIMER = "timer"
    const val MEDIA = "media"
    const val PROGRAMS = "programs"
    val ALL = listOf(STEPS, TIMER, MEDIA, PROGRAMS)

    /** A program: its id, given by the tool from its name and fixed (SequenceToolType.completeConfig), its name, its description, its steps under "steps" as a config's (SequencePlan) */
    const val PROGRAM_ID = "id"
    const val PROGRAM_NAME = "name"
    const val PROGRAM_DESCRIPTION = "description"
    /** The fields of the programs, field definitions the config holds as the user's fields are (ToolConfigSettings.fieldLists) */
    const val PROGRAM_FIELDS = "program_fields"
    /** A program's values of those fields, by their names, as an entry's extra holds them (SettingNode.FieldValues) */
    const val PROGRAM_VALUES = "values"
    /** The order the programs are offered in at start, by their name or their fields; empty, the config's own */
    const val PROGRAM_SORT = "program_sort"
    /** The program fields shown under each program at start, and before it starts, by their names, in their order */
    const val PROGRAM_SHOWN = "program_shown"

    /**
     * The programs of [config] in the order it offers them, by the columns of its view of what it
     * plays (PROGRAM_SORT, SequencePlayable); in the config's order without one.
     */
    suspend fun offeredPrograms(context: Context, config: JSONObject, s: StringsContext): List<JSONObject> {
        val sort = config.optJSONArray(PROGRAM_SORT)?.let { app.treelune.core.fields.EntrySort.read(it) { k -> s.shared(k) } }.orEmpty()
        val fields = SequencePlayable.fields(context, config, s)
        val rows = SequencePlayable.rows(context, "", config, s).map { app.treelune.core.services.ToolDataEntries.toMap(it) }
        val byId = programs(config).associateBy { it.optString(PROGRAM_ID) }
        return app.treelune.core.fields.EntrySort.ordered(rows, sort, fields, app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis())).mapNotNull { byId[it["id"]] }
    }

    /** The columns of the programs' rows [PROGRAM_SHOWN] names by their paths, in its order; one no longer defined left out. */
    suspend fun shownFields(context: Context, config: JSONObject, s: StringsContext): List<app.treelune.core.fields.FieldDefinition> {
        val defined = SequencePlayable.fields(context, config, s)
        val shown = config.optJSONArray(PROGRAM_SHOWN) ?: return emptyList()
        return (0 until shown.length()).mapNotNull { defined[shown.optString(it)] }
    }

    /** The paths of the list [key] of [config], in its order. */
    fun paths(config: JSONObject, key: String): List<String> =
        config.optJSONArray(key)?.let { list -> (0 until list.length()).map { list.optString(it) }.filter { it.isNotEmpty() } }.orEmpty()

    /**
     * What each of [entries], offered to play, shows under its name in the list, by its id: its
     * values of the fields MEDIA_LIST_SHOWN names, on one line; an entry with none of them is not
     * in it, a field its source no longer has left out.
     *
     * @throws IllegalStateException when the source's fields or the names of its references cannot be read
     */
    suspend fun mediaDetails(context: Context, config: JSONObject, entries: List<Map<String, Any?>>, s: StringsContext): Map<String, String> {
        val paths = paths(config, MEDIA_LIST_SHOWN).ifEmpty { return emptyMap() }
        val toolId = config.optJSONObject(MEDIA_SOURCE)?.optJSONObject("target")?.optString("id")?.takeIf { it.isNotEmpty() } ?: return emptyMap()
        val fields = app.treelune.core.fields.ToolFields.filterable(toolId, context, s)
        val shown = paths.mapNotNull { path -> fields[path]?.let { path to it } }
        fun value(entry: Map<String, Any?>, path: String) = app.treelune.core.reading.FieldReading.valueAt(entry, path)
        val references = shown.filter { (_, field) -> field.type == FieldType.REFERENCE }
        val names = app.treelune.core.fields.referenceValueTexts(entries.flatMap { entry -> references.map { (path, _) -> value(entry, path) } }, context)
        return entries.mapNotNull { entry ->
            val texts = shown.mapNotNull { (path, field) ->
                val value = value(entry, path) ?: return@mapNotNull null
                // A scale's number alone, without its bounds repeated on each line
                if (field.type == FieldType.SCALE) app.treelune.core.ui.selectors.PointerDescription.value(field, value, s) else field.formatValue(value, context, names)
            }.filter { it.isNotBlank() }
            texts.takeIf { it.isNotEmpty() }?.let { entry["id"] as String to it.joinToString(" · ") }
        }.toMap()
    }

    /** The timer's length proposed at launch, and taken by `complete` without one. */
    const val TIMER_DURATION = "timer_duration"
    /** The entries a medium is chosen among, in their order and their count (SettingNode.Selection) */
    const val MEDIA_SOURCE = "media_source"
    /** The file field of those entries the medium is played from, by its path */
    const val MEDIA_FIELD = "media_field"
    /** The fields of those entries an entry touched in « What to play? » shows before it starts, by their paths, in their order */
    const val MEDIA_SHOWN = "media_shown"
    /** The fields of those entries shown under each in the list of « What to play? », by their paths, in their order */
    const val MEDIA_LIST_SHOWN = "media_list_shown"
    /** The image field of those entries whose images the session shows while it plays, by its path; none, no image */
    const val MEDIA_IMAGES = "media_images"

    /** The timer proposed when the config sets none: ten minutes. */
    const val DEFAULT_TIMER = 600_000L

    /** The variant of [config]; steps for a config from before variants, its declared default. */
    fun of(config: JSONObject): String = config.optString(VARIANT).ifEmpty { STEPS }

    /** Whether a session of [config] offers a background sound before it starts. */
    fun offersBackground(config: JSONObject): Boolean = config.optBoolean(SequenceToolType.BACKGROUND_ENABLED, false)

    /** Whether starting a session of [config] opens a window first: its variant asks, or its background. */
    fun asksAtLaunch(config: JSONObject): Boolean = of(config) != STEPS || offersBackground(config)

    /** What was answered at launch: nothing for steps, a length for a timer, an entry for a medium, a program by its id. */
    sealed interface Answer {
        data object None : Answer
        /** [length] null: the config's own */
        data class Length(val length: Long?) : Answer
        data class Entry(val id: String?) : Answer
        data class Program(val id: String?) : Answer
    }

    /** The programs of [config], in their order. */
    fun programs(config: JSONObject): List<JSONObject> = app.treelune.core.fields.settings.ElementKeys.objects(config.optJSONArray(PROGRAMS))

    /** The program [id] of [config]; null when it has none of that id. */
    fun program(config: JSONObject, id: String): JSONObject? = programs(config).firstOrNull { it.optString(PROGRAM_ID) == id }

    /** [program]'s value of the column [path] of its row (SequencePlayable, `data.` and a program field); null without one. */
    fun programValue(program: JSONObject, path: String): Any? =
        program.optJSONObject(PROGRAM_VALUES)?.opt(path.substringAfter('.'))?.takeIf { it != JSONObject.NULL }

    /**
     * The key of a program's fields to fill, the names of user's fields of the tool: absent, every
     * field, one added later included; a list, those alone, empty allowed. A field taken out of the
     * tool leaves the lists (SequenceToolType.completeConfig).
     */
    const val ASKED_FIELDS = "asked_fields"

    /**
     * The names of the user's fields a session of the program [programId] of [config] fills in,
     * in the tool's order; null when every field is asked (another variant, a program without the
     * list, or one gone since).
     */
    fun askedFields(config: JSONObject, programId: String?): Set<String>? {
        if (of(config) != PROGRAMS || programId == null) return null
        val asked = program(config, programId)?.optJSONArray(ASKED_FIELDS) ?: return null
        return (0 until asked.length()).map { asked.optString(it) }.toSet()
    }

    /**
     * The user's fields [fields] a session of the program [programId] shows where it is filled:
     * those its program asks, then any holding a value in [values] already, its history kept in
     * sight and correctable; all of them when every field is asked.
     */
    fun shownFields(config: JSONObject, programId: String?, fields: List<app.treelune.core.fields.FieldDefinition>, values: Map<String, Any?>): List<app.treelune.core.fields.FieldDefinition> {
        val asked = askedFields(config, programId) ?: return fields
        return fields.filter { it.name in asked || values[it.name] != null }
    }

    /** The steps of a session, or why it cannot start. */
    sealed interface Made {
        data class Steps(val steps: List<PlannedStep>) : Made
        data class Refused(val error: String) : Made
    }

    /**
     * The steps of a session of [config] answered [answer], their files read at [now]. A medium's
     * entry must be one of its selection's, holding a sound or a video in its field.
     */
    suspend fun steps(context: Context, config: JSONObject, answer: Answer, now: Long, s: StringsContext): Made {
        val deleted = s.shared("term_source_deleted")
        val planned = when (of(config)) {
            TIMER -> {
                val length = (answer as? Answer.Length)?.length ?: config.optLong(TIMER_DURATION, DEFAULT_TIMER)
                if (length <= 0) return Made.Refused(s.tool("error_timer_length"))
                listOf(PlannedStep(config.optString("name").ifEmpty { s.tool("display_name") }, null, StepEnd.TIMED, length, emptyList()))
            }
            MEDIA -> {
                val id = (answer as? Answer.Entry)?.id ?: return Made.Refused(s.tool("error_media_entry_missing"))
                // A selection whose tool cannot be read says why
                val steps = try { mediaSteps(context, config, id, s) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { return Made.Refused(e.message ?: "") }
                steps ?: return Made.Refused(s.tool("error_media_entry_outside"))
            }
            PROGRAMS -> {
                val id = (answer as? Answer.Program)?.id ?: return Made.Refused(s.tool("error_program_missing"))
                SequencePlan.unroll(program(config, id) ?: return Made.Refused(s.tool("error_program_unknown").format(id)))
            }
            else -> SequencePlan.unroll(config)
        }
        val steps = SequenceMedia.resolve(context, planned, now, deleted)
        if (steps.isEmpty()) return Made.Refused(s.tool(if (of(config) == MEDIA) "error_media_entry_no_file" else "error_no_steps"))
        // One of its files the phone cannot play: the whole is not started without it
        if (of(config) == MEDIA && steps.any { it.media == null }) return Made.Refused(s.tool("error_media_entry_unplayable"))
        return Made.Steps(steps)
    }

    /**
     * The steps that play entry [id]'s field, one per sound or video it holds, in the field's
     * order: each named as the entry, with its place when there are several (« Evening 2 / 3 »),
     * lasting its medium, the next one then coming by itself; none when the field holds neither
     * sound nor video, null when the entry is not among the selection's.
     */
    private suspend fun mediaSteps(context: Context, config: JSONObject, id: String, s: StringsContext): List<PlannedStep>? {
        val entry = offered(context, config, id).firstOrNull() ?: return null
        val path = config.optString(MEDIA_FIELD)
        val reference = Reference(ReferenceKind.ENTRY, id)
        val designated = reference.copy(field = path)
        val names = loadReferenceNames(listOf(reference, designated), context)
        val gone = s.shared("term_source_deleted")
        val name = (names[reference] as? ReferenceName.Named)?.name ?: gone
        val source = (names[designated] as? ReferenceName.Named)?.name ?: gone
        // Its images, when the config names a field of them, shown from one medium to the next
        val images = config.optString(MEDIA_IMAGES).takeIf { it.isNotEmpty() }?.let { FileField.ids(FieldReading.valueAt(entry, it)) }.orEmpty()
        val media = SequenceMedia.playable(context, FileField.ids(FieldReading.valueAt(entry, path)))
        return media.mapIndexed { index, file ->
            PlannedStep(if (media.size == 1) name else "$name ${index + 1} / ${media.size}", null, StepEnd.MEDIA, null, emptyList(), images,
                source = source, sourceEntry = designated,
                terms = StepTerms(null, JSONObject().put(Term.Kind.CONSTANT.key, JSONArray().put(file.id))))
        }
    }

    /**
     * The entries a medium is chosen among, in its selection's order and count, holding a file in
     * its field; with [only], that one entry alone if it is one of them.
     *
     * @throws IllegalStateException when the selection's tool cannot be read, its error as message
     */
    suspend fun offered(context: Context, config: JSONObject, only: String? = null): List<Map<String, Any?>> {
        val selection = config.optJSONObject(MEDIA_SOURCE) ?: return emptyList()
        val toolId = selection.optJSONObject("target")?.optString("id")?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val field = config.optString(MEDIA_FIELD).takeIf { it.isNotEmpty() } ?: return emptyList()
        val filters = JSONArray(selection.optJSONArray("filters")?.toString() ?: "[]")
            .put(JSONObject().put("left", JSONObject().put("field", field)).put("op", "present"))
        // One entry is one of them only within the count kept: looked for among those read
        val result = Coordinator(context).processUserAction("tool_data.get", mapOf(
            "tool_instance_id" to toolId,
            "filters" to JsonUtils.toValue(filters),
            "sort" to JsonUtils.toValue(selection.optJSONArray("sort") ?: JSONArray())
        ) + (selection.opt("limit") as? Number)?.let { mapOf("limit" to it.toInt()) }.orEmpty())
        if (!result.isSuccess) throw IllegalStateException(result.error ?: "")
        @Suppress("UNCHECKED_CAST")
        val offered = (result.data?.get("entries") as? List<Map<String, Any?>>).orEmpty()
        return if (only == null) offered else offered.filter { it["id"] == only }
    }
}

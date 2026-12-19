package app.treelune.tools.study

import android.content.Context
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.ChoiceShape
import app.treelune.core.fields.FieldConfigValidator
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FileField
import app.treelune.core.fields.ImageZone
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.FieldTypeSettings
import app.treelune.core.fields.settings.SettingDefaults
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.fields.toFieldConfig
import app.treelune.core.files.FileKind
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * What an entry written in a Study tool holds (docs/TOOLS.md, « Study »), one of three types:
 * written questions with what they share, a text with holes, an image with covered zones. Each
 * question, hole or zone — an item — comes back in review on its own, under an id kept for good,
 * which its answers name.
 */
object StudyQuestions {

    const val TYPE = "type"
    const val QUESTIONS = "questions"
    const val TEXT_HOLES = "text_holes"
    const val IMAGE_HOLES = "image_holes"
    val TYPES = listOf(QUESTIONS, TEXT_HOLES, IMAGE_HOLES)

    const val ID = "id"
    const val CONTEXT = "context"
    const val TEXT = "text"
    const val MEDIA = "media"
    const val FIELD = "field"
    const val CONFIG = "config"
    const val ANSWER = "answer"
    const val ACCEPTED = "accepted"
    const val TOLERANCE = "tolerance"
    const val SCORING = "scoring"
    const val ALL_OR_NOTHING = "all_or_nothing"
    const val BY_ERRORS = "by_errors"
    const val PICK = "pick"
    const val OPTION_NOTES = "option_notes"
    const val OPTION = "option"
    const val EXPLANATION = "explanation"
    const val BACK = "back"
    const val PAIRS = "pairs"
    const val LEFT = "left"
    const val RIGHT = "right"
    const val EXTRA_RIGHT = "extra_right"
    const val SEGMENTS = "segments"
    const val IMAGE = "image"
    const val ZONES = "zones"
    const val OTHERS = "others"
    const val HIDDEN = "hidden"
    const val SHOWN = "shown"

    /** The fields an answer is filled in with. */
    val FIELD_TYPES = listOf(FieldType.TEXT, FieldType.NUMERIC, FieldType.SCALE, FieldType.CHOICE, FieldType.IMAGE_ZONE)

    private val MEDIA_KINDS = listOf(FileKind.IMAGE, FileKind.AUDIO, FileKind.VIDEO)

    /**
     * What an item asks, read in what it holds.
     *
     * @property judged Whether the app says right or wrong; the person rates themself otherwise
     */
    enum class Form(val judged: Boolean) {
        /** Nothing to fill in: answered in one's head, the back turned. */
        RECALL(false),
        FREE_TEXT(false),
        SHORT_TEXT(true), NUMBER(true), SCALE(true), CHOICE(true), CHOICES(true), ORDER(true), PAIRS(true), IMAGE_ZONE(true),
        /** A hole of a text, a covered zone of an image. */
        HOLE(true), COVER(true)
    }

    /** One thing that comes back in review: its id, what it asks and what it holds. */
    data class Item(val id: String, val form: Form, val json: JSONObject) {
        /** What is filled in, as a field; null where nothing is. [label] is how it names itself. */
        fun field(label: String = ""): FieldDefinition? = fieldOf(json, label)

        /** The answer accepted, and the others. */
        val accepted: List<String> get() = listOfNotNull(json.optString(ANSWER).takeIf { it.isNotEmpty() }) + StudyDeck.strings(json.optJSONArray(ACCEPTED))
    }

    /** The field [question] is answered in. */
    fun fieldOf(question: JSONObject, label: String): FieldDefinition? {
        val field = question.optJSONObject(FIELD) ?: return null
        val type = FieldType.entries.firstOrNull { it.name == field.optString(TYPE) } ?: return null
        return FieldDefinition(ANSWER, label, null, type, false, field.optJSONObject(CONFIG)?.toFieldConfig())
    }

    /** What [question] asks; null when it holds nothing one could answer. */
    fun formOf(question: JSONObject): Form? {
        val field = fieldOf(question, "")
        return when {
            field != null -> when (field.type) {
                FieldType.TEXT -> if (TextLength.fromString(field.config?.get("length") as? String) == TextLength.SHORT) Form.SHORT_TEXT else Form.FREE_TEXT
                FieldType.NUMERIC -> Form.NUMBER
                FieldType.SCALE -> Form.SCALE
                FieldType.IMAGE_ZONE -> Form.IMAGE_ZONE
                FieldType.CHOICE -> when (ChoiceSettings.fromConfig(field.config).shape) {
                    ChoiceShape.SINGLE -> Form.CHOICE
                    ChoiceShape.MULTIPLE -> Form.CHOICES
                    ChoiceShape.ORDERED -> Form.ORDER
                }
                else -> null
            }
            question.has(PAIRS) -> Form.PAIRS
            question.has(BACK) -> Form.RECALL
            else -> null
        }
    }

    /** The objects of [data] that are items, in order: its questions, its holes or its zones. */
    private fun parts(data: JSONObject): List<JSONObject> = when (data.optString(TYPE)) {
        QUESTIONS -> StudyDeck.objects(data.optJSONArray(QUESTIONS))
        TEXT_HOLES -> StudyDeck.objects(data.optJSONArray(SEGMENTS)).filter { it.has(ANSWER) }
        IMAGE_HOLES -> StudyDeck.objects(data.optJSONArray(ZONES))
        else -> emptyList()
    }

    /** The items of an entry's [data], in order. */
    fun items(data: JSONObject): List<Item> = parts(data).mapNotNull { part ->
        val form = when (data.optString(TYPE)) {
            TEXT_HOLES -> Form.HOLE
            IMAGE_HOLES -> Form.COVER
            else -> formOf(part)
        }
        part.optString(ID).takeIf { it.isNotEmpty() && form != null }?.let { Item(it, form!!, part) }
    }

    /** [data] with the item [id] alone, what it is asked with kept: what a session shows of it. A hole or a zone keeps its text or its image whole. */
    fun alone(data: JSONObject, id: String): JSONObject {
        val shown = JSONObject(data.toString())
        if (data.optString(TYPE) == QUESTIONS) shown.put(QUESTIONS, JSONArray(StudyDeck.objects(shown.optJSONArray(QUESTIONS)).filter { it.optString(ID) == id }))
        return shown
    }

    /** What [data] is about in a few words, for an entry without a title: its first question's text, its text, or its first zone's answer. */
    fun title(data: JSONObject): String? = when (data.optString(TYPE)) {
        QUESTIONS -> StudyDeck.objects(data.optJSONArray(QUESTIONS)).firstOrNull()?.optString(TEXT)
        TEXT_HOLES -> StudyDeck.objects(data.optJSONArray(SEGMENTS)).joinToString("") { if (it.has(ANSWER)) "…" else it.optString(TEXT) }
        IMAGE_HOLES -> StudyDeck.objects(data.optJSONArray(ZONES)).joinToString(", ") { it.optString(ANSWER) }
        else -> null
    }?.let { app.treelune.core.markup.Markup.plain(it) }?.trim()?.takeIf { it.isNotEmpty() }

    /** Whether what is not asked of a hole's entry is hidden with it: by default for an image, not for a text. */
    fun hidesOthers(data: JSONObject): Boolean = when (data.optString(OTHERS)) {
        HIDDEN -> true
        SHOWN -> false
        else -> data.optString(TYPE) == IMAGE_HOLES
    }

    // -----------------------------------------------------------------------------------------
    // Writing
    // -----------------------------------------------------------------------------------------

    /**
     * [data] with an id for each item that has none. One written back without its ids takes those
     * of the item of [before] that says the same (a question's text, a hole's or a zone's answer):
     * its answers would otherwise be lost with the id.
     */
    fun completed(data: JSONObject, before: JSONObject?): JSONObject {
        val done = JSONObject(data.toString())
        val parts = parts(done)
        if (parts.none { it.optString(ID).isEmpty() }) return done
        val said = if (data.optString(TYPE) == QUESTIONS) TEXT else ANSWER
        val taken = parts.mapNotNull { it.optString(ID).takeIf { id -> id.isNotEmpty() } }.toMutableSet()
        val former = before?.takeIf { it.optString(TYPE) == data.optString(TYPE) }?.let { parts(it) }.orEmpty()
        parts.filter { it.optString(ID).isEmpty() }.forEach { part ->
            val same = former.firstOrNull { it.optString(ID) !in taken && it.opt(said)?.toString() == part.opt(said)?.toString() }?.optString(ID)
            val id = same ?: SettingDefaults.newId()
            taken += id
            part.put(ID, id)
        }
        return done
    }

    /** The ids of the items [before] had and [after] has no more, and those whose question changed, what they share included. */
    fun changes(before: JSONObject, after: JSONObject): Pair<Set<String>, Set<String>> {
        val was = items(before).associateBy { it.id }
        val now = items(after).associateBy { it.id }
        fun shared(data: JSONObject) = JSONObject(data.toString()).apply { if (data.optString(TYPE) != TEXT_HOLES) { remove(QUESTIONS); remove(ZONES) } }
        fun same(a: JSONObject, b: JSONObject) = JsonUtils.toMap(a) == JsonUtils.toMap(b)
        val sharedChanged = !same(shared(before), shared(after))
        val corrected = now.keys.filter { id -> was[id]?.let { sharedChanged || !same(it.json, now.getValue(id).json) } == true }.toSet()
        return (was.keys - now.keys) to corrected
    }

    /**
     * Why [data], which its schema holds, is not something one could review, naming the question:
     * null when it is. What the schema cannot say: a question with nothing to find, an answer that
     * is no value of its field, a hole without text around it.
     */
    fun problem(data: JSONObject, context: Context): String? {
        val s = Strings.`for`(tool = "study", context = context)
        parts(data).mapNotNull { it.optString(ID).takeIf { id -> id.isNotEmpty() } }.groupBy { it }.values.firstOrNull { it.size > 1 }
            ?.let { return s.tool("problem_same_id").format(it.first()) }
        return when (data.optString(TYPE)) {
            QUESTIONS -> StudyDeck.objects(data.optJSONArray(QUESTIONS)).withIndex().firstNotNullOfOrNull { (index, question) ->
                questionProblem(question, s, context)?.let { s.tool("problem_question").format(index + 1, it) }
            }
            TEXT_HOLES -> {
                val segments = StudyDeck.objects(data.optJSONArray(SEGMENTS))
                when {
                    segments.any { it.has(TEXT) == it.has(ANSWER) } -> s.tool("problem_segment")
                    segments.any { it.has(ANSWER) && it.optString(ANSWER).isBlank() } -> s.tool("problem_hole_empty")
                    segments.none { it.has(ANSWER) } -> s.tool("problem_no_hole")
                    else -> null
                }
            }
            IMAGE_HOLES -> when {
                FileField.ids(data.opt(IMAGE)).isEmpty() -> s.tool("problem_no_image")
                else -> ImageZone.problem(JsonUtils.toList(data.optJSONArray(ZONES) ?: JSONArray()), s)
            }
            else -> null
        }
    }

    private fun questionProblem(question: JSONObject, s: StringsContext, context: Context): String? {
        // One way to answer, and one only
        if (listOf(FIELD, PAIRS, BACK).count { question.has(it) } != 1) return s.tool("problem_one_way")
        val form = formOf(question) ?: return s.tool("problem_one_way")
        // A setting that would do nothing is said rather than kept in silence
        fun only(key: String, vararg forms: Form) = key.takeIf { question.has(it) && form !in forms }
        listOfNotNull(
            only(ACCEPTED, Form.SHORT_TEXT), only(TOLERANCE, Form.NUMBER), only(SCORING, Form.CHOICES), only(PICK, Form.CHOICES),
            only(EXTRA_RIGHT, Form.PAIRS), only(OPTION_NOTES, Form.CHOICE, Form.CHOICES, Form.ORDER),
            ANSWER.takeIf { question.has(it) && !question.has(FIELD) }
        ).firstOrNull()?.let { return s.tool("problem_unused").format(it) }

        if (form == Form.RECALL) {
            val back = question.getJSONObject(BACK)
            return if (back.optString(TEXT).isBlank() && FileField.ids(back.opt(MEDIA)).isEmpty()) s.tool("problem_back_empty") else null
        }
        if (form == Form.PAIRS) {
            val pairs = StudyDeck.objects(question.optJSONArray(PAIRS))
            val lefts = pairs.map { it.optString(LEFT).trim() }
            return when {
                pairs.size < 2 -> s.tool("problem_pairs_few")
                lefts.distinct().size != lefts.size -> s.tool("problem_pairs_twice")
                rights(question).size < 2 -> s.tool("problem_pairs_rights")
                else -> null
            }
        }
        val field = fieldOf(question, s.tool("field_answer")) ?: return s.tool("problem_one_way")
        FieldConfigValidator.configRefusal(field, context)?.let { return it }
        if (field.type == FieldType.CHOICE && ChoiceSettings.fromConfig(field.config).open) return s.tool("problem_unused").format("open")
        val answer = JsonUtils.toValue(question.opt(ANSWER)?.takeIf { it != JSONObject.NULL })
        if (answer == null || answer == "" || answer == emptyList<Any>()) return s.tool("problem_no_answer")
        FieldConfigValidator.valueRefusal(field, answer, context)?.let { return s.tool("problem_answer").format(it) }
        val options = if (field.type.hasOptions) ChoiceSettings.fromConfig(field.config).options else emptyList()
        if (options.distinct().size != options.size) return s.tool("problem_options_twice")
        return when {
            form == Form.ORDER && (answer as List<*>).size != options.size -> s.tool("problem_order")
            form == Form.CHOICES && question.has(PICK) && question.getInt(PICK) != (answer as List<*>).size -> s.tool("problem_pick")
            else -> StudyDeck.objects(question.optJSONArray(OPTION_NOTES)).map { it.optString(OPTION) }.firstOrNull { it !in options }
                ?.let { s.tool("problem_option_note").format(it) }
        }
    }

    /** What may be put beside a left element: each pair's right one and those in excess, each once, in the order written. */
    fun rights(question: JSONObject): List<String> =
        (StudyDeck.objects(question.optJSONArray(PAIRS)).map { it.optString(RIGHT) } + StudyDeck.strings(question.optJSONArray(EXTRA_RIGHT))).distinct()

    /** The files an entry's [data] names, wherever they stand. */
    fun files(data: Any?): List<String> = when (data) {
        is JSONObject -> data.keys().asSequence().toList().flatMap { key -> if (key == MEDIA || key == IMAGE) FileField.ids(data.opt(key)) else files(data.opt(key)) }
        is JSONArray -> (0 until data.length()).flatMap { files(data.opt(it)) }
        else -> emptyList()
    }

    // -----------------------------------------------------------------------------------------
    // The declaration: the schema, the check and the files of an entry's data
    // -----------------------------------------------------------------------------------------

    /** The config of a field of media: images, sounds and videos. */
    val MEDIA_CONFIG: Map<String, Any> = FileField.config(MEDIA_KINDS)

    /** The config of the image zones are drawn on. */
    val IMAGE_CONFIG: Map<String, Any> = FileField.config(listOf(FileKind.IMAGE), max = 1)

    /** What an entry's data holds, its type first (EntryFields.structure). */
    fun nodes(context: Context): List<SettingNode> {
        val s = Strings.`for`(tool = "study", context = context)
        fun field(name: String, type: FieldType, config: Map<String, Any>? = null, label: String = name, required: Boolean = false, default: Any? = null) =
            SettingNode.Field(FieldDefinition(name, s.tool("field_$label"), s.tool("schema_$label"), type, false, config), required = required, default = default)
        fun text(name: String, length: TextLength, label: String = name, required: Boolean = false) =
            field(name, FieldType.TEXT, mapOf("length" to length.name), label, required)
        fun choice(values: List<String>, label: String) = mapOf("options" to ChoiceSettings.storedOptions(values, values.associateWith { s.tool("${label}_$it") }))
        fun texts(name: String, length: TextLength) = SettingNode.ListOf(name, s.tool("field_$name"),
            SettingNode.Item.Value(FieldDefinition(name, s.tool("field_$name"), s.tool("schema_${name}_one"), FieldType.TEXT, false, mapOf("length" to length.name))),
            distinct = true, description = s.tool("schema_$name"))
        val media = field(MEDIA, FieldType.FILE, MEDIA_CONFIG)
        fun said(name: String) = SettingNode.Group(name, s.tool("field_$name"), listOf(text(TEXT, TextLength.UNLIMITED), media), description = s.tool("schema_$name"), definition = "Said")
        val id = text(ID, TextLength.SHORT, "id").copy(systemWritten = true)
        fun others(default: String) = field(OTHERS, FieldType.CHOICE, choice(listOf(HIDDEN, SHOWN), "others"), default = default)

        val question = listOf(
            id,
            text(TEXT, TextLength.UNLIMITED, "statement", required = true),
            media,
            SettingNode.Group(FIELD, s.tool("field_field"), FieldTypeSettings.valueNodes(s::shared, FIELD_TYPES, TextLength.LONG), description = s.tool("schema_field")),
            SettingNode.Field(FieldDefinition(ANSWER, s.tool("field_answer"), s.tool("schema_answer"), FieldType.TEXT, false, null), anyValue = true),
            texts(ACCEPTED, TextLength.MEDIUM),
            field(TOLERANCE, FieldType.NUMERIC, mapOf("min" to 0, "decimals" to 6)),
            field(SCORING, FieldType.CHOICE, choice(listOf(ALL_OR_NOTHING, BY_ERRORS), "scoring")),
            field(PICK, FieldType.NUMERIC, mapOf("min" to 1, "decimals" to 0)),
            SettingNode.ListOf(OPTION_NOTES, s.tool("field_option_notes"), SettingNode.Item.Of(listOf(
                text(OPTION, TextLength.SHORT, required = true), text(EXPLANATION, TextLength.UNLIMITED, "option_explanation"), media
            ), description = s.tool("schema_option_note")), summary = listOf(OPTION), description = s.tool("schema_option_notes")),
            SettingNode.ListOf(PAIRS, s.tool("field_pairs"), SettingNode.Item.Of(listOf(
                text(LEFT, TextLength.MEDIUM, required = true), text(RIGHT, TextLength.MEDIUM, required = true)
            ), description = s.tool("schema_pair")), summary = listOf(LEFT, RIGHT), description = s.tool("schema_pairs")),
            texts(EXTRA_RIGHT, TextLength.MEDIUM),
            said(BACK),
            said(EXPLANATION)
        )
        return listOf(SettingNode.Variant(
            selector = field(TYPE, FieldType.CHOICE, choice(TYPES, "type"), "entry_type", required = true),
            cases = mapOf(
                QUESTIONS to listOf(
                    said(CONTEXT),
                    SettingNode.ListOf(QUESTIONS, s.tool("field_questions"), SettingNode.Item.Of(question, description = s.tool("schema_question")),
                        required = true, minItems = 1, summary = listOf(TEXT), description = s.tool("schema_questions"))
                ),
                TEXT_HOLES to listOf(
                    SettingNode.ListOf(SEGMENTS, s.tool("field_segments"), SettingNode.Item.Of(listOf(
                        id, text(TEXT, TextLength.UNLIMITED, "segment_text"), text(ANSWER, TextLength.MEDIUM, "hole_answer"), texts(ACCEPTED, TextLength.MEDIUM)
                    ), description = s.tool("schema_segment")), required = true, minItems = 1, summary = listOf(TEXT, ANSWER), description = s.tool("schema_segments")),
                    others(SHOWN)
                ),
                IMAGE_HOLES to listOf(
                    field(IMAGE, FieldType.FILE, IMAGE_CONFIG, required = true),
                    SettingNode.ListOf(ZONES, s.tool("field_zones"), SettingNode.Item.Of(FieldTypeSettings.zoneNodes(s::shared, listOf(
                        text(ANSWER, TextLength.MEDIUM, "zone_answer", required = true), texts(ACCEPTED, TextLength.MEDIUM)
                    ), idRequired = false), description = s.tool("schema_zone")), required = true, minItems = 1, summary = listOf(ANSWER), description = s.tool("schema_zones"), drawnOn = IMAGE),
                    others(HIDDEN)
                )
            ),
            descriptions = TYPES.associateWith { s.tool("schema_type_$it") }
        ))
    }
}

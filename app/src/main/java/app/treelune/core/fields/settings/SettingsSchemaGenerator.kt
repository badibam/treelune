package app.treelune.core.fields.settings

import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FieldValueSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * The JSON schema of a config, generated from its declaration, so that no config schema is
 * written by hand.
 *
 * Each shape turns into the JSON Schema construct it stands for: a field into its value's schema
 * (FieldValueSchema.forReader, with its default), a group into an object, a list into an array,
 * a variant into a oneOf whose branches each hold the whole object for one option. Sections
 * vanish: they only group settings on the screen.
 */
object SettingsSchemaGenerator {

    /** Custom keyword marking a secret setting: never sent to the AI, never logged. */
    const val SECRET = "secret"

    /**
     * Custom keyword marking a list of field definitions: what the model reads of it is spelled
     * out once in the prompt, not in every schema that holds one (SchemaNotation).
     */
    const val FIELD_DEFINITIONS = "field_definitions"

    /**
     * Custom keyword naming an object that stands in several places of one schema: the model
     * reads it once, under this name, at the end of the schema (SchemaNotation).
     */
    const val DEFINITION = "definition"

    /**
     * @param nodes The declaration
     * @param text The shared string of a key (s::shared), for what the schema says of a value
     * @throws IllegalStateException when two settings of one object share a name: the one
     *   declared last would silently replace the other
     */
    fun generate(nodes: List<SettingNode>, text: (String) -> String): JSONObject = objectOf(nodes, text)

    private fun objectOf(nodes: List<SettingNode>, text: (String) -> String): JSONObject {
        val flat = flatten(nodes)
        val variant = flat.filterIsInstance<SettingNode.Variant>().firstOrNull()
            ?: return plainObject(flat, text)

        // One branch per option: the object as it is when that option is chosen, the selector
        // held to it. Another variant among the nodes branches again inside each.
        val others = flat - variant
        val branches = JSONArray()
        variant.cases.forEach { (option, caseNodes) ->
            val selector = variant.selector.copy(required = true)
            val branch = objectOf(others + selector + caseNodes, text)
            pin(branch, selector.definition.name, option)
            variant.descriptions[option]?.let { branch.put("description", it) }
            variant.definitions[option]?.let { branch.put(DEFINITION, it) }
            branches.put(branch)
        }
        return JSONObject().put("type", "object").put("oneOf", branches)
    }

    /**
     * The selector [name] held to [option] in [branch]: in its properties, or in each of its own
     * branches when a variant of the case branched it again (a step's end inside a step).
     */
    private fun pin(branch: JSONObject, name: String, option: String) {
        val properties = branch.optJSONObject("properties")
        if (properties != null) {
            properties.getJSONObject(name).put("const", option)
            return
        }
        val nested = branch.getJSONArray("oneOf")
        for (i in 0 until nested.length()) pin(nested.getJSONObject(i), name, option)
    }

    private fun plainObject(nodes: List<SettingNode>, text: (String) -> String): JSONObject {
        val properties = JSONObject()
        val required = JSONArray()

        nodes.forEach { node ->
            val (name, isRequired, schema) = when (node) {
                is SettingNode.Field -> Triple(node.definition.name, node.required, fieldSchema(node, text))
                is SettingNode.Group -> Triple(node.name, node.required, objectOf(node.nodes, text)
                    .also { schema ->
                        if (node.labelForModel) schema.put("title", node.label)
                        node.description?.let { schema.put("description", it) }
                        node.definition?.let { schema.put(DEFINITION, it) }
                    })
                is SettingNode.ListOf -> Triple(node.name, node.required, listSchema(node, text))
                is SettingNode.Condition -> Triple(node.name, node.required, conditionSchema(node, text))
                is SettingNode.Term -> Triple(node.name, node.required, termSchema(node, text))
                is SettingNode.Selection -> Triple(node.name, node.required, selectionSchema(node, text))
                is SettingNode.Sort -> Triple(node.name, false, sortSchema(text).put("title", node.label).put("description", node.description))
                is SettingNode.Period -> Triple(node.name, node.required, periodSchema(node, text))
                is SettingNode.Instant -> Triple(node.name, node.required, instantSchema()
                    .put("title", node.label)
                    .put("description", node.description + " " + text("instant_schema_description").format(node.reference)))
                is SettingNode.Instants -> Triple(node.name, node.required, instantsSchema(node, text))
                is SettingNode.RowValues -> Triple(node.name, false, JSONObject().put("type", "object").put("title", node.label).put("description", node.description))
                is SettingNode.FieldValues -> Triple(node.name, false, fieldValuesSchema(node, text))
                is SettingNode.Variant, is SettingNode.Section -> error("flattened before")
            }
            check(!properties.has(name)) { "Setting '$name' is declared twice in one object" }
            properties.put(name, schema)
            if (isRequired) required.put(name)
        }

        return JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("additionalProperties", false)
            .also { if (required.length() > 0) it.put("required", required) }
    }

    private fun fieldSchema(field: SettingNode.Field, text: (String) -> String): JSONObject =
        valueOfDefinedSchema(field)
            ?: (if (field.anyValue) JSONObject().put("type", JSONArray().put("string").put("number").put("boolean").put("array"))
                .put("title", field.definition.displayName).apply { field.definition.description?.let { put("description", it) } } else null)
            ?: FieldValueSchema.forReader(field.definition, text).also { schema ->
            field.default?.let { schema.put("default", it) }
            if (field.secret) schema.put(SECRET, true)
        }

    /**
     * A value of the field being defined, of its type whatever its config: a choice's options and
     * a reference's shape are set beside it, so either shape is taken here and the service checks
     * the value against the field itself (FieldConfigValidator).
     */
    private fun valueOfDefinedSchema(field: SettingNode.Field): JSONObject? {
        if (!field.valueOfDefined) return null
        val schema = if (field.definition.type == FieldType.CHOICE) {
            // One option, or a list of them for a multiple choice or a ranking
            JSONObject().put("type", org.json.JSONArray().put("string").put("array"))
        } else if (field.definition.type == FieldType.REFERENCE) {
            // One reference, or a list of them for a multiple reference
            JSONObject().put("type", org.json.JSONArray().put("object").put("array"))
        } else {
            // A number's decimals are a precision rounded at the write, which its schema does
            // not hold: any will do to write it
            val decimals = if (field.definition.type == FieldType.NUMERIC || field.definition.type == FieldType.RANGE) mapOf("decimals" to 0) else null
            FieldValueSchema.of(field.definition.copy(description = null, config = decimals))
        }
        schema.put("title", field.definition.displayName)
        field.definition.description?.let { schema.put("description", it) }
        return schema
    }

    private fun listSchema(list: SettingNode.ListOf, text: (String) -> String): JSONObject {
        val items = when (val item = list.item) {
            is SettingNode.Item.Of -> objectOf(item.nodes, text).also { schema ->
                item.description?.let { schema.put("description", it) }
                item.definition?.let { schema.put(DEFINITION, it) }
            }
            is SettingNode.Item.Value -> FieldValueSchema.forReader(item.definition, text)
        }
        return JSONObject()
            .put("type", "array")
            .put("title", list.label)
            .put("items", items)
            .also {
                list.description?.let { description -> it.put("description", description) }
                if (list.minItems > 0) it.put("minItems", list.minItems)
                if (list.distinct) it.put("uniqueItems", true)
                if (list.fieldDefinitions) it.put(FIELD_DEFINITIONS, true)
            }
    }

    /**
     * A condition: its operator among the known ones, each side an object the service reads as a
     * field or a term (Condition.fromJson), which the description spells out; or a combination of
     * conditions, `all` or `any`, each part checked by the service (Conditions.combinationProblem).
     */
    private fun conditionSchema(node: SettingNode.Condition, text: (String) -> String): JSONObject = JSONObject()
        .put("type", "object")
        .put("title", node.label)
        .put("description", text(when {
            node.onRow -> "condition_schema_row_description"
            else -> "condition_schema_description"
        }) + (if (node.onRow) "" else " " + text("reading_group_schema")) + (if (node.entry) " " + text("condition_schema_entry_description") else ""))
        .put("properties", JSONObject()
            .put("left", JSONObject().put("type", "object"))
            .put("op", JSONObject().put("type", "string").put("enum", JSONArray(app.treelune.core.fields.FilterOperator.entries.map { it.key })))
            .put("right", JSONObject().put("type", JSONArray().put("object").put("array")))
            .put(app.treelune.core.conditions.Conditions.ALL, JSONObject().put("type", "array").put("items", JSONObject().put("type", "object")))
            .put(app.treelune.core.conditions.Conditions.ANY, JSONObject().put("type", "array").put("items", JSONObject().put("type", "object"))))
        .put("additionalProperties", false)

    /**
     * A term: one key, the kind among those offered, its value as the brick stores it (Term);
     * the description spells out each kind's form.
     */
    private fun termSchema(node: SettingNode.Term, text: (String) -> String): JSONObject {
        val properties = JSONObject()
        val forms = node.kinds.sortedBy { it.ordinal }.map { kind ->
            properties.put(kind.key, when (kind) {
                app.treelune.core.terms.Term.Kind.CONSTANT -> node.value?.let { FieldValueSchema.of(it) }
                    ?: JSONObject().put("type", JSONArray().put("number").put("string").put("boolean").put("array"))
                app.treelune.core.terms.Term.Kind.VARIABLE -> JSONObject().put("type", "string")
                app.treelune.core.terms.Term.Kind.READING -> JSONObject().put("type", "object")
                app.treelune.core.terms.Term.Kind.SELF -> JSONObject().put("type", "string")
                app.treelune.core.terms.Term.Kind.DRAW -> JSONObject().put("type", "object")
            })
            // A variable's value names its key beside the variable, a link of the element its type beside self
            if (kind == app.treelune.core.terms.Term.Kind.VARIABLE) properties.put(app.treelune.core.terms.Term.VARIABLE_VALUE, JSONObject().put("type", "string"))
            if (kind == app.treelune.core.terms.Term.Kind.SELF) properties.put(app.treelune.core.terms.Term.SELF_TYPE, JSONObject().put("type", "string"))
            // A file's reading follows one entry's field, said apart
            if (kind == app.treelune.core.terms.Term.Kind.READING && node.value?.type == app.treelune.core.fields.FieldType.FILE) text("term_schema_reading_file")
            else text("term_schema_${kind.key}")
        }
        return JSONObject()
            .put("type", "object")
            .put("title", node.label)
            .put("description", text("term_schema_description").format(forms.joinToString(" ; ")) +
                if (app.treelune.core.terms.Term.Kind.READING in node.kinds && node.value?.type != app.treelune.core.fields.FieldType.FILE) " " + text("reading_group_schema") else "")
            .put("properties", properties)
            .put("additionalProperties", false)
    }

    /**
     * Entries of one tool, without a period: its target, its filters, the fields kept, and when it
     * reads in order (`ordered`), its sort and its limit.
     */
    private fun selectionSchema(node: SettingNode.Selection, text: (String) -> String): JSONObject = JSONObject()
        .put("type", "object")
        .put("title", node.label)
        .put("description", text("selection_schema_description"))
        .put("properties", JSONObject()
            .put("target", JSONObject().put("type", "object"))
            .apply { if (node.views) put("view", JSONObject().put("type", "string").put("description", text("selection_schema_view"))) }
            .put("filters", JSONObject().put("type", "array").put("items", JSONObject().put("type", "object")))
            .put("fields", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
            .apply { if (node.ordered) put("sort", sortSchema(text)).put("limit", limitSchema(text)) })
        .put("required", JSONArray().put("target"))
        .put("additionalProperties", false)

    /** The count of a selection's entries kept, the first of its order. */
    fun limitSchema(text: (String) -> String): JSONObject = JSONObject()
        .put("type", "integer")
        .put("minimum", 1)
        .put("description", text("limit_schema_description"))

    /** The order of a selection's entries: its keys, each a field of its tool and a direction (EntrySort). */
    fun sortSchema(text: (String) -> String): JSONObject = JSONObject()
        .put("type", "array")
        .put("description", text("sort_schema_description"))
        .put("items", JSONObject()
            .put("type", "object")
            .put("properties", JSONObject()
                .put(app.treelune.core.fields.EntrySort.FIELD, JSONObject().put("type", "string"))
                .put(app.treelune.core.fields.EntrySort.DIRECTION, JSONObject().put("type", "string").put("enum", JSONArray(app.treelune.core.fields.EntrySort.DIRECTIONS))))
            .put("required", JSONArray().put(app.treelune.core.fields.EntrySort.FIELD).put(app.treelune.core.fields.EntrySort.DIRECTION))
            .put("additionalProperties", false))

    /**
     * A period: each bound a relative date, an object, or a fixed instant, which the model writes
     * in ISO 8601 like every instant (FieldValueSchema.EPOCH_MILLIS).
     */
    private fun periodSchema(node: SettingNode.Period, text: (String) -> String): JSONObject {
        return JSONObject()
            .put("type", "object")
            .put("title", node.label)
            .put("description", text("period_schema_description"))
            .put("properties", JSONObject().put("start", instantSchema()).put("end", instantSchema()))
            .put("additionalProperties", false)
    }

    /** An instant: a relative date, an object, or a fixed one, which the model writes in ISO 8601. */
    private fun instantSchema(): JSONObject = JSONObject()
        .put("type", JSONArray().put("object").put("integer")).put("format", FieldValueSchema.EPOCH_MILLIS)

    /** A list of instants, each a relative date only: no fixed date to write in ISO 8601. */
    private fun instantsSchema(node: SettingNode.Instants, text: (String) -> String): JSONObject = JSONObject()
        .put("type", "array")
        .put("title", node.label)
        .put("description", text("instants_schema_description"))
        .put("items", JSONObject()
            .put("type", "object")
            .put("properties", JSONObject().put(app.treelune.core.selection.TimePoint.RELATIVE, JSONObject()))
            .put("required", JSONArray().put(app.treelune.core.selection.TimePoint.RELATIVE))
            .put("additionalProperties", false))

    /**
     * Values keyed by the names of fields the config defines beside it: which fields, and what
     * each takes, is the config's to say, so any key is taken here and the service checks each
     * value against its field (ConfigFieldValues).
     */
    private fun fieldValuesSchema(node: SettingNode.FieldValues, text: (String) -> String): JSONObject = JSONObject()
        .put("type", "object")
        .put("title", node.label)
        .put("description", listOfNotNull(node.description, text("field_values_schema_description").format(node.fields)).joinToString(" "))

    /** The nodes stored in one object: sections opened, since they store nothing of their own. */
    internal fun flatten(nodes: List<SettingNode>): List<SettingNode> = nodes.flatMap { node ->
        if (node is SettingNode.Section) flatten(node.nodes) else listOf(node)
    }
}

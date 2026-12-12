package app.treelune.core.fields.settings

import android.content.Context
import app.treelune.core.fields.FieldType
import app.treelune.core.strings.Strings
import app.treelune.core.validation.Schema
import app.treelune.core.validation.SchemaCategory
import app.treelune.core.validation.SchemaProvider

/**
 * The schema of a field definition of one type ("field_type_TEXT"…), generated from
 * FieldTypeSettings: what the AI asks for before defining a field, and what a field definition
 * is checked against.
 */
object FieldTypeSchemas : SchemaProvider {

    private const val PREFIX = "field_type_"

    override fun getSchema(schemaId: String, context: Context, toolInstanceId: String?): Schema? {
        val type = FieldType.entries.firstOrNull { PREFIX + it.name == schemaId } ?: return null
        val s = Strings.`for`(context = context)
        return Schema(
            id = schemaId,
            displayName = s.shared("field_type_${type.name.lowercase()}_display_name"),
            description = s.shared("field_type_${type.name.lowercase()}_description"),
            category = SchemaCategory.FIELD_TYPE,
            content = SettingsSchemaGenerator.generate(FieldTypeSettings.definitionNodes(s::shared, listOf(type)), s::shared).toString()
        )
    }

    override fun getAllSchemaIds(): List<String> = FieldType.entries.map { PREFIX + it.name }

    /**
     * The schema of any field definition, whatever its type: an element of a config's
     * extra_fields, with the settings its tool type adds to it, [own] (ToolTypeContract.userFieldNodes).
     */
    fun anyDefinition(context: Context, own: List<SettingNode> = emptyList()): String {
        val s = Strings.`for`(context = context)
        return SettingsSchemaGenerator.generate(FieldTypeSettings.definitionNodes(s::shared) + own, s::shared).toString()
    }
}

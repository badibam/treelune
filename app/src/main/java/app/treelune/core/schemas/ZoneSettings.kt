package app.treelune.core.schemas

import android.content.Context
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.fields.settings.SettingsSchemaGenerator
import app.treelune.core.strings.Strings
import app.treelune.core.validation.Schema
import app.treelune.core.validation.SchemaCategory

/**
 * A zone's settings, declared with the fields (docs/DATA.md): what a zone stores
 * beside its identity and its place in the list. Its schema, "zone_config", is generated from here,
 * and ZoneService checks every write against it.
 */
object ZoneSettings {

    const val SCHEMA_ID = "zone_config"

    /** Where the icon picker starts for a zone: the themes zones are usually made of. */
    val SUGGESTED_ICONS = listOf(
        "heart", "dumbbell", "briefcase", "house", "wallet", "graduation-cap",
        "users", "leaf", "book-open", "utensils", "plane", "music", "palette", "folder"
    )

    /** A zone's look (Looks): its icon optional, its tile on the home screen 4×1 until a size is chosen, every size open, the long strips of icons included. */
    val LOOK = app.treelune.core.look.LookSpec(
        nameKey = "name",
        nameLabel = "label_zone_name",
        schemaPrefix = "zone_schema_",
        defaultSize = app.treelune.core.look.TileSize.of(4, 1),
        defaultIcon = null,
        suggestedIcons = SUGGESTED_ICONS,
        sizes = app.treelune.core.look.TileSize.ZONE
    )

    fun nodes(context: Context): List<SettingNode> {
        val s = Strings.`for`(context = context)
        fun field(name: String, labelKey: String, type: FieldType, length: TextLength, required: Boolean = false) =
            SettingNode.Field(
                FieldDefinition(name, s.shared(labelKey), s.shared("zone_schema_$name"), type, false, mapOf("length" to length.name)),
                required = required
            )
        return listOf(
            // Its name, description, icon, colour, texture and mode, checked by Looks
            *app.treelune.core.look.Looks.nodes(LOOK, s::shared).toTypedArray(),
            // One of the zone groups of the main screen
            field("group", "label_zone_group", FieldType.TEXT, TextLength.SHORT),
            // The groups the zone's tools are sorted into
            SettingNode.ListOf("tool_groups", s.shared("label_tool_groups"),
                SettingNode.Item.Value(FieldDefinition("tool_group", s.shared("label_tool_group"), s.shared("zone_schema_tool_groups"),
                    FieldType.TEXT, false, mapOf("length" to TextLength.SHORT.name))),
                distinct = true, description = s.shared("zone_schema_tool_groups_list")),
            // The pieces its tile shows, in order, each in its form and with its gesture (TilePieces);
            // each is checked by the service to be a piece of the zone, and its gesture one of its own (PieceCheck)
            SettingNode.ListOf(app.treelune.core.look.TilePieces.KEY, s.shared("label_zone_tile_pieces"),
                SettingNode.Item.Of(listOf(
                    SettingNode.Field(FieldDefinition(app.treelune.core.look.TilePieces.ID, s.shared("label_zone_tile_piece"), s.shared("zone_schema_tile_piece_id"),
                        FieldType.TEXT, false, mapOf("length" to TextLength.SHORT.name)), required = true),
                    SettingNode.Field(FieldDefinition(app.treelune.core.look.TilePieces.FORM, s.shared("label_zone_tile_piece_form"), s.shared("zone_schema_tile_piece_form"),
                        FieldType.CHOICE, false, mapOf("options" to app.treelune.core.fields.ChoiceSettings.storedOptions(
                            app.treelune.core.look.TilePieces.Form.entries.map { it.key },
                            app.treelune.core.look.TilePieces.Form.entries.associate { it.key to s.shared("zone_tile_piece_form_${it.key}") }))),
                        required = true, default = app.treelune.core.look.TilePieces.Form.ICON.key),
                    SettingNode.Field(FieldDefinition(app.treelune.core.look.TilePieces.GESTURE, s.shared("label_zone_tile_piece_gesture"), s.shared("zone_schema_tile_piece_gesture"),
                        FieldType.TEXT, false, mapOf("length" to TextLength.SHORT.name)))
                ), description = s.shared("zone_schema_tile_piece")),
                summary = listOf(app.treelune.core.look.TilePieces.ID), description = s.shared("zone_schema_tile_pieces")),
            // Its pieces drawn in icons rather than in text
            SettingNode.Field(
                FieldDefinition(app.treelune.core.look.TilePieces.ICONS, s.shared("label_zone_tile_pieces_icons"), s.shared("zone_schema_tile_pieces_icons"), FieldType.BOOLEAN, false, null),
                required = true, default = false
            ),
            // The columns of its gathered readouts, the home screen's unless set
            SettingNode.Field(
                FieldDefinition(app.treelune.core.readouts.ReadoutColumns.KEY, s.shared("label_zone_readout_columns"), s.shared("zone_schema_readout_columns"), FieldType.CHOICE, false,
                    mapOf("options" to app.treelune.core.fields.ChoiceSettings.storedOptions(app.treelune.core.readouts.ReadoutColumns.ZONE_VALUES,
                        app.treelune.core.readouts.ReadoutColumns.ZONE_VALUES.associateWith { s.shared("readout_columns_$it") }))),
                required = true, default = app.treelune.core.readouts.ReadoutColumns.HOME
            ),
            // Whether the AI asks before changing what the zone holds; a person alone changes it
            SettingNode.Field(
                FieldDefinition("validate", s.shared("label_zone_validate"), s.shared("zone_schema_validate"), FieldType.BOOLEAN, false, null),
                required = true, default = false
            )
        )
    }

    fun schema(context: Context): Schema {
        val s = Strings.`for`(context = context)
        return Schema(
            id = SCHEMA_ID,
            displayName = s.shared("zone_config_schema_display_name"),
            description = s.shared("zone_config_schema_description"),
            category = SchemaCategory.ZONE_CONFIG,
            content = SettingsSchemaGenerator.generate(nodes(context), s::shared).toString()
        )
    }
}

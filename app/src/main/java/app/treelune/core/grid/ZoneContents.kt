package app.treelune.core.grid

import android.content.Context
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.Zone
import app.treelune.core.fields.EntryFields
import app.treelune.core.themes.IconColor
import app.treelune.core.themes.Texture
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * What a zone holds, as the AI reads it to understand and extend an organisation (ZONE_CONTENTS):
 * its sections in the zone's order, the ungrouped one last, each with every tile of its grid —
 * tools, variables, routines, Tasks, readouts — in reading order (row by row, left to right),
 * each with its kind, its name, its size and its look; then the zone's events. The zones in the
 * home screen's order: its groups', the ungrouped last, each in reading order. A tool also gives
 * its type, its description and the keys of its fields ([fieldKeys]), the type's and the user's
 * alike, by which its entries are read; a field's whole definition is its schema's.
 */
class ZoneContents(private val context: Context) {

    private val database = AppDatabase.getDatabase(context)

    /** The zones in the home screen's order, [zoneGroups] its groups; [only] one zone alone. */
    suspend fun read(zoneGroups: List<String>, only: String?): List<Map<String, Any?>> {
        val zones = database.zoneDao().getAllZones().filter { only == null || it.id == only }
        return ordered(zones, zoneGroups).map { zone(it) }
    }

    private suspend fun zone(zone: Zone): Map<String, Any?> {
        val groups = ToolPositions.zoneGroups(zone.tool_groups)
        val tiles = tiles(zone.id)
        val sections = (groups.map { it as String? } + null).mapNotNull { section ->
            // The shown tiles, then the hidden part's, each in reading order
            val held = tiles.filter { ToolPositions.section(it.group, groups) == section }.sortedWith(compareBy({ it.hidden }, { it.row }, { it.column }))
            if (held.isEmpty() && section == null) null
            else mapOf<String, Any?>("group" to section, "tiles" to held.map { it.described })
        }
        return buildMap<String, Any?> {
            put("id", zone.id)
            put("name", zone.name)
            put("description", zone.description)
            put("group", zone.group)
            if (zone.hidden) put("hidden", true)
            put("tile_size", zone.tile_size)
            put("icon_name", zone.icon_name)
            put(IconColor.KEY, zone.icon_color)
            put(Texture.KEY, zone.texture)
            put(app.treelune.core.look.TileParts.KEY, app.treelune.core.look.TileParts.toList(app.treelune.core.look.TileParts.read(zone.tile_parts)))
            put("sections", sections)
            put("events", database.eventDao().getByZone(zone.id).map { mapOf("id" to it.id, "name" to it.name, "description" to it.description) })
        }
    }

    /** One tile: its section's group, whether it is hidden, its place, and what is said of it, `hidden` true for a hidden one. */
    private class Tile(val group: String?, val hidden: Boolean, val column: Int, val row: Int, described: Map<String, Any?>) {
        val described: Map<String, Any?> = if (hidden) described + ("hidden" to true) else described
    }

    private fun look(kind: String, id: String, name: String, mode: String, icon: String?, color: String?, texture: String?, show: String, spec: app.treelune.core.look.LookSpec, more: Map<String, Any?> = emptyMap()): Map<String, Any?> {
        val shown = app.treelune.core.look.TileShow.read(show) ?: spec.defaultShow
        val left = spec.laid(shown, app.treelune.core.look.TileSize.ofStored(mode)).left
        return linkedMapOf<String, Any?>("kind" to kind, "id" to id, "name" to name) + more +
            mapOf("tile_size" to mode, "icon_name" to icon, IconColor.KEY to color, Texture.KEY to texture,
                app.treelune.core.look.TileShow.KEY to app.treelune.core.look.TileShow.toMap(shown)) +
            (if (left.isEmpty()) emptyMap() else mapOf(app.treelune.core.look.TileShow.NOT_SHOWN to left))
    }

    private suspend fun tiles(zoneId: String): List<Tile> {
        val tools = database.toolInstanceDao().getToolInstancesByZone(zoneId).map { tool ->
            val config = JSONObject(tool.config_json)
            val extra = config.optJSONArray("extra_fields")?.let { fields -> (0 until fields.length()).map { fields.getJSONObject(it).getString("name") } }.orEmpty()
            val declared = ToolTypeManager.getToolType(tool.tooltype)?.getEntryFields(config, context)
                ?: throw IllegalStateException("Tool ${tool.id}: unknown type ${tool.tooltype}")
            val keys = fieldKeys(declared, extra)
            Tile(config.optString("group").takeIf { it.isNotEmpty() }, tool.hidden, tool.grid_x, tool.grid_y, look("tool", tool.id, config.optString("name"), config.optString("tile_size"),
                config.optString("icon_name").takeIf { it.isNotEmpty() }, config.optString(IconColor.KEY).takeIf { it.isNotEmpty() }, config.optString(Texture.KEY).takeIf { it.isNotEmpty() },
                app.treelune.core.look.TileShow.stored(app.treelune.core.look.Looks.read(app.treelune.core.tools.ToolConfigSettings.look(ToolTypeManager.getToolType(tool.tooltype)!!), config)),
                app.treelune.core.tools.ToolConfigSettings.look(ToolTypeManager.getToolType(tool.tooltype)!!),
                buildMap<String, Any?> {
                    put("tooltype", tool.tooltype)
                    config.optString("description").takeIf { it.isNotEmpty() }?.let { put("description", it) }
                    if (keys.isNotEmpty()) put("fields", keys)
                }))
        }
        val variables = database.variableDao().getByZone(zoneId).map {
            Tile(it.group, it.hidden, it.gridX, it.gridY, look("variable", it.id, it.label, it.tileSize, it.iconName, it.iconColor, it.texture, it.tileShow, app.treelune.core.variables.VariableLook.SPEC, mapOf("variable_name" to it.name)))
        }
        val routines = database.aiDao().getRoutinesByZone(zoneId).map {
            Tile(it.group, it.hidden, it.gridX, it.gridY, look("routine", it.id, it.name, it.tileSize, it.iconName, it.iconColor, it.texture, it.tileShow, app.treelune.core.ai.data.RoutineSettings.LOOK, mapOf("is_enabled" to it.isEnabled)))
        }
        val tasks = database.taskDao().getByZone(zoneId).map {
            Tile(it.group, it.hidden, it.gridX, it.gridY, look("task", it.id, it.name, it.tileSize, it.iconName, it.iconColor, it.texture, it.tileShow, app.treelune.core.tasks.TaskSettings.LOOK, mapOf("is_enabled" to it.isEnabled)))
        }
        val readouts = database.readoutDao().getByZone(zoneId).map {
            Tile(it.group, it.hidden, it.gridX, it.gridY, look("readout", it.id, it.name, it.tileSize, it.iconName, it.iconColor, it.texture, it.tileShow, app.treelune.core.readouts.ReadoutSettings.LOOK))
        }
        return tools + variables + routines + tasks + readouts
    }

    companion object {
        /** What says how a zone or a tile looks: its size, icon, colour, texture, and its blocks or its choices. */
        private val LOOK = setOf("tile_size", "icon_name", IconColor.KEY, Texture.KEY, app.treelune.core.look.TileParts.KEY, app.treelune.core.look.TileShow.KEY, app.treelune.core.look.TileShow.NOT_SHOWN)

        /**
         * A zone as [read] gives it for the snapshot the AI gets at the start: its own look, what
         * is set of it, for a new zone to match the others; its tiles without theirs, which
         * ZONE_CONTENTS gives for the zone being changed.
         */
        fun withoutTileLook(zone: Map<String, Any?>): Map<String, Any?> = zone.filterNot { (key, value) ->
            key in LOOK && (value == null || value == emptyList<Any>())
        }.mapValues { (key, value) ->
            if (key != "sections") value else (value as List<*>).map { section ->
                val held = section as Map<*, *>
                held.entries.associate { (k, v) ->
                    k.toString() to if (k == "tiles") (v as List<*>).map { tile -> (tile as Map<*, *>).filterKeys { it !in LOOK } } else v
                }
            }
        }

        /**
         * The keys of a tool's fields by where they stand in an entry, as TOOL_DATA reads them
         * (`data.value`, `extra.calories`, `state.read`): its type's [declared] and the user's
         * [extra], the same way. The app's bookkeeping is left out, and a place without a key.
         */
        fun fieldKeys(declared: EntryFields, extra: List<String>): Map<String, List<String>> = listOf(
            "data" to declared.data.map { it.definition.name },
            "extra" to extra,
            "state" to declared.state.filterNot { it.bookkeeping }.map { it.definition.name }
        ).filter { it.second.isNotEmpty() }.toMap()

        /** [zones] in the home screen's order: by section, its groups' then the ungrouped, each in reading order. */
        fun ordered(zones: List<Zone>, zoneGroups: List<String>): List<Zone> {
            val sections = zoneGroups.map { it as String? } + null
            return zones.sortedWith(compareBy<Zone>({ sections.indexOf(ZonePositions.section(it.group, zoneGroups)) }, { it.hidden }, { it.grid_y }, { it.grid_x }))
        }
    }
}

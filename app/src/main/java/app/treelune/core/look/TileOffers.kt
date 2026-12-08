package app.treelune.core.look

import app.treelune.core.database.AppDatabase

/** What each thing of a zone can show as a piece of its tile (TileOffer), read from the database. */
object TileOffers {

    /** The offer of each thing of [zoneId], by id: its tools', variables', routines', Tasks' and readouts'. */
    suspend fun ofZone(zoneId: String, database: AppDatabase): Map<String, TileOffer> = buildMap {
        database.toolInstanceDao().getToolInstancesByZone(zoneId).forEach { tool ->
            app.treelune.core.tools.ToolTypeManager.getToolType(tool.tooltype)?.let { put(tool.id, app.treelune.core.tools.ToolConfigSettings.offer(it)) }
        }
        database.variableDao().getByZone(zoneId).forEach { put(it.id, app.treelune.core.variables.VariableLook.SPEC.offer) }
        database.aiDao().getRoutinesByZone(zoneId).forEach { put(it.id, app.treelune.core.ai.data.RoutineSettings.LOOK.offer) }
        database.taskDao().getByZone(zoneId).forEach { put(it.id, app.treelune.core.tasks.TaskSettings.LOOK.offer) }
        database.readoutDao().getByZone(zoneId).forEach { put(it.id, app.treelune.core.readouts.ReadoutSettings.LOOK.offer) }
    }
}

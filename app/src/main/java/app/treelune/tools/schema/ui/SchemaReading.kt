package app.treelune.tools.schema.ui

import app.treelune.core.drawing.diagram.*
import android.content.Context
import app.treelune.core.drawing.diagram.DiagramReading
import app.treelune.core.drawing.diagram.thingsShown
import app.treelune.core.strings.Strings
import app.treelune.tools.schema.SchemaConfig
import org.json.JSONObject

/** A schema's config read for display (SchemaConfig): its diagram, with the current names and icons of its things, or why it cannot be drawn. */
suspend fun schemaReading(config: JSONObject, context: Context): DiagramReading {
    val s = Strings.`for`(tool = "schema", context = context)
    val spec = try { SchemaConfig.read(config) { s.tool(it) } } catch (e: IllegalArgumentException) { return DiagramReading.Problem(e.message.orEmpty()) }
    val things = thingsShown(spec.nodes.mapNotNull { it.thing }, context) ?: return DiagramReading.Problem(s.tool("mermaid_names_failed"))
    return DiagramReading.Drawn(spec, things)
}

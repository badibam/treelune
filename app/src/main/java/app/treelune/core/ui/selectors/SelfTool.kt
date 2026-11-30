package app.treelune.core.ui.selectors

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.terms.SelfTerms

/**
 * The tool being configured, as a reading of its own config reads it (Term.SELF_TOOL): its views,
 * which a selection offers beside the app's tools, and what `self` is there, which the conditions
 * on their rows may be compared with (« the stages of this Path », those inside this stage).
 */
class SelfTool(val keys: SelfTerms.SelfKeys, val views: List<View>) {

    /** A view of its own: its name, what the screen calls it, its rows' fields as the config being written makes them. */
    class View(val name: String, val label: String, val fields: Map<String, FieldDefinition>)

    fun view(name: String?): View? = views.firstOrNull { it.name == name }
}

/** The tool being configured, where its config reads itself; null elsewhere. */
val LocalSelfTool = androidx.compose.runtime.compositionLocalOf<SelfTool?> { null }

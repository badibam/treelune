package app.treelune.tools.path.ui

/** The pages inside a Path (Place.ToolPart), each named by what it shows: the edit of a stage's plan (`edit/<id>`). */
object PathParts {
    private const val EDIT = "edit/"

    fun edit(id: String) = "$EDIT$id"

    /** The stage whose plan a part edits; null for a part that is no edit. */
    fun editOf(part: String): String? = part.takeIf { it.startsWith(EDIT) }?.removePrefix(EDIT)
}

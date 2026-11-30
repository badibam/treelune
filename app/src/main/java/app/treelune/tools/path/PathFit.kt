package app.treelune.tools.path

/**
 * Whether the plan of a run holds in a grammar (docs/design/path-flow.md, « Changer la config »):
 * every stage of a kind the grammar has, where that kind may stand, every link of a type it has.
 * What a config change must keep for an open run, and what makes a run done copyable: computed,
 * never stored.
 */
object PathFit {

    /**
     * The first thing of the run [stages] that does not hold in [grammar], in words; null when all
     * of it does.
     *
     * @param moves Whether the states its journal names must be there too: an open run's, which it
     *   is computed from, not a copied plan's, which takes none of them
     * @param from The grammar it was written with, which names what is gone; for a plan copied, a
     *   plan field it holds a value of may be gone, its value left out, but not of another type
     */
    fun problem(stages: List<Stage>, grammar: PathGrammar, text: (String) -> String, moves: Boolean, from: PathGrammar? = null): String? {
        val byId = stages.associateBy { it.id }
        fun named(kind: String) = (from ?: grammar).kind(kind)?.name ?: kind
        for (stage in PathOrder.planOrder(stages)) {
            val kind = grammar.kind(stage.kind) ?: return text("path_fit_kind").format(stage.name, named(stage.kind))
            val parent = stage.parent?.let { byId[it] }
            if (parent == null) {
                if (kind.key != grammar.rootKind) return text("path_fit_root").format(kind.name)
            } else {
                val into = grammar.kind(parent.kind) ?: return text("path_fit_kind").format(parent.name, named(parent.kind))
                if (kind.key !in into.contains) return text("path_fit_contains").format(stage.name, kind.name, into.name)
            }
            stage.links.firstOrNull { link -> grammar.linkTypes.none { it.key == link.type } }?.let { link ->
                return text("path_fit_link").format(stage.name, from?.linkTypes?.firstOrNull { it.key == link.type }?.name ?: link.type)
            }
            if (moves) stage.moves.firstOrNull { it.state != Move.START && it.state != Move.END && kind.state(it.state) == null }
                ?.let { return text("path_fit_state").format(from?.kind(stage.kind)?.state(it.state)?.name ?: it.state, stage.name) }
            if (!moves) from?.kind(stage.kind)?.planFields?.forEach { old ->
                val now = kind.planFields.firstOrNull { it.name == old.name } ?: return@forEach
                if (now.type != old.type && stage.fields[old.name] != null) return text("path_fit_field").format(old.displayName, kind.name)
            }
        }
        return null
    }

    /** Why the run [root] heads cannot be copied into today's plan; null when it can. */
    fun copyProblem(path: PathRead, root: Stage, text: (String) -> String): String? =
        problem(path.stages.filter { it.run == root.id }, path.grammar, text, moves = false, from = path.grammarOf(root.id))
}

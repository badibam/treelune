package app.treelune.core.github

import org.json.JSONObject

/**
 * A secret of the repository a recipe needs, as its `recipe.json` declares it: its [name] under
 * `secrets`, and under `secrets_help`, when its author wrote it, where it comes from and how to
 * get it ([help]). Its value is the repository's alone: the app never sees it.
 */
data class RecipeSecret(val name: String, val help: String?) {

    /** The form a service answers. */
    fun toMap(): Map<String, Any> = buildMap {
        put(NAME, name)
        help?.let { put(HELP, it) }
    }

    companion object {
        private const val NAME = "name"
        private const val HELP = "help"

        /** The keys of a `recipe.json`, and of the spec an API keeps of it. */
        const val SECRETS = "secrets"
        const val SECRETS_HELP = "secrets_help"

        /** The secrets [spec] declares, a `recipe.json` or what an API keeps of it. */
        fun of(spec: JSONObject): List<RecipeSecret> {
            val names = spec.optJSONArray(SECRETS) ?: return emptyList()
            val help = spec.optJSONObject(SECRETS_HELP)
            return (0 until names.length()).mapNotNull { names.opt(it) as? String }
                .map { name -> RecipeSecret(name, (help?.opt(name) as? String)?.takeIf { it.isNotBlank() }) }
        }

        /** A list a service answered ([toMap]), read back; none when absent. */
        fun read(list: Any?): List<RecipeSecret> = (list as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
            .map { RecipeSecret(it[NAME] as String, it[HELP] as? String) }
    }
}

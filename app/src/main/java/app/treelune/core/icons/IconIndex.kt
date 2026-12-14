package app.treelune.core.icons

import org.json.JSONObject

/**
 * An index of icons, its tags and categories, and the names icons used to have: one pack's, as
 * its pack.json holds it (Lucide's in assets/icons/lucide, written by scripts/generate_icons.py;
 * an imported one's in the app's files, IconPacks), or the vocabulary's, every pack merged
 * ([merged]), a pack's names and categories prefixed by its id (`tabler/barbell`, `tabler/sport`),
 * Lucide's without a prefix. Holds no Android type, so the search the picker and the AI share is
 * tested as it runs.
 *
 * @property packs The packs it holds, Lucide first
 */
class IconIndex(
    val version: String,
    val icons: List<Icon>,
    val categories: List<Category>,
    private val aliases: Map<String, String>,
    val packs: List<Pack> = emptyList()
) {
    /**
     * An icon: its stored name, its words, its categories, the pack it comes from, and for one in
     * its own colours drawn in pixels, how many it is across ([pixel], found at the import).
     */
    data class Icon(val name: String, val tags: List<String>, val categories: List<String>, val pack: String = LUCIDE, val pixel: Int? = null)

    /** A category, the icon that stands for it in the picker, and the pack it belongs to. */
    data class Category(val id: String, val icon: String, val count: Int, val pack: String = LUCIDE)

    /**
     * A pack as its pack.json describes it: its [id], fixed at its creation (the prefix of its
     * stored names), its [name] shown, its [credit] or licence in words, whether every theme
     * [restyle]s its icons, and the [pixel] grid it is drawn on, null for a drawing of any grid.
     */
    data class Pack(val id: String, val name: String, val credit: String, val restyle: Boolean, val pixel: Int?, val count: Int)

    /**
     * One search: the best [matches] and how many there were in all, spread by category so a
     * search too wide to list says where to narrow it.
     */
    data class SearchResult(
        val total: Int,
        val matches: List<Icon>,
        val countByCategory: Map<String, Int>,
        val countByPack: Map<String, Int> = emptyMap()
    ) {
        val truncated: Boolean get() = matches.size < total
    }

    private val byName = icons.associateBy { it.name }
    private val categoryIds = categories.map { it.id }.toSet()

    /** Whether [id] is one of the categories (a pack's prefixed by its id). */
    fun isCategory(id: String): Boolean = id in categoryIds

    /** The pack of the icon [name] stored, null for a name of none. */
    fun packOf(name: String): Pack? = byName[name]?.let { icon -> packs.firstOrNull { it.id == icon.pack } }

    /** How many pixels across the picture [name] stored is drawn in, null for any other icon. */
    fun pixelOf(name: String): Int? = byName[name]?.pixel

    /**
     * The current name of the icon [name] designates, or null when it designates none.
     *
     * A former name leads to the icon it became: Lucide renames icons now and then, and a name
     * stored before, or learned by the model before, still finds its icon.
     */
    fun resolve(name: String): String? = when {
        name in byName -> name
        else -> aliases[name]
    }

    /**
     * Icons in any of [categories] (all of them when empty) whose name or tags hold any of the
     * words of [query] (every icon when empty), best first, at most [limit].
     *
     * Ranking, per word: the name itself, then a name containing the word, then a tag equal to
     * it, then a tag containing it. An icon is scored on its best word, then on how many words
     * it matched, so a search by synonyms puts first what answers most of them.
     */
    fun search(query: List<String>, categories: List<String>, limit: Int, packs: List<String> = emptyList()): SearchResult {
        val words = query.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val inPacks = if (packs.isEmpty()) icons else icons.filter { it.pack in packs }
        val inCategories = if (categories.isEmpty()) inPacks
        else inPacks.filter { icon -> icon.categories.any { it in categories } }

        val scored = inCategories.mapNotNull { icon ->
            if (words.isEmpty()) return@mapNotNull icon to (0 to 0)
            val ranks = words.mapNotNull { rank(icon, it) }
            if (ranks.isEmpty()) null else icon to (ranks.min() to -ranks.size)
        // Lucide first, then each pack in its order, best first within each
        }.sortedWith(compareBy({ packOrder[it.first.pack] ?: 0 }, { it.second.first }, { it.second.second }, { it.first.name }))

        val countByCategory = scored
            .flatMap { (icon, _) -> icon.categories }
            .groupingBy { it }
            .eachCount()
            .toList()
            .sortedByDescending { it.second }
            .toMap()

        return SearchResult(
            total = scored.size,
            matches = scored.take(limit).map { it.first },
            countByCategory = countByCategory,
            countByPack = scored.groupingBy { it.first.pack }.eachCount()
        )
    }

    private val packOrder = packs.withIndex().associate { it.value.id to it.index }

    /** How well [icon] answers [word]: lower is better, null when it does not; a pack's name read without its prefix. */
    private fun rank(icon: Icon, word: String): Int? {
        val name = icon.name.substringAfter('/')
        return when {
            name == word -> 0
            name.split('-').contains(word) -> 1
            name.contains(word) -> 2
            icon.tags.any { it.lowercase() == word } -> 3
            icon.tags.any { it.lowercase().contains(word) } -> 4
            else -> null
        }
    }

    companion object {
        /** The id of the pack built in, whose names have no prefix. */
        const val LUCIDE = "lucide"

        /**
         * Parse a pack.json, its names as written (unprefixed). A pack without its own id is
         * Lucide's; without `restyle`, a pack is restyled.
         */
        fun parse(json: String): IconIndex {
            val root = JSONObject(json)
            val id = root.optString("id").ifEmpty { LUCIDE }

            val iconsArray = root.getJSONArray("icons")
            val icons = (0 until iconsArray.length()).map { i ->
                val o = iconsArray.getJSONObject(i)
                Icon(
                    name = o.getString("name"),
                    tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                    categories = o.optJSONArray("categories")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                    pack = id,
                    pixel = o.optInt("pixel", 0).takeIf { it > 0 }
                )
            }

            val counts = icons.flatMap { it.categories }.groupingBy { it }.eachCount()
            val categoriesArray = root.optJSONArray("categories") ?: org.json.JSONArray()
            val categories = (0 until categoriesArray.length()).map { i ->
                val o = categoriesArray.getJSONObject(i)
                val category = o.getString("id")
                Category(id = category, icon = o.optString("icon"), count = counts[category] ?: 0, pack = id)
            }

            val aliasesObject = root.optJSONObject("aliases") ?: JSONObject()
            val aliases = aliasesObject.keys().asSequence().associateWith { aliasesObject.getString(it) }
            val pack = Pack(id, root.optString("name").ifEmpty { id }, root.optString("credit"),
                root.optBoolean("restyle", true), root.optInt("pixel", 0).takeIf { it > 0 }, icons.size)
            return IconIndex(root.optString("version"), icons, categories, aliases, listOf(pack))
        }

        /**
         * The vocabulary: [lucide] as it is, then each of [packs], its names and categories
         * prefixed by its id; a former name is Lucide's alone.
         */
        fun merged(lucide: IconIndex, packs: List<IconIndex>): IconIndex {
            val prefixed = packs.map { pack ->
                val id = pack.packs.single().id
                pack.icons.map { it.copy(name = "$id/${it.name}", categories = it.categories.map { c -> "$id/$c" }) } to
                    pack.categories.map { it.copy(id = "$id/${it.id}", icon = if (it.icon.isEmpty()) "" else "$id/${it.icon}") }
            }
            return IconIndex(lucide.version, lucide.icons + prefixed.flatMap { it.first }, lucide.categories + prefixed.flatMap { it.second },
                lucide.aliases, lucide.packs + packs.flatMap { it.packs })
        }
    }
}

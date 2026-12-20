package app.treelune.core.fields

import app.treelune.core.files.FileKind

/**
 * A FILE field's value and settings (docs/DATA.md, « FILE »): its value is always a list of file
 * ids, in their order, even for one; its config says the kinds of file it takes and may cap how
 * many it holds.
 */
object FileField {

    /** The config key of the kinds it takes, a list of FileKind names, at least one. */
    const val KINDS = "kinds"

    /** The config key of the most files a value holds; absent, no limit. */
    const val MAX = "max"

    /**
     * The config key of where its files are: [COPIED], kept by the app (absent, the default), or
     * [LINKED], files of the phone in a folder opened to the app, read where they are (LinkedFiles,
     * docs/DATA.md, « Linked files »), a sound or a video only.
     */
    const val STORAGE = "storage"
    const val COPIED = "copied"
    const val LINKED = "linked"

    /**
     * The config key of how its files show in a list of entries (a card of Notes, of a List, of
     * the Agenda…): [SMALL] (absent, the default), every file in a row at a thumbnail's height;
     * or [LARGE], for a field taking images or videos, the first one the whole width at its own
     * proportions, the others in a row under it. A tile, a table's column and the history keep
     * the short form, inert (FileAbbreviation).
     */
    const val LIST_SIZE = "list_size"
    const val SMALL = "small"
    const val LARGE = "large"

    /** The kinds [LARGE] is offered and accepted for: those that show the whole width. */
    val LARGE_KINDS = listOf(FileKind.IMAGE, FileKind.VIDEO)

    /** Whether a field of [config] shows large in a list: set so, and taking images or videos. */
    fun large(config: Map<String, Any>?): Boolean = config?.get(LIST_SIZE) == LARGE && kinds(config).any { it in LARGE_KINDS }

    /** The kinds a field may take: those the field's input knows how to add and show. */
    val FIELD_KINDS = listOf(FileKind.IMAGE, FileKind.AUDIO, FileKind.VIDEO, FileKind.TEXT)

    /** The kinds a field of [config] takes; none when its config does not say. */
    fun kinds(config: Map<String, Any>?): List<FileKind> =
        (config?.get(KINDS) as? List<*>).orEmpty().mapNotNull { name -> FileKind.entries.firstOrNull { it.name == name } }

    /** The config of a field taking [kinds], at most [max] files. */
    fun config(kinds: List<FileKind>, max: Int? = null): Map<String, Any> =
        listOfNotNull(KINDS to kinds.map { it.name }, max?.let { MAX to it }).toMap()

    /** Whether a field of [config] links the phone's files rather than keeping copies. */
    fun linked(config: Map<String, Any>?): Boolean = config?.get(STORAGE) == LINKED

    /** The most files a field of [config] holds, null for no limit. */
    fun max(config: Map<String, Any>?): Int? = (config?.get(MAX) as? Number)?.toInt()

    /** The ids a stored [value] holds, in their order: a list of strings, as the field stores it. */
    fun ids(value: Any?): List<String> = when (value) {
        is List<*> -> value.map { it as String }
        is org.json.JSONArray -> (0 until value.length()).map { value.getString(it) }
        null, org.json.JSONObject.NULL -> emptyList()
        else -> throw IllegalArgumentException("Not a list of file ids: $value")
    }
}

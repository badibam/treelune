package app.treelune.core.background

import android.content.Context
import app.treelune.core.database.AppDatabase
import app.treelune.core.strings.Strings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File

/**
 * The backgrounds as the app holds them in memory, for the tiles that draw them and the service
 * that writes them: the library read once (its scenes and lots by id, read again after an import
 * or a deletion), each owner's background and state read once, kept until one is written.
 */
object Backgrounds {

    /** A background ready to draw: what it holds, its state, what its scene and its pieces' lots are, its dimensions. */
    data class Loaded(
        val owner: String,
        val background: Background,
        val state: BackgroundState,
        val scene: Scene?,
        val lots: Map<String, Lot>,
        val dimensions: List<Dimension>
    ) {
        /** What each setting of the background is, null for one it does not have. */
        fun kind(key: String): BackgroundSettings.Kind? = BackgroundSettings.kind(key, background, dimensions, { lots[it] })

        /** The rules of the programs over this background. */
        val runs: BackgroundRuns by lazy { BackgroundRuns(::kind) }

        /** Every setting it has, pieces by their ids. */
        val settings: List<String> get() = BackgroundSettings.all(background, dimensions)
    }

    @Volatile private var library: BackgroundLibrary? = null
    @Volatile private var scenes: Map<String, Scene>? = null
    @Volatile private var lots: Map<String, Lot>? = null
    private val loaded = java.util.concurrent.ConcurrentHashMap<String, Loaded>()

    /** Grows each time a background or the library changes: what draws them reads them again. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    fun library(context: Context): BackgroundLibrary =
        library ?: BackgroundLibrary(File(context.applicationContext.filesDir, BackgroundLibrary.FOLDER)).also { library = it }

    private fun words(context: Context): (String) -> String = Strings.`for`(context = context).let { s -> { key: String -> s.shared(key) } }

    /** The scenes of the library, by id. */
    fun scenes(context: Context): Map<String, Scene> =
        scenes ?: library(context).scenes(words(context)).associateBy { it.id }.also { scenes = it }

    /** The lots of the library, by id. */
    fun lots(context: Context): Map<String, Lot> =
        lots ?: library(context).lots(words(context)).associateBy { it.id }.also { lots = it }

    /** The library as a check reads it. */
    fun lookup(context: Context): BackgroundJson.Library = object : BackgroundJson.Library {
        override fun scene(id: String) = scenes(context)[id]
        override fun lot(id: String) = lots(context)[id]
    }

    /** The library read again, every background with it: after an import or a deletion. */
    fun libraryChanged() {
        scenes = null
        lots = null
        loaded.clear()
        _version.value++
    }

    /** [owner]'s background read again at its next use. */
    fun changed(owner: String?) {
        if (owner == null) loaded.clear() else loaded.remove(owner)
        _version.value++
    }

    /** [background] with its state, its scene and its lots. */
    fun of(context: Context, owner: String, background: Background, state: BackgroundState): Loaded {
        val scene = background.scene?.let { scenes(context)[it] }
        val pieceLots = background.pieces.mapNotNull { lots(context)[it.lot] }.associateBy { it.id }
        return Loaded(owner, background, state, scene, pieceLots, BackgroundSettings.dimensions(scene, pieceLots.values.toList()))
    }

    /** [owner]'s background, none when it has none or shows nothing. */
    suspend fun load(context: Context, owner: String): Loaded? {
        loaded[owner]?.let { return it }
        val dao = AppDatabase.getDatabase(context).backgroundDao()
        val stored = dao.get(owner) ?: return null
        val background = BackgroundJson.read(JSONObject(stored.background))
        val state = dao.state(owner)?.let { BackgroundState.read(JSONObject(it.state)) } ?: BackgroundState.EMPTY
        return of(context, owner, background, state).also { loaded[owner] = it }
    }

    /** [owner]'s state settled up to [now] and kept, when anything happened since it last was. */
    suspend fun settle(context: Context, owner: String, now: Long): Loaded? {
        val current = load(context, owner) ?: return null
        val settled = current.runs.settle(current.state, now)
        if (settled.base == current.state.base && settled.runs == current.state.runs) return current
        return putState(context, current, settled)
    }

    /** [state] kept for [current]'s owner, out of the history. */
    suspend fun putState(context: Context, current: Loaded, state: BackgroundState): Loaded {
        AppDatabase.getDatabase(context).backgroundDao().putState(BackgroundStateEntity(current.owner, state.write().toString()))
        val next = current.copy(state = state)
        loaded[current.owner] = next
        _version.value++
        return next
    }
}

package app.treelune.tools.sequence.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.FileField
import app.treelune.core.files.LinkedFiles
import app.treelune.core.files.isLinked
import app.treelune.core.reading.FieldReading
import app.treelune.tools.sequence.SequenceMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/** How many links are tested before « What to play? » shows its list: about a screen of it. */
private const val FIRST_TESTS = 12

/** The longest the list waits for them, a slow folder never holding it back. */
private const val LONGEST_WAIT_MS = 300L

/**
 * Which entries of « What to play? » have their medium missing from the phone
 * (docs/DATA.md, « Linked files »).
 *
 * @property absent The ids of the entries known to be missing one of theirs; an entry not tested yet is not in it
 * @property lengths How long each entry's media last together, in milliseconds, by the entry's id, as
 *   their files' rows keep it; one with a length not known is not in it
 * @property ready Whether the list can show: the links around its opening tested, or the wait over
 */
internal class MediaPresence {
    var absent by mutableStateOf(emptySet<String>())
    var ready by mutableStateOf(false)
    var lengths by mutableStateOf(emptyMap<String, Long>())
}

/** Of [indexes], the one nearest to [around], the lower of two as near; null when there is none. */
internal fun nearestTo(indexes: Collection<Int>, around: Int): Int? =
    indexes.minWithOrNull(compareBy({ abs(it - around) }, { it }))

/** What media lasting [lengths] last one after another; null when one is not known, or there is none. */
internal fun totalLength(lengths: List<Long?>): Long? =
    lengths.takeIf { it.isNotEmpty() && null !in it }?.sumOf { it!! }

/**
 * Tests the links of [entries], whose media are in the field [field]: an expected link is missing
 * at once, the links with an address are opened, an entry at a time, the nearest first to the place among
 * [entries] that [shown] gives for a line of [list].
 * Nothing is kept once the window closes, which stops the tests.
 */
@Composable
internal fun rememberMediaPresence(entries: List<Map<String, Any?>>, field: String, list: LazyListState, shown: (Int) -> Int): MediaPresence {
    val context = LocalContext.current
    val presence = remember(entries) { MediaPresence() }
    // What the list shows changes while the tests go on
    val place by rememberUpdatedState(shown)
    LaunchedEffect(entries) {
        val wait = launch {
            delay(LONGEST_WAIT_MS)
            presence.ready = true
        }
        withContext(Dispatchers.IO) {
            val held = entries.map { FileField.ids(FieldReading.valueAt(it, field)) }
            // Every file's row read at once, a library holding hundreds of them
            val rows = SequenceMedia.playable(context, held.flatten()).associateBy { it.id }
            val media = entries.mapIndexedNotNull { index, entry ->
                val files = held[index].mapNotNull { rows[it] }
                if (files.isEmpty()) null else Triple(index, entry["id"] as String, files)
            }
            presence.lengths = media.mapNotNull { (_, entryId, files) -> totalLength(files.map { it.durationMs })?.let { entryId to it } }.toMap()
            val links = media.map { (index, entryId, files) -> Triple(index, entryId, files.filter { it.isLinked }) }.filter { it.third.isNotEmpty() }
            val (expected, addressed) = links.partition { (_, _, files) -> files.any { it.uri == null } }
            presence.absent = expected.map { it.second }.toSet()
            val untested = addressed.associateBy { it.first }.toMutableMap()
            var tested = 0
            while (untested.isNotEmpty()) {
                coroutineContext.ensureActive()
                // The middle of a screen of the list, from the first line it shows
                val index = nearestTo(untested.keys, place(list.firstVisibleItemIndex + FIRST_TESTS / 2))!!
                val (_, entryId, files) = untested.remove(index)!!
                if (files.any { !LinkedFiles.reads(context, it) }) presence.absent = presence.absent + entryId
                if (++tested == FIRST_TESTS) presence.ready = true
            }
        }
        wait.cancel()
        presence.ready = true
    }
    return presence
}

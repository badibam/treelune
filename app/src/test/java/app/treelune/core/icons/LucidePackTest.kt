package app.treelune.core.icons

import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Covers the built-in pack, Lucide, as the app reads it (assets/icons/lucide, written by
 * scripts/generate_icons.py): every SVG read by the app's reader (IconShape), every path of
 * every icon parsed whole by Compose's PathParser, and the index and the SVGs holding the same
 * icons.
 *
 * The reader rewrites every path with its numbers separated, because arc flags written together
 * ("a2 2 0 0022 17") are not read by every parser; this states that each path then parses.
 */
class LucidePackTest {

    private val pack = File("src/main/assets/icons/lucide")
    private val svgs = pack.listFiles { _, name -> name.endsWith(".svg") }!!.toList()

    @Test
    fun everyIconIsReadAndEveryPathParsesWhole() {
        val failures = mutableListOf<String>()
        svgs.forEach { file ->
            try {
                IconShape.parse(file.readText()) { it }.layers.forEach { layer ->
                    val nodes = PathParser().parsePathString(layer.pathData).toNodes()
                    val expected = expectedSegments(layer.pathData)
                    if (nodes.size != expected) failures.add("${file.name}: $expected segments written, ${nodes.size} parsed in \"${layer.pathData}\"")
                }
            } catch (e: IllegalArgumentException) {
                failures.add("${file.name}: ${e.message}")
            }
        }
        assertTrue(failures.take(10).joinToString("\n"), failures.isEmpty())
    }

    /**
     * How many segments [data] writes: each command's parameters, taken by its arity, repeat
     * it; -1 when its numbers are not all separated. Compose's parser drops a segment it cannot
     * read -- an arc whose flags run into the next number -- without an error, so a parse is only
     * complete if the counts agree.
     */
    private fun expectedSegments(data: String): Int {
        val arity = mapOf('m' to 2, 'l' to 2, 'h' to 1, 'v' to 1, 'c' to 6, 's' to 4, 'q' to 4, 't' to 2, 'a' to 7, 'z' to 0)
        var count = 0
        Regex("""([MmLlHhVvCcSsQqTtAaZz])([^MmLlHhVvCcSsQqTtAaZz]*)""").findAll(data).forEach { command ->
            val n = arity.getValue(command.groupValues[1].lowercase().single())
            val numbers = command.groupValues[2].trim().split(Regex("[\\s,]+")).count { it.isNotEmpty() }
            if (n == 0) { count += 1; return@forEach }
            if (numbers == 0 || numbers % n != 0) return -1
            count += numbers / n
        }
        return count
    }

    @Test
    fun theSvgsAreTheIndexsIcons() {
        val index = IconIndex.parse(File(pack, "pack.json").readText())
        assertEquals(index.icons.map { it.name }.toSet(), svgs.map { it.name.removeSuffix(".svg") }.toSet())
    }
}

package app.treelune.core.backup

import android.content.Context
import android.net.Uri
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.icons.IconPacks
import app.treelune.core.icons.Icons
import app.treelune.core.icons.JavaPictureCodec
import app.treelune.core.icons.Pixels
import app.treelune.core.services.BackupService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The icons in their own colours in a backup (docs/DATA.md): their PNGs are files of the zip, come
 * back byte for byte with their pack, and a backup that lost one is refused before anything goes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupPicturesTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val before get() = File(context.cacheDir, "before_pictures.zip")
    private val token = CancellationToken()
    private fun write(file: File) = runBlocking { BackupService(context).let { assertTrue(it.writeZip(file.outputStream(), it.build(token)!!, token)) } }
    private fun restore(file: File) = runBlocking { Coordinator(context).processUserAction("backup.import", mapOf("uri" to Uri.fromFile(file).toString())) }

    private val picture = JavaPictureCodec.encode(Pixels(40, 40, IntArray(1600) { Pixels.argbOf(255, it % 40 * 6, it / 40 * 6, 90) }))
    private val packs get() = IconPacks(File(context.filesDir, Icons.PACKS), JavaPictureCodec)

    @Before
    fun backUp() = write(before)

    @After
    fun putBack() { packs.delete("sea"); Icons.changed(); restore(before).let { assertTrue(it.error, it.isSuccess) } }

    private fun importSea() {
        packs.import(mapOf("pack.json" to """{"id": "sea", "name": "Sea"}""".toByteArray(), "boat.png" to picture, "boat.tint.png" to picture), null, false) { it }
        Icons.changed()
    }

    @Test
    fun `a pack's pictures are files of the zip, and come back as they were`() {
        importSea()
        val held = packs.files("sea")
        val file = File(context.cacheDir, "sea.zip").also { write(it) }
        ZipFile(file).use { zip ->
            assertArrayEquals(picture, zip.getInputStream(zip.getEntry("icon_packs/sea/boat.png")).readBytes())
            assertTrue(zip.getEntry("icon_packs/sea/boat.tint.png") != null)
        }
        packs.delete("sea")
        Icons.changed()
        restore(file).let { assertTrue(it.error, it.isSuccess) }
        assertEquals(held.keys, packs.files("sea").keys)
        held.filterKeys { it.endsWith(".png") }.forEach { (name, bytes) -> assertArrayEquals(name, bytes, packs.files("sea").getValue(name)) }
        assertFalse("nothing left behind", File(context.filesDir, "${Icons.PACKS}.import").exists())
    }

    @Test
    fun `a backup that lost a picture, or holds one out of its place, is refused, the app kept`() {
        importSea()
        val whole = File(context.cacheDir, "whole.zip").also { write(it) }
        fun altered(name: String, keep: (String) -> Boolean, extra: String? = null) = File(context.cacheDir, name).also { out ->
            ZipFile(whole).use { zip -> ZipOutputStream(out.outputStream()).use { z ->
                zip.entries().asSequence().filter { keep(it.name) }.forEach { z.putNextEntry(ZipEntry(it.name)); zip.getInputStream(it).copyTo(z); z.closeEntry() }
                extra?.let { z.putNextEntry(ZipEntry(it)); z.write(picture); z.closeEntry() }
            } }
        }
        assertFalse(restore(altered("lost.zip", { it != "icon_packs/sea/boat.png" })).isSuccess)
        assertFalse(restore(altered("out.zip", { true }, "icon_packs/../escaped.png")).isSuccess)
        assertFalse(File(context.filesDir, "escaped.png").exists())
        assertEquals(setOf("pack.json", "boat.png", "boat.tint.png"), packs.files("sea").keys)
    }
}

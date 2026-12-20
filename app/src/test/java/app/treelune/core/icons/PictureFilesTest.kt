package app.treelune.core.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO

/** A PNG read and written by the computer's Java, for tests without Android. */
internal object JavaPictureCodec : PictureCodec {
    override fun decode(bytes: ByteArray, sample: Int): Pixels? {
        val image = try { ImageIO.read(ByteArrayInputStream(bytes)) } catch (e: java.io.IOException) { null } ?: return null
        val w = image.width / sample
        val h = image.height / sample
        return Pixels(w, h, IntArray(w * h) { image.getRGB(it % w * sample, it / w * sample) })
    }

    override fun encode(pixels: Pixels): ByteArray {
        val image = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, pixels.width, pixels.height, pixels.argb, 0, pixels.width)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
}

/**
 * Covers the icons in their own colours a pack brings (docs/ICON_PACK.md): an icon's files told by
 * their names and gathered as one, what is refused and said, a drawing in pixels found and brought
 * back to its own size, a larger picture brought down, its files always alike, and an import of
 * what was stored giving the same bytes, which a backup compares.
 */
class PictureFilesTest {

    @get:Rule val folder = TemporaryFolder()

    private fun store() = IconPacks(folder.newFolder("packs"), JavaPictureCodec)
    private fun png(p: Pixels) = JavaPictureCodec.encode(p)

    /** A drawing in pixels of [side], each enlarged [times], the rest of it empty. */
    private fun drawn(side: Int, times: Int = 1) = png(Pixels(side, side, IntArray(side * side) { i ->
        val x = i % side; val y = i / side
        if (x == 0 || (x * 7 + y * 13) % 5 < 2) 0xFFE5655A.toInt() else if (y % 3 == 0) 0 else 0xFF2B1F4A.toInt()
    }).enlarged(times))

    /** A smooth picture: every pixel of its own shade. */
    private fun smooth(w: Int, h: Int = w) = png(Pixels(w, h, IntArray(w * h) { Pixels.argbOf(255, it % w * 255 / w, it / w * 255 / h, 120) }))

    private fun import(store: IconPacks, vararg files: Pair<String, ByteArray>, replace: Boolean = false) = store.import(mapOf(*files), "Pack", replace) { it }

    @Test
    fun theFilesOfAnIcon_areOne_inTheVocabulary() {
        val store = store()
        val done = import(store, "Hut.png" to drawn(44), "hut.dark.png" to drawn(44), "Hut.Tint.PNG" to drawn(44), "Hut.Dark.Tint.png" to drawn(44), "hut.mono.png" to drawn(44), "boat.png" to smooth(64))
        assertTrue(done.refused.toString(), done.refused.isEmpty())
        assertEquals(2, done.pack.count)
        assertEquals(setOf("pack.json", "hut.png", "hut.dark.png", "hut.tint.png", "hut.dark.tint.png", "hut.mono.png", "boat.png"), store.files(done.pack.id).keys)
        assertEquals(PictureFiles.Role.entries.toSet(), store.pictures(done.pack.id, "hut").keys)
    }

    @Test
    fun whatIsNoIcon_isRefusedWhole_andSaid() {
        val done = import(store(), "ok.png" to smooth(40), "text.png" to "x".toByteArray(), "alone.dark.png" to smooth(40),
            "uneven.png" to smooth(40), "uneven.tint.png" to smooth(41), "nothing.png" to png(Pixels(20, 20, IntArray(400))))
        assertEquals(mapOf("text.png" to "icon_refused_not_png", "alone.dark.png" to "icon_refused_no_picture", "uneven.png" to "icon_refused_sizes", "nothing.png" to "icon_refused_empty"),
            done.refused.associate { it.file to it.reason })
        assertEquals(1, done.pack.count)
    }

    @Test
    fun aDrawingInPixels_isBroughtBackToItsOwnSize_andLaidAsDrawn() {
        val store = store()
        val pack = import(store, "hut.png" to drawn(44, 8), "hut.tint.png" to drawn(44, 8)).pack
        assertEquals(44, pack.pixel)
        assertFalse("laid as drawn", pack.restyle)
        store.pictures(pack.id, "hut").values.forEach { assertEquals(44, JavaPictureCodec.decode(it.readBytes())!!.side) }
        assertEquals(44, store.all().single().icons.single().pixel)
    }

    @Test
    fun aSmoothPicture_isRedrawnByThemes_unlessItsPackSaysOtherwise_andBroughtDownWhenLarge() {
        val store = store()
        val pack = import(store, "boat.png" to smooth(1000, 500), "boat.dark.png" to smooth(1000, 500)).pack
        assertTrue(pack.restyle)
        assertNull(pack.pixel)
        store.pictures(pack.id, "boat").values.forEach { file -> JavaPictureCodec.decode(file.readBytes())!!.let { assertEquals(512 to 256, it.width to it.height) } }
        val said = import(store, "pack.json" to """{"id": "said", "restyle": false}""".toByteArray(), "boat.png" to smooth(64)).pack
        assertFalse(said.restyle)
    }

    @Test
    fun aDrawingTooLarge_isRefused_ratherThanBroken() {
        val reason = import(store(), "ok.png" to smooth(40), "vast.png" to drawn(600, 2)).refused.single()
        assertEquals("vast.png" to "icon_refused_too_large", reason.file to reason.reason)
    }

    @Test
    fun filesThatAskForNothing_areKeptAsTheyCame_andSoComeBackTheSame() {
        val store = store()
        val came = smooth(64)
        val id = import(store, "boat.png" to came, "hut.png" to drawn(44, 4)).pack.id
        assertTrue(came.contentEquals(store.files(id).getValue("boat.png")))
        val stored = store.files(id)
        store.import(stored, null, replace = true) { it }
        assertEquals(stored.keys, store.files(id).keys)
        stored.forEach { (file, bytes) -> assertTrue(file, bytes.contentEquals(store.files(id).getValue(file))) }
    }

    @Test
    fun filesAdded_completeAnIcon_orReplaceItWhole() {
        val store = store()
        val id = import(store, "hut.png" to drawn(44), "hut.dark.png" to drawn(44), "boat.png" to smooth(64)).pack.id
        assertTrue(store.addIcons(id, mapOf("hut.tint.png" to drawn(44))) { it }.isEmpty())
        assertEquals(setOf(PictureFiles.Role.PICTURE, PictureFiles.Role.DARK, PictureFiles.Role.TINT), store.pictures(id, "hut").keys)
        // Its dark version of another size would not fit the new picture: the picture comes alone
        assertTrue(store.addIcons(id, mapOf("hut.png" to smooth(64))) { it }.isEmpty())
        assertEquals(setOf(PictureFiles.Role.PICTURE), store.pictures(id, "hut").keys)
        assertEquals("icon_refused_no_picture", store.addIcons(id, mapOf("tree.tint.png" to drawn(44))) { it }.single().reason)
        // A drawing in one ink under the same name takes its place, and the other way round
        val line = """<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="9"/></svg>""".toByteArray()
        store.addIcons(id, mapOf("hut.svg" to line)) { it }
        assertTrue(store.pictures(id, "hut").isEmpty())
        assertNotNull(store.svg(id, "hut"))
        store.addIcons(id, mapOf("hut.png" to drawn(44))) { it }
        assertNull(store.svg(id, "hut"))
        store.removeIcon(id, "hut") { it }
        assertEquals(setOf("pack.json", "boat.png"), store.files(id).keys)
    }

    @Test
    fun aZip_bringsItsPicturesWhole() {
        val came = smooth(50)
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z -> listOf("icons/boat.png" to came, "pack.json" to """{"id": "sea"}""".toByteArray(), "notes.txt" to "x".toByteArray(), "../out.png" to came).forEach { (name, bytes) -> z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() } }
        }.toByteArray()
        val files = IconPacks.unzip(ByteArrayInputStream(zip))
        assertEquals(setOf("icons/boat.png", "pack.json"), files.keys)
        assertEquals("sea", store().import(files, null, false) { it }.pack.id)
        assertTrue(came.contentEquals(files.getValue("icons/boat.png")))
        assertSame(null, PictureFiles.roleOf("boat.svg"))
    }

    @Test
    fun theDarkTintedPart_isItsOwnFile_notATintedPartOfTheDarkVersion() {
        assertEquals("hut" to PictureFiles.Role.DARK_TINT, PictureFiles.roleOf("icons/hut.dark.tint.png"))
        assertEquals("hut" to PictureFiles.Role.TINT, PictureFiles.roleOf("hut.tint.png"))
        assertEquals("hut" to PictureFiles.Role.DARK, PictureFiles.roleOf("hut.dark.png"))
    }

    @Test
    fun aStoredName_neverLeavesItsFolder() {
        listOf("hut.png", "hut-2.dark.png", "a.mono.png", "hut.dark.tint.png").forEach { assertTrue(it, PictureFiles.isStored(it)) }
        listOf("../hut.png", "a/b.png", "hut.svg", "hut.other.png", "hut.tint.dark.png", ".png").forEach { assertFalse(it, PictureFiles.isStored(it)) }
    }
}

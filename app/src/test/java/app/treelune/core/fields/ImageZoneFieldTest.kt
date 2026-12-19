package app.treelune.core.fields

import app.treelune.core.strings.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** An image's zones (docs/DATA.md, « IMAGE_ZONE »): which one a touch is in, and their reading as the options of a choice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImageZoneFieldTest {

    private val s get() = Strings.`for`(context = RuntimeEnvironment.getApplication())
    private fun zone(id: String, x: Double, y: Double, width: Double, height: Double, shape: String = "rectangle") =
        mapOf("id" to id, "label" to "Zone $id", "shape" to shape, "x" to x, "y" to y, "width" to width, "height" to height)

    private fun config(showZones: Boolean, vararg zones: Map<String, Any>) = mapOf("image" to listOf("f"), "zones" to zones.toList(), "show_zones" to showZones)

    @Test
    fun aTouchIsInTheSmallestZoneThere() {
        val zones = ImageZone.listOf(listOf(zone("heart", 0.1, 0.1, 0.8, 0.8), zone("valve", 0.4, 0.4, 0.1, 0.1)))
        assertEquals("valve", ImageZone.at(zones, 0.45, 0.45)?.id)
        assertEquals("heart", ImageZone.at(zones, 0.2, 0.2)?.id)
        assertNull(ImageZone.at(zones, 0.95, 0.5))
    }

    @Test
    fun anEllipseLeavesItsCornersOut() {
        val round = ImageZone.of(zone("a", 0.0, 0.0, 1.0, 0.5, "ellipse"))!!
        assertTrue(round.contains(0.5, 0.25))
        assertFalse(round.contains(0.02, 0.02))
    }

    @Test
    fun itsZonesAreOptionsAndWhatIsBesideThemOneWhereTheyAreNotShown() {
        val zones = arrayOf(zone("a", 0.0, 0.0, 0.2, 0.2), zone("b", 0.5, 0.5, 0.2, 0.2))
        assertEquals(listOf("a", "b"), ChoiceSettings.fromConfig(config(true, *zones)).options)
        assertEquals(listOf("a", "b", "outside"), ChoiceSettings.fromConfig(config(false, *zones)).options)
        assertEquals("Zone a", ChoiceSettings.fromConfig(config(true, *zones)).labelOf("a"))
    }

    @Test
    fun aZoneOutOfTheImageTwiceThereOrNamedAsTheOutsideIsRefused() {
        assertNull(ImageZoneField.problem(config(true, zone("a", 0.0, 0.0, 1.0, 1.0)), s))
        assertNotNull(ImageZoneField.problem(config(true, zone("a", 0.9, 0.0, 0.2, 0.2)), s))
        assertNotNull(ImageZoneField.problem(config(true, zone("a", 0.0, 0.0, 0.2, 0.2), zone("a", 0.5, 0.0, 0.2, 0.2)), s))
        assertNotNull(ImageZoneField.problem(config(true, zone("outside", 0.0, 0.0, 0.2, 0.2)), s))
        assertNotNull(ImageZoneField.problem(config(true), s))
        assertNotNull(ImageZoneField.problem(mapOf("zones" to listOf(zone("a", 0.0, 0.0, 0.2, 0.2))), s))
    }
}

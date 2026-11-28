package app.treelune.core.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the reader of an icon's SVG as a pack other than Lucide writes one (docs/reference.md,
 * « Icons »): any grid, centred in its square; strokes or plain shapes; one ink, whatever it is
 * written as; a duotone's opacity kept; and a refusal that says why for what is not read.
 */
class IconShapeTest {

    private fun parse(svg: String) = IconShape.parse(svg) { it }

    @Test
    fun aFilledIconWithoutPaint_isFilledInBlack_asSvgSays() {
        // Material's form: no fill written, the default is black
        val shape = parse("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 -960 960 960"><path d="M480-80q-83 0-156-31.5T197-197z"/></svg>""")
        assertEquals(1, shape.layers.size)
        assertTrue(shape.layers[0].filled)
        assertNull(shape.layers[0].stroke)
        assertEquals(960f, shape.side)
        assertEquals(-960f, shape.top)
    }

    @Test
    fun aViewBoxNotSquare_isCentredInItsSquare() {
        val shape = parse("""<svg viewBox="0 0 20 10"><rect width="20" height="10"/></svg>""")
        assertEquals(20f, shape.side)
        assertEquals(0f, shape.left)
        assertEquals(-5f, shape.top)
    }

    @Test
    fun oneInk_whateverItIsWrittenAs_twoInksRefused() {
        parse("""<svg viewBox="0 0 24 24" stroke="currentColor" fill="none"><circle cx="12" cy="12" r="10" fill="#000"/></svg>""")
        val one = parse("""<svg viewBox="0 0 24 24"><path d="M0 0h10v10z" fill="#336699"/><path d="M12 0h10v10z" style="fill:#336699"/></svg>""")
        assertEquals(2, one.layers.size)
        val refused = assertThrows(IconShape.Refused::class.java) {
            parse("""<svg viewBox="0 0 24 24"><path d="M0 0h10v10z" fill="#000"/><path d="M12 0h10v10z" fill="#fff"/></svg>""")
        }
        assertEquals("icon_refused_colours", refused.message)
    }

    @Test
    fun aDuotonesSecondLayer_keepsItsOpacity_andAnEvenOddFillItsRule() {
        val shape = parse("""<svg viewBox="0 0 24 24"><g opacity="0.5"><path d="M0 0h24v24z"/></g><path fill-rule="evenodd" d="M2 2h20v20H2zM6 6h12v12H6z"/></svg>""")
        assertEquals(0.5f, shape.layers[0].opacity)
        assertTrue(shape.layers[1].evenOdd)
    }

    @Test
    fun noneOverridesWhatIsInherited_andTheInvisibleIsIgnored() {
        val shape = parse("""<svg viewBox="0 0 24 24" fill="currentColor"><path d="M0 0h1v1z" fill="none" stroke="none"/><path d="M2 2h1v1z" fill="none" stroke="currentColor" stroke-width="1.5"/></svg>""")
        assertEquals(1, shape.layers.size)
        assertEquals(1.5f, shape.layers[0].stroke)
    }

    @Test
    fun anArcsFlagsTouchingTheNextNumber_areWrittenApart() {
        assertEquals("a 2 2 0 0 0 22 17", IconShape.normalized("a2 2 0 0022 17") { it })
    }

    @Test
    fun whatIsNotRead_isRefusedInWords() {
        fun refusal(svg: String) = assertThrows(IconShape.Refused::class.java) { parse(svg) }.message
        assertEquals("icon_refused_element", refusal("""<svg viewBox="0 0 24 24"><image href="x.png"/></svg>"""))
        assertEquals("icon_refused_element", refusal("""<svg viewBox="0 0 24 24"><text>A</text></svg>"""))
        assertEquals("icon_refused_transform", refusal("""<svg viewBox="0 0 24 24"><path transform="rotate(45)" d="M0 0h1z"/></svg>"""))
        assertEquals("icon_refused_paint", refusal("""<svg viewBox="0 0 24 24"><path fill="url(#g)" d="M0 0h1v1z"/></svg>"""))
        assertEquals("icon_refused_not_svg", refusal("""<html/>"""))
        assertEquals("icon_refused_empty", refusal("""<svg viewBox="0 0 24 24"><title>nothing</title></svg>"""))
    }
}

package app.treelune.core.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidPath
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** An icon's dot, a stroke of almost no length, traced by a theme that redraws the strokes (cosy, blueprint): it shows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconDotsTest {

    @Test
    fun aDot_isDrawn() {
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        val pen = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 3f; strokeCap = Paint.Cap.ROUND; color = android.graphics.Color.BLACK }
        // The « ? »'s dot, read every STEP: one point alone
        val dot = IconStrokes.walk(androidx.compose.ui.graphics.Path().apply { moveTo(12f, 17f); lineTo(12.01f, 17f) }, IconStrokes.STEP).single()
        Canvas(bitmap).drawPath(dot.path().asAndroidPath(), pen)
        assertNotEquals(0, bitmap.getPixel(12, 17))
    }
}

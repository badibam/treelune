package app.treelune.core.markup

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.treelune.core.themes.TextureIntensity
import app.treelune.core.markup.ui.MarkupText
import app.treelune.core.themes.Appearance
import app.treelune.core.themes.AppearanceMode
import app.treelune.core.themes.CurrentTheme
import app.treelune.core.ui.TextType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A hidden passage as every theme draws it, whatever it does to a type's words (capitals, a band, a
 * blur): hidden, then shown by a touch, then hidden again by another. Android's plain Application,
 * as for every test drawing natively (RetroIconsTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HiddenPassageDrawnTest {

    private fun wear(theme: String) = CurrentTheme.apply(Appearance(theme, AppearanceMode.LIGHT, 0, 0, TextureIntensity.entries.first(), true), CurrentTheme.Reason.PREVIEW)

    @Test
    fun everyTheme_hidesThePassage_andATouchShowsIt() {
        val before = CurrentTheme.themeId
        try {
            for (theme in CurrentTheme.getAvailableThemes().keys) for (type in listOf(TextType.BODY, TextType.TITLE, TextType.HEADING)) {
                wear(theme)
                val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
                controller.get().setContent { MarkupText("||segredo||", icons = false, type = type, selectable = false) }
                val root = controller.get().window.decorView
                fun drawn(): Bitmap {
                    shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
                    root.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, WIDTH, HEIGHT)
                    shadowOf(Looper.getMainLooper()).idle()
                    return Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
                }
                val hidden = drawn()
                // The middle of what is drawn: a type's line is not as high in every theme
                val ground = hidden.getPixel(WIDTH - 1, HEIGHT - 1)
                val inked = (0 until HEIGHT).filter { y -> (0 until WIDTH / 2).any { x -> hidden.getPixel(x, y) != ground } }
                assertTrue("$theme, $type: nothing drawn", inked.isNotEmpty())
                val middle = (inked.first() + inked.last()) / 2f
                fun touch() {
                    val at = SystemClock.uptimeMillis()
                    for ((action, after) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 30L)) root.dispatchTouchEvent(MotionEvent.obtain(at, at + after, action, 30f, middle, 0))
                }
                touch()
                val shown = drawn()
                assertFalse("$theme, $type: a touch shows nothing new", hidden.sameAs(shown))
                touch()
                assertTrue("$theme, $type: a second touch hides it again", hidden.sameAs(drawn()))
                controller.pause().stop().destroy()
            }
        } finally { wear(before) }
    }

    private companion object { const val WIDTH = 720; const val HEIGHT = 200 }
}

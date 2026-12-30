package io.github.prashp.anything

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The icon of the app, drawn as a launcher with round icons shows it, and
 * held against the icon of the desktop program (`assets/logo.svg` of the
 * Anything repository): the tile has to have the desktop's colours where the
 * desktop has them, and the magnifier has to be white. The picture is left
 * in `app/build/outputs/roborazzi`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class IconTest {
    /** Dots for each dp of the 108 that the layers of an icon have. */
    private val dots = 8

    /** The icon's layers, and of them what a round launcher shows: the 72dp in the middle, cut to a circle. */
    private fun asALauncherShowsIt(): Bitmap {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val bitmap = Bitmap.createBitmap(72 * dots, 72 * dots, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.clipPath(Path().apply { addCircle(36f * dots, 36f * dots, 36f * dots, Path.Direction.CW) })
        canvas.translate(-18f * dots, -18f * dots)
        for (layer in listOf(icon.background, icon.foreground)) {
            layer.setBounds(0, 0, 108 * dots, 108 * dots)
            layer.draw(canvas)
        }
        return bitmap
    }

    /**
     * The tile of the desktop icon at a place of it, both from 0 to 1: its
     * gradient from the top left corner to the bottom right one, and the
     * shine over it.
     */
    private fun desktopTile(x: Double, y: Double): Int {
        val stops = listOf(0x3FA0FF, 0x4F5BF0, 0x7A2FE8)
        // How far along the diagonal, counted in the two halves of the gradient.
        val along = x + y
        val half = along.toInt().coerceIn(0, 1)
        val from = stops[half]
        val to = stops[half + 1]
        val part = along - half
        val shine = 0.28 * (1 - hypot(x - 0.25, y - 0.1) / 0.9 / 0.6).coerceAtLeast(0.0)
        fun channel(shift: Int): Int {
            val a = from shr shift and 0xFF
            val b = to shr shift and 0xFF
            val tile = a + (b - a) * part
            return (tile + (255 - tile) * shine).roundToInt()
        }
        return Color.rgb(channel(16), channel(8), channel(0))
    }

    /**
     * The colour of the icon at a place of the desktop's icon, both from 0
     * to 1: the desktop's icon is the 66dp of the layers from 21 to 87.
     */
    private fun Bitmap.at(x: Double, y: Double): Int {
        val dot = { part: Double -> ((21 + 66 * part - 18) * dots).roundToInt() }
        return getPixel(dot(x), dot(y))
    }

    private fun assertColour(what: String, expected: Int, actual: Int) {
        val apart = listOf(Color.red(actual) - Color.red(expected), Color.green(actual) - Color.green(expected), Color.blue(actual) - Color.blue(expected))
        assertTrue("$what is #%06X, the desktop's #%06X".format(actual and 0xFFFFFF, expected and 0xFFFFFF), apart.all { abs(it) <= 6 })
    }

    @Test
    fun theIconHasTheColoursOfTheDesktopIcon() {
        val icon = asALauncherShowsIt()
        icon.captureRoboImage("build/outputs/roborazzi/icon.png")

        // Places of the desktop's tile that its drawing leaves free, and
        // that a round launcher shows: towards each corner but the one the
        // handle of the magnifier points to, and below the magnifier.
        for ((x, y) in listOf(0.18 to 0.18, 0.82 to 0.18, 0.18 to 0.82, 0.5 to 0.95)) {
            assertColour("The tile at $x, $y", desktopTile(x, y), icon.at(x, y))
        }

        // The magnifier is white: the ring around its glass at its top and
        // on its left, and its handle. (The middle of the lens is at 612,
        // 471 of the desktop's 1024, the ring 212 from there.)
        assertColour("The ring at its top", Color.WHITE, icon.at(612 / 1024.0, (471 - 212) / 1024.0))
        assertColour("The ring on its left", Color.WHITE, icon.at((612 - 212) / 1024.0, 471 / 1024.0))
        assertColour("The handle", Color.WHITE, icon.at(828 / 1024.0, 692 / 1024.0))
    }
}

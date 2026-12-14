package dev.chengeeker.lucent

import android.graphics.*
import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CustomOpticsTest {
    // Red and blue track Y independently. Green tracks X. The 96px lens has 8px of padding.
    private val input = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until height) for (x in 0 until width) setPixel(x, y, Color.rgb(y * 2, x * 2, y * 2))
    }

    private fun render(bend: Float = 0f, split: Float = 0f, light: Float = 0f, header: Boolean = false): Bitmap {
        val lens = RuntimeShader(CUSTOM_LENS_SHADER).apply {
            setFloatUniform("surface", floatArrayOf(96f, 96f, 8f, 1f))
            setFloatUniform("corners", floatArrayOf(24f, 24f, if (header) 1f else 0f, 24f))
            setFloatUniform("optics", floatArrayOf(bend, split, light))
            setInputShader("content", BitmapShader(input, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        }
        val output = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.javaClass.getMethod("setHwFeaturesInSwModeEnabled", Boolean::class.javaPrimitiveType).invoke(canvas, true)
        canvas.drawRect(0f, 0f, 112f, 112f, Paint().apply { shader = lens })
        return output
    }

    @Test fun zeroIsIdentityAndHighlightOnlyLightsTheEdge() {
        assertTrue(input.sameAs(render()))
        val lit = render(light = 2f)
        assertTrue(Color.red(lit.getPixel(56, 8)) > Color.red(input.getPixel(56, 8)))
        assertEquals(input.getPixel(56, 56), lit.getPixel(56, 56))
    }

    @Test fun roundedLensBendsInwardAndSeparatesChannelsAtTheRim() {
        val clear = render(bend = 1f)
        val top = clear.getPixel(56, 8)
        assertTrue(Color.red(top) > Color.red(input.getPixel(56, 8)))
        assertEquals(Color.red(top), Color.blue(top))
        assertTrue(Color.green(clear.getPixel(8, 56)) > Color.green(input.getPixel(8, 56)))
        val split = render(bend = 1f, split = .08f).getPixel(56, 8)
        assertTrue(Color.red(split) > Color.red(top))
        assertTrue(Color.blue(split) < Color.blue(top))
        assertEquals(Color.green(top), Color.green(split))
    }

    @Test fun fullWidthHeaderOnlyShiftsVerticallyEvenAtMaximumRefractionAndDispersion() {
        val header = render(bend = 1.45f, split = .08f, header = true)
        for (y in 8..103) for (x in listOf(8, 18, 93, 103)) {
            val pixel = header.getPixel(x, y)
            assertEquals(x * 2, Color.green(pixel))
            assertEquals(Color.red(header.getPixel(56, y)), Color.red(pixel))
            assertEquals(Color.blue(header.getPixel(56, y)), Color.blue(pixel))
        }
        assertTrue(Color.red(header.getPixel(56, 8)) > 16)
        assertTrue(Color.red(header.getPixel(56, 103)) < 206)
    }

    @Test fun restoredPillWaitsForFiniteDimensionsBeforeResolvingPercentageCorners() {
        assertFalse(Size.Unspecified.hasLensBounds())
        assertFalse(Size.Zero.hasLensBounds())
        assertFalse(Size(Float.NaN, 56f).hasLensBounds())
        assertFalse(Size(240f, Float.POSITIVE_INFINITY).hasLensBounds())
        assertTrue(Size(240f, 56f).hasLensBounds())
    }

    @Test fun settingsRespectSliderBoundsAndHalfPixelSteps() {
        LucentGlass(145, 250, 24f, 200)
        LucentGlass(0, 0, .5f, 0)
        assertThrows(IllegalArgumentException::class.java) { LucentGlass(refraction = 146) }
        assertThrows(IllegalArgumentException::class.java) { LucentGlass(dispersion = -1) }
        assertThrows(IllegalArgumentException::class.java) { LucentGlass(blur = .25f) }
        assertThrows(IllegalArgumentException::class.java) { LucentGlass(blur = Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { LucentGlass(highlight = 201) }
    }
}

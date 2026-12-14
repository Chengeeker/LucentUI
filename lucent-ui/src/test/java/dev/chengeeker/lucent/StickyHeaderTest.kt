package dev.chengeeker.lucent

import android.graphics.Bitmap
import android.graphics.RenderNode
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dev.chengeeker.lucent.review.HEADER_REFRACTION_SHADER
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h820dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickyHeaderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun galleryHeaderReservesTheSameInsetAsItsScrollingSourceExactlyOnce() {
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            LucentTheme(LucentStyle()) {
                val insets = WindowInsets(top = 42.dp)
                BackdropHost(overlay = {
                    LucentHeader("Gallery", {}, windowInsets = insets)
                }) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(
                        top = insets.asPaddingValues().calculateTopPadding() + LucentTokens.headerHeight
                    )) {
                        item { Text("Source") }
                    }
                }
            }
        }
        val density = compose.activity.resources.displayMetrics.density
        assertEquals((42f + 28f) * density, compose.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot.center.y, 2f)
        assertEquals((42f + 56f) * density, compose.onNodeWithText("Source").fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test fun fullWidthHeaderRefractsAcrossEachRowWithoutDiagonalSeams() {
        val size = 96
        val input = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (y in 0 until size) for (x in 0 until size) {
            input.setPixel(x, y, android.graphics.Color.rgb(y * 2, x * 2, 0))
        }
        val shader = android.graphics.RuntimeShader(HEADER_REFRACTION_SHADER)
        // Robolectric's native shader shadow only forwards the array uniform overload.
        shader.setFloatUniform("height", floatArrayOf(84f))
        shader.setFloatUniform("inset", floatArrayOf(6f))
        shader.setFloatUniform("edge", floatArrayOf(24f))
        shader.setInputShader("content", android.graphics.BitmapShader(input,
            android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP))
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(output)
        canvas.javaClass.getMethod("setHwFeaturesInSwModeEnabled", Boolean::class.javaPrimitiveType).invoke(canvas, true)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), android.graphics.Paint().apply { this.shader = shader })

        for (y in 6 until 90) {
            val centerRed = android.graphics.Color.red(output.getPixel(48, y))
            for (x in listOf(1, 12, 84, 94)) {
                val pixel = output.getPixel(x, y)
                assertEquals("Refraction must be uniform along row $y", centerRed, android.graphics.Color.red(pixel))
                assertEquals("Horizontal position must not shift", x * 2, android.graphics.Color.green(pixel))
            }
        }
        val top = android.graphics.Color.red(output.getPixel(48, 8))
        val bottom = android.graphics.Color.red(output.getPixel(48, 87))
        assertTrue("Top edge must sample inward, got $top", top > 20)
        assertTrue("Bottom edge must sample inward, got $bottom", bottom < 170)
        assertEquals(input.getPixel(48, 48), output.getPixel(48, 48))
    }

    @Test fun inlineAndPinnedFiltersKeepTheDarkPageColor() {
        var style by mutableStateOf(LucentStyle(mode = "dark"))
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        var page = Color.Unspecified
        var surface = Color.Unspecified
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            LucentTheme(style) {
                list = rememberLazyListState()
                scope = rememberCoroutineScope()
                page = MaterialTheme.colorScheme.background
                surface = MaterialTheme.colorScheme.surface
                LucentStickyHeaderPage("标题", list, tabs = {
                    Box(Modifier.fillMaxWidth().height(LucentTabsHeight)) { Text("筛选", Modifier.padding(start = 16.dp)) }
                }) { top ->
                    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = top)) {
                        item { Spacer(Modifier.height(120.dp)) }
                        lucentStickyTabs()
                        items(32) { Spacer(Modifier.height(48.dp)) }
                    }
                }
            }
        }
        val tab = compose.onNodeWithText("筛选")
        fun top() = tab.fetchSemanticsNode().boundsInRoot.top
        fun pixels(y: Int, expected: Color, state: String) {
            compose.waitForIdle()
            val view = compose.activity.window.decorView
            val node = RenderNode("header-check").apply { setPosition(0, 0, view.width, view.height) }
            compose.runOnUiThread { view.draw(node.beginRecording()); node.endRecording() }
            val buffer = android.graphics.HardwareRenderer::class.java.getDeclaredMethod(
                "createHardwareBitmap", RenderNode::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            ).invoke(null, node, view.width, view.height) as Bitmap
            val bitmap = buffer.copy(Bitmap.Config.ARGB_8888, false)
            try {
                val base = if (expected == Color.Black) android.graphics.Color.BLACK else android.graphics.Color.rgb(27, 28, 32)
                for (x in listOf(0, 8, bitmap.width - 9, bitmap.width - 1)) {
                    val actual = bitmap.getPixel(x, y)
                    val channels = listOf(android.graphics.Color::red, android.graphics.Color::green, android.graphics.Color::blue)
                    assertTrue("$state, black=${style.black}, glass=${style.glass}, ($x,$y): ${actual.toUInt().toString(16)} vs ${base.toUInt().toString(16)}",
                        android.graphics.Color.alpha(actual) == 255 && channels.all { kotlin.math.abs(it(actual) - it(base)) <= 3 })
                }
            } finally {
                bitmap.recycle()
                buffer.recycle()
                node.discardDisplayList()
            }
        }
        for (black in listOf(false, true)) for (glass in listOf(false, true)) {
            val expected = if (black) Color.Black else Color(0xFF1B1C20)
            compose.runOnIdle { style = LucentStyle(mode = "dark", black = black, glass = glass, translucent = true) }
            val inline = top()
            compose.runOnIdle { assertEquals(expected, page); assertEquals(expected, surface) }
            pixels(inline.toInt() + 2, expected, "inline")
            compose.runOnIdle { scope.launch { list.scrollToItem(1) } }
            val pinned = top()
            assertEquals(with(compose.density) { 120.dp.toPx() }, inline - pinned, 1f)
            pixels(pinned.toInt() + 2, expected, "pinned")
            compose.runOnIdle { scope.launch { list.scrollToItem(0) } }
            assertEquals(inline, top(), 1f)
        }
    }
}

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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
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

package dev.chengeeker.appinfo

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AppDocumentDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun awaitText(text: String) {
        ui.waitUntil(10_000) {
            ui.onAllNodesWithText(text, substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun screenshot(name: String) {
        ui.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = checkNotNull(instrumentation.targetContext.getExternalFilesDir("app-info-tests"))
        // The semantics tree can be ready before the dialog window reaches the display.
        // Compare the middle half to ignore the clock and system bars. Reject blank frames.
        val automation = instrumentation.uiAutomation
        automation.waitForIdle(350L, 5_000L)
        var previous: Bitmap? = null
        ui.waitUntil(8_000) {
            val capture = checkNotNull(automation.takeScreenshot())
            val frame = checkNotNull(capture.copy(Bitmap.Config.ARGB_8888, false))
            capture.recycle()
            val body = Bitmap.createBitmap(frame, 0, frame.height / 4, frame.width, frame.height / 2)
            val last = previous
            val stable = last != null && body.sameAs(last)
            last?.recycle()
            previous = body
            val visible = stable && (0 until body.height step 12).any { y ->
                val left = body.getPixel(0, y)
                (0 until body.width step 12).any { x -> body.getPixel(x, y) != left }
            }
            if (visible) {
                File(directory, "$name.png").outputStream().use {
                    check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                body.recycle()
            }
            frame.recycle()
            visible
        }
    }

    @Test fun localDocumentsAreReadableWithoutAnAccount() {
        var pulses = 0
        ui.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    val info = rememberAppInfo { pulses++ }
                    Column {
                        TextButton(onClick = info.licenses) { Text("查看许可") }
                        TextButton(onClick = info.privacy) { Text("查看政策") }
                    }
                }
            }
        }
        ui.onNodeWithText("查看许可").performClick()
        val library = "AndroidX · Jetpack Compose · Material 3"
        awaitText("Lucent UI")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(library))
        ui.onNodeWithText(library).performClick()
        awaitText("TERMS AND CONDITIONS")
        ui.onNodeWithText("返回").performClick()
        ui.onNodeWithText("开放源代码许可").assertExists()
        ui.onNodeWithText("返回").performClick()
        ui.onNodeWithText("查看政策").performClick()
        awaitText("1. 信息与用途")
        screenshot("privacy")
        ui.onNodeWithText("7. 政策变更与联系").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("联系邮箱", substring = true).assertExists()
        ui.onNodeWithText("返回").performClick()
        ui.runOnIdle { assertEquals(4, pulses) }
    }

    @Test fun availableUpdateAndMissingAttachment() {
        val feed = ReleaseFeed("Review")
        val release = Release("v3.20.1", false, apks = listOf("Review_v3.20.1.apk"), notes = "3.20.1+318")
        var pulses = 0
        var current = release
        var opened: Uri? = null
        ui.activity.getSharedPreferences("app_release_channel", 0).edit().putBoolean("preview", false).apply()
        ui.setContent {
            MaterialTheme {
                UpdateDialog(feed, "3.20.0", 317, pulse = { pulses++ },
                    load = { feed.select(listOf(current), it, "3.20.0", 317) },
                    open = { opened = it }) {}
            }
        }
        awaitText("3.20.1（318）")
        fun bounds(label: String) = ui.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val currentBounds = bounds("当前版本")
        val latest = bounds("最新版本")
        assertEquals(currentBounds.left, latest.left, 1f)
        assertEquals(bounds("3.20.0（317）").right, bounds("3.20.1（318）").right, 1f)
        val stable = bounds("正式版")
        val preview = bounds("预发行版")
        assertEquals(stable.width, preview.width, 1f)
        val download = bounds("下载更新")
        val close = bounds("关闭")
        val manual = ui.onNode(hasText("检查更新") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertEquals(close.width, manual.width, 1f)
        assertEquals(close.left, download.left, 1f)
        assertEquals(manual.right, download.right, 1f)
        check(currentBounds.bottom <= latest.top && latest.bottom <= stable.top)
        check(stable.bottom <= download.top && download.bottom <= close.top)
        ui.onNodeWithText("下载更新").assertIsDisplayed()
        screenshot("direct-fixture")
        ui.onNodeWithText("下载更新").performClick()
        ui.runOnIdle {
            assertEquals("https://github.com/Chengeeker/Review/releases/download/v3.20.1/Review_v3.20.1.apk", opened.toString())
            assertEquals(1, pulses)
            current = release.copy(apks = emptyList())
        }
        ui.onNode(hasText("检查更新") and hasClickAction()).performClick()
        awaitText("查看发行页")
        ui.onNodeWithText("下载更新").assertDoesNotExist()
        screenshot("fallback-fixture")
        ui.onNodeWithText("查看发行页").performClick()
        ui.runOnIdle {
            assertEquals("https://github.com/Chengeeker/Review/releases/tag/v3.20.1", opened.toString())
            assertEquals(3, pulses)
        }
    }
}

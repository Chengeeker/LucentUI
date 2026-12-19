package dev.chengeeker.appinfo

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-mdpi", application = Application::class)
class AppInfoUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun retryAndChannelChangesDoNotRepeatTheRequest() {
        var requests = 0
        var generation by mutableIntStateOf(0)
        ui.setContent {
            MaterialTheme {
                key(generation) {
                    UpdateDialog(releaseFeed, "1.0.0", 1, load = {
                        if (++requests == 1) throw IOException()
                        listOf(Release("v1.0.0", false), Release("v2.0.0-rc.1", true))
                    }) {}
                }
            }
        }
        ui.onNodeWithText("重试").performClick()
        ui.onNodeWithText("已是最新版本").assertExists()
        ui.onNodeWithText("预发行版").performClick()
        ui.onNodeWithText("发现新版本 2.0.0-rc.1").assertExists()
        ui.onNodeWithText("查看更新").assertExists()
        ui.runOnIdle { assertEquals(2, requests); generation++ }
        ui.onNodeWithText("预发行版").assertIsSelected()
        ui.runOnIdle { assertEquals(3, requests) }
    }

    @Test fun localDocumentsAreReadableWithoutAnAccount() {
        var privacy by mutableStateOf(false)
        ui.setContent { MaterialTheme { key(privacy) { AppDocument(privacy) {} } } }
        fun awaitText(text: String) {
            try {
                ui.waitUntil(10000) {
                    ui.waitForIdle()
                    ui.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
            } catch (e: ComposeTimeoutException) {
                throw AssertionError("Missing $text in " + ui.onAllNodes(isRoot(), useUnmergedTree = true).printToString(), e)
            }
        }
        val library = "AndroidX · Jetpack Compose · Material 3"
        awaitText("Lucent UI")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(library))
        ui.onNodeWithText(library).performClick()
        awaitText("TERMS AND CONDITIONS")
        ui.onNodeWithText("返回").performClick()
        ui.onNodeWithText("开放源代码许可").assertExists()
        ui.runOnIdle { privacy = true }
        awaitText("1. 信息与用途")
        ui.onNodeWithText("7. 政策变更与联系").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("联系邮箱", substring = true).assertExists()
    }
}

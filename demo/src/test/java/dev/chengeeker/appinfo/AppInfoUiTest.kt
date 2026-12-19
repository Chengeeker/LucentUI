package dev.chengeeker.appinfo

import android.app.Application
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONArray
import org.junit.Assert.assertTrue
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-mdpi", application = Application::class)
class AppInfoUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun manual() = ui.onNode(hasText("检查更新") and hasClickAction())

    @Test fun manualChecksUseTheRememberedChannelOnlyWhenRequested() {
        val requests = mutableListOf<Boolean>()
        var generation by mutableIntStateOf(0)
        var opened: Uri? = null
        val feed = ReleaseFeed("Review")
        ui.activity.getSharedPreferences("app_release_channel", 0).edit().putBoolean("preview", false).apply()
        ui.setContent {
            MaterialTheme {
                key(generation) {
                    UpdateDialog(feed, "3.20.0", 317, load = { preview ->
                        requests.add(preview)
                        if (requests.size == 1) throw IOException()
                        if (!preview) Candidate("v3.20.0", "3.20.0", false, 317)
                        else Candidate("v3.20.1-rc.1", "3.20.1-rc.1", true, 318, "Review_v3.20.1-rc.1.apk")
                    }, open = { opened = it }) {}
                }
            }
        }
        ui.onNodeWithText("当前版本 3.20.0（317）").assertExists()
        ui.onNodeWithText("检查失败，请稍后重试").assertExists()
        manual().assertIsEnabled().performClick()
        ui.onNodeWithText("已是最新版本").assertExists()
        ui.onNodeWithText("预发行版").performClick()
        ui.onNodeWithText("已是最新版本").assertDoesNotExist()
        ui.onNodeWithText("下载更新").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(false, false), requests) }
        manual().performClick()
        ui.onNodeWithText("发现新版本 3.20.1-rc.1（318）").assertExists()
        ui.onNodeWithText("下载更新").assertIsDisplayed().performClick()
        ui.runOnIdle {
            assertEquals("https://github.com/Chengeeker/Review/releases/download/v3.20.1-rc.1/Review_v3.20.1-rc.1.apk", opened.toString())
            assertEquals(listOf(false, false, true), requests)
            generation++
        }
        ui.onNodeWithText("预发行版").assertIsSelected()
        ui.onNodeWithText("下载更新").assertExists()
        ui.runOnIdle { assertEquals(listOf(false, false, true, true), requests) }
        ui.onNodeWithText("正式版").performClick()
        ui.onNodeWithText("下载更新").assertDoesNotExist()
        ui.runOnIdle { assertEquals(4, requests.size) }
    }

    @Test fun changingChannelDiscardsPendingResponseAndManualCheckUsesFallbackPage() {
        val first = CompletableDeferred<Candidate?>()
        var requests = 0
        var opened: Uri? = null
        ui.activity.getSharedPreferences("app_release_channel", 0).edit().putBoolean("preview", false).apply()
        ui.setContent {
            MaterialTheme {
                UpdateDialog(ReleaseFeed("Review"), "1.0.0", 1, load = {
                    if (++requests == 1) first.await() else Candidate("v1.0.1+2", "1.0.1", true, 2)
                }, open = { opened = it }) {}
            }
        }
        manual().assertIsNotEnabled()
        ui.onNodeWithText("预发行版").performClick()
        manual().assertIsEnabled().performClick()
        ui.runOnIdle { first.complete(Candidate("v4.0.0", "4.0.0", true, 4, "Review_v4.0.0.apk")) }
        ui.onNodeWithText("发现新版本 1.0.1（2）").assertIsDisplayed()
        ui.onNodeWithText("下载更新").assertDoesNotExist()
        ui.onNodeWithText("查看发行页").performClick()
        ui.runOnIdle {
            assertEquals("https://github.com/Chengeeker/Review/releases/tag/v1.0.1%2B2", opened.toString())
            assertEquals(2, requests)
        }
    }

    @Test fun publicAssetsOnlyAndExplicitBrowserTarget() {
        val data = JSONArray("""[{"tag_name":"v3.20.1","draft":false,"prerelease":false,"name":"Review 3.20.1+318",
            "assets":[{"name":"Review_v3.20.1.apk","size":10,"state":"uploaded"},
            {"name":"Review-v3.20.1-arm64.apk","size":0,"state":"starter"}]}]""")
        val rows = releaseRows(data, false)
        assertEquals(listOf("Review_v3.20.1.apk"), rows.single().apks)
        assertTrue(releaseRows(data, true).isEmpty())
        val app = ReleaseFeed("Review")
        val link = app.link(app.select(rows, false, "3.20.0", 317)!!)
        val intent = browserIntent(link)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://github.com/Chengeeker/Review/releases/download/v3.20.1/Review_v3.20.1.apk", intent.dataString)
        assertTrue(intent.selector!!.hasCategory(Intent.CATEGORY_BROWSABLE))
    }

    @Config(sdk = [34])
    @Test fun localDocumentsAreReadableWithoutAnAccount() {
        ui.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    val info = rememberAppInfo()
                    Column {
                        TextButton(onClick = info.licenses) { Text("查看许可") }
                        TextButton(onClick = info.privacy) { Text("查看政策") }
                    }
                }
            }
        }
        ui.onNodeWithText("查看许可").performClick()
        fun awaitText(text: String) {
            try {
                ui.waitUntil(10000) {
                    // Drain Android callbacks after the asset reader returns from Dispatchers.IO.
                    shadowOf(Looper.getMainLooper()).idle()
                    Snapshot.sendApplyNotifications()
                    ui.mainClock.advanceTimeByFrame()
                    ui.waitForIdle()
                    ui.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
            } catch (e: ComposeTimeoutException) {
                val workers = Thread.getAllStackTraces().filter { (thread, _) ->
                    thread.name.startsWith("DefaultDispatcher-worker") && thread.state != Thread.State.TIMED_WAITING
                }.entries.joinToString { (_, trace) -> trace.take(8).joinToString() }
                throw AssertionError("Missing $text ($workers) in " + ui.onAllNodes(isRoot(), useUnmergedTree = true)
                    .fetchSemanticsNodes().indices.joinToString { index ->
                        ui.onAllNodes(isRoot(), useUnmergedTree = true)[index].printToString()
                    }, e)
            }
        }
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
        ui.onNodeWithText("7. 政策变更与联系").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("联系邮箱", substring = true).assertExists()
    }
}

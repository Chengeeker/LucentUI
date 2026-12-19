package dev.chengeeker.appinfo

import android.app.Application
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONArray
import org.junit.Assert.assertTrue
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

    private fun manual() = ui.onNode(hasText("检查更新") and hasClickAction())

    @Test fun manualChecksUseTheRememberedChannelOnlyWhenRequested() {
        val requests = mutableListOf<Boolean>()
        var pulses = 0
        var generation by mutableIntStateOf(0)
        var opened: Uri? = null
        val feed = ReleaseFeed("Review")
        ui.activity.getSharedPreferences("app_release_channel", 0).edit().putBoolean("preview", false).apply()
        ui.setContent {
            MaterialTheme {
                key(generation) {
                    UpdateDialog(feed, "3.20.0", 317, pulse = { pulses++ }, load = { preview ->
                        requests.add(preview)
                        if (requests.size == 1) throw IOException()
                        if (!preview) Candidate("v3.20.0", "3.20.0", false, 317)
                        else Candidate("v3.20.1-rc.1", "3.20.1-rc.1", true, 318, "Review_v3.20.1-rc.1.apk")
                    }, open = { opened = it }) {}
                }
            }
        }
        ui.onNodeWithText("当前版本").assertIsDisplayed()
        ui.onNodeWithText("3.20.0（317）").assertIsDisplayed()
        ui.onNodeWithText("检查结果").assertIsDisplayed()
        ui.onNodeWithText("检查失败").assertExists()
        ui.runOnIdle { assertEquals(0, pulses) }
        manual().assertIsEnabled().performClick()
        ui.onNodeWithText("已是最新版本").assertIsDisplayed()
        val left = ui.onNodeWithText("关闭").fetchSemanticsNode().boundsInRoot
        val right = manual().fetchSemanticsNode().boundsInRoot
        assertTrue(left.right < right.left)
        assertEquals(left.width, right.width, 1f)
        assertEquals(left.center.y, right.center.y, 1f)
        ui.onNodeWithText("预发行版").performClick()
        ui.onNodeWithText("已是最新版本").assertDoesNotExist()
        ui.onNodeWithText("尚未检查").assertIsDisplayed()
        ui.onNodeWithText("下载更新").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(2, pulses)
            assertEquals(listOf(false, false), requests)
        }
        manual().performClick()
        ui.onNodeWithText("检查结果").assertDoesNotExist()
        ui.onNodeWithText("最新版本").assertIsDisplayed()
        ui.onNodeWithText("3.20.1-rc.1（318）").assertIsDisplayed()
        ui.onNodeWithText("下载更新").assertIsDisplayed().performClick()
        ui.runOnIdle {
            assertEquals("https://github.com/Chengeeker/Review/releases/download/v3.20.1-rc.1/Review_v3.20.1-rc.1.apk", opened.toString())
            assertEquals(listOf(false, false, true), requests)
            assertEquals(4, pulses)
            generation++
        }
        ui.onNodeWithText("预发行版").assertIsSelected()
        ui.onNodeWithText("下载更新").assertExists()
        ui.runOnIdle {
            assertEquals(4, pulses)
            assertEquals(listOf(false, false, true, true), requests)
        }
        ui.onNodeWithText("正式版").performClick()
        ui.onNodeWithText("下载更新").assertDoesNotExist()
        ui.onNodeWithText("最新版本").assertDoesNotExist()
        ui.onNodeWithText("尚未检查").assertIsDisplayed()
        ui.onNodeWithText("关闭").performClick()
        ui.runOnIdle {
            assertEquals(6, pulses)
            assertEquals(4, requests.size)
        }
    }

    @Test fun changingChannelDiscardsPendingResponseAndManualCheckUsesFallbackPage() {
        val first = CompletableDeferred<Candidate?>()
        var requests = 0
        var pulses = 0
        var opened: Uri? = null
        ui.activity.getSharedPreferences("app_release_channel", 0).edit().putBoolean("preview", false).apply()
        ui.setContent {
            MaterialTheme {
                UpdateDialog(ReleaseFeed("Review"), "1.0.0", 1, pulse = { pulses++ }, load = {
                    if (++requests == 1) first.await() else Candidate("v1.0.1+2", "1.0.1", true, 2)
                }, open = { opened = it }) {}
            }
        }
        manual().assertIsNotEnabled()
        ui.onNodeWithText("正在检查…").assertIsDisplayed()
        ui.onNodeWithText("预发行版").performClick()
        manual().assertIsEnabled().performClick()
        ui.runOnIdle { first.complete(Candidate("v4.0.0", "4.0.0", true, 4, "Review_v4.0.0.apk")) }
        ui.onNodeWithText("1.0.1（2）").assertIsDisplayed()
        ui.onNodeWithText("下载更新").assertDoesNotExist()
        ui.onNodeWithText("查看发行页").performClick()
        ui.runOnIdle {
            assertEquals("https://github.com/Chengeeker/Review/releases/tag/v1.0.1%2B2", opened.toString())
            assertEquals(2, requests)
            assertEquals(3, pulses)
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
}

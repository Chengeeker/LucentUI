package dev.chengeeker.lucent.demo

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.chengeeker.lucent.LucentGlass
import dev.chengeeker.lucent.LucentTheme
import dev.chengeeker.lucent.demo.data.BackupCodec
import dev.chengeeker.lucent.demo.data.DemoDefaults
import dev.chengeeker.lucent.demo.data.DemoModel
import dev.chengeeker.lucent.demo.data.GlassPreset
import dev.chengeeker.lucent.demo.data.glassPresets
import dev.chengeeker.lucent.demo.data.glassSettings
import dev.chengeeker.lucent.demo.data.toGlassArray
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-mdpi", application = Application::class)
class CustomGlassSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun awaitSaved(condition: () -> Boolean) {
        compose.waitUntil(5_000) { compose.runOnIdle(condition) }
    }

    @Test fun oldBackupsRetainBothPresetMeanings() {
        for (classic in listOf(false, true)) {
            val settings = JSONObject().put("glass", true).put("translucent", classic)
            val backup = JSONObject().put("format", "lucent-ui").put("schema", 1).put("settings", settings)
            val restored = BackupCodec.decode(backup.toString().toByteArray(), null).getJSONObject("settings")
            assertEquals(classic, restored.getBoolean("translucent"))
            assertFalse(restored.getBoolean("customGlass"))
            assertTrue(restored.getJSONArray("glassPresets").length() == 0)
            assertEquals("", restored.getString("glassPresetName"))
            assertEquals(100, restored.getInt("glassRefraction"))
            assertEquals(63, restored.getInt("glassDispersion"))
            assertEquals(1.0, restored.getDouble("glassBlur"), 0.0)
            assertEquals(80, restored.getInt("glassHighlight"))
        }
    }

    @Test fun explicitOldDefaultsAndNamedPresetSurviveRestore() {
        val saved = GlassPreset("旧版通透", LucentGlass(100, 63, 0f, 100))
        val settings = JSONObject().put("glass", true).put("customGlass", true)
            .put("glassBlur", 0).put("glassHighlight", 100)
            .put("glassPresetName", saved.name).put("glassPresets", listOf(saved).toGlassArray())
        val backup = JSONObject().put("format", "lucent-ui").put("schema", 1).put("settings", settings)
        val restored = BackupCodec.decode(backup.toString().toByteArray(), null).getJSONObject("settings")
        assertEquals(saved.glass, restored.glassSettings())
        assertEquals(saved.name, restored.getString("glassPresetName"))
        assertEquals(listOf(saved), restored.glassPresets())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun exactInputValidatesBeforeApplyingAndResetUsesNewDefaults() {
        val model = DemoModel(compose.activity.application)
        compose.runOnIdle { model.saveSettings(mapOf("glass" to true, "customGlass" to true)) }
        val defaults = LucentGlass(100, 63, 1f, 80)
        awaitSaved { model.style().customGlass == defaults }
        compose.setContent { LucentTheme(model.style()) { CustomGlassPage(model) {} } }
        fun open(label: String) {
            compose.onNodeWithTag("glass-value-$label").performScrollTo().performClick()
            compose.onNodeWithTag("glass-input").assertIsDisplayed()
        }
        fun input() = compose.onNodeWithTag("glass-input")
        fun confirm() = compose.onNodeWithText("确定")

        open("模糊")
        for (invalid in listOf("24.5", "2.25")) {
            input().performTextReplacement(invalid)
            confirm().assertIsNotEnabled()
        }
        input().performTextReplacement("7.5")
        confirm().assertIsEnabled()
        compose.onNodeWithText("取消").performClick()
        input().assertDoesNotExist()
        compose.onNodeWithTag("glass-value-模糊").assertTextEquals("1 px")
        assertEquals(defaults, model.glassSettings())

        open("模糊")
        input().performTextReplacement("12.5")
        confirm().performClick()
        awaitSaved { model.glassSettings() == defaults.copy(blur = 12.5f) }
        compose.onNodeWithTag("glass-value-模糊").assertTextEquals("12.5 px")
        open("高光")
        input().performTextReplacement("137")
        input().performImeAction()
        awaitSaved { model.glassSettings() == defaults.copy(blur = 12.5f, highlight = 137) }
        compose.onNodeWithText("重置").performScrollTo().performClick()
        awaitSaved { model.glassSettings() == defaults }
        compose.onNodeWithTag("glass-value-高光").assertTextEquals("80%")
        assertEquals(defaults, DemoModel(compose.activity.application).style().customGlass)
    }

    @Test fun invalidValuesCannotEnterViaBackup() {
        for ((key, value) in listOf(
            "glassRefraction" to 146, "glassDispersion" to -1, "glassDispersion" to 251,
            "glassBlur" to 0.25, "glassBlur" to 24.5, "glassHighlight" to 201,
            "glassRefraction" to 42.9, "glassHighlight" to 4294967296L, "customGlass" to 1,
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                DemoDefaults.validate(JSONObject().put(key, value))
            }
        }
    }

    @Test fun customCanBeReopenedAndSurvivesPresetChangesAndRestart() {
        val app = compose.activity.application
        val model = DemoModel(app)
        val routes = mutableListOf<String>()
        fun entry() = compose.onNodeWithTag("glass-choice-entry")
        fun option(id: String) = compose.onNodeWithTag("glass-choice-row-$id")
        compose.setContent { MaterialTheme { DemoGlassChoice(model) { routes.add(it) } } }
        entry().assertDoesNotExist()
        compose.runOnIdle { model.set("glass", true) }
        awaitSaved { model.bool("glass") }
        entry().performClick()
        option("false").assertIsSelected()
        option("true").assertIsNotSelected()
        option("custom").assertIsNotSelected()
        compose.onNodeWithText("取消").performClick()
        assertNull(model.style().customGlass)
        entry().performClick()
        option("custom").performClick()
        awaitSaved { routes.size == 1 }
        assertEquals(CustomGlassRoute, routes.single())
        assertEquals(LucentGlass(), model.style().customGlass)
        entry().performClick()
        option("custom").assertIsSelected().performClick()
        compose.runOnIdle { assertEquals(2, routes.size) }

        val chosen = LucentGlass(145, 250, 12.5f, 200)
        compose.runOnIdle { model.saveCustomGlass(chosen) }
        awaitSaved { model.style().customGlass == chosen }
        val restored = BackupCodec.decode(BackupCodec.export(model.document, null), null)
        assertEquals(12.5, restored.getJSONObject("settings").getDouble("glassBlur"), 0.0)
        entry().performClick()
        option("true").performClick()
        awaitSaved { model.style().translucent && model.style().customGlass == null }
        assertEquals(chosen, model.glassSettings())
        entry().performClick()
        option("custom").performClick()
        awaitSaved { routes.size == 3 }
        compose.runOnIdle { model.set("glass", false) }
        awaitSaved { !model.bool("glass") }
        entry().assertDoesNotExist()
        assertNull(model.style().customGlass)
        compose.runOnIdle { model.set("glass", true) }
        awaitSaved { model.bool("glass") }
        assertEquals(chosen, DemoModel(app).style().customGlass)
    }

    @Test fun presetsUseNamesAndRemainUnchangedUntilExplicitlyUpdated() {
        val app = compose.activity.application
        val model = DemoModel(app)
        val original = LucentGlass(0, 50, 2.5f, 110)
        val adjusted = original.copy(refraction = 125)
        fun save(write: (() -> Unit) -> Unit) {
            var complete = false
            compose.runOnIdle { write { complete = true } }
            awaitSaved { complete }
        }
        save { model.saveSettings(mapOf("glass" to true, "translucent" to true), it) }
        save { model.storeGlassPreset("  雪山 ", original, it) }
        save { model.storeGlassPreset("晴空", original, it) }
        assertEquals("晴空", model.activeGlassPreset()?.name)
        assertEquals(listOf("雪山", "晴空"), model.glassPresets().map { it.name })

        compose.setContent { MaterialTheme { DemoGlassChoice(model) { fail("预设不应打开编辑器") } } }
        compose.onNodeWithTag("glass-choice-entry").performClick()
        compose.onNodeWithTag("glass-choice-row-custom").assertIsNotSelected()
        compose.onNodeWithTag("glass-choice-row-preset-1").assertIsSelected()
        compose.onNodeWithTag("glass-choice-row-preset-0").performScrollTo().performClick()
        awaitSaved { model.activeGlassPreset()?.name == "雪山" }
        compose.runOnIdle { model.saveCustomGlass(adjusted) }
        awaitSaved { model.glassSettings() == adjusted }
        assertNull(model.activeGlassPreset())
        assertEquals(GlassPreset("雪山", original), model.editingGlassPreset())
        save { model.storeGlassPreset("雪山", adjusted, it) }
        assertEquals(2, model.glassPresets().size)
        save { model.set("glass", false, it) }
        assertEquals(GlassPreset("雪山", adjusted), DemoModel(app).activeGlassPreset())
        save { model.set("glass", true, it) }
        val restored = BackupCodec.decode(BackupCodec.export(model.document, null), null).getJSONObject("settings")
        assertEquals("雪山", restored.getString("glassPresetName"))
        assertEquals(model.glassPresets(), restored.glassPresets())
        save { model.disableGlassPreset(it) }
        assertNull(model.style().customGlass)
        assertTrue(model.style().translucent)
        assertEquals(adjusted, model.glassSettings())
        save { model.applyGlassPreset("晴空", it) }
        assertEquals(original, model.style().customGlass)
        save { model.removeGlassPreset("晴空", it) }
        assertNull(model.editingGlassPreset())
        assertEquals(original, model.style().customGlass)
        assertEquals(listOf(GlassPreset("雪山", adjusted)), model.glassPresets())
    }

    @Test fun presetBackupChecksNamesShapeLimitsAndSelection() {
        val valid = GlassPreset("测试", LucentGlass())
        fun rejected(items: JSONArray, selected: String = "") {
            val settings = JSONObject().put("customGlass", true)
                .put("glassPresetName", selected).put("glassPresets", items)
            assertThrows(IllegalArgumentException::class.java) { DemoDefaults.validate(settings) }
        }
        val items = List(GlassPreset.MAX_COUNT) { valid.copy(name = "方案$it") }
        DemoDefaults.validate(JSONObject().put("glassPresets", items.toGlassArray()))
        rejected((items + valid).toGlassArray())
        rejected(listOf(valid, valid).toGlassArray())
        rejected(listOf(valid).toGlassArray(), "未保存")
        for (invalid in listOf("", " ", "分\n行", "空格 ", "长".repeat(21))) {
            val array = listOf(valid).toGlassArray()
            array.getJSONObject(0).put("name", invalid)
            rejected(array)
        }
        val corrupt = listOf(valid).toGlassArray()
        corrupt.getJSONObject(0).put("glassBlur", 3.25)
        rejected(corrupt)
        corrupt.getJSONObject(0).remove("glassBlur")
        rejected(corrupt)
    }
}

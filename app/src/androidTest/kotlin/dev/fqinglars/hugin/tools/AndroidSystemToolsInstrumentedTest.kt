package dev.fqinglars.hugin.tools

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fqinglars.hugin.agent.ToolCallResult
import dev.fqinglars.hugin.agent.ToolRegistry
import dev.fqinglars.hugin.system.HuginAccessibilityService
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidSystemToolsInstrumentedTest {
    @Test
    fun registersAndRunsShellOnDevice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = ToolRegistry()
        AndroidSystemTools(context).registerIn(registry)

        assertTrue(registry.contains("system.shell"))
        assertTrue(registry.contains("system.control"))
        assertTrue(registry.contains("system.open_url"))
        assertTrue(registry.contains("system.open_app"))
        assertTrue(registry.contains("system.open_settings"))
        assertTrue(registry.contains("ui.observe"))
        assertTrue(registry.contains("ui.act"))
        assertTrue(registry.contains("screen.keypoints"))

        val result = registry.call(
            "system.shell",
            buildJsonObject { put("command", "getprop ro.product.model") },
        )
        assertTrue("Unexpected result: " + result, result is ToolCallResult.Success)
        val text = (result as ToolCallResult.Success).content
        assertTrue("Expected exit=0 in " + text, text.startsWith("exit=0"))
        assertTrue("Expected model property in " + text, text.contains("\n"))

        val status = registry.call(
            "system.control",
            buildJsonObject { put("action", "status") },
        )
        assertTrue("Unexpected control status: " + status, status is ToolCallResult.Success)
        val statusText = (status as ToolCallResult.Success).content
        assertTrue("Expected accessibility status", statusText.contains("AccessibilityService"))

        val badAction = registry.call(
            "system.control",
            buildJsonObject { put("action", "unknown_action") },
        )
        assertTrue("Expected failure for unknown action", badAction is ToolCallResult.Failure)
    }

    @Test
    fun controlPerformsGlobalActionWhenAccessibilityEnabled() = runBlocking {
        var connected = HuginAccessibilityService.isConnected
        var waited = 0
        while (!connected && waited < 2_000) {
            delay(100)
            waited += 100
            connected = HuginAccessibilityService.isConnected
        }
        assumeTrue("Accessibility service is not enabled", connected)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = ToolRegistry()
        AndroidSystemTools(context).registerIn(registry)
        val result = registry.call(
            "system.control",
            buildJsonObject { put("action", "home") },
        )
        assertTrue("Expected success: " + result, result is ToolCallResult.Success)
    }

    @Test
    fun screenKeypointsReturnsCoordinatesWhenAccessibilityEnabled() = runBlocking {
        var connected = HuginAccessibilityService.isConnected
        var waited = 0
        while (!connected && waited < 5_000) {
            delay(100)
            waited += 100
            connected = HuginAccessibilityService.isConnected
        }
        assumeTrue("Accessibility service is not enabled", connected)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = ToolRegistry()
        AndroidSystemTools(context).registerIn(registry)
        val result = registry.call(
            "screen.keypoints",
            buildJsonObject { put("max_points", 12) },
        )
        assertTrue("Expected screen.keypoints success: " + result, result is ToolCallResult.Success)
        val text = (result as ToolCallResult.Success).content
        android.util.Log.i("ScreenKeypointsTest", text)
        assertTrue("Expected keypoints header: " + text, text.contains("Ключевые точки экрана"))
        assertTrue("Expected at least one point: " + text, Regex("\\np\\d+ · x=").containsMatchIn(text))
    }

    @Test
    fun observesUiAndActsByNodeIdWhenAccessibilityEnabled() = runBlocking {
        var connected = HuginAccessibilityService.isConnected
        var waited = 0
        while (!connected && waited < 2_000) {
            delay(100)
            waited += 100
            connected = HuginAccessibilityService.isConnected
        }
        assumeTrue("Accessibility service is not enabled", connected)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = ToolRegistry()
        AndroidSystemTools(context).registerIn(registry)

        val observed = registry.call(
            "ui.observe",
            buildJsonObject { put("max_nodes", 80) },
        )
        assertTrue("Expected observation success: " + observed, observed is ToolCallResult.Success)
        val text = (observed as ToolCallResult.Success).content
        assertTrue("Expected header in observation: " + text, text.contains("Активное окно"))
        assertTrue("Expected node ids in observation: " + text, text.contains("n1"))

        val stale = registry.call(
            "ui.act",
            buildJsonObject {
                put("node_id", "missing-node")
                put("action", "click")
            },
        )
        assertTrue("Expected failure for missing node", stale is ToolCallResult.Failure)

        val badAction = registry.call(
            "ui.act",
            buildJsonObject {
                put("node_id", "n1")
                put("action", "explode")
            },
        )
        assertTrue("Expected failure for unknown ui action", badAction is ToolCallResult.Failure)
    }
}

package dev.fqinglars.hugin.tools

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fqinglars.hugin.agent.ToolCallResult
import dev.fqinglars.hugin.agent.ToolRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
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
        assertTrue(registry.contains("system.open_url"))
        assertTrue(registry.contains("system.open_app"))
        assertTrue(registry.contains("system.open_settings"))

        val result = registry.call(
            "system.shell",
            buildJsonObject { put("command", "getprop ro.product.model") },
        )
        assertTrue("Unexpected result: " + result, result is ToolCallResult.Success)
        val text = (result as ToolCallResult.Success).content
        assertTrue("Expected exit=0 in " + text, text.startsWith("exit=0"))
        assertTrue("Expected model property in " + text, text.contains("\n"))
    }
}

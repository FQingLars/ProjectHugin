package dev.fqinglars.hugin.llm

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModelCatalogClientTest {
    @Test
    fun `reads model specific reasoning levels and preserves explicit empty lists`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                """{"data":[{"id":"glm","reasoning":{"supported_efforts":["low","high","max"]}},
                    {"id":"kimi","effort":{"supported_levels":["max"]}},
                    {"id":"plain","reasoning_efforts":[]},{"id":"unknown"}]}""",
            ))
            val models = ModelCatalogClient().listModels(server.url("/v1").toString()).associateBy { it.id }
            assertEquals(listOf("low", "high", "max"), models.getValue("glm").reasoningEfforts)
            assertEquals(listOf("max"), models.getValue("kimi").reasoningEfforts)
            assertEquals(emptyList<String>(), models.getValue("plain").reasoningEfforts)
            assertEquals(null, models.getValue("unknown").reasoningEfforts)
        }
    }

    @Test
    fun `lists models sorted with labels and sends bearer key`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":[{"id":"b-model","name":"B Model"},{"id":"a-model"},{"id":"b-model"}]}""",
            ),
        )
        server.start()
        try {
            val client = ModelCatalogClient()
            val models = client.listModels(server.url("/v1").toString(), "secret")
            assertEquals(
                listOf(ModelOption("a-model", "a-model"), ModelOption("b-model", "B Model · b-model")),
                models,
            )
            val request = server.takeRequest()
            assertEquals("/v1/models", request.path)
            assertEquals("Bearer secret", request.getHeader("Authorization"))
            assertEquals("application/json", request.getHeader("Accept"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `does not send authorization header when key is blank`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"id":"local"}]}"""))
        server.start()
        try {
            val client = ModelCatalogClient()
            val models = client.listModels(server.url("/v1").toString())
            assertEquals(listOf(ModelOption("local")), models)
            val request = server.takeRequest()
            assertNull(request.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `http error becomes model catalog exception`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))
        server.start()
        try {
            val client = ModelCatalogClient()
            val error = assertThrows(ModelCatalogException::class.java) {
                runBlocking { client.listModels(server.url("/v1").toString(), "bad") }
            }
            assertTrue(error.message.orEmpty().contains("401"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `malformed or empty responses are rejected`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("not json"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"models":[{"id":"m"}]}"""))
        server.start()
        try {
            val client = ModelCatalogClient()
            assertThrows(ModelCatalogException::class.java) {
                runBlocking { client.listModels(server.url("/v1").toString()) }
            }
            assertThrows(ModelCatalogException::class.java) {
                runBlocking { client.listModels(server.url("/v1").toString()) }
            }
            assertEquals(listOf(ModelOption("m")), client.listModels(server.url("/v1").toString()))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `blank base url fails before network`() = runBlocking {
        val client = ModelCatalogClient()
        assertThrows(ModelCatalogException::class.java) {
            runBlocking { client.listModels("  ") }
        }
    }
}

package dev.fqinglars.hugin.stt

import dev.fqinglars.hugin.models.ModelSource
import dev.fqinglars.hugin.settings.SttEngineKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SttModelCatalogTest {
    @Test
    fun `provides models for T-One, GigaAM and Whisper`() {
        assertEquals(1, SttModelCatalog.forEngine(SttEngineKind.TONE).size)
        assertEquals(2, SttModelCatalog.forEngine(SttEngineKind.GIGAAM).size)
        assertEquals(2, SttModelCatalog.forEngine(SttEngineKind.WHISPER).size)
        assertEquals(5, SttModelCatalog.models.size)
        assertTrue(SttModelCatalog.models.all { it.source is ModelSource.RemoteFiles })

        val tOne = SttModelCatalog.forEngine(SttEngineKind.TONE).single()
        assertEquals("t-one", tOne.id)
        assertEquals("t-one", tOne.modelDir)
        assertEquals(listOf("tone_model.onnx"), tOne.requiredFiles)
        assertTrue(tOne.source is ModelSource.RemoteFiles)
        val tOneFiles = (tOne.source as ModelSource.RemoteFiles).files
        assertEquals("tone_model.onnx", tOneFiles.single().relativePath)
        assertTrue(tOneFiles.single().url.endsWith("/t-tech/T-one/resolve/main/model.onnx"))
        assertEquals(144_193_371L, tOne.sizeBytes)

        val giga = SttModelCatalog.forEngine(SttEngineKind.GIGAAM)
        assertEquals("gigaam-v3-ctc", SttModelCatalog.defaultFor(SttEngineKind.GIGAAM)?.id)
        assertEquals(listOf("model.int8.onnx", "tokens.txt"), giga.first().requiredFiles)
        assertTrue(giga.any { it.id == "gigaam-v3-ctc-punct" })
        assertTrue(giga.all { it.layout is SttModelLayout.NeMoCtc })
        assertTrue(giga.all { it.source is ModelSource.RemoteFiles })
        giga.forEach { option ->
            val files = (option.source as ModelSource.RemoteFiles).files
            assertEquals(option.requiredFiles.toSet(), files.map { it.relativePath }.toSet())
        }

        val whisper = SttModelCatalog.forEngine(SttEngineKind.WHISPER)
        assertEquals("whisper-tiny", SttModelCatalog.defaultFor(SttEngineKind.WHISPER)?.id)
        assertEquals("whisper-base", whisper.last().id)
        assertTrue(whisper.all { it.layout is SttModelLayout.Whisper })
        assertTrue(whisper.all { it.sizeBytes > 100_000_000L })
        whisper.forEach { option ->
            val files = (option.source as ModelSource.RemoteFiles).files
            assertEquals(option.requiredFiles.toSet(), files.map { it.relativePath }.toSet())
            assertTrue(files.all { it.url.contains("/sherpa-onnx-whisper-") })
        }
    }

    @Test
    fun `required files match catalog sizes and lookup works`() {
        SttModelCatalog.models.forEach { option ->
            val files = (option.source as ModelSource.RemoteFiles).files
            assertTrue(option.requiredFiles.all { path -> files.any { it.relativePath == path } })
            assertTrue(option.sizeBytes > 0)
            assertEquals(option, SttModelCatalog.byId(option.id))
        }
        assertNotNull(SttModelCatalog.byId("gigaam-v3-ctc-punct"))
        assertEquals(null, SttModelCatalog.byId("missing"))
        assertTrue(SttModelCatalog.formatSize(103_609_903L).contains("99"))
    }
}

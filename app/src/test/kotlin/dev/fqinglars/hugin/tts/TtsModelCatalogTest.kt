package dev.fqinglars.hugin.tts

import dev.fqinglars.hugin.settings.TtsEngineKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TtsModelCatalogTest {
    @Test
    fun `provides piper and supertonic models with remote sources`() {
        val piper = TtsModelCatalog.forEngine(TtsEngineKind.PIPER)
        assertEquals(4, piper.size)
        assertTrue(piper.all { it.engine == TtsEngineKind.PIPER })
        assertTrue(piper.all { it.source is TtsModelSource.Archive })
        assertTrue(piper.any { it.id == "ru_RU-irina-medium" })
        assertEquals("ru_RU-irina-medium", TtsModelCatalog.defaultFor(TtsEngineKind.PIPER)?.id)

        val supertonic = TtsModelCatalog.forEngine(TtsEngineKind.SUPERTONIC)
        assertEquals(1, supertonic.size)
        val source = supertonic.single().source as TtsModelSource.RemoteFiles
        assertTrue(source.files.any { it.relativePath == "onnx/tts.json" })
        assertTrue(source.files.any { it.relativePath == "voice_styles/M1.json" })
        assertTrue(source.files.any { it.relativePath == "onnx/vector_estimator.onnx" })
        assertTrue(supertonic.single().sizeBytes > 300_000_000L)

        assertTrue(TtsModelCatalog.forEngine(TtsEngineKind.NONE).isEmpty())
        assertNotNull(TtsModelCatalog.byId("supertonic-3"))
        assertEquals(null, TtsModelCatalog.byId("missing"))
        assertTrue(TtsModelCatalog.formatSize(67_153_308L).contains("64"))
    }
}

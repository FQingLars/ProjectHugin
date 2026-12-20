package dev.fqinglars.hugin.stt

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fqinglars.hugin.agent.SttConfig
import dev.fqinglars.hugin.agent.SttEvent
import dev.fqinglars.hugin.models.ModelLocator
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class TOneSttEngineInstrumentedTest {
    @Test
    fun transcribesRussianSpeechSample() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val model = ModelLocator.tOneModel(context)
        assumeTrue("T-One model is not pushed to " + model.absolutePath, model.isFile)
        val testContext = InstrumentationRegistry.getInstrumentation().context
        val pcm = loadPcmFromWavAsset(testContext, "tone_sample_ru.wav")
        assertTrue("Sample asset is empty", pcm.isNotEmpty())

        val engine = TOneSttEngine(model)
        val chunks = flow {
            var offset = 0
            val chunkSize = 9600 // 300 ms of 16 kHz PCM16
            while (offset < pcm.size) {
                val end = minOf(offset + chunkSize, pcm.size)
                emit(pcm.copyOfRange(offset, end))
                offset = end
            }
        }
        val started = System.currentTimeMillis()
        try {
            val events = runBlocking { engine.transcribe(chunks, SttConfig(sampleRate = 16_000)).toList() }
            val elapsed = System.currentTimeMillis() - started
            val finalText = events.filterIsInstance<SttEvent.Final>().lastOrNull()?.text.orEmpty()
            val partials = events.filterIsInstance<SttEvent.Partial>().map { it.text }
            val errors = events.filterIsInstance<SttEvent.Error>().map { it.message }
            Log.i("TOneTest", "elapsedMs=" + elapsed + " final='" + finalText + "' partials=" + partials + " errors=" + errors)
            assertTrue("STT errors: " + errors, errors.isEmpty())
            assertTrue("Expected non-empty Russian transcript, got '" + finalText + "'", finalText.length >= 5)
            assertTrue("Expected Cyrillic transcript, got '" + finalText + "'", Regex("[а-яё]", RegexOption.IGNORE_CASE).containsMatchIn(finalText))
        } finally {
            engine.close()
        }
    }

    private fun loadPcmFromWavAsset(context: Context, name: String): ByteArray {
        val bytes = context.assets.open(name).use { it.readBytes() }
        require(bytes.size > 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "Not a WAV file" }
        var offset = 12
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buffer.getInt(offset + 4)
            if (chunkId == "data") {
                val start = offset + 8
                val end = minOf(bytes.size, start + chunkSize)
                return bytes.copyOfRange(start, end)
            }
            offset += 8 + chunkSize + (chunkSize and 1)
        }
        error("WAV data chunk not found")
    }
}

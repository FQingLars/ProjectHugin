package dev.fqinglars.hugin.tts

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fqinglars.hugin.agent.TtsConfig
import dev.fqinglars.hugin.models.ModelLocator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class SupertonicTtsEngineInstrumentedTest {
    @Test
    fun synthesizesRussianPhrase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val onnxDir = ModelLocator.supertonicOnnxDir(context)
        val style = ModelLocator.supertonicVoiceStyle(context, "M1")
        assumeTrue(
            "Supertonic models are not pushed to " + onnxDir.absolutePath,
            File(onnxDir, "tts.json").isFile && style.isFile,
        )

        val engine = SupertonicTtsEngine(onnxDir, style, totalSteps = 8, speed = 1.05)
        try {
            val started = System.currentTimeMillis()
            val audio = engine.synthesize("Привет, это Хьюгин. Как дела?", TtsConfig(language = "ru"))
            val elapsed = System.currentTimeMillis() - started
            val samples = ShortArray(audio.pcm.size / 2) { index ->
                ((audio.pcm[index * 2].toInt() and 0xFF) or (audio.pcm[index * 2 + 1].toInt() shl 8)).toShort()
            }
            val rms = if (samples.isEmpty()) 0.0 else sqrt(samples.sumOf { it.toDouble() * it.toDouble() } / samples.size)
            Log.i(
                "SupertonicTest",
                "sampleRate=" + audio.sampleRate + " samples=" + samples.size +
                    " durationSec=" + (samples.size.toDouble() / audio.sampleRate) +
                    " elapsedMs=" + elapsed + " rms=" + rms,
            )
            assertEquals(44_100, audio.sampleRate)
            assertTrue("Expected non-empty PCM", audio.pcm.size > 44_100)
            assertTrue("Expected non-silent audio, rms=" + rms, rms > 100.0)
        } finally {
            engine.close()
        }
    }
}

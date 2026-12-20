package dev.fqinglars.hugin.tts

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import dev.fqinglars.hugin.agent.TtsAudio
import dev.fqinglars.hugin.agent.TtsConfig
import dev.fqinglars.hugin.agent.TtsEngine
import dev.fqinglars.hugin.models.PiperModelFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.math.roundToInt

/**
 * Lightweight Russian TTS on top of Piper VITS (ONNX) via sherpa-onnx.
 * The model directory contains the .onnx model, tokens.txt and espeak-ng-data/.
 */
class PiperTtsEngine(
    files: PiperModelFiles,
    numThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
    private val speed: Float = 1.0f,
) : TtsEngine, Closeable {
    private val lock = Any()
    private val tts: OfflineTts

    init {
        require(files.model.isFile) { "Piper модель не найдена: " + files.model.absolutePath }
        require(files.tokens.isFile) { "Piper tokens.txt не найден: " + files.tokens.absolutePath }
        require(File(files.dataDir, "phondata").isFile) {
            "Piper espeak-ng-data не найден: " + files.dataDir.absolutePath
        }
        val vits = OfflineTtsVitsModelConfig(
            model = files.model.absolutePath,
            tokens = files.tokens.absolutePath,
            dataDir = files.dataDir.absolutePath,
        )
        val modelConfig = OfflineTtsModelConfig(
            vits = vits,
            numThreads = numThreads.coerceAtLeast(1),
            debug = false,
            provider = "cpu",
        )
        val config = OfflineTtsConfig(
            model = modelConfig,
            maxNumSentences = 1,
            silenceScale = 0.2f,
        )
        tts = OfflineTts(config = config)
    }

    override suspend fun synthesize(text: String, config: TtsConfig): TtsAudio = withContext(Dispatchers.Default) {
        synchronized(lock) {
            require(text.isNotBlank()) { "Text must not be blank" }
            val generated = tts.generate(text = text.trim(), sid = 0, speed = speed)
            val samples = generated.samples
            require(samples.isNotEmpty()) { "Piper вернул пустой аудиофрагмент" }
            val pcm = ByteArray(samples.size * 2)
            for (i in samples.indices) {
                val sample = (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
                pcm[i * 2] = (sample and 0xFF).toByte()
                pcm[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
            }
            TtsAudio(pcm = pcm, sampleRate = generated.sampleRate)
        }
    }

    override fun close() {
        runCatching { tts.release() }
    }
}

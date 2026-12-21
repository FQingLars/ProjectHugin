package dev.fqinglars.hugin.stt

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import dev.fqinglars.hugin.agent.SttConfig
import dev.fqinglars.hugin.agent.SttEngine
import dev.fqinglars.hugin.agent.SttEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File

/**
 * Offline sherpa-onnx STT engine for non-streaming models (GigaAM CTC, Whisper).
 * Audio is collected until the turn ends, decoded once, and emitted as SttEvent.Final.
 */
class SherpaOfflineSttEngine private constructor(
    private val recognizer: OfflineRecognizer,
) : SttEngine, Closeable {
    private val lock = Any()

    override fun transcribe(audio: Flow<ByteArray>, config: SttConfig): Flow<SttEvent> = flow {
        if (config.sampleRate != SAMPLE_RATE) {
            emit(SttEvent.Error("Модель STT ожидает PCM 16 кГц, получено " + config.sampleRate))
            return@flow
        }
        val buffer = ByteArrayOutputStream()
        try {
            audio.collect { chunk -> buffer.write(chunk) }
            val samples = Pcm16Converter.toFloatArray(buffer.toByteArray())
            if (samples.isEmpty()) {
                emit(SttEvent.Final(""))
                return@flow
            }
            val text = synchronized(lock) {
                val stream = recognizer.createStream()
                try {
                    stream.acceptWaveform(samples, SAMPLE_RATE)
                    recognizer.decode(stream)
                    recognizer.getResult(stream).text
                } finally {
                    runCatching { stream.release() }
                }
            }
            emit(SttEvent.Final(text.trim()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(SttEvent.Error(e.message ?: "Ошибка распознавания речи"))
        }
    }

    override fun close() {
        runCatching { recognizer.release() }
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val FEATURE_DIM = 80

        fun nemoCtc(
            model: File,
            tokens: File,
            numThreads: Int = defaultThreads(),
        ): SherpaOfflineSttEngine {
            require(model.isFile) { "Модель STT не найдена: " + model.absolutePath }
            require(tokens.isFile) { "tokens.txt не найден: " + tokens.absolutePath }
            val modelConfig = OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = model.absolutePath),
                numThreads = numThreads,
                debug = false,
                provider = "cpu",
                tokens = tokens.absolutePath,
            )
            return create(modelConfig)
        }

        fun whisper(
            encoder: File,
            decoder: File,
            tokens: File,
            language: String = "",
            numThreads: Int = defaultThreads(),
        ): SherpaOfflineSttEngine {
            require(encoder.isFile) { "Whisper encoder не найден: " + encoder.absolutePath }
            require(decoder.isFile) { "Whisper decoder не найден: " + decoder.absolutePath }
            require(tokens.isFile) { "Whisper tokens не найден: " + tokens.absolutePath }
            val modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = encoder.absolutePath,
                    decoder = decoder.absolutePath,
                    language = language,
                    task = "transcribe",
                    tailPaddings = 300,
                ),
                numThreads = numThreads,
                debug = false,
                provider = "cpu",
                tokens = tokens.absolutePath,
            )
            return create(modelConfig)
        }

        private fun create(modelConfig: OfflineModelConfig): SherpaOfflineSttEngine {
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(
                    sampleRate = SAMPLE_RATE,
                    featureDim = FEATURE_DIM,
                    dither = 0f,
                ),
                modelConfig = modelConfig,
                decodingMethod = "greedy_search",
            )
            return SherpaOfflineSttEngine(OfflineRecognizer(config = config))
        }

        private fun defaultThreads(): Int =
            Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
    }
}

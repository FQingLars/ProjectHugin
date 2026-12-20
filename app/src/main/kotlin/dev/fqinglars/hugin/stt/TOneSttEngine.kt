package dev.fqinglars.hugin.stt

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import dev.fqinglars.hugin.agent.SttConfig
import dev.fqinglars.hugin.agent.SttEngine
import dev.fqinglars.hugin.agent.SttEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import java.io.Closeable
import java.io.File
import java.nio.IntBuffer
import java.nio.ShortBuffer

class TOneSttEngine(private val modelPath: File) : SttEngine, Closeable {
    private val lock = Any()
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        require(modelPath.isFile) { "Модель T-One не найдена: " + modelPath.absolutePath }
        session = try {
            environment.createSession(modelPath.absolutePath)
        } catch (e: Exception) {
            throw IllegalStateException("Не удалось загрузить модель T-One: " + e.message, e)
        }
    }

    override fun transcribe(audio: Flow<ByteArray>, config: SttConfig): Flow<SttEvent> = flow {
        if (config.sampleRate != 16_000) {
            emit(SttEvent.Error("T-One ожидает PCM 16 кГц, получено " + config.sampleRate))
            return@flow
        }
        val downsampler = Pcm16To8kDownsampler()
        val splitter = TOneLogprobSplitter()
        val state = ShortArray(STATE_SIZE)
        val pending = IntArray(CHUNK_SAMPLES)
        var pendingCount = 0
        val text = StringBuilder()

        try {
            processChunk(IntArray(CHUNK_SAMPLES), state, splitter, text, isLast = false)
            audio.collect { bytes ->
                val samples = downsampler.feed(bytes)
                for (sample in samples) {
                    pending[pendingCount++] = sample
                    if (pendingCount == CHUNK_SAMPLES) {
                        processChunk(pending.copyOf(), state, splitter, text, isLast = false)
                        pendingCount = 0
                    }
                }
            }
            for (sample in downsampler.flush()) {
                pending[pendingCount++] = sample
                if (pendingCount == CHUNK_SAMPLES) {
                    processChunk(pending.copyOf(), state, splitter, text, isLast = false)
                    pendingCount = 0
                }
            }
            if (pendingCount > 0) {
                for (i in pendingCount until CHUNK_SAMPLES) pending[i] = 0
                processChunk(pending.copyOf(), state, splitter, text, isLast = false)
            }
            val finalFrames = runModel(IntArray(CHUNK_SAMPLES), state)
            appendPhrases(splitter.push(finalFrames, isLast = true), text)
            emit(SttEvent.Final(text.toString().trim()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(SttEvent.Error(e.message ?: "Ошибка распознавания T-One"))
        }
    }

    private suspend fun FlowCollector<SttEvent>.processChunk(
        chunk: IntArray,
        state: ShortArray,
        splitter: TOneLogprobSplitter,
        text: StringBuilder,
        isLast: Boolean,
    ) {
        val frames = runModel(chunk, state)
        val phrases = splitter.push(frames, isLast)
        if (appendPhrases(phrases, text)) {
            emit(SttEvent.Partial(text.toString().trim()))
        }
    }

    private fun appendPhrases(phrases: List<TOnePhrase>, text: StringBuilder): Boolean {
        var changed = false
        for (phrase in phrases) {
            val piece = TOneCtcDecoder.greedyDecode(phrase.frames)
            if (piece.isNotBlank()) {
                if (text.isNotEmpty() && !text.endsWith(" ")) text.append(' ')
                text.append(piece.trim())
                changed = true
            }
        }
        return changed
    }

    private fun runModel(chunk: IntArray, state: ShortArray): List<FloatArray> = synchronized(lock) {
        val signalBuffer = IntBuffer.wrap(chunk)
        val stateBuffer = ShortBuffer.wrap(state)
        val signalTensor = OnnxTensor.createTensor(
            environment,
            signalBuffer,
            longArrayOf(1, CHUNK_SAMPLES.toLong(), 1),
        )
        val stateTensor = OnnxTensor.createTensor(
            environment,
            stateBuffer,
            longArrayOf(1, STATE_SIZE.toLong()),
            OnnxJavaType.FLOAT16,
        )
        try {
            session.run(mapOf("signal" to signalTensor, "state" to stateTensor)).use { result ->
                val logprobsTensor = result.get(0) as OnnxTensor
                val stateNextTensor = result.get(1) as OnnxTensor
                val logprobValues = FloatArray(FRAMES_PER_CHUNK * CLASS_COUNT)
                logprobsTensor.floatBuffer.get(logprobValues)
                stateNextTensor.shortBuffer.get(state)
                return List(FRAMES_PER_CHUNK) { frame ->
                    FloatArray(CLASS_COUNT) { cls -> logprobValues[frame * CLASS_COUNT + cls] }
                }
            }
        } finally {
            signalTensor.close()
            stateTensor.close()
        }
    }

    override fun close() {
        session.close()
    }

    companion object {
        const val SAMPLE_RATE = 8_000
        const val CHUNK_SAMPLES = 2400
        const val STATE_SIZE = 219_729
        const val CLASS_COUNT = 35
        const val FRAMES_PER_CHUNK = 10
    }
}

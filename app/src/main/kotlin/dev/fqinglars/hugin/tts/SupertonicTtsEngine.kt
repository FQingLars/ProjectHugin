package dev.fqinglars.hugin.tts

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import dev.fqinglars.hugin.agent.TtsAudio
import dev.fqinglars.hugin.agent.TtsConfig
import dev.fqinglars.hugin.agent.TtsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Random
import kotlin.math.ceil
import kotlin.math.roundToInt

class SupertonicTtsEngine(
    private val onnxDir: File,
    private val voiceStyleFile: File,
    private val totalSteps: Int = 8,
    private val speed: Double = 1.05,
    private val silenceSeconds: Double = 0.3,
) : TtsEngine, Closeable {
    private val lock = Any()
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val random = Random()
    private val sampleRate: Int
    private val baseChunkSize: Int
    private val chunkCompressFactor: Int
    private val latentDim: Int
    private val indexer: IntArray
    private val styleTtl: FloatArray
    private val styleTtlShape: LongArray
    private val styleDp: FloatArray
    private val styleDpShape: LongArray
    private val durationPredictor: OrtSession
    private val textEncoder: OrtSession
    private val vectorEstimator: OrtSession
    private val vocoder: OrtSession

    init {
        require(totalSteps > 0) { "totalSteps must be positive" }
        require(speed > 0.0) { "speed must be positive" }
        val configFile = File(onnxDir, "tts.json")
        require(configFile.isFile) { "Supertonic tts.json не найден: " + configFile.absolutePath }
        require(voiceStyleFile.isFile) { "Supertonic voice style не найден: " + voiceStyleFile.absolutePath }
        val config = Json.parseToJsonElement(configFile.readText()).jsonObject
        val ae = config["ae"]!!.jsonObject
        val ttl = config["ttl"]!!.jsonObject
        sampleRate = ae["sample_rate"]!!.jsonPrimitive.int
        baseChunkSize = ae["base_chunk_size"]!!.jsonPrimitive.int
        chunkCompressFactor = ttl["chunk_compress_factor"]!!.jsonPrimitive.int
        latentDim = ttl["latent_dim"]!!.jsonPrimitive.int
        val indexerFile = File(onnxDir, "unicode_indexer.json")
        require(indexerFile.isFile) { "Supertonic unicode_indexer.json не найден" }
        indexer = Json.parseToJsonElement(indexerFile.readText()).jsonArray.map { it.jsonPrimitive.int }.toIntArray()
        val styleRoot = Json.parseToJsonElement(voiceStyleFile.readText()).jsonObject
        val styleTtlObject = styleRoot["style_ttl"]!!.jsonObject
        val styleDpObject = styleRoot["style_dp"]!!.jsonObject
        styleTtlShape = styleTtlObject["dims"]!!.jsonArray.map { it.jsonPrimitive.long }.toLongArray()
        styleDpShape = styleDpObject["dims"]!!.jsonArray.map { it.jsonPrimitive.long }.toLongArray()
        styleTtl = flatten(styleTtlObject["data"]!!, ArrayList()).toFloatArray()
        styleDp = flatten(styleDpObject["data"]!!, ArrayList()).toFloatArray()
        durationPredictor = createSession("duration_predictor.onnx")
        textEncoder = createSession("text_encoder.onnx")
        vectorEstimator = createSession("vector_estimator.onnx")
        vocoder = createSession("vocoder.onnx")
    }

    override suspend fun synthesize(text: String, config: TtsConfig): TtsAudio = withContext(Dispatchers.Default) {
        synchronized(lock) {
            require(text.isNotBlank()) { "Text must not be blank" }
            val lang = config.language ?: SupertonicTextNormalizer.detectLanguage(text)
            val maxLen = if (lang == "ko" || lang == "ja") 120 else 300
            val chunks = SupertonicTextNormalizer.chunkText(text.trim(), maxLen)
            val output = ByteArrayOutputStream()
            val silenceSamples = (silenceSeconds * sampleRate).toInt()
            chunks.forEachIndexed { index, chunk ->
                val pcm = synthesizeChunk(chunk, lang)
                if (index > 0) output.write(ByteArray(silenceSamples * 2))
                output.write(pcm)
            }
            TtsAudio(pcm = output.toByteArray(), sampleRate = sampleRate)
        }
    }

    private fun synthesizeChunk(text: String, lang: String): ByteArray {
        val processed = SupertonicTextNormalizer.preprocess(text, lang)
        val ids = ArrayList<Long>()
        var index = 0
        while (index < processed.length) {
            val codePoint = processed.codePointAt(index)
            index += Character.charCount(codePoint)
            if (codePoint < indexer.size) {
                val mapped = indexer[codePoint]
                if (mapped >= 0) ids.add(mapped.toLong())
            }
        }
        require(ids.isNotEmpty()) { "No encodable characters in text" }
        val textIds = ids.toLongArray()
        val textLength = textIds.size
        val textMask = FloatArray(textLength) { 1f }

        val durationValues = runFloat(
            durationPredictor,
            mapOf(
                "text_ids" to longTensor(textIds, 1, textLength.toLong()),
                "style_dp" to floatTensor(styleDp, *styleDpShape),
                "text_mask" to floatTensor(textMask, 1, 1, textLength.toLong()),
            ),
        )
        val duration = durationValues[0].toDouble() / speed
        require(duration > 0.0 && duration.isFinite()) { "Invalid duration predicted: " + duration }

        val textEmbedding = runFloat(
            textEncoder,
            mapOf(
                "text_ids" to longTensor(textIds, 1, textLength.toLong()),
                "style_ttl" to floatTensor(styleTtl, *styleTtlShape),
                "text_mask" to floatTensor(textMask, 1, 1, textLength.toLong()),
            ),
        )
        val latentDimTotal = latentDim * chunkCompressFactor
        val chunkSize = baseChunkSize * chunkCompressFactor
        val wavLengths = (duration * sampleRate).toLong()
        val latentLength = ((duration * sampleRate + chunkSize - 1) / chunkSize).toInt().coerceAtLeast(1)
        val latentLengths = (wavLengths + chunkSize - 1) / chunkSize
        val latentMask = FloatArray(latentLength) { if (it < latentLengths) 1f else 0f }
        var latent = FloatArray(latentDimTotal * latentLength) { random.nextGaussian().toFloat() }
        for (d in 0 until latentDimTotal) {
            for (l in 0 until latentLength) {
                latent[d * latentLength + l] *= latentMask[l]
            }
        }
        for (step in 0 until totalSteps) {
            latent = runFloat(
                vectorEstimator,
                mapOf(
                    "noisy_latent" to floatTensor(latent, 1, latentDimTotal.toLong(), latentLength.toLong()),
                    "text_emb" to floatTensor(textEmbedding, 1, TEXT_EMB_DIM.toLong(), textLength.toLong()),
                    "style_ttl" to floatTensor(styleTtl, *styleTtlShape),
                    "latent_mask" to floatTensor(latentMask, 1, 1, latentLength.toLong()),
                    "text_mask" to floatTensor(textMask, 1, 1, textLength.toLong()),
                    "current_step" to floatTensor(floatArrayOf(step.toFloat()), 1),
                    "total_step" to floatTensor(floatArrayOf(totalSteps.toFloat()), 1),
                ),
            )
        }
        val wav = runFloat(
            vocoder,
            mapOf("latent" to floatTensor(latent, 1, latentDimTotal.toLong(), latentLength.toLong())),
        )
        val frames = minOf(wav.size, (duration * sampleRate).toInt().coerceAtLeast(0))
        val pcm = ByteArray(frames * 2)
        for (i in 0 until frames) {
            val sample = (wav[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
            pcm[i * 2] = (sample and 0xFF).toByte()
            pcm[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        return pcm
    }

    private fun createSession(fileName: String): OrtSession {
        val file = File(onnxDir, fileName)
        require(file.isFile) { "Supertonic model missing: " + file.absolutePath }
        return try {
            environment.createSession(file.absolutePath)
        } catch (e: Exception) {
            throw IllegalStateException("Не удалось загрузить " + fileName + ": " + e.message, e)
        }
    }

    private fun runFloat(session: OrtSession, inputs: Map<String, OnnxTensor>): FloatArray {
        try {
            session.run(inputs).use { result ->
                val tensor = result.get(0) as OnnxTensor
                val buffer = tensor.floatBuffer
                val values = FloatArray(buffer.remaining())
                buffer.get(values)
                return values
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    private fun floatTensor(values: FloatArray, vararg shape: Long): OnnxTensor =
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), shape)

    private fun longTensor(values: LongArray, vararg shape: Long): OnnxTensor =
        OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape)

    private fun flatten(element: JsonElement, output: MutableList<Float>): MutableList<Float> {
        when (element) {
            is JsonArray -> element.forEach { flatten(it, output) }
            is JsonPrimitive -> output.add(element.float)
            else -> throw IllegalArgumentException("Unexpected style data")
        }
        return output
    }

    override fun close() {
        runCatching { durationPredictor.close() }
        runCatching { textEncoder.close() }
        runCatching { vectorEstimator.close() }
        runCatching { vocoder.close() }
    }

    companion object {
        private const val TEXT_EMB_DIM = 256
    }
}

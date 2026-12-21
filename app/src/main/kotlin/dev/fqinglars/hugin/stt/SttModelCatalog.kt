package dev.fqinglars.hugin.stt

import dev.fqinglars.hugin.models.ModelRemoteFile
import dev.fqinglars.hugin.models.ModelSizes
import dev.fqinglars.hugin.models.ModelSource
import dev.fqinglars.hugin.settings.SttEngineKind

sealed interface SttModelLayout {
    data object TOne : SttModelLayout

    data class NeMoCtc(
        val model: String,
        val tokens: String,
    ) : SttModelLayout

    data class Whisper(
        val encoder: String,
        val decoder: String,
        val tokens: String,
    ) : SttModelLayout
}

data class SttModelOption(
    val id: String,
    val engine: SttEngineKind,
    val label: String,
    val description: String,
    val sizeBytes: Long,
    val modelDir: String,
    val source: ModelSource,
    val layout: SttModelLayout,
) {
    val requiredFiles: List<String>
        get() = when (val value = layout) {
            SttModelLayout.TOne -> listOf(TONE_MODEL_FILE)
            is SttModelLayout.NeMoCtc -> listOf(value.model, value.tokens)
            is SttModelLayout.Whisper -> listOf(value.encoder, value.decoder, value.tokens)
        }

    companion object {
        const val TONE_MODEL_FILE = "tone_model.onnx"
    }
}

object SttModelCatalog {
    private const val HF_BASE = "https://huggingface.co/"
    private const val T_ONE_URL = "https://huggingface.co/t-tech/T-one/resolve/main/model.onnx"

    val models: List<SttModelOption> = listOf(
        SttModelOption(
            id = "t-one",
            engine = SttEngineKind.TONE,
            label = "T-One (русский, потоковый)",
            description = "Потоковое распознавание русского языка, частичные фразы во время речи",
            sizeBytes = 144_193_371L,
            modelDir = "t-one",
            source = ModelSource.RemoteFiles(
                files = listOf(
                    ModelRemoteFile(
                        relativePath = SttModelOption.TONE_MODEL_FILE,
                        url = T_ONE_URL,
                    ),
                ),
            ),
            layout = SttModelLayout.TOne,
        ),
        gigaAm(
            id = "gigaam-v3-ctc",
            label = "GigaAM v3 CTC",
            description = "Русский язык, без пунктуации",
            repo = "csukuangfj/sherpa-onnx-nemo-ctc-giga-am-v3-russian-2025-12-16",
            modelSize = 224_721_476L,
            tokensSize = 196L,
        ),
        gigaAm(
            id = "gigaam-v3-ctc-punct",
            label = "GigaAM v3 CTC + пунктуация",
            description = "Русский язык, с пунктуацией",
            repo = "csukuangfj/sherpa-onnx-nemo-ctc-punct-giga-am-v3-russian-2025-12-16",
            modelSize = 224_893_661L,
            tokensSize = 2_007L,
        ),
        whisper(
            id = "whisper-tiny",
            label = "Whisper Tiny (int8)",
            description = "Многоязычный, компактный (~99 МБ)",
            repo = "csukuangfj/sherpa-onnx-whisper-tiny",
            prefix = "tiny",
            encoderSize = 12_937_772L,
            decoderSize = 89_855_401L,
            tokensSize = 816_730L,
        ),
        whisper(
            id = "whisper-base",
            label = "Whisper Base (int8)",
            description = "Многоязычный, точнее (~153 МБ)",
            repo = "csukuangfj/sherpa-onnx-whisper-base",
            prefix = "base",
            encoderSize = 29_120_534L,
            decoderSize = 130_672_026L,
            tokensSize = 816_730L,
        ),
    )

    fun all(): List<SttModelOption> = models

    fun forEngine(engine: SttEngineKind): List<SttModelOption> =
        models.filter { it.engine == engine }

    fun byId(id: String?): SttModelOption? =
        id?.trim()?.takeIf { it.isNotEmpty() }?.let { wanted -> models.firstOrNull { it.id == wanted } }

    fun defaultFor(engine: SttEngineKind): SttModelOption? = forEngine(engine).firstOrNull()

    fun formatSize(bytes: Long): String = ModelSizes.formatSize(bytes)

    private fun gigaAm(
        id: String,
        label: String,
        description: String,
        repo: String,
        modelSize: Long,
        tokensSize: Long,
    ): SttModelOption {
        val base = HF_BASE + repo + "/resolve/main/"
        val modelFile = "model.int8.onnx"
        val tokensFile = "tokens.txt"
        return SttModelOption(
            id = id,
            engine = SttEngineKind.GIGAAM,
            label = label,
            description = description,
            sizeBytes = modelSize + tokensSize,
            modelDir = "stt/" + id,
            source = ModelSource.RemoteFiles(
                files = listOf(
                    ModelRemoteFile(relativePath = modelFile, url = base + modelFile),
                    ModelRemoteFile(relativePath = tokensFile, url = base + tokensFile),
                ),
            ),
            layout = SttModelLayout.NeMoCtc(model = modelFile, tokens = tokensFile),
        )
    }

    private fun whisper(
        id: String,
        label: String,
        description: String,
        repo: String,
        prefix: String,
        encoderSize: Long,
        decoderSize: Long,
        tokensSize: Long,
    ): SttModelOption {
        val base = HF_BASE + repo + "/resolve/main/"
        val encoder = prefix + "-encoder.int8.onnx"
        val decoder = prefix + "-decoder.int8.onnx"
        val tokens = prefix + "-tokens.txt"
        return SttModelOption(
            id = id,
            engine = SttEngineKind.WHISPER,
            label = label,
            description = description,
            sizeBytes = encoderSize + decoderSize + tokensSize,
            modelDir = "stt/" + id,
            source = ModelSource.RemoteFiles(
                files = listOf(
                    ModelRemoteFile(relativePath = encoder, url = base + encoder),
                    ModelRemoteFile(relativePath = decoder, url = base + decoder),
                    ModelRemoteFile(relativePath = tokens, url = base + tokens),
                ),
            ),
            layout = SttModelLayout.Whisper(encoder = encoder, decoder = decoder, tokens = tokens),
        )
    }
}

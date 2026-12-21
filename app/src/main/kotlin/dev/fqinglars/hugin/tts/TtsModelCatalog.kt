package dev.fqinglars.hugin.tts

import dev.fqinglars.hugin.models.ModelRemoteFile
import dev.fqinglars.hugin.models.ModelSizes
import dev.fqinglars.hugin.models.ModelSource
import dev.fqinglars.hugin.settings.TtsEngineKind
import java.io.File

data class TtsModelOption(
    val id: String,
    val engine: TtsEngineKind,
    val label: String,
    val description: String,
    val sizeBytes: Long,
    val source: ModelSource,
)

object TtsModelCatalog {
    private const val PIPER_RELEASE_BASE =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"
    private const val SUPERTONIC_BASE =
        "https://huggingface.co/Supertone/supertonic-3/resolve/main/"

    val piperModels: List<TtsModelOption> = listOf(
        piperVoice("ru_RU-irina-medium", "Ирина (женский)", 67_153_308L),
        piperVoice("ru_RU-dmitri-medium", "Дмитрий (мужской)", 67_188_551L),
        piperVoice("ru_RU-denis-medium", "Денис (мужской)", 67_190_991L),
        piperVoice("ru_RU-ruslan-medium", "Руслан (мужской)", 67_210_684L),
    )

    val supertonicModels: List<TtsModelOption> = listOf(
        TtsModelOption(
            id = "supertonic-3",
            engine = TtsEngineKind.SUPERTONIC,
            label = "Supertonic 3 (мультиязычный)",
            description = "Локальный многоязычный синтез речи, включая русский",
            sizeBytes = 398_652_950L,
            source = ModelSource.RemoteFiles(
                files = listOf(
                    remote("onnx/duration_predictor.onnx"),
                    remote("onnx/text_encoder.onnx"),
                    remote("onnx/tts.json"),
                    remote("onnx/unicode_indexer.json"),
                    remote("onnx/vector_estimator.onnx"),
                    remote("onnx/vocoder.onnx"),
                    remote("voice_styles/M1.json"),
                ),
            ),
        ),
    )

    val all: List<TtsModelOption> = piperModels + supertonicModels

    fun forEngine(engine: TtsEngineKind): List<TtsModelOption> = when (engine) {
        TtsEngineKind.PIPER -> piperModels
        TtsEngineKind.SUPERTONIC -> supertonicModels
        TtsEngineKind.NONE -> emptyList()
    }

    fun byId(id: String?): TtsModelOption? =
        id?.trim()?.takeIf { it.isNotEmpty() }?.let { wanted -> all.firstOrNull { it.id == wanted } }

    fun defaultFor(engine: TtsEngineKind): TtsModelOption? = forEngine(engine).firstOrNull()

    fun targetDirectory(option: TtsModelOption, modelsRoot: File): File = when (option.engine) {
        TtsEngineKind.PIPER -> File(File(modelsRoot, "piper"), option.id)
        TtsEngineKind.SUPERTONIC -> File(modelsRoot, "supertonic")
        TtsEngineKind.NONE -> throw IllegalArgumentException("Для TtsEngineKind.NONE модель не требуется")
    }

    fun formatSize(bytes: Long): String = ModelSizes.formatSize(bytes)

    private fun piperVoice(id: String, label: String, sizeBytes: Long): TtsModelOption =
        TtsModelOption(
            id = id,
            engine = TtsEngineKind.PIPER,
            label = label,
            description = "Русский голос Piper, модель " + id,
            sizeBytes = sizeBytes,
            source = ModelSource.Archive(
                url = PIPER_RELEASE_BASE + "vits-piper-" + id + ".tar.bz2",
                stripComponents = 1,
            ),
        )

    private fun remote(path: String): ModelRemoteFile =
        ModelRemoteFile(relativePath = path, url = SUPERTONIC_BASE + path)
}

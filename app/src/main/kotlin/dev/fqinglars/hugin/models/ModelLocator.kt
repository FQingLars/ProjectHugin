package dev.fqinglars.hugin.models

import android.content.Context
import java.io.File

data class PiperModelFiles(
    val voiceId: String,
    val model: File,
    val tokens: File,
    val dataDir: File,
) {
    val isAvailable: Boolean
        get() = model.isFile && tokens.isFile && File(dataDir, "phondata").isFile
}

object ModelLocator {
    const val DEFAULT_PIPER_VOICE = "ru_RU-irina-medium"
    const val SUPERTONIC_STYLE = "M1"

    val SUPERTONIC_REQUIRED_FILES = listOf(
        "tts.json",
        "unicode_indexer.json",
        "duration_predictor.onnx",
        "text_encoder.onnx",
        "vector_estimator.onnx",
        "vocoder.onnx",
    )

    fun modelsRoot(context: Context): File = File(context.filesDir, "models")

    fun piperAvailable(context: Context, voiceId: String = DEFAULT_PIPER_VOICE): Boolean =
        piperModel(context, voiceId).isAvailable

    fun supertonicAvailable(context: Context): Boolean {
        val dir = supertonicOnnxDir(context)
        if (SUPERTONIC_REQUIRED_FILES.any { !File(dir, it).isFile }) return false
        return supertonicVoiceStyle(context, SUPERTONIC_STYLE).isFile
    }

    fun piperModel(context: Context, voiceId: String = DEFAULT_PIPER_VOICE): PiperModelFiles {
        val roots = listOfNotNull(
            context.getExternalFilesDir(null)?.let { File(it, "models/piper") },
            File(context.filesDir, "models/piper"),
        )
        val candidates = roots.map { root ->
            val dir = File(root, voiceId)
            PiperModelFiles(
                voiceId = voiceId,
                model = File(dir, voiceId + ".onnx"),
                tokens = File(dir, "tokens.txt"),
                dataDir = File(dir, "espeak-ng-data"),
            )
        }
        return candidates.firstOrNull { it.isAvailable } ?: candidates.last()
    }

    fun tOneModel(context: Context): File {
        val candidates = listOf(
            context.getExternalFilesDir(null)?.let { File(it, "models/t-one/tone_model.onnx") },
            File(context.filesDir, "models/t-one/tone_model.onnx"),
        ).filterNotNull()
        return candidates.firstOrNull { it.isFile } ?: candidates.last()
    }

    fun supertonicOnnxDir(context: Context): File {
        val candidates = listOf(
            context.getExternalFilesDir(null)?.let { File(it, "models/supertonic/onnx") },
            File(context.filesDir, "models/supertonic/onnx"),
        ).filterNotNull()
        val dir = candidates.firstOrNull { File(it, "tts.json").isFile } ?: candidates.last()
        if (!File(dir, "tts.json").isFile) {
            val parentCandidates = listOf(
                context.getExternalFilesDir(null)?.let { File(it, "models/supertonic") },
                File(context.filesDir, "models/supertonic"),
            ).filterNotNull()
            val repoLike = parentCandidates.firstOrNull { File(it, "tts.json").isFile }
            if (repoLike != null) return repoLike
        }
        return dir
    }

    fun supertonicVoiceStyle(context: Context, name: String): File {
        val onnxDir = supertonicOnnxDir(context)
        val candidates = listOf(
            File(onnxDir.parentFile, "voice_styles/" + name + ".json"),
            File(onnxDir, "voice_styles/" + name + ".json"),
            onnxDir.parentFile?.let { File(it, "assets/voice_styles/" + name + ".json") },
        ).filterNotNull()
        return candidates.firstOrNull { it.isFile } ?: candidates.first()
    }
}

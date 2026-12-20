package dev.fqinglars.hugin.models

import android.content.Context
import java.io.File

object ModelLocator {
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

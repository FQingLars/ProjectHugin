package dev.fqinglars.hugin.stt

import android.content.Context
import dev.fqinglars.hugin.models.ModelLocator
import java.io.File

object SttModelLocator {
    fun directory(context: Context, option: SttModelOption): File {
        if (option.modelDir == "t-one") {
            val external = context.getExternalFilesDir(null)?.let { File(it, "models/t-one") }
            if (external != null && option.requiredFiles.all { File(external, it).isFile }) return external
        }
        return File(ModelLocator.modelsRoot(context), option.modelDir)
    }

    fun isInstalled(context: Context, option: SttModelOption): Boolean {
        val dir = directory(context, option)
        return option.requiredFiles.all { File(dir, it).isFile }
    }

    fun file(context: Context, option: SttModelOption, name: String): File =
        File(directory(context, option), name)

    fun downloadDirectory(context: Context, option: SttModelOption): File =
        File(ModelLocator.modelsRoot(context), option.modelDir)
}

package dev.fqinglars.hugin.stt

import android.content.Context
import dev.fqinglars.hugin.agent.SttEngine
import java.io.File

object SttEngineFactory {
    fun create(context: Context, option: SttModelOption): SttEngine {
        val dir = SttModelLocator.directory(context, option)
        if (!option.requiredFiles.all { File(dir, it).isFile }) {
            throw IllegalStateException(
                "Модель STT не найдена: " + option.label + ". Скачайте её в настройках → «Распознавание речи».",
            )
        }
        return create(option, dir)
    }

    fun create(option: SttModelOption, directory: File): SttEngine = when (val layout = option.layout) {
        SttModelLayout.TOne ->
            TOneSttEngine(File(directory, SttModelOption.TONE_MODEL_FILE))
        is SttModelLayout.NeMoCtc ->
            SherpaOfflineSttEngine.nemoCtc(
                model = File(directory, layout.model),
                tokens = File(directory, layout.tokens),
            )
        is SttModelLayout.Whisper ->
            SherpaOfflineSttEngine.whisper(
                encoder = File(directory, layout.encoder),
                decoder = File(directory, layout.decoder),
                tokens = File(directory, layout.tokens),
                language = "",
            )
    }
}

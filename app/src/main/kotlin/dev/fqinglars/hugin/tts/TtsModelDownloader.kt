package dev.fqinglars.hugin.tts

import dev.fqinglars.hugin.settings.TtsEngineKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class TtsModelDownloadException(message: String, cause: Throwable? = null) : Exception(message, cause)

class TtsModelDownloader(
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    suspend fun download(
        option: TtsModelOption,
        modelsRoot: File,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val target = targetDirectory(option, modelsRoot)
        val parent = target.parentFile ?: throw TtsModelDownloadException("Не удалось определить каталог модели")
        if (!parent.exists() && !parent.mkdirs()) {
            throw TtsModelDownloadException("Не удалось создать каталог " + parent.absolutePath)
        }
        val staging = File(parent, "." + target.name + ".staging-" + System.nanoTime())
        var archiveTemp: File? = null
        try {
            if (staging.exists()) staging.deleteRecursively()
            if (!staging.mkdirs()) {
                throw TtsModelDownloadException("Не удалось создать каталог " + staging.absolutePath)
            }
            when (val source = option.source) {
                is TtsModelSource.Archive -> {
                    archiveTemp = File(parent, "." + target.name + ".archive-" + System.nanoTime() + ".tmp")
                    val expectedTotal = option.sizeBytes.takeIf { it > 0 } ?: -1L
                    streamToFile(source.url, archiveTemp, expectedTotal, onProgress)
                    extractTarBz2(archiveTemp, staging, source.stripComponents)
                }
                is TtsModelSource.RemoteFiles -> {
                    downloadFiles(source, staging, option.sizeBytes, onProgress)
                }
            }
            replaceDirectory(staging, target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TtsModelDownloadException) {
            throw e
        } catch (e: Exception) {
            throw TtsModelDownloadException(
                "Не удалось скачать модель " + option.label + ": " + (e.message ?: e::class.simpleName),
                e,
            )
        } finally {
            archiveTemp?.let { runCatching { it.delete() } }
            if (staging.exists()) runCatching { staging.deleteRecursively() }
        }
    }

    private suspend fun downloadFiles(
        source: TtsModelSource.RemoteFiles,
        staging: File,
        declaredTotalBytes: Long,
        onProgress: suspend (Long, Long) -> Unit,
    ) {
        if (source.files.isEmpty()) throw TtsModelDownloadException("В каталоге модели нет файлов для загрузки")
        val stagingCanonical = staging.canonicalFile
        val total = declaredTotalBytes.takeIf { it > 0 } ?: -1L
        var base = 0L
        for (file in source.files) {
            val outFile = resolveInside(stagingCanonical, file.relativePath)
            outFile.parentFile?.mkdirs()
            val callback: suspend (Long, Long) -> Unit = { fileDownloaded, _ ->
                onProgress(base + fileDownloaded, total)
            }
            val downloaded = streamToFile(file.url, outFile, -1L, callback)
            base += downloaded
        }
        onProgress(base, if (total > 0) total else base)
    }

    private suspend fun streamToFile(
        url: String,
        destination: File,
        fallbackTotal: Long,
        onProgress: suspend (Long, Long) -> Unit,
    ): Long {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        val response = try {
            httpClient.newCall(request).execute()
        } catch (e: IOException) {
            throw TtsModelDownloadException("Нет соединения для загрузки " + url + ": " + (e.message ?: "сеть недоступна"), e)
        }
        response.use { result ->
            if (!result.isSuccessful) {
                throw TtsModelDownloadException("Сервер вернул HTTP " + result.code + " для " + url)
            }
            val body = result.body ?: throw TtsModelDownloadException("Пустой ответ сервера для " + url)
            val contentLength = body.contentLength()
            val total = when {
                contentLength > 0 -> contentLength
                fallbackTotal > 0 -> fallbackTotal
                else -> -1L
            }
            var downloaded = 0L
            var lastReported = 0L
            body.byteStream().use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReported >= PROGRESS_STEP || downloaded == total) {
                            onProgress(downloaded, total)
                            lastReported = downloaded
                        }
                    }
                }
            }
            onProgress(downloaded, if (total > 0) total else downloaded)
            return downloaded
        }
    }

    private fun extractTarBz2(archive: File, destination: File, stripComponents: Int) {
        val destinationCanonical = destination.canonicalFile
        val strip = stripComponents.coerceAtLeast(0)
        BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive))).use { bzip ->
            TarArchiveInputStream(bzip).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val parts = entry.name.replace('\\', '/')
                        .split('/')
                        .filter { it.isNotEmpty() && it != "." }
                    if (parts.size <= strip) continue
                    val relativePath = parts.drop(strip).joinToString("/")
                    if (relativePath.contains("..")) {
                        throw TtsModelDownloadException("Некорректный путь в архиве: " + entry.name)
                    }
                    val outFile = resolveInside(destinationCanonical, relativePath)
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = tar.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
        }
    }

    private fun resolveInside(root: File, relativePath: String): File {
        val rootPath = root.canonicalFile
        val candidate = File(rootPath, relativePath).canonicalFile
        if (candidate != rootPath && !candidate.path.startsWith(rootPath.path + File.separator)) {
            throw TtsModelDownloadException("Некорректный путь в модели: " + relativePath)
        }
        return candidate
    }

    private fun replaceDirectory(staging: File, target: File) {
        val parent = target.parentFile ?: throw TtsModelDownloadException("Не удалось определить каталог модели")
        val backup = File(parent, "." + target.name + ".old-" + System.nanoTime())
        var movedOld = false
        try {
            if (target.exists()) {
                if (target.renameTo(backup)) {
                    movedOld = true
                } else {
                    target.deleteRecursively()
                }
            }
            if (!staging.renameTo(target)) {
                if (movedOld && backup.exists()) backup.renameTo(target)
                throw TtsModelDownloadException("Не удалось установить модель в " + target.absolutePath)
            }
            if (movedOld) backup.deleteRecursively()
        } catch (e: Exception) {
            if (movedOld && backup.exists() && !target.exists()) {
                runCatching { backup.renameTo(target) }
            }
            throw e
        }
    }

    companion object {
        private const val USER_AGENT = "Hugin/0.1.0"
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_STEP = 256 * 1024L

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

        fun targetDirectory(option: TtsModelOption, modelsRoot: File): File = when (option.engine) {
            TtsEngineKind.PIPER -> File(File(modelsRoot, "piper"), option.id)
            TtsEngineKind.SUPERTONIC -> File(modelsRoot, "supertonic")
            TtsEngineKind.NONE -> throw IllegalArgumentException("Для TtsEngineKind.NONE модель не требуется")
        }
    }
}

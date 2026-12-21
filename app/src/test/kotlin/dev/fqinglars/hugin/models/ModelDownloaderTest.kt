package dev.fqinglars.hugin.models

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File
import java.io.ByteArrayOutputStream
import java.nio.file.Files

class ModelDownloaderTest {
    private lateinit var server: MockWebServer

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `downloads archive strips root directory and reports progress`() = runBlocking {
        val work = Files.createTempDirectory("hugin-model-download").toFile()
        val archiveBytes = buildArchive(
            mapOf(
                "vits-piper-test-voice/test-voice.onnx" to ByteArray(1200) { it.toByte() },
                "vits-piper-test-voice/tokens.txt" to "tokens".toByteArray(),
                "vits-piper-test-voice/espeak-ng-data/phondata" to "phondata".toByteArray(),
            ),
        )
        server.enqueue(MockResponse().setBody(Buffer().write(archiveBytes)))

        val target = File(work, "models/piper/test-voice")
        val progress = mutableListOf<Pair<Long, Long>>()
        ModelDownloader().download(
            source = ModelSource.Archive(server.url("/voice.tar.bz2").toString(), stripComponents = 1),
            targetDirectory = target,
            expectedSizeBytes = archiveBytes.size.toLong(),
        ) { downloaded, total ->
            progress += downloaded to total
        }

        assertTrue(File(target, "test-voice.onnx").isFile)
        assertEquals("tokens", File(target, "tokens.txt").readText())
        assertTrue(File(target, "espeak-ng-data/phondata").isFile)
        assertFalse(File(target, "vits-piper-test-voice").exists())
        assertTrue(progress.isNotEmpty())
        assertEquals(archiveBytes.size.toLong(), progress.last().first)
        assertEquals(archiveBytes.size.toLong(), progress.last().second)
        assertEquals(listOf("test-voice"), File(work, "models/piper").list()?.toList())
    }

    @Test
    fun `downloads remote files into target directory`() = runBlocking {
        val work = Files.createTempDirectory("hugin-model-files").toFile()
        val a = "{\"tts\":true}".toByteArray()
        val b = "{\"style\":1}".toByteArray()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.path) {
                    "/onnx/tts.json" -> MockResponse().setBody(Buffer().write(a))
                    "/voice_styles/M1.json" -> MockResponse().setBody(Buffer().write(b))
                    else -> MockResponse().setResponseCode(404)
                }
        }
        val target = File(work, "models/supertonic")
        val progress = mutableListOf<Pair<Long, Long>>()
        ModelDownloader().download(
            source = ModelSource.RemoteFiles(
                listOf(
                    ModelRemoteFile("onnx/tts.json", server.url("/onnx/tts.json").toString()),
                    ModelRemoteFile("voice_styles/M1.json", server.url("/voice_styles/M1.json").toString()),
                ),
            ),
            targetDirectory = target,
            expectedSizeBytes = (a.size + b.size).toLong(),
        ) { downloaded, total ->
            progress += downloaded to total
        }

        assertEquals(String(a), File(target, "onnx/tts.json").readText())
        assertEquals(String(b), File(target, "voice_styles/M1.json").readText())
        assertEquals((a.size + b.size).toLong(), progress.last().first)
        assertEquals((a.size + b.size).toLong(), progress.last().second)
        assertTrue(File(work, "models").list()?.none { it.startsWith(".") } == true)
    }

    @Test
    fun `failed download keeps previous model and cleans staging`() = runBlocking {
        val work = Files.createTempDirectory("hugin-model-failed").toFile()
        val target = File(work, "models/supertonic")
        val existing = File(target, "onnx/existing.bin")
        existing.parentFile?.mkdirs()
        existing.writeText("keep")
        server.enqueue(MockResponse().setResponseCode(500))

        assertThrows(ModelDownloadException::class.java) {
            runBlocking {
                ModelDownloader().download(
                    source = ModelSource.RemoteFiles(
                        listOf(ModelRemoteFile("onnx/tts.json", server.url("/onnx/tts.json").toString())),
                    ),
                    targetDirectory = target,
                    expectedSizeBytes = 10,
                )
            }
        }

        assertEquals("keep", existing.readText())
        assertTrue(File(work, "models").list()?.none { it.startsWith(".") } == true)
    }

    private fun buildArchive(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        BZip2CompressorOutputStream(out).use { bzip ->
            TarArchiveOutputStream(bzip).use { tar ->
                entries.forEach { (name, bytes) ->
                    val entry = TarArchiveEntry(name)
                    entry.size = bytes.size.toLong()
                    tar.putArchiveEntry(entry)
                    tar.write(bytes)
                    tar.closeArchiveEntry()
                }
            }
        }
        return out.toByteArray()
    }
}

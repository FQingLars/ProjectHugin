package dev.fqinglars.hugin.tts

import dev.fqinglars.hugin.settings.TtsEngineKind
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
import java.io.FileOutputStream
import java.nio.file.Files

class TtsModelDownloaderTest {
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
    fun `downloads piper archive strips root directory and reports progress`() = runBlocking {
        val work = Files.createTempDirectory("hugin-tts-download").toFile()
        val archive = File(work, "voice.tar.bz2")
        val archiveBytes = buildArchive(
            mapOf(
                "vits-piper-test-voice/test-voice.onnx" to ByteArray(1200) { it.toByte() },
                "vits-piper-test-voice/tokens.txt" to "tokens".toByteArray(),
                "vits-piper-test-voice/espeak-ng-data/phondata" to "phondata".toByteArray(),
            ),
        )
        archive.writeBytes(archiveBytes)
        server.enqueue(MockResponse().setBody(Buffer().write(archiveBytes)))

        val option = TtsModelOption(
            id = "test-voice",
            engine = TtsEngineKind.PIPER,
            label = "Test",
            description = "Test voice",
            sizeBytes = archiveBytes.size.toLong(),
            source = TtsModelSource.Archive(server.url("/voice.tar.bz2").toString(), stripComponents = 1),
        )
        val progress = mutableListOf<Pair<Long, Long>>()
        val modelsRoot = File(work, "models")

        TtsModelDownloader().download(option, modelsRoot) { downloaded, total ->
            progress += downloaded to total
        }

        val target = File(modelsRoot, "piper/test-voice")
        assertTrue(File(target, "test-voice.onnx").isFile)
        assertEquals("tokens", File(target, "tokens.txt").readText())
        assertTrue(File(target, "espeak-ng-data/phondata").isFile)
        assertFalse(File(target, "vits-piper-test-voice").exists())
        assertTrue(progress.isNotEmpty())
        assertEquals(archiveBytes.size.toLong(), progress.last().first)
        assertEquals(archiveBytes.size.toLong(), progress.last().second)
        assertEquals(listOf("piper"), modelsRoot.list()?.toList())
        assertEquals(listOf("test-voice"), File(modelsRoot, "piper").list()?.toList())
    }

    @Test
    fun `downloads supertonic remote files into target directory`() = runBlocking {
        val work = Files.createTempDirectory("hugin-tts-files").toFile()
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
        val option = TtsModelOption(
            id = "supertonic-3",
            engine = TtsEngineKind.SUPERTONIC,
            label = "Supertonic",
            description = "Test",
            sizeBytes = (a.size + b.size).toLong(),
            source = TtsModelSource.RemoteFiles(
                listOf(
                    TtsRemoteFile("onnx/tts.json", server.url("/onnx/tts.json").toString()),
                    TtsRemoteFile("voice_styles/M1.json", server.url("/voice_styles/M1.json").toString()),
                ),
            ),
        )
        val progress = mutableListOf<Pair<Long, Long>>()
        val modelsRoot = File(work, "models")

        TtsModelDownloader().download(option, modelsRoot) { downloaded, total ->
            progress += downloaded to total
        }

        val target = File(modelsRoot, "supertonic")
        assertEquals(String(a), File(target, "onnx/tts.json").readText())
        assertEquals(String(b), File(target, "voice_styles/M1.json").readText())
        assertEquals((a.size + b.size).toLong(), progress.last().first)
        assertEquals((a.size + b.size).toLong(), progress.last().second)
        assertTrue(modelsRoot.list()?.none { it.startsWith(".") } == true)
    }

    @Test
    fun `failed download keeps previous model and cleans staging`() = runBlocking {
        val work = Files.createTempDirectory("hugin-tts-failed").toFile()
        val modelsRoot = File(work, "models")
        val existing = File(modelsRoot, "supertonic/onnx/existing.bin")
        existing.parentFile?.mkdirs()
        existing.writeText("keep")
        server.enqueue(MockResponse().setResponseCode(500))

        val option = TtsModelOption(
            id = "supertonic-3",
            engine = TtsEngineKind.SUPERTONIC,
            label = "Supertonic",
            description = "Test",
            sizeBytes = 10,
            source = TtsModelSource.RemoteFiles(
                listOf(TtsRemoteFile("onnx/tts.json", server.url("/onnx/tts.json").toString())),
            ),
        )

        assertThrows(TtsModelDownloadException::class.java) {
            runBlocking { TtsModelDownloader().download(option, modelsRoot) }
        }

        assertEquals("keep", existing.readText())
        assertTrue(modelsRoot.list()?.none { it.startsWith(".supertonic") } == true)
    }

    private fun buildArchive(entries: Map<String, ByteArray>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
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

package dev.fqinglars.hugin.audio

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class WavFileWriter(
    private val file: File,
    private val sampleRate: Int = 16_000,
    private val channels: Int = 1,
    private val bitsPerSample: Int = 16,
) : Closeable {
    private val randomAccess = RandomAccessFile(file, "rw")
    private var closed = false

    var dataBytes: Long = 0L
        private set

    init {
        require(sampleRate > 0) { "sampleRate must be positive" }
        require(channels > 0) { "channels must be positive" }
        require(bitsPerSample > 0 && bitsPerSample % 8 == 0) { "bitsPerSample must be a positive multiple of 8" }
        randomAccess.setLength(0)
        writeHeader(0)
    }

    val durationMs: Long
        get() {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            return if (byteRate == 0) 0 else dataBytes * 1000 / byteRate
        }

    @Synchronized
    fun write(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset) {
        check(!closed) { "Writer is closed" }
        require(offset >= 0 && length >= 0 && offset + length <= pcm.size) { "Invalid PCM range" }
        randomAccess.seek(HEADER_SIZE + dataBytes)
        randomAccess.write(pcm, offset, length)
        dataBytes += length
    }

    @Synchronized
    override fun close() {
        if (closed) return
        try {
            writeHeader(dataBytes)
        } finally {
            closed = true
            randomAccess.close()
        }
    }

    private fun writeHeader(dataSize: Long) {
        val capped = minOf(dataSize, 0xFFFFFFFFL)
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        randomAccess.seek(0)
        randomAccess.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLe(36 + capped)
        randomAccess.write("WAVE".toByteArray(Charsets.US_ASCII))
        randomAccess.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLe(16)
        writeShortLe(1)
        writeShortLe(channels)
        writeIntLe(sampleRate.toLong())
        writeIntLe(byteRate.toLong())
        writeShortLe(blockAlign)
        writeShortLe(bitsPerSample)
        randomAccess.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLe(capped)
    }

    private fun writeIntLe(value: Long) {
        randomAccess.write((value and 0xFF).toInt())
        randomAccess.write(((value shr 8) and 0xFF).toInt())
        randomAccess.write(((value shr 16) and 0xFF).toInt())
        randomAccess.write(((value shr 24) and 0xFF).toInt())
    }

    private fun writeShortLe(value: Int) {
        randomAccess.write(value and 0xFF)
        randomAccess.write((value shr 8) and 0xFF)
    }

    companion object {
        const val HEADER_SIZE = 44
    }
}

data class RecordingHandle(
    val file: File,
    val writer: WavFileWriter,
) : Closeable {
    override fun close() = writer.close()
}

class RecordingStore(private val directory: File) {
    fun startRecording(
        createdAt: Instant = Instant.now(),
        prefix: String = "hugin",
    ): RecordingHandle {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Не удалось создать каталог записей: " + directory.absolutePath)
        }
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
            .withZone(ZoneId.systemDefault())
            .format(createdAt)
        var candidate = File(directory, prefix + "-" + stamp + ".wav")
        var counter = 1
        while (candidate.exists()) {
            candidate = File(directory, prefix + "-" + stamp + "-" + counter + ".wav")
            counter++
        }
        val writer = WavFileWriter(candidate)
        return RecordingHandle(candidate, writer)
    }
}

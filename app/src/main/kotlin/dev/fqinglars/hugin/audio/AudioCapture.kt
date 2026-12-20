package dev.fqinglars.hugin.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean

interface AudioCapture {
    interface Listener {
        fun onChunk(chunk: ByteArray)
        fun onError(message: String)
    }

    /** Returns null on success or a human-readable error message. */
    fun start(listener: Listener): String?

    fun stop()
}

class AndroidAudioCapture(
    context: Context,
    private val preferredDeviceId: Int?,
) : AudioCapture {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val running = AtomicBoolean(false)
    @Volatile
    private var record: AudioRecord? = null
    @Volatile
    private var worker: Thread? = null
    @Volatile
    private var scoRoutingActive = false
    @Volatile
    private var previousMode = AudioManager.MODE_NORMAL

    override fun start(listener: AudioCapture.Listener): String? {
        if (!running.compareAndSet(false, true)) return "Захват звука уже запущен"

        val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val selected = preferredDeviceId?.let { id -> inputs.firstOrNull { it.id == id } }
        val isSco = selected?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        val source = if (isSco) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION

        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) {
            running.set(false)
            return "AudioRecord не поддерживает 16 кГц моно PCM"
        }
        val chunkBytes = SAMPLE_RATE * BYTES_PER_SAMPLE * CHUNK_MS / 1000
        val recordBufferBytes = maxOf(minBuffer * 2, chunkBytes * 2)

        val audioRecord = try {
            AudioRecord(
                source,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                recordBufferBytes,
            )
        } catch (e: SecurityException) {
            running.set(false)
            return "Нет разрешения на запись звука"
        } catch (e: IllegalArgumentException) {
            running.set(false)
            return "Не удалось создать AudioRecord: " + e.message
        }

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            running.set(false)
            return "AudioRecord не инициализирован"
        }

        if (isSco && selected != null) {
            previousMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            scoRoutingActive = audioManager.setCommunicationDevice(selected)
        }
        if (selected != null) audioRecord.setPreferredDevice(selected)

        try {
            audioRecord.startRecording()
        } catch (e: IllegalStateException) {
            releaseResources(audioRecord)
            return "Не удалось начать запись: " + e.message
        }
        if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            releaseResources(audioRecord)
            return "Запись не запустилась"
        }

        record = audioRecord
        val accumulator = AudioChunkAccumulator(chunkBytes)
        val thread = Thread({
            val readBuffer = ByteArray(chunkBytes)
            try {
                while (running.get()) {
                    val read = audioRecord.read(readBuffer, 0, readBuffer.size)
                    if (read > 0) {
                        for (chunk in accumulator.append(readBuffer, 0, read)) listener.onChunk(chunk)
                    } else if (read < 0) {
                        if (running.compareAndSet(true, false)) listener.onError("Ошибка чтения AudioRecord: " + read)
                        break
                    }
                }
            } catch (e: IllegalStateException) {
                if (running.compareAndSet(true, false)) listener.onError("Захват звука прервался: " + e.message)
            }
        }, "hugin-audio-capture")
        thread.isDaemon = true
        worker = thread
        thread.start()
        return null
    }

    override fun stop() {
        val wasRunning = running.getAndSet(false)
        val current = record
        record = null
        if (current != null) {
            try {
                current.stop()
            } catch (_: IllegalStateException) {
            }
            try {
                current.release()
            } catch (_: Exception) {
            }
        }
        restoreAudioRouting()
        val thread = worker
        worker = null
        if (wasRunning && thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(500)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun releaseResources(audioRecord: AudioRecord) {
        running.set(false)
        try {
            audioRecord.release()
        } catch (_: Exception) {
        }
        restoreAudioRouting()
    }

    private fun restoreAudioRouting() {
        if (scoRoutingActive) {
            scoRoutingActive = false
            audioManager.clearCommunicationDevice()
            audioManager.mode = previousMode
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val BYTES_PER_SAMPLE = 2
        const val CHUNK_MS = 300
    }
}

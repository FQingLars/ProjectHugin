package dev.fqinglars.hugin.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

interface AudioOutput {
    interface Listener {
        fun onComplete()
        fun onError(message: String)
    }

    /** Starts asynchronous playback. Returns null on success or a human-readable error. */
    fun play(pcm: ByteArray, sampleRate: Int, listener: Listener): String?

    fun stop()
}

class AndroidAudioOutput(
    context: Context,
    private val preferredOutputDeviceId: Int?,
) : AudioOutput {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    @Volatile
    private var activeTrack: AudioTrack? = null
    @Volatile
    private var worker: Thread? = null

    override fun play(pcm: ByteArray, sampleRate: Int, listener: AudioOutput.Listener): String? {
        require(pcm.isNotEmpty()) { "PCM must not be empty" }
        require(sampleRate > 0) { "sampleRate must be positive" }
        stop()

        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return "AudioTrack не поддерживает формат " + sampleRate + " Гц моно PCM16"

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val bufferSize = maxOf(minBuffer, 4096)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            return "Не удалось создать AudioTrack: " + e.message
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return "AudioTrack не инициализирован"
        }
        val selected = preferredOutputDeviceId?.let { id ->
            audioManager.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == id }
        }
        if (selected != null) track.setPreferredDevice(selected)
        try {
            track.play()
        } catch (e: IllegalStateException) {
            track.release()
            return "Не удалось начать воспроизведение: " + e.message
        }
        activeTrack = track

        val thread = Thread({
            var offset = 0
            try {
                while (offset < pcm.size) {
                    val written = track.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) {
                        activeTrack = null
                        listener.onError("Ошибка записи AudioTrack: " + written)
                        return@Thread
                    }
                    offset += written
                }
                val totalFrames = pcm.size / 2
                val deadline = System.currentTimeMillis() + totalFrames * 1000L / sampleRate + 2000L
                while (track.playbackHeadPosition < totalFrames && System.currentTimeMillis() < deadline) {
                    if (Thread.currentThread().isInterrupted) return@Thread
                    Thread.sleep(10)
                }
                activeTrack = null
                listener.onComplete()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: IllegalStateException) {
                if (activeTrack === track) {
                    activeTrack = null
                    listener.onError("Ошибка воспроизведения: " + e.message)
                }
            } finally {
                try {
                    track.stop()
                } catch (_: IllegalStateException) {
                }
                try {
                    track.release()
                } catch (_: Exception) {
                }
            }
        }, "hugin-audio-output")
        thread.isDaemon = true
        worker = thread
        thread.start()
        return null
    }

    override fun stop() {
        val thread = worker
        worker = null
        thread?.interrupt()
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            try {
                track.pause()
                track.flush()
            } catch (_: IllegalStateException) {
            }
            try {
                track.stop()
            } catch (_: IllegalStateException) {
            }
            try {
                track.release()
            } catch (_: Exception) {
            }
        }
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(300)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }
}

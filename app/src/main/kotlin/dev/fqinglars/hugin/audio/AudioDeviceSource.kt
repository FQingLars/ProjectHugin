package dev.fqinglars.hugin.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

interface AudioDeviceSource {
    fun inputDevices(): List<AudioDeviceOption>
    fun outputDevices(): List<AudioDeviceOption>
    fun registerListener(listener: () -> Unit): AutoCloseable
}

class AndroidAudioDeviceSource(context: Context) : AudioDeviceSource {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun inputDevices(): List<AudioDeviceOption> = devices(AudioManager.GET_DEVICES_INPUTS)

    override fun outputDevices(): List<AudioDeviceOption> = devices(AudioManager.GET_DEVICES_OUTPUTS)

    private fun devices(flag: Int): List<AudioDeviceOption> =
        audioManager.getDevices(flag)
            .map(AudioDeviceMapper::fromInfo)
            .distinctBy { it.id }
            .sortedWith(compareBy<AudioDeviceOption> { displayRank(it) }.thenBy { it.name })

    private fun displayRank(option: AudioDeviceOption): Int = when {
        option.isBluetooth -> 0
        option.isBuiltIn -> 2
        else -> 1
    }

    override fun registerListener(listener: () -> Unit): AutoCloseable {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                listener()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                listener()
            }
        }
        audioManager.registerAudioDeviceCallback(callback, mainHandler)
        return object : AutoCloseable {
            override fun close() {
                audioManager.unregisterAudioDeviceCallback(callback)
            }
        }
    }
}

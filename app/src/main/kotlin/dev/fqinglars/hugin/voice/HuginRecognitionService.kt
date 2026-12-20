package dev.fqinglars.hugin.voice

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Placeholder recognition service required by the voice-interaction-service
 * metadata. Local speech recognition (T-One) will be wired here in Phase 6.
 */
class HuginRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent, callback: Callback) {
        callback.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onStopListening(callback: Callback) {
        callback.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(callback: Callback) {
        callback.error(SpeechRecognizer.ERROR_CLIENT)
    }
}

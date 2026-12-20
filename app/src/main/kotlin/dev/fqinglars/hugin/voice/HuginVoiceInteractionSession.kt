package dev.fqinglars.hugin.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import dev.fqinglars.hugin.MainActivity
import dev.fqinglars.hugin.session.TriggerGate
import dev.fqinglars.hugin.session.VoiceSessionService
import dev.fqinglars.hugin.session.VoiceTrigger
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SharedPreferencesSettingsStorage

class HuginVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        handleHeadsetTrigger(context)
        hide()
    }

    private fun handleHeadsetTrigger(context: Context) {
        val prefs = context.getSharedPreferences(HuginSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        val settings = HuginSettingsStore(SharedPreferencesSettingsStorage(prefs))
        val trigger = VoiceTrigger.HEADSET_BUTTON
        if (!TriggerGate.allows(trigger, settings.triggerSettings())) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            launchMainActivity(context)
            return
        }
        try {
            context.startForegroundService(VoiceSessionService.startIntent(context, trigger))
        } catch (_: Exception) {
            launchMainActivity(context)
        }
    }

    private fun launchMainActivity(context: Context) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(VoiceSessionService.EXTRA_LAUNCH_TRIGGER, VoiceTrigger.HEADSET_BUTTON.name)
        }
        runCatching { context.startActivity(intent) }
    }
}

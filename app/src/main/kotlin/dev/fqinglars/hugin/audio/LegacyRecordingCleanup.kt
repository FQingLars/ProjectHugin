package dev.fqinglars.hugin.audio

import android.content.Context
import java.io.File

object LegacyRecordingCleanup {
    fun cleanup(context: Context) {
        val app = context.applicationContext
        deleteRecordingsDirectory(File(app.filesDir, "recordings"))
        app.getExternalFilesDir(null)?.let { dir ->
            deleteRecordingsDirectory(File(dir, "recordings"))
        }
    }

    fun deleteRecordingsDirectory(directory: File): Boolean {
        if (!directory.exists()) return false
        return directory.deleteRecursively()
    }
}

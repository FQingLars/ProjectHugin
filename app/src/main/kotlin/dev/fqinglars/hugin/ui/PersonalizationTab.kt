package dev.fqinglars.hugin.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.fqinglars.hugin.runtime.HuginRuntime
import dev.fqinglars.hugin.settings.Personalization
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PersonalizationTab() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var original by remember { mutableStateOf<Personalization?>(null) }
    var draft by remember { mutableStateOf(Personalization()) }
    var loadAttempt by remember { mutableStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(loadAttempt) {
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                HuginRuntime(context).use { Personalization.from(it.personaStore.get()) }
            }
            original = loaded
            draft = loaded
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "Не удалось открыть профиль"
        }
    }

    SectionTitle("ПРОФИЛЬ")
    val baseline = original
    if (baseline == null) {
        DeviceHint(error ?: "Загрузка профиля…")
        if (error != null) {
            Button(onClick = { loadAttempt++ }) { Text("Повторить") }
        }
        return
    }

    DeviceHint("Профиль хранится на устройстве. Hugin передаёт эти настройки выбранной модели как контекст ответа.")
    OutlinedTextField(
        value = draft.name,
        onValueChange = {
            draft = draft.copy(name = it)
            saved = false
        },
        label = { Text("Как к вам обращаться") },
        singleLine = true,
        enabled = !saving,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = draft.language,
        onValueChange = {
            draft = draft.copy(language = it)
            saved = false
        },
        label = { Text("Язык ответов") },
        placeholder = { Text("По языку запроса") },
        singleLine = true,
        enabled = !saving,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = draft.responseStyle,
        onValueChange = {
            draft = draft.copy(responseStyle = it)
            saved = false
        },
        label = { Text("Пожелания к ответам") },
        placeholder = { Text("Например, обращайся на ты и давай короткие примеры") },
        minLines = 2,
        maxLines = 5,
        enabled = !saving,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        enabled = draft != baseline && !saving,
        onClick = {
            val changes = draft
            saving = true
            error = null
            scope.launch {
                try {
                    val updated = withContext(Dispatchers.IO) {
                        HuginRuntime(context).use { runtime ->
                            Personalization.from(runtime.personaStore.update { changes.applyChanges(baseline, it) })
                        }
                    }
                    original = updated
                    draft = updated
                    saved = true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = "Не удалось сохранить профиль"
                } finally {
                    saving = false
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (saving) "Сохранение…" else "Сохранить профиль")
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (saved) DeviceHint("Профиль сохранён")
}

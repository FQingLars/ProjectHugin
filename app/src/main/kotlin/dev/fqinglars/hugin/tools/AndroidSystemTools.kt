package dev.fqinglars.hugin.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import dev.fqinglars.hugin.agent.ToolCallResult
import dev.fqinglars.hugin.agent.ToolHandler
import dev.fqinglars.hugin.agent.ToolRegistry
import dev.fqinglars.hugin.agent.ToolSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class AndroidSystemTools(context: Context) {
    private val appContext = context.applicationContext

    fun registerIn(registry: ToolRegistry) {
        registry.register(
            ToolSpec(
                name = "system.shell",
                description = "Выполнить shell-команду Android (/system/bin/sh, mksh) от имени приложения без root. " +
                    "Возвращает код выхода и вывод stdout/stderr. Подходит для getprop, service list, dumpsys (частично), " +
                    "ls, cat и других команд, доступных UID приложения; команды вроде input/am могут требовать прав shell.",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("command") {
                            put("type", "string")
                            put("description", "Команда для /system/bin/sh -c")
                        }
                        putJsonObject("timeout_sec") {
                            put("type", "integer")
                            put("description", "Таймаут в секундах, 1–15 (по умолчанию 5)")
                        }
                    },
                    required = listOf("command"),
                ),
            ),
            ToolHandler { arguments -> runShell(arguments) },
        )

        registry.register(
            ToolSpec(
                name = "system.open_url",
                description = "Открыть HTTP/HTTPS ссылку в браузере или приложении по умолчанию.",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("url") {
                            put("type", "string")
                            put("description", "URL с схемой http:// или https://")
                        }
                    },
                    required = listOf("url"),
                ),
            ),
            ToolHandler { arguments ->
                val url = arguments.stringArg("url")?.trim().orEmpty()
                if (url.isEmpty()) throw IllegalArgumentException("url is required")
                val scheme = Uri.parse(url).scheme?.lowercase()
                if (scheme != "http" && scheme != "https") {
                    throw IllegalArgumentException("Поддерживаются только http/https URL")
                }
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Не найдено приложение для открытия ссылки")
            },
        )

        registry.register(
            ToolSpec(
                name = "system.open_app",
                description = "Запустить установленное приложение по имени пакета (например, com.android.settings).",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("package") {
                            put("type", "string")
                            put("description", "Имя пакета приложения, например org.mozilla.firefox")
                        }
                    },
                    required = listOf("package"),
                ),
            ),
            ToolHandler { arguments ->
                val packageName = arguments.stringArg("package")?.trim().orEmpty()
                if (packageName.isEmpty()) throw IllegalArgumentException("package is required")
                val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
                    ?: return@ToolHandler ToolCallResult.Failure("Приложение не найдено или не имеет launcher-activity: " + packageName)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent, "Не удалось запустить приложение " + packageName)
            },
        )

        registry.register(
            ToolSpec(
                name = "system.open_settings",
                description = "Открыть системные настройки Android. Раздел: settings, wifi, bluetooth, sound, display, battery, apps, accessibility, assistant, location, data_usage.",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("section") {
                            put("type", "string")
                            put("description", "Раздел настроек (по умолчанию settings)")
                        }
                    },
                    required = emptyList(),
                ),
            ),
            ToolHandler { arguments ->
                val section = arguments.stringArg("section")?.trim()?.lowercase().orEmpty()
                val action = when (section) {
                    "", "settings" -> Settings.ACTION_SETTINGS
                    "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "sound" -> Settings.ACTION_SOUND_SETTINGS
                    "display" -> Settings.ACTION_DISPLAY_SETTINGS
                    "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                    "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
                    "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
                    "assistant", "voice" -> Settings.ACTION_VOICE_INPUT_SETTINGS
                    "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                    "data_usage", "data" -> Settings.ACTION_DATA_USAGE_SETTINGS
                    "nfc" -> Settings.ACTION_NFC_SETTINGS
                    else -> throw IllegalArgumentException("Неизвестный раздел настроек: " + section)
                }
                startActivity(Intent(action), "Не удалось открыть настройки: " + section)
            },
        )
    }

    private suspend fun runShell(arguments: JsonObject): ToolCallResult = withContext(Dispatchers.IO) {
        val command = arguments.stringArg("command")?.trim().orEmpty()
        if (command.isEmpty()) throw IllegalArgumentException("command is required")
        val timeout = (arguments["timeout_sec"] as? JsonPrimitive)?.intOrNull ?: 5
        val result = ShellCommandRunner.run(command, timeout)
        val text = buildString {
            append("exit=").append(result.exitCode)
            if (result.timedOut) append(" (timeout)")
            if (result.output.isNotEmpty()) {
                append('\n')
                append(result.output)
            }
        }
        if (result.timedOut || result.exitCode != 0) {
            ToolCallResult.Failure(text)
        } else {
            ToolCallResult.Success(text)
        }
    }

    private fun startActivity(intent: Intent, errorPrefix: String): ToolCallResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            appContext.startActivity(intent)
            ToolCallResult.Success("Готово")
        } catch (e: ActivityNotFoundException) {
            ToolCallResult.Failure(errorPrefix)
        } catch (e: SecurityException) {
            ToolCallResult.Failure(errorPrefix + ": " + (e.message ?: "нет разрешения"))
        }
    }

    private fun JsonObject.stringArg(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull

    private fun schema(properties: JsonObject, required: List<String>): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", properties)
        putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
    }
}

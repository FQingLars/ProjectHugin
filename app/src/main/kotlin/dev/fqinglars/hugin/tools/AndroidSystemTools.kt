package dev.fqinglars.hugin.tools

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import dev.fqinglars.hugin.agent.ToolCallResult
import dev.fqinglars.hugin.agent.ToolHandler
import dev.fqinglars.hugin.agent.ToolRegistry
import dev.fqinglars.hugin.agent.ToolSpec
import dev.fqinglars.hugin.system.HuginAccessibilityService
import dev.fqinglars.hugin.system.ScreenKeypointBuilder
import dev.fqinglars.hugin.system.ScreenKeypointFormatter
import dev.fqinglars.hugin.system.UiObservationFormatter
import dev.fqinglars.hugin.system.VisualKeypoint
import dev.fqinglars.hugin.system.VisualKeypointExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToInt

class AndroidSystemTools(context: Context) {
    private val appContext = context.applicationContext

    fun registerIn(registry: ToolRegistry) {
        registry.register(
            ToolSpec(
                name = "system.shell",
                description = "Выполнить shell-команду через mksh (/system/bin/sh) от имени приложения без root. " +
                    "Возвращает код выхода и stdout/stderr. Подходит для getprop, pm list, settings get, ls, cat; " +
                    "команды input/am/settings put/cmd statusbar из shell недоступны без прав shell — для управления интерфейсом используй system.control.",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("command") {
                            put("type", "string")
                            put("description", "Команда для mksh /system/bin/sh -c")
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
                name = "system.control",
                description = "Низкоуровневое управление телефоном: тапы, свайпы, нажатие по тексту, ввод текста, " +
                    "кнопки home/back/recents, шторка уведомлений, быстрые настройки, блокировка, скриншот, " +
                    "открытие URL/приложения/настроек. Для управления интерфейсом предпочитай ui.observe + ui.act " +
                    "по node_id; координатные тапы используй, когда семантический узел недоступен. " +
                    "Для жестов и ввода требуется включённый Hugin в «Специальных возможностях» (AccessibilityService); " +
                    "без него часть действий пробуется через mksh (/system/bin/sh) и может быть отклонена системой.",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("action") {
                            put("type", "string")
                            put(
                                "description",
                                "Действие: status, tap, swipe, click_text, input_text, key, home, back, recents, " +
                                    "notifications, quick_settings, lock, power_menu, screenshot, open_url, open_app, open_settings",
                            )
                        }
                        putJsonObject("x") { put("type", "number"); put("description", "X для tap") }
                        putJsonObject("y") { put("type", "number"); put("description", "Y для tap") }
                        putJsonObject("x1") { put("type", "number"); put("description", "Начало свайпа X") }
                        putJsonObject("y1") { put("type", "number"); put("description", "Начало свайпа Y") }
                        putJsonObject("x2") { put("type", "number"); put("description", "Конец свайпа X") }
                        putJsonObject("y2") { put("type", "number"); put("description", "Конец свайпа Y") }
                        putJsonObject("duration_ms") { put("type", "integer"); put("description", "Длительность свайпа, мс (по умолчанию 300)") }
                        putJsonObject("query") { put("type", "string"); put("description", "Текст или contentDescription для click_text") }
                        putJsonObject("text") { put("type", "string"); put("description", "Текст для input_text") }
                        putJsonObject("key") { put("type", "string"); put("description", "Клавиша: HOME, BACK, RECENTS, NOTIFICATIONS, QUICK_SETTINGS или KEYCODE_*") }
                        putJsonObject("url") { put("type", "string"); put("description", "URL для open_url") }
                        putJsonObject("package") { put("type", "string"); put("description", "Имя пакета для open_app") }
                        putJsonObject("section") { put("type", "string"); put("description", "Раздел настроек для open_settings") }
                    },
                    required = listOf("action"),
                ),
            ),
            ToolHandler { arguments -> control(arguments) },
        )

        registry.register(
            ToolSpec(
                name = "ui.observe",
                description = "Семантический снимок активного экрана: дерево доступности с node_id, текстом, описанием, " +
                    "флагами (clickable/editable/scrollable/checked/focused) и границами. Сначала вызови ui.observe, " +
                    "затем действуй по node_id через ui.act. Требуется включённый Hugin в «Специальных возможностях».",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("max_nodes") {
                            put("type", "integer")
                            put("description", "Максимум узлов в снимке, 1–250 (по умолчанию 120)")
                        }
                    },
                    required = emptyList(),
                ),
            ),
            ToolHandler { arguments -> observeUi(arguments) },
        )

        registry.register(
            ToolSpec(
                name = "ui.act",
                description = "Действие по node_id из последнего ui.observe: click, long_click, focus, set_text, " +
                    "scroll_forward, scroll_backward. Если интерфейс изменился и node_id устарел, вызови ui.observe заново.",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("node_id") {
                            put("type", "string")
                            put("description", "Идентификатор узла из ui.observe, например n3")
                        }
                        putJsonObject("action") {
                            put("type", "string")
                            put("description", "Действие: click, long_click, focus, set_text, scroll_forward, scroll_backward")
                        }
                        putJsonObject("text") {
                            put("type", "string")
                            put("description", "Новый текст для action=set_text")
                        }
                    },
                    required = listOf("node_id", "action"),
                ),
            ),
            ToolHandler { arguments -> actOnUi(arguments) },
        )

        registry.register(
            ToolSpec(
                name = "screen.keypoints",
                description = "Локальный анализ активного экрана: возвращает ключевые точки с координатами и условными " +
                    "описаниями. Объединяет семантические элементы доступности (node_id) и визуально выделенные области " +
                    "со скриншота. Изображение не отправляется в LLM. Используй для игр, canvas и картинок, где " +
                    "ui.observe не показывает элементы; действия — system.control tap/swipe по координатам или ui.act по node_id.",
                inputSchema = schema(
                    properties = buildJsonObject {
                        putJsonObject("max_points") {
                            put("type", "integer")
                            put("description", "Максимум точек, 1–80 (по умолчанию 30)")
                        }
                    },
                    required = emptyList(),
                ),
            ),
            ToolHandler { arguments -> screenKeypoints(arguments) },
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
            ToolHandler { arguments -> openUrl(arguments.stringArg("url").orEmpty()) },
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
            ToolHandler { arguments -> openApp(arguments.stringArg("package").orEmpty()) },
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
            ToolHandler { arguments -> openSettings(arguments.stringArg("section").orEmpty()) },
        )
    }

    private suspend fun observeUi(arguments: JsonObject): ToolCallResult {
        val access = HuginAccessibilityService.instance
            ?: return ToolCallResult.Failure("ui.observe недоступен: AccessibilityService не включён. " + accessHint())
        val maxNodes = ((arguments["max_nodes"] as? JsonPrimitive)?.intOrNull ?: 120).coerceIn(1, 250)
        val observation = access.observe(maxNodes)
            ?: return ToolCallResult.Failure(
                "Не удалось получить дерево активного окна: окно недоступно или доступ ограничен. " + accessHint(),
            )
        return ToolCallResult.Success(UiObservationFormatter.format(observation))
    }

    private suspend fun actOnUi(arguments: JsonObject): ToolCallResult {
        val access = HuginAccessibilityService.instance
            ?: return ToolCallResult.Failure("ui.act недоступен: AccessibilityService не включён. " + accessHint())
        val nodeId = arguments.stringArg("node_id")?.trim().orEmpty()
        if (nodeId.isEmpty()) throw IllegalArgumentException("node_id is required")
        val action = arguments.stringArg("action")?.trim()?.lowercase().orEmpty()
        if (action.isEmpty()) throw IllegalArgumentException("action is required")
        val staleHint = " Возможно, интерфейс изменился — вызови ui.observe и повтори действие с новым node_id."
        val done = when (action) {
            "click" -> access.clickNode(nodeId)
            "long_click" -> access.longClickNode(nodeId)
            "focus" -> access.focusNode(nodeId)
            "set_text" -> {
                val text = arguments.stringArg("text") ?: throw IllegalArgumentException("text is required for set_text")
                access.setTextNode(nodeId, text)
            }
            "scroll_forward" -> access.scrollNode(nodeId, forward = true)
            "scroll_backward" -> access.scrollNode(nodeId, forward = false)
            else -> throw IllegalArgumentException(
                "Неизвестное действие ui.act: " + action +
                    " (доступны click, long_click, focus, set_text, scroll_forward, scroll_backward)",
            )
        }
        return if (done) {
            ToolCallResult.Success("Выполнено: " + action + " по " + nodeId)
        } else {
            ToolCallResult.Failure("Не удалось выполнить " + action + " по node_id=" + nodeId + "." + staleHint)
        }
    }

    private suspend fun screenKeypoints(arguments: JsonObject): ToolCallResult {
        val access = HuginAccessibilityService.instance
            ?: return ToolCallResult.Failure("screen.keypoints недоступен: AccessibilityService не включён. " + accessHint())
        val maxPoints = ((arguments["max_points"] as? JsonPrimitive)?.intOrNull ?: 30)
            .coerceIn(1, ScreenKeypointBuilder.MAX_POINTS)
        val observation = access.observe((maxPoints * 3).coerceAtMost(250))
        val screenshot = access.captureScreenshot()
        var visualPoints: List<VisualKeypoint> = emptyList()
        var width = 0
        var height = 0
        if (screenshot != null) {
            var scaled: Bitmap? = null
            try {
                width = screenshot.width
                height = screenshot.height
                val maxDimension = maxOf(screenshot.width, screenshot.height)
                scaled = if (maxDimension > SAMPLE_MAX_DIMENSION) {
                    val ratio = SAMPLE_MAX_DIMENSION.toFloat() / maxDimension.toFloat()
                    Bitmap.createScaledBitmap(
                        screenshot,
                        maxOf(1, (screenshot.width * ratio).roundToInt()),
                        maxOf(1, (screenshot.height * ratio).roundToInt()),
                        true,
                    )
                } else {
                    screenshot
                }
                val pixels = IntArray(scaled.width * scaled.height)
                scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
                visualPoints = VisualKeypointExtractor.extract(pixels, scaled.width, scaled.height, maxPoints * 2)
            } finally {
                if (scaled != null && scaled !== screenshot) scaled.recycle()
                screenshot.recycle()
            }
        }
        if (width <= 0 || height <= 0) {
            val metrics = appContext.resources.displayMetrics
            width = metrics.widthPixels
            height = metrics.heightPixels
        }
        val note = if (screenshot == null) {
            "визуальный снимок недоступен (защищённая поверхность или ограничение системы)"
        } else {
            null
        }
        val result = ScreenKeypointBuilder.build(
            observation = observation,
            width = width,
            height = height,
            visualPoints = visualPoints,
            screenshotAvailable = screenshot != null,
            maxPoints = maxPoints,
            note = note,
        )
        return ToolCallResult.Success(ScreenKeypointFormatter.format(result))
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

    private suspend fun control(arguments: JsonObject): ToolCallResult {
        val action = arguments.stringArg("action")?.trim()?.lowercase().orEmpty()
        if (action.isEmpty()) throw IllegalArgumentException("action is required")
        val access = HuginAccessibilityService.instance
        fun number(name: String): Float =
            arguments.numberArg(name) ?: throw IllegalArgumentException(name + " is required")

        return when (action) {
            "status" -> ToolCallResult.Success(
                if (access != null) {
                    "AccessibilityService подключён: доступны ui.observe, ui.act по node_id, тапы, свайпы, click_text, " +
                        "input_text и глобальные действия."
                } else {
                    "AccessibilityService не включён: включите Hugin в Настройки → Специальные возможности. " +
                        "system.shell (mksh) работает и без него."
                },
            )
            "tap" -> {
                val x = number("x")
                val y = number("y")
                if (access != null) {
                    if (access.tap(x, y)) {
                        ToolCallResult.Success("Тап выполнен: " + x.toInt() + ", " + y.toInt())
                    } else {
                        ToolCallResult.Failure("Не удалось выполнить тап через AccessibilityService")
                    }
                } else {
                    shellControl("input tap " + x.toInt() + " " + y.toInt(), accessHint())
                }
            }
            "swipe" -> {
                val x1 = number("x1")
                val y1 = number("y1")
                val x2 = number("x2")
                val y2 = number("y2")
                val duration = (arguments.numberArg("duration_ms") ?: 300f).toLong().coerceIn(1L, 10_000L)
                if (access != null) {
                    if (access.swipe(x1, y1, x2, y2, duration)) {
                        ToolCallResult.Success("Свайп выполнен")
                    } else {
                        ToolCallResult.Failure("Не удалось выполнить свайп через AccessibilityService")
                    }
                } else {
                    shellControl(
                        "input swipe " + x1.toInt() + " " + y1.toInt() + " " + x2.toInt() + " " + y2.toInt() + " " + duration,
                        accessHint(),
                    )
                }
            }
            "click_text" -> {
                val query = arguments.stringArg("query")?.trim().orEmpty()
                if (query.isEmpty()) throw IllegalArgumentException("query is required")
                if (access == null) {
                    ToolCallResult.Failure("Для click_text включите Hugin в Специальных возможностях. " + accessHint())
                } else if (access.clickText(query)) {
                    ToolCallResult.Success("Нажат элемент: " + query)
                } else {
                    ToolCallResult.Failure("Элемент с текстом не найден: " + query)
                }
            }
            "input_text", "text" -> {
                val text = arguments.stringArg("text") ?: throw IllegalArgumentException("text is required")
                if (access != null && access.setText(text)) {
                    ToolCallResult.Success("Текст введён в активное поле")
                } else {
                    val encoded = text.replace(" ", "%s")
                    shellControl(
                        "input text " + shellQuote(encoded),
                        "Не удалось ввести текст. Для ввода откройте поле ввода и включите Hugin в Специальных возможностях. " + accessHint(),
                    )
                }
            }
            "key" -> {
                val key = arguments.stringArg("key")?.trim().orEmpty()
                if (!key.matches(Regex("[A-Za-z0-9_]+"))) {
                    throw IllegalArgumentException("key должен быть именем или кодом клавиши, например KEYCODE_BACK или BACK")
                }
                keyAction(key, access)
            }
            "home" -> globalOrShell(access, AccessibilityService.GLOBAL_ACTION_HOME, "input keyevent KEYCODE_HOME", "home")
            "back" -> globalOrShell(access, AccessibilityService.GLOBAL_ACTION_BACK, "input keyevent KEYCODE_BACK", "back")
            "recents" -> globalOrShell(access, AccessibilityService.GLOBAL_ACTION_RECENTS, "input keyevent KEYCODE_APP_SWITCH", "recents")
            "notifications" -> globalOrShell(
                access,
                AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
                "cmd statusbar expand-notifications",
                "notifications",
            )
            "quick_settings" -> globalOrShell(
                access,
                AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS,
                "cmd statusbar expand-settings",
                "quick_settings",
            )
            "lock" -> globalOrShell(access, AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "input keyevent KEYCODE_SLEEP", "lock")
            "power_menu" -> globalOrShell(
                access,
                AccessibilityService.GLOBAL_ACTION_POWER_DIALOG,
                "input keyevent KEYCODE_POWER",
                "power_menu",
            )
            "screenshot" -> {
                if (access == null) {
                    ToolCallResult.Failure(
                        "Скриншот через system.control доступен только с включённым AccessibilityService. " + accessHint(),
                    )
                } else if (access.globalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)) {
                    ToolCallResult.Success("Скриншот сделан")
                } else {
                    ToolCallResult.Failure("Не удалось сделать скриншот")
                }
            }
            "open_url" -> openUrl(arguments.stringArg("url").orEmpty())
            "open_app" -> openApp(arguments.stringArg("package").orEmpty())
            "open_settings" -> openSettings(arguments.stringArg("section").orEmpty())
            else -> throw IllegalArgumentException("Неизвестное действие: " + action)
        }
    }

    private suspend fun globalOrShell(
        access: HuginAccessibilityService?,
        globalAction: Int,
        fallbackCommand: String,
        label: String,
    ): ToolCallResult {
        if (access != null) {
            return if (access.globalAction(globalAction)) {
                ToolCallResult.Success("Действие выполнено: " + label)
            } else {
                ToolCallResult.Failure("AccessibilityService не выполнил действие: " + label)
            }
        }
        return shellControl(fallbackCommand, "Не удалось выполнить " + label + ". " + accessHint())
    }

    private suspend fun keyAction(key: String, access: HuginAccessibilityService?): ToolCallResult {
        val normalized = key.uppercase()
        val global = when (normalized) {
            "HOME", "KEYCODE_HOME" -> Triple(AccessibilityService.GLOBAL_ACTION_HOME, "input keyevent KEYCODE_HOME", "home")
            "BACK", "KEYCODE_BACK" -> Triple(AccessibilityService.GLOBAL_ACTION_BACK, "input keyevent KEYCODE_BACK", "back")
            "RECENTS", "APP_SWITCH", "KEYCODE_APP_SWITCH" -> Triple(
                AccessibilityService.GLOBAL_ACTION_RECENTS,
                "input keyevent KEYCODE_APP_SWITCH",
                "recents",
            )
            "NOTIFICATIONS", "KEYCODE_NOTIFICATION" -> Triple(
                AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
                "cmd statusbar expand-notifications",
                "notifications",
            )
            "QUICK_SETTINGS" -> Triple(
                AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS,
                "cmd statusbar expand-settings",
                "quick_settings",
            )
            "LOCK", "SLEEP" -> Triple(
                AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN,
                "input keyevent KEYCODE_SLEEP",
                "lock",
            )
            else -> null
        }
        if (global != null) {
            return globalOrShell(access, global.first, global.second, global.third)
        }
        val keyName = if (normalized.startsWith("KEYCODE_")) normalized else "KEYCODE_" + normalized
        return shellControl(
            "input keyevent " + keyName,
            "Произвольные keyevent через shell недоступны без INJECT_EVENTS. " +
                "С включённым AccessibilityService доступны home/back/recents/notifications/quick_settings/lock.",
        )
    }

    private suspend fun shellControl(command: String, hint: String): ToolCallResult = withContext(Dispatchers.IO) {
        val result = ShellCommandRunner.run(command, 5)
        if (!result.timedOut && result.exitCode == 0) {
            ToolCallResult.Success("Готово")
        } else {
            val detail = result.output.lines().firstOrNull { it.isNotBlank() }?.take(240).orEmpty()
            ToolCallResult.Failure(
                if (detail.isEmpty()) hint else hint + " Ошибка: " + detail,
            )
        }
    }

    private fun accessHint(): String =
        "Включите Hugin в Настройки → Специальные возможности (AccessibilityService) для ui.observe, ui.act, тапов, свайпов и ввода."

    private fun openUrl(rawUrl: String): ToolCallResult {
        val url = rawUrl.trim()
        if (url.isEmpty()) throw IllegalArgumentException("url is required")
        val scheme = Uri.parse(url).scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw IllegalArgumentException("Поддерживаются только http/https URL")
        }
        return startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Не найдено приложение для открытия ссылки")
    }

    private fun openApp(rawPackage: String): ToolCallResult {
        val packageName = rawPackage.trim()
        if (packageName.isEmpty()) throw IllegalArgumentException("package is required")
        val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
            ?: return ToolCallResult.Failure("Приложение не найдено или не имеет launcher-activity: " + packageName)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return startActivity(intent, "Не удалось запустить приложение " + packageName)
    }

    private fun openSettings(rawSection: String): ToolCallResult {
        val section = rawSection.trim().lowercase()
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
        return startActivity(Intent(action), "Не удалось открыть настройки: " + section)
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

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun JsonObject.stringArg(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.numberArg(name: String): Float? =
        (this[name] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()

    companion object {
        private const val SAMPLE_MAX_DIMENSION = 360
    }

    private fun schema(properties: JsonObject, required: List<String>): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", properties)
        putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
    }
}

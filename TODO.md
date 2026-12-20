# TODO — Project Hugin / Munin

Статус на 2026-12-20. Отметка `[x]` — реализовано и проверено тестами/сборкой; `[ ]` — не начато или не доведено до рабочего состояния.

## Что уже работает

- [x] Окружение: JDK 21, Android SDK (compileSdk 37.1, build-tools 37.0.0, platform-tools), Gradle wrapper 9.9.3.
- [x] Gradle-проект: `:munin` (Kotlin/JVM, без Android-зависимостей) и `:app` (Android, встроенный Kotlin AGP 9, Compose).
- [x] Munin core (44 JVM-теста):
  - [x] доменные модели L1/L2/L3 (`PersonaProfile`, `MemoryItem`, `ConversationTurn`, `ContextConfig/Request/Block`);
  - [x] порты (`PersonaStore`, `EpisodicStore`, `WorkingContextStore`, `VectorIndex`, `EmbeddingProvider`, `Clock`, `IdGenerator`, `MemoryRetriever`);
  - [x] in-memory адаптеры всех портов;
  - [x] `InMemoryWorkingContextStore` с TTL по неактивности и лимитом ходов;
  - [x] `HashingEmbeddingProvider` (детерминированный, кириллица);
  - [x] `HybridMemoryRetriever` (вектор + ключевые слова + importance/feedback);
  - [x] `ContextAssembler` с бюджетом, приоритетами вытеснения, дедупликацией и `excludeMemoryIds`;
  - [x] MCP-каталог инструментов `munin.remember`, `munin.recall`, `munin.update_profile`, `munin.forget` (JSON-схемы, валидация, `Success/Failure`).
- [x] `:app` экран настроек (14 JVM-тестов, lint зелёный):
  - [x] переключатели триггеров: кнопка в приложении, плитка Quick Settings, кнопка гарнитуры (роль ассистента) + переход в системные настройки ассистента;
  - [x] защита «хотя бы один триггер включён»;
  - [x] список подключённых устройств ввода и вывода звука через `AudioManager`, обновление по `AudioDeviceCallback`;
  - [x] выбор «Авто» или конкретного устройства, сохранение в `SharedPreferences`, сброс на «Авто» при отключении устройства;
  - [x] `HuginTileService` (плитка Quick Settings отражает настройку и открывает приложение).
- [x] `VoiceSessionService`: foreground service с типом `microphone`, уведомление с «Остановить», запуск по триггеру из приложения/плитки, захват звука с выбранного входа, многоцикловый голосовой pipeline и текстовая история сессий без сохранения WAV (117 JVM-тестов в `:app`).
- [x] arXiv MCP-сервер (`mcp/arxiv/`, Python/FastMCP): `fetch_and_rank` + `download_pdf`, 24 pytest-теста.
- [x] Нативные движки T-One STT и Supertonic TTS (ONNX Runtime, Kotlin), проверены инструментальными тестами на Nothing Phone 4a.
- [x] `VoiceInteractionService` + состояния сессии (`LISTENING/THINKING/SPEAKING/FOLLOW_UP`, abort) в `:app`.
- [x] Агентное ядро Hugin в `:app` (чистый Kotlin): `SttEngine`, `TtsEngine`, `LlmClient`/`LlmRouter` (SSE), `ToolRegistry` + мосты Munin/MCP, `SentenceSplitter`, `PromptBuilder`, `AgentOrchestrator`, `MuninAgentMemory`, `McpClient` (Streamable HTTP/SSE) (90 JVM-тестов в `:app`).
- [x] Персистентность Munin: SQLite-схема с миграциями, SQLite-адаптеры всех портов (`SqlitePersonaStore`, `SqliteEpisodicStore`, `SqliteVectorIndex`, `SqliteWorkingContextStore`), JSON-кодек, JDBC-адаптер и `AndroidSqlDatabase` (проверен инструментальными тестами на эмуляторе API 36, включая перезапуск процесса).

> Важно: триггеры, устройства звука, LLM и MCP настраиваются и сохраняются. При настроенном LLM `VoiceSessionService` выполняет сквозной цикл: речь → T-One STT (с endpointing по RMS) → LLM (SSE) → инструменты Munin/MCP → Supertonic TTS → AudioTrack; без LLM работает режим захвата в WAV. Персистентность Munin (SQLite) покрыта JVM-тестами и проверена на эмуляторе Android 16 (API 36), включая перезапуск процесса; сквозной голосовой цикл на устройстве требует ручной проверки.

## Что осталось

### Фаза 2 — персистентность Munin (53 JVM-теста в `:munin`)
- [x] Решение: общий слой SQL поверх порта `SqlDatabase` — JDBC-адаптер (`sqlite-jdbc`) для JVM-тестов и `AndroidSqlDatabase` (`SQLiteDatabase`) в `:app`.
- [x] SQLite-схема L1/L2/L3 (`persona_profile`, `memories`, `vectors`, `working_turns`) и миграции через `PRAGMA user_version`.
- [x] Реализации `PersonaStore`, `EpisodicStore`, `WorkingContextStore` поверх SQLite + Android-адаптер `AndroidSqlDatabase`.
- [x] JSON-сериализация/десериализация профиля персоны (`facts`, `lists`, `rules`), метаданных и тегов.
- [x] `VectorIndex`: брутфорс-косинус по BLOB-векторам в SQLite; `sqlite-vec` — позже за тем же портом.
- [x] Тесты персистентности: перезапуск с тем же файлом БД, миграции, TTL, удаление, сквозной сценарий `MemoryToolCatalog`.
- [x] Инструментальные тесты `AndroidSqlDatabase` на эмуляторе (Android 16 / API 36): 4 теста + двухфазная проверка с `am force-stop` (данные сохраняются после перезапуска процесса).

### Фаза 3 — внешний MCP-сервер arXiv (Python/FastMCP) — готово (24 pytest-теста)
- [x] `mcp/arxiv/` с `pyproject.toml`, `uv.lock`, FastMCP 4.2.10 (uv выбрал Python 3.13; требуется >=3.12) и pytest.
- [x] `fetch_and_rank` (`arxiv.fetch_and_rank` через неймспейс Hugin): фильтры categories/topics/authors, `exclude_themes`, `exclude_ids` (с версиями/URL), `lookback_days`, `limit`, ранжирование по темам/категориям/авторам/свежести, возврат топ-статей с абстрактами.
- [x] `download_pdf` (`arxiv.download_pdf`): сохранение в `ARXIV_DOWNLOAD_DIR` (по умолчанию `~/Hugin/arxiv`), проверка `%PDF`, атомарная запись, повторное использование готового файла.
- [x] Транспорты stdio / Streamable HTTP / SSE, README с переменными окружения; живой smoke-тест arXiv API и PDF прошёл (HTTP 200, PDF скачан).
- [ ] Проверка доступности из сети Беларуси на месте (в dev-окружении `export.arxiv.org` и `arxiv.org/pdf` доступны; сервер рассчитан на домашний узел/VPN).

### Фаза 4 — Hugin: агентное ядро (90 JVM-тестов в `:app`)
- [x] Пакет `agent` в `:app` (чистый Kotlin, без Android API): `SttEngine`, `TtsEngine`, `LlmClient`, `ToolRegistry`, `SentenceSplitter`, `PromptBuilder`, `AgentOrchestrator` (стриминг текста, предложения → TTS, цикл LLM ↔ tool calls с лимитом 12 раундов и мягким завершением: после исчерпания бюджета модель получает запрос без инструментов и отвечает по уже полученным результатам; обработка ошибок/невалидных аргументов, отмена, события `AgentEvent`).
- [x] Мост `MemoryToolCatalog.registerIn(ToolRegistry)` — инструменты `munin.*` доступны агенту.
- [x] `AgentOrchestrator` пишет ходы в `WorkingContextStore` и сохраняет итоги в Munin через `MuninAgentMemory` (по флагу `recordMemory`).
- [x] Unit-тесты полного текстового цикла на фейках: фраза → `ContextAssembler` → `FakeLlmClient` → tool call → ответ по предложениям → TTS/рабочий контекст/память.
- [x] `LlmRouter` (OpenAI-совместимый `LlmClient`): SSE-стриминг текста и tool-call дельт, несколько провайдеров с fallback при ошибке до первого чанка, таймауты, сборка запроса с tools/tool_calls/tool_call_id; тесты на MockWebServer.
- [x] `McpClient`: JSON-RPC 2.0 (`initialize` + `notifications/initialized`, `tools/list` с пагинацией, `tools/call`, ошибки), Streamable HTTP (JSON и SSE-ответы, `Mcp-Session-Id`) и legacy SSE-транспорт, переподключение с повтором только при транспортной ошибке, мост `registerTools` с неймспейсом (`arxiv.*`) в `ToolRegistry`; smoke-тест с реальным arXiv FastMCP-сервером по Streamable HTTP прошёл.

### Фаза 5 — Android-интеграция Hugin
- [x] Кнопка запуска/остановки голосовой сессии на главном экране и обработка `EXTRA_START_VOICE_SESSION` из плитки (через запрос разрешений).
- [x] `VoiceSessionService`: foreground service с типом `microphone`, уведомление с кнопкой «Остановить», проверка включённости триггера (`TriggerGate`), состояние сессии через `VoiceSessionBus`.
- [x] `AndroidAudioCapture`: `AudioRecord` 16 кГц моно PCM, чанки 300 мс (`AudioChunkAccumulator`), выбор входа из настроек (`AudioInputChooser`), `setPreferredDevice`, SCO-маршрутизация для Bluetooth-гарнитуры, восстановление режима аудио при остановке.
- [x] WAV больше не сохраняется на диск: аудио используется только для STT в памяти; при запуске приложения старые файлы `filesDir/recordings` удаляются (`LegacyRecordingCleanup`), история сессий хранится только текстом.
- [ ] Проверка сервиса и захвата на реальном устройстве/эмуляторе: разрешения, foreground-уведомление, Bluetooth SCO, поведение при отключении устройства.
- [ ] Автоматическая остановка/перезапуск захвата при отключении выбранного устройства во время сессии.
- [x] `VoiceInteractionService` / `VoiceInteractionSessionService` / `VoiceInteractionSession` для роли ассистента и кнопки гарнитуры: `onShow` проверяет триггер `HEADSET_BUTTON` и запускает `VoiceSessionService` (fallback — `MainActivity` для запроса разрешения); `HuginRecognitionService` — заглушка, обязательная для метаданных. Проверено на Nothing Phone 4a: при активной роли ассистента `KEYCODE_ASSIST` запускает сессию (`Слушаю`, запись WAV), после остановки роль возвращена Firefox.
- [x] Состояния сессии `LISTENING/THINKING/SPEAKING/FOLLOW_UP` (`VoiceSessionPhase`, `VoiceSessionStateMachine`, валидатор переходов, `VoiceSessionBus`), `ACTION_ABORT` и поля `partialTranscript`/`transcript`/`assistantText`; UI показывает фазу, транскрипт и ответ.
- [x] `VoiceSessionService`: подключены `TOneSttEngine`, `EndpointDetector` (RMS VAD/endpointing), `HuginRuntime` (SQLite Munin), `LlmRouter`, `McpClient` (Streamable HTTP, все включённые MCP-плагины), `SupertonicTtsEngine` и `AgentOrchestrator`; многоцикловая сессия (`LISTENING → THINKING → SPEAKING → FOLLOW_UP → LISTENING`), завершение по кнопке или 10 с тишины, отмена `ACTION_STOP`/`ACTION_ABORT` во время ответа, глушение AudioTrack, накопление текстовых ходов в истории.
- [ ] Расширить foreground service: тип `mediaPlayback` во время озвучки и ручная проверка сквозного цикла на устройстве.
- [x] `AudioTrack` (`AndroidAudioOutput`) и применение выбранного устройства вывода (`setPreferredDevice`, «Авто» — системный выбор); кнопка «Проверить вывод звука» проигрывает тон 440 Гц. Проверено на Nothing Phone 4a с A9pro-ANC (A2DP, 32 000 кадров доставлено, маршрут `AUDIO_DEVICE_OUT_BLUETOOTH_A2DP`).
- [x] Главный экран `MainScreen`: активная сессия (фаза, partial-транскрипт, фраза и ответ, кнопка остановки) и текстовая история сессий по ходам (`SessionHistoryStore` в `filesDir/session_history.json`, удаление/очистка).
- [ ] Compose-оверлей сессии: активные tool-call'ы и abort во время ответа.
- [ ] Отфильтровать/замапить служебные и дублирующиеся аудиоустройства в списке выбора (на Android 17 встречаются лишние записи «A069 / Аудиоустройство» и дубли встроенных устройств).
- [ ] Дашборд: логи сессии, список MCP-серверов, просмотр памяти Munin.
- [x] Настройки LLM: каталог из 18 провайдеров (OpenCode Zen/Go, OpenRouter, Z.ai, DeepSeek, Qwen, Groq, Mistral, Together, Fireworks, Cerebras, xAI, OpenAI, Moonshot, SiliconFlow, Ollama, LM Studio и свой OpenAI-совместимый), выбор провайдера и модели из выпадающего списка, загрузка моделей из `/models` (`ModelCatalogClient`), API-ключ отдельно для каждого провайдера, поиск по моделям; сохранение в `SharedPreferences`.
- [x] Настройки MCP как устанавливаемых плагинов: каталог манифестов `assets/mcp-plugins.json` (arXiv), установка/удаление/включение, редактирование URL и токена, добавление своего MCP-плагина; `VoiceSessionService` подключает все включённые плагины.
- [ ] Перенести API-ключи и токены MCP в `EncryptedSharedPreferences`, добавить проверку конфигурации (ping LLM/MCP) при старте.
- [x] Локальные системные инструменты `AndroidSystemTools`: `system.shell` (mksh `/system/bin/sh` от UID приложения, лимит вывода и таймаут), `system.control` (tap/swipe/click_text/input_text/key, home/back/recents/notifications/quick_settings/lock/power_menu/screenshot, open_url/open_app/open_settings), `system.open_url`, `system.open_app`, `system.open_settings`; зарегистрированы в сессии вместе с `munin.*` и MCP.
- [x] `HuginAccessibilityService` + `res/xml/accessibility_service_config.xml` (`canPerformGestures`, `canRetrieveWindowContent`): реальные тапы/свайпы/поиск узла по тексту/ввод в активное поле/глобальные действия. Проверено на Nothing Phone 4a: с включённой службой `system.control home` выполняется; в настройках есть кнопка перехода в «Специальные возможности». Без службы shell-команды `input`/`cmd statusbar`/`am` отклоняются системой (нет `INJECT_EVENTS`).
- [ ] NotificationListenerService, MediaSession/AudioManager и UI-дамп дерева узлов для агента.
- [ ] Разрешения и онбординг: микрофон, уведомления, роль ассистента, доступность, `POST_NOTIFICATIONS`.

### Фаза 6 — нативные движки и устройство (частично готово)
- [x] T-One STT через ONNX Runtime за `SttEngine` (`TOneSttEngine`, `Pcm16To8kDownsampler`, greedy CTC, `TOneLogprobSplitter`, чанки 300 мс / 8 кГц, float16-state). На Nothing Phone 4a: 2.93 с русской речи распознаны за 544 мс; инструментальный тест с ассетом `tone_sample_ru.wav`.
- [x] Supertonic TTS за `TtsEngine` (`SupertonicTtsEngine`, нормализатор/чанкование текста, 4 ONNX-модели, стиль M1, 44.1 кГц PCM16). На телефоне: 2.77 с речи синтезированы за 1556 мс, RMS 1450.
- [x] Воспроизведение TTS вынесено в отдельную очередь (`speechQueue` + `playbackJob` в `VoiceSessionService`): синтез/стриминг следующей фразы идёт параллельно с проигрыванием предыдущей, перед новым циклом прослушивания очередь дренируется барьером.
- [x] Piper VITS TTS для русского (`PiperTtsEngine` через sherpa-onnx 1.13.8 static-link AAR с espeak-ng): модель `ru_RU-irina-medium` (~63 МБ ONNX, 22.05 кГц), выбор движка TTS в настройках (`Авто/Piper/Supertonic`) и голоса (Ирина/Дмитрий). На Nothing Phone 4a: 4.41 с речи синтезированы за 531 мс (RTF ~0.12) против ~1.56 с у Supertonic для 2.77 с; T-One после добавления AAR работает (577 мс). Модель Piper скачивается и пушится `scripts/push_models.sh` (`PIPER_VOICE=...`).
- [x] Модели не коммитятся в git: загружаются через `scripts/push_models.sh` в `filesDir/models/...` (T-One 138 МБ, Supertonic 380 МБ, Piper ~63 МБ); скрипт скачивает Piper-голос с HuggingFace при отсутствии; `ModelLocator` ищет их во внешнем/внутреннем хранилище. Нативный sherpa-onnx AAR лежит в `app/libs/sherpa-onnx-static.aar` (arm64-v8a + x86_64, без libonnxruntime, чтобы не конфликтовать с ONNX Runtime 1.32).
- [x] `LatencyTracker` (чистый Kotlin) + замеры времени STT/TTS в инструментальных тестах; разблокировка `TtsConfig.sampleRate`/44.1 кГц для `AudioTrack`.
- [ ] Локальная модель эмбеддингов для `EmbeddingProvider` (выбрать модель по размеру/качеству, ONNX Runtime + токенизатор).
- [x] `EndpointDetector` (RMS VAD/endpointing: подтверждение речи 2 чанками, тишина 2.5 с, таймаут начальной тишины 10 с, максимум фразы 60 с) подключён в `VoiceSessionService`.
- [ ] КенЛМ/beam-search декодер T-One (сейчас greedy CTC; `kenlm.bin` не подключён).
- [x] Интеграция `TOneSttEngine` и `SupertonicTtsEngine` в `VoiceSessionService`/`AgentOrchestrator` (полный голосовой цикл).
- [ ] Профилирование и ручная проверка полного голосового цикла на Nothing OS (STT partial, первый токен LLM, первый звук TTS).
- [ ] Проверка полного цикла с подключённой Bluetooth-гарнитурой и без неё (захват SCO и вывод A2DP проверены отдельно).

### Фаза 7 — CI и сопровождение
- [x] GitHub Actions: `.github/workflows/ci.yml` (JDK 21, Android SDK 37.1, кэш Gradle, `:munin:test`, `:app:testDebugUnitTest`, `:app:assembleDebug`, `:app:lintDebug`, artifact debug APK, тесты `mcp/arxiv` через uv) и `.github/workflows/release.yml` (по тегу `v*`: подписанные APK/AAB через secrets, проверка подписи, GitHub Release).
- [x] Первый релиз `v0.1.0`: подписанные `hugin-0.1.0.apk` и `hugin-0.1.0.aab` в GitHub Releases.
- [ ] Защита `main`, шаблон PR, обязательные проверки.
- [ ] Обновлять `AGENTS.md` и этот `TODO.md` по мере закрытия фаз.

## Быстрая проверка текущего состояния

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
export ANDROID_HOME="$HOME/Android/Sdk" ANDROID_SDK_ROOT="$HOME/Android/Sdk"
./gradlew :munin:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

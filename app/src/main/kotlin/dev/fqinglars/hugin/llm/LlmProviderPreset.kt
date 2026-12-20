package dev.fqinglars.hugin.llm

data class LlmProviderPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModels: List<String> = emptyList(),
    val requiresApiKey: Boolean = true,
    val isCustom: Boolean = false,
    val hint: String = "",
    val sessionHeaderName: String? = null,
)

object LlmProviderCatalog {
    const val CUSTOM_ID = "custom"

    val presets: List<LlmProviderPreset> = listOf(
        LlmProviderPreset(
            id = "opencode",
            name = "OpenCode Zen",
            baseUrl = "https://opencode.ai/zen/v1",
            defaultModels = listOf("big-pickle", "deepseek-v4.1-flash-free", "claude-haiku-5-5"),
            hint = "Ключ OpenCode Zen (opencode.ai/zen)",
            sessionHeaderName = "x-opencode-session",
        ),
        LlmProviderPreset(
            id = "opencode_go",
            name = "OpenCode Go",
            baseUrl = "https://opencode.ai/zen/go/v1",
            defaultModels = listOf("deepseek-v4.1-flash", "glm-5.3", "glm-5.3-flash", "minimax-m3", "kimi-k3"),
            hint = "Ключ плана OpenCode Go",
            sessionHeaderName = "x-opencode-session",
        ),
        LlmProviderPreset(
            id = "openrouter",
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModels = listOf(
                "qwen/qwen3-235b-a22b",
                "deepseek/deepseek-chat",
                "google/gemini-2.5-flash",
            ),
            hint = "Ключ OpenRouter (openrouter.ai/keys)",
        ),
        LlmProviderPreset(
            id = "zai",
            name = "Z.ai",
            baseUrl = "https://api.z.ai/api/paas/v4",
            defaultModels = listOf("glm-5.3", "glm-5.3-flash", "glm-5.2"),
            hint = "Ключ Z.AI (z.ai/manage-apikey)",
        ),
        LlmProviderPreset(
            id = "deepseek",
            name = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            defaultModels = listOf("deepseek-chat", "deepseek-reasoner"),
            hint = "Ключ DeepSeek",
        ),
        LlmProviderPreset(
            id = "qwen",
            name = "Qwen (DashScope)",
            baseUrl = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
            defaultModels = listOf("qwen-plus", "qwen-max", "qwen-turbo"),
            hint = "Ключ DashScope International",
        ),
        LlmProviderPreset(
            id = "groq",
            name = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModels = listOf("llama-3.3-70b-versatile", "openai/gpt-oss-120b"),
            hint = "Ключ Groq Cloud",
        ),
        LlmProviderPreset(
            id = "mistral",
            name = "Mistral AI",
            baseUrl = "https://api.mistral.ai/v1",
            defaultModels = listOf("mistral-large-latest", "mistral-small-latest"),
            hint = "Ключ Mistral AI",
        ),
        LlmProviderPreset(
            id = "together",
            name = "Together AI",
            baseUrl = "https://api.together.xyz/v1",
            defaultModels = listOf("meta-llama/Llama-3.3-70B-Instruct-Turbo"),
            hint = "Ключ Together AI",
        ),
        LlmProviderPreset(
            id = "fireworks",
            name = "Fireworks AI",
            baseUrl = "https://api.fireworks.ai/inference/v1",
            defaultModels = listOf("accounts/fireworks/models/llama-v3p3-70b-instruct"),
            hint = "Ключ Fireworks AI",
        ),
        LlmProviderPreset(
            id = "cerebras",
            name = "Cerebras",
            baseUrl = "https://api.cerebras.ai/v1",
            defaultModels = listOf("llama-3.3-70b"),
            hint = "Ключ Cerebras Inference",
        ),
        LlmProviderPreset(
            id = "xai",
            name = "xAI (Grok)",
            baseUrl = "https://api.x.ai/v1",
            defaultModels = listOf("grok-4", "grok-3-mini"),
            hint = "Ключ xAI",
        ),
        LlmProviderPreset(
            id = "openai",
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModels = listOf("gpt-5-mini", "gpt-5", "gpt-4.1-mini"),
            hint = "Ключ OpenAI",
        ),
        LlmProviderPreset(
            id = "moonshot",
            name = "Moonshot (Kimi)",
            baseUrl = "https://api.moonshot.ai/v1",
            defaultModels = listOf("kimi-k2-0905-preview", "moonshot-v1-auto"),
            hint = "Ключ Moonshot AI",
        ),
        LlmProviderPreset(
            id = "siliconflow",
            name = "SiliconFlow",
            baseUrl = "https://api.siliconflow.cn/v1",
            defaultModels = listOf("Qwen/Qwen3-235B-A22B-Instruct-2507"),
            hint = "Ключ SiliconFlow",
        ),
        LlmProviderPreset(
            id = "ollama",
            name = "Ollama (локально)",
            baseUrl = "http://127.0.0.1:11434/v1",
            defaultModels = listOf("qwen3:8b", "llama3.2:3b"),
            requiresApiKey = false,
            hint = "Локальный сервер Ollama, ключ не нужен",
        ),
        LlmProviderPreset(
            id = "lmstudio",
            name = "LM Studio (локально)",
            baseUrl = "http://127.0.0.1:1234/v1",
            defaultModels = emptyList(),
            requiresApiKey = false,
            hint = "Локальный сервер LM Studio, ключ не нужен",
        ),
        LlmProviderPreset(
            id = CUSTOM_ID,
            name = "Свой провайдер (OpenAI-совместимый)",
            baseUrl = "",
            requiresApiKey = false,
            isCustom = true,
            hint = "Укажите Base URL вида https://host/v1; список моделей берётся из /models",
        ),
    )

    fun byId(id: String): LlmProviderPreset? = presets.firstOrNull { it.id == id }

    fun presetOrDefault(id: String?): LlmProviderPreset =
        id?.let { byId(it) } ?: presets.first()
}

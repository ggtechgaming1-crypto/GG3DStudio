package com.ggtech.scultastudio.model

data class ApiPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
    val requiresApiKey: Boolean = true
)

object ApiPresets {
    val ALL = listOf(
        ApiPreset(
            id = "deepseek",
            label = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            defaultModel = "deepseek-chat"
        ),
        ApiPreset(
            id = "gemini",
            label = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-2.5-flash"
        ),
        ApiPreset(
            id = "groq",
            label = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "llama-3.3-70b-versatile"
        ),
        ApiPreset(
            id = "openrouter",
            label = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "deepseek/deepseek-chat"
        ),
        ApiPreset(
            id = "openai",
            label = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini"
        ),
        ApiPreset(
            id = "local",
            label = "Local / Termux",
            baseUrl = "http://127.0.0.1:8080/v1",
            defaultModel = "qwen2.5-coder",
            requiresApiKey = false
        )
    )
}

data class AppSettings(
    val providerId: String = "deepseek",
    val baseUrl: String = "https://api.deepseek.com/v1",
    val apiKey: String = "",
    val modelId: String = "deepseek-chat",
    val temperature: Float = 0.2f,
    val maxTokens: Int = 1500,
    val maxAutoAttempts: Int = 3,
    val historyWindowSize: Int = 12,
    val workspacePath: String = "/storage/emulated/0/GG3DStudio/sculta_workspace",
    val cliCommandTemplate: String = "sculta {script} -o {output}",
    val commandTimeoutSec: Int = 90,
    val extraSyntaxNotes: String = ""
) {
    val isLocalEndpoint: Boolean
        get() = baseUrl.contains("127.0.0.1") ||
            baseUrl.contains("localhost") ||
            baseUrl.contains("192.168.")

    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() &&
            modelId.isNotBlank() &&
            (isLocalEndpoint || apiKey.isNotBlank())
}

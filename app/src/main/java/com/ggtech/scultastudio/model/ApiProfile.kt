package com.ggtech.scultastudio.model

import java.util.UUID

enum class ApiMode(val id: String, val label: String) {
    OPENAI_COMPAT("openai_compat", "OpenAI Compat"),
    GEMINI_NATIVE("gemini_native", "Gemini Native");

    companion object {
        fun fromId(raw: String?): ApiMode = when (raw?.trim()?.lowercase()) {
            "gemini_native", "gemini", "google", "native_gemini", "google_ai" -> GEMINI_NATIVE
            else -> OPENAI_COMPAT
        }
    }
}

data class ApiPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
    val apiMode: ApiMode = ApiMode.OPENAI_COMPAT,
    val requiresApiKey: Boolean = true,
    val suggestedModels: List<String> = emptyList()
)

object ApiPresets {
    val ALL = listOf(
        ApiPreset(
            id = "deepseek",
            label = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            defaultModel = "deepseek-chat",
            suggestedModels = listOf("deepseek-chat", "deepseek-reasoner")
        ),
        ApiPreset(
            id = "gemini",
            label = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-2.5-flash",
            apiMode = ApiMode.OPENAI_COMPAT,
            suggestedModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash")
        ),
        ApiPreset(
            id = "gemini_native",
            label = "Gemini Native",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            defaultModel = "gemini-2.5-flash",
            apiMode = ApiMode.GEMINI_NATIVE,
            suggestedModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash")
        ),
        ApiPreset(
            id = "groq",
            label = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "llama-3.3-70b-versatile",
            suggestedModels = listOf("llama-3.3-70b-versatile", "qwen/qwen3-32b")
        ),
        ApiPreset(
            id = "openrouter",
            label = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "deepseek/deepseek-chat",
            suggestedModels = listOf("deepseek/deepseek-chat", "google/gemini-2.5-flash")
        ),
        ApiPreset(
            id = "openai",
            label = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini",
            suggestedModels = listOf("gpt-4o-mini", "gpt-4.1-mini")
        ),
        ApiPreset(
            id = "local",
            label = "Local / Termux",
            baseUrl = "http://127.0.0.1:8080/v1",
            defaultModel = "qwen2.5-coder",
            requiresApiKey = false,
            suggestedModels = listOf("qwen2.5-coder", "qwen3-4b")
        )
    )

    fun findByProviderHint(raw: String?): ApiPreset? {
        val key = raw?.trim()?.lowercase()?.replace(" ", "")?.replace("-", "")?.replace("_", "")
            ?: return null
        return when {
            key.isEmpty() -> null
            key.contains("deepseek") -> ALL.first { it.id == "deepseek" }
            key.contains("gemininative") || key == "googleai" || key == "aistudio" ->
                ALL.first { it.id == "gemini_native" }
            key.contains("gemini") || key.contains("google") -> ALL.first { it.id == "gemini" }
            key.contains("groq") -> ALL.first { it.id == "groq" }
            key.contains("openrouter") -> ALL.first { it.id == "openrouter" }
            key.contains("openai") || key == "gpt" -> ALL.first { it.id == "openai" }
            key.contains("ollama") || key.contains("llama") || key.contains("local") || key.contains("termux") ->
                ALL.first { it.id == "local" }
            else -> null
        }
    }
}

data class ApiProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "DeepSeek",
    val providerId: String = "deepseek",
    val apiMode: ApiMode = ApiMode.OPENAI_COMPAT,
    val baseUrl: String = "https://api.deepseek.com/v1",
    val apiKey: String = "",
    val modelId: String = "deepseek-chat",
    val availableModels: List<String> = emptyList(),
    val temperature: Float? = null,
    val maxTokens: Int? = null,
    val extraHeaders: Map<String, String> = emptyMap(),
    val enabled: Boolean = true
) {
    val isLocalEndpoint: Boolean
        get() = baseUrl.contains("127.0.0.1") ||
            baseUrl.contains("localhost") ||
            baseUrl.contains("192.168.") ||
            baseUrl.contains("10.0.")

    val isConfigured: Boolean
        get() = enabled &&
            baseUrl.isNotBlank() &&
            modelId.isNotBlank() &&
            (isLocalEndpoint || apiKey.isNotBlank())

    val maskedKey: String
        get() {
            val k = apiKey.trim()
            if (k.isEmpty()) return if (isLocalEndpoint) "Not needed" else "Missing"
            if (k.length <= 8) return "••••" + k.takeLast(2)
            return "${k.take(4)}••••${k.takeLast(4)}"
        }

    fun sanitized(): ApiProfile {
        val cleanName = name.trim().ifEmpty {
            providerId.replaceFirstChar { it.uppercase() }.ifEmpty { "API Profile" }
        }
        val cleanModels = (listOf(modelId.trim()) + availableModels.map { it.trim() })
            .filter { it.isNotEmpty() }
            .distinct()
            .take(40)
        return copy(
            id = id.trim().ifEmpty { UUID.randomUUID().toString() },
            name = cleanName,
            providerId = providerId.trim().ifEmpty { "custom" },
            baseUrl = baseUrl.trim().trimEnd('/'),
            apiKey = apiKey.trim(),
            modelId = modelId.trim(),
            availableModels = cleanModels,
            temperature = temperature?.coerceIn(0f, 1.5f),
            maxTokens = maxTokens?.coerceIn(256, 4096)
        )
    }
}

enum class ImportMergeMode {
    MERGE,
    REPLACE
}

data class ApiImportPreview(
    val sourceFormatLabel: String,
    val profiles: List<ApiProfile>,
    val preferredActiveId: String? = null,
    val warnings: List<String> = emptyList(),
    val globalTemperature: Float? = null,
    val globalMaxTokens: Int? = null
)

data class ApiImportResult(
    val addedCount: Int,
    val updatedCount: Int,
    val totalProfiles: Int,
    val activeProfileName: String
)

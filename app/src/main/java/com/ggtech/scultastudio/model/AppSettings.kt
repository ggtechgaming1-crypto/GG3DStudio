package com.ggtech.scultastudio.model

data class AppSettings(
    val activeEngine: StudioEngine = StudioEngine.CLOUD_3D,
    val cloud3D: Cloud3DConfig = Cloud3DConfig(),
    val profiles: List<ApiProfile> = listOf(
        ApiProfile(
            id = "default_deepseek",
            name = "DeepSeek",
            providerId = "deepseek",
            apiMode = ApiMode.OPENAI_COMPAT,
            baseUrl = "https://api.deepseek.com/v1",
            apiKey = "",
            modelId = "deepseek-chat",
            availableModels = listOf("deepseek-chat", "deepseek-reasoner")
        )
    ),
    val activeProfileId: String = "default_deepseek",
    val autoFallbackOn429: Boolean = true,
    val temperature: Float = 0.2f,
    val maxTokens: Int = 1800,
    val maxAutoAttempts: Int = 5,
    val historyWindowSize: Int = 12,
    val workspacePath: String = "/storage/emulated/0/GG3DStudio/sculta_workspace",
    val cliCommandTemplate: String = "sculta eval --strict --scene --out {output} {script}",
    val commandTimeoutSec: Int = 90,
    val cachedScultaDocs: String = "",
    val extraSyntaxNotes: String = ""
) {
    val activeProfile: ApiProfile
        get() = profiles.firstOrNull { it.id == activeProfileId }
            ?: profiles.firstOrNull()
            ?: ApiProfile()

    val providerId: String get() = activeProfile.providerId
    val baseUrl: String get() = activeProfile.baseUrl
    val apiKey: String get() = activeProfile.apiKey
    val modelId: String get() = activeProfile.modelId

    val isLocalEndpoint: Boolean get() = activeProfile.isLocalEndpoint
    val isConfigured: Boolean get() = activeProfile.isConfigured

    fun fallbackCandidates(excludeId: String): List<ApiProfile> {
        if (!autoFallbackOn429) return emptyList()
        return profiles.filter { it.id != excludeId && it.isConfigured }
    }
}

package com.ggtech.scultastudio.model

import java.io.File

data class StudioUiState(
    val messages: List<ChatMessage> = listOf(
        ChatMessage(
            role = MessageRole.ASSISTANT,
            text = "GG 3D Studio v2.0 तैयार है! Cloud 3D मोड में सीधा प्रॉम्प्ट या Reference Photo से गेम-रेडी .glb बनाइए (Meshy / Tripo3D / fal.ai / Colab GPU), या Sculta Local मोड में ऑफ़लाइन हथियार/प्रॉप्स बनाइए।"
        )
    ),
    val activeEngine: StudioEngine = StudioEngine.CLOUD_3D,
    val cloudProvider: Cloud3DProvider = Cloud3DProvider.CUSTOM_GPU,
    val isCloud3DConfigured: Boolean = false,
    val cloudProgress: Cloud3DProgress? = null,
    val attachedImage: AttachedReferenceImage? = null,
    val currentGlbFile: File? = null,
    val currentScriptText: String? = null,
    val previewVersion: Long = 0L,
    val isRunning: Boolean = false,
    val attemptCounter: Int = 0,
    val maxAttempts: Int = 5,
    val sessionTokens: TokenUsage = TokenUsage(),
    val lastTurnTokens: TokenUsage = TokenUsage(),
    val savedModels: List<GlbModelItem> = emptyList(),
    val profiles: List<ApiProfile> = emptyList(),
    val activeProfileId: String = "",
    val activeProfileName: String = "",
    val activeModelIdLabel: String = "",
    val activeApiMode: ApiMode = ApiMode.OPENAI_COMPAT,
    val autoFallbackOn429: Boolean = true,
    val isApiConfigured: Boolean = false,
    val hasSyncedScultaDocs: Boolean = false
)

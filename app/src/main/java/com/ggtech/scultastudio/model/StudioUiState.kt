package com.ggtech.scultastudio.model

import java.io.File

data class StudioUiState(
    val messages: List<ChatMessage> = listOf(
        ChatMessage(
            role = MessageRole.ASSISTANT,
            text = "GG 3D Studio तैयार है। यह ऐप केवल Sculta 3D इंजन से .glb मॉडल बनाने के लिए बना है (Strict MVVM + Single Tool Isolation)। बताइए क्या बनाएं?"
        )
    ),
    val currentGlbFile: File? = null,
    val currentScriptText: String? = null,
    val previewVersion: Long = 0L,
    val isRunning: Boolean = false,
    val attemptCounter: Int = 0,
    val maxAttempts: Int = 3,
    val sessionTokens: TokenUsage = TokenUsage(),
    val lastTurnTokens: TokenUsage = TokenUsage(),
    val savedModels: List<GlbModelItem> = emptyList(),
    val activeModelIdLabel: String = "",
    val isApiConfigured: Boolean = false
)

package com.ggtech.scultastudio.model

import java.io.File
import java.util.UUID

enum class MessageRole {
    USER,
    ASSISTANT,
    TOOL_STATUS,
    ERROR
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val text: String,
    val attachedScript: String? = null,
    val attachedFilename: String? = null
)

data class ToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val extraContentJson: String? = null,
    val thoughtSignature: String? = null
)

data class TokenUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0
) {
    val totalTokens: Int get() = promptTokens + completionTokens

    operator fun plus(other: TokenUsage): TokenUsage = TokenUsage(
        promptTokens = promptTokens + other.promptTokens,
        completionTokens = completionTokens + other.completionTokens
    )
}

data class AiResponse(
    val text: String?,
    val toolCalls: List<ToolCall> = emptyList(),
    val usage: TokenUsage = TokenUsage(),
    val error: String? = null,
    val httpStatusCode: Int? = null,
    val reasoningContent: String? = null,
    val usedProfileName: String? = null,
    val usedModelId: String? = null,
    val switchedFromProfileName: String? = null
)

data class GlbModelItem(
    val name: String,
    val glbFile: File,
    val scriptFile: File?,
    val sizeBytes: Long,
    val lastModified: Long
)

data class TermuxCommandResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val launchError: String? = null
) {
    val combinedOutput: String
        get() = buildString {
            if (!launchError.isNullOrBlank()) appendLine(launchError.trim())
            if (stdout.isNotBlank()) appendLine(stdout.trim())
            if (stderr.isNotBlank()) appendLine(stderr.trim())
        }.trim()
}

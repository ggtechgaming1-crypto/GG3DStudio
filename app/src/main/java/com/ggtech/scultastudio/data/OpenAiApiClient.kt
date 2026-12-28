package com.ggtech.scultastudio.data

import com.ggtech.scultastudio.model.AiResponse
import com.ggtech.scultastudio.model.AppSettings
import com.ggtech.scultastudio.model.TokenUsage
import com.ggtech.scultastudio.model.ToolCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class OpenAiApiClient {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * Strict single-tool API call:
     * Only the provided `toolsOnly` JSONArray (generate_3d_model) is sent.
     */
    suspend fun sendIsolatedTurn(
        settings: AppSettings,
        systemPrompt: String,
        messagesJson: JSONArray,
        toolsOnly: JSONArray
    ): AiResponse = withContext(Dispatchers.IO) {
        if (!settings.isConfigured) {
            return@withContext AiResponse(
                text = null,
                error = "API सेटिंग अधूरी है। Settings में जाकर Base URL, Model और API Key भरें।"
            )
        }

        val fullMessages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            for (i in 0 until messagesJson.length()) {
                put(messagesJson.getJSONObject(i))
            }
        }

        val payload = JSONObject()
            .put("model", settings.modelId)
            .put("messages", fullMessages)
            .put("temperature", settings.temperature.toDouble())
            .put("max_tokens", settings.maxTokens)

        if (toolsOnly.length() > 0) {
            payload.put("tools", toolsOnly)
            payload.put("tool_choice", "auto")
        }

        executeChatPost(settings, payload)
    }

    /** Lightweight connection check used inside Settings Diagnostics */
    suspend fun testConnection(settings: AppSettings): Result<String> =
        withContext(Dispatchers.IO) {
            if (!settings.isConfigured) {
                return@withContext Result.failure(IllegalStateException("Base URL, Model और API Key पहले भरें।"))
            }
            val payload = JSONObject()
                .put("model", settings.modelId)
                .put(
                    "messages",
                    JSONArray().put(
                        JSONObject().put("role", "user").put("content", "Reply strictly with: OK")
                    )
                )
                .put("max_tokens", 16)
                .put("temperature", 0.0)

            val resp = executeChatPost(settings, payload)
            if (resp.error != null) {
                Result.failure(IllegalStateException(resp.error))
            } else {
                val reply = resp.text?.trim().orEmpty().ifEmpty { "Connected" }
                Result.success("सफल: \"$reply\" (Tokens: ${resp.usage.totalTokens})")
            }
        }

    private fun executeChatPost(settings: AppSettings, payload: JSONObject): AiResponse {
        val url = resolveChatEndpoint(settings.baseUrl)
        val reqBuilder = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))

        if (settings.apiKey.isNotBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer ${settings.apiKey}")
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return AiResponse(
                        text = null,
                        error = "HTTP ${response.code}: ${extractApiError(rawBody)}"
                    )
                }
                parseCompletion(rawBody)
            }
        } catch (e: Exception) {
            AiResponse(
                text = null,
                error = "नेटवर्क / कनेक्शन एरर: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    private fun parseCompletion(rawBody: String): AiResponse {
        return try {
            val root = JSONObject(rawBody)
            val usageObj = root.optJSONObject("usage")
            val usage = if (usageObj != null) {
                TokenUsage(
                    promptTokens = usageObj.optInt("prompt_tokens", 0),
                    completionTokens = usageObj.optInt("completion_tokens", 0)
                )
            } else {
                TokenUsage()
            }

            val choices = root.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                return AiResponse(text = null, usage = usage, error = "API जवाब में choices खाली हैं।")
            }

            val message = choices.getJSONObject(0).optJSONObject("message")
                ?: return AiResponse(text = null, usage = usage, error = "API जवाब में message नहीं मिला।")

            val contentText = if (message.isNull("content")) {
                null
            } else {
                message.optString("content", "").takeIf { it.isNotBlank() }
            }

            val parsedCalls = mutableListOf<ToolCall>()
            val toolCallsArr = message.optJSONArray("tool_calls")
            if (toolCallsArr != null) {
                for (i in 0 until toolCallsArr.length()) {
                    val callObj = toolCallsArr.optJSONObject(i) ?: continue
                    val fnObj = callObj.optJSONObject("function") ?: continue
                    val name = fnObj.optString("name", "").trim()
                    if (name.isEmpty()) continue

                    val callId = callObj.optString("id", "").ifBlank {
                        "call_${i}_${System.currentTimeMillis()}"
                    }

                    // Handle both JSON string and object arguments from OpenAI-compatible servers
                    val rawArgs = fnObj.opt("arguments")
                    val argsStr = when (rawArgs) {
                        is JSONObject -> rawArgs.toString()
                        is String -> rawArgs.ifBlank { "{}" }
                        else -> "{}"
                    }

                    parsedCalls.add(
                        ToolCall(id = callId, name = name, argumentsJson = argsStr)
                    )
                }
            }

            AiResponse(
                text = contentText,
                toolCalls = parsedCalls,
                usage = usage
            )
        } catch (e: Exception) {
            AiResponse(
                text = null,
                error = "JSON पार्स एरर: ${e.message}"
            )
        }
    }

    private fun extractApiError(body: String): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return "Empty error response"
        return try {
            val json = JSONObject(trimmed)
            val errObj = json.optJSONObject("error")
            val msg = errObj?.optString("message", "")
            if (!msg.isNullOrBlank()) msg.take(320) else trimmed.take(320)
        } catch (_: Exception) {
            trimmed.take(320)
        }
    }

    companion object {
        fun resolveChatEndpoint(rawBaseUrl: String): String {
            val clean = rawBaseUrl.trim().trimEnd('/')
            return if (clean.endsWith("/chat/completions")) {
                clean
            } else {
                "$clean/chat/completions"
            }
        }
    }
}

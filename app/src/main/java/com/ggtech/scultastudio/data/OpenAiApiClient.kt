package com.ggtech.scultastudio.data

import com.ggtech.scultastudio.model.AiResponse
import com.ggtech.scultastudio.model.ApiMode
import com.ggtech.scultastudio.model.ApiProfile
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

    suspend fun sendIsolatedTurn(
        profile: ApiProfile,
        defaultTemperature: Float,
        defaultMaxTokens: Int,
        systemPrompt: String,
        messagesJson: JSONArray,
        toolsOnly: JSONArray
    ): AiResponse = withContext(Dispatchers.IO) {
        if (!profile.isConfigured) {
            return@withContext AiResponse(
                text = null,
                error = "API profile '${profile.name}' अधूरा है। Settings में Base URL, Model और API Key भरें।"
            )
        }

        val temp = profile.temperature ?: defaultTemperature
        val maxTok = profile.maxTokens ?: defaultMaxTokens

        val resp = when (profile.apiMode) {
            ApiMode.GEMINI_NATIVE -> executeGeminiNativeTurn(
                profile = profile,
                temperature = temp,
                maxTokens = maxTok,
                systemPrompt = systemPrompt,
                messagesJson = messagesJson,
                toolsOnly = toolsOnly
            )
            ApiMode.OPENAI_COMPAT -> executeOpenAiTurn(
                profile = profile,
                temperature = temp,
                maxTokens = maxTok,
                systemPrompt = systemPrompt,
                messagesJson = messagesJson,
                toolsOnly = toolsOnly
            )
        }

        resp.copy(usedProfileName = profile.name, usedModelId = profile.modelId)
    }

    suspend fun testConnection(
        profile: ApiProfile,
        defaultTemperature: Float = 0.0f
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!profile.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Base URL, Model और API Key पहले भरें।")
            )
        }
        val messages = JSONArray().put(
            JSONObject().put("role", "user").put("content", "Reply strictly with: OK")
        )
        val resp = sendIsolatedTurn(
            profile = profile,
            defaultTemperature = defaultTemperature,
            defaultMaxTokens = 32,
            systemPrompt = "Be concise.",
            messagesJson = messages,
            toolsOnly = JSONArray()
        )
        if (resp.error != null) {
            Result.failure(IllegalStateException(resp.error))
        } else {
            val reply = resp.text?.trim().orEmpty().ifEmpty { "Connected" }
            Result.success("सफल (${profile.name} / ${profile.modelId}): \"$reply\" (Tokens: ${resp.usage.totalTokens})")
        }
    }

    suspend fun fetchAvailableModels(profile: ApiProfile): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val base = ApiBackupCodec.normalizeEndpointToBaseUrl(profile.baseUrl)
            if (base.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Base URL खाली है।"))
            }
            if (!profile.isLocalEndpoint && profile.apiKey.isBlank()) {
                return@withContext Result.failure(IllegalStateException("API Key खाली है।"))
            }

            val reqBuilder = if (profile.apiMode == ApiMode.GEMINI_NATIVE) {
                val root = base.removeSuffix("/openai").trimEnd('/')
                Request.Builder()
                    .url("$root/models")
                    .addHeader("x-goog-api-key", profile.apiKey)
                    .get()
            } else {
                Request.Builder()
                    .url("$base/models")
                    .apply {
                        if (profile.apiKey.isNotBlank()) {
                            addHeader("Authorization", "Bearer ${profile.apiKey}")
                        }
                    }
                    .get()
            }

            for ((k, v) in profile.extraHeaders) {
                if (k.isNotBlank() && v.isNotBlank()) reqBuilder.addHeader(k, v)
            }

            try {
                client.newCall(reqBuilder.build()).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException("HTTP ${response.code}: ${extractApiError(rawBody)}")
                        )
                    }
                    val root = JSONObject(rawBody)
                    val found = mutableListOf<String>()

                    if (profile.apiMode == ApiMode.GEMINI_NATIVE) {
                        val arr = root.optJSONArray("models") ?: JSONArray()
                        for (i in 0 until arr.length()) {
                            val m = arr.optJSONObject(i) ?: continue
                            val methods = m.optJSONArray("supportedGenerationMethods")
                            val supportsGen = if (methods == null) true else {
                                (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                            }
                            if (supportsGen) {
                                val id = ApiBackupCodec.normalizeModelId(m.optString("name", ""))
                                if (id.isNotBlank()) found.add(id)
                            }
                        }
                    } else {
                        val arr = root.optJSONArray("data") ?: JSONArray()
                        for (i in 0 until arr.length()) {
                            val m = arr.optJSONObject(i) ?: continue
                            val id = m.optString("id", "").trim()
                            if (id.isNotBlank()) found.add(id)
                        }
                    }

                    val sorted = found.distinct().sorted()
                    if (sorted.isEmpty()) {
                        Result.failure(IllegalStateException("Endpoint से कोई model ID नहीं मिला।"))
                    } else {
                        Result.success(sorted)
                    }
                }
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException("Models fetch एरर: ${e.message ?: e.javaClass.simpleName}")
                )
            }
        }

    private fun executeOpenAiTurn(
        profile: ApiProfile,
        temperature: Float,
        maxTokens: Int,
        systemPrompt: String,
        messagesJson: JSONArray,
        toolsOnly: JSONArray
    ): AiResponse {
        val isDeepSeek = profile.baseUrl.contains("deepseek", ignoreCase = true) ||
            profile.providerId.equals("deepseek", ignoreCase = true)
        val isGeminiOpenAi = profile.baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)

        val fullMessages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            for (i in 0 until messagesJson.length()) {
                val orig = messagesJson.getJSONObject(i)
                put(sanitizeMessageForOpenAi(orig, keepReasoning = isDeepSeek, keepExtraContent = isGeminiOpenAi))
            }
        }

        val payload = JSONObject()
            .put("model", ApiBackupCodec.normalizeModelId(profile.modelId))
            .put("messages", fullMessages)
            .put("temperature", temperature.toDouble())
            .put("max_tokens", maxTokens)

        if (toolsOnly.length() > 0) {
            payload.put("tools", toolsOnly)
            payload.put("tool_choice", "auto")
        }

        val url = resolveChatEndpoint(profile.baseUrl)
        val reqBuilder = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))

        if (profile.apiKey.isNotBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer ${profile.apiKey}")
        }
        for ((k, v) in profile.extraHeaders) {
            if (k.isNotBlank() && v.isNotBlank()) reqBuilder.addHeader(k, v)
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return AiResponse(
                        text = null,
                        error = "HTTP ${response.code}: ${extractApiError(rawBody)}",
                        httpStatusCode = response.code
                    )
                }
                parseOpenAiCompletion(rawBody)
            }
        } catch (e: Exception) {
            AiResponse(
                text = null,
                error = "नेटवर्क / कनेक्शन एरर: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    private fun sanitizeMessageForOpenAi(
        src: JSONObject,
        keepReasoning: Boolean,
        keepExtraContent: Boolean
    ): JSONObject {
        val copy = JSONObject(src.toString())
        if (!keepReasoning) copy.remove("reasoning_content")
        val toolCalls = copy.optJSONArray("tool_calls")
        if (toolCalls != null) {
            for (i in 0 until toolCalls.length()) {
                val tc = toolCalls.optJSONObject(i) ?: continue
                tc.remove("_thought_signature")
                if (!keepExtraContent) tc.remove("extra_content")
            }
        }
        return copy
    }

    private fun parseOpenAiCompletion(rawBody: String): AiResponse {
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

            val reasoningContent = if (message.isNull("reasoning_content")) {
                null
            } else {
                message.optString("reasoning_content", "").takeIf { it.isNotBlank() }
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
                    val rawArgs = fnObj.opt("arguments")
                    val argsStr = when (rawArgs) {
                        is JSONObject -> rawArgs.toString()
                        is String -> rawArgs.ifBlank { "{}" }
                        else -> "{}"
                    }

                    val extraObj = callObj.optJSONObject("extra_content")
                    val extraSig = extraObj?.optJSONObject("google")?.optString("thought_signature", "")
                        ?.takeIf { it.isNotBlank() }

                    parsedCalls.add(
                        ToolCall(
                            id = callId,
                            name = name,
                            argumentsJson = argsStr,
                            extraContentJson = extraObj?.toString(),
                            thoughtSignature = extraSig
                        )
                    )
                }
            }

            AiResponse(
                text = contentText,
                toolCalls = parsedCalls,
                usage = usage,
                reasoningContent = reasoningContent
            )
        } catch (e: Exception) {
            AiResponse(text = null, error = "JSON पार्स एरर: ${e.message}")
        }
    }

    private fun executeGeminiNativeTurn(
        profile: ApiProfile,
        temperature: Float,
        maxTokens: Int,
        systemPrompt: String,
        messagesJson: JSONArray,
        toolsOnly: JSONArray
    ): AiResponse {
        val rootBase = ApiBackupCodec.normalizeEndpointToBaseUrl(profile.baseUrl)
            .removeSuffix("/openai")
            .trimEnd('/')
        val modelName = ApiBackupCodec.normalizeModelId(profile.modelId)
        val url = "$rootBase/models/$modelName:generateContent"

        val contents = JSONArray()
        var pendingToolParts = JSONArray()

        fun flushToolParts() {
            if (pendingToolParts.length() > 0) {
                contents.put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", pendingToolParts)
                )
                pendingToolParts = JSONArray()
            }
        }

        for (i in 0 until messagesJson.length()) {
            val msg = messagesJson.getJSONObject(i)
            val role = msg.optString("role", "")

            if (role == "tool") {
                val fnName = msg.optString("name", ScultaTool.TOOL_NAME).ifBlank { ScultaTool.TOOL_NAME }
                val rawContent = msg.optString("content", "{}")
                val respObj = try {
                    JSONObject(rawContent)
                } catch (_: Exception) {
                    JSONObject().put("result", rawContent)
                }
                pendingToolParts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject()
                            .put("name", fnName)
                            .put("response", respObj)
                    )
                )
                continue
            }

            flushToolParts()

            when (role) {
                "user" -> {
                    val text = msg.optString("content", "")
                    if (text.isNotBlank()) {
                        contents.put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", text)))
                        )
                    }
                }
                "assistant" -> {
                    val parts = JSONArray()
                    val text = if (msg.isNull("content")) "" else msg.optString("content", "")
                    if (text.isNotBlank() && !text.equals("null", ignoreCase = true)) {
                        parts.put(JSONObject().put("text", text))
                    }
                    val calls = msg.optJSONArray("tool_calls")
                    if (calls != null) {
                        for (j in 0 until calls.length()) {
                            val tc = calls.optJSONObject(j) ?: continue
                            val fn = tc.optJSONObject("function") ?: continue
                            val fnName = fn.optString("name", "")
                            if (fnName.isBlank()) continue
                            val argsObj = try {
                                JSONObject(fn.optString("arguments", "{}"))
                            } catch (_: Exception) {
                                JSONObject()
                            }
                            val partObj = JSONObject().put(
                                "functionCall",
                                JSONObject()
                                    .put("name", fnName)
                                    .put("args", argsObj)
                            )
                            val sig = tc.optString("_thought_signature", "").takeIf { it.isNotBlank() }
                                ?: tc.optJSONObject("extra_content")
                                    ?.optJSONObject("google")
                                    ?.optString("thought_signature", "")
                                    ?.takeIf { it.isNotBlank() }
                            if (sig != null) partObj.put("thoughtSignature", sig)
                            parts.put(partObj)
                        }
                    }
                    if (parts.length() > 0) {
                        contents.put(JSONObject().put("role", "model").put("parts", parts))
                    }
                }
            }
        }
        flushToolParts()

        val payload = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
            .put("contents", contents)
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", temperature.toDouble())
                    .put("maxOutputTokens", maxTokens)
            )

        if (toolsOnly.length() > 0) {
            val decls = JSONArray()
            for (i in 0 until toolsOnly.length()) {
                val fn = toolsOnly.optJSONObject(i)?.optJSONObject("function") ?: continue
                val d = JSONObject()
                    .put("name", fn.optString("name"))
                    .put("description", fn.optString("description"))
                fn.optJSONObject("parameters")?.let { d.put("parameters", it) }
                decls.put(d)
            }
            if (decls.length() > 0) {
                payload.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", decls)))
            }
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .addHeader("x-goog-api-key", profile.apiKey)
            .post(payload.toString().toRequestBody(jsonMediaType))

        for ((k, v) in profile.extraHeaders) {
            if (k.isNotBlank() && v.isNotBlank()) reqBuilder.addHeader(k, v)
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return AiResponse(
                        text = null,
                        error = "HTTP ${response.code}: ${extractApiError(rawBody)}",
                        httpStatusCode = response.code
                    )
                }
                parseGeminiNativeResponse(rawBody)
            }
        } catch (e: Exception) {
            AiResponse(
                text = null,
                error = "नेटवर्क / कनेक्शन एरर: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    private fun parseGeminiNativeResponse(rawBody: String): AiResponse {
        return try {
            val root = JSONObject(rawBody)
            val usageMeta = root.optJSONObject("usageMetadata")
            val usage = if (usageMeta != null) {
                TokenUsage(
                    promptTokens = usageMeta.optInt("promptTokenCount", 0),
                    completionTokens = usageMeta.optInt("candidatesTokenCount", 0)
                )
            } else {
                TokenUsage()
            }

            val candidates = root.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                return AiResponse(text = null, usage = usage, error = "Gemini जवाब में candidates खाली हैं।")
            }

            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")
                ?.optJSONArray("parts")
                ?: JSONArray()

            val textBuf = StringBuilder()
            val calls = mutableListOf<ToolCall>()

            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue

                val text = if (p.isNull("text")) "" else p.optString("text", "")
                if (text.isNotBlank()) {
                    if (textBuf.isNotEmpty()) textBuf.append("\n")
                    textBuf.append(text)
                }

                val fc = p.optJSONObject("functionCall")
                if (fc != null) {
                    val name = fc.optString("name", "").trim()
                    if (name.isEmpty()) continue
                    val argsObj = fc.optJSONObject("args") ?: JSONObject()
                    val sig = p.optString("thoughtSignature", "").takeIf { it.isNotBlank() }
                    val extraContent = if (sig != null) {
                        JSONObject().put("google", JSONObject().put("thought_signature", sig)).toString()
                    } else null

                    calls.add(
                        ToolCall(
                            id = "gemini_${i}_${System.currentTimeMillis()}",
                            name = name,
                            argumentsJson = argsObj.toString(),
                            extraContentJson = extraContent,
                            thoughtSignature = sig
                        )
                    )
                }
            }

            AiResponse(
                text = textBuf.toString().takeIf { it.isNotBlank() },
                toolCalls = calls,
                usage = usage
            )
        } catch (e: Exception) {
            AiResponse(text = null, error = "Gemini JSON पार्स एरर: ${e.message}")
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
            val clean = ApiBackupCodec.normalizeEndpointToBaseUrl(rawBaseUrl)
            return "$clean/chat/completions"
        }
    }
}

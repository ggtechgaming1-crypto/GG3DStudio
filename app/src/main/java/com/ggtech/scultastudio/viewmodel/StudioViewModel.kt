package com.ggtech.scultastudio.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ggtech.scultastudio.data.ScultaTool
import com.ggtech.scultastudio.data.StudioRepository
import com.ggtech.scultastudio.model.AiResponse
import com.ggtech.scultastudio.model.ChatMessage
import com.ggtech.scultastudio.model.GlbModelItem
import com.ggtech.scultastudio.model.MessageRole
import com.ggtech.scultastudio.model.StudioUiState
import com.ggtech.scultastudio.model.TokenUsage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class StudioViewModel(
    private val repository: StudioRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val apiHistory = mutableListOf<JSONObject>()
    private var activeJob: Job? = null
    private var attemptedAutoDocsSync = false

    init {
        viewModelScope.launch {
            repository.settingsFlow.collect { cfg ->
                val active = cfg.activeProfile
                _uiState.update {
                    it.copy(
                        maxAttempts = cfg.maxAutoAttempts,
                        profiles = cfg.profiles,
                        activeProfileId = active.id,
                        activeProfileName = active.name,
                        activeModelIdLabel = active.modelId,
                        activeApiMode = active.apiMode,
                        autoFallbackOn429 = cfg.autoFallbackOn429,
                        isApiConfigured = active.isConfigured,
                        hasSyncedScultaDocs = cfg.cachedScultaDocs.isNotBlank()
                    )
                }
            }
        }
        refreshSavedModels()
        autoSyncScultaDocsIfNeeded()
    }

    private fun autoSyncScultaDocsIfNeeded() {
        if (attemptedAutoDocsSync) return
        val cfg = repository.settingsRepository.current
        if (cfg.cachedScultaDocs.isNotBlank()) return
        if (!repository.termuxBridge.isTermuxInstalled() || !repository.termuxBridge.hasRunCommandPermission()) return

        attemptedAutoDocsSync = true
        viewModelScope.launch {
            val res = repository.syncScultaDocs()
            res.onSuccess { docs ->
                appendUiMessage(
                    MessageRole.TOOL_STATUS,
                    "Sculta Syntax Reference Termux से ऑटो-सिंक हो गया (${docs.length} chars)।"
                )
            }
        }
    }

    fun switchActiveProfile(profileId: String) {
        if (_uiState.value.isRunning) return
        val target = _uiState.value.profiles.firstOrNull { it.id == profileId } ?: return
        repository.settingsRepository.setActiveProfile(profileId)
        appendUiMessage(
            MessageRole.TOOL_STATUS,
            "Active API switched -> ${target.name} (${target.modelId})"
        )
    }

    fun refreshSavedModels() {
        viewModelScope.launch {
            val models = repository.listModels()
            _uiState.update { it.copy(savedModels = models) }
        }
    }

    fun selectModel(item: GlbModelItem) {
        viewModelScope.launch {
            val script = repository.readScriptText(item)
            _uiState.update {
                it.copy(
                    currentGlbFile = item.glbFile,
                    currentScriptText = script,
                    previewVersion = System.currentTimeMillis()
                )
            }
            appendUiMessage(
                MessageRole.TOOL_STATUS,
                "प्रीव्यू में लोड किया गया: ${item.name} (${formatKb(item.sizeBytes)})"
            )
        }
    }

    fun deleteModel(item: GlbModelItem) {
        viewModelScope.launch {
            val deleted = repository.deleteModel(item)
            if (deleted) {
                val isCurrent = _uiState.value.currentGlbFile?.absolutePath == item.glbFile.absolutePath
                _uiState.update {
                    it.copy(
                        currentGlbFile = if (isCurrent) null else it.currentGlbFile,
                        currentScriptText = if (isCurrent) null else it.currentScriptText,
                        previewVersion = if (isCurrent) 0L else it.previewVersion
                    )
                }
                refreshSavedModels()
            }
        }
    }

    fun startNewChat() {
        if (_uiState.value.isRunning) cancelRun()
        apiHistory.clear()
        _uiState.update {
            it.copy(
                messages = listOf(
                    ChatMessage(
                        role = MessageRole.ASSISTANT,
                        text = "नई चैट शुरू हुई। आपके पुराने .glb मॉडल्स सुरक्षित हैं (Models बटन से कभी भी खोल सकते हैं)।"
                    )
                ),
                lastTurnTokens = TokenUsage(),
                sessionTokens = TokenUsage(),
                attemptCounter = 0
            )
        }
    }

    fun sendPrompt(rawText: String) {
        val prompt = rawText.trim()
        if (prompt.isEmpty() || _uiState.value.isRunning) return

        val cfg = repository.settingsRepository.current
        if (!cfg.isConfigured) {
            appendUiMessage(
                MessageRole.ERROR,
                "पहले ऊपर Settings में जाकर API Key/Profile सेट करें या GG Code का JSON import करें।"
            )
            return
        }

        appendUiMessage(MessageRole.USER, prompt)
        apiHistory.add(JSONObject().put("role", "user").put("content", prompt))
        trimApiHistorySafely(cfg.historyWindowSize)

        activeJob = viewModelScope.launch {
            runIsolatedAgentLoop()
        }
    }

    fun cancelRun() {
        activeJob?.cancel()
        activeJob = null
        _uiState.update { it.copy(isRunning = false, attemptCounter = 0) }
        appendUiMessage(MessageRole.ERROR, "रन यूज़र द्वारा रोक दिया गया।")
    }

    suspend fun exportCurrentGlb(context: Context, destinationUri: Uri): Result<String> {
        val file = _uiState.value.currentGlbFile
            ?: return Result.failure(IllegalStateException("Export के लिए अभी कोई .glb मॉडल लोड नहीं है।"))
        return repository.exportGlbToUri(context, file, destinationUri)
    }

    private suspend fun runIsolatedAgentLoop() {
        val cfg = repository.settingsRepository.current
        val maxAttempts = cfg.maxAutoAttempts
        var toolAttempts = 0
        var lastFailedHash: String? = null

        _uiState.update { it.copy(isRunning = true, attemptCounter = 0, maxAttempts = maxAttempts) }

        try {
            // If docs haven't been synced yet, sync once right before the first AI call so AI knows exact Sculta syntax
            if (cfg.cachedScultaDocs.isBlank() &&
                repository.termuxBridge.isTermuxInstalled() &&
                repository.termuxBridge.hasRunCommandPermission()
            ) {
                appendUiMessage(MessageRole.TOOL_STATUS, "Termux से Sculta Syntax Reference लोड हो रहा है...")
                val syncRes = repository.syncScultaDocs()
                syncRes.onSuccess { docs ->
                    appendUiMessage(
                        MessageRole.TOOL_STATUS,
                        "Sculta Docs सिंक हो गया (${docs.length} chars)।"
                    )
                }
            }

            for (round in 0..(maxAttempts + 1)) {
                val aiResponse = repository.requestAiTurn(buildMessagesPayload())

                if (!aiResponse.switchedFromProfileName.isNullOrBlank()) {
                    appendUiMessage(
                        MessageRole.TOOL_STATUS,
                        "429 Rate Limit (${aiResponse.switchedFromProfileName}) -> Auto-switched to ${aiResponse.usedProfileName} (${aiResponse.usedModelId})"
                    )
                }

                if (aiResponse.usage.totalTokens > 0) {
                    _uiState.update {
                        it.copy(
                            lastTurnTokens = aiResponse.usage,
                            sessionTokens = it.sessionTokens + aiResponse.usage
                        )
                    }
                }

                if (aiResponse.error != null) {
                    appendUiMessage(MessageRole.ERROR, "API एरर: ${aiResponse.error}")
                    break
                }

                if (aiResponse.toolCalls.isEmpty()) {
                    val reply = aiResponse.text?.trim().orEmpty()
                    if (reply.isNotEmpty()) {
                        apiHistory.add(JSONObject().put("role", "assistant").put("content", reply))
                        appendUiMessage(MessageRole.ASSISTANT, reply)
                    }
                    break
                }

                apiHistory.add(buildAssistantToolCallsJson(aiResponse))
                var stopLoop = false

                for (call in aiResponse.toolCalls) {
                    if (call.name != ScultaTool.TOOL_NAME) {
                        val blocked = JSONObject()
                            .put("status", "error")
                            .put(
                                "message",
                                "TOOL_BLOCKED: '${call.name}' is disabled in GG 3D Studio. Use only '${ScultaTool.TOOL_NAME}'."
                            )
                            .toString()
                        apiHistory.add(buildToolResultJson(call.id, call.name, blocked))
                        appendUiMessage(
                            MessageRole.ERROR,
                            "अनधिकृत टूल '${call.name}' ब्लॉक किया गया।"
                        )
                        continue
                    }

                    toolAttempts++
                    _uiState.update { it.copy(attemptCounter = toolAttempts) }

                    if (toolAttempts > maxAttempts) {
                        appendUiMessage(
                            MessageRole.ERROR,
                            "अधिकतम सीमा ($maxAttempts कोशिश) पूरी हुई। टोकन बचाने के लिए लूप रोक दिया गया।"
                        )
                        stopLoop = true
                        break
                    }

                    appendUiMessage(
                        MessageRole.TOOL_STATUS,
                        "Sculta मॉडल बन रहा है... (कोशिश $toolAttempts/$maxAttempts)"
                    )

                    val result = repository.executeScultaTool(call.argumentsJson)
                    apiHistory.add(buildToolResultJson(call.id, call.name, result.jsonForAi))

                    if (result.success && result.glbFile != null) {
                        _uiState.update {
                            it.copy(
                                currentGlbFile = result.glbFile,
                                currentScriptText = result.scriptText,
                                previewVersion = System.currentTimeMillis()
                            )
                        }
                        appendUiMessage(
                            role = MessageRole.TOOL_STATUS,
                            text = "GLB तैयार: ${result.glbFile.name} (${formatKb(result.glbFile.length())})",
                            attachedScript = result.scriptText,
                            attachedFilename = result.glbFile.name
                        )
                        refreshSavedModels()
                        lastFailedHash = null
                    } else {
                        val errMsg = result.errorMessage ?: "अज्ञात Sculta एरर"
                        appendUiMessage(
                            role = MessageRole.ERROR,
                            text = "कोशिश $toolAttempts फेल: ${errMsg.take(600)}",
                            attachedScript = result.scriptText.ifBlank { null },
                            attachedFilename = result.filename.ifBlank { null }
                        )

                        if (result.scriptHash.isNotEmpty() && result.scriptHash == lastFailedHash) {
                            appendUiMessage(
                                MessageRole.ERROR,
                                "AI ने वही फेल स्क्रिप्ट दोहराई, इसलिए लूप तुरंत रोक दिया गया।"
                            )
                            stopLoop = true
                            break
                        }
                        lastFailedHash = result.scriptHash

                        if (toolAttempts >= maxAttempts) {
                            appendUiMessage(
                                MessageRole.ERROR,
                                "$maxAttempts कोशिशों के बाद भी मॉडल नहीं बना। Settings में 'Sync Sculta Docs' दबाएँ या प्रॉम्प्ट सरल लिखें।"
                            )
                            stopLoop = true
                            break
                        }
                    }
                }

                if (stopLoop) break
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            appendUiMessage(MessageRole.ERROR, "अनपेक्षित एरर: ${e.message}")
        } finally {
            trimApiHistorySafely(cfg.historyWindowSize)
            _uiState.update { it.copy(isRunning = false, attemptCounter = 0) }
        }
    }

    private fun buildMessagesPayload(): JSONArray = JSONArray().apply {
        for (item in apiHistory) put(item)
    }

    private fun buildAssistantToolCallsJson(response: AiResponse): JSONObject {
        val callsArray = JSONArray()
        for (call in response.toolCalls) {
            val obj = JSONObject()
                .put("id", call.id)
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", call.name)
                        .put("arguments", call.argumentsJson)
                )
            if (!call.extraContentJson.isNullOrBlank()) {
                try {
                    obj.put("extra_content", JSONObject(call.extraContentJson))
                } catch (_: Exception) { }
            }
            if (!call.thoughtSignature.isNullOrBlank()) {
                obj.put("_thought_signature", call.thoughtSignature)
            }
            callsArray.put(obj)
        }
        val msg = JSONObject()
            .put("role", "assistant")
            .put("content", response.text ?: "")
            .put("tool_calls", callsArray)
        if (!response.reasoningContent.isNullOrBlank()) {
            msg.put("reasoning_content", response.reasoningContent)
        }
        return msg
    }

    private fun buildToolResultJson(callId: String, name: String, content: String): JSONObject =
        JSONObject()
            .put("role", "tool")
            .put("tool_call_id", callId)
            .put("name", name)
            .put("content", content)

    private fun trimApiHistorySafely(maxMessages: Int) {
        if (apiHistory.size <= maxMessages) return
        var cut = apiHistory.size - maxMessages
        while (cut < apiHistory.size && apiHistory[cut].optString("role") != "user") {
            cut++
        }
        if (cut in 1 until apiHistory.size) {
            val kept = apiHistory.subList(cut, apiHistory.size).toList()
            apiHistory.clear()
            apiHistory.addAll(kept)
        }
    }

    private fun appendUiMessage(
        role: MessageRole,
        text: String,
        attachedScript: String? = null,
        attachedFilename: String? = null
    ) {
        _uiState.update {
            it.copy(
                messages = it.messages + ChatMessage(
                    role = role,
                    text = text,
                    attachedScript = attachedScript,
                    attachedFilename = attachedFilename
                )
            )
        }
    }

    private fun formatKb(bytes: Long): String = "${(bytes / 1024L).coerceAtLeast(1L)} KB"

    class Factory(private val repository: StudioRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StudioViewModel(repository) as T
        }
    }
}

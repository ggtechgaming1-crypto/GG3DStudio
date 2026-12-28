package com.ggtech.scultastudio.data

import android.content.Context
import android.net.Uri
import com.ggtech.scultastudio.model.AiResponse
import com.ggtech.scultastudio.model.ApiProfile
import com.ggtech.scultastudio.model.AppSettings
import com.ggtech.scultastudio.model.GlbModelItem
import com.ggtech.scultastudio.model.TermuxCommandResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileInputStream

class StudioRepository(
    val settingsRepository: SettingsRepository,
    private val apiClient: OpenAiApiClient,
    val termuxBridge: TermuxBridge
) {
    val settingsFlow: StateFlow<AppSettings> = settingsRepository.settings

    suspend fun requestAiTurn(messagesJson: JSONArray): AiResponse {
        val cfg = settingsRepository.current
        val primary = cfg.activeProfile
        val systemPrompt = ScultaTool.buildSystemPrompt(
            cachedScultaDocs = cfg.cachedScultaDocs,
            extraSyntaxNotes = cfg.extraSyntaxNotes
        )
        val toolsOnly = ScultaTool.toolsArrayOnly()

        val firstResp = apiClient.sendIsolatedTurn(
            profile = primary,
            defaultTemperature = cfg.temperature,
            defaultMaxTokens = cfg.maxTokens,
            systemPrompt = systemPrompt,
            messagesJson = messagesJson,
            toolsOnly = toolsOnly
        )

        if (firstResp.httpStatusCode == 429 && cfg.autoFallbackOn429) {
            val fallbacks = cfg.fallbackCandidates(excludeId = primary.id)
            var lastResp: AiResponse = firstResp
            for (alt in fallbacks) {
                val altResp = apiClient.sendIsolatedTurn(
                    profile = alt,
                    defaultTemperature = cfg.temperature,
                    defaultMaxTokens = cfg.maxTokens,
                    systemPrompt = systemPrompt,
                    messagesJson = messagesJson,
                    toolsOnly = toolsOnly
                )
                if (altResp.error == null) {
                    return altResp.copy(switchedFromProfileName = primary.name)
                }
                lastResp = altResp.copy(switchedFromProfileName = primary.name)
            }
            return lastResp
        }

        return firstResp
    }

    suspend fun syncScultaDocs(): Result<String> {
        val res = termuxBridge.extractScultaDocs()
        res.onSuccess { docs ->
            settingsRepository.saveCachedScultaDocs(docs)
        }
        return res
    }

    suspend fun executeScultaTool(rawArgsJson: String): ScultaToolResult =
        ScultaTool.execute(
            rawArgsJson = rawArgsJson,
            settings = settingsRepository.current,
            termuxBridge = termuxBridge
        )

    suspend fun listModels(): List<GlbModelItem> = withContext(Dispatchers.IO) {
        ScultaTool.listSavedModels(settingsRepository.current.workspacePath)
    }

    suspend fun deleteModel(item: GlbModelItem): Boolean = withContext(Dispatchers.IO) {
        val glbDeleted = if (item.glbFile.exists()) item.glbFile.delete() else true
        item.scriptFile?.let { if (it.exists()) it.delete() }
        glbDeleted
    }

    suspend fun readScriptText(item: GlbModelItem): String? = withContext(Dispatchers.IO) {
        try {
            item.scriptFile?.takeIf { it.exists() }?.readText(Charsets.UTF_8)
        } catch (_: Exception) { null }
    }

    suspend fun exportGlbToUri(
        context: Context,
        sourceGlb: File,
        destinationUri: Uri
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!sourceGlb.exists()) {
            return@withContext Result.failure(IllegalStateException("मॉडल फाइल डिस्क पर नहीं मिली।"))
        }
        try {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                FileInputStream(sourceGlb).use { input -> input.copyTo(out) }
            } ?: return@withContext Result.failure(
                IllegalStateException("चुने गए फोल्डर में लिखने की अनुमति नहीं मिली।")
            )
            Result.success(sourceGlb.name)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportTextToUri(
        context: Context,
        content: String,
        destinationUri: Uri
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: return@withContext Result.failure(
                IllegalStateException("फाइल में लिखने की अनुमति नहीं मिली।")
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun readTextFromUri(
        context: Context,
        sourceUri: Uri
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val text = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: return@withContext Result.failure(
                IllegalStateException("फाइल पढ़ने की अनुमति नहीं मिली।")
            )
            Result.success(text)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testProfile(profile: ApiProfile): Result<String> =
        apiClient.testConnection(profile, settingsRepository.current.temperature)

    suspend fun fetchModels(profile: ApiProfile): Result<List<String>> =
        apiClient.fetchAvailableModels(profile)

    suspend fun testTermux(): TermuxCommandResult = termuxBridge.runDiagnostics()
}

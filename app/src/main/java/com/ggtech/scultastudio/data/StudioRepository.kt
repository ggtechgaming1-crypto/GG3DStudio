package com.ggtech.scultastudio.data

import android.content.Context
import android.net.Uri
import com.ggtech.scultastudio.model.AiResponse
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

    suspend fun requestAiTurn(
        messagesJson: JSONArray
    ): AiResponse {
        val cfg = settingsRepository.current
        return apiClient.sendIsolatedTurn(
            settings = cfg,
            systemPrompt = ScultaTool.buildSystemPrompt(cfg.extraSyntaxNotes),
            messagesJson = messagesJson,
            toolsOnly = ScultaTool.toolsArrayOnly()
        )
    }

    suspend fun executeScultaTool(rawArgsJson: String): ScultaToolResult {
        return ScultaTool.execute(
            rawArgsJson = rawArgsJson,
            settings = settingsRepository.current,
            termuxBridge = termuxBridge
        )
    }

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
        } catch (_: Exception) {
            null
        }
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
                FileInputStream(sourceGlb).use { input ->
                    input.copyTo(out)
                }
            } ?: return@withContext Result.failure(
                IllegalStateException("चुने गए फोल्डर में लिखने की अनुमति नहीं मिली।")
            )
            Result.success(sourceGlb.name)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testApi(settings: AppSettings): Result<String> = apiClient.testConnection(settings)

    suspend fun testTermux(): TermuxCommandResult = termuxBridge.runDiagnostics()
}

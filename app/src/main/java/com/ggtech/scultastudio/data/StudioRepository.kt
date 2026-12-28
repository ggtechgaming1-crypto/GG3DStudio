package com.ggtech.scultastudio.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ggtech.scultastudio.model.AiResponse
import com.ggtech.scultastudio.model.ApiProfile
import com.ggtech.scultastudio.model.AppSettings
import com.ggtech.scultastudio.model.AttachedReferenceImage
import com.ggtech.scultastudio.model.Cloud3DConfig
import com.ggtech.scultastudio.model.Cloud3DProgress
import com.ggtech.scultastudio.model.GlbModelItem
import com.ggtech.scultastudio.model.TermuxCommandResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream

class StudioRepository(
    val settingsRepository: SettingsRepository,
    private val apiClient: OpenAiApiClient,
    val cloud3DClient: Cloud3DClient,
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

    /**
     * Converts Hindi/Hinglish/brief prompts into clean, game-ready English 3D prompts
     * using the user's configured Chat API profile (if enabled and configured).
     */
    suspend fun enhancePromptForCloud3D(rawPrompt: String): String {
        val cfg = settingsRepository.current
        if (!cfg.cloud3D.autoEnhanceHindiPrompt || !cfg.activeProfile.isConfigured || rawPrompt.isBlank()) {
            return rawPrompt
        }
        val sys = """
You optimize 3D asset prompts for Meshy/Tripo Text-to-3D.
Convert the user's Hindi/Hinglish/English request into ONE concise English 3D prompt (max 380 chars).
Rules:
- Keep all design details, colors, armor/weapon/prop features.
- For game characters, include "full body, symmetrical A-pose, game-ready topology, PBR textures".
- For weapons/props, include "isolated object, clean topology, PBR textures".
- Output ONLY the final English prompt text, no quotes, no markdown, no explanation.
""".trimIndent()
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", rawPrompt))
        val resp = apiClient.sendIsolatedTurn(
            profile = cfg.activeProfile,
            defaultTemperature = 0.2f,
            defaultMaxTokens = 180,
            systemPrompt = sys,
            messagesJson = msgs,
            toolsOnly = JSONArray()
        )
        return resp.text?.trim()?.take(480)?.ifBlank { rawPrompt } ?: rawPrompt
    }

    suspend fun generateCloud3D(
        prompt: String,
        referenceImage: AttachedReferenceImage?,
        suggestedFilename: String,
        onProgress: (Cloud3DProgress) -> Unit
    ): Result<Cloud3DResult> {
        val cfg = settingsRepository.current
        return cloud3DClient.generateModel(
            config = cfg.cloud3D,
            prompt = prompt,
            referenceImage = referenceImage,
            workspacePath = cfg.workspacePath,
            suggestedFilename = suggestedFilename,
            onProgress = onProgress
        )
    }

    suspend fun loadReferenceImage(context: Context, uri: Uri): Result<AttachedReferenceImage> =
        cloud3DClient.loadReferenceImage(context, uri)

    suspend fun testCloud3D(config: Cloud3DConfig): Result<String> =
        cloud3DClient.testConnection(config)

    /** Import any external .glb (e.g., from Meshy web, Tripo web, Mixamo) into workspace for preview & game export */
    suspend fun importExternalGlb(context: Context, uri: Uri): Result<File> =
        withContext(Dispatchers.IO) {
            try {
                val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@withContext Result.failure(IllegalStateException("फाइल पढ़ने की अनुमति नहीं मिली।"))
                if (rawBytes.size < 12 ||
                    rawBytes[0] != 0x67.toByte() || rawBytes[1] != 0x6C.toByte() ||
                    rawBytes[2] != 0x54.toByte() || rawBytes[3] != 0x46.toByte()
                ) {
                    return@withContext Result.failure(IllegalArgumentException("यह वैध .glb (glTF binary) फाइल नहीं है।"))
                }
                val rawName = try {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                } catch (_: Exception) { null } ?: "imported_${System.currentTimeMillis() % 10000}"

                val safeName = ScultaTool.sanitizeFilename(rawName)
                val outFile = File(ScultaTool.workspaceDir(settingsRepository.current.workspacePath), "$safeName.glb")
                outFile.writeBytes(rawBytes)
                Result.success(outFile)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun syncScultaDocs(): Result<String> {
        val res = termuxBridge.extractScultaDocs()
        res.onSuccess { docs -> settingsRepository.saveCachedScultaDocs(docs) }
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

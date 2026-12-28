package com.ggtech.scultastudio.data

import android.content.Context
import android.content.SharedPreferences
import com.ggtech.scultastudio.model.ApiMode
import com.ggtech.scultastudio.model.ApiPresets
import com.ggtech.scultastudio.model.ApiProfile
import com.ggtech.scultastudio.model.AppSettings
import com.ggtech.scultastudio.model.Cloud3DConfig
import com.ggtech.scultastudio.model.Cloud3DProvider
import com.ggtech.scultastudio.model.StudioEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadFromPrefs())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings get() = _settings.value

    fun save(updated: AppSettings) {
        val cleanProfiles = updated.profiles
            .map { it.sanitized() }
            .ifEmpty { listOf(defaultDeepSeekProfile()) }
        val cleanActiveId = cleanProfiles.firstOrNull { it.id == updated.activeProfileId }?.id
            ?: cleanProfiles.first().id

        val cleanCloud = updated.cloud3D.copy(
            apiKey = updated.cloud3D.apiKey.trim(),
            customBaseUrl = updated.cloud3D.customBaseUrl.trim().trimEnd('/'),
            modelName = updated.cloud3D.modelName.trim().ifEmpty { updated.cloud3D.provider.defaultModel }
        )

        val sanitized = updated.copy(
            cloud3D = cleanCloud,
            profiles = cleanProfiles,
            activeProfileId = cleanActiveId,
            temperature = updated.temperature.coerceIn(0f, 1.5f),
            maxTokens = updated.maxTokens.coerceIn(256, 4096),
            maxAutoAttempts = updated.maxAutoAttempts.coerceIn(1, 6),
            historyWindowSize = updated.historyWindowSize.coerceIn(4, 24),
            workspacePath = updated.workspacePath.trim().ifEmpty { DEFAULT_WORKSPACE },
            cliCommandTemplate = updated.cliCommandTemplate.trim().ifEmpty { DEFAULT_CLI },
            commandTimeoutSec = updated.commandTimeoutSec.coerceIn(15, 240),
            cachedScultaDocs = updated.cachedScultaDocs.trim().take(6500),
            extraSyntaxNotes = updated.extraSyntaxNotes.trim().take(3000)
        )

        val profilesJson = ApiBackupCodec.exportToJson(
            settings = sanitized,
            includeApiKeys = true,
            pretty = false
        )
        val active = sanitized.activeProfile

        prefs.edit()
            .putString(K_ACTIVE_ENGINE, sanitized.activeEngine.id)
            .putString(K_CLOUD_PROVIDER, cleanCloud.provider.id)
            .putString(K_CLOUD_API_KEY, cleanCloud.apiKey)
            .putString(K_CLOUD_BASE_URL, cleanCloud.customBaseUrl)
            .putString(K_CLOUD_MODEL, cleanCloud.modelName)
            .putBoolean(K_CLOUD_PBR, cleanCloud.enablePbr)
            .putBoolean(K_CLOUD_LOW_POLY, cleanCloud.gameLowPoly)
            .putBoolean(K_CLOUD_ENHANCE_PROMPT, cleanCloud.autoEnhanceHindiPrompt)
            .putString(K_PROFILES_JSON, profilesJson)
            .putString(K_ACTIVE_PROFILE_ID, sanitized.activeProfileId)
            .putBoolean(K_AUTO_FALLBACK_429, sanitized.autoFallbackOn429)
            .putString(K_PROVIDER_ID, active.providerId)
            .putString(K_BASE_URL, active.baseUrl)
            .putString(K_API_KEY, active.apiKey)
            .putString(K_MODEL_ID, active.modelId)
            .putFloat(K_TEMPERATURE, sanitized.temperature)
            .putInt(K_MAX_TOKENS, sanitized.maxTokens)
            .putInt(K_MAX_ATTEMPTS, sanitized.maxAutoAttempts)
            .putInt(K_HISTORY_WINDOW, sanitized.historyWindowSize)
            .putString(K_WORKSPACE, sanitized.workspacePath)
            .putString(K_CLI_TEMPLATE, sanitized.cliCommandTemplate)
            .putInt(K_TIMEOUT_SEC, sanitized.commandTimeoutSec)
            .putString(K_CACHED_SCULTA_DOCS, sanitized.cachedScultaDocs)
            .putString(K_SYNTAX_NOTES, sanitized.extraSyntaxNotes)
            .apply()

        _settings.value = sanitized
    }

    fun setActiveEngine(engine: StudioEngine) {
        if (_settings.value.activeEngine != engine) {
            save(_settings.value.copy(activeEngine = engine))
        }
    }

    fun setActiveProfile(profileId: String) {
        val cur = _settings.value
        if (cur.profiles.any { it.id == profileId }) {
            save(cur.copy(activeProfileId = profileId))
        }
    }

    fun saveCachedScultaDocs(docs: String) {
        save(_settings.value.copy(cachedScultaDocs = docs.trim().take(6500)))
    }

    private fun loadFromPrefs(): AppSettings {
        val storedJson = prefs.getString(K_PROFILES_JSON, null)
        val (loadedProfiles, jsonActiveId) = if (!storedJson.isNullOrBlank()) {
            ApiBackupCodec.parseProfilesArrayJson(storedJson)
        } else {
            emptyList<ApiProfile>() to null
        }

        val profiles = if (loadedProfiles.isNotEmpty()) {
            loadedProfiles
        } else {
            val legacyProvider = prefs.getString(K_PROVIDER_ID, "deepseek") ?: "deepseek"
            val legacyUrl = prefs.getString(K_BASE_URL, "https://api.deepseek.com/v1")
                ?: "https://api.deepseek.com/v1"
            val legacyKey = prefs.getString(K_API_KEY, "") ?: ""
            val legacyModel = prefs.getString(K_MODEL_ID, "deepseek-chat") ?: "deepseek-chat"
            val preset = ApiPresets.findByProviderHint(legacyProvider)
                ?: ApiPresets.findByProviderHint(legacyUrl)
            val mode = if (
                legacyUrl.contains("generativelanguage.googleapis.com") &&
                !legacyUrl.contains("/openai")
            ) {
                ApiMode.GEMINI_NATIVE
            } else {
                preset?.apiMode ?: ApiMode.OPENAI_COMPAT
            }
            listOf(
                ApiProfile(
                    id = "default_$legacyProvider",
                    name = preset?.label ?: legacyProvider.replaceFirstChar { it.uppercase() },
                    providerId = legacyProvider,
                    apiMode = mode,
                    baseUrl = legacyUrl,
                    apiKey = legacyKey,
                    modelId = legacyModel,
                    availableModels = (listOf(legacyModel) + (preset?.suggestedModels ?: emptyList()))
                        .filter { it.isNotBlank() }
                        .distinct()
                ).sanitized()
            )
        }

        val activePref = prefs.getString(K_ACTIVE_PROFILE_ID, null) ?: jsonActiveId
        val activeId = profiles.firstOrNull { it.id == activePref }?.id ?: profiles.first().id

        val storedCli = prefs.getString(K_CLI_TEMPLATE, DEFAULT_CLI) ?: DEFAULT_CLI
        val migratedCli = if (storedCli.trim() == LEGACY_CLI) DEFAULT_CLI else storedCli

        val cloudProvider = Cloud3DProvider.fromId(prefs.getString(K_CLOUD_PROVIDER, Cloud3DProvider.CUSTOM_GPU.id))
        val cloudCfg = Cloud3DConfig(
            provider = cloudProvider,
            apiKey = prefs.getString(K_CLOUD_API_KEY, "") ?: "",
            customBaseUrl = prefs.getString(K_CLOUD_BASE_URL, "") ?: "",
            modelName = prefs.getString(K_CLOUD_MODEL, cloudProvider.defaultModel) ?: cloudProvider.defaultModel,
            enablePbr = prefs.getBoolean(K_CLOUD_PBR, true),
            gameLowPoly = prefs.getBoolean(K_CLOUD_LOW_POLY, true),
            autoEnhanceHindiPrompt = prefs.getBoolean(K_CLOUD_ENHANCE_PROMPT, true)
        )

        val engine = StudioEngine.fromId(prefs.getString(K_ACTIVE_ENGINE, StudioEngine.CLOUD_3D.id))

        return AppSettings(
            activeEngine = engine,
            cloud3D = cloudCfg,
            profiles = profiles,
            activeProfileId = activeId,
            autoFallbackOn429 = prefs.getBoolean(K_AUTO_FALLBACK_429, true),
            temperature = prefs.getFloat(K_TEMPERATURE, 0.2f),
            maxTokens = prefs.getInt(K_MAX_TOKENS, 1800),
            maxAutoAttempts = prefs.getInt(K_MAX_ATTEMPTS, 5).coerceIn(1, 6),
            historyWindowSize = prefs.getInt(K_HISTORY_WINDOW, 12).coerceIn(4, 24),
            workspacePath = prefs.getString(K_WORKSPACE, DEFAULT_WORKSPACE) ?: DEFAULT_WORKSPACE,
            cliCommandTemplate = migratedCli,
            commandTimeoutSec = prefs.getInt(K_TIMEOUT_SEC, 90).coerceIn(15, 240),
            cachedScultaDocs = prefs.getString(K_CACHED_SCULTA_DOCS, "") ?: "",
            extraSyntaxNotes = prefs.getString(K_SYNTAX_NOTES, "") ?: ""
        )
    }

    private fun defaultDeepSeekProfile(): ApiProfile = ApiProfile(
        id = "default_deepseek",
        name = "DeepSeek",
        providerId = "deepseek",
        apiMode = ApiMode.OPENAI_COMPAT,
        baseUrl = "https://api.deepseek.com/v1",
        apiKey = "",
        modelId = "deepseek-chat",
        availableModels = listOf("deepseek-chat", "deepseek-reasoner")
    )

    companion object {
        private const val PREFS_NAME = "gg_3d_studio_prefs"
        private const val DEFAULT_WORKSPACE = "/storage/emulated/0/GG3DStudio/sculta_workspace"
        private const val LEGACY_CLI = "sculta {script} -o {output}"
        private const val DEFAULT_CLI = "sculta eval --strict --scene --out {output} {script}"

        private const val K_ACTIVE_ENGINE = "active_engine_v2"
        private const val K_CLOUD_PROVIDER = "cloud3d_provider"
        private const val K_CLOUD_API_KEY = "cloud3d_api_key"
        private const val K_CLOUD_BASE_URL = "cloud3d_base_url"
        private const val K_CLOUD_MODEL = "cloud3d_model"
        private const val K_CLOUD_PBR = "cloud3d_pbr"
        private const val K_CLOUD_LOW_POLY = "cloud3d_low_poly"
        private const val K_CLOUD_ENHANCE_PROMPT = "cloud3d_enhance_prompt"

        private const val K_PROFILES_JSON = "profiles_json_v2"
        private const val K_ACTIVE_PROFILE_ID = "active_profile_id"
        private const val K_AUTO_FALLBACK_429 = "auto_fallback_429"

        private const val K_PROVIDER_ID = "provider_id"
        private const val K_BASE_URL = "base_url"
        private const val K_API_KEY = "api_key"
        private const val K_MODEL_ID = "model_id"
        private const val K_TEMPERATURE = "temperature"
        private const val K_MAX_TOKENS = "max_tokens"
        private const val K_MAX_ATTEMPTS = "max_attempts"
        private const val K_HISTORY_WINDOW = "history_window"
        private const val K_WORKSPACE = "workspace_path"
        private const val K_CLI_TEMPLATE = "cli_template"
        private const val K_TIMEOUT_SEC = "timeout_sec"
        private const val K_CACHED_SCULTA_DOCS = "cached_sculta_docs"
        private const val K_SYNTAX_NOTES = "syntax_notes"
    }
}

package com.ggtech.scultastudio.data

import android.content.Context
import android.content.SharedPreferences
import com.ggtech.scultastudio.model.AppSettings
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
        val sanitized = updated.copy(
            baseUrl = updated.baseUrl.trim(),
            apiKey = updated.apiKey.trim(),
            modelId = updated.modelId.trim(),
            temperature = updated.temperature.coerceIn(0f, 1.5f),
            maxTokens = updated.maxTokens.coerceIn(256, 4096),
            maxAutoAttempts = updated.maxAutoAttempts.coerceIn(1, 3),
            historyWindowSize = updated.historyWindowSize.coerceIn(4, 24),
            workspacePath = updated.workspacePath.trim().ifEmpty { DEFAULT_WORKSPACE },
            cliCommandTemplate = updated.cliCommandTemplate.trim().ifEmpty { DEFAULT_CLI },
            commandTimeoutSec = updated.commandTimeoutSec.coerceIn(15, 240),
            extraSyntaxNotes = updated.extraSyntaxNotes.trim().take(2000)
        )

        prefs.edit()
            .putString(K_PROVIDER_ID, sanitized.providerId)
            .putString(K_BASE_URL, sanitized.baseUrl)
            .putString(K_API_KEY, sanitized.apiKey)
            .putString(K_MODEL_ID, sanitized.modelId)
            .putFloat(K_TEMPERATURE, sanitized.temperature)
            .putInt(K_MAX_TOKENS, sanitized.maxTokens)
            .putInt(K_MAX_ATTEMPTS, sanitized.maxAutoAttempts)
            .putInt(K_HISTORY_WINDOW, sanitized.historyWindowSize)
            .putString(K_WORKSPACE, sanitized.workspacePath)
            .putString(K_CLI_TEMPLATE, sanitized.cliCommandTemplate)
            .putInt(K_TIMEOUT_SEC, sanitized.commandTimeoutSec)
            .putString(K_SYNTAX_NOTES, sanitized.extraSyntaxNotes)
            .apply()

        _settings.value = sanitized
    }

    private fun loadFromPrefs(): AppSettings = AppSettings(
        providerId = prefs.getString(K_PROVIDER_ID, "deepseek") ?: "deepseek",
        baseUrl = prefs.getString(K_BASE_URL, "https://api.deepseek.com/v1") ?: "https://api.deepseek.com/v1",
        apiKey = prefs.getString(K_API_KEY, "") ?: "",
        modelId = prefs.getString(K_MODEL_ID, "deepseek-chat") ?: "deepseek-chat",
        temperature = prefs.getFloat(K_TEMPERATURE, 0.2f),
        maxTokens = prefs.getInt(K_MAX_TOKENS, 1500),
        maxAutoAttempts = prefs.getInt(K_MAX_ATTEMPTS, 3).coerceIn(1, 3),
        historyWindowSize = prefs.getInt(K_HISTORY_WINDOW, 12).coerceIn(4, 24),
        workspacePath = prefs.getString(K_WORKSPACE, DEFAULT_WORKSPACE) ?: DEFAULT_WORKSPACE,
        cliCommandTemplate = prefs.getString(K_CLI_TEMPLATE, DEFAULT_CLI) ?: DEFAULT_CLI,
        commandTimeoutSec = prefs.getInt(K_TIMEOUT_SEC, 90).coerceIn(15, 240),
        extraSyntaxNotes = prefs.getString(K_SYNTAX_NOTES, "") ?: ""
    )

    companion object {
        private const val PREFS_NAME = "gg_3d_studio_prefs"
        private const val DEFAULT_WORKSPACE = "/storage/emulated/0/GG3DStudio/sculta_workspace"
        private const val DEFAULT_CLI = "sculta {script} -o {output}"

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
        private const val K_SYNTAX_NOTES = "syntax_notes"
    }
}

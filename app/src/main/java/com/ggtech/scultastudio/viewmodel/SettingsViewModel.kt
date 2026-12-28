package com.ggtech.scultastudio.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ggtech.scultastudio.data.StudioRepository
import com.ggtech.scultastudio.model.ApiPreset
import com.ggtech.scultastudio.model.AppSettings
import com.ggtech.scultastudio.model.SettingsUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: StudioRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(draft = repository.settingsRepository.current)
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        refreshPermissions()
    }

    fun refreshPermissions() {
        val bridge = repository.termuxBridge
        _uiState.update {
            it.copy(
                diagnostics = it.diagnostics.copy(
                    termuxInstalled = bridge.isTermuxInstalled(),
                    termuxPermissionGranted = bridge.hasRunCommandPermission(),
                    storagePermissionGranted = bridge.hasStorageAccess()
                )
            )
        }
    }

    fun applyPreset(preset: ApiPreset) {
        updateDraft {
            copy(
                providerId = preset.id,
                baseUrl = preset.baseUrl,
                modelId = preset.defaultModel
            )
        }
    }

    fun updateDraft(transform: AppSettings.() -> AppSettings) {
        _uiState.update {
            it.copy(draft = it.draft.transform(), savedBanner = null)
        }
    }

    fun saveSettings() {
        repository.settingsRepository.save(_uiState.value.draft)
        val normalized = repository.settingsRepository.current
        _uiState.update {
            it.copy(draft = normalized, savedBanner = "सेटिंग्स सेव हो गईं।")
        }
    }

    fun runApiTest() {
        val currentDraft = _uiState.value.draft
        if (_uiState.value.diagnostics.apiTestRunning) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(diagnostics = it.diagnostics.copy(apiTestRunning = true, apiTestResult = null))
            }
            val res = repository.testApi(currentDraft)
            val msg = res.fold(
                onSuccess = { it },
                onFailure = { "फेल: ${it.message}" }
            )
            _uiState.update {
                it.copy(diagnostics = it.diagnostics.copy(apiTestRunning = false, apiTestResult = msg))
            }
        }
    }

    fun runTermuxTest() {
        refreshPermissions()
        if (_uiState.value.diagnostics.termuxTestRunning) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(diagnostics = it.diagnostics.copy(termuxTestRunning = true, termuxTestResult = null))
            }
            val res = repository.testTermux()
            val text = if (!res.launchError.isNullOrBlank()) {
                res.launchError
            } else {
                res.combinedOutput.ifBlank { "Exit code: ${res.exitCode}" }
            }
            _uiState.update {
                it.copy(diagnostics = it.diagnostics.copy(termuxTestRunning = false, termuxTestResult = text))
            }
        }
    }

    class Factory(private val repository: StudioRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(repository) as T
        }
    }
}

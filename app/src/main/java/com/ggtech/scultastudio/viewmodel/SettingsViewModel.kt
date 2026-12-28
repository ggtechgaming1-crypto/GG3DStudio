package com.ggtech.scultastudio.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ggtech.scultastudio.data.ApiBackupCodec
import com.ggtech.scultastudio.data.StudioRepository
import com.ggtech.scultastudio.model.ApiPreset
import com.ggtech.scultastudio.model.ApiProfile
import com.ggtech.scultastudio.model.AppSettings
import com.ggtech.scultastudio.model.Cloud3DConfig
import com.ggtech.scultastudio.model.Cloud3DProvider
import com.ggtech.scultastudio.model.ImportMergeMode
import com.ggtech.scultastudio.model.SettingsUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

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

    fun updateDraft(transform: AppSettings.() -> AppSettings) {
        _uiState.update {
            it.copy(draft = it.draft.transform(), savedBanner = null, errorBanner = null)
        }
    }


    fun selectCloud3DProvider(provider: Cloud3DProvider) {
        updateDraft {
            copy(
                cloud3D = cloud3D.copy(
                    provider = provider,
                    modelName = provider.defaultModel,
                    customBaseUrl = if (provider == Cloud3DProvider.CUSTOM_GPU) cloud3D.customBaseUrl else ""
                )
            )
        }
    }

    fun updateCloud3D(transform: Cloud3DConfig.() -> Cloud3DConfig) {
        updateDraft { copy(cloud3D = cloud3D.transform()) }
    }

    fun runCloud3DTest() {
        val cfg = _uiState.value.draft.cloud3D
        if (_uiState.value.diagnostics.cloudTestRunning) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(diagnostics = it.diagnostics.copy(cloudTestRunning = true, cloudTestResult = null))
            }
            val res = repository.testCloud3D(cfg)
            val msg = res.fold(onSuccess = { it }, onFailure = { "फेल: ${it.message}" })
            _uiState.update {
                it.copy(diagnostics = it.diagnostics.copy(cloudTestRunning = false, cloudTestResult = msg))
            }
        }
    }

    fun saveSettings() {
        repository.settingsRepository.save(_uiState.value.draft)
        val normalized = repository.settingsRepository.current
        _uiState.update {
            it.copy(
                draft = normalized,
                savedBanner = "सेटिंग्स सेव हो गईं।",
                errorBanner = null
            )
        }
    }

    fun openNewProfileEditor(preset: ApiPreset? = null) {
        val base = if (preset != null) {
            ApiProfile(
                name = preset.label,
                providerId = preset.id,
                apiMode = preset.apiMode,
                baseUrl = preset.baseUrl,
                modelId = preset.defaultModel,
                availableModels = preset.suggestedModels
            )
        } else {
            ApiProfile(name = "Custom API", providerId = "custom")
        }
        _uiState.update {
            it.copy(
                editingProfile = base,
                isEditingNewProfile = true,
                diagnostics = it.diagnostics.copy(
                    fetchModelsResult = null,
                    fetchedModels = emptyList(),
                    apiTestResult = null
                )
            )
        }
    }

    fun openEditProfile(profile: ApiProfile) {
        _uiState.update {
            it.copy(
                editingProfile = profile,
                isEditingNewProfile = false,
                diagnostics = it.diagnostics.copy(
                    fetchModelsResult = null,
                    fetchedModels = profile.availableModels,
                    apiTestResult = null
                )
            )
        }
    }

    fun updateEditingProfile(transform: ApiProfile.() -> ApiProfile) {
        _uiState.update { state ->
            val current = state.editingProfile ?: return@update state
            state.copy(editingProfile = current.transform())
        }
    }

    fun applyPresetToEditor(preset: ApiPreset) {
        updateEditingProfile {
            copy(
                name = if (name.isBlank() || name == "Custom API" || name == "DeepSeek") preset.label else name,
                providerId = preset.id,
                apiMode = preset.apiMode,
                baseUrl = preset.baseUrl,
                modelId = preset.defaultModel,
                availableModels = (listOf(preset.defaultModel) + preset.suggestedModels).distinct()
            )
        }
    }

    fun dismissProfileEditor() {
        _uiState.update { it.copy(editingProfile = null, isEditingNewProfile = false) }
    }

    fun commitEditingProfile() {
        val editing = _uiState.value.editingProfile?.sanitized() ?: return
        val cur = _uiState.value.draft
        val nextList = if (_uiState.value.isEditingNewProfile) {
            cur.profiles + editing
        } else {
            cur.profiles.map { if (it.id == editing.id) editing else it }
        }
        val nextActive = if (_uiState.value.isEditingNewProfile && !cur.activeProfile.isConfigured && editing.isConfigured) {
            editing.id
        } else {
            cur.activeProfileId
        }
        val updated = cur.copy(profiles = nextList, activeProfileId = nextActive)
        repository.settingsRepository.save(updated)
        _uiState.update {
            it.copy(
                draft = repository.settingsRepository.current,
                editingProfile = null,
                isEditingNewProfile = false,
                savedBanner = "Profile सेव हो गया: ${editing.name}",
                errorBanner = null
            )
        }
    }

    fun setActiveProfile(profileId: String) {
        val cur = _uiState.value.draft
        if (cur.profiles.none { it.id == profileId }) return
        val updated = cur.copy(activeProfileId = profileId)
        repository.settingsRepository.save(updated)
        val activeName = repository.settingsRepository.current.activeProfile.name
        _uiState.update {
            it.copy(
                draft = repository.settingsRepository.current,
                savedBanner = "Active profile: $activeName",
                errorBanner = null
            )
        }
    }

    fun duplicateProfile(profile: ApiProfile) {
        val copy = profile.copy(
            id = UUID.randomUUID().toString(),
            name = "${profile.name} Copy"
        )
        val updated = _uiState.value.draft.copy(profiles = _uiState.value.draft.profiles + copy)
        repository.settingsRepository.save(updated)
        _uiState.update {
            it.copy(
                draft = repository.settingsRepository.current,
                savedBanner = "Profile duplicate हो गया: ${copy.name}"
            )
        }
    }

    fun deleteProfile(profileId: String) {
        val cur = _uiState.value.draft
        if (cur.profiles.size <= 1) {
            _uiState.update { it.copy(errorBanner = "कम से कम 1 API profile रहना ज़रूरी है।") }
            return
        }
        val remaining = cur.profiles.filterNot { it.id == profileId }
        val nextActive = if (cur.activeProfileId == profileId) remaining.first().id else cur.activeProfileId
        val updated = cur.copy(profiles = remaining, activeProfileId = nextActive)
        repository.settingsRepository.save(updated)
        _uiState.update {
            it.copy(
                draft = repository.settingsRepository.current,
                savedBanner = "Profile हटा दिया गया।",
                errorBanner = null
            )
        }
    }

    fun runProfileTest(profile: ApiProfile) {
        if (_uiState.value.diagnostics.apiTestRunning) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    diagnostics = it.diagnostics.copy(
                        apiTestRunning = true,
                        apiTestProfileId = profile.id,
                        apiTestResult = null
                    )
                )
            }
            val res = repository.testProfile(profile)
            val msg = res.fold(
                onSuccess = { it },
                onFailure = { "फेल (${profile.name}): ${it.message}" }
            )
            _uiState.update {
                it.copy(
                    diagnostics = it.diagnostics.copy(
                        apiTestRunning = false,
                        apiTestProfileId = profile.id,
                        apiTestResult = msg
                    )
                )
            }
        }
    }

    fun fetchModelsForEditor() {
        val editing = _uiState.value.editingProfile ?: return
        if (_uiState.value.diagnostics.fetchModelsRunning) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    diagnostics = it.diagnostics.copy(
                        fetchModelsRunning = true,
                        fetchModelsResult = null
                    )
                )
            }
            val res = repository.fetchModels(editing)
            res.fold(
                onSuccess = { models ->
                    val merged = (models + editing.availableModels).distinct()
                    _uiState.update { st ->
                        val nextEditing = st.editingProfile?.let { cur ->
                            cur.copy(
                                availableModels = merged,
                                modelId = cur.modelId.ifBlank { models.first() }
                            )
                        }
                        st.copy(
                            editingProfile = nextEditing,
                            diagnostics = st.diagnostics.copy(
                                fetchModelsRunning = false,
                                fetchedModels = models,
                                fetchModelsResult = "सफल: ${models.size} models मिले।"
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { st ->
                        st.copy(
                            diagnostics = st.diagnostics.copy(
                                fetchModelsRunning = false,
                                fetchModelsResult = "फेल: ${err.message}"
                            )
                        )
                    }
                }
            )
        }
    }

    fun openPasteImportDialog() {
        _uiState.update { it.copy(showPasteImportDialog = true, errorBanner = null) }
    }

    fun dismissPasteImportDialog() {
        _uiState.update { it.copy(showPasteImportDialog = false) }
    }

    fun openExportDialog() {
        _uiState.update { it.copy(showExportDialog = true) }
    }

    fun dismissExportDialog() {
        _uiState.update { it.copy(showExportDialog = false) }
    }

    fun setExportIncludeKeys(include: Boolean) {
        _uiState.update { it.copy(exportIncludeKeys = include) }
    }

    fun buildExportJson(): String =
        ApiBackupCodec.exportToJson(
            settings = _uiState.value.draft,
            includeApiKeys = _uiState.value.exportIncludeKeys,
            pretty = true
        )

    suspend fun exportProfilesToUri(context: Context, uri: Uri): Result<String> {
        val json = buildExportJson()
        val count = _uiState.value.draft.profiles.size
        return repository.exportTextToUri(context, json, uri).map {
            "$count API profiles export हो गए।"
        }
    }

    suspend fun importProfilesFromUri(context: Context, uri: Uri) {
        val textRes = repository.readTextFromUri(context, uri)
        textRes.fold(
            onSuccess = { previewImportJson(it) },
            onFailure = { err ->
                _uiState.update { it.copy(errorBanner = "फाइल नहीं पढ़ी जा सकी: ${err.message}") }
            }
        )
    }

    fun previewImportJson(rawJson: String) {
        val res = ApiBackupCodec.parseImportPreview(rawJson)
        res.fold(
            onSuccess = { preview ->
                _uiState.update {
                    it.copy(
                        showPasteImportDialog = false,
                        pendingImportPreview = preview,
                        errorBanner = null
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        showPasteImportDialog = false,
                        errorBanner = "Import फेल: ${err.message}"
                    )
                }
            }
        )
    }

    fun dismissImportPreview() {
        _uiState.update { it.copy(pendingImportPreview = null) }
    }

    fun confirmImport(mode: ImportMergeMode) {
        val preview = _uiState.value.pendingImportPreview ?: return
        val (mergedSettings, result) = ApiBackupCodec.applyImport(
            current = _uiState.value.draft,
            preview = preview,
            mode = mode
        )
        repository.settingsRepository.save(mergedSettings)
        _uiState.update {
            it.copy(
                draft = repository.settingsRepository.current,
                pendingImportPreview = null,
                errorBanner = null,
                savedBanner = "Import सफल: +${result.addedCount} नए, ${result.updatedCount} अपडेट (Total: ${result.totalProfiles}, Active: ${result.activeProfileName})"
            )
        }
    }


    fun syncScultaDocs() {
        refreshPermissions()
        if (_uiState.value.diagnostics.docsSyncRunning) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(diagnostics = it.diagnostics.copy(docsSyncRunning = true, docsSyncResult = null))
            }
            val res = repository.syncScultaDocs()
            res.fold(
                onSuccess = { docs ->
                    _uiState.update {
                        it.copy(
                            draft = repository.settingsRepository.current,
                            diagnostics = it.diagnostics.copy(
                                docsSyncRunning = false,
                                docsSyncResult = "सफल: Sculta Reference सिंक हो गया (${docs.length} chars)।"
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            diagnostics = it.diagnostics.copy(
                                docsSyncRunning = false,
                                docsSyncResult = "फेल: ${err.message}"
                            )
                        )
                    }
                }
            )
        }
    }

    fun clearSyncedDocs() {
        repository.settingsRepository.saveCachedScultaDocs("")
        _uiState.update {
            it.copy(
                draft = repository.settingsRepository.current,
                diagnostics = it.diagnostics.copy(docsSyncResult = "Cached docs साफ हो गए।")
            )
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

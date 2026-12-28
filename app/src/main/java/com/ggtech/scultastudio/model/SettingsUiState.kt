package com.ggtech.scultastudio.model

data class DiagnosticsState(
    val termuxInstalled: Boolean = false,
    val termuxPermissionGranted: Boolean = false,
    val storagePermissionGranted: Boolean = false,
    val cloudTestRunning: Boolean = false,
    val cloudTestResult: String? = null,
    val apiTestRunning: Boolean = false,
    val apiTestProfileId: String? = null,
    val apiTestResult: String? = null,
    val fetchModelsRunning: Boolean = false,
    val fetchModelsResult: String? = null,
    val fetchedModels: List<String> = emptyList(),
    val termuxTestRunning: Boolean = false,
    val termuxTestResult: String? = null,
    val docsSyncRunning: Boolean = false,
    val docsSyncResult: String? = null
)

data class SettingsUiState(
    val draft: AppSettings = AppSettings(),
    val savedBanner: String? = null,
    val errorBanner: String? = null,
    val editingProfile: ApiProfile? = null,
    val isEditingNewProfile: Boolean = false,
    val showPasteImportDialog: Boolean = false,
    val showExportDialog: Boolean = false,
    val exportIncludeKeys: Boolean = true,
    val pendingImportPreview: ApiImportPreview? = null,
    val diagnostics: DiagnosticsState = DiagnosticsState()
)

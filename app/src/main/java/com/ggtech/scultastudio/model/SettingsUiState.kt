package com.ggtech.scultastudio.model

data class DiagnosticsState(
    val termuxInstalled: Boolean = false,
    val termuxPermissionGranted: Boolean = false,
    val storagePermissionGranted: Boolean = false,
    val apiTestRunning: Boolean = false,
    val apiTestResult: String? = null,
    val termuxTestRunning: Boolean = false,
    val termuxTestResult: String? = null
)

data class SettingsUiState(
    val draft: AppSettings = AppSettings(),
    val savedBanner: String? = null,
    val diagnostics: DiagnosticsState = DiagnosticsState()
)

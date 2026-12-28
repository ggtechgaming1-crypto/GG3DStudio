package com.ggtech.scultastudio.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggtech.scultastudio.data.TermuxBridge
import com.ggtech.scultastudio.model.ApiProfile
import com.ggtech.scultastudio.model.Cloud3DProvider
import com.ggtech.scultastudio.ui.components.ApiProfileEditorDialog
import com.ggtech.scultastudio.ui.components.ExportApiDialog
import com.ggtech.scultastudio.ui.components.ImportPreviewDialog
import com.ggtech.scultastudio.ui.components.PasteApiJsonDialog
import com.ggtech.scultastudio.ui.theme.*
import com.ggtech.scultastudio.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onRequestTermuxPermission: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch { viewModel.importProfilesFromUri(context, uri) }
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = viewModel.exportProfilesToUri(context, uri)
                val msg = res.fold(
                    onSuccess = { it },
                    onFailure = { "Export फेल: ${it.message}" }
                )
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                viewModel.dismissExportDialog()
            }
        }
    }

    LaunchedEffect(Unit) { viewModel.refreshPermissions() }

    Scaffold(
        containerColor = StudioBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioSurface,
                    titleContentColor = StudioTextPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = StudioTextPrimary)
                    }
                },
                title = { Text("API, Termux & Sculta Settings", fontSize = 16.sp) },
                actions = {
                    TextButton(onClick = { viewModel.saveSettings() }) {
                        Text("Save", fontWeight = FontWeight.Bold, color = StudioAccent)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.savedBanner?.let { msg ->
                Surface(color = Color(0xFF132D26), shape = RoundedCornerShape(8.dp)) {
                    Text(msg, color = StudioSuccess, fontSize = 12.5.sp, modifier = Modifier.padding(10.dp))
                }
            }
            state.errorBanner?.let { msg ->
                Surface(color = Color(0xFF3A1A20), shape = RoundedCornerShape(8.dp)) {
                    Text(msg, color = StudioError, fontSize = 12.5.sp, modifier = Modifier.padding(10.dp))
                }
            }

            // ===== Section 1: Cloud 3D Engine (Meshy / Tripo3D / fal.ai / Colab GPU) =====
            var showCloudKey by remember { mutableStateOf(false) }
            SectionCard("1. Cloud 3D Engine (Meshy / Tripo3D / fal.ai / Colab)") {
                val cloud = state.draft.cloud3D
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Cloud3DProvider.values().forEach { prov ->
                        FilterChip(
                            selected = cloud.provider == prov,
                            onClick = { viewModel.selectCloud3DProvider(prov) },
                            label = { Text(prov.label, fontSize = 11.sp) }
                        )
                    }
                }

                Text(
                    text = buildString {
                        append("Supports: ")
                        if (cloud.provider.supportsTextTo3D) append("Text-to-3D + ")
                        if (cloud.provider.supportsImageTo3D) append("Reference Photo -> 3D (.glb)")
                    },
                    fontSize = 11.sp,
                    color = StudioSuccess
                )

                if (cloud.provider == Cloud3DProvider.CUSTOM_GPU) {
                    Surface(
                        color = StudioBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Free Colab Setup: नीचे बटन दबाकर Google Colab खोलें -> Runtime: T4 GPU चुनें -> Run All दबाएँ -> trycloudflare.com URL कॉपी करके यहाँ Paste करें।",
                                fontSize = 11.sp,
                                color = StudioTextMuted
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(Cloud3DProvider.COLAB_NOTEBOOK_URL))
                                        )
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.OpenInNew, null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Open Colab GPU", fontSize = 11.5.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                        if (clip.startsWith("http")) {
                                            viewModel.updateCloud3D { copy(customBaseUrl = clip.trimEnd('/')) }
                                            Toast.makeText(context, "Colab URL पेस्ट हो गया!", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Clipboard में https://... URL नहीं मिला", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.ContentPaste, null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Paste URL", fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = cloud.customBaseUrl,
                        onValueChange = { v -> viewModel.updateCloud3D { copy(customBaseUrl = v) } },
                        label = { Text("Colab / GPU Server URL") },
                        placeholder = { Text(cloud.provider.defaultBaseUrl) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = cloud.apiKey,
                    onValueChange = { v -> viewModel.updateCloud3D { copy(apiKey = v) } },
                    label = { Text("${cloud.provider.label} API Key (${cloud.provider.keyHint})") },
                    singleLine = true,
                    visualTransformation = if (showCloudKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showCloudKey = !showCloudKey }) {
                            Icon(
                                imageVector = if (showCloudKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = cloud.modelName,
                    onValueChange = { v -> viewModel.updateCloud3D { copy(modelName = v) } },
                    label = { Text("3D Model / Endpoint") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    cloud.provider.modelChoices.forEach { m ->
                        AssistChip(
                            onClick = { viewModel.updateCloud3D { copy(modelName = m) } },
                            label = { Text(m, fontSize = 10.5.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("PBR Textures (Metallic/Roughness)", fontSize = 12.sp)
                    Switch(
                        checked = cloud.enablePbr,
                        onCheckedChange = { checked -> viewModel.updateCloud3D { copy(enablePbr = checked) } }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Mobile Game Low-Poly Optimization", fontSize = 12.sp)
                        Text("Three.js / Android पर तेज़ FPS के लिए हल्का मेश।", fontSize = 10.5.sp, color = StudioTextMuted)
                    }
                    Switch(
                        checked = cloud.gameLowPoly,
                        onCheckedChange = { checked -> viewModel.updateCloud3D { copy(gameLowPoly = checked) } }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hindi -> 3D Prompt Auto-Optimize", fontSize = 12.sp)
                        Text("Chat API से हिंदी प्रॉम्प्ट को बढ़िया English 3D प्रॉम्प्ट में बदलें।", fontSize = 10.5.sp, color = StudioTextMuted)
                    }
                    Switch(
                        checked = cloud.autoEnhanceHindiPrompt,
                        onCheckedChange = { checked -> viewModel.updateCloud3D { copy(autoEnhanceHindiPrompt = checked) } }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.runCloud3DTest() },
                        enabled = !state.diagnostics.cloudTestRunning
                    ) {
                        Text(if (state.diagnostics.cloudTestRunning) "Testing..." else "Test 3D Engine", fontSize = 11.5.sp)
                    }
                    OutlinedButton(onClick = { viewModel.saveSettings() }) {
                        Text("Save", fontSize = 11.5.sp)
                    }
                }

                state.diagnostics.cloudTestResult?.let { msg ->
                    Text(
                        text = msg,
                        fontSize = 11.5.sp,
                        color = if (msg.startsWith("सफल") || msg.startsWith("कनेक्टेड")) StudioSuccess else StudioError
                    )
                }
            }

            SectionCard("2. Chat API Profiles (GG Code Import / Export)") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { importFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FileUpload, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import File", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { viewModel.openPasteImportDialog() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ContentPaste, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste JSON", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { viewModel.openExportDialog() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FileDownload, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export", fontSize = 11.sp, maxLines = 1)
                    }
                }

                Text(
                    "GG Code से export की गई JSON फाइल (multi-profile, array, map या single object) यहाँ सीधे import हो जाएगी।",
                    fontSize = 11.sp,
                    color = StudioTextMuted
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.draft.profiles.forEach { profile ->
                        val isActive = profile.id == state.draft.activeProfileId
                        val isTesting = state.diagnostics.apiTestRunning &&
                            state.diagnostics.apiTestProfileId == profile.id
                        val testResultForThis = if (state.diagnostics.apiTestProfileId == profile.id) {
                            state.diagnostics.apiTestResult
                        } else null

                        ProfileCard(
                            profile = profile,
                            isActive = isActive,
                            isTesting = isTesting,
                            testResult = testResultForThis,
                            canDelete = state.draft.profiles.size > 1,
                            onSelectActive = { viewModel.setActiveProfile(profile.id) },
                            onEdit = { viewModel.openEditProfile(profile) },
                            onDuplicate = { viewModel.duplicateProfile(profile) },
                            onTest = { viewModel.runProfileTest(profile) },
                            onDelete = { viewModel.deleteProfile(profile.id) }
                        )
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.openNewProfileEditor() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("नया API Profile जोड़ें", fontSize = 12.5.sp)
                }

                HorizontalDivider(color = StudioBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Fallback on HTTP 429", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "Rate limit आने पर अगला enabled API profile अपने-आप try होगा।",
                            fontSize = 10.5.sp,
                            color = StudioTextMuted
                        )
                    }
                    Switch(
                        checked = state.draft.autoFallbackOn429,
                        onCheckedChange = { checked -> viewModel.updateDraft { copy(autoFallbackOn429 = checked) } }
                    )
                }
            }

            SectionCard("3. Loop Breaker & टोकन सुरक्षा") {
                Text("Max Auto-Retries (Hard Loop Breaker): ${state.draft.maxAutoAttempts}", fontSize = 12.5.sp)
                Slider(
                    value = state.draft.maxAutoAttempts.toFloat(),
                    onValueChange = { v -> viewModel.updateDraft { copy(maxAutoAttempts = v.toInt().coerceIn(1, 6)) } },
                    valueRange = 1f..6f,
                    steps = 4
                )
                Text("Max Output Tokens Cap: ${state.draft.maxTokens}", fontSize = 12.5.sp)
                Slider(
                    value = state.draft.maxTokens.toFloat(),
                    onValueChange = { v -> viewModel.updateDraft { copy(maxTokens = (v.toInt() / 100) * 100) } },
                    valueRange = 500f..4000f
                )
                Text("API History Window (Auto-Pruning): ${state.draft.historyWindowSize} messages", fontSize = 12.5.sp)
                Slider(
                    value = state.draft.historyWindowSize.toFloat(),
                    onValueChange = { v -> viewModel.updateDraft { copy(historyWindowSize = v.toInt().coerceIn(4, 24)) } },
                    valueRange = 4f..24f
                )
            }

            SectionCard("4. Sculta 3D CLI & Workspace") {
                OutlinedTextField(
                    value = state.draft.workspacePath,
                    onValueChange = { v -> viewModel.updateDraft { copy(workspacePath = v) } },
                    label = { Text("Workspace Folder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.draft.cliCommandTemplate,
                    onValueChange = { v -> viewModel.updateDraft { copy(cliCommandTemplate = v) } },
                    label = { Text("CLI Template ({script} व {output} प्लेसहोल्डर)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(
                        onClick = { viewModel.updateDraft { copy(cliCommandTemplate = "sculta eval --strict --scene --out {output} {script}") } },
                        label = { Text("sculta eval", fontSize = 11.sp) }
                    )
                    AssistChip(
                        onClick = { viewModel.updateDraft { copy(cliCommandTemplate = "npx -y sculta-3d eval --strict --scene --out {output} {script}") } },
                        label = { Text("npx sculta-3d", fontSize = 11.sp) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { viewModel.syncScultaDocs() },
                        enabled = !state.diagnostics.docsSyncRunning
                    ) {
                        Text(
                            if (state.diagnostics.docsSyncRunning) "Syncing Docs..." else "Sync Sculta Docs",
                            fontSize = 11.5.sp
                        )
                    }
                    if (state.draft.cachedScultaDocs.isNotBlank()) {
                        OutlinedButton(onClick = { viewModel.clearSyncedDocs() }) {
                            Text("Clear", fontSize = 11.sp)
                        }
                    }
                }
                Text(
                    text = if (state.draft.cachedScultaDocs.isNotBlank()) {
                        "Auto-Synced Reference: ${state.draft.cachedScultaDocs.length} chars (AI को अपने-आप भेजा जाता है)"
                    } else {
                        "Auto-Synced Reference: अभी सिंक नहीं हुआ (Termux से exact Sculta syntax लाने के लिए 'Sync Sculta Docs' दबाएँ)"
                    },
                    fontSize = 11.sp,
                    color = if (state.draft.cachedScultaDocs.isNotBlank()) StudioSuccess else StudioTextMuted
                )
                state.diagnostics.docsSyncResult?.let { msg ->
                    Text(
                        text = msg,
                        fontSize = 11.sp,
                        color = if (msg.startsWith("सफल")) StudioSuccess else StudioError
                    )
                }
                OutlinedTextField(
                    value = state.draft.extraSyntaxNotes,
                    onValueChange = { v -> viewModel.updateDraft { copy(extraSyntaxNotes = v) } },
                    label = { Text("Extra Sculta Syntax Notes (Optional)") },
                    placeholder = { Text("sculta-3d का सटीक pipe syntax यहाँ पेस्ट कर सकते हैं") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            SectionCard("5. Termux Plugin परमिशन और जाँच") {
                val diag = state.diagnostics
                StatusRow("Termux ऐप इंस्टॉल्ड", diag.termuxInstalled)
                StatusRow("RUN_COMMAND परमिशन", diag.termuxPermissionGranted)
                StatusRow("Storage एक्सेस (All Files)", diag.storagePermissionGranted)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRequestTermuxPermission) { Text("Termux Perm", fontSize = 11.5.sp) }
                    OutlinedButton(onClick = { openAllFilesSettings(context) }) { Text("Storage Perm", fontSize = 11.5.sp) }
                    Button(onClick = { viewModel.runTermuxTest() }, enabled = !diag.termuxTestRunning) {
                        Icon(Icons.Default.Terminal, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (diag.termuxTestRunning) "..." else "Test", fontSize = 11.5.sp)
                    }
                }

                diag.termuxTestResult?.let { out ->
                    Surface(color = StudioBg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(out, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = StudioTextPrimary, modifier = Modifier.padding(8.dp))
                    }
                }

                Text("Termux One-Time Setup कमांड:", fontSize = 11.5.sp, color = StudioTextMuted)
                Surface(color = StudioBg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(TermuxBridge.TERMUX_SETUP_SNIPPET, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = StudioAccent)
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("termux_setup", TermuxBridge.TERMUX_SETUP_SNIPPET))
                                Toast.makeText(context, "Setup कमांड कॉपी हो गया", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    state.editingProfile?.let { editing ->
        val isEditorTest = state.diagnostics.apiTestRunning &&
            state.diagnostics.apiTestProfileId == editing.id
        val editorTestResult = if (state.diagnostics.apiTestProfileId == editing.id) {
            state.diagnostics.apiTestResult
        } else null

        ApiProfileEditorDialog(
            profile = editing,
            isNew = state.isEditingNewProfile,
            testRunning = isEditorTest,
            testResult = editorTestResult,
            fetchModelsRunning = state.diagnostics.fetchModelsRunning,
            fetchModelsResult = state.diagnostics.fetchModelsResult,
            onApplyPreset = { viewModel.applyPresetToEditor(it) },
            onUpdate = { viewModel.updateEditingProfile(it) },
            onTest = { viewModel.runProfileTest(it) },
            onFetchModels = { viewModel.fetchModelsForEditor() },
            onSave = { viewModel.commitEditingProfile() },
            onDismiss = { viewModel.dismissProfileEditor() }
        )
    }

    if (state.showPasteImportDialog) {
        PasteApiJsonDialog(
            onImportJson = { viewModel.previewImportJson(it) },
            onDismiss = { viewModel.dismissPasteImportDialog() }
        )
    }

    state.pendingImportPreview?.let { preview ->
        ImportPreviewDialog(
            preview = preview,
            onConfirm = { mode -> viewModel.confirmImport(mode) },
            onDismiss = { viewModel.dismissImportPreview() }
        )
    }

    if (state.showExportDialog) {
        ExportApiDialog(
            profileCount = state.draft.profiles.size,
            includeKeys = state.exportIncludeKeys,
            onToggleIncludeKeys = { viewModel.setExportIncludeKeys(it) },
            onSaveFile = { exportFileLauncher.launch("gg_api_profiles.json") },
            onCopyJson = {
                val json = viewModel.buildExportJson()
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("gg_api_profiles", json))
                Toast.makeText(context, "API Profiles JSON कॉपी हो गया", Toast.LENGTH_SHORT).show()
                viewModel.dismissExportDialog()
            },
            onDismiss = { viewModel.dismissExportDialog() }
        )
    }
}

@Composable
private fun ProfileCard(
    profile: ApiProfile,
    isActive: Boolean,
    isTesting: Boolean,
    testResult: String?,
    canDelete: Boolean,
    onSelectActive: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = if (isActive) Color(0xFF122C42) else StudioSurfaceAlt,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isActive) Icons.Default.CheckCircle else Icons.Default.Error,
                    contentDescription = null,
                    tint = when {
                        isActive -> StudioAccent
                        profile.isConfigured -> StudioSuccess
                        else -> StudioError
                    },
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${profile.name} (${profile.apiMode.label})",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${profile.modelId.ifBlank { "No model" }} • Key: ${profile.maskedKey}",
                        fontSize = 11.sp,
                        color = StudioTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isActive) {
                    TextButton(onClick = onSelectActive, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("Use", fontSize = 11.5.sp, color = StudioAccent)
                    }
                } else {
                    Surface(color = Color(0xFF0C4A6E), shape = RoundedCornerShape(4.dp)) {
                        Text(
                            "ACTIVE",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFBAE6FD),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
                    Icon(Icons.Default.Edit, null, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Edit", fontSize = 11.sp)
                }
                TextButton(onClick = onTest, enabled = !isTesting, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
                    Text(if (isTesting) "Testing..." else "Test", fontSize = 11.sp)
                }
                TextButton(onClick = onDuplicate, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
                    Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Copy", fontSize = 11.sp)
                }
                Spacer(Modifier.weight(1f))
                if (canDelete) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, "Delete", tint = StudioError, modifier = Modifier.size(16.dp))
                    }
                }
            }
            testResult?.let { res ->
                Text(res, fontSize = 10.5.sp, color = if (res.startsWith("सफल")) StudioSuccess else StudioError)
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = StudioSurface, shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = StudioAccent)
            content()
        }
    }
}

@Composable
private fun StatusRow(label: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Error,
            contentDescription = null,
            tint = if (ok) StudioSuccess else StudioError,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 12.5.sp, color = StudioTextPrimary)
    }
}

private fun openAllFilesSettings(context: Context) {
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
            })
        } else {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            })
        }
    } catch (_: Exception) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
}

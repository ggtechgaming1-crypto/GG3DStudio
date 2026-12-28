package com.ggtech.scultastudio.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggtech.scultastudio.data.TermuxBridge
import com.ggtech.scultastudio.model.ApiPresets
import com.ggtech.scultastudio.ui.theme.*
import com.ggtech.scultastudio.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onRequestTermuxPermission: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showKey by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshPermissions()
    }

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
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = StudioTextPrimary
                        )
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
                Surface(color = StudioSurfaceAlt, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = msg,
                        color = StudioSuccess,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // ===== Section 1: API Provider Settings =====
            SectionCard("1. AI API कनेक्शन (OpenAI Compatible)") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ApiPresets.ALL.forEach { preset ->
                        FilterChip(
                            selected = state.draft.providerId == preset.id,
                            onClick = { viewModel.applyPreset(preset) },
                            label = { Text(preset.label, fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = state.draft.baseUrl,
                    onValueChange = { v -> viewModel.updateDraft { copy(baseUrl = v) } },
                    label = { Text("Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.draft.modelId,
                    onValueChange = { v -> viewModel.updateDraft { copy(modelId = v) } },
                    label = { Text("Model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.draft.apiKey,
                    onValueChange = { v -> viewModel.updateDraft { copy(apiKey = v) } },
                    label = {
                        Text(
                            if (state.draft.isLocalEndpoint) "API Key (Local के लिए optional)"
                            else "API Key"
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle API Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { viewModel.runApiTest() },
                        enabled = !state.diagnostics.apiTestRunning
                    ) {
                        Text(
                            if (state.diagnostics.apiTestRunning) "Testing..." else "Test API",
                            fontSize = 12.sp
                        )
                    }
                    Button(onClick = { viewModel.saveSettings() }) {
                        Text("Save Settings", fontSize = 12.sp)
                    }
                }

                state.diagnostics.apiTestResult?.let { result ->
                    Text(
                        text = result,
                        color = if (result.startsWith("सफल")) StudioSuccess else StudioError,
                        fontSize = 12.sp
                    )
                }
            }

            // ===== Section 2: Loop Breaker & Token Guards =====
            SectionCard("2. Loop Breaker & टोकन सुरक्षा") {
                Text(
                    text = "Max Auto-Retries (Hard Loop Breaker): ${state.draft.maxAutoAttempts}",
                    fontSize = 12.5.sp
                )
                Slider(
                    value = state.draft.maxAutoAttempts.toFloat(),
                    onValueChange = { v ->
                        viewModel.updateDraft { copy(maxAutoAttempts = v.toInt().coerceIn(1, 3)) }
                    },
                    valueRange = 1f..3f,
                    steps = 1
                )

                Text(
                    text = "Max Output Tokens Cap: ${state.draft.maxTokens}",
                    fontSize = 12.5.sp
                )
                Slider(
                    value = state.draft.maxTokens.toFloat(),
                    onValueChange = { v ->
                        viewModel.updateDraft { copy(maxTokens = (v.toInt() / 100) * 100) }
                    },
                    valueRange = 500f..4000f
                )

                Text(
                    text = "API History Window (Auto-Pruning): ${state.draft.historyWindowSize} messages",
                    fontSize = 12.5.sp
                )
                Slider(
                    value = state.draft.historyWindowSize.toFloat(),
                    onValueChange = { v ->
                        viewModel.updateDraft { copy(historyWindowSize = v.toInt().coerceIn(4, 24)) }
                    },
                    valueRange = 4f..24f
                )
            }

            // ===== Section 3: Sculta CLI & Workspace =====
            SectionCard("3. Sculta 3D CLI & Workspace") {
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
                        onClick = { viewModel.updateDraft { copy(cliCommandTemplate = "sculta {script} -o {output}") } },
                        label = { Text("sculta", fontSize = 11.sp) }
                    )
                    AssistChip(
                        onClick = { viewModel.updateDraft { copy(cliCommandTemplate = "npx sculta-3d {script} -o {output}") } },
                        label = { Text("npx sculta-3d", fontSize = 11.sp) }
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

            // ===== Section 4: Termux Plugin Permissions & Diagnostics =====
            SectionCard("4. Termux Plugin परमिशन और जाँच") {
                val diag = state.diagnostics
                StatusRow("Termux ऐप इंस्टॉल्ड", diag.termuxInstalled)
                StatusRow("RUN_COMMAND परमिशन", diag.termuxPermissionGranted)
                StatusRow("Storage एक्सेस (All Files)", diag.storagePermissionGranted)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onRequestTermuxPermission) {
                        Text("Termux Perm", fontSize = 11.5.sp)
                    }
                    OutlinedButton(onClick = { openAllFilesSettings(context) }) {
                        Text("Storage Perm", fontSize = 11.5.sp)
                    }
                    Button(
                        onClick = { viewModel.runTermuxTest() },
                        enabled = !diag.termuxTestRunning
                    ) {
                        Icon(Icons.Default.Terminal, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (diag.termuxTestRunning) "..." else "Test", fontSize = 11.5.sp)
                    }
                }

                diag.termuxTestResult?.let { out ->
                    Surface(
                        color = StudioBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = out,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            color = StudioTextPrimary,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                Text(
                    text = "Termux One-Time Setup कमांड:",
                    fontSize = 11.5.sp,
                    color = StudioTextMuted
                )
                Surface(
                    color = StudioBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(
                            text = TermuxBridge.TERMUX_SETUP_SNIPPET,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = StudioAccent
                        )
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(
                                    ClipData.newPlainText("termux_setup", TermuxBridge.TERMUX_SETUP_SNIPPET)
                                )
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
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = StudioSurface,
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp,
                color = StudioAccent
            )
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
        Text(text = label, fontSize = 12.5.sp, color = StudioTextPrimary)
    }
}

private fun openAllFilesSettings(context: Context) {
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        } else {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        }
    } catch (_: Exception) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
}

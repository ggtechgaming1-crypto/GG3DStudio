package com.ggtech.scultastudio.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ggtech.scultastudio.model.ApiMode
import com.ggtech.scultastudio.model.ApiPreset
import com.ggtech.scultastudio.model.ApiPresets
import com.ggtech.scultastudio.model.ApiProfile
import com.ggtech.scultastudio.ui.theme.StudioAccent
import com.ggtech.scultastudio.ui.theme.StudioError
import com.ggtech.scultastudio.ui.theme.StudioSuccess
import com.ggtech.scultastudio.ui.theme.StudioSurface
import com.ggtech.scultastudio.ui.theme.StudioTextMuted

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiProfileEditorDialog(
    profile: ApiProfile,
    isNew: Boolean,
    testRunning: Boolean,
    testResult: String?,
    fetchModelsRunning: Boolean,
    fetchModelsResult: String?,
    onApplyPreset: (ApiPreset) -> Unit,
    onUpdate: (ApiProfile.() -> ApiProfile) -> Unit,
    onTest: (ApiProfile) -> Unit,
    onFetchModels: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    var showKey by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = StudioSurface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isNew) "नया API Profile जोड़ें" else "API Profile एडिट करें",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = StudioAccent
                    )
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }

                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Quick Presets:", fontSize = 11.5.sp, color = StudioTextMuted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ApiPresets.ALL.forEach { preset ->
                            FilterChip(
                                selected = profile.providerId == preset.id && profile.apiMode == preset.apiMode,
                                onClick = { onApplyPreset(preset) },
                                label = { Text(preset.label, fontSize = 11.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = profile.name,
                        onValueChange = { v -> onUpdate { copy(name = v) } },
                        label = { Text("Profile Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("API Protocol Mode:", fontSize = 11.5.sp, color = StudioTextMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ApiMode.values().forEach { mode ->
                            FilterChip(
                                selected = profile.apiMode == mode,
                                onClick = { onUpdate { copy(apiMode = mode) } },
                                label = { Text(mode.label, fontSize = 11.5.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = profile.baseUrl,
                        onValueChange = { v -> onUpdate { copy(baseUrl = v) } },
                        label = { Text("Base URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = profile.apiKey,
                        onValueChange = { v -> onUpdate { copy(apiKey = v) } },
                        label = { Text(if (profile.isLocalEndpoint) "API Key (Local optional)" else "API Key") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle Key"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = profile.modelId,
                        onValueChange = { v -> onUpdate { copy(modelId = v) } },
                        label = { Text("Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (profile.availableModels.isNotEmpty()) {
                        Text("Models (tap to select):", fontSize = 11.sp, color = StudioTextMuted)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            profile.availableModels.take(25).forEach { m ->
                                FilterChip(
                                    selected = profile.modelId == m,
                                    onClick = { onUpdate { copy(modelId = m) } },
                                    label = { Text(m, fontSize = 10.5.sp) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onFetchModels, enabled = !fetchModelsRunning) {
                            Icon(Icons.Default.CloudDownload, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (fetchModelsRunning) "Fetching..." else "Fetch Models", fontSize = 11.5.sp)
                        }
                        OutlinedButton(onClick = { onTest(profile) }, enabled = !testRunning) {
                            Text(if (testRunning) "Testing..." else "Test", fontSize = 11.5.sp)
                        }
                    }

                    fetchModelsResult?.let { msg ->
                        Text(msg, fontSize = 11.5.sp, color = if (msg.startsWith("सफल")) StudioSuccess else StudioError)
                    }
                    testResult?.let { msg ->
                        Text(msg, fontSize = 11.5.sp, color = if (msg.startsWith("सफल")) StudioSuccess else StudioError)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Enabled (Fallback के लिए उपलब्ध)", fontSize = 12.5.sp)
                        Switch(checked = profile.enabled, onCheckedChange = { checked -> onUpdate { copy(enabled = checked) } })
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onSave,
                        enabled = profile.baseUrl.isNotBlank() && profile.modelId.isNotBlank()
                    ) {
                        Text("Save Profile")
                    }
                }
            }
        }
    }
}

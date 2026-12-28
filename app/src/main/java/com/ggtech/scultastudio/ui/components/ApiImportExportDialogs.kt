package com.ggtech.scultastudio.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggtech.scultastudio.model.ApiImportPreview
import com.ggtech.scultastudio.model.ImportMergeMode
import com.ggtech.scultastudio.ui.theme.StudioAccent
import com.ggtech.scultastudio.ui.theme.StudioBg
import com.ggtech.scultastudio.ui.theme.StudioError
import com.ggtech.scultastudio.ui.theme.StudioSuccess
import com.ggtech.scultastudio.ui.theme.StudioSurfaceAlt
import com.ggtech.scultastudio.ui.theme.StudioTextMuted

@Composable
fun PasteApiJsonDialog(
    onImportJson: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var jsonText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GG Code API JSON पेस्ट करें", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "GG Code से export किया हुआ JSON यहाँ paste करें (multi-profile, array, provider map या single object—सब auto-detect होगा)।",
                    fontSize = 12.sp,
                    color = StudioTextMuted
                )
                OutlinedButton(
                    onClick = {
                        val pasted = clipboard.getText()?.text.orEmpty()
                        if (pasted.isNotBlank()) jsonText = pasted
                    }
                ) {
                    Icon(Icons.Default.ContentPaste, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clipboard से पेस्ट करें", fontSize = 12.sp)
                }
                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    placeholder = {
                        Text(
                            "{\"profiles\":[{\"name\":\"Gemini\",\"baseUrl\":\"...\",\"apiKey\":\"...\",\"model\":\"gemini-2.5-flash\"}]}",
                            fontSize = 11.sp
                        )
                    },
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    ),
                    minLines = 5,
                    maxLines = 9,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onImportJson(jsonText) }, enabled = jsonText.isNotBlank()) {
                Text("Preview Import")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ImportPreviewDialog(
    preview: ApiImportPreview,
    onConfirm: (ImportMergeMode) -> Unit,
    onDismiss: () -> Unit
) {
    var mode by remember { mutableStateOf(ImportMergeMode.MERGE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("${preview.profiles.size} API Profile मिले", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Detected: ${preview.sourceFormatLabel}", fontSize = 11.sp, color = StudioAccent)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp)
                ) {
                    items(preview.profiles, key = { it.id }) { p ->
                        Surface(color = StudioSurfaceAlt, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text("${p.name} (${p.apiMode.label})", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                Text(
                                    text = "${p.modelId.ifBlank { "No model" }} • Key: ${p.maskedKey}",
                                    fontSize = 11.sp,
                                    color = if (p.isLocalEndpoint || p.apiKey.isNotBlank()) StudioSuccess else StudioError
                                )
                                Text(p.baseUrl, fontSize = 10.sp, color = StudioTextMuted)
                            }
                        }
                    }
                }

                preview.warnings.forEach { warn ->
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.Warning, null, tint = Color(0xFFFBBF24), modifier = Modifier.size(14.dp).padding(top = 2.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(warn, fontSize = 11.sp, color = Color(0xFFFDE68A))
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == ImportMergeMode.MERGE, onClick = { mode = ImportMergeMode.MERGE })
                    Text("Merge (मौजूदा रखें)", fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == ImportMergeMode.REPLACE, onClick = { mode = ImportMergeMode.REPLACE })
                    Text("Replace All (पुराने हटाएं)", fontSize = 12.sp)
                }
            }
        },
        confirmButton = { Button(onClick = { onConfirm(mode) }) { Text("Import करें") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ExportApiDialog(
    profileCount: Int,
    includeKeys: Boolean,
    onToggleIncludeKeys: (Boolean) -> Unit,
    onSaveFile: () -> Unit,
    onCopyJson: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("API Profiles Export ($profileCount)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = StudioBg, shape = RoundedCornerShape(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Include API Keys", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("GG Code में वापस import करने के लिए ON रखें।", fontSize = 11.sp, color = StudioTextMuted)
                        }
                        Switch(checked = includeKeys, onCheckedChange = onToggleIncludeKeys)
                    }
                }
                if (includeKeys) {
                    Text(
                        "इस JSON में असली API Keys रहेंगी—इसे किसी के साथ शेयर न करें।",
                        fontSize = 11.sp,
                        color = Color(0xFFFBBF24)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCopyJson, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy JSON", fontSize = 11.5.sp)
                    }
                    Button(onClick = onSaveFile, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Download, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save .json", fontSize = 11.5.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

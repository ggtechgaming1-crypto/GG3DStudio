package com.ggtech.scultastudio.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggtech.scultastudio.model.ChatMessage
import com.ggtech.scultastudio.model.MessageRole
import com.ggtech.scultastudio.ui.components.ModelsSheet
import com.ggtech.scultastudio.ui.components.ProfileSwitcherSheet
import com.ggtech.scultastudio.ui.components.ScultaWebPreview
import com.ggtech.scultastudio.ui.theme.*
import com.ggtech.scultastudio.viewmodel.StudioViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    workspacePath: String,
    onOpenSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var inputText by remember { mutableStateOf("") }
    var showModelsSheet by remember { mutableStateOf(false) }
    var showProfileSheet by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("model/gltf-binary")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = viewModel.exportCurrentGlb(context, uri)
                val msg = res.fold(
                    onSuccess = { "Export सफल: $it" },
                    onFailure = { "Export फेल: ${it.message}" }
                )
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Scaffold(
        containerColor = StudioBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioSurface,
                    titleContentColor = StudioTextPrimary
                ),
                title = {
                    Column(
                        modifier = Modifier.clickable(enabled = !state.isRunning) {
                            showProfileSheet = true
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("GG 3D Studio", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(5.dp))
                            Icon(Icons.Default.Lock, "Isolated", tint = StudioSuccess, modifier = Modifier.size(13.dp))
                        }
                        val tokenSuffix = if (state.sessionTokens.totalTokens > 0) {
                            " • Σ ${state.sessionTokens.totalTokens} tok"
                        } else ""
                        val subtitle = if (state.activeProfileName.isNotBlank()) {
                            "${state.activeProfileName} (${state.activeModelIdLabel})$tokenSuffix"
                        } else {
                            "Set/Import API in Settings"
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = subtitle,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (state.isApiConfigured) StudioAccent else StudioError,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Switch API Profile",
                                tint = if (state.isApiConfigured) StudioAccent else StudioError,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshSavedModels(); showModelsSheet = true }) {
                        Icon(Icons.Default.FolderOpen, "Models", tint = StudioTextPrimary)
                    }
                    IconButton(onClick = { viewModel.startNewChat() }) {
                        Icon(Icons.Default.AddComment, "New Chat", tint = StudioTextPrimary)
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, "Settings", tint = StudioAccent)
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
        ) {
            Box(modifier = Modifier.weight(0.48f).fillMaxWidth()) {
                ScultaWebPreview(
                    glbFile = state.currentGlbFile,
                    workspacePath = workspacePath,
                    previewVersion = state.previewVersion,
                    modifier = Modifier.fillMaxSize()
                )
                state.currentGlbFile?.let { file ->
                    val kb = (file.length() / 1024L).coerceAtLeast(1L)
                    Surface(
                        color = Color(0xCC111827),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                    ) {
                        Text("${file.name} • ${kb} KB", color = StudioTextPrimary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
                if (state.isRunning && state.attemptCounter > 0) {
                    Surface(
                        color = Color(0xDD0C4A6E),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                    ) {
                        Text(
                            text = "Attempt ${state.attemptCounter}/${state.maxAttempts}",
                            color = Color(0xFFBAE6FD),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = StudioBorder, thickness = 1.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioSurface)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(color = Color(0xFF132A24), shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = "Tool: generate_3d_model only",
                        color = StudioSuccess,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Button(
                    onClick = { exportLauncher.launch(state.currentGlbFile?.name ?: "model.glb") },
                    enabled = state.currentGlbFile != null && !state.isRunning,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export .GLB", fontSize = 11.5.sp)
                }
            }

            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                if (state.messages.size <= 1 && !state.isRunning) {
                    val starters = listOf("हैंडल वाला कप बनाओ", "लोहे की तलवार बनाओ", "टेबल लैंप बनाओ", "गेम बॉक्स क्रेट बनाओ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        starters.forEach { sample ->
                            SuggestionChip(
                                onClick = { viewModel.sendPrompt(sample) },
                                label = { Text(sample, fontSize = 11.5.sp) }
                            )
                        }
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        ChatBubble(msg = msg, context = context)
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("3D मॉडल या बदलाव लिखें...", fontSize = 13.sp, color = StudioTextMuted) },
                        maxLines = 3,
                        enabled = !state.isRunning,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(
                        onClick = {
                            if (state.isRunning) viewModel.cancelRun()
                            else {
                                val prompt = inputText
                                inputText = ""
                                viewModel.sendPrompt(prompt)
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (state.isRunning) StudioError else StudioAccent,
                            contentColor = Color(0xFF061622)
                        )
                    ) {
                        Icon(
                            imageVector = if (state.isRunning) Icons.Default.Close else Icons.Default.Send,
                            contentDescription = if (state.isRunning) "Stop" else "Send"
                        )
                    }
                }
            }
        }
    }

    if (showModelsSheet) {
        ModelsSheet(
            models = state.savedModels,
            onDismiss = { showModelsSheet = false },
            onSelect = { viewModel.selectModel(it) },
            onDelete = { viewModel.deleteModel(it) }
        )
    }

    if (showProfileSheet) {
        ProfileSwitcherSheet(
            profiles = state.profiles,
            activeProfileId = state.activeProfileId,
            autoFallbackOn429 = state.autoFallbackOn429,
            onSelect = { viewModel.switchActiveProfile(it.id) },
            onOpenSettings = onOpenSettings,
            onDismiss = { showProfileSheet = false }
        )
    }
}

@Composable
private fun ChatBubble(msg: ChatMessage, context: Context) {
    var showScript by remember { mutableStateOf(false) }
    val bgColor = when (msg.role) {
        MessageRole.USER -> Color(0xFF1D3B5C)
        MessageRole.ASSISTANT -> StudioSurfaceAlt
        MessageRole.TOOL_STATUS -> Color(0xFF132D26)
        MessageRole.ERROR -> Color(0xFF3A1A20)
    }
    val textColor = when (msg.role) {
        MessageRole.TOOL_STATUS -> Color(0xFF86EFAC)
        MessageRole.ERROR -> Color(0xFFFCA5A5)
        else -> StudioTextPrimary
    }
    val align = if (msg.role == MessageRole.USER) Alignment.End else Alignment.Start

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = align) {
        Surface(color = bgColor, shape = RoundedCornerShape(10.dp), modifier = Modifier.widthIn(max = 320.dp)) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                Text(msg.text, color = textColor, fontSize = 12.5.sp, lineHeight = 17.sp)
                if (!msg.attachedScript.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { showScript = !showScript }) {
                        Icon(Icons.Default.Code, null, tint = StudioAccent, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (showScript) "Sculta स्क्रिप्ट छिपाएं" else "Sculta स्क्रिप्ट देखें", color = StudioAccent, fontSize = 11.sp)
                    }
                    if (showScript) {
                        Spacer(Modifier.height(4.dp))
                        Surface(color = Color(0xFF0C0F16), shape = RoundedCornerShape(6.dp)) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(msg.attachedScript, color = Color(0xFFCBD5E1), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp)
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    TextButton(
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("sculta", msg.attachedScript))
                                            Toast.makeText(context, "स्क्रिप्ट कॉपी हुई", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(12.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text("Copy", fontSize = 10.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

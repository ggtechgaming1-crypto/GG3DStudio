package com.ggtech.scultastudio.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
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
import com.ggtech.scultastudio.model.StudioEngine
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

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            viewModel.attachReferenceImage(context, uri)
        }
    }

    val importGlbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importExternalGlb(context, uri)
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
                            if (state.activeEngine == StudioEngine.CLOUD_3D) onOpenSettings()
                            else showProfileSheet = true
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("GG 3D Studio", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = if (state.activeEngine == StudioEngine.CLOUD_3D) Color(0xFF0C4A6E) else Color(0xFF132A24),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = if (state.activeEngine == StudioEngine.CLOUD_3D) "CLOUD 3D" else "SCULTA",
                                    color = if (state.activeEngine == StudioEngine.CLOUD_3D) Color(0xFF7DD3FC) else StudioSuccess,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        val subtitle = if (state.activeEngine == StudioEngine.CLOUD_3D) {
                            if (state.isCloud3DConfigured) "${state.cloudProvider.label} • Ready"
                            else "${state.cloudProvider.label} • Key सेट करें"
                        } else {
                            val tok = if (state.sessionTokens.totalTokens > 0) " • Σ ${state.sessionTokens.totalTokens}" else ""
                            if (state.activeProfileName.isNotBlank()) "${state.activeProfileName} (${state.activeModelIdLabel})$tok"
                            else "Set Chat API in Settings"
                        }
                        val ok = if (state.activeEngine == StudioEngine.CLOUD_3D) state.isCloud3DConfigured else state.isApiConfigured
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = subtitle,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (ok) StudioAccent else StudioError,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = if (ok) StudioAccent else StudioError,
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
            // ===== TOP HALF (~46%): 360° Interactive 3D Preview =====
            Box(modifier = Modifier.weight(0.46f).fillMaxWidth()) {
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
                        Text(
                            "${file.name} • ${kb} KB",
                            color = StudioTextPrimary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Cloud 3D Live Progress Overlay
                state.cloudProgress?.let { prog ->
                    Surface(
                        color = Color(0xE60F172A),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(prog.stage, color = Color(0xFFBAE6FD), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                Text("${prog.percent}%", color = StudioAccent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            LinearProgressIndicator(
                                progress = { (prog.percent / 100f).coerceIn(0.03f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = StudioAccent,
                                trackColor = Color(0xFF1E293B)
                            )
                        }
                    }
                }

                // Sculta Attempt Counter Badge
                if (state.isRunning && state.activeEngine == StudioEngine.SCULTA_LOCAL && state.attemptCounter > 0) {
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

            // ===== ENGINE SWITCHER + GAME EXPORT BAR =====
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioSurface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = state.activeEngine == StudioEngine.CLOUD_3D,
                    onClick = { viewModel.switchEngine(StudioEngine.CLOUD_3D) },
                    enabled = !state.isRunning,
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(14.dp)) },
                    label = { Text("Cloud 3D", fontSize = 11.sp) },
                    modifier = Modifier.height(30.dp)
                )
                FilterChip(
                    selected = state.activeEngine == StudioEngine.SCULTA_LOCAL,
                    onClick = { viewModel.switchEngine(StudioEngine.SCULTA_LOCAL) },
                    enabled = !state.isRunning,
                    leadingIcon = { Icon(Icons.Default.Terminal, null, modifier = Modifier.size(14.dp)) },
                    label = { Text("Sculta", fontSize = 11.sp) },
                    modifier = Modifier.height(30.dp)
                )

                Button(
                    onClick = { exportLauncher.launch(state.currentGlbFile?.name ?: "model.glb") },
                    enabled = state.currentGlbFile != null && !state.isRunning,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Export .GLB", fontSize = 11.sp)
                }

                if (state.currentGlbFile != null) {
                    OutlinedButton(
                        onClick = {
                            val snippet = viewModel.buildThreeJsLoaderSnippet()
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("threejs_loader", snippet))
                            Toast.makeText(context, "Three.js loader कोड कॉपी हो गया", Toast.LENGTH_SHORT).show()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.Code, null, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Three.js", fontSize = 11.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            Toast.makeText(context, "Export की गई फाइल Mixamo पर अपलोड करके Fight Animations लें", Toast.LENGTH_LONG).show()
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.mixamo.com/")))
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.OpenInNew, null, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Mixamo", fontSize = 11.sp)
                    }
                }
            }

            // ===== BOTTOM HALF (~54%): Chat + Reference Photo + Input =====
            Column(
                modifier = Modifier
                    .weight(0.54f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                if (state.messages.size <= 1 && !state.isRunning) {
                    val starters = if (state.activeEngine == StudioEngine.CLOUD_3D) {
                        listOf(
                            "Armored fighting game warrior in A-pose, PBR metallic armor",
                            "Stylized fantasy fire sword, game-ready PBR",
                            "Cyberpunk street fighter character, full body A-pose"
                        )
                    } else {
                        listOf("लोहे और सोने की तलवार बनाओ", "लकड़ी का गेम बॉक्स क्रेट बनाओ", "हैंडल वाला कप बनाओ")
                    }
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
                                label = { Text(sample, fontSize = 11.sp, maxLines = 1) }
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

                // Attached Reference Image Preview Chip
                state.attachedImage?.let { img ->
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = Color(0xFF12324A),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Image, null, tint = StudioAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Reference Photo: ${img.displayName} (${img.sizeKb} KB)",
                                color = StudioTextPrimary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.clearReferenceImage() },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(Icons.Default.Close, "Remove Photo", tint = StudioError, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (state.activeEngine == StudioEngine.CLOUD_3D) {
                        IconButton(
                            onClick = { imagePickerLauncher.launch("image/*") },
                            enabled = !state.isRunning
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = "Attach Reference Photo",
                                tint = if (state.attachedImage != null) StudioSuccess else StudioAccent
                            )
                        }
                    }

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                text = if (state.activeEngine == StudioEngine.CLOUD_3D) {
                                    if (state.attachedImage != null) "ऑप्शनल नोट लिखें या सीधा Send दबाएँ..."
                                    else "प्रॉम्प्ट पेस्ट करें या फोटो अटैच करें..."
                                } else {
                                    "Sculta मॉडल प्रॉम्प्ट लिखें..."
                                },
                                fontSize = 12.5.sp,
                                color = StudioTextMuted
                            )
                        },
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
            onImportExternalGlb = {
                importGlbLauncher.launch(arrayOf("model/gltf-binary", "application/octet-stream", "*/*"))
            },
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

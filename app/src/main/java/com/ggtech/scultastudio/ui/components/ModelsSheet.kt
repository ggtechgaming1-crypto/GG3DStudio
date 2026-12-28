package com.ggtech.scultastudio.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggtech.scultastudio.model.GlbModelItem
import com.ggtech.scultastudio.ui.theme.StudioAccent
import com.ggtech.scultastudio.ui.theme.StudioError
import com.ggtech.scultastudio.ui.theme.StudioSurfaceAlt
import com.ggtech.scultastudio.ui.theme.StudioTextMuted
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsSheet(
    models: List<GlbModelItem>,
    onDismiss: () -> Unit,
    onSelect: (GlbModelItem) -> Unit,
    onDelete: (GlbModelItem) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "सेव किए गए 3D मॉडल्स (${models.size})",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Spacer(Modifier.height(10.dp))

            if (models.isEmpty()) {
                Text(
                    text = "अभी sculta_workspace में कोई .glb फाइल नहीं है।",
                    color = StudioTextMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 360.dp)
                ) {
                    items(models, key = { it.glbFile.absolutePath }) { item ->
                        Surface(
                            color = StudioSurfaceAlt,
                            shape = RoundedCornerShape(10.dp),
                            onClick = {
                                onSelect(item)
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ViewInAr,
                                    contentDescription = null,
                                    tint = StudioAccent,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.5.sp
                                    )
                                    val kb = (item.sizeBytes / 1024L).coerceAtLeast(1L)
                                    val time = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                                        .format(Date(item.lastModified))
                                    Text(
                                        text = "$kb KB • $time",
                                        color = StudioTextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                IconButton(onClick = { onDelete(item) }) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete",
                                        tint = StudioError,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

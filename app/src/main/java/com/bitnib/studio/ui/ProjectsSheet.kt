package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.engine.NativeEngine
import com.bitnib.studio.storage.AutosaveManager
import com.bitnib.studio.storage.SavedProjectItem
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsSheet(
    vm: StudioViewModel,
    onLoaded: () -> Unit,
    onDismiss: () -> Unit,
    onNewSprite: () -> Unit = {}
) {
    val context = LocalContext.current
    var saveName by remember { mutableStateOf("sprite_${System.currentTimeMillis() % 10000}") }
    var projects by remember { mutableStateOf(AutosaveManager.listProjects(context)) }
    var searchQuery by remember { mutableStateOf("") }
    var sortByRecent by remember { mutableStateOf(true) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }

    val filtered = remember(projects, searchQuery, sortByRecent) {
        val q = searchQuery.trim()
        val list = if (q.isEmpty()) projects else projects.filter { it.name.contains(q, ignoreCase = true) }
        if (sortByRecent) list.sortedByDescending { it.lastModifiedMs } else list.sortedBy { it.name.lowercase() }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .width(StudioTokens.DialogWidth)
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                // Header row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Projects", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close projects", tint = StudioColors.TextMuted)
                    }
                }

                // Search + sort
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        placeholder = { Text("Search projects...", fontSize = 11.sp) },
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                        modifier = Modifier.weight(1f).height(52.dp)
                    )
                    Box {
                        Text(
                            if (sortByRecent) "Recent ▾" else "Name ▾",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = StudioColors.TextPrimary,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(StudioTokens.CardShape)
                                .background(StudioColors.PanelElevated)
                                .border(StudioTokens.FlatOutline, StudioColors.Border, StudioTokens.CardShape)
                                .clickable { sortMenuOpen = true }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                        DropdownMenu(
                            expanded = sortMenuOpen,
                            onDismissRequest = { sortMenuOpen = false },
                            containerColor = StudioColors.Panel
                        ) {
                            DropdownMenuItem(
                                text = { Text("Recent", fontSize = 12.sp) },
                                onClick = {
                                    sortByRecent = true
                                    sortMenuOpen = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Name", fontSize = 12.sp) },
                                onClick = {
                                    sortByRecent = false
                                    sortMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                // Save current canvas as a named project
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = saveName,
                        onValueChange = { saveName = it },
                        label = { Text("Save Current As", fontSize = 10.sp) },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                        modifier = Modifier.weight(1f).height(52.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = {
                            if (AutosaveManager.saveProject(context, saveName, NativeEngine)) {
                                projects = AutosaveManager.listProjects(context)
                                vm.showStatus("Saved '$saveName.aseprite'")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save", fontSize = 11.sp)
                    }
                }

                Spacer(Modifier.height(8.dp))
                if (filtered.isEmpty()) {
                    Text(
                        if (projects.isEmpty()) "No saved projects yet. Your active canvas is automatically backed up."
                        else "No projects match \"$searchQuery\".",
                        color = StudioColors.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                    Spacer(Modifier.height(24.dp))
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                    ) {
                        items(filtered, key = { it.fileName }) { item ->
                            ProjectCard(
                                item = item,
                                dateText = dateFmt.format(Date(item.lastModifiedMs)),
                                onOpen = {
                                    if (AutosaveManager.loadProject(context, item.fileName, NativeEngine)) {
                                        vm.refreshSpriteState()
                                        vm.showStatus("Opened '${item.name}'")
                                        onLoaded()
                                        onDismiss()
                                    }
                                },
                                onDuplicate = {
                                    val dir = File(context.filesDir, "projects")
                                    val src = File(dir, item.fileName)
                                    val dot = item.fileName.lastIndexOf('.')
                                    val base = if (dot > 0) item.fileName.substring(0, dot) else item.fileName
                                    val ext = if (dot > 0) item.fileName.substring(dot) else ""
                                    var copyName = "${base}_copy$ext"
                                    var n = 2
                                    while (File(dir, copyName).exists()) {
                                        copyName = "${base}_copy$n$ext"
                                        n++
                                    }
                                    runCatching {
                                        if (!dir.exists()) dir.mkdirs()
                                        src.copyTo(File(dir, copyName), overwrite = false)
                                    }.onSuccess {
                                        projects = AutosaveManager.listProjects(context)
                                        vm.showStatus("Duplicated '${item.name}'")
                                    }
                                },
                                onDelete = {
                                    AutosaveManager.deleteProject(context, item.fileName)
                                    projects = AutosaveManager.listProjects(context)
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                // Coral-Orange FAB: start a brand new canvas.
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(StudioTokens.CornerRadius))
                            .background(StudioColors.AccentPrimary)
                            .clickable {
                                onDismiss()
                                onNewSprite()
                            }
                            .padding(horizontal = 16.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "New Project",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ProjectCard(
    item: SavedProjectItem,
    dateText: String,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(StudioTokens.CardShape)
            .background(StudioColors.PanelElevated)
            .border(StudioTokens.FlatOutline, StudioColors.Border, StudioTokens.CardShape)
            .clickable { onOpen() }
            .padding(6.dp)
    ) {
        // Thumbnail field (aseprite project files are not raster-previewed here).
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(StudioColors.Bg)
                .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(6.dp))
        ) {
            Icon(Icons.Default.Image, contentDescription = null, tint = StudioColors.TextMuted, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(
            item.name,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.5.sp,
            color = StudioColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${item.sizeBytes} bytes",
            fontSize = 9.5.sp,
            color = StudioColors.TextMuted,
            maxLines = 1
        )
        Text(
            "Edited: $dateText",
            fontSize = 9.5.sp,
            color = StudioColors.TextMuted,
            maxLines = 1
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(onClick = onDuplicate, modifier = Modifier.size(26.dp)) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = "Duplicate ${item.name}",
                    tint = StudioColors.TextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete ${item.name}",
                    tint = StudioColors.StatusErr,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

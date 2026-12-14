package com.clearscanner.app.ui.list

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.clearscanner.app.data.settings.SortField
import com.clearscanner.app.ui.components.DarkPopupMenu
import com.clearscanner.app.ui.components.PopupMenuEntry
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerAccent
import com.clearscanner.app.ui.theme.ScannerDivider
import com.clearscanner.app.ui.theme.ScannerSurface
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentGridTile(
    item: DocumentListItem,
    selected: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menuEntries: List<PopupMenuEntry> = emptyList()
) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .background(if (selected == true) ScannerAccent.copy(alpha = 0.18f) else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (selected == null && menuEntries.isNotEmpty()) menuOpen = true else onLongClick() }
            )
            .padding(8.dp)
    ) {
        Box {
            DarkPopupMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, entries = menuEntries)
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(0.72f).background(Color.White).border(1.dp, Color(0xFF555555)),
                contentAlignment = Alignment.Center
            ) {
                if (item.thumbnailPath != null) {
                    AsyncImage(model = File(item.thumbnailPath), contentDescription = null, contentScale = ContentScale.Fit)
                }
            }
            if (selected != null) {
                Checkbox(checked = selected, onCheckedChange = { onClick() }, modifier = Modifier.align(Alignment.TopEnd))
            }
        }
        Text(item.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Text("${item.pageCount} · ${item.fileSizeLabel}", color = OnScannerSecondary, fontSize = 13.sp)
    }
}

@Composable
fun FolderRow(folder: FolderListItem, onClick: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(width = 120.dp, height = 56.dp).background(ScannerSurface), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(40.dp), tint = ScannerAccent)
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(folder.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${folder.documentCount} مستند", color = OnScannerSecondary)
        }
        Box {
            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "خيارات") }
            DarkPopupMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                entries = listOf(
                    PopupMenuEntry.Item(Icons.Outlined.DriveFileRenameOutline, "إعادة تسمية", onRename),
                    PopupMenuEntry.Item(Icons.Outlined.Delete, "حذف المجلد", onDelete)
                )
            )
        }
    }
}

@Composable
fun SortDialog(field: SortField, ascending: Boolean, onApply: (SortField, Boolean) -> Unit, onDismiss: () -> Unit) {
    var f by remember { mutableStateOf(field) }
    var asc by remember { mutableStateOf(ascending) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ترتيب") },
        text = {
            Column {
                SortField.entries.forEach { option ->
                    Row(Modifier.fillMaxWidth().clickable { f = option }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = f == option, onClick = { f = option })
                        Text(option.label)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("تصاعدي", modifier = Modifier.weight(1f))
                    Switch(checked = asc, onCheckedChange = { asc = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(f, asc) }) { Text("تطبيق") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun NameDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun MoveToFolderDialog(
    folders: List<FolderListItem>,
    currentFolderId: Long?,
    onPick: (Long?) -> Unit,
    onNewFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("نقل إلى مجلد") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (currentFolderId != null) {
                    Row(Modifier.fillMaxWidth().clickable { onPick(null) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Home, contentDescription = null)
                        Text("مستنداتي (خارج المجلدات)", modifier = Modifier.padding(start = 12.dp))
                    }
                }
                folders.filter { it.id != currentFolderId }.forEach { folder ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(folder.id) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = ScannerAccent)
                        Text(folder.name, modifier = Modifier.padding(start = 12.dp))
                    }
                }
                if (folders.isEmpty()) Text("لا توجد مجلدات بعد", color = OnScannerSecondary)
            }
        },
        confirmButton = { TextButton(onClick = onNewFolder) { Text("مجلد جديد") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun ListDivider() {
    androidx.compose.material3.HorizontalDivider(color = ScannerDivider, thickness = 1.dp)
}

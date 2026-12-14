package com.clearscanner.app.ui.list

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.clearscanner.app.ui.components.DarkPopupMenu
import com.clearscanner.app.ui.components.PopupMenuEntry
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerAccent
import java.io.File

/**
 * Row order is start→end, i.e. right→left in the Arabic RTL layout: thumbnail, text, ⋮.
 * [selected] is null outside selection mode; then the ⋮ menu is replaced by a check box.
 * Outside selection mode a long-press opens the same menu as ⋮ (as in the original).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentListRow(
    item: DocumentListItem,
    onClick: () -> Unit,
    menuEntries: List<PopupMenuEntry>,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected == true) ScannerAccent.copy(alpha = 0.18f) else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (selected == null && menuEntries.isNotEmpty()) menuOpen = true else onLongClick?.invoke() }
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 120.dp, height = 68.dp)
                .background(Color.White)
                .border(1.dp, Color(0xFF555555)),
            contentAlignment = Alignment.Center
        ) {
            if (item.thumbnailPath != null) {
                AsyncImage(
                    model = File(item.thumbnailPath),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Icon(Icons.Outlined.Description, contentDescription = null, tint = Color.Gray)
            }
        }

        Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                text = item.title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.fileSizeLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnScannerSecondary
                )
                PageCountChip(item.pageCount)
            }
            Text(
                text = item.dateLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = OnScannerSecondary
            )
        }

        if (selected != null) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
        } else if (menuEntries.isNotEmpty()) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "خيارات")
                }
                DarkPopupMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, entries = menuEntries)
            }
        }
    }
}

@Composable
private fun PageCountChip(count: Int) {
    Box(
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .border(1.dp, OnScannerSecondary, RoundedCornerShape(3.dp))
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = count.toString(), style = MaterialTheme.typography.labelMedium, color = OnScannerSecondary)
    }
}

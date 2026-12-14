package com.clearscanner.app.ui.reorder

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Deselect
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.clearscanner.app.ui.theme.OnScannerPrimary
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerAccent
import com.clearscanner.app.ui.theme.ScannerBackground
import com.clearscanner.app.ui.theme.ScannerDivider
import com.clearscanner.app.ui.theme.ScannerSurface
import com.clearscanner.app.ui.theme.ScannerToolbar
import java.io.File

/**
 * "ترتيب الصفحات": thumbnails in a grid. Tap pages to select any number of them, then move them with
 * the bottom bar or by long-pressing and dragging (a selected page drags the whole selection, an
 * unselected one moves alone). ✓ saves, back discards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageOrderScreen(
    onBack: () -> Unit,
    onSaved: (remainingPages: Int) -> Unit,
    viewModel: PageOrderViewModel = hiltViewModel()
) {
    val pages by viewModel.pages.collectAsState()
    val selected by viewModel.selected.collectAsState()
    val saving by viewModel.saving.collectAsState()
    var confirmDiscard by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<Long?>(null) }
    var showMoveTo by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val latestPages by rememberUpdatedState(pages)

    val canMoveBack = pages.indices.any { it > 0 && pages[it].id in selected && pages[it - 1].id !in selected }
    val canMoveForward = pages.indices.any { it < pages.lastIndex && pages[it].id in selected && pages[it + 1].id !in selected }
    val allSelected = pages.isNotEmpty() && selected.size == pages.size

    fun requestBack() { if (viewModel.changed) confirmDiscard = true else onBack() }
    BackHandler(onBack = ::requestBack)

    Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
        TopAppBar(
            title = {
                Text(if (selected.isEmpty()) "ترتيب الصفحات (${pages.size})" else "${selected.size} محددة من ${pages.size}")
            },
            navigationIcon = {
                IconButton(onClick = ::requestBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع") }
            },
            actions = {
                IconButton(onClick = { if (allSelected) viewModel.clearSelection() else viewModel.selectAll() }, enabled = pages.isNotEmpty()) {
                    Icon(
                        if (allSelected) Icons.Outlined.Deselect else Icons.Outlined.SelectAll,
                        contentDescription = if (allSelected) "إلغاء التحديد" else "تحديد الكل"
                    )
                }
                IconButton(onClick = { viewModel.save(onSaved) }, enabled = !saving) {
                    Icon(Icons.Outlined.Check, contentDescription = "حفظ الترتيب")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ScannerToolbar)
        )
        Text(
            "اضغط على الصفحات لتحديدها (يمكن تحديد أكثر من صفحة)، ثم حرّكها بالأزرار أو بالضغط المطوّل والسحب",
            color = OnScannerSecondary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.contains(offset) }
                            dragging = hit?.key as? Long
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val id = dragging ?: return@detectDragGesturesAfterLongPress
                            val target = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.contains(change.position) }
                            val from = latestPages.indexOfFirst { it.id == id }
                            val targetId = target?.key as? Long
                            if (target != null && targetId != null && from >= 0 && target.index != from) {
                                val group = viewModel.selected.value
                                if (id in group && group.size > 1) viewModel.moveGroupNear(id, targetId)
                                else viewModel.move(from, target.index)
                            }
                        },
                        onDragEnd = { dragging = null },
                        onDragCancel = { dragging = null }
                    )
                }
        ) {
            itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                val isSelected = page.id in selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(ScannerSurface)
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) ScannerAccent else ScannerDivider,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .clickable { viewModel.toggleSelect(page.id) }
                ) {
                    AsyncImage(
                        model = File(page.imagePath),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().aspectRatio(0.72f).background(Color.White)
                    )
                    Text(
                        text = "${index + 1}",
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .background(Color(0xCC000000))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                    if (isSelected) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = "محددة",
                            tint = ScannerAccent,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(26.dp)
                                .background(Color.White, CircleShape)
                        )
                    }
                }
            }
        }

        if (selected.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().background(ScannerToolbar).navigationBarsPadding().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(onClick = viewModel::moveSelectedToStart, enabled = canMoveBack) {
                    Icon(Icons.Outlined.FirstPage, contentDescription = "إلى البداية", tint = OnScannerPrimary)
                }
                IconButton(onClick = { viewModel.moveSelected(-1) }, enabled = canMoveBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "تقديم", tint = OnScannerPrimary)
                }
                IconButton(onClick = { viewModel.moveSelected(1) }, enabled = canMoveForward) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "تأخير", tint = OnScannerPrimary)
                }
                IconButton(onClick = viewModel::moveSelectedToEnd, enabled = canMoveForward) {
                    Icon(Icons.Outlined.LastPage, contentDescription = "إلى النهاية", tint = OnScannerPrimary)
                }
                IconButton(onClick = { showMoveTo = true }) {
                    Icon(Icons.Outlined.SwapVert, contentDescription = "نقل إلى رقم", tint = OnScannerPrimary)
                }
                IconButton(onClick = viewModel::deleteSelected) {
                    Icon(Icons.Outlined.Delete, contentDescription = "حذف المحدد", tint = OnScannerPrimary)
                }
            }
        }
    }

    if (showMoveTo) {
        var text by remember { mutableStateOf("") }
        val position = text.toIntOrNull()
        AlertDialog(
            onDismissRequest = { showMoveTo = false },
            title = { Text("نقل ${selected.size} صفحة إلى رقم") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter(Char::isDigit).take(4) },
                    label = { Text("رقم الصفحة (1 – ${pages.size})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { position?.let { viewModel.moveSelectedTo(it) }; showMoveTo = false },
                    enabled = position != null && position >= 1
                ) { Text("نقل") }
            },
            dismissButton = { TextButton(onClick = { showMoveTo = false }) { Text("إلغاء") } }
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("تجاهل التغييرات؟") },
            text = { Text("لن يُحفظ الترتيب الجديد.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onBack() }) { Text("تجاهل") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("متابعة التعديل") } }
        )
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridItemInfo.contains(p: androidx.compose.ui.geometry.Offset): Boolean =
    p.x >= offset.x && p.x < offset.x + size.width && p.y >= offset.y && p.y < offset.y + size.height

package com.clearscanner.app.capture.filter

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.AutoFixOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearscanner.app.capture.CaptureBottomBar
import com.clearscanner.app.capture.CaptureSessionState
import com.clearscanner.app.capture.ToolIcon
import com.clearscanner.app.imaging.ScanMode
import com.clearscanner.app.ui.theme.OnScannerPrimary
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerBackground
import com.clearscanner.app.ui.theme.ScannerDivider
import com.clearscanner.app.ui.theme.ScannerTeal
import com.clearscanner.app.ui.theme.ScannerToolbar

/** Start-to-end order as it appears in the reference (RTL: الأصلي is rightmost). */
private val chipOrder = listOf(ScanMode.ORIGINAL, ScanMode.LIGHTEN, ScanMode.DOCUMENT, ScanMode.DOCUMENT_STRONG)

private fun ScanMode.icon(): ImageVector = when (this) {
    ScanMode.ORIGINAL -> Icons.Outlined.PhotoLibrary
    ScanMode.LIGHTEN -> Icons.Outlined.Image
    ScanMode.DOCUMENT -> Icons.Outlined.Description
    ScanMode.DOCUMENT_STRONG -> Icons.Outlined.AutoFixHigh
}

@Composable
fun FilterSelectScreen(
    state: CaptureSessionState,
    onSelectMode: (ScanMode) -> Unit,
    onToggleColor: () -> Unit,
    onAdjust: (brightness: Float, contrast: Float) -> Unit,
    onResetEdits: () -> Unit,
    onRotate: (clockwise: Boolean) -> Unit,
    onRecrop: () -> Unit,
    onConfirm: () -> Unit
) {
    var showAdjust by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ScannerToolbar)
                .statusBarsPadding()
                .height(84.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            chipOrder.forEach { mode ->
                FilterChip(mode.icon(), mode.label, selected = state.mode == mode, onClick = { onSelectMode(mode) })
            }
            Box(modifier = Modifier.weight(1f))
            VerticalDivider(modifier = Modifier.fillMaxHeight().padding(vertical = 8.dp), color = ScannerDivider)
            // Independent colour toggle, as in the reference: shows the current state (ملوّن / رمادي).
            FilterChip(
                icon = if (state.colored) Icons.Outlined.Palette else Icons.Outlined.Contrast,
                label = if (state.colored) "ملوّن" else "رمادي",
                selected = false,
                onClick = onToggleColor
            )
        }

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            val preview = state.filterPreview
            if (preview != null) {
                Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (preview == null || state.busy) CircularProgressIndicator()
        }

        CaptureBottomBar(onConfirm = onConfirm, confirmEnabled = !state.busy && state.filterPreview != null) {
            ToolIcon(Icons.Outlined.Crop, "قص", onRecrop)
            ToolIcon(Icons.Outlined.RotateLeft, "تدوير لليسار", { onRotate(false) })
            ToolIcon(Icons.Outlined.RotateRight, "تدوير لليمين", { onRotate(true) })
            ToolIcon(Icons.Outlined.AutoFixOff, "مسح التعديلات", onResetEdits)
            ToolIcon(Icons.Outlined.Tune, "السطوع والتباين", { showAdjust = true })
        }
    }

    if (showAdjust) {
        AdjustDialog(
            brightness = state.brightness,
            contrast = state.contrast,
            onChange = onAdjust,
            onDismiss = { showAdjust = false }
        )
    }
}

@Composable
private fun FilterChip(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(68.dp)
            .fillMaxHeight()
            .background(if (selected) ScannerTeal else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(34.dp), tint = if (selected) Color.White else OnScannerPrimary)
        Text(text = label, fontSize = 15.sp, color = if (selected) Color.White else OnScannerPrimary)
    }
}

@Composable
private fun AdjustDialog(
    brightness: Float,
    contrast: Float,
    onChange: (Float, Float) -> Unit,
    onDismiss: () -> Unit
) {
    var b by remember { mutableFloatStateOf(brightness) }
    var c by remember { mutableFloatStateOf(contrast) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("السطوع والتباين") },
        text = {
            Column {
                Text("السطوع", color = OnScannerSecondary)
                Slider(value = b, onValueChange = { b = it }, onValueChangeFinished = { onChange(b, c) }, valueRange = -80f..80f)
                Text("التباين", color = OnScannerSecondary)
                Slider(value = c, onValueChange = { c = it }, onValueChangeFinished = { onChange(b, c) }, valueRange = 0.5f..2f)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("تم") } },
        dismissButton = {
            TextButton(onClick = { b = 0f; c = 1f; onChange(0f, 1f) }) { Text("إعادة ضبط") }
        }
    )
}

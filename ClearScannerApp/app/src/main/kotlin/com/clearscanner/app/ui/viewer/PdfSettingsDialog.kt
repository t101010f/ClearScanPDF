package com.clearscanner.app.ui.viewer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.clearscanner.app.data.local.db.entity.PdfPageSize

@Composable
fun PdfSettingsDialog(
    currentPageSize: PdfPageSize,
    currentQuality: Int,
    onDismiss: () -> Unit,
    onConfirm: (PdfPageSize, Int) -> Unit
) {
    var pageSize by remember { mutableStateOf(currentPageSize) }
    var quality by remember { mutableFloatStateOf(currentQuality.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعدادات PDF") },
        text = {
            Column {
                PdfPageSize.entries.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = pageSize == option,
                            onClick = { pageSize = option }
                        )
                        Text(text = option.label)
                    }
                }
                Text(text = "الجودة: ${quality.toInt()}%")
                Slider(value = quality, onValueChange = { quality = it }, valueRange = 10f..100f)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pageSize, quality.toInt()) }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

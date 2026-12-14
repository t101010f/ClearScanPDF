package com.clearscanner.app.signature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.InvertColors
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearscanner.app.ui.theme.OnScannerPrimary
import com.clearscanner.app.ui.theme.ScannerDivider
import com.clearscanner.app.ui.theme.ScannerTeal
import com.clearscanner.app.ui.theme.ScannerToolbar

/** Pen settings panel matching the reference markup screen: size, colours, opacity, eraser, تم. */
@Composable
fun PenPanel(
    state: AnnotationUiState,
    onSize: (Float) -> Unit,
    onOpacity: (Int) -> Unit,
    onColor: (Int) -> Unit,
    onCustomColor: () -> Unit,
    onEyedropper: () -> Unit,
    onEraser: () -> Unit,
    onDone: () -> Unit
) {
    val sliderColors = SliderDefaults.colors(thumbColor = ScannerTeal, activeTrackColor = ScannerTeal)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ScannerToolbar)
            .navigationBarsPadding()
            .height(220.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.SpaceEvenly) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("الحجم", fontSize = 17.sp)
                Slider(
                    value = state.brushSize,
                    onValueChange = onSize,
                    valueRange = BRUSH_SIZE_MIN..BRUSH_SIZE_MAX,
                    colors = sliderColors,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Text(state.brushSize.toInt().toString(), fontSize = 17.sp, modifier = Modifier.width(36.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(state.palette) { color ->
                        val selected = color == state.brushColor && state.mode != ToolMode.ERASER
                        Box(
                            modifier = Modifier
                                .size(if (selected) 52.dp else 44.dp)
                                .border(if (selected) 3.dp else 0.dp, OnScannerPrimary, CircleShape)
                                .padding(if (selected) 4.dp else 0.dp)
                                .background(Color(color), CircleShape)
                                .border(1.dp, Color(0x55FFFFFF), CircleShape)
                                .clickable { onColor(color) }
                        )
                    }
                }
                IconButton(onClick = onCustomColor) { Icon(Icons.Outlined.Palette, contentDescription = "لون مخصص", modifier = Modifier.size(30.dp)) }
                IconButton(onClick = onEyedropper) {
                    Icon(
                        Icons.Outlined.Colorize,
                        contentDescription = "التقاط لون من الصورة",
                        tint = if (state.mode == ToolMode.EYEDROPPER) ScannerTeal else OnScannerPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.InvertColors, contentDescription = "الشفافية")
                Slider(
                    value = state.brushOpacity.toFloat(),
                    onValueChange = { onOpacity(it.toInt()) },
                    valueRange = 0f..100f,
                    colors = sliderColors,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Text(state.brushOpacity.toString(), fontSize = 17.sp, modifier = Modifier.width(36.dp))
            }
        }
        VerticalDivider(modifier = Modifier.fillMaxHeight(), color = ScannerDivider, thickness = 2.dp)
        Column(
            modifier = Modifier.width(88.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            IconButton(onClick = onEraser, modifier = Modifier.size(56.dp)) {
                Icon(
                    Icons.Outlined.CleaningServices,
                    contentDescription = "ممحاة",
                    tint = if (state.mode == ToolMode.ERASER) ScannerTeal else OnScannerPrimary,
                    modifier = Modifier.size(34.dp)
                )
            }
            Text("تم", fontSize = 20.sp, modifier = Modifier.clickable(onClick = onDone).padding(12.dp))
        }
    }
}

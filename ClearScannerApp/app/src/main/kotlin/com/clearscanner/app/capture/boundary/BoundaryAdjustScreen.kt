package com.clearscanner.app.capture.boundary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.clearscanner.app.capture.CaptureBottomBar
import com.clearscanner.app.capture.CaptureSessionState
import com.clearscanner.app.capture.CaptureTopBar
import com.clearscanner.app.capture.ToolIcon
import com.clearscanner.app.ui.theme.ScannerBackground

@Composable
fun BoundaryAdjustScreen(
    state: CaptureSessionState,
    onCornersChange: (List<android.graphics.PointF>) -> Unit,
    onRotate: (clockwise: Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onResetSelection: () -> Unit,
    onConfirm: () -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
        CaptureTopBar(title = "ضبط الحدود", onBack = onBack)

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            val source = state.source
            if (source != null && state.corners.size == 4) {
                QuadOverlay(
                    bitmap = source,
                    corners = state.corners,
                    onCornersChange = onCornersChange,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (state.busy) CircularProgressIndicator()
        }

        CaptureBottomBar(onConfirm = onConfirm, confirmEnabled = state.cornersUsable && !state.busy) {
            ToolIcon(Icons.Outlined.FullscreenExit, "التحديد التلقائي", onResetSelection)
            ToolIcon(Icons.Outlined.Fullscreen, "تحديد الصورة كاملة", onSelectAll)
            ToolIcon(Icons.Outlined.RotateLeft, "تدوير لليسار", { onRotate(false) })
            ToolIcon(Icons.Outlined.RotateRight, "تدوير لليمين", { onRotate(true) })
        }
    }
}

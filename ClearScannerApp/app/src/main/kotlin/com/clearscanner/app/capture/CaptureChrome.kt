package com.clearscanner.app.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearscanner.app.ui.theme.OnScannerPrimary
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerToolbar

@Composable
fun CaptureTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ScannerToolbar)
            .statusBarsPadding()
            .height(64.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع")
        }
        Text(
            text = title,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
        )
        actions()
    }
}

/** Dark bottom toolbar: tool icons on the start side, a large confirm check on the end side. */
@Composable
fun CaptureBottomBar(
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    tools: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ScannerToolbar)
            .navigationBarsPadding()
            .height(80.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tools()
        Box(modifier = Modifier.weight(1f))
        IconButton(onClick = onConfirm, enabled = confirmEnabled, modifier = Modifier.size(64.dp)) {
            Icon(
                Icons.Outlined.Check,
                contentDescription = "تأكيد",
                modifier = Modifier.size(44.dp),
                tint = if (confirmEnabled) OnScannerPrimary else OnScannerSecondary
            )
        }
    }
}

@Composable
fun ToolIcon(icon: ImageVector, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) {
        Icon(
            icon,
            contentDescription = description,
            modifier = Modifier.size(34.dp),
            tint = if (enabled) OnScannerPrimary else OnScannerSecondary
        )
    }
}

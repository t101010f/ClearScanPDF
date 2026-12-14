package com.clearscanner.app.ui.drawer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.RestorePage
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clearscanner.app.BuildConfig
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerDivider
import com.clearscanner.app.ui.theme.ScannerSurface
import com.clearscanner.app.ui.theme.WordmarkTextStyle

data class DrawerAction(
    val icon: ImageVector,
    val label: String,
    val badgeCount: Int? = null,
    val onClick: () -> Unit
)

@Composable
fun AppDrawer(
    trashCount: Int,
    onSettings: () -> Unit,
    onBackupRestore: () -> Unit,
    onTrash: () -> Unit,
    onHelp: () -> Unit,
    onSupport: () -> Unit
) {
    ModalDrawerSheet(drawerContainerColor = ScannerSurface) {
        Column(modifier = Modifier.padding(start = 24.dp, top = 32.dp, bottom = 16.dp)) {
            Text(text = "T Scanner", style = WordmarkTextStyle)
            Text(
                text = "الإصدار ${BuildConfig.VERSION_NAME}",
                color = OnScannerSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        HorizontalDivider(color = ScannerDivider)

        DrawerRow(DrawerAction(Icons.Outlined.Settings, "الإعدادات", onClick = onSettings))

        HorizontalDivider(color = ScannerDivider)
        DrawerRow(DrawerAction(Icons.Outlined.RestorePage, "النسخ الاحتياطي/ الاستعادة", onClick = onBackupRestore))
        DrawerRow(DrawerAction(Icons.Outlined.Delete, "المهملات", badgeCount = trashCount, onClick = onTrash))

        HorizontalDivider(color = ScannerDivider)
        DrawerRow(DrawerAction(Icons.Outlined.HelpOutline, "تعليمات", onClick = onHelp))
        DrawerRow(DrawerAction(Icons.Outlined.SupportAgent, "دعم البرنامج", onClick = onSupport))
    }
}

@Composable
private fun DrawerRow(action: DrawerAction) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = action.onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row {
            Text(text = action.label, style = MaterialTheme.typography.bodyLarge)
            if (action.badgeCount != null) {
                Text(
                    text = " (${action.badgeCount})",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Icon(imageVector = action.icon, contentDescription = action.label, modifier = Modifier.size(22.dp))
    }
}

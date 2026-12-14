package com.clearscanner.app.ui.components

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.clearscanner.app.ui.theme.ScannerDivider

/** One entry in a [DarkPopupMenu]: either an actionable row, or a group-separator divider. */
sealed class PopupMenuEntry {
    data class Item(val icon: ImageVector, val label: String, val onClick: () -> Unit) : PopupMenuEntry()
    data object GroupDivider : PopupMenuEntry()
}

/**
 * Shared dark rounded popup menu (icon-left rows, divider-separated groups) reused by both
 * the document list screen and the document viewer screen's overflow menus, to guarantee
 * visual consistency as described in the design spec.
 */
@Composable
fun DarkPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    entries: List<PopupMenuEntry>
) {
    // Background color comes from MaterialTheme.colorScheme.surface (= ScannerSurface, see Theme.kt) —
    // DropdownMenu's default Surface already picks that up, no explicit container color needed here.
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest
    ) {
        entries.forEach { entry ->
            when (entry) {
                is PopupMenuEntry.GroupDivider -> HorizontalDivider(color = ScannerDivider)
                is PopupMenuEntry.Item -> DropdownMenuItem(
                    text = { Text(entry.label) },
                    leadingIcon = { Icon(entry.icon, contentDescription = null) },
                    onClick = {
                        onDismissRequest()
                        entry.onClick()
                    }
                )
            }
        }
    }
}

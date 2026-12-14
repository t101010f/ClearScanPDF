package com.clearscanner.app.ui.trash

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import com.clearscanner.app.ui.components.PopupMenuEntry
import com.clearscanner.app.ui.list.DocumentListRow
import com.clearscanner.app.ui.list.ListDivider
import com.clearscanner.app.ui.theme.OnScannerSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(onBack: () -> Unit, viewModel: TrashViewModel = hiltViewModel()) {
    val documents by viewModel.trashedDocuments.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Long?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("المهملات (${documents.size})") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع") }
                },
                actions = {
                    IconButton(onClick = { confirmEmpty = true }, enabled = documents.isNotEmpty()) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = "إفراغ المهملات")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        if (documents.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(text = "لا توجد عناصر في المهملات", color = OnScannerSecondary)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                items(documents, key = { it.id }) { document ->
                    DocumentListRow(
                        item = document,
                        onClick = { viewModel.restore(document.id) },
                        menuEntries = listOf(
                            PopupMenuEntry.Item(Icons.Outlined.Restore, "استعادة") { viewModel.restore(document.id) },
                            PopupMenuEntry.Item(Icons.Outlined.DeleteForever, "حذف نهائي") { confirmDelete = document.id }
                        )
                    )
                    ListDivider()
                }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("إفراغ المهملات؟") },
            text = { Text("سيتم حذف ${documents.size} مستند نهائياً ولا يمكن استرجاعها.") },
            confirmButton = { TextButton(onClick = { viewModel.emptyTrash(); confirmEmpty = false }) { Text("حذف الكل") } },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("إلغاء") } }
        )
    }
    confirmDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("حذف نهائي؟") },
            text = { Text("لا يمكن استرجاع المستند بعد حذفه نهائياً.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteForever(id); confirmDelete = null }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("إلغاء") } }
        )
    }
}

package com.clearscanner.app.ui.backup

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.OpenableColumns
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.clearscanner.app.ui.theme.OnScannerSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreScreen(onBack: () -> Unit, viewModel: BackupRestoreViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()

    val backupFileName = remember(Unit) {
        "tscanner_backup_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.zip"
    }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        uri?.let {
            context.contentResolver.openOutputStream(it)?.let { out -> viewModel.backup(out) }
        }
    }

    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> pendingRestoreUri = uri }

    fun startRestore(uri: Uri) {
        val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
        } ?: 0L
        val input = context.contentResolver.openInputStream(uri)
        if (input != null) viewModel.restore(input, size)
    }

    fun restartApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        (context as? Activity)?.finishAffinity()
        if (intent != null) context.startActivity(intent)
        Process.killProcess(Process.myPid())
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("النسخ الاحتياطي / الاستعادة") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "نسخ احتياطي محلي بالكامل — لا يوجد خادم سحابي خارجي. يتم حفظ المستندات وقاعدة البيانات في ملف واحد تختار مكانه بنفسك.",
                color = OnScannerSecondary,
                style = MaterialTheme.typography.bodyMedium
            )

            Button(
                onClick = { createBackupLauncher.launch(backupFileName) },
                enabled = state !is BackupUiState.InProgress,
                modifier = Modifier.fillMaxWidth()
            ) { Text("إنشاء نسخة احتياطية الآن") }

            OutlinedButton(
                onClick = { openBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                enabled = state !is BackupUiState.InProgress,
                modifier = Modifier.fillMaxWidth()
            ) { Text("استعادة من نسخة احتياطية") }

            when (val s = state) {
                is BackupUiState.InProgress -> {
                    Text(if (s.restoring) "جارٍ الاستعادة…" else "جارٍ إنشاء النسخة…", color = OnScannerSecondary)
                    if (s.progress != null) {
                        LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                        Text("${(s.progress * 100).toInt()}%", color = OnScannerSecondary)
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                is BackupUiState.Success -> Text(s.message, color = MaterialTheme.colorScheme.primary)
                is BackupUiState.Restored, BackupUiState.Idle -> Unit
                is BackupUiState.Error -> Text(text = s.message, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            title = { Text("استعادة نسخة احتياطية؟") },
            text = { Text("سيتم استبدال جميع المستندات والتواقيع الحالية بما في النسخة، ولا يمكن التراجع.") },
            confirmButton = { TextButton(onClick = { pendingRestoreUri = null; startRestore(uri) }) { Text("استعادة") } },
            dismissButton = { TextButton(onClick = { pendingRestoreUri = null }) { Text("إلغاء") } }
        )
    }
    (state as? BackupUiState.Restored)?.let { restored ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("اكتملت الاستعادة") },
            text = { Text(restored.message + "\n\nسيُعاد تشغيل التطبيق الآن لعرض المستندات المستعادة.") },
            confirmButton = { TextButton(onClick = ::restartApp) { Text("إعادة التشغيل") } }
        )
    }
}

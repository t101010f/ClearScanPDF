package com.clearscanner.app.ui.export

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.hilt.navigation.compose.hiltViewModel
import com.clearscanner.app.data.settings.ExportFileSize
import com.clearscanner.app.data.settings.ExportFileType
import com.clearscanner.app.ui.theme.OnScannerPrimary
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerBackground
import com.clearscanner.app.ui.theme.ScannerDivider
import com.clearscanner.app.ui.theme.ScannerSurface
import com.clearscanner.app.ui.theme.ScannerTeal
import com.clearscanner.app.ui.theme.ScannerToolbar
import java.util.Locale

/** "حفظ إلى الذاكرة" / "مشاركة" options screen, laid out like the original's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(onBack: () -> Unit, viewModel: ExportViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val type = viewModel.effectiveType(settings)
    var saveAfterPick by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.setFolder(uri, thenSave = saveAfterPick)
        saveAfterPick = false
    }

    LaunchedEffect(state.message) {
        state.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); viewModel.consumeMessage() }
    }
    LaunchedEffect(state.done) { if (state.done) onBack() }

    val title = if (viewModel.mode == ExportMode.SAVE) "حفظ إلى الذاكرة" else "مشاركة"

    Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ScannerToolbar)
        )
        if (state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
                item {
                    OptionRow("نوع الملف:") {
                        Dropdown(
                            value = type.label,
                            options = viewModel.availableTypes(),
                            label = { it.label },
                            onSelect = viewModel::setType
                        )
                    }
                }
                if (state.documents.size == 1 && type != ExportFileType.TEXT) {
                    item {
                        OptionRow("اسم الملف:") {
                            TextField(
                                value = state.fileName,
                                onValueChange = viewModel::setFileName,
                                singleLine = true,
                                colors = fieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                if (type == ExportFileType.PDF || type == ExportFileType.JPG) {
                    item {
                        OptionRow("حجم الملف:") {
                            Dropdown(
                                value = sizeLabel(settings.exportFileSize, state.totalBytes),
                                options = ExportFileSize.entries,
                                label = { sizeLabel(it, state.totalBytes) },
                                onSelect = viewModel::setSize
                            )
                        }
                    }
                }
                if (type == ExportFileType.PDF) {
                    item { PasswordRow(state.passwordEnabled, state.password, viewModel::setPasswordEnabled, viewModel::setPassword) }
                }
                if (viewModel.mode == ExportMode.SAVE) {
                    item {
                        SaveSection(
                            folderName = settings.saveFolderName,
                            overwrite = settings.overwriteExisting,
                            onPickFolder = { saveAfterPick = false; folderPicker.launch(null) },
                            onOverwrite = viewModel::setOverwrite,
                            onSave = {
                                if (settings.saveFolderUri == null) { saveAfterPick = true; folderPicker.launch(null) }
                                else viewModel.saveToFolder()
                            }
                        )
                    }
                } else {
                    items(state.targets, key = { it.component.flattenToString() }) { target ->
                        ShareTargetRow(target) { viewModel.shareTo(target) }
                    }
                }
            }
            if (state.busy) {
                Box(Modifier.fillMaxSize().background(ScannerBackground.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun OptionRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 18.sp, color = OnScannerSecondary, modifier = Modifier.padding(end = 12.dp))
        Box(modifier = Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun <T> Dropdown(value: String, options: List<T>, label: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(value, fontSize = 17.sp, color = OnScannerPrimary, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = OnScannerSecondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) }, onClick = { open = false; onSelect(option) })
            }
        }
    }
}

@Composable
private fun PasswordRow(enabled: Boolean, password: String, onEnabled: (Boolean) -> Unit, onPassword: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = enabled, onCheckedChange = onEnabled, colors = checkboxColors())
        Text("كلمة المرور:", fontSize = 18.sp, color = OnScannerSecondary, modifier = Modifier.padding(end = 12.dp))
        TextField(
            value = password,
            onValueChange = { onPassword(it); if (it.isNotEmpty() && !enabled) onEnabled(true) },
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { visible = !visible }) {
                    Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = "عرض كلمة المرور")
                }
            },
            colors = fieldColors(),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SaveSection(
    folderName: String?,
    overwrite: Boolean,
    onPickFolder: () -> Unit,
    onOverwrite: (Boolean) -> Unit,
    onSave: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            "مجلد التخزين:", fontSize = 18.sp, color = OnScannerSecondary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(folderName ?: "لا شيء", fontSize = 18.sp, color = OnScannerPrimary, modifier = Modifier.weight(1f))
            Button(
                onClick = onPickFolder,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScannerSurface, contentColor = OnScannerPrimary),
                modifier = Modifier.width(92.dp).height(56.dp)
            ) { Text("…", fontSize = 20.sp) }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp).clickable { onOverwrite(!overwrite) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = overwrite, onCheckedChange = onOverwrite, colors = checkboxColors())
            Text("الكتابة فوق ملف موجود", fontSize = 18.sp, color = OnScannerSecondary)
        }
        Spacer(Modifier.height(24.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Button(
                onClick = onSave,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScannerSurface, contentColor = OnScannerPrimary),
                modifier = Modifier.height(64.dp)
            ) { Text("حفظ إلى الذاكرة", fontSize = 18.sp, modifier = Modifier.padding(horizontal = 18.dp)) }
        }
    }
}

@Composable
private fun ShareTargetRow(target: ShareTarget, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            target.icon?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(48.dp)) }
                ?: Spacer(Modifier.size(48.dp))
            Text(target.label, fontSize = 18.sp, color = OnScannerPrimary)
        }
        HorizontalDivider(color = ScannerDivider, modifier = Modifier.padding(horizontal = 14.dp))
    }
}

/** "كبير (357 KB)", "متوسط (~93 KB)" — the estimate uses the original's ratios. */
private fun sizeLabel(size: ExportFileSize, totalBytes: Long): String {
    val bytes = totalBytes * size.estimatePercent / 100
    val prefix = if (size == ExportFileSize.LARGE) "" else "~"
    return "${size.label} ($prefix${formatBytes(bytes)})"
}

private fun formatBytes(bytes: Long): String {
    val kb = bytes / 1024.0
    return if (kb < 1024) "${kb.toInt().coerceAtLeast(1)} KB"
    else String.format(Locale.US, "%.1f MB", kb / 1024)
}

@Composable
private fun fieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = ScannerSurface,
    unfocusedContainerColor = ScannerSurface,
    focusedIndicatorColor = ScannerTeal,
    unfocusedIndicatorColor = OnScannerSecondary,
    cursorColor = ScannerTeal
)

@Composable
private fun checkboxColors() = CheckboxDefaults.colors(checkedColor = ScannerTeal, checkmarkColor = ScannerBackground)

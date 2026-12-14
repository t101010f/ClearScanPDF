package com.clearscanner.app.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.clearscanner.app.data.local.db.entity.PdfPageSize
import com.clearscanner.app.data.settings.AccentPalette
import com.clearscanner.app.data.settings.CameraEngine
import com.clearscanner.app.data.settings.GalleryFileName
import com.clearscanner.app.data.settings.ImagePickerType
import com.clearscanner.app.data.settings.ImageQuality
import com.clearscanner.app.data.settings.OcrLanguage
import com.clearscanner.app.data.settings.PdfContentMode
import com.clearscanner.app.data.settings.PdfOrientation
import com.clearscanner.app.data.settings.PdfResolution
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.data.settings.ThemeMode
import com.clearscanner.app.translate.ModelDownloadState
import com.clearscanner.app.ui.translate.ModelDownloadProgress
import com.clearscanner.app.ui.theme.OnScannerPrimary
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerAccent
import com.clearscanner.app.ui.theme.ScannerDivider

/** A pending dialog: either a single choice among options or a free-text edit. */
private sealed class SettingDialog {
    class Choice(val title: String, val options: List<String>, val selected: Int, val onPick: (Int) -> Unit) : SettingDialog()
    class TextInput(val title: String, val value: String, val hint: String, val onSave: (String) -> Unit) : SettingDialog()
    data object Accent : SettingDialog()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val s by viewModel.settings.collectAsState()
    var dialog by remember { mutableStateOf<SettingDialog?>(null) }
    val modelState by viewModel.translationModel.collectAsState()
    var confirmDeleteModel by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { viewModel.refreshModel() }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.update { setAutoSaveToGallery(granted) }
    }

    fun <E : Enum<E>> choice(title: String, entries: List<E>, current: E, label: (E) -> String, save: suspend SettingsRepository.(E) -> Unit) {
        dialog = SettingDialog.Choice(title, entries.map(label), entries.indexOf(current)) { i ->
            viewModel.update { save(entries[i]) }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("الإعدادات") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            Category("التصميم")
            ValueRow("اختيار مظهر", s.themeMode.label) {
                choice("اختيار مظهر", ThemeMode.entries, s.themeMode, { it.label }) { setThemeMode(it) }
            }
            Row(
                modifier = Modifier.fillMaxWidth().clickable { dialog = SettingDialog.Accent }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("لون التمييز", fontSize = 17.sp, modifier = Modifier.weight(1f))
                Box(Modifier.size(28.dp).background(Color(s.accentColor), CircleShape))
            }

            Category("تصوير")
            SwitchRow("استخدام كاميرا مخصصة (دعم المسح المجمع)", s.useInAppCamera) { v -> viewModel.update { setUseInAppCamera(v) } }
            ValueRow("محرك الكاميرا", s.cameraEngine.label, enabled = s.useInAppCamera) {
                choice("محرك الكاميرا", CameraEngine.entries, s.cameraEngine, { it.label }) { setCameraEngine(it) }
            }
            SwitchRow("صوت المصراع", s.shutterSound, enabled = s.usesCameraX) { v -> viewModel.update { setShutterSound(v) } }
            ValueRow("منتقي الصور للمسح الضوئي", s.imagePicker.label) {
                choice("منتقي الصور للمسح الضوئي", ImagePickerType.entries, s.imagePicker, { it.label }) { setImagePicker(it) }
            }
            ValueRow("دقة الصورة", "${s.imageQuality.label} (${s.imageQuality.longEdge} بكسل)") {
                choice("دقة الصورة", ImageQuality.entries, s.imageQuality, { "${it.label} (${it.longEdge} بكسل)" }) { setImageQuality(it) }
            }
            SwitchRow("حفظ الصور الممسوحة ضوئيا في معرض الصور تلقائياً", s.autoSaveToGallery) { v ->
                if (v && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else viewModel.update { setAutoSaveToGallery(v) }
            }
            ValueRow("تنسيق اسم الملف للحفظ التلقائي", s.galleryFileName.label, enabled = s.autoSaveToGallery) {
                choice("تنسيق اسم الملف للحفظ التلقائي", GalleryFileName.entries, s.galleryFileName, { it.label }) { setGalleryFileName(it) }
            }

            Category("PDF")
            ValueRow("اسم المستند الافتراضي", s.documentNameTemplate) {
                dialog = SettingDialog.TextInput(
                    "اسم المستند الافتراضي", s.documentNameTemplate,
                    "{n} رقم المستند · {date} التاريخ · {time} الوقت"
                ) { v -> viewModel.update { setDocumentNameTemplate(v) } }
            }
            ValueRow("حجم الصفحة", s.pdfPageSize.label) {
                choice("حجم الصفحة", PdfPageSize.entries, s.pdfPageSize, { it.label }) { setPdfPageSize(it) }
            }
            ValueRow("الدقة", s.pdfResolution.label) {
                choice("الدقة", PdfResolution.entries, s.pdfResolution, { it.label }) { setPdfResolution(it) }
            }
            ValueRow("اتجاه الصفحة", s.pdfOrientation.label) {
                choice("اتجاه الصفحة", PdfOrientation.entries, s.pdfOrientation, { it.label }) { setPdfOrientation(it) }
            }
            ValueRow("مقياس الصورة", s.pdfContentMode.label) {
                choice("مقياس الصورة", PdfContentMode.entries, s.pdfContentMode, { it.label }) { setPdfContentMode(it) }
            }

            Category("البريد الافتراضي")
            ValueRow("إلى", s.emailTo.ifBlank { "غير محدد" }) {
                dialog = SettingDialog.TextInput("إلى", s.emailTo, "name@example.com") { v -> viewModel.update { setEmailTo(v) } }
            }
            ValueRow("الموضوع", s.emailSubject.ifBlank { "اسم المستند" }) {
                dialog = SettingDialog.TextInput("الموضوع", s.emailSubject, "اتركه فارغاً لاستخدام اسم المستند") { v ->
                    viewModel.update { setEmailSubject(v) }
                }
            }

            Category("متحسس النص")
            ValueRow("اللغة", s.ocrLanguage.label) {
                choice("اللغة", OcrLanguage.entries, s.ocrLanguage, { it.label }) { setOcrLanguage(it) }
            }

            Category("الترجمة")
            TranslationModelRow(
                state = modelState,
                onDownload = viewModel::downloadModel,
                onRetry = viewModel::retryDownload,
                onCancel = viewModel::cancelDownload,
                onDelete = { confirmDeleteModel = true }
            )
            Text(
                "يلزم الإنترنت للتنزيل فقط. الترجمة نفسها تعمل على الهاتف ولا تُرسل مستنداتك إلى أي جهة.",
                color = OnScannerSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            Category("المهملات")
            SwitchRow("حذف المهملات تلقائياً بعد 30 يوماً", s.trashAutoDelete) { v -> viewModel.update { setTrashAutoDelete(v) } }

            Text(
                "لا توجد إعلانات، لا تحليلات خارجية، ولا نسخة احترافية مدفوعة — كل الميزات متاحة بالكامل.",
                color = OnScannerSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp)
            )
        }
    }

    if (confirmDeleteModel) {
        AlertDialog(
            onDismissRequest = { confirmDeleteModel = false },
            title = { Text("حذف دعم الترجمة؟") },
            text = { Text("سيُحذف نموذج الترجمة العربية من الهاتف لتوفير المساحة، ويمكنك تنزيله مرة أخرى لاحقاً.") },
            confirmButton = { TextButton(onClick = { confirmDeleteModel = false; viewModel.deleteModel() }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { confirmDeleteModel = false }) { Text("إلغاء") } }
        )
    }

    when (val d = dialog) {
        is SettingDialog.Choice -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(d.title) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    d.options.forEachIndexed { i, label ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { d.onPick(i); dialog = null }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = i == d.selected, onClick = { d.onPick(i); dialog = null })
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("إلغاء") } }
        )
        is SettingDialog.TextInput -> {
            var text by remember(d) { mutableStateOf(d.value) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(d.title) },
                text = {
                    Column {
                        OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
                        Text(d.hint, color = OnScannerSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                },
                confirmButton = { TextButton(onClick = { d.onSave(text); dialog = null }) { Text("حفظ") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("إلغاء") } }
            )
        }
        SettingDialog.Accent -> AccentDialog(
            current = s.accentColor,
            onPick = { c -> viewModel.update { setAccent(c) }; dialog = null },
            onDismiss = { dialog = null }
        )
        null -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentDialog(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("لون التمييز") },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AccentPalette.forEach { c ->
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .border(if (c == current) 3.dp else 0.dp, OnScannerPrimary, CircleShape)
                            .padding(if (c == current) 4.dp else 0.dp)
                            .background(Color(c), CircleShape)
                            .clickable { onPick(c) }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
private fun Category(title: String) {
    HorizontalDivider(color = ScannerDivider)
    Text(
        title,
        color = ScannerAccent,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun ValueRow(title: String, value: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(title, fontSize = 17.sp, color = if (enabled) OnScannerPrimary else OnScannerSecondary)
        Text(value, fontSize = 14.sp, color = OnScannerSecondary)
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 17.sp, color = if (enabled) OnScannerPrimary else OnScannerSecondary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** "دعم اللغة العربية للترجمة": status, a real progress bar while downloading, and the reason when it fails. */
@Composable
private fun TranslationModelRow(
    state: ModelDownloadState,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("دعم اللغة العربية للترجمة", fontSize = 17.sp)
                Text(
                    when (state) {
                        ModelDownloadState.Unknown -> "جارٍ الفحص…"
                        ModelDownloadState.Missing -> "غير منزَّل (نحو 30 ميجابايت)"
                        is ModelDownloadState.Downloading -> "جارٍ التنزيل…"
                        ModelDownloadState.Ready -> "منزَّل — يعمل بدون إنترنت"
                        is ModelDownloadState.Failed -> state.message
                    },
                    color = if (state is ModelDownloadState.Failed) MaterialTheme.colorScheme.error else OnScannerSecondary,
                    fontSize = 13.sp
                )
            }
            when (state) {
                ModelDownloadState.Unknown -> androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(24.dp))
                ModelDownloadState.Missing -> TextButton(onClick = onDownload) { Text("تنزيل") }
                is ModelDownloadState.Downloading -> TextButton(onClick = onCancel) { Text("إلغاء") }
                ModelDownloadState.Ready -> TextButton(onClick = onDelete) { Text("حذف") }
                is ModelDownloadState.Failed -> TextButton(onClick = onRetry) { Text("إعادة المحاولة") }
            }
        }
        if (state is ModelDownloadState.Downloading) {
            ModelDownloadProgress(state, modifier = Modifier.padding(top = 8.dp))
        }
        if (state is ModelDownloadState.Failed && state.details != null) {
            Text("التفاصيل: ${state.details}", color = OnScannerSecondary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

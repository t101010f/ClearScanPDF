package com.clearscanner.app.ui.viewer

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import com.clearscanner.app.translate.ModelDownloadState
import com.clearscanner.app.ui.translate.ModelDownloadProgress
import androidx.compose.runtime.key
import com.clearscanner.app.ui.components.ZoomableBox
import coil.compose.AsyncImage
import com.clearscanner.app.capture.CaptureSource
import com.clearscanner.app.share.ShareUtils
import com.clearscanner.app.ui.components.DarkPopupMenu
import com.clearscanner.app.ui.components.PopupMenuEntry
import com.clearscanner.app.ui.theme.OnScannerPrimary
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerBackground
import com.clearscanner.app.ui.theme.ScannerTeal
import com.clearscanner.app.ui.theme.ScannerToolbar
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DocumentViewerScreen(
    onBack: () -> Unit,
    onAddPages: (documentId: Long, source: CaptureSource, afterIndex: Int) -> Unit,
    onEditPage: (pageId: Long) -> Unit,
    onAddSignature: (pageId: Long) -> Unit,
    onReorderPages: (documentId: Long, currentPage: Int) -> Unit,
    onShare: (documentId: Long) -> Unit,
    onSaveToStorage: (documentId: Long) -> Unit,
    onOpenDocument: (documentId: Long) -> Unit,
    viewModel: DocumentViewerViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val documentWithPages by viewModel.document.collectAsState()
    val ocrRunning by viewModel.ocrRunning.collectAsState()
    val message by viewModel.message.collectAsState()
    val document = documentWithPages?.document
    val pages = documentWithPages?.pages?.sortedBy { it.orderIndex }.orEmpty()
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val currentPage = pages.getOrNull(pagerState.currentPage)

    val scrollTo by viewModel.scrollToPage.collectAsState()
    LaunchedEffect(scrollTo, pages.size) {
        if (scrollTo >= 0 && pages.size > scrollTo) {
            pagerState.scrollToPage(scrollTo)
            viewModel.consumeScrollToPage()
        }
    }

    var topMenuOpen by remember { mutableStateOf(false) }
    var exportMenuOpen by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showPdfSettings by remember { mutableStateOf(false) }
    var showNote by remember { mutableStateOf(false) }
    var showOcrSheet by remember { mutableStateOf(false) }
    var busyExport by remember { mutableStateOf(false) }
    var translateMenuOpen by remember { mutableStateOf(false) }
    val translateState by viewModel.translateState.collectAsState()

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.saveToGallery()
        else Toast.makeText(context, "يلزم إذن التخزين للحفظ في المعرض", Toast.LENGTH_SHORT).show()
    }

    fun withPdf(action: (File) -> Unit) {
        busyExport = true
        scope.launch {
            val file = runCatching { viewModel.exportPdf() }.getOrNull()
            busyExport = false
            if (file != null) runCatching { action(file) }.onFailure {
                Toast.makeText(context, "تعذر إتمام العملية", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(context, "تعذر إنشاء ملف PDF", Toast.LENGTH_SHORT).show()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
        // ---- Top bar: back · title · crop · edit · ⋮ ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ScannerToolbar)
                .statusBarsPadding()
                .height(64.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع") }
            Text(
                text = document?.title ?: "",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.weight(1f).clickable { showRename = true }.padding(horizontal = 8.dp)
            )
            IconButton(onClick = { currentPage?.let { onEditPage(it.id) } }) {
                Icon(Icons.Outlined.Crop, contentDescription = "قص وتعديل الصفحة")
            }
            IconButton(onClick = { currentPage?.let { onAddSignature(it.id) } }) {
                Icon(Icons.Outlined.Draw, contentDescription = "إضافة توقيع")
            }
            Box {
                IconButton(onClick = { topMenuOpen = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "خيارات") }
                DarkPopupMenu(
                    expanded = topMenuOpen,
                    onDismissRequest = { topMenuOpen = false },
                    entries = listOf(
                        PopupMenuEntry.Item(Icons.Outlined.AddAPhoto, "إضافة صفحة من الكاميرا") {
                            document?.let { onAddPages(it.id, CaptureSource.CAMERA, pagerState.currentPage) }
                        },
                        PopupMenuEntry.Item(Icons.Outlined.AddPhotoAlternate, "إضافة صفحة من المعرض") {
                            document?.let { onAddPages(it.id, CaptureSource.GALLERY, pagerState.currentPage) }
                        },
                        PopupMenuEntry.Item(Icons.Outlined.SwapVert, "ترتيب الصفحات") {
                            document?.let { onReorderPages(it.id, pagerState.currentPage) }
                        },
                        PopupMenuEntry.GroupDivider,
                        PopupMenuEntry.Item(Icons.Outlined.Draw, "إضافة توقيع") { currentPage?.let { onAddSignature(it.id) } },
                        PopupMenuEntry.Item(Icons.Outlined.Edit, "تعديل الصفحة") { currentPage?.let { onEditPage(it.id) } },
                        PopupMenuEntry.Item(Icons.Outlined.Delete, "حذف هذه الصفحة") {
                            if (pages.size <= 1) viewModel.moveToTrash(onBack) else viewModel.deletePage(pagerState.currentPage)
                        },
                        PopupMenuEntry.GroupDivider,
                        PopupMenuEntry.Item(Icons.Outlined.DriveFileRenameOutline, "إعادة تسمية") { showRename = true },
                        PopupMenuEntry.Item(Icons.Outlined.PictureAsPdf, "إعدادات PDF") { showPdfSettings = true },
                        PopupMenuEntry.Item(Icons.Outlined.DeleteSweep, "نقل المستند إلى المهملات") { viewModel.moveToTrash(onBack) }
                    )
                )
            }
        }

        // ---- Pages ----
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // A zoomed page locks paging so dragging pans the page; leaving a page resets its zoom.
            var pageZoomed by remember { mutableStateOf(false) }
            LaunchedEffect(pagerState.settledPage) { pageZoomed = false }
            HorizontalPager(state = pagerState, userScrollEnabled = !pageZoomed, modifier = Modifier.fillMaxSize()) { index ->
                Box(modifier = Modifier.fillMaxSize().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    val imageFile = File(pages[index].imagePath)
                    var decodeFailed by remember(imageFile.path) { mutableStateOf(false) }
                    if (imageFile.exists() && !decodeFailed) {
                        key(pagerState.settledPage == index) {
                            ZoomableBox(modifier = Modifier.fillMaxSize(), onZoomedChange = { pageZoomed = it }) {
                                AsyncImage(
                                    model = imageFile,
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    onError = { decodeFailed = true },
                                    modifier = Modifier.fillMaxWidth().background(Color.White)
                                )
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                if (imageFile.exists()) "ملف صورة هذه الصفحة تالف (حجمه ${imageFile.length()} بايت)" else "ملف صورة هذه الصفحة غير موجود",
                                color = OnScannerSecondary
                            )
                            Text(
                                "الصفحة ${index + 1} من ${pages.size} — ${imageFile.name}",
                                color = OnScannerSecondary,
                                fontSize = 12.sp
                            )
                            TextButton(onClick = { if (pages.size <= 1) viewModel.moveToTrash(onBack) else viewModel.deletePage(index) }) {
                                Text(if (pages.size <= 1) "حذف المستند" else "حذف هذه الصفحة")
                            }
                        }
                    }
                }
            }
            if (pages.isEmpty() && document != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("لا توجد صفحات مسجّلة لهذا المستند (المسجّل سابقاً: ${document.pageCount})", color = OnScannerSecondary)
                    TextButton(onClick = { viewModel.moveToTrash(onBack) }) { Text("حذف المستند") }
                }
            }
            if (pages.isNotEmpty()) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${pages.size}",
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp)
                        .background(Color(0x99000000))
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                )
            }
            if (busyExport || ocrRunning) CircularProgressIndicator()
        }

        // ---- Bottom bar: ملاحظة · متحسس النص · … · مشاركة · المزيد ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ScannerToolbar)
                .navigationBarsPadding()
                .height(84.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomAction(Icons.Outlined.EditNote, "ملاحظة", highlighted = document?.note != null) { showNote = true }
            BottomAction(Icons.Outlined.ImageSearch, "متحسس النص", highlighted = pages.isNotEmpty() && pages.all { it.ocrText != null }) {
                if (pages.any { it.ocrText == null }) viewModel.runOcr()
                showOcrSheet = true
            }
            Box {
                BottomAction(Icons.Outlined.Translate, "ترجمة", highlighted = translateState is TranslateUiState.Running) {
                    translateMenuOpen = true
                }
                DarkPopupMenu(
                    expanded = translateMenuOpen,
                    onDismissRequest = { translateMenuOpen = false },
                    entries = listOf(
                        PopupMenuEntry.Item(Icons.Outlined.Description, "ترجمة هذه الصفحة") {
                            viewModel.requestTranslate(TranslateScope.PAGE, pagerState.currentPage)
                        },
                        PopupMenuEntry.Item(Icons.Outlined.FileCopy, "ترجمة المستند كله") {
                            viewModel.requestTranslate(TranslateScope.ALL, pagerState.currentPage)
                        }
                    )
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            BottomAction(Icons.Outlined.Share, "مشاركة") {
                document?.let { onShare(it.id) }
            }
            Box {
                BottomAction(Icons.Outlined.MoreVert, "المزيد") { exportMenuOpen = true }
                DarkPopupMenu(
                    expanded = exportMenuOpen,
                    onDismissRequest = { exportMenuOpen = false },
                    entries = listOf(
                        PopupMenuEntry.Item(Icons.Outlined.Email, "إرسال بالبريد") {
                            withPdf {
                                val s = viewModel.settings.value
                                ShareUtils.emailPdf(context, it, document?.title ?: "T Scanner", s.emailTo, s.emailSubject)
                            }
                        },
                        PopupMenuEntry.Item(Icons.Outlined.Print, "طباعة") {
                            withPdf { ShareUtils.print(context, it, document?.title ?: "T Scanner") }
                        },
                        PopupMenuEntry.GroupDivider,
                        PopupMenuEntry.Item(Icons.Outlined.PhotoLibrary, "حفظ إلى المعرض") {
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                                storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            } else viewModel.saveToGallery()
                        },
                        PopupMenuEntry.Item(Icons.Outlined.Save, "حفظ إلى الذاكرة") {
                            document?.let { onSaveToStorage(it.id) }
                        }
                    )
                )
            }
        }
    }

    when (val t = translateState) {
        is TranslateUiState.NeedsModel -> AlertDialog(
            onDismissRequest = { viewModel.dismissTranslate() },
            title = { Text("تنزيل دعم الترجمة") },
            text = { Text("نموذج الترجمة العربية غير منزَّل على هذا الهاتف (نحو 30 ميجابايت، يلزم اتصال بالإنترنت لمرة واحدة). تنزيله الآن ثم الترجمة؟") },
            confirmButton = { TextButton(onClick = { viewModel.confirmDownloadAndTranslate() }) { Text("تنزيل وترجمة") } },
            dismissButton = { TextButton(onClick = { viewModel.dismissTranslate() }) { Text("إلغاء") } }
        )
        TranslateUiState.DownloadingModel -> AlertDialog(
            onDismissRequest = {},
            title = { Text("جارٍ تنزيل نموذج الترجمة") },
            text = {
                val modelState by viewModel.modelState.collectAsState()
                val downloading = modelState as? ModelDownloadState.Downloading
                if (downloading != null) ModelDownloadProgress(downloading) else Text("جارٍ التحضير…")
            },
            confirmButton = { TextButton(onClick = { viewModel.cancelTranslation() }) { Text("إيقاف") } }
        )
        is TranslateUiState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text("جارٍ الترجمة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("الصفحة ${t.done + 1} من ${t.total}")
                    LinearProgressIndicator(progress = { t.done.toFloat() / t.total }, modifier = Modifier.fillMaxWidth())
                    Text("ابقَ في هذه الشاشة حتى تنتهي الترجمة", color = OnScannerSecondary, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.cancelTranslation() }) { Text("إيقاف") } }
        )
        is TranslateUiState.Done -> AlertDialog(
            onDismissRequest = { viewModel.dismissTranslate() },
            title = { Text("تمت الترجمة") },
            text = {
                Text(
                    buildString {
                        append("تم إنشاء مستند مترجم فيه ${t.translatedPages + t.skippedPages} صفحة.")
                        if (t.skippedPages > 0) append("\nملاحظة: ${t.skippedPages} صفحة لم يُعثر فيها على نص إنجليزي ونُسخت كما هي.")
                    }
                )
            },
            confirmButton = { TextButton(onClick = { viewModel.dismissTranslate(); onOpenDocument(t.documentId) }) { Text("فتح المستند المترجم") } },
            dismissButton = { TextButton(onClick = { viewModel.dismissTranslate() }) { Text("إغلاق") } }
        )
        TranslateUiState.Idle -> Unit
    }

    if (showOcrSheet) {
        ModalBottomSheet(onDismissRequest = { showOcrSheet = false }, containerColor = ScannerToolbar) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "النص المستخرج — صفحة ${pagerState.currentPage + 1}",
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    val text = currentPage?.ocrText.orEmpty()
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(text))
                        Toast.makeText(context, "تم النسخ", Toast.LENGTH_SHORT).show()
                    }, enabled = text.isNotEmpty()) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("نسخ")
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 420.dp)) {
                    when {
                        currentPage?.ocrText == null -> Row(
                            modifier = Modifier.padding(top = 24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("جارٍ التعرف على النص…", color = OnScannerSecondary)
                        }
                        currentPage.ocrText.isBlank() -> Text("لم يُعثر على نص في هذه الصفحة", color = OnScannerSecondary)
                        else -> SelectionContainer {
                            Text(
                                text = currentPage.ocrText,
                                modifier = Modifier.verticalScroll(rememberScrollState())
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRename) {
        RenameDialog(
            currentTitle = document?.title.orEmpty(),
            onDismiss = { showRename = false },
            onConfirm = { viewModel.rename(it); showRename = false }
        )
    }

    if (showNote) {
        NoteDialog(
            currentNote = document?.note.orEmpty(),
            onDismiss = { showNote = false },
            onConfirm = { viewModel.updateNote(it); showNote = false }
        )
    }

    if (showPdfSettings && document != null) {
        PdfSettingsDialog(
            currentPageSize = document.pdfPageSize,
            currentQuality = document.pdfQuality,
            onDismiss = { showPdfSettings = false },
            onConfirm = { size, quality -> viewModel.updatePdfSettings(size, quality); showPdfSettings = false }
        )
    }
}

@Composable
private fun BottomAction(icon: ImageVector, label: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(32.dp), tint = if (highlighted) ScannerTeal else OnScannerPrimary)
        Text(text = label, fontSize = 15.sp)
    }
}

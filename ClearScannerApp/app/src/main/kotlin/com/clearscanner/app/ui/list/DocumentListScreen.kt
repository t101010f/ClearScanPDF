package com.clearscanner.app.ui.list

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.outlined.CallMerge
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import com.clearscanner.app.share.ShareUtils
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Email
import android.os.Build
import android.Manifest
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.clearscanner.app.capture.CaptureSource
import com.clearscanner.app.ui.components.DarkPopupMenu
import com.clearscanner.app.ui.components.PopupMenuEntry
import com.clearscanner.app.ui.drawer.AppDrawer
import com.clearscanner.app.ui.theme.OnScannerPrimary
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerBackground
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import com.clearscanner.app.ui.theme.ScannerAccent
import kotlinx.coroutines.launch

private sealed class ListDialog {
    data object Sort : ListDialog()
    data object NewFolder : ListDialog()
    class RenameFolder(val id: Long, val name: String) : ListDialog()
    class DeleteFolder(val id: Long, val name: String) : ListDialog()
    data object MoveToFolder : ListDialog()
    class RenameDocument(val id: Long, val title: String) : ListDialog()
    data object Support : ListDialog()
}

/**
 * The home list ("مستنداتي") and, when opened with a folder id, the inside of that folder.
 * [onBack] is non-null inside a folder.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentListScreen(
    onOpenDocument: (Long) -> Unit,
    onOpenCapture: (CaptureSource, folderId: Long?) -> Unit,
    onOpenFolder: (Long) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenHelp: () -> Unit,
    onShareDocuments: (List<Long>) -> Unit,
    onSaveDocuments: (List<Long>) -> Unit,
    onBack: (() -> Unit)? = null,
    viewModel: DocumentListViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var overflowMenuOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<ListDialog?>(null) }

    val documents by viewModel.documents.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val allFolders by viewModel.allFolders.collectAsState()
    val trashCount by viewModel.trashCount.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val query by viewModel.query.collectAsState()
    val selection by viewModel.selection.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val message by viewModel.message.collectAsState()
    val folderName by viewModel.folderName.collectAsState()
    val inFolder = viewModel.folderId != null

    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); viewModel.consumeMessage() }
    }

    var pendingGallerySave by remember { mutableStateOf<Long?>(null) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val id = pendingGallerySave
        pendingGallerySave = null
        if (granted && id != null) viewModel.saveToGallery(id)
        else if (!granted) Toast.makeText(context, "يلزم إذن التخزين للحفظ في المعرض", Toast.LENGTH_SHORT).show()
    }

    /** The original's per-document menu, shown by ⋮ and by a long-press on the document. */
    fun documentMenu(doc: DocumentListItem): List<PopupMenuEntry> = listOf(
        PopupMenuEntry.Item(Icons.Outlined.PictureAsPdf, "معاينة PDF") {
            viewModel.withPdf(doc.id) { file, title ->
                if (!ShareUtils.viewPdf(context, file, title)) Toast.makeText(context, "لا يوجد تطبيق لعرض PDF", Toast.LENGTH_SHORT).show()
            }
        },
        PopupMenuEntry.GroupDivider,
        PopupMenuEntry.Item(Icons.Outlined.Share, "مشاركة") { onShareDocuments(listOf(doc.id)) },
        PopupMenuEntry.Item(Icons.Outlined.Email, "إرسال بالبريد") {
            viewModel.withPdf(doc.id) { file, title -> ShareUtils.emailPdf(context, file, title, settings.emailTo, settings.emailSubject) }
        },
        PopupMenuEntry.Item(Icons.Outlined.Print, "طباعة") {
            viewModel.withPdf(doc.id) { file, title -> ShareUtils.print(context, file, title) }
        },
        PopupMenuEntry.GroupDivider,
        PopupMenuEntry.Item(Icons.Outlined.PhotoLibrary, "حفظ إلى المعرض") {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                pendingGallerySave = doc.id
                storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else viewModel.saveToGallery(doc.id)
        },
        PopupMenuEntry.Item(Icons.Outlined.Save, "حفظ إلى الذاكرة") { onSaveDocuments(listOf(doc.id)) },
        PopupMenuEntry.GroupDivider,
        PopupMenuEntry.Item(Icons.Outlined.Edit, "إعادة تسمية") { dialog = ListDialog.RenameDocument(doc.id, doc.title) },
        PopupMenuEntry.Item(Icons.Outlined.DriveFileMove, "نقل") {
            viewModel.startSelection(doc.id); dialog = ListDialog.MoveToFolder
        },
        PopupMenuEntry.GroupDivider,
        PopupMenuEntry.Item(Icons.Outlined.Delete, "حذف") { viewModel.moveToTrash(doc.id) }
    )

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importPdf)
    }

    BackHandler(enabled = selection != null || query != null || drawerState.isOpen) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            selection != null -> viewModel.endSelection()
            else -> viewModel.closeSearch()
        }
    }

    val content: @Composable () -> Unit = {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                val sel = selection
                when {
                    sel != null -> TopAppBar(
                        title = { Text("${sel.size} محدد") },
                        navigationIcon = { IconButton(onClick = viewModel::endSelection) { Icon(Icons.Outlined.Close, "إلغاء التحديد") } },
                        actions = {
                            IconButton(onClick = viewModel::selectAll) { Icon(Icons.Outlined.SelectAll, "تحديد الكل") }
                            IconButton(onClick = { onShareDocuments(sel.toList()); viewModel.endSelection() }, enabled = sel.isNotEmpty()) {
                                Icon(Icons.Outlined.Share, "مشاركة")
                            }
                            IconButton(onClick = { onSaveDocuments(sel.toList()); viewModel.endSelection() }, enabled = sel.isNotEmpty()) {
                                Icon(Icons.Outlined.Save, "حفظ إلى الذاكرة")
                            }
                            IconButton(onClick = viewModel::mergeSelected, enabled = sel.size >= 2) { Icon(Icons.Outlined.CallMerge, "دمج") }
                            IconButton(onClick = { dialog = ListDialog.MoveToFolder }, enabled = sel.isNotEmpty()) {
                                Icon(Icons.Outlined.DriveFileMove, "نقل إلى مجلد")
                            }
                            IconButton(onClick = viewModel::trashSelected, enabled = sel.isNotEmpty()) { Icon(Icons.Outlined.Delete, "نقل إلى المهملات") }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                    )
                    query != null -> TopAppBar(
                        title = {
                            TextField(
                                value = query.orEmpty(),
                                onValueChange = viewModel::setQuery,
                                placeholder = { Text("بحث في العناوين والنصوص") },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        navigationIcon = { IconButton(onClick = viewModel::closeSearch) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "إغلاق البحث") } },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                    )
                    else -> TopAppBar(
                        title = {
                            val name = if (inFolder) folderName ?: "" else "مستنداتي"
                            Text("$name (${documents.size})")
                        },
                        navigationIcon = {
                            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "رجوع") }
                            else IconButton(onClick = { scope.launch { drawerState.open() } }) { Icon(Icons.Outlined.Menu, "القائمة") }
                        },
                        actions = {
                            IconButton(onClick = viewModel::openSearch) { Icon(Icons.Outlined.Search, "بحث") }
                            if (!inFolder) IconButton(onClick = onOpenBackupRestore) { Icon(Icons.Outlined.CloudUpload, "النسخ الاحتياطي") }
                            Box {
                                IconButton(onClick = { overflowMenuOpen = true }) { Icon(Icons.Outlined.MoreVert, "خيارات") }
                                DarkPopupMenu(
                                    expanded = overflowMenuOpen,
                                    onDismissRequest = { overflowMenuOpen = false },
                                    entries = buildList {
                                        add(PopupMenuEntry.Item(Icons.Outlined.CheckBox, "حدد") { viewModel.startSelection() })
                                        add(
                                            if (settings.gridView) PopupMenuEntry.Item(Icons.AutoMirrored.Outlined.ViewList, "عرض كقائمة") { viewModel.toggleGrid() }
                                            else PopupMenuEntry.Item(Icons.Outlined.GridView, "عرض كشبكة") { viewModel.toggleGrid() }
                                        )
                                        add(PopupMenuEntry.Item(Icons.AutoMirrored.Outlined.Sort, "ترتيب") { dialog = ListDialog.Sort })
                                        add(PopupMenuEntry.GroupDivider)
                                        add(PopupMenuEntry.Item(Icons.Outlined.PictureAsPdf, "استيراد PDF") { pdfPicker.launch(arrayOf("application/pdf")) })
                                        add(PopupMenuEntry.Item(Icons.Outlined.Image, "استيراد الصور") { onOpenCapture(CaptureSource.GALLERY, viewModel.folderId) })
                                        add(PopupMenuEntry.GroupDivider)
                                        if (!inFolder) add(PopupMenuEntry.Item(Icons.Outlined.CreateNewFolder, "مجلد جديد") { dialog = ListDialog.NewFolder })
                                        add(PopupMenuEntry.Item(Icons.Outlined.NoteAdd, "إدراج صفحة فارغة") { viewModel.insertBlankPage() })
                                    }
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                    )
                }
            },
            bottomBar = {
                if (selection == null) {
                    BottomAppBar(containerColor = MaterialTheme.colorScheme.background) {
                        androidx.compose.foundation.layout.Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)
                        ) {
                            CaptureButton(Icons.Filled.CameraAlt, "التقاط بالكاميرا") { onOpenCapture(CaptureSource.CAMERA, viewModel.folderId) }
                            CaptureButton(Icons.Filled.Landscape, "اختيار من المعرض") { onOpenCapture(CaptureSource.GALLERY, viewModel.folderId) }
                        }
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                val sel = selection
                fun onItemClick(id: Long) = if (sel != null) viewModel.toggleSelected(id) else onOpenDocument(id)
                fun onItemLongClick(id: Long) { if (sel != null) viewModel.toggleSelected(id) }

                if (documents.isEmpty() && folders.isEmpty()) {
                    Text(
                        text = when {
                            query != null -> "لا توجد نتائج"
                            inFolder -> "المجلد فارغ — اضغط زر الكاميرا أو المعرض لإضافة مستند"
                            else -> "اضغط زر الكاميرا أو المعرض لتحويل صورك إلى ملف PDF"
                        },
                        color = OnScannerSecondary,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp)
                    )
                }

                val folderRow: @Composable (FolderListItem) -> Unit = { folder ->
                    FolderRow(
                        folder = folder,
                        onClick = { onOpenFolder(folder.id) },
                        onRename = { dialog = ListDialog.RenameFolder(folder.id, folder.name) },
                        onDelete = { dialog = ListDialog.DeleteFolder(folder.id, folder.name) }
                    )
                    ListDivider()
                }

                if (settings.gridView) {
                    LazyVerticalGrid(columns = GridCells.Adaptive(150.dp), modifier = Modifier.fillMaxSize()) {
                        items(folders, key = { "f${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { folderRow(it) }
                        items(documents, key = { it.id }) { doc ->
                            DocumentGridTile(
                                item = doc,
                                selected = sel?.contains(doc.id),
                                onClick = { onItemClick(doc.id) },
                                onLongClick = { onItemLongClick(doc.id) },
                                menuEntries = documentMenu(doc)
                            )
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(folders, key = { "f${it.id}" }) { folderRow(it) }
                        items(documents, key = { it.id }) { doc ->
                            DocumentListRow(
                                item = doc,
                                onClick = { onItemClick(doc.id) },
                                onLongClick = { onItemLongClick(doc.id) },
                                selected = sel?.contains(doc.id),
                                menuEntries = documentMenu(doc)
                            )
                            ListDivider()
                        }
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }
    }

    if (inFolder) {
        content()
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                AppDrawer(
                    trashCount = trashCount,
                    onSettings = { scope.launch { drawerState.close() }; onOpenSettings() },
                    onBackupRestore = { scope.launch { drawerState.close() }; onOpenBackupRestore() },
                    onTrash = { scope.launch { drawerState.close() }; onOpenTrash() },
                    onHelp = { scope.launch { drawerState.close() }; onOpenHelp() },
                    onSupport = { scope.launch { drawerState.close() }; dialog = ListDialog.Support }
                )
            },
            content = content
        )
    }

    when (val d = dialog) {
        ListDialog.Sort -> SortDialog(
            field = settings.sortField,
            ascending = settings.sortAscending,
            onApply = { f, asc -> viewModel.setSort(f, asc); dialog = null },
            onDismiss = { dialog = null }
        )
        ListDialog.NewFolder -> NameDialog("مجلد جديد", "", onConfirm = { viewModel.createFolder(it); dialog = null }, onDismiss = { dialog = null })
        is ListDialog.RenameFolder -> NameDialog("إعادة تسمية المجلد", d.name, onConfirm = { viewModel.renameFolder(d.id, it); dialog = null }, onDismiss = { dialog = null })
        is ListDialog.DeleteFolder -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("حذف المجلد \"${d.name}\"؟") },
            text = { Text("ستنتقل مستنداته إلى القائمة الرئيسية ولن تُحذف.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteFolder(d.id); dialog = null }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("إلغاء") } }
        )
        ListDialog.MoveToFolder -> MoveToFolderDialog(
            folders = allFolders,
            currentFolderId = viewModel.folderId,
            onPick = { viewModel.moveSelectedToFolder(it); dialog = null },
            onNewFolder = { dialog = ListDialog.NewFolder },
            onDismiss = { dialog = null }
        )
        is ListDialog.RenameDocument -> NameDialog("إعادة تسمية", d.title, onConfirm = { viewModel.renameDocument(d.id, it); dialog = null }, onDismiss = { dialog = null })
        ListDialog.Support -> SupportDialog(onDismiss = { dialog = null })
        null -> Unit
    }
}

private const val SUPPORT_EMAIL = "t101010f@gmail.com"

/** "دعم البرنامج": copyright notice; tapping the email opens the mail app. */
@Composable
private fun SupportDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("دعم البرنامج") },
        text = {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("حقوق البرنامج محفوظة ©", fontSize = 17.sp)
                Text("Thamer Al Ameer", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                Text(
                    SUPPORT_EMAIL,
                    fontSize = 16.sp,
                    color = ScannerAccent,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clickable {
                            val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:$SUPPORT_EMAIL"))
                            runCatching { context.startActivity(intent) }
                                .onFailure { Toast.makeText(context, "لا يوجد تطبيق بريد", Toast.LENGTH_SHORT).show() }
                        }
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("حسناً") } }
    )
}

/** Rounded-square capture buttons, as in the reference home screen's bottom bar. */
@Composable
private fun CaptureButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 64.dp, height = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(OnScannerPrimary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = ScannerBackground, modifier = Modifier.size(38.dp))
    }
}

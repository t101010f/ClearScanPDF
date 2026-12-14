package com.clearscanner.app.signature

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.PointF
import androidx.core.content.ContextCompat
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.LayersClear
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.clearscanner.app.capture.CaptureBottomBar
import com.clearscanner.app.capture.CaptureTopBar
import com.clearscanner.app.capture.boundary.QuadOverlay
import com.clearscanner.app.data.local.db.entity.SignatureEntity
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerBackground
import com.clearscanner.app.ui.theme.ScannerDivider
import com.clearscanner.app.ui.theme.ScannerTeal
import com.clearscanner.app.ui.theme.ScannerToolbar
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnotationScreen(onDone: () -> Unit, viewModel: AnnotationViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val saved by viewModel.savedSignatures.collectAsState()
    var showColorPicker by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SignatureEntity?>(null) }
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    LaunchedEffect(state.done) { if (state.done) onDone() }
    LaunchedEffect(state.message) {
        state.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); viewModel.consumeMessage() }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::loadScanSource)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (ok && uri != null) viewModel.loadScanSource(uri)
    }
    fun launchCamera() {
        val uri = viewModel.newCameraUri()
        pendingCameraUri = uri
        runCatching { cameraLauncher.launch(uri) }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else Toast.makeText(context, "يلزم إذن الكاميرا", Toast.LENGTH_SHORT).show()
    }

    when (state.sheet) {
        SignatureSheet.DRAW -> {
            SignatureDrawScreen(
                color = state.brushColor,
                onCancel = { viewModel.openSheet(SignatureSheet.NONE) },
                onSave = { strokes, width -> viewModel.saveDrawnSignature(strokes, width, state.brushColor) }
            )
            return
        }
        SignatureSheet.SCAN_CROP -> {
            BackHandler { viewModel.cancelScan() }
            val source = state.scanSource
            Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
                CaptureTopBar(title = "امسح توقيعك ضوئيًا", onBack = viewModel::cancelScan)
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    if (source != null && state.scanCorners.size == 4) {
                        QuadOverlay(source, state.scanCorners, viewModel::updateScanCorners, Modifier.fillMaxSize())
                    }
                    if (state.busy) CircularProgressIndicator()
                }
                CaptureBottomBar(onConfirm = viewModel::confirmScan, confirmEnabled = !state.busy) {
                    Text("حدد التوقيع فقط ثم اضغط ✓", color = OnScannerSecondary, modifier = Modifier.padding(start = 8.dp))
                }
            }
            return
        }
        else -> Unit
    }

    val drawingMode = state.mode != ToolMode.SELECT
    BackHandler { if (drawingMode) viewModel.setMode(ToolMode.SELECT) else onDone() }

    Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
        CaptureTopBar(title = "ضع الكلمة المناسبة", onBack = onDone) {
            if (state.selectedSignatureId != null) {
                IconButton(onClick = viewModel::removeSelectedSignature) { Icon(Icons.Outlined.Delete, contentDescription = "حذف التوقيع") }
            }
            IconButton(onClick = viewModel::undo, enabled = state.canUndo) {
                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "تراجع")
            }
            IconButton(onClick = viewModel::redo, enabled = state.canRedo) {
                Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "إعادة")
            }
            IconButton(onClick = viewModel::confirm, enabled = !state.busy) {
                Icon(Icons.Outlined.Check, contentDescription = "حفظ")
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            state.page?.let { page -> AnnotationCanvas(page, state, viewModel) }
            if (state.page == null || state.busy) CircularProgressIndicator()
        }

        if (drawingMode) {
            PenPanel(
                state = state,
                onSize = viewModel::setBrushSize,
                onOpacity = viewModel::setBrushOpacity,
                onColor = { viewModel.setBrushColor(it); viewModel.setMode(ToolMode.PEN) },
                onCustomColor = { showColorPicker = true },
                onEyedropper = { viewModel.setMode(ToolMode.EYEDROPPER) },
                onEraser = { viewModel.setMode(if (state.mode == ToolMode.ERASER) ToolMode.PEN else ToolMode.ERASER) },
                onDone = { viewModel.setMode(ToolMode.SELECT) }
            )
        } else {
            DefaultToolbar(
                saved = saved,
                onPlace = viewModel::placeSignature,
                onDelete = { pendingDelete = it },
                onAdd = { viewModel.openSheet(SignatureSheet.PICKER) },
                onBrush = { viewModel.setMode(ToolMode.PEN) }
            )
        }
    }

    if (state.sheet == SignatureSheet.PICKER) {
        ModalBottomSheet(onDismissRequest = { viewModel.openSheet(SignatureSheet.NONE) }, containerColor = ScannerToolbar) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                SheetRow(Icons.Outlined.Draw, "ارسم التوقيع") { viewModel.openSheet(SignatureSheet.DRAW) }
                SheetRow(Icons.Outlined.DocumentScanner, "امسح توقيعك ضوئيًا (من المعرض)") {
                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                SheetRow(Icons.Outlined.PhotoCamera, "امسح توقيعك ضوئيًا (بالكاميرا)") {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                    else cameraPermission.launch(Manifest.permission.CAMERA)
                }
                if (saved.isNotEmpty()) {
                    Text("توقيع", fontSize = 17.sp, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp))
                    SignatureThumbs(saved, onClick = viewModel::placeSignature, onLongClick = { pendingDelete = it })
                    Text("اضغط مطولاً على توقيع لحذفه", color = OnScannerSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 20.dp, top = 6.dp))
                }
            }
        }
    }
    pendingDelete?.let { sig ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("حذف التوقيع") },
            text = { Text("حذف هذا التوقيع المحفوظ؟") },
            confirmButton = { TextButton(onClick = { viewModel.deleteSavedSignature(sig); pendingDelete = null }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("إلغاء") } }
        )
    }

    if (showColorPicker) {
        ColorPickerDialog(
            initial = state.brushColor,
            onDismiss = { showColorPicker = false },
            onPick = { viewModel.addCustomColor(it); viewModel.setMode(ToolMode.PEN); showColorPicker = false }
        )
    }
}

@Composable
private fun AnnotationCanvas(page: android.graphics.Bitmap, state: AnnotationUiState, viewModel: AnnotationViewModel) {
    val pageImage = remember(page) { page.asImageBitmap() }
    val density = LocalDensity.current
    val latestState by rememberUpdatedState(state)

    // Coordinates below assume x grows rightward; the app itself is RTL.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val containerW = constraints.maxWidth.toFloat()
            val containerH = constraints.maxHeight.toFloat()
            val scale = minOf(containerW / page.width, containerH / page.height)
            val drawnW = page.width * scale
            val drawnH = page.height * scale
            val left = (containerW - drawnW) / 2f
            val top = (containerH - drawnH) / 2f
            val geometry by rememberUpdatedState(floatArrayOf(left, top, drawnW, drawnH))

            fun toFraction(o: Offset): PointF {
                val g = geometry
                return PointF(((o.x - g[0]) / g[2]).coerceIn(0f, 1f), ((o.y - g[1]) / g[3]).coerceIn(0f, 1f))
            }

            Image(
                bitmap = pageImage,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                    .size(with(density) { drawnW.toDp() }, with(density) { drawnH.toDp() })
            )

            // Ink layer + drawing gestures.
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { o ->
                            val p = toFraction(o)
                            when (latestState.mode) {
                                ToolMode.PEN -> { viewModel.beginStroke(p); viewModel.endStroke() }
                                ToolMode.ERASER -> viewModel.eraseAt(p, 0.025f, geometry[3] / geometry[2])
                                ToolMode.EYEDROPPER -> viewModel.sampleColor(p)
                                ToolMode.SELECT -> viewModel.selectSignature(null)
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { o ->
                                when (latestState.mode) {
                                    ToolMode.PEN -> viewModel.beginStroke(toFraction(o))
                                    ToolMode.ERASER -> viewModel.eraseAt(toFraction(o), 0.025f, geometry[3] / geometry[2])
                                    else -> Unit
                                }
                            },
                            onDrag = { change, _ ->
                                when (latestState.mode) {
                                    ToolMode.PEN -> { change.consume(); viewModel.extendStroke(toFraction(change.position)) }
                                    ToolMode.ERASER -> { change.consume(); viewModel.eraseAt(toFraction(change.position), 0.025f, geometry[3] / geometry[2]) }
                                    else -> Unit
                                }
                            },
                            onDragEnd = { if (latestState.mode == ToolMode.PEN) viewModel.endStroke() },
                            onDragCancel = { if (latestState.mode == ToolMode.PEN) viewModel.endStroke() }
                        )
                    }
            ) {
                state.layers.strokes.forEach { stroke ->
                    if (stroke.points.isEmpty()) return@forEach
                    val path = Path()
                    stroke.points.forEachIndexed { i, p ->
                        val x = left + p.x * drawnW
                        val y = top + p.y * drawnH
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    if (stroke.points.size == 1) path.lineTo(left + stroke.points[0].x * drawnW + 0.1f, top + stroke.points[0].y * drawnH)
                    drawPath(
                        path,
                        Color(stroke.color).copy(alpha = stroke.opacity / 100f),
                        style = Stroke(width = stroke.widthFraction * drawnW, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }

            // Placed signatures (interactive only in select mode).
            state.layers.signatures.forEach { sig ->
                val w = drawnW * sig.widthFraction
                val h = w * sig.bitmap.height / sig.bitmap.width
                val sx = left + drawnW * sig.centerX - w / 2f
                val sy = top + drawnH * sig.centerY - h / 2f
                val selected = sig.id == state.selectedSignatureId
                val image = remember(sig.bitmap) { sig.bitmap.asImageBitmap() }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }
                        .size(with(density) { w.toDp() }, with(density) { h.toDp() })
                        .then(if (selected) Modifier.border(1.dp, ScannerTeal) else Modifier)
                        .then(
                            if (state.mode == ToolMode.SELECT) Modifier
                                .pointerInput(sig.id) { detectTapGestures { viewModel.selectSignature(sig.id) } }
                                .pointerInput(sig.id) {
                                    detectDragGestures(
                                        onDragStart = { viewModel.selectSignature(sig.id); viewModel.beginSignatureGesture() },
                                        onDragEnd = viewModel::endSignatureGesture,
                                        onDragCancel = viewModel::endSignatureGesture
                                    ) { change, drag ->
                                        change.consume()
                                        viewModel.moveSignature(sig.id, drag.x / geometry[2], drag.y / geometry[3])
                                    }
                                }
                            else Modifier
                        )
                ) { Image(bitmap = image, contentDescription = null, modifier = Modifier.fillMaxSize()) }

                if (selected && state.mode == ToolMode.SELECT) {
                    val handle = 28.dp
                    val handlePx = with(density) { handle.toPx() }
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((sx + w - handlePx / 2).roundToInt(), (sy + h - handlePx / 2).roundToInt()) }
                            .size(handle)
                            .background(ScannerTeal, CircleShape)
                            .border(2.dp, Color.White, CircleShape)
                            .pointerInput(sig.id) {
                                detectDragGestures(
                                    onDragStart = { viewModel.beginSignatureGesture() },
                                    onDragEnd = viewModel::endSignatureGesture,
                                    onDragCancel = viewModel::endSignatureGesture
                                ) { change, drag ->
                                    change.consume()
                                    viewModel.resizeSignature(sig.id, (drag.x + drag.y) / 2f / geometry[2])
                                }
                            }
                    )
                }
            }
        }
    }
}

/** Default bottom bar (reference screenshot 9): saved signatures on the start side, + and brush on the end side. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DefaultToolbar(
    saved: List<SignatureEntity>,
    onPlace: (SignatureEntity) -> Unit,
    onDelete: (SignatureEntity) -> Unit,
    onAdd: () -> Unit,
    onBrush: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ScannerToolbar)
            .navigationBarsPadding()
            .height(150.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("توقيع", fontSize = 17.sp, modifier = Modifier.padding(bottom = 8.dp))
            if (saved.isEmpty()) {
                Text("اضغط + لإضافة توقيع", color = OnScannerSecondary)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(saved, key = { it.id }) { sig ->
                        Box(
                            modifier = Modifier
                                .size(width = 110.dp, height = 76.dp)
                                .background(Color.White)
                                .combinedClickable(onClick = { onPlace(sig) }, onLongClick = { onDelete(sig) })
                                .padding(6.dp),
                            contentAlignment = Alignment.Center
                        ) { AsyncImage(model = File(sig.imagePath), contentDescription = null, contentScale = ContentScale.Fit) }
                    }
                }
            }
        }
        VerticalDivider(modifier = Modifier.fillMaxHeight(), color = ScannerDivider, thickness = 2.dp)
        Column(modifier = Modifier.width(88.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onAdd, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Outlined.Add, contentDescription = "إضافة توقيع", modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = onBrush, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Outlined.Brush, contentDescription = "قلم", modifier = Modifier.size(32.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SignatureThumbs(saved: List<SignatureEntity>, onClick: (SignatureEntity) -> Unit, onLongClick: (SignatureEntity) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 20.dp)) {
        items(saved, key = { it.id }) { sig ->
            Box(
                modifier = Modifier
                    .size(width = 110.dp, height = 76.dp)
                    .background(Color.White)
                    .combinedClickable(onClick = { onClick(sig) }, onLongClick = { onLongClick(sig) })
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) { AsyncImage(model = File(sig.imagePath), contentDescription = null, contentScale = ContentScale.Fit) }
        }
    }
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = ScannerToolbar),
        modifier = Modifier.clickable(onClick = onClick)
    )
}

/** "ارسم التوقيع": white pad, ink in the current pen colour. */
@Composable
private fun SignatureDrawScreen(
    color: Int,
    onCancel: () -> Unit,
    onSave: (List<List<Offset>>, Float) -> Unit
) {
    var strokes by remember { mutableStateOf(listOf<List<Offset>>()) }
    val widthPx = with(LocalDensity.current) { 3.dp.toPx() }
    BackHandler(onBack = onCancel)
    Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
        CaptureTopBar(title = "ارسم التوقيع", onBack = onCancel) {
            IconButton(onClick = { strokes = emptyList() }) { Icon(Icons.Outlined.LayersClear, contentDescription = "مسح") }
            IconButton(onClick = { onSave(strokes, widthPx) }, enabled = strokes.isNotEmpty()) {
                Icon(Icons.Outlined.Check, contentDescription = "حفظ")
            }
        }
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp).background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            if (strokes.isEmpty()) Text("وقّع هنا", color = Color.LightGray, fontSize = 22.sp)
            SignaturePadCanvas(
                strokes = strokes,
                onStrokesChange = { strokes = it },
                strokeWidthPx = widthPx,
                inkColor = Color(color),
                modifier = Modifier.fillMaxSize()
            )
        }
        Text(
            "سيُحفظ التوقيع لاستخدامه لاحقاً في مستندات أخرى",
            color = OnScannerSecondary,
            modifier = Modifier.navigationBarsPadding().padding(16.dp)
        )
    }
}

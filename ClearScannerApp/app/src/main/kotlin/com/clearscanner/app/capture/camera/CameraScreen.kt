package com.clearscanner.app.capture.camera

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaActionSound
import android.net.Uri
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.material.icons.outlined.Translate
import com.clearscanner.app.ui.theme.ScannerAccent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.compose.foundation.Canvas
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import com.clearscanner.app.imaging.BitmapDownsampler
import com.clearscanner.app.translate.LiveBlock
import com.clearscanner.app.translate.PageTranslator
import com.clearscanner.app.translate.TranslationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import coil.compose.AsyncImage
import java.io.File
import java.util.UUID

private val flashModes = listOf(ImageCapture.FLASH_MODE_OFF, ImageCapture.FLASH_MODE_AUTO, ImageCapture.FLASH_MODE_ON)

/**
 * In-app scanner camera. Single mode returns after one shot; batch mode ("مسح مجمّع") keeps
 * capturing until "تم". Photos are written to the cache and returned as file Uris.
 */
@Composable
fun CameraScreen(
    targetLongEdge: Int,
    shutterSound: Boolean,
    translateOn: Boolean,
    onTranslateChange: (Boolean) -> Unit,
    translator: PageTranslator,
    onTranslatedPageSaved: (File, String, List<Uri>) -> Unit,
    onCaptured: (List<Uri>) -> Unit,
    onGallery: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    LaunchedEffect(Unit) { if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    val shots = remember { mutableStateListOf<Uri>() }
    var batch by remember { mutableStateOf(false) }
    var flashIndex by remember { mutableIntStateOf(0) }
    var capturing by remember { mutableStateOf(false) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(targetLongEdge, targetLongEdge * 3 / 4),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
            )
            .build()
    }
    // ---- Live translation: analysed frames → Arabic overlay (nothing is saved) ----
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val analysis = remember {
        ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    )
                    .build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var liveBlocks by remember { mutableStateOf<List<LiveBlock>>(emptyList()) }
    var liveFrameSize by remember { mutableStateOf(IntSize.Zero) }
    var liveStatus by remember { mutableStateOf<String?>(null) }
    var snapshotBusy by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<FrozenTranslation?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            analysis.clearAnalyzer()
            analysisExecutor.shutdown()
        }
    }

    val liveActive = translateOn && frozen == null && !snapshotBusy
    LaunchedEffect(liveActive) {
        if (!liveActive) {
            analysis.clearAnalyzer()
            liveBlocks = emptyList()
            liveStatus = null
            return@LaunchedEffect
        }
        liveStatus = "وجّه الكاميرا إلى نص إنجليزي"
        val busy = AtomicBoolean(false)
        var lastRun = 0L
        var emptyFrames = 0
        analysis.setAnalyzer(analysisExecutor) { proxy ->
            val now = SystemClock.elapsedRealtime()
            if (busy.get() || now - lastRun < 700) { proxy.close(); return@setAnalyzer }
            busy.set(true)
            lastRun = now
            val frame = try {
                val raw = proxy.toBitmap()
                val rotation = proxy.imageInfo.rotationDegrees
                if (rotation == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
                    .also { raw.recycle() }
            } catch (e: Exception) {
                null
            } finally {
                proxy.close()
            }
            if (frame == null) { busy.set(false); return@setAnalyzer }
            scope.launch(Dispatchers.Default) {
                try {
                    val blocks = translator.liveBlocks(frame)
                    withContext(Dispatchers.Main) {
                        if (blocks.isEmpty()) {
                            if (++emptyFrames >= 3) { liveBlocks = emptyList(); liveStatus = "وجّه الكاميرا إلى نص إنجليزي" }
                        } else {
                            emptyFrames = 0
                            liveFrameSize = IntSize(frame.width, frame.height)
                            liveBlocks = blocks
                            liveStatus = null
                        }
                    }
                } catch (e: TranslationException) {
                    withContext(Dispatchers.Main) { liveBlocks = emptyList(); liveStatus = e.message }
                } catch (e: Exception) {
                    // A bad frame is skipped; the next one is tried.
                } finally {
                    frame.recycle()
                    busy.set(false)
                }
            }
        }
    }

    val sound = remember { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }
    DisposableEffect(Unit) { onDispose { sound.release() } }

    BackHandler { if (shots.isNotEmpty()) onCaptured(shots.toList()) else onCancel() }
    BackHandler(enabled = frozen != null) { frozen?.file?.delete(); frozen = null }

    /** "تثبيت": a full-resolution shot, translated precisely, shown for reading; nothing is saved unless chosen. */
    fun freezeAndTranslate() {
        if (snapshotBusy || capturing) return
        snapshotBusy = true
        val dir = File(context.cacheDir, "capture").apply { mkdirs() }
        val raw = File(dir, "${UUID.randomUUID()}.jpg")
        imageCapture.flashMode = flashModes[flashIndex]
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(raw).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    scope.launch {
                        try {
                            val bitmap = withContext(Dispatchers.IO) { BitmapDownsampler.decode(context, Uri.fromFile(raw), targetLongEdge) }
                                ?: throw TranslationException("تعذّر فتح الصورة")
                            val result = try {
                                withContext(Dispatchers.Default) { translator.translate(bitmap) }
                            } finally {
                                bitmap.recycle()
                            }
                            val out = File(dir, "${UUID.randomUUID()}_translated.jpg")
                            withContext(Dispatchers.IO) { out.outputStream().use { result.bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
                            result.bitmap.recycle()
                            frozen = FrozenTranslation(out, result.text)
                        } catch (e: TranslationException) {
                            Toast.makeText(context, e.message ?: "تعذّرت الترجمة", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(context, "تعذّرت الترجمة", Toast.LENGTH_SHORT).show()
                        } finally {
                            raw.delete()
                            snapshotBusy = false
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    snapshotBusy = false
                    Toast.makeText(context, "تعذر الالتقاط", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    fun takePhoto() {
        if (capturing) return
        capturing = true
        val dir = File(context.cacheDir, "capture").apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        imageCapture.flashMode = flashModes[flashIndex]
        if (shutterSound) sound.play(MediaActionSound.SHUTTER_CLICK)
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    capturing = false
                    shots.add(Uri.fromFile(file))
                    if (!batch) onCaptured(shots.toList())
                }

                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    Toast.makeText(context, "تعذر الالتقاط", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val view = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    providerFuture.addListener({
                        val provider = providerFuture.get()
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis)
                        }.onFailure { Toast.makeText(ctx, "تعذر تشغيل الكاميرا", Toast.LENGTH_SHORT).show() }
                    }, ContextCompat.getMainExecutor(ctx))
                    view
                }
            )
        } else {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("يلزم إذن الكاميرا للمسح الضوئي", color = Color.White)
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(top = 16.dp)) {
                    Text("السماح")
                }
            }
        }

        // Live Arabic overlay (image pixels → screen with the preview's FIT_CENTER scaling)
        if (liveActive && liveBlocks.isNotEmpty() && liveFrameSize.width > 0) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val iw = liveFrameSize.width.toFloat()
                val ih = liveFrameSize.height.toFloat()
                val scale = minOf(size.width / iw, size.height / ih)
                val ox = (size.width - iw * scale) / 2f
                val oy = (size.height - ih * scale) / 2f
                drawIntoCanvas { c ->
                    val nc = c.nativeCanvas
                    nc.save()
                    nc.translate(ox, oy)
                    nc.scale(scale, scale)
                    liveBlocks.forEach { translator.drawBlock(nc, it) }
                    nc.restore()
                }
            }
        }
        if (liveActive) {
            liveStatus?.let { status ->
                Text(
                    status,
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 68.dp)
                        .background(Color(0xAA000000), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            Button(
                onClick = { freezeAndTranslate() },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 132.dp)
            ) { Text("تثبيت وترجمة دقيقة") }
        }
        if (snapshotBusy) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text("جارٍ الترجمة الدقيقة…", color = Color.White, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }

        // Top: back · flash · single/batch
        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0x99000000)).statusBarsPadding().height(60.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { if (shots.isNotEmpty()) onCaptured(shots.toList()) else onCancel() }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع", tint = Color.White)
            }
            Box(Modifier.weight(1f))
            IconButton(onClick = { flashIndex = (flashIndex + 1) % flashModes.size }) {
                Icon(
                    when (flashModes[flashIndex]) {
                        ImageCapture.FLASH_MODE_ON -> Icons.Outlined.FlashOn
                        ImageCapture.FLASH_MODE_AUTO -> Icons.Outlined.FlashAuto
                        else -> Icons.Outlined.FlashOff
                    },
                    contentDescription = "الفلاش",
                    tint = Color.White
                )
            }
            Column(
                modifier = Modifier.clickable { onTranslateChange(!translateOn) }.padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Outlined.Translate,
                    contentDescription = "ترجمة",
                    tint = if (translateOn) ScannerAccent else Color.White
                )
                Text("ترجمة", color = if (translateOn) ScannerAccent else Color.White, fontSize = 11.sp)
            }
            ModeToggle(batch = batch, onChange = { batch = it })
        }

        // Bottom: gallery · shutter · last shot + done
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0x99000000))
                .navigationBarsPadding()
                .height(120.dp)
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onGallery, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = "المعرض", tint = Color.White, modifier = Modifier.size(34.dp))
            }
            Box(
                modifier = Modifier
                    .size(78.dp)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(if (capturing) Color.Gray else Color.White)
                    .clickable(enabled = hasPermission && !capturing) { takePhoto() }
            )
            Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
                if (shots.isNotEmpty()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            AsyncImage(
                                model = shots.last(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)).border(2.dp, Color.White, RoundedCornerShape(6.dp))
                            )
                            Text(
                                "${shots.size}",
                                color = Color.White,
                                fontSize = 12.sp,
                                modifier = Modifier.background(Color(0xFF178F80), CircleShape).padding(horizontal = 6.dp)
                            )
                        }
                        TextButton(onClick = { onCaptured(shots.toList()) }) { Text("تم", color = Color.White) }
                    }
                }
            }
        }

        frozen?.let { result ->
            Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                AsyncImage(
                    model = result.file,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.weight(1f).fillMaxWidth().statusBarsPadding()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { result.file.delete(); frozen = null }) { Text("إلغاء", color = Color.White) }
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(result.text))
                        Toast.makeText(context, "تم نسخ النص العربي", Toast.LENGTH_SHORT).show()
                    }) { Text("نسخ النص", color = Color.White) }
                    Button(onClick = {
                        val keep = result
                        frozen = null
                        onTranslatedPageSaved(keep.file, keep.text, shots.toList())
                    }) { Text("حفظ الترجمة") }
                }
            }
        }
    }
}

/** A translated full-resolution shot waiting for "حفظ" or "إلغاء". */
private class FrozenTranslation(val file: File, val text: String)

@Composable
private fun ModeToggle(batch: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x55FFFFFF)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(false to "فردي", true to "مجمّع").forEach { (value, label) ->
            Text(
                label,
                color = if (batch == value) Color.Black else Color.White,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (batch == value) Color.White else Color.Transparent)
                    .clickable { onChange(value) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}
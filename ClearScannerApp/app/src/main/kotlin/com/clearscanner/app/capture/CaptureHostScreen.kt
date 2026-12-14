package com.clearscanner.app.capture

import android.net.Uri
import android.widget.Toast
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.ContextCompat
import com.clearscanner.app.capture.camera.CameraScreen
import com.clearscanner.app.data.settings.AppSettings
import com.clearscanner.app.data.settings.ImagePickerType
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.clearscanner.app.capture.boundary.BoundaryAdjustScreen
import com.clearscanner.app.capture.filter.FilterSelectScreen
import com.clearscanner.app.capture.review.PageReviewScreen
import com.clearscanner.app.ui.theme.ScannerBackground

@Composable
fun CaptureHostScreen(
    onFinished: (documentId: Long) -> Unit,
    onCancel: () -> Unit,
    viewModel: CaptureSessionViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var initialLaunchDone by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var showInAppCamera by rememberSaveable { mutableStateOf(false) }
    val settings by viewModel.settings.collectAsState()
    val scope = rememberCoroutineScope()

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        viewModel.addSources(if (saved && uri != null) listOf(uri) else emptyList())
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        viewModel.addSources(uris)
    }
    val galleryAppLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        viewModel.addSources(uris)
    }

    fun launchSystemCamera() {
        val uri = viewModel.newCameraUri()
        pendingCameraUri = uri
        runCatching { cameraLauncher.launch(uri) }.onFailure {
            Toast.makeText(context, "تعذر فتح الكاميرا", Toast.LENGTH_SHORT).show()
            viewModel.addSources(emptyList())
        }
    }

    // CAMERA is declared in the manifest, so even the system camera intent needs it granted.
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchSystemCamera() else {
            Toast.makeText(context, "يلزم إذن الكاميرا", Toast.LENGTH_SHORT).show()
            viewModel.addSources(emptyList())
        }
    }

    fun launchCamera(s: AppSettings) {
        if (s.usesCameraX) {
            showInAppCamera = true
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchSystemCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    fun launchGallery(s: AppSettings) {
        when (s.imagePicker) {
            ImagePickerType.PHOTO_PICKER -> galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            ImagePickerType.GALLERY_APP -> galleryAppLauncher.launch("image/*")
        }
    }

    LaunchedEffect(Unit) {
        if (!initialLaunchDone) {
            initialLaunchDone = true
            val s = viewModel.currentSettings()
            when (viewModel.source) {
                CaptureSource.CAMERA -> launchCamera(s)
                CaptureSource.GALLERY -> launchGallery(s)
                CaptureSource.EDIT_PAGE -> Unit
            }
        }
    }

    // Registered before the camera early-return below so messages (e.g. model download) show over the camera.
    LaunchedEffect(state.error) {
        state.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.clearError()
        }
    }

    if (showInAppCamera) {
        CameraScreen(
            targetLongEdge = settings.imageQuality.longEdge,
            shutterSound = settings.shutterSound,
            translateOn = settings.translateOnCapture,
            onTranslateChange = viewModel::onTranslateToggled,
            translator = viewModel.pageTranslator,
            onTranslatedPageSaved = { file, text, shots -> showInAppCamera = false; viewModel.addTranslatedPage(file, text, shots) },
            onCaptured = { uris -> showInAppCamera = false; viewModel.addSources(uris) },
            onGallery = { showInAppCamera = false; scope.launch { launchGallery(viewModel.currentSettings()) } },
            onCancel = { showInAppCamera = false; viewModel.addSources(emptyList()) }
        )
        return
    }

    LaunchedEffect(state.finishedDocumentId) { state.finishedDocumentId?.let(onFinished) }
    LaunchedEffect(state.cancelled) { if (state.cancelled) onCancel() }
    fun requestExit() {
        if (state.pages.isEmpty()) onCancel() else confirmDiscard = true
    }

    BackHandler {
        when (state.step) {
            CaptureStep.FILTER -> viewModel.backToBoundary()
            CaptureStep.BOUNDARY -> if (state.pages.isEmpty()) onCancel() else viewModel.goToReview()
            else -> requestExit()
        }
    }

    when (state.step) {
        CaptureStep.BOUNDARY -> BoundaryAdjustScreen(
            state = state,
            onCornersChange = viewModel::updateCorners,
            onRotate = viewModel::rotateSource,
            onSelectAll = viewModel::resetCornersToFullFrame,
            onResetSelection = viewModel::resetCornersToDefault,
            onConfirm = viewModel::confirmBoundary,
            onBack = { if (state.pages.isEmpty()) onCancel() else viewModel.goToReview() }
        )

        CaptureStep.FILTER -> FilterSelectScreen(
            state = state,
            onSelectMode = viewModel::selectMode,
            onToggleColor = viewModel::toggleColor,
            onAdjust = viewModel::setAdjustments,
            onResetEdits = viewModel::resetFilterEdits,
            onRotate = viewModel::rotateWarped,
            onRecrop = viewModel::backToBoundary,
            onConfirm = viewModel::confirmFilter
        )

        CaptureStep.ADD_MORE, CaptureStep.REVIEW -> PageReviewScreen(
            state = state,
            onAddFromCamera = { launchCamera(settings) },
            onAddFromGallery = { launchGallery(settings) },
            onMove = viewModel::movePage,
            onDelete = viewModel::deletePage,
            onRedo = viewModel::redoPage,
            onSave = viewModel::finish,
            onBack = ::requestExit
        )

        CaptureStep.WAITING_FOR_SOURCE, CaptureStep.SAVING -> Box(
            modifier = Modifier.fillMaxSize().background(ScannerBackground),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("تجاهل الصفحات؟") },
            text = { Text("سيتم حذف الصفحات الملتقطة ولن يُحفظ المستند.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; onCancel() }) { Text("تجاهل") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("إلغاء") } }
        )
    }
}

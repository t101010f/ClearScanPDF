package com.clearscanner.app.capture

import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import com.clearscanner.app.imaging.ScanMode
import java.util.UUID

enum class CaptureSource { CAMERA, GALLERY, EDIT_PAGE }

enum class CaptureStep { WAITING_FOR_SOURCE, BOUNDARY, FILTER, ADD_MORE, REVIEW, SAVING }

/** A page that has been cropped and filtered and written to app storage. */
data class CapturedPage(
    val id: String = UUID.randomUUID().toString(),
    val sourceUri: Uri,
    val corners: List<PointF>,
    val mode: ScanMode,
    val colored: Boolean,
    val finalPath: String,
    /** Arabic text of a translated page (written to the page's OCR text when the document is saved). */
    val translatedText: String? = null
)

data class CaptureSessionState(
    val step: CaptureStep = CaptureStep.WAITING_FOR_SOURCE,
    val pages: List<CapturedPage> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    // Boundary step
    val source: Bitmap? = null,
    val sourceUri: Uri? = null,
    val corners: List<PointF> = emptyList(),
    // Filter step
    val mode: ScanMode = ScanMode.ORIGINAL,
    val colored: Boolean = true,
    val filterPreview: Bitmap? = null,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    // Navigation result
    val finishedDocumentId: Long? = null,
    val cancelled: Boolean = false
) {
    val cornersUsable: Boolean
        get() = source != null && corners.size == 4 &&
            com.clearscanner.app.capture.boundary.QuadGeometry.isUsable(corners, source.width, source.height)
}

package com.clearscanner.app.data.settings

import com.clearscanner.app.data.local.db.entity.PdfPageSize

enum class ThemeMode(val label: String) { SYSTEM("حسب النظام"), DARK("داكن"), LIGHT("فاتح") }

enum class CameraEngine(val label: String) { CAMERAX("كاميرا التطبيق (CameraX)"), SYSTEM_CAMERA("تطبيق الكاميرا في الهاتف") }

enum class ImagePickerType(val label: String) { PHOTO_PICKER("منتقي صور النظام"), GALLERY_APP("تطبيق المعرض") }

enum class ImageQuality(val label: String, val longEdge: Int) {
    LOW("منخفضة", 1600),
    MEDIUM("متوسطة", 2400),
    HIGH("عالية", 3508),
    MAX("أقصى دقة", 4096)
}

enum class GalleryFileName(val label: String) {
    DOCUMENT_NAME("اسم المستند ورقم الصفحة"),
    DATE_TIME("التاريخ والوقت"),
    PREFIX_DATE("TScanner_التاريخ")
}

enum class PdfResolution(val label: String, val dpi: Int) { LOW("منخفضة (72 dpi)", 72), MEDIUM("متوسطة (150 dpi)", 150), HIGH("عالية (300 dpi)", 300) }

enum class PdfOrientation(val label: String) { AUTO("تلقائي"), PORTRAIT("عمودي"), LANDSCAPE("أفقي") }

enum class PdfContentMode(val label: String) { FIT("ملاءمة الصفحة"), FILL("ملء الصفحة"), STRETCH("تمديد") }

enum class OcrLanguage(val label: String, val tesseractCode: String) {
    ARABIC_ENGLISH("العربية + English", "ara+eng"),
    ARABIC("العربية", "ara"),
    ENGLISH("English", "eng")
}

/** "نوع الملف" in the save/share screen; TEXT (share only) sends the OCR text in the message itself. */
enum class ExportFileType(val label: String) { PDF(".pdf"), JPG(".jpg"), TXT(".txt"), TEXT("نص") }

/** "حجم الملف": JPEG quality per choice and the original's size-estimate ratio (percent of actual). */
enum class ExportFileSize(val label: String, val jpegQuality: Int, val estimatePercent: Int) {
    LARGE("كبير", 100, 100),
    MEDIUM("متوسط", 80, 26),
    SMALL("صغير", 60, 20),
    SMALLEST("صغير جدا", 40, 15)
}

enum class SortField(val label: String) { MODIFIED("تاريخ التعديل"), CREATED("تاريخ الإنشاء"), NAME("الاسم"), SIZE("الحجم") }

/** Accent colours offered in Settings; the first one (teal) matches the reference app. */
val AccentPalette: List<Int> = listOf(
    0xFF178F80, 0xFF2196F3, 0xFF3F51B5, 0xFF9C27B0, 0xFFE91E63, 0xFFF44336, 0xFFFF9800, 0xFF4CAF50
).map { it.toInt() }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentColor: Int = AccentPalette.first(),
    val useInAppCamera: Boolean = true,
    val cameraEngine: CameraEngine = CameraEngine.CAMERAX,
    val shutterSound: Boolean = true,
    val imagePicker: ImagePickerType = ImagePickerType.PHOTO_PICKER,
    val imageQuality: ImageQuality = ImageQuality.HIGH,
    val autoSaveToGallery: Boolean = false,
    val galleryFileName: GalleryFileName = GalleryFileName.DOCUMENT_NAME,
    val documentNameTemplate: String = DEFAULT_NAME_TEMPLATE,
    val pdfPageSize: PdfPageSize = PdfPageSize.A4,
    val pdfResolution: PdfResolution = PdfResolution.HIGH,
    val pdfOrientation: PdfOrientation = PdfOrientation.AUTO,
    val pdfContentMode: PdfContentMode = PdfContentMode.FIT,
    val emailTo: String = "",
    val emailSubject: String = "",
    val ocrLanguage: OcrLanguage = OcrLanguage.ARABIC_ENGLISH,
    val trashAutoDelete: Boolean = true,
    val gridView: Boolean = false,
    val sortField: SortField = SortField.MODIFIED,
    val sortAscending: Boolean = false,
    val exportFileType: ExportFileType = ExportFileType.PDF,
    val exportFileSize: ExportFileSize = ExportFileSize.LARGE,
    val saveFolderUri: String? = null,
    val saveFolderName: String? = null,
    val overwriteExisting: Boolean = true,
    /** Camera "ترجمة" toggle: pages captured by the in-app camera also get an Arabic-translated copy. */
    val translateOnCapture: Boolean = false,
    /** Package/activity component names of share targets, most recent first. */
    val recentShareApps: List<String> = emptyList()
) {
    /** In-app CameraX is used only when both the toggle and the engine choice ask for it. */
    val usesCameraX: Boolean get() = useInAppCamera && cameraEngine == CameraEngine.CAMERAX

    companion object {
        const val DEFAULT_NAME_TEMPLATE = "مستند {n}"
    }
}

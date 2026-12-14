package com.clearscanner.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clearscanner.app.data.local.db.entity.PdfPageSize
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val accent = intPreferencesKey("accent_color")
        val inAppCamera = booleanPreferencesKey("in_app_camera")
        val cameraEngine = stringPreferencesKey("camera_engine")
        val shutterSound = booleanPreferencesKey("shutter_sound")
        val imagePicker = stringPreferencesKey("image_picker")
        val imageQuality = stringPreferencesKey("image_quality")
        val autoSaveGallery = booleanPreferencesKey("auto_save_gallery")
        val galleryFileName = stringPreferencesKey("gallery_file_name")
        val nameTemplate = stringPreferencesKey("name_template")
        val pdfPageSize = stringPreferencesKey("pdf_page_size")
        val pdfResolution = stringPreferencesKey("pdf_resolution")
        val pdfOrientation = stringPreferencesKey("pdf_orientation")
        val pdfContentMode = stringPreferencesKey("pdf_content_mode")
        val emailTo = stringPreferencesKey("email_to")
        val emailSubject = stringPreferencesKey("email_subject")
        val ocrLanguage = stringPreferencesKey("ocr_language")
        val trashAutoDelete = booleanPreferencesKey("trash_auto_delete")
        val gridView = booleanPreferencesKey("grid_view")
        val sortField = stringPreferencesKey("sort_field")
        val sortAscending = booleanPreferencesKey("sort_ascending")
        val exportFileType = stringPreferencesKey("export_file_type")
        val exportFileSize = stringPreferencesKey("export_file_size")
        val saveFolderUri = stringPreferencesKey("save_folder_uri")
        val saveFolderName = stringPreferencesKey("save_folder_name")
        val overwriteExisting = booleanPreferencesKey("overwrite_existing")
        val translateOnCapture = booleanPreferencesKey("translate_on_capture")
        val recentShareApps = stringPreferencesKey("recent_share_apps")
    }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            themeMode = p[Keys.themeMode].toEnum(d.themeMode),
            accentColor = p[Keys.accent] ?: d.accentColor,
            useInAppCamera = p[Keys.inAppCamera] ?: d.useInAppCamera,
            cameraEngine = p[Keys.cameraEngine].toEnum(d.cameraEngine),
            shutterSound = p[Keys.shutterSound] ?: d.shutterSound,
            imagePicker = p[Keys.imagePicker].toEnum(d.imagePicker),
            imageQuality = p[Keys.imageQuality].toEnum(d.imageQuality),
            autoSaveToGallery = p[Keys.autoSaveGallery] ?: d.autoSaveToGallery,
            galleryFileName = p[Keys.galleryFileName].toEnum(d.galleryFileName),
            documentNameTemplate = p[Keys.nameTemplate] ?: d.documentNameTemplate,
            pdfPageSize = p[Keys.pdfPageSize].toEnum(d.pdfPageSize),
            pdfResolution = p[Keys.pdfResolution].toEnum(d.pdfResolution),
            pdfOrientation = p[Keys.pdfOrientation].toEnum(d.pdfOrientation),
            pdfContentMode = p[Keys.pdfContentMode].toEnum(d.pdfContentMode),
            emailTo = p[Keys.emailTo] ?: d.emailTo,
            emailSubject = p[Keys.emailSubject] ?: d.emailSubject,
            ocrLanguage = p[Keys.ocrLanguage].toEnum(d.ocrLanguage),
            trashAutoDelete = p[Keys.trashAutoDelete] ?: d.trashAutoDelete,
            gridView = p[Keys.gridView] ?: d.gridView,
            sortField = p[Keys.sortField].toEnum(d.sortField),
            sortAscending = p[Keys.sortAscending] ?: d.sortAscending,
            exportFileType = p[Keys.exportFileType].toEnum(d.exportFileType),
            exportFileSize = p[Keys.exportFileSize].toEnum(d.exportFileSize),
            saveFolderUri = p[Keys.saveFolderUri],
            saveFolderName = p[Keys.saveFolderName],
            overwriteExisting = p[Keys.overwriteExisting] ?: d.overwriteExisting,
            translateOnCapture = p[Keys.translateOnCapture] ?: d.translateOnCapture,
            recentShareApps = p[Keys.recentShareApps]?.split('|')?.filter { it.isNotBlank() } ?: d.recentShareApps
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setThemeMode(v: ThemeMode) = put(Keys.themeMode, v.name)
    suspend fun setAccent(v: Int) = context.settingsStore.edit { it[Keys.accent] = v }
    suspend fun setUseInAppCamera(v: Boolean) = put(Keys.inAppCamera, v)
    suspend fun setCameraEngine(v: CameraEngine) = put(Keys.cameraEngine, v.name)
    suspend fun setShutterSound(v: Boolean) = put(Keys.shutterSound, v)
    suspend fun setImagePicker(v: ImagePickerType) = put(Keys.imagePicker, v.name)
    suspend fun setImageQuality(v: ImageQuality) = put(Keys.imageQuality, v.name)
    suspend fun setAutoSaveToGallery(v: Boolean) = put(Keys.autoSaveGallery, v)
    suspend fun setGalleryFileName(v: GalleryFileName) = put(Keys.galleryFileName, v.name)
    suspend fun setDocumentNameTemplate(v: String) = put(Keys.nameTemplate, v.ifBlank { AppSettings.DEFAULT_NAME_TEMPLATE })
    suspend fun setPdfPageSize(v: PdfPageSize) = put(Keys.pdfPageSize, v.name)
    suspend fun setPdfResolution(v: PdfResolution) = put(Keys.pdfResolution, v.name)
    suspend fun setPdfOrientation(v: PdfOrientation) = put(Keys.pdfOrientation, v.name)
    suspend fun setPdfContentMode(v: PdfContentMode) = put(Keys.pdfContentMode, v.name)
    suspend fun setEmailTo(v: String) = put(Keys.emailTo, v.trim())
    suspend fun setEmailSubject(v: String) = put(Keys.emailSubject, v)
    suspend fun setOcrLanguage(v: OcrLanguage) = put(Keys.ocrLanguage, v.name)
    suspend fun setTrashAutoDelete(v: Boolean) = put(Keys.trashAutoDelete, v)
    suspend fun setGridView(v: Boolean) = put(Keys.gridView, v)
    suspend fun setSort(field: SortField, ascending: Boolean) = context.settingsStore.edit {
        it[Keys.sortField] = field.name
        it[Keys.sortAscending] = ascending
    }

    suspend fun setExportFileType(v: ExportFileType) = put(Keys.exportFileType, v.name)
    suspend fun setExportFileSize(v: ExportFileSize) = put(Keys.exportFileSize, v.name)
    suspend fun setOverwriteExisting(v: Boolean) = put(Keys.overwriteExisting, v)
    suspend fun setTranslateOnCapture(v: Boolean) = put(Keys.translateOnCapture, v)
    suspend fun setSaveFolder(uri: String, name: String) = context.settingsStore.edit {
        it[Keys.saveFolderUri] = uri
        it[Keys.saveFolderName] = name
    }

    /** Moves [component] to the front of the recent share targets (kept to 10). */
    suspend fun recordShareApp(component: String) = context.settingsStore.edit { p ->
        val list = p[Keys.recentShareApps]?.split('|')?.filter { it.isNotBlank() }.orEmpty()
        p[Keys.recentShareApps] = (listOf(component) + (list - component)).take(10).joinToString("|")
    }

    private suspend fun <T> put(key: Preferences.Key<T>, value: T) {
        context.settingsStore.edit { it[key] = value }
    }

    private inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
        this?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default
}

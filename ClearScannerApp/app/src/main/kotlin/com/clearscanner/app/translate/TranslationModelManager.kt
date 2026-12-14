package com.clearscanner.app.translate

import android.app.DownloadManager
import android.content.Context
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/** State of the Arabic translation language model, shared by Settings, the viewer and the camera. */
sealed class ModelDownloadState {
    data object Unknown : ModelDownloadState()
    data object Missing : ModelDownloadState()

    /** [total] is -1 until the server reports the size; [hint] says why nothing is moving, if so. */
    data class Downloading(val bytes: Long, val total: Long, val hint: String?) : ModelDownloadState() {
        val fraction: Float? get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else null
    }

    data object Ready : ModelDownloadState()
    data class Failed(val message: String, val details: String?) : ModelDownloadState()
}

private const val DOWNLOAD_TIMEOUT_MS = 15 * 60 * 1000L
private const val STALL_HINT_AFTER_MS = 60_000L

/**
 * Downloads and manages the ~30 MB Arabic translation model.
 *
 * ML Kit gives no progress callback but downloads through Android's system DownloadManager, so
 * progress and the reason for a stall or failure are read from there (a DownloadManager query only
 * sees this app's own downloads). The download runs in an app-wide scope: it continues when the user
 * leaves the screen, and every screen observes the same [state].
 */
@Singleton
class TranslationModelManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private val model by lazy { TranslateRemoteModel.Builder(TranslateLanguage.ARABIC).build() }
    private val downloader: Translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.ARABIC)
                .build()
        )
    }

    private val _state = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Unknown)
    val state: StateFlow<ModelDownloadState> = _state.asStateFlow()

    suspend fun isDownloaded(): Boolean =
        runCatching { RemoteModelManager.getInstance().isModelDownloaded(model).awaitResult() }.getOrDefault(false)

    /** Re-reads whether the model is on the device (a running download or a failure report is kept). */
    suspend fun refresh() {
        if (_state.value is ModelDownloadState.Downloading) return
        if (isDownloaded()) _state.value = ModelDownloadState.Ready
        else if (_state.value !is ModelDownloadState.Failed) _state.value = ModelDownloadState.Missing
    }

    /** Starts a download unless one is running or the model is already there. */
    fun startDownload(cleanFirst: Boolean = false) {
        if (job?.isActive == true) return
        job = scope.launch { runDownload(cleanFirst) }
    }

    /** Retry after a failure or a hang: clears any stuck earlier attempt first. */
    fun retry() {
        job?.cancel()
        job = null
        startDownload(cleanFirst = true)
    }

    /** Starts (if needed) and waits until the model is ready; throws with the reason on failure. */
    suspend fun downloadAndAwait() {
        if (isDownloaded()) { _state.value = ModelDownloadState.Ready; return }
        startDownload()
        when (val end = _state.first { it is ModelDownloadState.Ready || it is ModelDownloadState.Failed }) {
            is ModelDownloadState.Failed -> throw TranslationException(end.message)
            else -> Unit
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        scope.launch {
            withContext(NonCancellable) { removeOurDownloads(); deleteLibraryState() }
            _state.value = ModelDownloadState.Missing
        }
    }

    suspend fun delete() {
        job?.cancel()
        job = null
        withContext(NonCancellable) { removeOurDownloads(); deleteLibraryState() }
        _state.value = ModelDownloadState.Missing
    }

    // ---- Download loop ----

    private suspend fun runDownload(cleanFirst: Boolean) {
        var last: DownloadSnapshot? = null
        try {
            if (context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager == null) {
                throw TranslationException("خدمة التنزيل في النظام غير متاحة. فعّل «مدير التنزيلات» من إعدادات الهاتف ثم التطبيقات")
            }
            _state.value = ModelDownloadState.Downloading(0, -1, "جارٍ بدء التنزيل…")
            if (cleanFirst) withContext(NonCancellable) { removeOurDownloads(); deleteLibraryState() }
            if (isDownloaded()) { _state.value = ModelDownloadState.Ready; return }

            withTimeout(DOWNLOAD_TIMEOUT_MS) {
                val task = scope.async { downloader.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitResult() }
                var lastBytes = -1L
                var lastProgressAt = System.currentTimeMillis()
                try {
                    while (task.isActive) {
                        val snap = snapshot()
                        if (snap != null) last = snap
                        val bytes = snap?.bytes ?: 0L
                        if (bytes != lastBytes) { lastBytes = bytes; lastProgressAt = System.currentTimeMillis() }
                        val stalled = System.currentTimeMillis() - lastProgressAt > STALL_HINT_AFTER_MS
                        var hint = snap?.hint
                        if (stalled && snap?.running != true) hint = (hint ?: "لا يتقدّم التنزيل") + " (دون تقدّم منذ أكثر من دقيقة)"
                        _state.value = ModelDownloadState.Downloading(bytes, snap?.total ?: -1, hint)
                        delay(500)
                    }
                    task.await()
                } finally {
                    if (task.isActive) task.cancel()
                }
            }
            _state.value = ModelDownloadState.Ready
        } catch (e: TimeoutCancellationException) {
            withContext(NonCancellable) { removeOurDownloads(); deleteLibraryState() }
            _state.value = ModelDownloadState.Failed("انتهت مهلة التنزيل (15 دقيقة). تحقق من الاتصال وأعد المحاولة", describe(e, last))
        } catch (e: CancellationException) {
            throw e
        } catch (e: TranslationException) {
            _state.value = ModelDownloadState.Failed(e.message ?: "تعذّر تنزيل نموذج الترجمة", null)
        } catch (e: Exception) {
            val reason = last?.failureText
            _state.value = ModelDownloadState.Failed(
                reason?.let { "فشل التنزيل: $it" } ?: "تعذّر تنزيل نموذج الترجمة. تأكد من اتصال الإنترنت وحاول مرة أخرى",
                describe(e, last)
            )
        }
    }

    private fun describe(e: Throwable, last: DownloadSnapshot?): String = buildString {
        append(e.javaClass.simpleName)
        e.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
        if (e is MlKitException) append(" (code ").append(e.errorCode).append(')')
        last?.let { append("\nDownloadManager: status=").append(it.status).append(" reason=").append(it.reason) }
    }

    // ---- DownloadManager access (this app's downloads only) ----

    private class DownloadSnapshot(
        val id: Long, val status: Int, val reason: Int, val bytes: Long, val total: Long
    ) {
        val running: Boolean get() = status == DownloadManager.STATUS_RUNNING

        val hint: String?
            get() = when (status) {
                DownloadManager.STATUS_PENDING -> "في قائمة الانتظار…"
                DownloadManager.STATUS_PAUSED -> when (reason) {
                    DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "بانتظار اتصال بالإنترنت…"
                    DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "بانتظار شبكة Wi-Fi…"
                    DownloadManager.PAUSED_WAITING_TO_RETRY -> "انقطاع مؤقت، ستُعاد المحاولة تلقائياً…"
                    else -> "التنزيل متوقف مؤقتاً…"
                }
                DownloadManager.STATUS_FAILED -> failureText
                else -> null
            }

        val failureText: String?
            get() = if (status != DownloadManager.STATUS_FAILED) null else when (reason) {
                DownloadManager.ERROR_INSUFFICIENT_SPACE -> "لا توجد مساحة تخزين كافية"
                DownloadManager.ERROR_DEVICE_NOT_FOUND -> "وحدة التخزين غير متاحة"
                DownloadManager.ERROR_CANNOT_RESUME -> "تعذّر استئناف التنزيل"
                DownloadManager.ERROR_FILE_ERROR -> "خطأ في حفظ الملف"
                DownloadManager.ERROR_HTTP_DATA_ERROR -> "انقطع الاتصال أثناء التنزيل"
                DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "تعذّر الوصول إلى خادم التنزيل"
                DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "ردّ غير متوقع من الخادم"
                in 400..599 -> "خطأ من الخادم (HTTP $reason)"
                else -> "سبب غير معروف (رمز $reason)"
            }
    }

    private fun snapshot(): DownloadSnapshot? {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return null
        return runCatching {
            dm.query(DownloadManager.Query())?.use { c ->
                var best: DownloadSnapshot? = null
                val uriCol = c.getColumnIndex(DownloadManager.COLUMN_URI)
                while (c.moveToNext()) {
                    if (uriCol >= 0 && c.getString(uriCol)?.contains("translate/offline") != true) continue
                    val snap = DownloadSnapshot(
                        id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)),
                        status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                        reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
                        bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                        total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    )
                    if (best == null || snap.id > best.id) best = snap
                }
                best
            }
        }.getOrNull()
    }

    private fun removeOurDownloads() {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return
        runCatching {
            val ids = ArrayList<Long>()
            dm.query(DownloadManager.Query())?.use { c ->
                val uriCol = c.getColumnIndex(DownloadManager.COLUMN_URI)
                val idCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                while (c.moveToNext()) {
                    if (uriCol < 0 || c.getString(uriCol)?.contains("translate/offline") == true) ids += c.getLong(idCol)
                }
            }
            if (ids.isNotEmpty()) dm.remove(*ids.toLongArray())
        }
    }

    private suspend fun deleteLibraryState() {
        runCatching { RemoteModelManager.getInstance().deleteDownloadedModel(model).awaitResult() }
    }
}

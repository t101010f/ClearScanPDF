package com.clearscanner.app.ui.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.data.local.backup.BackupException
import com.clearscanner.app.data.local.backup.BackupManager
import com.clearscanner.app.data.local.backup.BackupSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject

sealed class BackupUiState {
    data object Idle : BackupUiState()
    /** [progress] is 0..1, or null when unknown. */
    data class InProgress(val restoring: Boolean, val progress: Float?) : BackupUiState()
    data class Success(val message: String) : BackupUiState()
    /** The database was replaced; the app has to restart to open it. */
    data class Restored(val message: String) : BackupUiState()
    data class Error(val message: String) : BackupUiState()
}

@HiltViewModel
class BackupRestoreViewModel @Inject constructor(
    private val backupManager: BackupManager
) : ViewModel() {

    private val _state = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    fun backup(output: OutputStream) {
        _state.value = BackupUiState.InProgress(restoring = false, progress = 0f)
        viewModelScope.launch {
            runCatching {
                backupManager.backupTo(output) { _state.value = BackupUiState.InProgress(false, it) }
            }
                .onSuccess { _state.value = BackupUiState.Success(backupMessage(it)) }
                .onFailure { _state.value = BackupUiState.Error(messageFor(it, "فشل النسخ الاحتياطي")) }
        }
    }

    fun restore(input: InputStream, totalBytes: Long) {
        _state.value = BackupUiState.InProgress(restoring = true, progress = if (totalBytes > 0) 0f else null)
        viewModelScope.launch {
            runCatching {
                backupManager.restoreFrom(input, totalBytes) { _state.value = BackupUiState.InProgress(true, it) }
            }
                .onSuccess { _state.value = BackupUiState.Restored(restoreMessage(it)) }
                .onFailure { _state.value = BackupUiState.Error(messageFor(it, "فشلت الاستعادة")) }
        }
    }

    private fun backupMessage(s: BackupSummary): String = buildString {
        append("تم إنشاء النسخة: ${s.documents} مستند، ${s.pages} صفحة")
        if (s.missingFiles > 0) append("\nتنبيه: ${s.missingFiles} صورة مفقودة على الجهاز ولن تُضمَّن")
    }

    private fun restoreMessage(s: BackupSummary): String = buildString {
        append("تمت استعادة ${s.documents} مستند و ${s.pages} صفحة")
        if (s.skippedDocuments > 0) append("\nتم تجاهل ${s.skippedDocuments} مستند كانت بياناته ناقصة في النسخة")
        if (s.missingFiles > 0) append("\nتنبيه: ${s.missingFiles} صورة غير موجودة في النسخة")
    }

    private fun messageFor(error: Throwable, fallback: String) = (error as? BackupException)?.message ?: fallback
}

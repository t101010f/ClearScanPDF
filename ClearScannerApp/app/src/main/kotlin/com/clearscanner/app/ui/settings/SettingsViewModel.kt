package com.clearscanner.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.data.settings.AppSettings
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.translate.ModelDownloadState
import com.clearscanner.app.translate.TranslationModelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    val repository: SettingsRepository,
    private val modelManager: TranslationModelManager
) : ViewModel() {

    val settings: StateFlow<AppSettings> = repository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /** Shared with the viewer and camera, so a running download is visible everywhere. */
    val translationModel: StateFlow<ModelDownloadState> = modelManager.state

    init { refreshModel() }

    fun update(block: suspend SettingsRepository.() -> Unit) {
        viewModelScope.launch { repository.block() }
    }

    fun refreshModel() { viewModelScope.launch { modelManager.refresh() } }

    fun downloadModel() = modelManager.startDownload()

    fun retryDownload() = modelManager.retry()

    fun cancelDownload() = modelManager.cancel()

    fun deleteModel() { viewModelScope.launch { modelManager.delete() } }
}

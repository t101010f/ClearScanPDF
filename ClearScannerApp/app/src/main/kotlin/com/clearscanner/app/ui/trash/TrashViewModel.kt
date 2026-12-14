package com.clearscanner.app.ui.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.data.repository.TrashRepository
import com.clearscanner.app.ui.list.toListItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TrashViewModel @Inject constructor(
    private val trashRepository: TrashRepository
) : ViewModel() {

    val trashedDocuments = trashRepository.observeTrashedDocuments()
        .map { entities -> entities.map { it.toListItem() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun restore(documentId: Long) {
        viewModelScope.launch { trashRepository.restoreFromTrash(documentId) }
    }

    fun deleteForever(documentId: Long) {
        viewModelScope.launch {
            trashRepository.observeTrashedDocuments().first().firstOrNull { it.id == documentId }
                ?.let { trashRepository.deletePermanently(it) }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch { trashRepository.emptyTrash() }
    }
}

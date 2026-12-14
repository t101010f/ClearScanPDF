package com.clearscanner.app.ui.reorder

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.data.local.db.entity.PageEntity
import com.clearscanner.app.data.repository.DocumentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Edits the page order in memory; nothing is written until [save]. Any number of pages can be
 * selected; the move actions act on the whole selection and keep its internal order.
 */
@HiltViewModel
class PageOrderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository
) : ViewModel() {

    private val documentId: Long = checkNotNull(savedStateHandle["documentId"])

    private val _pages = MutableStateFlow<List<PageEntity>>(emptyList())
    val pages: StateFlow<List<PageEntity>> = _pages.asStateFlow()

    private var original: List<PageEntity> = emptyList()
    private val _selected = MutableStateFlow<Set<Long>>(emptySet())
    val selected: StateFlow<Set<Long>> = _selected.asStateFlow()

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    init {
        viewModelScope.launch {
            original = documentRepository.getPages(documentId)
            _pages.value = original
        }
    }

    val changed: Boolean get() = _pages.value.map { it.id } != original.map { it.id }

    // ---- Selection ----

    fun toggleSelect(id: Long) {
        _selected.update { if (id in it) it - id else it + id }
    }

    fun selectAll() { _selected.value = _pages.value.map { it.id }.toSet() }

    fun clearSelection() { _selected.value = emptySet() }

    // ---- Moving ----

    /** Moves one page (single-page drag). */
    fun move(from: Int, to: Int) {
        val list = _pages.value.toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        list.add(to, list.removeAt(from))
        _pages.value = list
    }

    /** One step towards the start (delta < 0) or the end (delta > 0) for every selected page. */
    fun moveSelected(delta: Int) {
        val sel = _selected.value
        if (sel.isEmpty() || delta == 0) return
        val list = _pages.value.toMutableList()
        if (delta < 0) {
            for (i in 1..list.lastIndex) {
                if (list[i].id in sel && list[i - 1].id !in sel) { val t = list[i]; list[i] = list[i - 1]; list[i - 1] = t }
            }
        } else {
            for (i in list.lastIndex - 1 downTo 0) {
                if (list[i].id in sel && list[i + 1].id !in sel) { val t = list[i]; list[i] = list[i + 1]; list[i + 1] = t }
            }
        }
        _pages.value = list
    }

    fun moveSelectedToStart() = moveSelectedTo(1)

    fun moveSelectedToEnd() = moveSelectedTo(_pages.value.size)

    /** Places the selected pages together, starting at [position] (1-based) in the final order. */
    fun moveSelectedTo(position: Int) {
        val sel = _selected.value
        if (sel.isEmpty()) return
        val list = _pages.value
        val chosen = list.filter { it.id in sel }
        val others = list.filterNot { it.id in sel }
        val at = (position - 1).coerceIn(0, others.size)
        _pages.value = others.take(at) + chosen + others.drop(at)
    }

    /**
     * Group drag: the selection (which contains [draggedId]) goes before [targetId] when dragged
     * backwards, after it when dragged forwards.
     */
    fun moveGroupNear(draggedId: Long, targetId: Long) {
        val sel = _selected.value
        if (targetId in sel) return
        val list = _pages.value
        val draggedIndex = list.indexOfFirst { it.id == draggedId }
        val targetIndex = list.indexOfFirst { it.id == targetId }
        if (draggedIndex < 0 || targetIndex < 0) return
        val chosen = list.filter { it.id in sel }
        val others = list.filterNot { it.id in sel }
        val targetPos = others.indexOfFirst { it.id == targetId }
        val at = if (draggedIndex > targetIndex) targetPos else targetPos + 1
        _pages.value = others.take(at) + chosen + others.drop(at)
    }

    fun deleteSelected() {
        val sel = _selected.value
        if (sel.isEmpty()) return
        _pages.update { list -> list.filterNot { it.id in sel } }
        _selected.value = emptySet()
    }

    /** Writes the new order and removes pages deleted here; [onDone] gets the remaining page count. */
    fun save(onDone: (Int) -> Unit) {
        if (_saving.value) return
        _saving.value = true
        viewModelScope.launch {
            val kept = _pages.value
            val keptIds = kept.map { it.id }.toSet()
            val removed = original.filter { it.id !in keptIds }
            removed.forEach { documentRepository.deletePage(it) }
            if (kept.isNotEmpty()) documentRepository.reorderPages(documentId, kept.map { it.id })
            withContext(Dispatchers.IO) { removed.forEach { File(it.imagePath).delete() } }
            _saving.value = false
            onDone(kept.size)
        }
    }
}

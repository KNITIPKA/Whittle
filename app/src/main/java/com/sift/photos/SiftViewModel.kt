package com.sift.photos

import android.app.Application
import android.content.IntentSender
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sift.photos.data.MediaStoreRepository
import com.sift.photos.data.PhotoItem
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Immutable UI state for the swipe deck. */
data class SiftUiState(
    val isLoading: Boolean = true,
    val photos: List<PhotoItem> = emptyList(),
    val currentIndex: Int = 0,
    val marked: List<PhotoItem> = emptyList(),
    val keptCount: Int = 0,
    val trashedTotal: Int = 0,
) {
    val total: Int get() = photos.size
    val reviewed: Int get() = currentIndex.coerceAtMost(photos.size)
    val remaining: Int get() = (photos.size - currentIndex).coerceAtLeast(0)
    val markedCount: Int get() = marked.size
    val canUndo: Boolean get() = currentIndex > 0
    val isFinished: Boolean get() = !isLoading && currentIndex >= photos.size
    val topPhoto: PhotoItem? get() = photos.getOrNull(currentIndex)
}

private data class SwipeRecord(val index: Int, val marked: Boolean)

class SiftViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = MediaStoreRepository(app)

    private val _state = MutableStateFlow(SiftUiState())
    val state = _state.asStateFlow()

    private val _trashRequests = MutableSharedFlow<IntentSender>(extraBufferCapacity = 1)
    val trashRequests = _trashRequests.asSharedFlow()

    private val history = ArrayDeque<SwipeRecord>()
    private var hasLoaded = false

    fun canManageMedia(): Boolean = repository.canManageMedia()

    fun loadIfNeeded() {
        if (hasLoaded) return
        hasLoaded = true
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val photos = repository.loadImages()
            history.clear()
            _state.value = SiftUiState(isLoading = false, photos = photos)
        }
    }

    /** Swipe right: keep the current photo. */
    fun keepTop() {
        val s = _state.value
        if (s.currentIndex >= s.photos.size) return
        history.addLast(SwipeRecord(s.currentIndex, marked = false))
        _state.update { it.copy(currentIndex = it.currentIndex + 1, keptCount = it.keptCount + 1) }
    }

    /** Swipe left: mark the current photo for deletion (kept in memory until confirmed). */
    fun deleteTop() {
        val s = _state.value
        val item = s.photos.getOrNull(s.currentIndex) ?: return
        history.addLast(SwipeRecord(s.currentIndex, marked = true))
        _state.update { it.copy(currentIndex = it.currentIndex + 1, marked = it.marked + item) }
    }

    /** Undo the last swipe. */
    fun undo() {
        val record = history.removeLastOrNull() ?: return
        _state.update { s ->
            if (record.marked) {
                s.copy(currentIndex = record.index, marked = s.marked.dropLast(1))
            } else {
                s.copy(currentIndex = record.index, keptCount = (s.keptCount - 1).coerceAtLeast(0))
            }
        }
    }

    /** Emit a trash request for every photo currently marked for deletion. */
    fun requestDeleteMarked() {
        val uris = _state.value.marked.map { it.uri }
        if (uris.isEmpty()) return
        runCatching { repository.createTrashIntentSender(uris) }
            .onSuccess { _trashRequests.tryEmit(it) }
    }

    fun onTrashCompleted(success: Boolean) {
        if (!success) return
        // The trashed photos are gone for good (from the deck's point of view),
        // so drop their swipes from the undo history; keeps remain undoable.
        history.removeAll { it.marked }
        _state.update { it.copy(marked = emptyList(), trashedTotal = it.trashedTotal + it.markedCount) }
    }
}

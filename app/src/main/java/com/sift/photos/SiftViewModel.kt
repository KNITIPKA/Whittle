package com.sift.photos

import android.app.Application
import android.content.IntentSender
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sift.photos.data.MediaItem
import com.sift.photos.data.MediaStoreRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Immutable UI state for the swipe deck and bin. */
data class SiftUiState(
    val isLoading: Boolean = true,
    val media: List<MediaItem> = emptyList(),
    val currentIndex: Int = 0,
    val marked: List<MediaItem> = emptyList(),
    val keptCount: Int = 0,
    val trashedTotal: Int = 0,
    val soundEnabled: Boolean = false,
) {
    val total: Int get() = media.size
    val reviewed: Int get() = currentIndex.coerceAtMost(media.size)
    val remaining: Int get() = (media.size - currentIndex).coerceAtLeast(0)
    val markedCount: Int get() = marked.size
    val markedBytes: Long get() = marked.sumOf { it.sizeBytes }
    val markedVideos: Int get() = marked.count { it.isVideo }
    val markedPhotos: Int get() = marked.count { !it.isVideo }
    val canUndo: Boolean get() = currentIndex > 0
    val isFinished: Boolean get() = !isLoading && currentIndex >= media.size
    val topItem: MediaItem? get() = media.getOrNull(currentIndex)
}

private data class SwipeRecord(val item: MediaItem, val marked: Boolean)

class SiftViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = MediaStoreRepository(app)

    private val _state = MutableStateFlow(SiftUiState())
    val state = _state.asStateFlow()

    private val _trashRequests = MutableSharedFlow<IntentSender>(extraBufferCapacity = 1)
    val trashRequests = _trashRequests.asSharedFlow()

    private val history = ArrayDeque<SwipeRecord>()
    private var hasLoaded = false

    fun loadIfNeeded() {
        if (hasLoaded) return
        hasLoaded = true
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val media = repository.loadMedia()
            history.clear()
            _state.update {
                SiftUiState(isLoading = false, media = media, soundEnabled = it.soundEnabled)
            }
        }
    }

    /** Swipe right: keep the current item. */
    fun keepTop() {
        val s = _state.value
        val item = s.media.getOrNull(s.currentIndex) ?: return
        history.addLast(SwipeRecord(item, marked = false))
        _state.update { it.copy(currentIndex = it.currentIndex + 1, keptCount = it.keptCount + 1) }
    }

    /** Swipe left: mark the current item for deletion (kept in the bin until confirmed). */
    fun markTop() {
        val s = _state.value
        val item = s.media.getOrNull(s.currentIndex) ?: return
        history.addLast(SwipeRecord(item, marked = true))
        _state.update { it.copy(currentIndex = it.currentIndex + 1, marked = it.marked + item) }
    }

    /** Undo the last swipe. The last swiped item is always at currentIndex - 1. */
    fun undo() {
        val record = history.removeLastOrNull() ?: return
        _state.update { s ->
            val backIndex = (s.currentIndex - 1).coerceAtLeast(0)
            if (record.marked) {
                s.copy(currentIndex = backIndex, marked = s.marked.filterNot { it.id == record.item.id })
            } else {
                s.copy(currentIndex = backIndex, keptCount = (s.keptCount - 1).coerceAtLeast(0))
            }
        }
    }

    /** Restore an item from the bin (un-mark it) without bringing it back into the deck. */
    fun restoreFromBin(item: MediaItem) {
        history.removeAll { it.item.id == item.id }
        _state.update { it.copy(marked = it.marked.filterNot { m -> m.id == item.id }) }
    }

    /** Emit a trash request for every item currently in the bin. */
    fun requestDeleteMarked() {
        val uris = _state.value.marked.map { it.uri }
        if (uris.isEmpty()) return
        runCatching { repository.createTrashIntentSender(uris) }
            .onSuccess { _trashRequests.tryEmit(it) }
    }

    fun onTrashCompleted(success: Boolean) {
        if (!success) return
        history.removeAll { it.marked }
        _state.update { it.copy(marked = emptyList(), trashedTotal = it.trashedTotal + it.markedCount) }
    }

    fun toggleSound() {
        _state.update { it.copy(soundEnabled = !it.soundEnabled) }
    }
}

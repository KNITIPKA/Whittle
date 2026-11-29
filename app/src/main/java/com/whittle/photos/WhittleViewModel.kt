package com.whittle.photos

import android.app.Application
import android.content.IntentSender
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.whittle.photos.ui.Route
import com.whittle.photos.data.Album
import com.whittle.photos.BuildConfig
import com.whittle.photos.data.AlbumKind
import com.whittle.photos.data.AppSettings
import com.whittle.photos.data.LibraryMarkIds
import com.whittle.photos.data.MediaAccess
import com.whittle.photos.data.MediaFilter
import com.whittle.photos.data.MediaItem
import com.whittle.photos.data.MediaOp
import com.whittle.photos.data.MediaOpBatcher
import com.whittle.photos.data.MediaOpQueue
import com.whittle.photos.data.MediaOpSource
import com.whittle.photos.data.OpType
import com.whittle.photos.data.MediaStoreRepository
import com.whittle.photos.data.SettingsStore
import com.whittle.photos.data.mediaAccess
import com.whittle.photos.data.projectLibraryMarks
import com.whittle.photos.image.JxlSupport
import com.whittle.photos.image.jxlDecodeBusy
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Immutable UI state for the whole app. */
@Immutable
data class WhittleUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val allMedia: List<MediaItem> = emptyList(),
    val albums: List<Album> = emptyList(),
    val activeAlbum: Album? = null,
    // Current sorting session (a subset of [allMedia]).
    val deck: List<MediaItem> = emptyList(),
    val currentIndex: Int = 0,
    val marked: List<MediaItem> = emptyList(),
    val keptCount: Int = 0,
    val trashedTotal: Int = 0,
    val soundEnabled: Boolean = false,
    val favorited: List<MediaItem> = emptyList(),
    // Planning marks shown on gallery thumbnails (and produced by both sorting and gallery
    // multi-select): `marked` = bin/delete (red), `kept` = keep (green), `favorited` = favourite
    // (yellow). A photo is in at most one of the three.
    val kept: Set<Long> = emptySet(),
    val unavailableMarks: LibraryMarkIds = LibraryMarkIds.Empty,
    // Direction the restored card should animate in from after a button undo (0 = none).
    val lastUndoDx: Int = 0,
    val lastUndoDy: Int = 0,
    // Direction the most-recently-swiped card would return from (for the swipe-down preview).
    val returnDx: Int = 0,
    val returnDy: Int = 0,
    // Album ids that just gained new media after a refresh (for the "updated" pulse).
    val recentlyUpdated: Set<Long> = emptySet(),
    // Number of swipes that can be undone (drives both the undo button and swipe-down).
    val historyCount: Int = 0,
    // Neutral multi-select (long-press → "Select"), kept separate from the bin's red marks.
    // Photos selected inside an album, and albums selected on the home screen.
    val selectedIds: Set<Long> = emptySet(),
    val selectedAlbumIds: Set<Long> = emptySet(),
    val manualSelectionActive: Boolean = false,
    // Albums the user pinned to the top of the home screen (persisted).
    val pinnedAlbumIds: Set<Long> = emptySet(),
) {
    val total: Int get() = deck.size
    val reviewed: Int get() = currentIndex.coerceAtMost(deck.size)
    val remaining: Int get() = (deck.size - currentIndex).coerceAtLeast(0)
    val markedCount: Int get() = marked.size
    val markedBytes: Long get() = marked.sumOf { it.sizeBytes }
    val markedVideos: Int get() = marked.count { it.isVideo }
    val markedPhotos: Int get() = marked.count { !it.isVideo }
    val favoritedCount: Int get() = favorited.size
    val canUndo: Boolean get() = historyCount > 0
    val isFinished: Boolean get() = !isLoading && currentIndex >= deck.size
    val selectionActive: Boolean get() = selectedIds.isNotEmpty()
    val albumSelectionActive: Boolean get() = selectedAlbumIds.isNotEmpty()
    val selectedCount: Int get() = selectedIds.size
}

/** A destructive action awaiting the user's confirmation in an in-app dialog. Only used when
 *  MANAGE_MEDIA is granted (which otherwise makes the system delete/trash request skip its own
 *  confirmation); without it the system dialog is the confirmation and this is never shown. */
@Immutable
data class ConfirmRequest(val permanent: Boolean, val count: Int, val sizeBytes: Long)

private data class SwipeRecord(
    val item: MediaItem,
    val marked: Boolean,
    val favorited: Boolean = false,
    val kept: Boolean = false,
    // The item's mark *before* this swipe, so an undo restores it exactly instead of just
    // clearing the new mark (which silently dropped a pre-existing keep/favourite/bin mark).
    val wasMarked: Boolean = false,
    val wasKept: Boolean = false,
    val wasFavorited: Boolean = false,
)

/** How the system-trash viewer orders its grid. Lives at file scope (and the current choice in
 *  the ViewModel) so it's shared by the grid and its full-screen viewer, and survives navigation
 *  between them. [RecentlyDeleted] uses the system expiry stamp set at the moment of deletion. */
enum class TrashSort { RecentlyDeleted, NewestFirst, OldestFirst, LargestFirst }

/** A planning mark applied to the current selection from the dock. */
private enum class Mark { Delete, Keep, Favorite }

/** The side a swiped card flew to (and returns from): -1/+1 x = left/right, -1 y = up. */
private fun SwipeRecord.dir(): Pair<Int, Int> = when {
    marked -> -1 to 0
    favorited -> 0 to -1
    else -> 1 to 0
}

class WhittleViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = MediaStoreRepository(app)
    private val settingsStore = SettingsStore(app)

    private val _state = MutableStateFlow(WhittleUiState())
    val state = _state.asStateFlow()

    private val _settings = MutableStateFlow(settingsStore.load())
    val settings = _settings.asStateFlow()

    /** Whether the favourite feature is available, i.e. the user granted MANAGE_MEDIA so a
     *  swipe-up can sync to the system gallery favourites silently. Re-checked on resume
     *  (the grant can change while we're backgrounded, in system Settings). When false the
     *  whole favourite UI is hidden and swipe-up is disabled.
     *
     *  Always false in the "safe" edition: it never declares MANAGE_MEDIA, so the grant cannot
     *  be obtained there and favourites are not part of that edition at all. */
    private val _favoritesEnabled = MutableStateFlow(BuildConfig.IS_FULL && repository.canManageMedia())
    val favoritesEnabled = _favoritesEnabled.asStateFlow()

    fun refreshFavoritesEnabled() {
        _favoritesEnabled.value = BuildConfig.IS_FULL && repository.canManageMedia()
    }

    /** Mark first-run onboarding as finished so it doesn't show again. */
    fun completeOnboarding() = mutateSettings { it.copy(onboardingComplete = true) }

    /** Navigation back stack. Held in the ViewModel (which is retained across Activity
     *  recreation) rather than a composable `remember`, so an in-app language change — which
     *  forces a config-change restart — leaves the user on the same screen instead of resetting
     *  them to Home. */
    internal val backStack: SnapshotStateList<Route> = mutableStateListOf(Route.Home)

    internal class MediaOpLaunch(val sender: IntentSender, val operation: MediaOp)

    // Keep the prepared request until a launcher claims it, including during Activity recreation.
    private val _mediaOpToLaunch = MutableStateFlow<MediaOpLaunch?>(null)
    internal val mediaOpToLaunch = _mediaOpToLaunch.asStateFlow()
    private val mediaOpQueue = MediaOpQueue()
    private var launchedMediaOp: MediaOp? = null
    private var refreshLibraryAfterMediaOps = false

    // --- Batched system media ops (the fix for the "moving item to trash" screen) ---
    //
    // Every MediaStore request has to be launched as an IntentSender, which starts MediaProvider's
    // own activity. Even with MANAGE_MEDIA granted (so it needs no confirmation from the user) that
    // activity still appears, and firing one PER SWIPE meant a progress panel kept flashing over
    // the deck mid-sort — the single most disruptive thing about fast sorting.
    //
    // So swipe-driven ops (trash on swipe-left, favourite on swipe-up, and their undos) are
    // collected here and sent as ONE request per type, a couple of seconds after the user stops
    // swiping — or immediately when they leave the deck / background the app. Deliberate bulk
    // actions (the bin's delete, the trash viewer's restore) still go straight out, because there
    // the user is waiting on the result.
    private val opBatcher = MediaOpBatcher()
    private var batchFlushJob: Job? = null

    // A delete/trash awaiting in-app confirmation (only when MANAGE_MEDIA is granted, see below).
    private val _confirmRequest = MutableStateFlow<ConfirmRequest?>(null)
    val confirmRequest = _confirmRequest.asStateFlow()
    private var pendingRemovalType: OpType = OpType.Delete
    private var pendingRemovalItems: List<MediaItem> = emptyList()

    private val history = ArrayDeque<SwipeRecord>()
    private var hasLoaded = false
    private var initialLibraryJob: Job? = null
    private var lastMediaAccess = app.mediaAccess()
    private var reconcileAccessOnRefresh = false

    // Whittle Full only: ids the user trashed during the current deck session (minus any undone).
    // The deck advances optimistically and keeps these in its cached lists; the library is
    // reconciled once when the session ends (endDeckSession), not on every swipe.
    private val sessionTrashedIds = LinkedHashSet<Long>()
    private val confirmedSessionTrashIds = HashSet<Long>()
    private val pendingEndedSessionTrashIds = HashSet<Long>()

    // Becomes true once the bin has been restored from storage on first load, after which any
    // change to the marked set is persisted. The guard stops the initial empty state from
    // overwriting the saved bin before we've had a chance to read it back.
    private var binRestored = false

    companion object {
        private const val TAG = "WhittleViewModel"
        private var instance: WhittleViewModel? = null
        fun getExistingInstance(): WhittleViewModel? = instance

        /**
         * How long after the last swipe the queued system trash/favourite requests are sent.
         * Long enough that a normal sorting run never triggers one mid-flow, short enough that
         * the system gallery stays roughly in step with what the user just did.
         */
        internal const val BATCH_FLUSH_DELAY_MS = 2_500L
    }

    init {
        instance = this
        // Batch rapid swipes before converting mark IDs and writing them off the main thread.
        @OptIn(FlowPreview::class)
        viewModelScope.launch {
            state.distinctUntilChanged { a, b -> a.hasSameMarks(b) }
                .debounce(300)
                .collect { snapshot ->
                    if (binRestored) {
                        withContext(Dispatchers.IO) {
                            settingsStore.saveMarks(snapshot.marked, snapshot.kept, snapshot.favorited, snapshot.unavailableMarks)
                        }
                    }
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (instance == this) instance = null
    }

    // --- Library ---

    internal fun onMediaAccessResumed() {
        val access = getApplication<Application>().mediaAccess()
        val changed = access != lastMediaAccess
        lastMediaAccess = access
        if (access == MediaAccess.None || (changed && !binRestored)) {
            initialLibraryJob?.cancel()
            hasLoaded = binRestored
        }
        if (access == MediaAccess.None) {
            libraryRefreshJob?.cancel()
            loadTrashedJob?.cancel()
            jxlWarmJob?.cancel()
            _trashedItems.value = emptyList()
            _state.update { it.copy(isRefreshing = false) }
        } else if (!binRestored) {
            loadLibraryIfNeeded()
        } else if (changed || access == MediaAccess.Limited) {
            // The selected set can change while the permission flag stays granted.
            reconcileAccessOnRefresh = true
            refreshLibrary(showIndicator = false)
        }
    }

    fun loadLibraryIfNeeded() {
        val access = getApplication<Application>().mediaAccess()
        if (hasLoaded || access == MediaAccess.None) return
        hasLoaded = true
        initialLibraryJob = viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val media = queryLibrary()
            if (media == null) {
                hasLoaded = false
                _state.update { it.copy(isLoading = false) }
                return@launch
            }
            val (markIds, pinnedIds) = withContext(Dispatchers.IO) {
                settingsStore.loadMarks() to settingsStore.loadPinnedAlbumIds()
            }
            val marks = withContext(Dispatchers.Default) {
                projectLibraryMarks(media, markIds, preserveUnavailable = access == MediaAccess.Limited)
            }
            val albums = buildCurrentAlbums(media)
            if (getApplication<Application>().mediaAccess() != access) {
                hasLoaded = false
                _state.update { it.copy(isLoading = false) }
                return@launch
            }
            binRestored = true
            _state.update {
                it.copy(
                    isLoading = false,
                    allMedia = media,
                    albums = albums,
                    marked = marks.marked,
                    kept = marks.kept,
                    favorited = marks.favorited,
                    unavailableMarks = marks.unavailable,
                    pinnedAlbumIds = pinnedIds,
                )
            }
            warmJxlThumbnails(media)
        }
        // Full's home dock shows how much is in the system trash, so keep that list fresh too.
        if (BuildConfig.IS_FULL) loadTrashedItems()
    }

    private suspend fun queryLibrary(): List<MediaItem>? = try {
        repository.loadMedia()
    } catch (error: SecurityException) {
        Log.w(TAG, "Could not read the media library with the current permission", error)
        null
    }

    private fun WhittleUiState.hasSameMarks(other: WhittleUiState): Boolean =
        marked === other.marked && kept === other.kept && favorited === other.favorited &&
            unavailableMarks === other.unavailableMarks

    // A background sweep that decodes a grid thumbnail for every JPEG XL file once. JXL has no
    // system thumbnails and decoding a full-size original takes seconds, so without this the
    // first scroll through a converted library would grind; after the sweep every JXL thumb is
    // served instantly from the app's persistent cache (already-cached files cost ~nothing).
    private var jxlWarmJob: Job? = null

    private fun warmJxlThumbnails(media: List<MediaItem>) {
        jxlWarmJob?.cancel()
        if (!_settings.value.jxlEnabled) return
        jxlWarmJob = viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val loader = SingletonImageLoader.get(app)
            for (item in media) {
                if (!isActive) break
                if (!item.isJxl) continue

                // An animation marker doesn't imply that a grid thumbnail has been decoded.
                val id = item.uri.lastPathSegment
                if (id != null) {
                    val thumbFile = java.io.File(java.io.File(app.cacheDir, "jxl_thumbs"), "$id.jpg")
                    if (thumbFile.exists()) continue
                }

                while (jxlDecodeBusy) {
                    delay(400)
                    if (!isActive) return@launch
                }
                loader.execute(
                    ImageRequest.Builder(app)
                        .data(item.uri)
                        // THUMBNAIL size, not 1280px. This sweep runs over the entire library, so
                        // asking for a full-size preview meant writing a screen-sized JPEG for every
                        // JPEG XL photo on the device — which filled the preview tier to its cap by
                        // design and was the main reason the cache "went to the sky" on JXL
                        // libraries. A 512px thumb is ~30KB and is all a grid ever shows; the
                        // full-size preview is written lazily, only for photos actually opened.
                        .size(Size(512, 512))
                        // Fill the disk tier without churning the in-memory cache.
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .build(),
                )
            }
        }
    }

    private var libraryRefreshJob: Job? = null
    private var albumPulseJob: Job? = null

    /** Reload media without the full-screen loading state. */
    fun refreshLibrary(showIndicator: Boolean = true) {
        val app = getApplication<Application>()
        val access = app.mediaAccess()
        if (access == MediaAccess.None) return
        if (!binRestored) {
            loadLibraryIfNeeded()
            return
        }
        libraryRefreshJob?.cancel()
        libraryRefreshJob = viewModelScope.launch {
            _state.update { it.copy(isRefreshing = showIndicator) }
            val start = android.os.SystemClock.elapsedRealtime()
            val previous = _state.value.allMedia
            val media = queryLibrary()
            if (media == null) {
                _state.update { it.copy(isRefreshing = false) }
                return@launch
            }
            val (changed, mediaIds) = withContext(Dispatchers.Default) {
                val changedAlbums = if (showIndicator) {
                    val oldCounts = previous.groupingBy { it.bucketId }.eachCount()
                    val newCounts = media.groupingBy { it.bucketId }.eachCount()
                    newCounts.keys.filterTo(HashSet()) { (newCounts[it] ?: 0) > (oldCounts[it] ?: 0) }
                        .also { if (media.size > previous.size) it.add(Album.ALL_ID) }
                } else emptySet()
                changedAlbums to media.mapTo(HashSet()) { it.id }
            }
            // Keep the indicator visible long enough to read as a deliberate refresh.
            val elapsed = android.os.SystemClock.elapsedRealtime() - start
            if (showIndicator && elapsed < 700) delay(700 - elapsed)

            while (true) {
                val snapshot = _state.value
                val projected = withContext(Dispatchers.Default) {
                    val unavailable = snapshot.unavailableMarks
                    val ids = LibraryMarkIds(
                        marked = snapshot.marked.mapTo(HashSet(unavailable.marked)) { it.id },
                        kept = snapshot.kept + unavailable.kept,
                        favorites = snapshot.favorited.mapTo(HashSet(unavailable.favorites)) { it.id },
                    )
                    projectLibraryMarks(media, ids, preserveUnavailable = access == MediaAccess.Limited)
                }
                val albums = buildCurrentAlbums(media)
                if (app.mediaAccess() != access) {
                    _state.update { it.copy(isRefreshing = false) }
                    return@launch
                }
                val current = _state.value
                if (current.allMedia !== previous) {
                    // A system operation changed the library after this query started.
                    refreshLibrary(showIndicator)
                    return@launch
                }
                if (!current.hasSameMarks(snapshot)) continue

                val updated = current.copy(
                    isRefreshing = false,
                    allMedia = media,
                    albums = albums,
                    recentlyUpdated = changed,
                    marked = projected.marked,
                    kept = projected.kept,
                    favorited = projected.favorited,
                    unavailableMarks = projected.unavailable,
                )
                _state.value = if (reconcileAccessOnRefresh) retainAccessibleSelection(updated, mediaIds) else updated
                reconcileAccessOnRefresh = false
                break
            }
            warmJxlThumbnails(media)
            albumPulseJob?.cancel()
            if (changed.isNotEmpty()) {
                albumPulseJob = viewModelScope.launch {
                    delay(2000)
                    _state.update { it.copy(recentlyUpdated = emptySet()) }
                }
            }
        }
        if (BuildConfig.IS_FULL) loadTrashedItems()
    }

    private fun retainAccessibleSelection(state: WhittleUiState, mediaIds: Set<Long>): WhittleUiState {
        // A Full swipe intentionally leaves trashed cards in this session so Undo can work.
        val trashIds = _trashedItems.value.mapTo(HashSet()) { it.id }
        fun inSession(id: Long) = id in mediaIds ||
            (id in sessionTrashedIds && (id !in confirmedSessionTrashIds || id in trashIds))

        var removedBeforeIndex = 0
        val deck = state.deck.filterIndexed { index, item ->
            val accessible = inSession(item.id)
            if (!accessible && index < state.currentIndex) removedBeforeIndex++
            accessible
        }
        history.removeAll { !inSession(it.item.id) }
        if (pendingRemovalItems.any { it.id !in mediaIds && it.id !in trashIds }) cancelRemoval()
        val (returnDx, returnDy) = history.lastOrNull()?.dir() ?: (0 to 0)
        val albumIds = state.albums.mapTo(HashSet()) { it.id }
        return state.copy(
            deck = deck,
            currentIndex = (state.currentIndex - removedBeforeIndex).coerceIn(0, deck.size),
            selectedIds = state.selectedIds.intersect(mediaIds),
            selectedAlbumIds = state.selectedAlbumIds.intersect(albumIds),
            historyCount = history.size,
            returnDx = returnDx,
            returnDy = returnDy,
        )
    }

    /** Every id carrying a planning mark: binned, kept or favourited — i.e. already decided. */
    private fun sortedIds(): Set<Long> {
        val s = _state.value
        val ids = HashSet<Long>(s.marked.size + s.kept.size + s.favorited.size)
        s.marked.mapTo(ids) { it.id }
        ids += s.kept
        s.favorited.mapTo(ids) { it.id }
        return ids
    }

    /**
     * How many photos in each album are still undecided, keyed by album id (plus [Album.ALL_ID]
     * for the whole library). Shown on the home screen as "12 of 284" with a progress bar: the
     * user's goal is to drive every one of these to zero.
     *
     * A single pass over the library, deliberately NOT a rebuild of the album grouping — this is
     * recomputed whenever a mark changes, so it has to stay cheap.
     */
    fun unsortedCountByAlbum(): Map<Long, Int> {
        val s = _state.value
        val ids = sortedIds()
        // Seeded with a zero for every album, because an album with nothing left produces no
        // entries below — and a missing entry is indistinguishable from "not computed yet", which
        // is exactly why a finished album showed no progress at all instead of showing 100%.
        val counts = HashMap<Long, Int>(s.albums.size * 2)
        for (album in s.albums) counts[album.id] = 0
        var total = 0
        for (item in filteredMedia(s.allMedia, _settings.value.mediaFilter)) {
            if (ids.contains(item.id)) continue
            counts[item.bucketId] = (counts[item.bucketId] ?: 0) + 1
            total++
        }
        counts[Album.ALL_ID] = total
        return counts
    }

    /** [mediaForAlbum] with already-sorted photos dropped, matching what the grid shows. */
    fun unsortedMediaForAlbum(album: Album): List<MediaItem> {
        val ids = sortedIds()
        val media = mediaForAlbum(album)
        return if (ids.isEmpty()) media else media.filterNot { ids.contains(it.id) }
    }

    fun mediaForAlbum(album: Album): List<MediaItem> {
        val media = filteredMedia(_state.value.allMedia, _settings.value.mediaFilter)
        return if (album.isAll) media else media.filter { it.bucketId == album.id }
    }

    /** The synthetic "All media" album for the current filter, if any media exists. */
    fun allAlbum(): Album? = _state.value.albums.firstOrNull { it.isAll }

    // --- Session ---

    fun startSession(album: Album, items: List<MediaItem>, startAt: MediaItem? = null) {
        history.clear()
        _state.update { s ->
            val markedIds = s.marked.mapTo(HashSet()) { it.id }
            val deck = items.filterNot { markedIds.contains(it.id) }
            val startIndex = startAt
                ?.let { target -> deck.indexOfFirst { it.id == target.id } }
                ?.takeIf { it >= 0 }
                ?: 0
            s.copy(
                activeAlbum = album, deck = deck, currentIndex = startIndex, keptCount = 0, historyCount = 0,
                // A fresh session must not inherit the previous one's undo/return directions —
                // a stale value would make the first card animate in from off-screen.
                lastUndoDx = 0, lastUndoDy = 0, returnDx = 0, returnDy = 0,
            )
        }
    }

    /** A swipe record for [item] that captures its current mark, so [restoredBy] can put it
     *  back exactly as it was rather than just clearing the mark this swipe applies. */
    private fun WhittleUiState.recordFor(
        item: MediaItem,
        marked: Boolean = false,
        kept: Boolean = false,
        favorited: Boolean = false,
    ): SwipeRecord = SwipeRecord(
        item = item,
        marked = marked, kept = kept, favorited = favorited,
        wasMarked = this.marked.any { it.id == item.id },
        wasKept = this.kept.contains(item.id),
        wasFavorited = this.favorited.any { it.id == item.id },
    )

    /** Mirror an in-app change to [favorited] onto the system gallery favourite flag. Diffs the
     *  set before/after a user action and (silently, with MANAGE_MEDIA) sets IS_FAVORITE for the
     *  items that entered it and clears it for those that left. No-op when favourites are off, so
     *  the call is safe to sprinkle at every favourite-touching action. */
    private fun syncFavoriteChange(before: List<MediaItem>, after: List<MediaItem>) {
        if (!_favoritesEnabled.value) return
        // Hot path: most swipes touch no favourite at all — skip the set allocation + diff.
        if (before.isEmpty() && after.isEmpty()) return
        // Nothing moved: the state update replaced neither list, so there is no diff to compute.
        // Without this, every swipe on a library with favourites paid for two HashSets and two
        // filtered copies of the whole favourite list just to discover nothing had changed.
        if (before === after) return
        val beforeIds = before.mapTo(HashSet()) { it.id }
        val afterIds = after.mapTo(HashSet()) { it.id }
        val added = after.filterNot { beforeIds.contains(it.id) }
        val removed = before.filterNot { afterIds.contains(it.id) }
        // Batched, not launched immediately: a swipe-up used to start a system request (and so a
        // visible system activity) per favourite.
        if (added.isNotEmpty()) enqueueMediaOp(OpType.Favorite, added)
        if (removed.isNotEmpty()) enqueueMediaOp(OpType.Unfavorite, removed)
    }

    fun keepTop() {
        val s = _state.value
        val item = s.deck.getOrNull(s.currentIndex) ?: return
        history.addLast(s.recordFor(item, kept = true))
        _state.update {
            it.copy(
                currentIndex = it.currentIndex + 1,
                keptCount = it.keptCount + 1,
                kept = it.kept.withId(item.id),
                marked = it.marked.withoutId(item.id),
                favorited = it.favorited.withoutId(item.id),
                lastUndoDx = 0, lastUndoDy = 0, returnDx = 1, returnDy = 0, historyCount = history.size,
            )
        }
        syncFavoriteChange(s.favorited, _state.value.favorited)
    }

    fun markTop() {
        if (BuildConfig.IS_FULL) return trashTopFull()
        val s = _state.value
        val item = s.deck.getOrNull(s.currentIndex) ?: return
        history.addLast(s.recordFor(item, marked = true))
        _state.update {
            it.copy(
                currentIndex = it.currentIndex + 1,
                marked = it.marked + item,
                kept = it.kept.withoutId(item.id),
                favorited = it.favorited.withoutId(item.id),
                lastUndoDx = 0, lastUndoDy = 0, returnDx = -1, returnDy = 0, historyCount = history.size,
            )
        }
        syncFavoriteChange(s.favorited, _state.value.favorited)
    }

    /** Swipe up: mark the current item as a favourite (a yellow planning mark, and — when the
     *  feature is on — the system gallery favourite too). */
    fun favoriteTop() {
        val s = _state.value
        val item = s.deck.getOrNull(s.currentIndex) ?: return
        history.addLast(s.recordFor(item, favorited = true))
        _state.update {
            val alreadyFav = it.favorited.any { f -> f.id == item.id }
            it.copy(
                currentIndex = it.currentIndex + 1,
                keptCount = it.keptCount + 1,
                favorited = if (alreadyFav) it.favorited else it.favorited + item,
                kept = it.kept.withoutId(item.id),
                marked = it.marked.withoutId(item.id),
                lastUndoDx = 0, lastUndoDy = 0, returnDx = 0, returnDy = -1, historyCount = history.size,
            )
        }
        syncFavoriteChange(s.favorited, _state.value.favorited)
    }

    // --- Whittle Full deck actions (swipe left trashes to the system directly; right = keep) ---

    /** Full, swipe left: move the photo to the SYSTEM trash immediately (silent), and advance.
     *  The item stays in the cached deck/library until the session ends (endDeckSession). */
    private fun trashTopFull() {
        val s = _state.value
        val item = s.deck.getOrNull(s.currentIndex) ?: return
        history.addLast(s.recordFor(item, marked = true))
        sessionTrashedIds.add(item.id)
        _state.update {
            it.copy(
                currentIndex = it.currentIndex + 1,
                trashedTotal = it.trashedTotal + 1,
                lastUndoDx = 0, lastUndoDy = 0, returnDx = -1, returnDy = 0, historyCount = history.size,
            )
        }
        // Queued, not launched now. Swiping left used to fire a system trash request per card,
        // which is what put the "moving item to trash" panel over the deck mid-sort.
        enqueueMediaOp(OpType.Trash, listOf(item))
    }

    /** Full undo: step back one card, restore the card's prior keep/favourite mark (via the shared
     *  [restoredBy]) and reverse the system op — pull it back out of the trash, or un-favourite. */
    private fun undoFull(reentry: Boolean) {
        val record = history.removeLastOrNull() ?: return
        val restoreTrashedItem = record.marked && sessionTrashedIds.remove(record.item.id)
        val beforeFav = _state.value.favorited
        val (rdx, rdy) = history.lastOrNull()?.dir() ?: (0 to 0)
        val (sentDx, sentDy) = record.dir()
        _state.update { s ->
            var st = s.restoredBy(record, (s.currentIndex - 1).coerceAtLeast(0))
                .copy(
                    lastUndoDx = if (reentry) sentDx else 0, lastUndoDy = if (reentry) sentDy else 0,
                    returnDx = rdx, returnDy = rdy, historyCount = history.size,
                )
            if (restoreTrashedItem) st = st.copy(trashedTotal = (st.trashedTotal - 1).coerceAtLeast(0))
            st
        }
        // Mirror favourite add/remove to the system gallery (e.g. undoing a swipe-up un-favourites).
        syncFavoriteChange(beforeFav, _state.value.favorited)
        // A left-swipe (marked) sent the photo to the system trash — pull it back out. If it is
        // still sitting in the un-flushed batch this cancels the trash outright, so a quick undo
        // costs nothing and the system is never told anything happened.
        if (restoreTrashedItem) {
            enqueueMediaOp(OpType.Untrash, listOf(record.item))
        }
    }

    /** Drop the items trashed this Full session out of the cached library and rebuild albums —
     *  done once when leaving the deck, instead of on every swipe. */
    fun endDeckSession() {
        // Leaving the deck: get every queued trash/favourite out to the system now, while the
        // navigation animation covers the (task-behind) system request.
        flushPendingMediaOps()
        val ids = sessionTrashedIds.toHashSet()
        val confirmed = ids.intersect(confirmedSessionTrashIds)
        ids.filterTo(pendingEndedSessionTrashIds) { it !in confirmed }
        sessionTrashedIds.clear()
        confirmedSessionTrashIds.clear()
        if (ids.isEmpty()) return
        // Remove from the cached library immediately (cheap) so the next session can't re-show
        // them. Preserve favourite marks until MediaStore confirms each requested trash action.
        _state.update { s ->
            s.copy(
                allMedia = s.allMedia.filterNot { ids.contains(it.id) },
                favorited = if (confirmed.isEmpty()) s.favorited else s.favorited.filterNot { it.id in confirmed },
            )
        }
        viewModelScope.launch {
            while (true) {
                val media = _state.value.allMedia
                val filter = _settings.value.mediaFilter
                val newAlbums = withContext(Dispatchers.Default) { buildAlbums(filteredMedia(media, filter)) }
                if (_state.value.allMedia !== media || _settings.value.mediaFilter != filter) continue
                _state.update { s ->
                    s.copy(albums = newAlbums, activeAlbum = s.activeAlbum?.let { a -> newAlbums.find { it.id == a.id } })
                }
                break
            }
        }
    }

    /** The inverse of a swipe: clear the mark this swipe applied and re-apply whatever single
     *  mark the item had beforehand, so undo never silently drops a pre-existing keep/favourite/
     *  bin mark (and re-favouriting an already-favourited photo then undoing keeps the favourite). */
    private fun WhittleUiState.restoredBy(record: SwipeRecord, backIndex: Int): WhittleUiState {
        val id = record.item.id
        val baseMarked = marked.withoutId(id)
        val baseKept = kept.withoutId(id)
        val baseFavorited = favorited.withoutId(id)
        // keepTop/favoriteTop bumped keptCount; markTop did not — reverse exactly that.
        val keptDelta = if (record.kept || record.favorited) -1 else 0
        return copy(
            currentIndex = backIndex,
            marked = if (record.wasMarked) baseMarked + record.item else baseMarked,
            kept = if (record.wasKept) baseKept + id else baseKept,
            favorited = if (record.wasFavorited) baseFavorited + record.item else baseFavorited,
            keptCount = (keptCount + keptDelta).coerceAtLeast(0),
        )
    }

    /** Undo via the button: the restored card animates back in from the side it left. */
    fun undo() {
        if (BuildConfig.IS_FULL) return undoFull(reentry = true)
        val record = history.removeLastOrNull() ?: return
        val beforeFav = _state.value.favorited
        val (rdx, rdy) = history.lastOrNull()?.dir() ?: (0 to 0)
        val (sentDx, sentDy) = record.dir()
        _state.update { s ->
            s.restoredBy(record, (s.currentIndex - 1).coerceAtLeast(0))
                .copy(lastUndoDx = sentDx, lastUndoDy = sentDy, returnDx = rdx, returnDy = rdy, historyCount = history.size)
        }
        syncFavoriteChange(beforeFav, _state.value.favorited)
    }

    /** Undo via swipe-down: the live preview already centred the card, so no re-entry. */
    fun undoImmediate() {
        if (BuildConfig.IS_FULL) return undoFull(reentry = false)
        val record = history.removeLastOrNull() ?: return
        val beforeFav = _state.value.favorited
        val (rdx, rdy) = history.lastOrNull()?.dir() ?: (0 to 0)
        _state.update { s ->
            s.restoredBy(record, (s.currentIndex - 1).coerceAtLeast(0))
                .copy(lastUndoDx = 0, lastUndoDy = 0, returnDx = rdx, returnDy = rdy, historyCount = history.size)
        }
        syncFavoriteChange(beforeFav, _state.value.favorited)
    }

    fun consumeUndoDirection() {
        if (_state.value.lastUndoDx == 0 && _state.value.lastUndoDy == 0) return
        _state.update { it.copy(lastUndoDx = 0, lastUndoDy = 0) }
    }

    fun restoreFromBin(item: MediaItem) {
        history.removeAll { it.item.id == item.id }
        _state.update { s ->
            val active = s.activeAlbum
            val belongsToActive = active != null && (active.isAll || item.bucketId == active.id)
            var newDeck = s.deck
            var newIndex = s.currentIndex
            if (belongsToActive) {
                val deck = s.deck.toMutableList()
                // A card swiped earlier this session is still in the deck list (only the index
                // moved past it) — drop that copy before re-inserting, otherwise the deck would
                // hold the same photo twice: the total/remaining counts inflate and undoing far
                // enough back would show the photo a second time.
                val existing = deck.indexOfFirst { it.id == item.id }
                if (existing >= 0) {
                    deck.removeAt(existing)
                    if (existing < newIndex) newIndex--
                }
                newIndex = newIndex.coerceIn(0, deck.size)
                deck.add(newIndex, item)
                newDeck = deck
            }
            s.copy(
                deck = newDeck,
                currentIndex = newIndex,
                marked = s.marked.filterNot { it.id == item.id },
                historyCount = history.size,
            )
        }
    }

    // --- Selection (neutral multi-select from the gallery, separate from the bin) ---

    fun toggleSelect(item: MediaItem) {
        _state.update { s ->
            s.copy(selectedIds = if (s.selectedIds.contains(item.id)) s.selectedIds - item.id else s.selectedIds + item.id)
        }
    }

    /** Toggle a whole group: select all if any is unselected, otherwise clear them. */
    fun toggleSelectAll(items: List<MediaItem>) {
        if (items.isEmpty()) return
        _state.update { s ->
            val ids = items.map { it.id }
            val allSelected = ids.all { s.selectedIds.contains(it) }
            s.copy(selectedIds = if (allSelected) s.selectedIds - ids.toSet() else s.selectedIds + ids)
        }
    }

    fun clearSelection() = _state.update { it.copy(selectedIds = emptySet(), manualSelectionActive = false) }

    fun toggleManualSelection() = _state.update { it.copy(manualSelectionActive = !it.manualSelectionActive) }

    /** Clear any planning marks (marked/kept/favorited) from the given item. */
    fun clearStatus(item: MediaItem) {
        history.removeAll { it.item.id == item.id }
        val beforeFav = _state.value.favorited
        _state.update { s ->
            s.copy(
                marked = s.marked.withoutId(item.id),
                kept = s.kept.withoutId(item.id),
                favorited = s.favorited.withoutId(item.id),
                historyCount = history.size
            )
        }
        syncFavoriteChange(beforeFav, _state.value.favorited)
    }

    fun toggleAlbumSelect(album: Album) {
        _state.update { s ->
            s.copy(selectedAlbumIds = if (s.selectedAlbumIds.contains(album.id)) s.selectedAlbumIds - album.id else s.selectedAlbumIds + album.id)
        }
    }

    fun clearAlbumSelection() = _state.update { it.copy(selectedAlbumIds = emptySet()) }

    private fun selectedItems(): List<MediaItem> {
        val ids = _state.value.selectedIds
        return _state.value.allMedia.filter { ids.contains(it.id) }
    }

    private fun selectedAlbumItems(): List<MediaItem> {
        val albumIds = _state.value.selectedAlbumIds
        if (albumIds.isEmpty()) return emptyList()
        val all = filteredMedia(_state.value.allMedia, _settings.value.mediaFilter)
        return if (albumIds.contains(Album.ALL_ID)) all else all.filter { albumIds.contains(it.bucketId) }
    }

    /** Whichever selection is active feeds the batch action: selected photos, else selected albums' photos. */
    private fun selectionTargets(): List<MediaItem> = selectedItems().ifEmpty { selectedAlbumItems() }

    // --- Pinning albums to the top of the home screen ---

    fun togglePin(album: Album) {
        if (album.isAll) return
        _state.update { s ->
            val next = if (s.pinnedAlbumIds.contains(album.id)) s.pinnedAlbumIds - album.id else s.pinnedAlbumIds + album.id
            settingsStore.savePinnedAlbumIds(next)
            s.copy(pinnedAlbumIds = next)
        }
    }

    fun isPinned(album: Album): Boolean = _state.value.pinnedAlbumIds.contains(album.id)

    // --- Marking the active selection from the dock, or a single item from a context menu ---

    fun markSelectedDelete() {
        // Full has no app bin: the "delete" multi-select action trashes the selection to the
        // system trash directly (where the bin viewer can restore or delete it for good).
        if (BuildConfig.IS_FULL) {
            // A deliberate bulk action: send any queued swipe ops first so the two can't race,
            // then launch this one straight away (the user is waiting on it).
            flushPendingMediaOps()
            val targets = selectionTargets()
            _state.update { it.copy(selectedIds = emptySet(), selectedAlbumIds = emptySet()) }
            queueMediaOp(OpType.Trash, targets)
            return
        }
        applyMark(Mark.Delete)
    }

    // "Keep" (green mark) exists in both editions — same as a right-swipe in the deck.
    fun markSelectedKeep() = applyMark(Mark.Keep)

    fun markSelectedFavorite() = applyMark(Mark.Favorite)

    /**
     * Apply a planning mark to the active selection (selected photos, else selected albums'
     * photos). Marks are mutually exclusive, so this clears the other two for those items, then
     * clears the selection. Nothing is deleted here — the bin's own buttons do that later.
     */
    private fun applyMark(mark: Mark) {
        val targets = selectionTargets()
        val ids = targets.mapTo(HashSet()) { it.id }
        val beforeFav = _state.value.favorited
        _state.update { s ->
            s.copy(
                marked = if (mark == Mark.Delete) s.marked.filterNot { ids.contains(it.id) } + targets
                else s.marked.filterNot { ids.contains(it.id) },
                kept = if (mark == Mark.Keep) s.kept + ids else s.kept - ids,
                favorited = if (mark == Mark.Favorite) s.favorited.filterNot { ids.contains(it.id) } + targets
                else s.favorited.filterNot { ids.contains(it.id) },
                selectedIds = emptySet(),
                selectedAlbumIds = emptySet(),
            )
        }
        syncFavoriteChange(beforeFav, _state.value.favorited)
    }

    fun clearSelectedStatus() {
        val targets = selectionTargets()
        val ids = targets.mapTo(HashSet()) { it.id }
        history.removeAll { ids.contains(it.item.id) }
        val beforeFav = _state.value.favorited
        _state.update { s ->
            s.copy(
                marked = s.marked.filterNot { ids.contains(it.id) },
                kept = s.kept - ids,
                favorited = s.favorited.filterNot { ids.contains(it.id) },
                selectedIds = emptySet(),
                selectedAlbumIds = emptySet(),
                historyCount = history.size
            )
        }
        syncFavoriteChange(beforeFav, _state.value.favorited)
    }

    fun trashItem(item: MediaItem) = requestRemoval(OpType.Trash, listOf(item))
    fun deleteItem(item: MediaItem) = requestRemoval(OpType.Delete, listOf(item))

    /**
     * Queue a swipe-driven op instead of launching it right away. Ops accumulate per type and are
     * sent as one batch by [flushPendingMediaOps].
     *
     * An op and its exact inverse cancel each other out, so undoing a swipe inside the flush
     * window costs nothing at all — the system never sees either half. That is what makes undo
     * instant now: it used to launch a whole second "restoring from trash" request per undo.
     */
    private fun enqueueMediaOp(type: OpType, items: List<MediaItem>) {
        opBatcher.enqueue(type, items)
        scheduleBatchFlush()
    }

    private fun scheduleBatchFlush() {
        batchFlushJob?.cancel()
        if (opBatcher.isEmpty) {
            batchFlushJob = null
            return
        }
        batchFlushJob = viewModelScope.launch {
            delay(BATCH_FLUSH_DELAY_MS)
            flushPendingMediaOps()
        }
    }

    /**
     * Send every queued swipe-driven op now. Called when the flush timer expires, when the user
     * leaves the deck, and when the Activity pauses.
     * Safe to call at any time, including when there is nothing queued.
     */
    fun flushPendingMediaOps() {
        batchFlushJob?.cancel()
        batchFlushJob = null
        for ((type, items) in opBatcher.drain()) queueMediaOp(type, items, MediaOpSource.Swipe)
    }

    private fun queueMediaOp(type: OpType, items: List<MediaItem>, source: MediaOpSource = MediaOpSource.Library) {
        if (items.isEmpty()) return
        mediaOpQueue.enqueue(MediaOp(type, items, source))
        prepareNextMediaOp()
    }

    private fun prepareNextMediaOp() {
        val operation = mediaOpQueue.next() ?: return
        viewModelScope.launch {
            val sender = try {
                withContext(Dispatchers.IO) {
                    val uris = operation.items.map { it.uri }
                    when (operation.type) {
                        OpType.Delete -> repository.createDeleteIntentSender(uris)
                        OpType.Trash -> repository.createTrashIntentSender(uris, trashed = true)
                        OpType.Untrash -> repository.createTrashIntentSender(uris, trashed = false)
                        OpType.Favorite -> repository.createFavoriteIntentSender(uris, favorite = true)
                        OpType.Unfavorite -> repository.createFavoriteIntentSender(uris, favorite = false)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: RuntimeException) {
                Log.w(TAG, "Could not prepare MediaStore ${operation.type} request", error)
                finishMediaOp(operation, success = false)
                return@launch
            }
            _mediaOpToLaunch.value = MediaOpLaunch(sender, operation)
        }
    }

    internal fun claimMediaOp(request: MediaOpLaunch): Boolean {
        if (_mediaOpToLaunch.value !== request) return false
        launchedMediaOp = request.operation
        _mediaOpToLaunch.value = null
        return true
    }

    /** Restore every item from the bin. */
    fun restoreAll() {
        history.removeAll { it.marked }
        _state.update { s ->
            val active = s.activeAlbum
            val reinsert = if (active != null) {
                s.marked.filter { active.isAll || it.bucketId == active.id }
            } else {
                emptyList()
            }
            var newDeck = s.deck
            var newIndex = s.currentIndex
            if (reinsert.isNotEmpty()) {
                // Same de-duplication as restoreFromBin: swiped cards are still in the deck
                // list, so drop the old copies (tracking how many sat before the index) before
                // re-inserting the whole batch as the upcoming cards.
                val ids = reinsert.mapTo(HashSet()) { it.id }
                val deck = ArrayList<MediaItem>(s.deck.size + reinsert.size)
                for ((idx, m) in s.deck.withIndex()) {
                    if (ids.contains(m.id)) {
                        if (idx < s.currentIndex) newIndex--
                    } else {
                        deck.add(m)
                    }
                }
                newIndex = newIndex.coerceIn(0, deck.size)
                deck.addAll(newIndex, reinsert)
                newDeck = deck
            }
            s.copy(deck = newDeck, currentIndex = newIndex, marked = emptyList(), historyCount = history.size)
        }
    }

    // --- Deletion ---

    /**
     * Permanently deletes the whole marked batch (one system confirmation for the lot),
     * the same operation as deleting a single item from the bin — not the recoverable
     * system trash.
     */
    fun requestDeleteMarked() = requestRemoval(OpType.Delete, _state.value.marked)

    /**
     * Moves the whole marked batch to the system trash (recoverable for ~30 days), instead of
     * deleting it outright. Trashed items leave the library just like deleted ones, so
     * [onOpCompleted] handles both the same way.
     */
    fun requestTrashMarked() = requestRemoval(OpType.Trash, _state.value.marked)

    fun requestDeletePermanently(item: MediaItem) = requestRemoval(OpType.Delete, listOf(item))

    /**
     * Route a delete/trash through a confirmation. When MANAGE_MEDIA is granted the system request
     * runs silently (no dialog of its own), so we put up our own confirmation first; without it the
     * system shows its dialog, so we go straight to it (and never double up).
     */
    private fun requestRemoval(type: OpType, items: List<MediaItem>) {
        if (items.isEmpty()) return
        flushPendingMediaOps()
        if (_favoritesEnabled.value) {
            pendingRemovalType = type
            pendingRemovalItems = items
            _confirmRequest.value = ConfirmRequest(
                permanent = type == OpType.Delete,
                count = items.size,
                sizeBytes = items.sumOf { it.sizeBytes },
            )
        } else {
            queueMediaOp(type, items)
        }
    }

    /** The user accepted the in-app delete/trash confirmation: run it for real. */
    fun confirmRemoval() {
        val items = pendingRemovalItems
        val type = pendingRemovalType
        pendingRemovalItems = emptyList()
        _confirmRequest.value = null
        queueMediaOp(type, items)
    }

    /** The user dismissed the in-app delete/trash confirmation. */
    fun cancelRemoval() {
        pendingRemovalItems = emptyList()
        _confirmRequest.value = null
    }

    fun onOpCompleted(success: Boolean) {
        val operation = launchedMediaOp ?: return
        launchedMediaOp = null
        viewModelScope.launch {
            finishMediaOp(operation, success)
        }
    }

    private suspend fun finishMediaOp(operation: MediaOp, success: Boolean) {
        if (success) {
            when (operation.source) {
                MediaOpSource.Library -> {
                    removeFromLibrary(operation.items.mapTo(HashSet()) { it.id })
                    if (BuildConfig.IS_FULL && operation.type == OpType.Trash) loadTrashedItems()
                }
                MediaOpSource.Swipe -> reconcileSwipeMediaOp(operation)
                MediaOpSource.SystemTrash -> {
                    val ids = operation.items.mapTo(HashSet()) { it.id }
                    _trashedItems.update { items -> items.filterNot { it.id in ids } }
                    loadTrashedItems()
                    if (operation.type == OpType.Untrash) {
                        trashDirty = true
                        if (Route.Bin !in backStack) onLeaveTrash()
                    }
                }
            }
        }
        val unfinished = mediaOpQueue.complete(operation, success)
        if (unfinished.isNotEmpty() && operation.source == MediaOpSource.Swipe) {
            if (operation.type == OpType.Trash) {
                val failedCount = unfinished.count { item ->
                    val active = item.id !in confirmedSessionTrashIds && sessionTrashedIds.remove(item.id)
                    val ended = pendingEndedSessionTrashIds.remove(item.id)
                    active || ended
                }
                if (failedCount > 0) _state.update { it.copy(trashedTotal = (it.trashedTotal - failedCount).coerceAtLeast(0)) }
            }
            if (operation.type == OpType.Trash || operation.type == OpType.Untrash) {
                // The deck may have ended while the prompt was up and hidden the requested items.
                refreshLibraryAfterMediaOps = true
            }
        }
        refreshLibraryWhenMediaOpsFinish()
        prepareNextMediaOp()
    }

    private fun reconcileSwipeMediaOp(operation: MediaOp) {
        when (operation.type) {
            OpType.Trash -> {
                val ended = HashSet<Long>()
                for (item in operation.items) {
                    if (pendingEndedSessionTrashIds.remove(item.id)) {
                        ended.add(item.id)
                    } else {
                        // An undo may be queued before this result. Remember the actual state in
                        // case a second swipe cancels that undo before it reaches MediaStore.
                        confirmedSessionTrashIds.add(item.id)
                    }
                }
                if (ended.isNotEmpty()) {
                    _state.update { s -> s.copy(favorited = s.favorited.filterNot { it.id in ended }) }
                }
                loadTrashedItems()
            }
            OpType.Untrash -> {
                operation.items.forEach { confirmedSessionTrashIds.remove(it.id) }
                loadTrashedItems()
            }
            else -> Unit
        }
    }

    private fun refreshLibraryWhenMediaOpsFinish() {
        if (refreshLibraryAfterMediaOps && mediaOpQueue.isEmpty) {
            refreshLibraryAfterMediaOps = false
            refreshLibrary()
        }
    }

    private suspend fun removeFromLibrary(ids: Set<Long>) {
        while (true) {
            val media = _state.value.allMedia
            val filter = _settings.value.mediaFilter
            val (newAll, newAlbums) = withContext(Dispatchers.Default) {
                val remaining = media.filterNot { it.id in ids }
                remaining to buildAlbums(filteredMedia(remaining, filter))
            }
            // A refresh may have changed the query results while we rebuilt the albums.
            if (_state.value.allMedia !== media || _settings.value.mediaFilter != filter) continue

            history.removeAll { it.item.id in ids }
            _state.update { s ->
                var removedBeforeIndex = 0
                val deck = s.deck.filterIndexed { index, item ->
                    val removed = item.id in ids
                    if (removed && index < s.currentIndex) removedBeforeIndex++
                    !removed
                }
                s.copy(
                    deck = deck,
                    currentIndex = (s.currentIndex - removedBeforeIndex).coerceAtLeast(0),
                    allMedia = newAll,
                    albums = newAlbums,
                    activeAlbum = s.activeAlbum?.let { a -> newAlbums.find { it.id == a.id } } ?: s.activeAlbum,
                    marked = s.marked.filterNot { ids.contains(it.id) },
                    kept = s.kept - ids,
                    favorited = s.favorited.filterNot { ids.contains(it.id) },
                    selectedIds = s.selectedIds - ids,
                    selectedAlbumIds = emptySet(),
                    trashedTotal = s.trashedTotal + ids.size,
                    historyCount = history.size,
                )
            }
            return
        }
    }

    // --- Whittle Full: the system-trash viewer (the bin button opens this, not an app bin) ---

    private val _trashedItems = MutableStateFlow<List<MediaItem>>(emptyList())
    val trashedItems = _trashedItems.asStateFlow()
    private val _trashLoading = MutableStateFlow(false)
    val trashLoading = _trashLoading.asStateFlow()
    // The trash grid's sort order. Held here (not in the composable) so it survives opening the
    // full-screen viewer and coming back, and so that viewer pages through the SAME order.
    private val _trashSort = MutableStateFlow(TrashSort.RecentlyDeleted)
    val trashSort = _trashSort.asStateFlow()
    fun setTrashSort(sort: TrashSort) { _trashSort.value = sort }
    // Something was restored/deleted in the trash viewer, so the main library needs a refresh on exit.
    private var trashDirty = false
    private var loadTrashedJob: Job? = null

    fun loadTrashedItems() {
        if (!BuildConfig.IS_FULL) return
        loadTrashedJob?.cancel()
        loadTrashedJob = viewModelScope.launch {
            _trashLoading.value = true
            try {
                _trashedItems.value = repository.loadTrashed()
            } catch (error: SecurityException) {
                Log.w(TAG, "Could not read the MediaStore trash", error)
            } finally {
                if (isActive) _trashLoading.value = false
            }
        }
    }

    /** Restore photos from the system trash back into the gallery (silent with MANAGE_MEDIA). */
    fun restoreFromSystemTrash(items: List<MediaItem>) {
        if (items.isEmpty()) return
        flushPendingMediaOps()
        queueMediaOp(OpType.Untrash, items, MediaOpSource.SystemTrash)
    }

    /** Permanently delete photos straight from the system trash (silent with MANAGE_MEDIA). */
    fun deleteFromSystemTrash(items: List<MediaItem>) {
        if (items.isEmpty()) return
        flushPendingMediaOps()
        queueMediaOp(OpType.Delete, items, MediaOpSource.SystemTrash)
    }

    /** Leaving the trash viewer: if anything changed, refresh the library so restored items reappear. */
    fun onLeaveTrash() {
        if (!trashDirty) return
        trashDirty = false
        refreshLibraryAfterMediaOps = true
        refreshLibraryWhenMediaOpsFinish()
    }

    fun toggleSound() {
        _state.update { it.copy(soundEnabled = !it.soundEnabled) }
    }

    // --- Settings ---

    fun setThemeMode(mode: com.whittle.photos.data.ThemeMode) = mutateSettings { it.copy(themeMode = mode) }
    fun setDynamicColor(enabled: Boolean) = mutateSettings { it.copy(dynamicColor = enabled) }
    fun setDarkStyle(style: com.whittle.photos.data.DarkStyle) = mutateSettings { it.copy(darkStyle = style) }
    fun setSortOrder(order: com.whittle.photos.data.SortOrder) = mutateSettings { it.copy(sortOrder = order) }
    fun setShowSizes(show: Boolean) = mutateSettings { it.copy(showSizes = show) }
    fun setBlurInDeck(enabled: Boolean) = mutateSettings { it.copy(blurInDeck = enabled) }
    fun setHapticsEnabled(enabled: Boolean) = mutateSettings { it.copy(hapticsEnabled = enabled) }
    fun setShowIndicators(enabled: Boolean) = mutateSettings { it.copy(showIndicators = enabled) }

    /** Master switch for JPEG XL: flips the pipeline's runtime gate and starts/stops the
     *  background cache warmer to match. */
    fun setJxlEnabled(enabled: Boolean) {
        mutateSettings { it.copy(jxlEnabled = enabled) }
        JxlSupport.enabled = enabled
        if (enabled) {
            warmJxlThumbnails(_state.value.allMedia)
        } else {
            jxlWarmJob?.cancel()
            // Drop already-decoded bitmaps so JXL photos disappear immediately, not only
            // after a restart. (Other images just reload from their fast caches.)
            SingletonImageLoader.get(getApplication()).memoryCache?.clear()
        }
    }

    fun setJxlCacheMb(mb: Int) {
        val clamped = mb.coerceIn(100, 10240)
        mutateSettings { it.copy(jxlCacheMb = clamped) }
        JxlSupport.cacheMaxBytes = clamped * 1024L * 1024L
    }

    private var albumFilterJob: Job? = null

    fun setMediaFilter(filter: MediaFilter) {
        if (_settings.value.mediaFilter == filter) return
        mutateSettings { it.copy(mediaFilter = filter) }
        albumFilterJob?.cancel()
        albumFilterJob = viewModelScope.launch {
            val media = _state.value.allMedia
            val newAlbums = withContext(Dispatchers.Default) { buildAlbums(filteredMedia(media, filter)) }
            if (_state.value.allMedia !== media) return@launch
            _state.update { s ->
                s.copy(albums = newAlbums, activeAlbum = s.activeAlbum?.let { a -> newAlbums.find { it.id == a.id } })
            }
        }
    }

    private inline fun mutateSettings(block: (AppSettings) -> AppSettings) {
        _settings.update(block)
        settingsStore.save(_settings.value)
    }

    // --- Helpers ---

    /**
     * Remove the item with [id], returning **this same list** when it isn't present.
     *
     * Every swipe clears the other two marks from the photo it touched, and `filterNot` always
     * allocates a fresh list — so a keep-swipe copied the entire favourite list (and vice versa)
     * even though, almost always, nothing was there to remove. Preserving identity in the common
     * case makes those copies disappear and lets [syncFavoriteChange] skip its diff entirely.
     */
    private fun List<MediaItem>.withoutId(id: Long): List<MediaItem> {
        for (item in this) {
            if (item.id == id) return filterNot { it.id == id }
        }
        return this
    }

    /** [Set.minus] that keeps the same instance when [id] isn't a member. */
    private fun Set<Long>.withoutId(id: Long): Set<Long> = if (contains(id)) this - id else this

    /** [Set.plus] that keeps the same instance when [id] is already a member. */
    private fun Set<Long>.withId(id: Long): Set<Long> = if (contains(id)) this else this + id

    private fun filteredMedia(media: List<MediaItem>, filter: MediaFilter): List<MediaItem> = when (filter) {
        MediaFilter.All -> media
        MediaFilter.PhotosOnly -> media.filter { !it.isVideo }
        MediaFilter.VideosOnly -> media.filter { it.isVideo }
    }

    private suspend fun buildCurrentAlbums(media: List<MediaItem>): List<Album> {
        while (true) {
            val filter = _settings.value.mediaFilter
            val albums = withContext(Dispatchers.Default) { buildAlbums(filteredMedia(media, filter)) }
            // A filter change during a refresh must win over the query's earlier snapshot.
            if (_settings.value.mediaFilter == filter) return albums
        }
    }

    private fun buildAlbums(media: List<MediaItem>): List<Album> {
        if (media.isEmpty()) return emptyList()

        // Single pass over the media list to gather all metadata: bucket IDs, names,
        // photo/video counts, and total sizes.
        val stats = LinkedHashMap<Long, AlbumStats>()
        var totalPhotoCount = 0
        var totalVideoCount = 0
        var totalSizeBytes = 0L

        for (item in media) {
            val s = stats.getOrPut(item.bucketId) {
                AlbumStats(
                    name = item.bucketName?.takeIf { it.isNotBlank() },
                    coverUri = item.uri,
                    coverIsJxl = item.isJxl
                )
            }
            s.count++
            if (item.isVideo) {
                s.videoCount++
                totalVideoCount++
            } else {
                s.photoCount++
                totalPhotoCount++
            }
            s.sizeBytes += item.sizeBytes
            totalSizeBytes += item.sizeBytes
        }

        val app = getApplication<Application>()
        val unknownLabel = app.getString(R.string.album_unknown)

        val folders = stats.map { (id, s) ->
            val name = s.name ?: unknownLabel
            Album(
                id = id,
                name = name,
                count = s.count,
                photoCount = s.photoCount,
                videoCount = s.videoCount,
                sizeBytes = s.sizeBytes,
                coverUri = s.coverUri,
                coverIsJxl = s.coverIsJxl,
                kind = kindFor(name),
            )
        }

        val allCover = media.firstOrNull()
        val all = Album(
            id = Album.ALL_ID,
            name = "All media",
            count = media.size,
            photoCount = totalPhotoCount,
            videoCount = totalVideoCount,
            sizeBytes = totalSizeBytes,
            coverUri = allCover?.uri,
            coverIsJxl = allCover?.isJxl == true,
            kind = AlbumKind.All,
        )

        val camera = folders.filter { it.kind == AlbumKind.Camera }
        val screenshots = folders.filter { it.kind == AlbumKind.Screenshots }
        val others = folders.filter { it.kind == AlbumKind.Folder }

        return buildList {
            add(all)
            addAll(camera)
            addAll(screenshots)
            addAll(others)
        }
    }

    private class AlbumStats(
        val name: String?,
        val coverUri: android.net.Uri,
        val coverIsJxl: Boolean,
        var count: Int = 0,
        var photoCount: Int = 0,
        var videoCount: Int = 0,
        var sizeBytes: Long = 0L
    )

    private fun kindFor(name: String): AlbumKind = when {
        name.equals("Camera", ignoreCase = true) -> AlbumKind.Camera
        name.contains("screenshot", ignoreCase = true) -> AlbumKind.Screenshots
        else -> AlbumKind.Folder
    }
}

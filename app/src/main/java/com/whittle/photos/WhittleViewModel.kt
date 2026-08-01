package com.whittle.photos

import android.app.Application
import android.content.IntentSender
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
import com.whittle.photos.data.MediaFilter
import com.whittle.photos.data.MediaItem
import com.whittle.photos.data.MediaOpBatcher
import com.whittle.photos.data.OpType
import com.whittle.photos.data.MediaStoreRepository
import com.whittle.photos.data.SettingsStore
import com.whittle.photos.image.JxlSupport
import com.whittle.photos.image.jxlDecodeBusy
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

    // Headroom so a quick burst of silent favourite syncs (with MANAGE_MEDIA) isn't dropped
    // while the launcher drains them one at a time.
    private val _mediaOps = MutableSharedFlow<IntentSender>(extraBufferCapacity = 16)
    val mediaOps = _mediaOps.asSharedFlow()
    // reconcile = whether onOpCompleted should rebuild the library after this op. Full's per-swipe
    // trash/untrash sets it false (the deck advances optimistically; the bin batch / Safe set true).
    private data class PendingOp(val ids: List<Long>, val type: OpType, val reconcile: Boolean)
    // A FIFO queue rather than a single shared field: two system requests fired in quick
    // succession (e.g. delete-one then trash-all) each reconcile their own batch when their
    // dialog returns, instead of the second silently overwriting the first's pending ids.
    private val pendingOps = ArrayDeque<PendingOp>()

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

    // Whittle Full only: ids the user trashed during the current deck session (minus any undone).
    // The deck advances optimistically and keeps these in its cached lists; the library is
    // reconciled once when the session ends (endDeckSession), not on every swipe.
    private val sessionTrashedIds = LinkedHashSet<Long>()

    // Becomes true once the bin has been restored from storage on first load, after which any
    // change to the marked set is persisted. The guard stops the initial empty state from
    // overwriting the saved bin before we've had a chance to read it back.
    private var binRestored = false

    companion object {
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
        // Persist the bin (the IDs marked for deletion) whenever it changes, so it survives the
        // app being closed. Nothing is ever deleted from this — removal only happens through the
        // system delete dialog.
        // Debounced (300ms) and offloaded to Dispatchers.IO: rapid card swipes fire many state
        // updates per second; converting large Set<Long> → Set<String> on the main thread between
        // each swipe causes preventable jank. The debounce batches rapid swipes into a single
        // write, and the IO dispatcher keeps the conversion + SharedPreferences.apply() off the
        // UI thread entirely.
        // Order matters here. This used to map the mark lists into HashSets BEFORE debouncing, so a
        // rapid swipe burst rebuilt two O(n) sets per emission on the main dispatcher — the exact
        // opposite of the intent. Debounce first on the cheap identity of the three collections
        // (they are replaced wholesale on every change, so reference comparison is a sound change
        // signal), then do the mapping and the write once, off the main thread.
        @OptIn(FlowPreview::class)
        viewModelScope.launch {
            state.map { Triple(it.marked, it.kept, it.favorited) }
                .distinctUntilChanged { a, b ->
                    a.first === b.first && a.second === b.second && a.third === b.third
                }
                .debounce(300)
                .collect { (marked, kept, favorited) ->
                    if (binRestored) {
                        withContext(Dispatchers.IO) {
                            settingsStore.saveMarkedIds(marked.mapTo(HashSet()) { it.id })
                            settingsStore.saveKeptIds(kept)
                            settingsStore.saveFavoritedIds(favorited.mapTo(HashSet()) { it.id })
                        }
                    }
                }
        }
    }

    override fun onCleared() {
        flushPendingMediaOps()
        super.onCleared()
        if (instance == this) instance = null
    }

    // --- Library ---

    fun loadLibraryIfNeeded() {
        if (hasLoaded) return
        hasLoaded = true
        reloadLibrary()
    }

    fun reloadLibrary() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val media = repository.loadMedia()
            // Grouping/sorting thousands of items is heavy — keep it off the main thread so
            // the loading spinner stays smooth and we never risk an ANR on a big library.
            val albums = withContext(Dispatchers.Default) {
                buildAlbums(filteredMedia(media, _settings.value.mediaFilter))
            }
            // Rehydrate the bin + keep/favourite marks from storage: keep whatever is still in
            // the library. The mark sets persist so the coloured states survive app restarts.
            val mediaIds = media.mapTo(HashSet()) { it.id }
            val savedMarkedIds = settingsStore.loadMarkedIds()
            val restoredMarked = if (savedMarkedIds.isEmpty()) emptyList() else media.filter { savedMarkedIds.contains(it.id) }
            val savedFav = settingsStore.loadFavoritedIds()
            val restoredFavorited = if (savedFav.isEmpty()) emptyList() else media.filter { savedFav.contains(it.id) }
            _state.update {
                it.copy(
                    isLoading = false,
                    allMedia = media,
                    albums = albums,
                    marked = restoredMarked,
                    kept = settingsStore.loadKeptIds().intersect(mediaIds),
                    favorited = restoredFavorited,
                    pinnedAlbumIds = settingsStore.loadPinnedAlbumIds(),
                )
            }
            binRestored = true
            warmJxlThumbnails(media)
        }
        // Full's home dock shows how much is in the system trash, so keep that list fresh too.
        if (BuildConfig.IS_FULL) loadTrashedItems()
    }

    // A background sweep that decodes a grid thumbnail for every JPEG XL file once. JXL has no
    // system thumbnails and decoding a full-size original takes seconds, so without this the
    // first scroll through a converted library would grind; after the sweep every JXL thumb is
    // served instantly from the app's persistent cache (already-cached files cost ~nothing).
    private var jxlWarmJob: Job? = null

    private fun warmJxlThumbnails(media: List<MediaItem>) {
        if (!_settings.value.jxlEnabled) return
        val jxl = media.filter { it.isJxl }
        if (jxl.isEmpty()) return
        jxlWarmJob?.cancel()
        jxlWarmJob = viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val loader = SingletonImageLoader.get(app)
            for (item in jxl) {
                if (!isActive) break

                // Fast check: skip anything whose thumbnail (or anim marker) already exists.
                val id = item.uri.lastPathSegment
                if (id != null) {
                    val thumbFile = java.io.File(java.io.File(app.cacheDir, "jxl_thumbs"), "$id.jpg")
                    val animFile = java.io.File(java.io.File(app.cacheDir, "jxl_previews"), "$id.anim")
                    if (thumbFile.exists() || animFile.exists()) continue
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

    /** Pull-to-refresh: reload media without the full-screen loading state. */
    fun refreshLibrary() {
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true) }
            val start = System.currentTimeMillis()
            val media = repository.loadMedia()
            // Diff against the previous library and rebuild the album grouping off the main
            // thread; all of this is O(n) over every photo and must not block the UI.
            val previous = _state.value.allMedia
            val albums = withContext(Dispatchers.Default) {
                buildAlbums(filteredMedia(media, _settings.value.mediaFilter))
            }
            val changed = withContext(Dispatchers.Default) {
                val oldCounts = previous.groupingBy { it.bucketId }.eachCount()
                val newCounts = media.groupingBy { it.bucketId }.eachCount()
                newCounts.keys
                    .filterTo(HashSet()) { (newCounts[it] ?: 0) > (oldCounts[it] ?: 0) }
                    .also { if (media.size > previous.size) it.add(Album.ALL_ID) }
            }
            val mediaIds = withContext(Dispatchers.Default) { media.mapTo(HashSet()) { it.id } }
            // Keep the indicator visible long enough to read as a deliberate refresh.
            val elapsed = System.currentTimeMillis() - start
            if (elapsed < 700) delay(700 - elapsed)
            _state.update {
                it.copy(
                    isRefreshing = false,
                    allMedia = media,
                    albums = albums,
                    recentlyUpdated = changed,
                    // Drop any marks whose media has since vanished from the library.
                    marked = it.marked.filter { m -> mediaIds.contains(m.id) },
                    kept = it.kept.intersect(mediaIds),
                    favorited = it.favorited.filter { f -> mediaIds.contains(f.id) },
                )
            }
            warmJxlThumbnails(media)
            delay(2000)
            _state.update { it.copy(recentlyUpdated = emptySet()) }
        }
        if (BuildConfig.IS_FULL) loadTrashedItems()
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

    @Volatile
    private var cachedAlbumPresenceSet: Set<Long> = emptySet()

    /** Whether [album] has any media under the current filter. Uses memoized lookup set updated
     *  on background dispatchers to avoid linear main-thread scans over allMedia. */
    fun hasMediaForAlbum(album: Album): Boolean {
        val presence = cachedAlbumPresenceSet
        if (presence.isNotEmpty()) {
            return presence.contains(album.id)
        }
        return _state.value.albums.any { it.id == album.id && it.count > 0 }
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
        val beforeFav = _state.value.favorited
        val (rdx, rdy) = history.lastOrNull()?.dir() ?: (0 to 0)
        val (sentDx, sentDy) = record.dir()
        _state.update { s ->
            var st = s.restoredBy(record, (s.currentIndex - 1).coerceAtLeast(0))
                .copy(
                    lastUndoDx = if (reentry) sentDx else 0, lastUndoDy = if (reentry) sentDy else 0,
                    returnDx = rdx, returnDy = rdy, historyCount = history.size,
                )
            if (record.marked) st = st.copy(trashedTotal = (st.trashedTotal - 1).coerceAtLeast(0))
            st
        }
        // Mirror favourite add/remove to the system gallery (e.g. undoing a swipe-up un-favourites).
        syncFavoriteChange(beforeFav, _state.value.favorited)
        // A left-swipe (marked) sent the photo to the system trash — pull it back out. If it is
        // still sitting in the un-flushed batch this cancels the trash outright, so a quick undo
        // costs nothing and the system is never told anything happened.
        if (record.marked) {
            sessionTrashedIds.remove(record.item.id)
            enqueueMediaOp(OpType.Untrash, listOf(record.item))
        }
    }

    /** Drop the items trashed this Full session out of the cached library and rebuild albums —
     *  done once when leaving the deck, instead of on every swipe. */
    fun endDeckSession() {
        // Leaving the deck: get every queued trash/favourite out to the system now, while the
        // navigation animation covers the (task-behind) system request.
        flushPendingMediaOps()
        if (sessionTrashedIds.isEmpty()) return
        val ids = sessionTrashedIds.toHashSet()
        sessionTrashedIds.clear()
        // Remove from the cached library immediately (cheap) so the next session can't re-show
        // them; rebuild the heavier album groupings off the main thread.
        _state.update { s ->
            s.copy(
                allMedia = s.allMedia.filterNot { ids.contains(it.id) },
                favorited = s.favorited.filterNot { ids.contains(it.id) },
            )
        }
        viewModelScope.launch(Dispatchers.Default) {
            val newAlbums = buildAlbums(filteredMedia(_state.value.allMedia, _settings.value.mediaFilter))
            _state.update { s ->
                s.copy(albums = newAlbums, activeAlbum = s.activeAlbum?.let { a -> newAlbums.find { it.id == a.id } } ?: s.activeAlbum)
            }
            // Refresh the trash list so the home dock's count reflects what we just trashed.
            loadTrashedItems()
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
            emitMediaOp(OpType.Trash, targets, reconcile = true)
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
     * leaves the deck, and when the app is backgrounded (so nothing is lost if the process dies).
     * Safe to call at any time, including when there is nothing queued.
     */
    fun flushPendingMediaOps() {
        batchFlushJob?.cancel()
        batchFlushJob = null
        for ((type, items) in opBatcher.drain()) emitMediaOp(type, items, reconcile = false)
    }

    /** Builds the system request for [items] of the given [type] and emits it for the UI to launch. */
    private fun emitMediaOp(type: OpType, items: List<MediaItem>, reconcile: Boolean = true) {
        if (items.isEmpty()) return
        val sender = runCatching {
            val uris = items.map { it.uri }
            when (type) {
                OpType.Delete -> repository.createDeleteIntentSender(uris)
                OpType.Trash -> repository.createTrashIntentSender(uris, trashed = true)
                OpType.Untrash -> repository.createTrashIntentSender(uris, trashed = false)
                OpType.Favorite -> repository.createFavoriteIntentSender(uris, favorite = true)
                OpType.Unfavorite -> repository.createFavoriteIntentSender(uris, favorite = false)
            }
        }.getOrNull() ?: return
        // Only record the pending batch once the request is actually queued for launch, so the
        // FIFO queue stays aligned one-to-one with the dialogs the user will see.
        if (_mediaOps.tryEmit(sender)) pendingOps.addLast(PendingOp(items.map { it.id }, type, reconcile))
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
            emitMediaOp(type, items)
        }
    }

    /** The user accepted the in-app delete/trash confirmation: run it for real. */
    fun confirmRemoval() {
        val items = pendingRemovalItems
        val type = pendingRemovalType
        pendingRemovalItems = emptyList()
        _confirmRequest.value = null
        emitMediaOp(type, items)
    }

    /** The user dismissed the in-app delete/trash confirmation. */
    fun cancelRemoval() {
        pendingRemovalItems = emptyList()
        _confirmRequest.value = null
    }

    fun onOpCompleted(success: Boolean) {
        // Dequeue this dialog's own batch (FIFO matches the order the dialogs were launched).
        val op = pendingOps.removeFirstOrNull() ?: return
        if (!success || op.ids.isEmpty()) return

        // Favourite ops only flip the system gallery flag; the in-app yellow mark was already
        // applied optimistically, and nothing leaves the library — so there's nothing to reconcile.
        if (op.type == OpType.Favorite || op.type == OpType.Unfavorite) return
        // Optimistic ops (Full's batched trash/untrash) keep their own deck/history state and must
        // NOT have their history pruned or the library rebuilt here. They do move items in or out
        // of the system trash though, so re-read it — that's what the home dock's count shows.
        if (!op.reconcile) {
            if (BuildConfig.IS_FULL && (op.type == OpType.Trash || op.type == OpType.Untrash)) {
                loadTrashedItems()
            }
            return
        }
        val ids = op.ids.toHashSet()
        history.removeAll { ids.contains(it.item.id) }
        viewModelScope.launch {
            // Rebuilding the whole library + album grouping after a delete is O(n); do it off
            // the main thread so the screen the user lands back on doesn't hitch.
            val media = _state.value.allMedia
            val newAll = withContext(Dispatchers.Default) { media.filterNot { ids.contains(it.id) } }
            val newAlbums = withContext(Dispatchers.Default) {
                buildAlbums(filteredMedia(newAll, _settings.value.mediaFilter))
            }
            _state.update { s ->
                val removedBeforeIndex = s.deck.take(s.currentIndex).count { ids.contains(it.id) }
                s.copy(
                    deck = s.deck.filterNot { ids.contains(it.id) },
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

    fun loadTrashedItems() {
        viewModelScope.launch {
            _trashLoading.value = true
            _trashedItems.value = repository.loadTrashed()
            _trashLoading.value = false
        }
    }

    /** Restore photos from the system trash back into the gallery (silent with MANAGE_MEDIA). */
    fun restoreFromSystemTrash(items: List<MediaItem>) {
        if (items.isEmpty()) return
        flushPendingMediaOps()
        val ids = items.mapTo(HashSet()) { it.id }
        _trashedItems.update { list -> list.filterNot { ids.contains(it.id) } }
        trashDirty = true
        emitMediaOp(OpType.Untrash, items, reconcile = false)
    }

    /** Permanently delete photos straight from the system trash (silent with MANAGE_MEDIA). */
    fun deleteFromSystemTrash(items: List<MediaItem>) {
        if (items.isEmpty()) return
        flushPendingMediaOps()
        val ids = items.mapTo(HashSet()) { it.id }
        _trashedItems.update { list -> list.filterNot { ids.contains(it.id) } }
        trashDirty = true
        emitMediaOp(OpType.Delete, items, reconcile = false)
    }

    /** Leaving the trash viewer: if anything changed, refresh the library so restored items reappear. */
    fun onLeaveTrash() {
        if (!trashDirty) return
        trashDirty = false
        refreshLibrary()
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

    fun setMediaFilter(filter: MediaFilter) {
        mutateSettings { it.copy(mediaFilter = filter) }
        viewModelScope.launch {
            val media = _state.value.allMedia
            val newAlbums = withContext(Dispatchers.Default) { buildAlbums(filteredMedia(media, filter)) }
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

    /**
     * [updatePresence] false builds a throwaway view of the albums (see [albumsExcludingSorted])
     * without disturbing the memoized "does this album have anything in it" lookup, which must
     * keep describing the real library.
     */
    private fun buildAlbums(media: List<MediaItem>, updatePresence: Boolean = true): List<Album> {
        if (media.isEmpty()) {
            if (updatePresence) cachedAlbumPresenceSet = emptySet()
            return emptyList()
        }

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

        val result = buildList {
            add(all)
            addAll(camera)
            addAll(screenshots)
            addAll(others)
        }
        if (updatePresence) {
            cachedAlbumPresenceSet = result.filter { it.count > 0 }.mapTo(HashSet()) { it.id }
        }
        return result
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

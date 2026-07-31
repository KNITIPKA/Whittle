package com.whittle.photos.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.graphics.Bitmap
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.bitmapConfig
import coil3.size.Size
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import com.whittle.photos.R
import com.whittle.photos.WhittleViewModel
import com.whittle.photos.data.Album
import com.whittle.photos.data.MediaFilter
import com.whittle.photos.data.MediaItem
import com.whittle.photos.data.SortOrder
import com.whittle.photos.theme.DeleteRed
import com.whittle.photos.theme.FavoriteGold
import com.whittle.photos.theme.KeepGreen
import com.whittle.photos.theme.Motion
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Everything the album grid needs, all computed together on a background dispatcher. */
@Immutable
internal class AlbumGridData(
    val items: List<MediaItem>,
    val grouped: List<Pair<String, List<MediaItem>>>,
    val scrubber: ScrubberIndex,
) {
    companion object {
        val Empty = AlbumGridData(emptyList(), emptyList(), ScrubberIndex.Empty)
    }
}

/**
 * Maps a position on the date scrubber to the date label to show.
 *
 * Stores one label per date group plus that group's flat grid index, and binary-searches. The
 * previous version materialised a `List<String>` with **one entry per grid slot** — for a
 * 20 000-photo album that is a 20 000-element list of string references, rebuilt on the main
 * thread every time the grouping changed. Same answers, a few hundred entries, and it is built on
 * a background dispatcher with the rest of the grid data.
 */
@Immutable
internal class ScrubberIndex(
    /** Flat grid index of each group's header item, ascending. */
    private val groupStarts: IntArray,
    private val groupLabels: List<String>,
    /** Total grid slots: one header plus its photos, per group. */
    val totalSlots: Int,
) {
    /**
     * How many grid rows the content occupies at [columns] columns: one row per date header, plus
     * however many rows that group's photos wrap onto.
     *
     * The scrollbar needs this because a grid scrolls in rows, not items. Positioning the thumb by
     * item index treats a row of three photos as three steps and a full-width date header as one,
     * so the thumb lurches at every header and quantises in big jumps — worst in a small album,
     * where one item is a large slice of the whole list.
     */
    fun totalRows(columns: Int): Int {
        if (groupStarts.isEmpty()) return 0
        val c = columns.coerceAtLeast(1)
        var rows = 0
        for (i in groupStarts.indices) {
            val start = groupStarts[i]
            val end = if (i + 1 < groupStarts.size) groupStarts[i + 1] else totalSlots
            val photos = (end - start - 1).coerceAtLeast(0)   // the -1 drops the header slot
            rows += 1 + (photos + c - 1) / c
        }
        return rows
    }

    /** The label for the group containing grid slot [slot]. */
    fun labelAt(slot: Int): String {
        if (groupLabels.isEmpty()) return ""
        // Greatest group start <= slot.
        var lo = 0
        var hi = groupStarts.size - 1
        var found = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (groupStarts[mid] <= slot) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return groupLabels[found]
    }

    companion object {
        val Empty = ScrubberIndex(IntArray(0), emptyList(), 0)

        fun of(grouped: List<Pair<String, List<MediaItem>>>): ScrubberIndex {
            if (grouped.isEmpty()) return Empty
            val starts = IntArray(grouped.size)
            val labels = ArrayList<String>(grouped.size)
            var slot = 0
            for ((i, group) in grouped.withIndex()) {
                starts[i] = slot
                labels += fullDate(group.second.first().dateSeconds)
                // The grid lays out one header item followed by the group's photos.
                slot += 1 + group.second.size
            }
            return ScrubberIndex(starts, labels, slot)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AlbumScreen(
    viewModel: WhittleViewModel,
    album: Album,
    onBack: () -> Unit,
    onStartSorting: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sortOrder = settings.sortOrder
    val showSizes = settings.showSizes
    val showIndicators = settings.showIndicators

    var sortMenuOpen by remember { mutableStateOf(false) }
    // Compose out to two screenfuls beyond the viewport in each direction instead of the default
    // ~one item. Tiles (and so their image requests) are therefore created well before they scroll
    // into view, which is what stops the grid arriving as a wave of grey placeholders behind the
    // finger. This single line is the largest scroll-smoothness win available here, and it is
    // exactly what ReFra does on every one of its grids.
    val cacheWindow = remember { LazyLayoutCacheWindow(ahead = 220.dp, behind = 120.dp) }
    val gridState = rememberLazyGridState(cacheWindow = cacheWindow)
    val context = LocalContext.current
    val selectionMode = ui.selectionActive
    val manualSelectionMode = ui.manualSelectionActive
    val isSelectionActive = selectionMode || manualSelectionMode
    val indicatorsVisible = showIndicators || isSelectionActive

    // While selecting, the system back gesture clears the selection rather than leaving.
    BackHandler(enabled = isSelectionActive) {
        viewModel.clearSelection()
    }

    // Jump back to the top when the sort order changes (but not on return-navigation).
    var prevSort by rememberSaveable { mutableStateOf(sortOrder) }
    LaunchedEffect(sortOrder) {
        if (sortOrder != prevSort) {
            gridState.scrollToItem(0)
            prevSort = sortOrder
        }
    }

    val items = remember(album.id, ui.allMedia, settings.mediaFilter) { viewModel.mediaForAlbum(album) }

    val favoritesEnabled by viewModel.favoritesEnabled.collectAsStateWithLifecycle()
    val markedIds = remember(ui.marked) { ui.marked.mapTo(HashSet()) { it.id } }
    // With the favourite feature off, treat nothing as favourited so no yellow stars show and
    // favourites don't count toward "sorted".
    val favoritedIds: Set<Long> = remember(ui.favorited, favoritesEnabled) {
        if (favoritesEnabled) ui.favorited.mapTo(HashSet()) { it.id } else emptySet()
    }
    val keptIds = ui.kept
    val selectedIds = ui.selectedIds

    val selectedInAlbumCount = remember(items, selectedIds) { items.count { selectedIds.contains(it.id) } }
    val reviewedInAlbumCount = remember(items, markedIds, favoritedIds, keptIds) {
        items.count { markedIds.contains(it.id) || favoritedIds.contains(it.id) || keptIds.contains(it.id) }
    }

    // The eye. Open: everything is shown, sorted photos marked with their colour. Closed: sorted
    // photos leave the grid entirely, so what remains is exactly what still needs a decision.
    //
    // Deliberately depends on the eye alone and not on selection mode: tying it to selection too
    // would make every sorted photo reappear the moment you long-press, reflowing the grid out
    // from under your finger mid-gesture.
    val hideSorted = !showIndicators
    val filteredItems = remember(items, hideSorted, markedIds, favoritedIds, keptIds) {
        if (hideSorted) {
            items.filter { item ->
                !markedIds.contains(item.id) &&
                        !keptIds.contains(item.id) &&
                        !favoritedIds.contains(item.id)
            }
        } else {
            items
        }
    }

    val todayLabel = stringResource(R.string.date_today)
    val yesterdayLabel = stringResource(R.string.date_yesterday)

    // Move heavy filtering, sorting, grouping AND the scrubber index off the main thread so the UI
    // stays responsive even for huge albums.
    val processedData by androidx.compose.runtime.produceState(
        initialValue = AlbumGridData.Empty,
        filteredItems, sortOrder, todayLabel, yesterdayLabel
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val sorted = sortMedia(filteredItems, sortOrder)
            val grouped = if (sortOrder == SortOrder.LargestFirst) {
                emptyList()
            } else {
                groupByDate(sorted, todayLabel, yesterdayLabel)
            }
            AlbumGridData(sorted, grouped, ScrubberIndex.of(grouped))
        }
    }
    val sorted = processedData.items
    val grouped = processedData.grouped
    val scrubber = processedData.scrubber

    // Item animations while the grid is being flung are pure cost: nobody can see a 300 ms
    // cross-fade on a tile that is already gone, and running one per cell competes with decoding
    // for the frame. Fade-in is off entirely (a thumbnail should appear the moment it is ready —
    // that reads as faster), and fade-out is suppressed for as long as the grid is moving.
    val isScrolling by remember { derivedStateOf { gridState.isScrollInProgress } }
    val thumbFadeOutSpec = if (isScrolling) null else remember { spring<Float>() }

    // One request size for the whole grid rather than a `remember` per tile.
    val density = LocalDensity.current.density
    val thumbPx = remember(density) { (120 * density).toInt().coerceIn(360, 1080) }

    fun startFrom(item: MediaItem?) {
        viewModel.startSession(album, sorted, item)
        onStartSorting()
    }
    fun onThumbClick(item: MediaItem) {
        if (isSelectionActive) viewModel.toggleSelect(item) else startFrom(item)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { if (isSelectionActive) viewModel.clearSelection() else onBack() }) {
                        Icon(
                            imageVector = if (isSelectionActive) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(if (isSelectionActive) R.string.cd_exit_selection else R.string.action_back),
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = when {
                                isSelectionActive -> stringResource(R.string.album_selected, selectedInAlbumCount)
                                album.isAll -> stringResource(R.string.album_all_media)
                                else -> album.name
                            },
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isSelectionActive && reviewedInAlbumCount > 0) {
                            Text(
                                text = "${stringResource(R.string.stat_reviewed)}: $reviewedInAlbumCount",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { sortMenuOpen = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.action_sort))
                        }
                        DropdownMenu(
                            expanded = sortMenuOpen,
                            onDismissRequest = { sortMenuOpen = false },
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            SortOrder.entries.forEach { order ->
                                AppMenuItem(
                                    text = sortLabel(order),
                                    icon = sortIcon(order),
                                    selected = order == sortOrder,
                                ) {
                                    viewModel.setSortOrder(order)
                                    sortMenuOpen = false
                                }
                            }

                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 4.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )

                            // Перемикач відображення ваги (розміру) файлу
                            AppMenuItem(
                                text = stringResource(R.string.menu_show_sizes),
                                icon = Icons.Filled.Straighten,
                                selected = showSizes,
                            ) {
                                viewModel.setShowSizes(!showSizes)
                                sortMenuOpen = false
                            }
                        }
                    }

                    // The eye: closed hides everything already sorted, leaving only what's left to do.
                    IconButton(onClick = { viewModel.setShowIndicators(!showIndicators) }) {
                        Icon(
                            imageVector = if (indicatorsVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                            contentDescription = stringResource(
                                if (showIndicators) R.string.cd_hide_sorted else R.string.cd_show_sorted,
                            ),
                            tint = if (indicatorsVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    IconButton(
                        onClick = {
                            if (isSelectionActive) viewModel.clearSelection()
                            else viewModel.toggleManualSelection()
                        },
                        colors = if (isSelectionActive) IconButtonDefaults.filledTonalIconButtonColors() else IconButtonDefaults.iconButtonColors()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DoneAll,
                            contentDescription = stringResource(R.string.action_select_all)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        if (sorted.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(innerPadding), Alignment.Center) {
                Text(
                    stringResource(R.string.album_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 116.dp),
                    contentPadding = PaddingValues(
                        start = 3.dp,
                        end = 3.dp,
                        top = innerPadding.calculateTopPadding() + 3.dp,
                        bottom = innerPadding.calculateBottomPadding() + DockContentHeight + 8.dp,
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // animateItem(): when the list reflows (sort change, "only unsorted",
                    // restores/deletes), tiles glide to their new spot instead of teleporting.
                    if (grouped.isEmpty()) {
                        items(sorted, key = { it.id }, contentType = { "photo" }) { item ->
                            val onClick = remember(item) { { onThumbClick(item) } }
                            val onSelect = remember(item) { { viewModel.toggleSelect(item) } }
                            val onClearStatus = remember(item) { { viewModel.clearStatus(item) } }
                            val onOpenWith = remember(item) { { openWith(context, item) } }
                            val onTrash = remember(item) { { viewModel.trashItem(item) } }
                            val onDelete = remember(item) { { viewModel.deleteItem(item) } }
                            MediaThumb(
                                item = item,
                                marked = markedIds.contains(item.id),
                                kept = keptIds.contains(item.id),
                                favorited = favoritedIds.contains(item.id),
                                selected = selectedIds.contains(item.id),
                                selectionMode = isSelectionActive,
                                showSize = showSizes,
                                showIndicators = indicatorsVisible,
                                thumbPx = thumbPx,
                                onClick = onClick,
                                onSelect = onSelect,
                                onClearStatus = onClearStatus,
                                onOpenWith = onOpenWith,
                                onTrash = onTrash,
                                onDelete = onDelete,
                                modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = thumbFadeOutSpec),
                            )
                        }
                    } else {
                        grouped.forEach { (label, groupItems) ->
                            val groupKey = "header_${label}_${groupItems.firstOrNull()?.id ?: 0L}"
                            item(span = { GridItemSpan(maxLineSpan) }, key = groupKey, contentType = "header") {
                                val allSelected = remember(groupItems, selectedIds) {
                                    groupItems.all { selectedIds.contains(it.id) }
                                }
                                DateHeader(
                                    label = label,
                                    allSelected = allSelected,
                                    onToggle = {
                                        if (!isSelectionActive) viewModel.toggleManualSelection()
                                        viewModel.toggleSelectAll(groupItems)
                                    },
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = thumbFadeOutSpec),
                                )
                            }
                            items(groupItems, key = { it.id }, contentType = { "photo" }) { item ->
                                val onClick = remember(item) { { onThumbClick(item) } }
                                val onSelect = remember(item) { { viewModel.toggleSelect(item) } }
                                val onClearStatus = remember(item) { { viewModel.clearStatus(item) } }
                                val onOpenWith = remember(item) { { openWith(context, item) } }
                                val onTrash = remember(item) { { viewModel.trashItem(item) } }
                                val onDelete = remember(item) { { viewModel.deleteItem(item) } }
                                MediaThumb(
                                    item = item,
                                    marked = markedIds.contains(item.id),
                                    kept = keptIds.contains(item.id),
                                    favorited = favoritedIds.contains(item.id),
                                    selected = selectedIds.contains(item.id),
                                    selectionMode = isSelectionActive,
                                    showSize = showSizes,
                                    showIndicators = indicatorsVisible,
                                    thumbPx = thumbPx,
                                    onClick = onClick,
                                    onSelect = onSelect,
                                    onClearStatus = onClearStatus,
                                    onOpenWith = onOpenWith,
                                    onTrash = onTrash,
                                    onDelete = onDelete,
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = thumbFadeOutSpec),
                                )
                            }
                        }
                    }
                }
                if (scrubber.totalSlots >= 30) {
                    DateFastScroller(
                        state = gridState,
                        scrubber = scrubber,
                        topInset = innerPadding.calculateTopPadding() + 3.dp,
                        bottomInset = innerPadding.calculateBottomPadding() + DockContentHeight + 8.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.DateFastScroller(
    state: LazyGridState,
    scrubber: ScrubberIndex,
    topInset: Dp,
    bottomInset: Dp,
) {
    val haptics = rememberAppHaptics()
    val density = LocalDensity.current
    val total = scrubber.totalSlots

    val handleHeight = 56.dp
    val handleHeightPx = with(density) { handleHeight.toPx() }
    val topPx = with(density) { topInset.toPx() }
    val bottomPx = with(density) { bottomInset.toPx() }

    var dragging by remember { mutableStateOf(false) }
    var rootHeightPx by remember { mutableFloatStateOf(0f) }
    var thumbTopPx by remember { mutableFloatStateOf(0f) }
    // The item index the scrubber last jumped to, so a drag only issues a scroll when it
    // actually crosses into a new item instead of on every pixel of finger movement.
    var lastRequestedIndex by remember { mutableStateOf(-1) }

    val trackPx = (rootHeightPx - topPx - bottomPx).coerceAtLeast(1f)
    val maxTravel = (trackPx - handleHeightPx).coerceAtLeast(1f)

    /**
     * Where the thumb sits, 0..1, measured in grid ROWS over the actually-scrollable range.
     *
     * Two things were wrong before. It counted in item indices, so a row of photos advanced the
     * thumb three times as fast as a date header and the motion visibly stuttered at every header.
     * And it divided by the total item count rather than by how far the grid can actually scroll,
     * so in a short album — where the content is only a screen or two long — the thumb raced the
     * full height of the track and snapped between a handful of positions.
     */
    val scrollFraction by remember(scrubber) {
        derivedStateOf {
            val info = state.layoutInfo
            val visible = info.visibleItemsInfo
            val viewportHeight = info.viewportSize.height
            if (visible.isEmpty() || viewportHeight <= 0) return@derivedStateOf 0f

            // Columns, and the height of one photo row, read off the laid-out items. A full-width
            // date header always reports column 0, so it can't skew the count.
            val columns = (visible.maxOfOrNull { it.column } ?: 0) + 1
            val rowHeight = visible
                .firstOrNull { it.size.width < info.viewportSize.width }
                ?.size?.height?.toFloat()
                ?: visible.first().size.height.toFloat()
            if (rowHeight <= 0f) return@derivedStateOf 0f

            val totalRows = scrubber.totalRows(columns)
            // How many rows fit on screen — from the viewport, not from the visible-item count,
            // which flickers by one as a partial row enters or leaves and would jitter the thumb.
            val viewportRows = viewportHeight / rowHeight
            val scrollableRows = (totalRows - viewportRows)
            if (scrollableRows <= 0f) return@derivedStateOf 0f

            val first = visible.first()
            val withinRow = state.firstVisibleItemScrollOffset / first.size.height.toFloat()
            ((first.row + withinRow) / scrollableRows).coerceIn(0f, 1f)
        }
    }
    val fractionProvider = remember {
        {
            val currentMaxTravel = (rootHeightPx - topPx - bottomPx - handleHeightPx).coerceAtLeast(1f)
            (if (dragging) thumbTopPx / currentMaxTravel else scrollFraction).coerceIn(0f, 1f)
        }
    }
    var lastMonth by remember { mutableStateOf("") }

    val active = dragging || state.isScrollInProgress
    val handleAlpha by animateFloatAsState(if (active) 1f else 0.5f, tween(220), label = "handleAlpha")

    Box(
        modifier = Modifier
            .matchParentSize()
            .onSizeChanged { rootHeightPx = it.height.toFloat().coerceAtLeast(1f) },
    ) {
        // The date bubble springs in when the scrub starts and fades out on release.
        AnimatedVisibility(
            visible = dragging,
            enter = fadeIn(tween(Motion.Faster)) + scaleIn(Motion.expressive(), initialScale = 0.85f),
            exit = fadeOut(tween(Motion.Faster)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset {
                    val y = (topPx + fractionProvider() * maxTravel + handleHeightPx / 2 - 22.dp.toPx()).coerceAtLeast(0f)
                    IntOffset((-64).dp.toPx().roundToInt(), y.roundToInt())
                },
        ) {
            val index = (fractionProvider() * (total - 1)).toInt().coerceIn(0, total - 1)
            val label = scrubber.labelAt(index)
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 6.dp,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset {
                    val y = topPx + fractionProvider() * maxTravel
                    IntOffset(0, y.roundToInt())
                }
                .width(48.dp)
                .height(handleHeight)
                .pointerInput(total) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragging = true
                            lastRequestedIndex = -1
                            val mt = (rootHeightPx - topPx - bottomPx - handleHeightPx).coerceAtLeast(1f)
                            thumbTopPx = scrollFraction * mt
                            val f = thumbTopPx / mt
                            val target = (f * (total - 1)).toInt().coerceIn(0, total - 1)
                            lastMonth = scrubber.labelAt(target).substringAfter(' ')
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val mt = (rootHeightPx - topPx - bottomPx - handleHeightPx).coerceAtLeast(1f)
                            thumbTopPx = (thumbTopPx + dragAmount).coerceIn(0f, mt)
                            val f = thumbTopPx / mt
                            val target = (f * (total - 1)).toInt().coerceIn(0, total - 1)
                            // Jump synchronously (no coroutine round-trip), and only when the
                            // target item actually changed — keeps a fast scrub perfectly
                            // in step with the finger without queueing redundant scrolls.
                            if (target != lastRequestedIndex) {
                                lastRequestedIndex = target
                                state.requestScrollToItem(target)
                                val currentMonth = scrubber.labelAt(target).substringAfter(' ')
                                if (currentMonth.isNotEmpty() && currentMonth != lastMonth) {
                                    haptics.tick()
                                    lastMonth = currentMonth
                                }
                            }
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    )
                },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 3.dp,
                modifier = Modifier
                    .graphicsLayer { alpha = handleAlpha }
                    .height(handleHeight)
                    .width(24.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.UnfoldMore, contentDescription = stringResource(R.string.cd_scroll_by_date), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
internal fun DateHeader(label: String, allSelected: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = 12.dp, end = 4.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onToggle) {
            val color = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .border(2.dp, color, CircleShape)
                    .then(if (allSelected) Modifier.background(color, CircleShape) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                if (allSelected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaThumb(
    item: MediaItem,
    marked: Boolean,
    kept: Boolean,
    favorited: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    showSize: Boolean,
    showIndicators: Boolean,
    /** Request size for the thumbnail, computed once at grid scope rather than per tile. */
    thumbPx: Int,
    onClick: () -> Unit,
    onSelect: () -> Unit,
    onClearStatus: () -> Unit,
    onOpenWith: () -> Unit,
    onTrash: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    var menuOpen by remember { mutableStateOf(false) }
    val hasStatus = marked || kept || favorited

    // Both of these used to be unconditional `animateFloatAsState` calls, i.e. two running
    // animations and two snapshot observers for EVERY tile on screen, continuously created and
    // torn down as cells recycle during a fling — for values that are constant unless you are
    // actually selecting something or toggling the indicator eye. Now the animation only exists
    // when it has something to animate; otherwise these are plain constants and the tile is a
    // pure, cheap reader. (Same shape as ReFra's MediaImage.)
    val selectionScale = if (selectionMode) {
        animateFloatAsState(
            targetValue = if (selected) 0.85f else 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
            label = "selectionScale",
        ).value
    } else {
        1f
    }
    // The dim over sorted photos fades in/out (e.g. toggling the eye) instead of snapping.
    val dimTarget = if (hasStatus && showIndicators) 0.38f else 1f
    val dimAlpha = if (hasStatus) {
        animateFloatAsState(
            targetValue = dimTarget,
            animationSpec = tween(Motion.Fast, easing = Motion.Standard),
            label = "thumbDim",
        ).value
    } else {
        1f
    }

    Box(
        modifier = modifier
            .padding(3.dp)
            .aspectRatio(1f),
    ) {
        // Контейнер, що анімує масштаб та обрізає краї
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = selectionScale
                    scaleY = selectionScale
                    this.shape = shape
                    clip = true
                    alpha = dimAlpha
                }
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        if (!selectionMode) onSelect() else menuOpen = true
                    }
                )
        ) {
            if (item.isJxlFile && !LocalJxlEnabled.current) {
                // JPEG XL switched off: a static ".JXL" stub, and no image request at all —
                // scrolling over these tiles costs nothing.
                JxlDisabledStub(showHint = false, modifier = Modifier.fillMaxSize())
            } else {
                // Pulses until the thumbnail arrives, so a pending tile reads as "loading",
                // not as a broken grey photo (JXL thumbs can take a while on first decode).
                var thumbLoaded by remember { mutableStateOf(false) }
                LoadingPulse(visible = !thumbLoaded, modifier = Modifier.matchParentSize())
                val context = LocalContext.current
                val request = remember(item.uri, thumbPx) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .size(Size(thumbPx, thumbPx))
                        .bitmapConfig(Bitmap.Config.RGB_565)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        thumbLoaded = state is AsyncImagePainter.State.Success || state is AsyncImagePainter.State.Error
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            val markColor = when {
                marked -> DeleteRed
                kept -> KeepGreen
                favorited -> FavoriteGold
                else -> null
            }

            // Малювання рамок, затемнень та іконок статусу по центру.
            // The whole overlay fades with the eye toggle instead of blinking on/off.
            if (markColor != null) {
                AnimatedVisibility(
                    visible = showIndicators,
                    modifier = Modifier.matchParentSize(),
                    enter = fadeIn(tween(Motion.Fast, easing = Motion.Standard)),
                    exit = fadeOut(tween(Motion.Fast, easing = Motion.Standard)),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        val scrim = if (marked) markColor.copy(alpha = 0.34f) else Color.Black.copy(alpha = 0.34f)
                        Box(Modifier.fillMaxSize().background(scrim))
                        Box(Modifier.fillMaxSize().border(3.dp, markColor, shape))

                        val centerIcon = when {
                            marked -> Icons.Filled.Delete
                            kept -> Icons.Filled.Check
                            favorited -> Icons.Filled.Star
                            else -> null
                        }
                        val centerIconTint = when {
                            marked -> Color.White.copy(alpha = 0.60f)
                            kept -> Color.White
                            favorited -> FavoriteGold
                            else -> Color.Transparent
                        }

                        if (centerIcon != null) {
                            Icon(
                                imageVector = centerIcon,
                                contentDescription = null,
                                tint = centerIconTint,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(40.dp)
                            )
                        }
                    }
                }
            }

            // One combined pill (duration · size) — the two separate corner badges used to
            // overlap each other on long values like "1:38:51" + "3.4 GB".
            ThumbInfoBadge(item = item, showSize = showSize)
        }

        AnimatedSelectionDot(visible = selectionMode, selected = selected, modifier = Modifier.align(Alignment.TopStart))

        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            shape = RoundedCornerShape(20.dp),
        ) {
            if (selected) {
                ThumbMenuItem(R.string.action_clear, Icons.Filled.Close) {
                    onSelect()
                    menuOpen = false
                }
            } else if (hasStatus) {
                ThumbMenuItem(R.string.action_clear, Icons.Filled.Restore) {
                    onClearStatus()
                    menuOpen = false
                }
            } else {
                ThumbMenuItem(R.string.menu_select, Icons.Filled.Check) {
                    onSelect()
                    menuOpen = false
                }
            }
            ThumbMenuItem(R.string.menu_open_with, Icons.AutoMirrored.Filled.OpenInNew) { onOpenWith(); menuOpen = false }
            ThumbMenuItem(R.string.dock_trash, Icons.Filled.Delete) { onTrash(); menuOpen = false }
            ThumbMenuItem(R.string.dock_delete, Icons.Filled.DeleteForever) { onDelete(); menuOpen = false }
        }
    }
}

/**
 * The single bottom-left info chip on a grid thumbnail. A video shows its duration; when
 * [showSize] is on the file size sits on a SECOND line beneath it. Stacking rather than joining
 * them on one line keeps "1:38:51" and "3.4 GB" both fully readable on a narrow tile — the old
 * side-by-side pills overlapped, and a single joined pill ran off the edge. No play glyph: the
 * m:ss duration format already reads as a video, and the triangle looked clunky.
 */
@Composable
internal fun BoxScope.ThumbInfoBadge(item: MediaItem, showSize: Boolean) {
    val hasDuration = item.isVideo
    val hasSize = showSize
    if (!hasDuration && !hasSize) return
    // A rounded rectangle when it's two lines; a full pill when it's a single short line.
    val shape = if (hasDuration && hasSize) RoundedCornerShape(9.dp) else RoundedCornerShape(50)
    Column(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(6.dp)
            .background(Color.Black.copy(alpha = 0.55f), shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        if (hasDuration) {
            Text(
                text = formatDuration(item.durationMs),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
            )
        }
        if (hasSize) {
            Text(
                text = formatSize(item.sizeBytes),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = if (hasDuration) 0.82f else 1f),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun BoxScope.CornerBadge(alignment: Alignment, color: Color, icon: ImageVector) {
    Box(
        modifier = Modifier
            .align(alignment)
            .padding(6.dp)
            .size(22.dp)
            .background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
    }
}

/** [SelectionDot] that pops in with a small spring when selection mode starts and fades away
 *  when it ends, shared by every thumbnail/card so the whole app enters selection in one motion. */
@Composable
internal fun AnimatedSelectionDot(visible: Boolean, selected: Boolean, modifier: Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(Motion.Faster)) + scaleIn(Motion.expressive(), initialScale = 0.6f),
        exit = fadeOut(tween(Motion.Faster)) + scaleOut(tween(Motion.Faster), targetScale = 0.6f),
    ) {
        SelectionDot(selected = selected, modifier = Modifier)
    }
}

@Composable
internal fun SelectionDot(selected: Boolean, modifier: Modifier) {
    Box(
        modifier = modifier
            .padding(6.dp)
            .size(24.dp)
            .background(
                if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.30f),
                CircleShape,
            )
            .border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
private fun ThumbMenuItem(@StringRes labelRes: Int, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
    )
}

private fun openWith(context: Context, item: MediaItem) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(item.uri, if (item.isVideo) "video/*" else "image/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
        .onFailure { Toast.makeText(context, context.getString(R.string.toast_no_app), Toast.LENGTH_SHORT).show() }
}

internal fun sortMedia(items: List<MediaItem>, order: SortOrder): List<MediaItem> = when (order) {
    SortOrder.NewestFirst -> items.sortedByDescending { it.dateSeconds }
    SortOrder.OldestFirst -> items.sortedBy { it.dateSeconds }
    SortOrder.LargestFirst -> items.sortedByDescending { it.sizeBytes }
}

internal fun filterMedia(items: List<MediaItem>, filter: MediaFilter): List<MediaItem> = when (filter) {
    MediaFilter.All -> items
    MediaFilter.PhotosOnly -> items.filter { !it.isVideo }
    MediaFilter.VideosOnly -> items.filter { it.isVideo }
}

@Composable
internal fun sortLabel(order: SortOrder): String = stringResource(
    when (order) {
        SortOrder.NewestFirst -> R.string.sort_newest
        SortOrder.OldestFirst -> R.string.sort_oldest
        SortOrder.LargestFirst -> R.string.sort_largest
    },
)

/** One icon per sort order, shared by every sort menu so they read identically. */
internal fun sortIcon(order: SortOrder): ImageVector = when (order) {
    SortOrder.NewestFirst -> Icons.Filled.Update
    SortOrder.OldestFirst -> Icons.Filled.History
    SortOrder.LargestFirst -> Icons.Filled.Storage
}

private fun fullDate(epochSeconds: Long): String =
    Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()))

internal fun groupByDate(
    items: List<MediaItem>,
    todayLabel: String,
    yesterdayLabel: String,
): List<Pair<String, List<MediaItem>>> {
    val zone = ZoneId.systemDefault()
    val sameYear = DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())
    val full = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())
    val map = LinkedHashMap<LocalDate, MutableList<MediaItem>>()
    for (item in items) {
        val date = Instant.ofEpochSecond(item.dateSeconds).atZone(zone).toLocalDate()
        map.getOrPut(date) { ArrayList() }.add(item)
    }
    val today = LocalDate.now()
    return map.map { (date, group) ->
        val label = when (date) {
            today -> todayLabel
            today.minusDays(1) -> yesterdayLabel
            else -> (if (date.year == today.year) sameYear else full).format(date)
        }
        label to group
    }
}

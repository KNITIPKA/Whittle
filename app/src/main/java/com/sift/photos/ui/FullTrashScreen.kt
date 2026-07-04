package com.sift.photos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.sift.photos.R
import com.sift.photos.SiftViewModel
import com.sift.photos.TrashSort
import com.sift.photos.data.MediaItem
import com.sift.photos.theme.Motion

/**
 * Whittle Full's "bin": a live view of the SYSTEM gallery trash (items the user swiped left).
 * Mirrors the old in-app bin — counts, total size, sort, multi-select, tap-to-open — and feeds
 * its Restore / Empty actions to the shared floating dock (which morphs into a Restore | Delete
 * pair). Every action drives the real system trash (silent with MANAGE_MEDIA).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullTrashScreen(
    viewModel: SiftViewModel,
    trash: TrashActions,
    onBack: () -> Unit,
    onOpenItem: (MediaItem) -> Unit,
) {
    val items by viewModel.trashedItems.collectAsStateWithLifecycle()
    val loading by viewModel.trashLoading.collectAsStateWithLifecycle()
    // Sort lives in the ViewModel: default "recently deleted" (system expiry stamp, set at the
    // moment of deletion), and it survives opening the full-screen viewer and coming back.
    val sort by viewModel.trashSort.collectAsStateWithLifecycle()
    var sortMenuOpen by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    var confirmDelete by remember { mutableStateOf<List<MediaItem>?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()

    LaunchedEffect(Unit) { viewModel.loadTrashedItems() }

    // Picking a new sort jumps back to the top, so e.g. "largest first" actually shows the
    // biggest files rather than leaving you scrolled halfway down the previous order.
    LaunchedEffect(sort) { gridState.animateScrollToItem(0) }

    val displayed = remember(items, sort) { sortTrash(items, sort) }
    // The by-date sorts browse like an album: sections with date headers. The other two stay flat.
    val todayLabel = stringResource(R.string.date_today)
    val yesterdayLabel = stringResource(R.string.date_yesterday)
    val grouped = remember(displayed, sort, todayLabel, yesterdayLabel) {
        if (sort == TrashSort.NewestFirst || sort == TrashSort.OldestFirst) {
            groupByDate(displayed, todayLabel, yesterdayLabel)
        } else {
            emptyList()
        }
    }
    // Summary stats: recompute only when the list itself changes (not on selection toggles).
    val photoCount = remember(items) { items.count { !it.isVideo } }
    val videoCount = remember(items) { items.count { it.isVideo } }
    val totalBytes = remember(items) { items.sumOf { it.sizeBytes } }
    // Drop ids that are no longer present (restored/deleted) from the selection.
    val selected = remember(selectedIds, items) {
        val present = items.mapTo(HashSet()) { it.id }
        selectedIds.filterTo(HashSet()) { present.contains(it) }
    }
    val selectionActive = selected.isNotEmpty()

    // Feed the floating dock: Restore all / Empty trash, or Restore N / Delete N while selecting.
    val restoreLabel = if (selectionActive) stringResource(R.string.full_trash_restore_n, selected.size) else stringResource(R.string.full_trash_restore_all)
    val deleteLabel = if (selectionActive) stringResource(R.string.full_trash_delete_n, selected.size) else stringResource(R.string.full_trash_empty)
    SideEffect {
        trash.leftLabel = restoreLabel
        trash.rightLabel = deleteLabel
        trash.onLeft = {
            if (selectionActive) {
                viewModel.restoreFromSystemTrash(items.filter { selected.contains(it.id) })
                selectedIds = emptySet()
            } else {
                // Restoring the whole trash is a big action — confirm first.
                confirmRestore = true
            }
        }
        trash.onRight = {
            confirmDelete = if (selectionActive) items.filter { selected.contains(it.id) } else items
        }
    }

    BackHandler(enabled = selectionActive) { selectedIds = emptySet() }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { if (selectionActive) selectedIds = emptySet() else onBack() }) {
                        Icon(
                            if (selectionActive) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                title = {
                    Text(
                        text = if (selectionActive) stringResource(R.string.album_selected, selected.size) else stringResource(R.string.full_trash_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    if (items.isNotEmpty() && !selectionActive) {
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.action_sort))
                            }
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                                shape = RoundedCornerShape(20.dp),
                            ) {
                                AppMenuItem(
                                    text = stringResource(R.string.trash_sort_recent),
                                    icon = Icons.Filled.AutoDelete,
                                    selected = sort == TrashSort.RecentlyDeleted,
                                ) { viewModel.setTrashSort(TrashSort.RecentlyDeleted); sortMenuOpen = false }
                                AppMenuItem(
                                    text = stringResource(R.string.sort_newest),
                                    icon = Icons.Filled.Update,
                                    selected = sort == TrashSort.NewestFirst,
                                ) { viewModel.setTrashSort(TrashSort.NewestFirst); sortMenuOpen = false }
                                AppMenuItem(
                                    text = stringResource(R.string.sort_oldest),
                                    icon = Icons.Filled.History,
                                    selected = sort == TrashSort.OldestFirst,
                                ) { viewModel.setTrashSort(TrashSort.OldestFirst); sortMenuOpen = false }
                                AppMenuItem(
                                    text = stringResource(R.string.sort_largest),
                                    icon = Icons.Filled.Storage,
                                    selected = sort == TrashSort.LargestFirst,
                                ) { viewModel.setTrashSort(TrashSort.LargestFirst); sortMenuOpen = false }
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
            // Loading → grid → empty all cross-dissolve instead of snapping.
            val phase = when {
                loading && items.isEmpty() -> TrashPhase.Loading
                items.isEmpty() -> TrashPhase.Empty
                else -> TrashPhase.Content
            }
            Crossfade(
                targetState = phase,
                animationSpec = tween(Motion.Fast, easing = Motion.Standard),
                label = "trashPhase",
            ) { p ->
            when (p) {
                TrashPhase.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                TrashPhase.Empty -> EmptyTrash()
                TrashPhase.Content -> Column(Modifier.fillMaxSize()) {
                    // While selecting, the summary reports the selection; otherwise the whole trash.
                    val summaryItems = if (selectionActive) items.filter { selected.contains(it.id) } else items
                    TrashSummary(
                        count = if (selectionActive) summaryItems.size else items.size,
                        photos = if (selectionActive) summaryItems.count { !it.isVideo } else photoCount,
                        videos = if (selectionActive) summaryItems.count { it.isVideo } else videoCount,
                        sizeLabel = formatSize(if (selectionActive) summaryItems.sumOf { it.sizeBytes } else totalBytes),
                    )
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 108.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp + DockContentHeight),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val trashThumb: @Composable (MediaItem, Modifier) -> Unit = { item, itemModifier ->
                            val isSelected = selected.contains(item.id)
                            TrashThumb(
                                item = item,
                                selected = isSelected,
                                selectionMode = selectionActive,
                                onClick = {
                                    if (selectionActive) {
                                        selectedIds = if (isSelected) selected - item.id else selected + item.id
                                    } else {
                                        onOpenItem(item)
                                    }
                                },
                                onLongClick = { selectedIds = if (isSelected) selected - item.id else selected + item.id },
                                // Restores/deletes glide the remaining tiles into the gaps.
                                modifier = itemModifier,
                            )
                        }
                        if (grouped.isEmpty()) {
                            items(displayed, key = { it.id }) { item -> trashThumb(item, Modifier.animateItem()) }
                        } else {
                            grouped.forEach { (label, groupItems) ->
                                val allSelected = groupItems.all { selected.contains(it.id) }
                                item(span = { GridItemSpan(maxLineSpan) }, key = "header_$label") {
                                    DateHeader(
                                        label = label,
                                        allSelected = allSelected,
                                        onToggle = {
                                            val ids = groupItems.mapTo(HashSet()) { it.id }
                                            selectedIds = if (allSelected) selected - ids else selected + ids
                                        },
                                        modifier = Modifier.animateItem(),
                                    )
                                }
                                items(groupItems, key = { it.id }) { item -> trashThumb(item, Modifier.animateItem()) }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    confirmDelete?.let { targets ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            icon = { Icon(Icons.Filled.DeleteForever, contentDescription = null) },
            title = { Text(stringResource(R.string.confirm_delete_title)) },
            text = { Text(stringResource(R.string.confirm_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteFromSystemTrash(targets)
                    selectedIds = emptySet()
                    confirmDelete = null
                }) { Text(stringResource(R.string.confirm_delete_action)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            icon = { Icon(Icons.Filled.Restore, contentDescription = null) },
            title = { Text(stringResource(R.string.full_trash_restore_confirm_title)) },
            text = { Text(stringResource(R.string.full_trash_restore_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.restoreFromSystemTrash(items)
                    confirmRestore = false
                }) { Text(stringResource(R.string.full_trash_restore)) }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun TrashSummary(count: Int, photos: Int, videos: Int, sizeLabel: String) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = pluralStringResource(R.plurals.items, count, count),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val breakdown = buildList {
                    if (photos > 0) add(pluralStringResource(R.plurals.photos, photos, photos))
                    if (videos > 0) add(pluralStringResource(R.plurals.videos, videos, videos))
                }.joinToString("  ·  ")
                if (breakdown.isNotEmpty()) {
                    Text(breakdown, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(sizeLabel, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun TrashThumb(
    item: MediaItem,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Same selection feel as the gallery thumbnails: a springy scale-down + the white SelectionDot.
    val shape = RoundedCornerShape(14.dp)
    val selectionScale by animateFloatAsState(
        targetValue = if (selected) 0.85f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "trashSelectionScale",
    )
    Box(modifier.padding(3.dp).aspectRatio(1f)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = selectionScale
                    scaleY = selectionScale
                    this.shape = shape
                    clip = true
                }
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            AsyncImage(
                model = item.uri,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                text = formatSize(item.sizeBytes),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
            if (item.isVideo) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.size(3.dp))
                    Text(formatDuration(item.durationMs), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
        AnimatedSelectionDot(visible = selectionMode, selected = selected, modifier = Modifier.align(Alignment.TopStart))
    }
}

private enum class TrashPhase { Loading, Empty, Content }

/** Order a trash list. Shared by the grid and its full-screen viewer so paging matches the grid.
 *  RecentlyDeleted uses the system expiry stamp (deletion time), falling back to date-added. */
internal fun sortTrash(items: List<MediaItem>, sort: TrashSort): List<MediaItem> = when (sort) {
    TrashSort.RecentlyDeleted -> items.sortedByDescending {
        if (it.dateExpiresSeconds > 0) it.dateExpiresSeconds else it.dateAddedSeconds
    }
    TrashSort.NewestFirst -> items.sortedByDescending { it.dateAddedSeconds }
    TrashSort.OldestFirst -> items.sortedBy { it.dateAddedSeconds }
    TrashSort.LargestFirst -> items.sortedByDescending { it.sizeBytes }
}

@Composable
private fun EmptyTrash() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(112.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.DeleteForever,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(52.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.full_trash_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.full_trash_empty_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Full-screen viewer for a trashed item (pinch-zoom photos, play videos). Restore / Delete-forever
 *  for the item on screen are fed to the shared dock. Reuses the bin viewer's page composables. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashDetailScreen(viewModel: SiftViewModel, startId: Long, trash: TrashActions, onBack: () -> Unit) {
    val rawItems by viewModel.trashedItems.collectAsStateWithLifecycle()
    val sort by viewModel.trashSort.collectAsStateWithLifecycle()
    // Page through the SAME order the grid shows, so swiping to the next item follows the
    // active sort (e.g. the next-largest file) instead of the raw MediaStore order.
    val items = remember(rawItems, sort) { sortTrash(rawItems, sort) }

    LaunchedEffect(items.isEmpty()) { if (items.isEmpty()) onBack() }
    if (items.isEmpty()) return

    val startIndex = remember(startId) { items.indexOfFirst { it.id == startId }.coerceAtLeast(0) }
    val pagerState = rememberPagerState(initialPage = startIndex) { items.size }
    val current = items.getOrNull(pagerState.currentPage)
    var soundEnabled by remember { mutableStateOf(false) }
    var currentScale by remember { mutableFloatStateOf(1f) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.currentPage) { currentScale = 1f }

    val restoreLabel = stringResource(R.string.full_trash_restore)
    val deleteLabel = stringResource(R.string.full_trash_delete)
    SideEffect {
        trash.leftLabel = restoreLabel
        trash.rightLabel = deleteLabel
        trash.onLeft = { current?.let { viewModel.restoreFromSystemTrash(listOf(it)) } }
        trash.onRight = { confirmDelete = true }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                title = { Text(stringResource(R.string.bin_detail_position, (pagerState.currentPage + 1).coerceAtMost(items.size), items.size)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = currentScale <= 1.01f,
            // Preload the neighbouring pages so swiping lands on an already-loaded photo.
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            val isCurrent = page == pagerState.currentPage
            // showCaption defaults to true: date & time, file name and size under the media,
            // exactly like the bin viewer.
            if (item.isVideo) {
                VideoPage(item = item, isCurrent = isCurrent, soundEnabled = soundEnabled, onToggleSound = { soundEnabled = !soundEnabled })
            } else {
                ZoomableImage(item = item, isCurrent = isCurrent, onScaleChanged = { if (isCurrent) currentScale = it })
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Filled.DeleteForever, contentDescription = null) },
            title = { Text(stringResource(R.string.confirm_delete_title)) },
            text = { Text(stringResource(R.string.confirm_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    current?.let { viewModel.deleteFromSystemTrash(listOf(it)) }
                    confirmDelete = false
                }) { Text(stringResource(R.string.confirm_delete_action)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

package com.sift.photos.ui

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
import androidx.compose.material.icons.filled.FilterAlt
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
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.sift.photos.R
import com.sift.photos.SiftViewModel
import com.sift.photos.data.Album
import com.sift.photos.data.MediaFilter
import com.sift.photos.data.MediaItem
import com.sift.photos.data.SortOrder
import com.sift.photos.theme.DeleteRed
import com.sift.photos.theme.FavoriteGold
import com.sift.photos.theme.KeepGreen
import com.sift.photos.theme.Motion
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AlbumScreen(
    viewModel: SiftViewModel,
    album: Album,
    onBack: () -> Unit,
    onStartSorting: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sortOrder = settings.sortOrder
    val showSizes = settings.showSizes
    val showIndicators = settings.showIndicators

    // Режим фільтрації: показувати тільки невідсортовані фото
    var onlyUnsorted by rememberSaveable { mutableStateOf(false) }

    var sortMenuOpen by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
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

    // Фільтруємо елементи: якщо увімкнено onlyUnsorted, прибираємо позначені (видалені, збережені, обрані)
    val filteredItems = remember(items, onlyUnsorted, markedIds, favoritedIds, keptIds) {
        if (onlyUnsorted) {
            items.filter { item ->
                !markedIds.contains(item.id) &&
                        !keptIds.contains(item.id) &&
                        !favoritedIds.contains(item.id)
            }
        } else {
            items
        }
    }

    val sorted = remember(filteredItems, sortOrder) { sortMedia(filteredItems, sortOrder) }
    val todayLabel = stringResource(R.string.date_today)
    val yesterdayLabel = stringResource(R.string.date_yesterday)
    val grouped = remember(sorted, sortOrder, todayLabel, yesterdayLabel) {
        if (sortOrder == SortOrder.LargestFirst) emptyList() else groupByDate(sorted, todayLabel, yesterdayLabel)
    }

    val scrubberLabels = remember(grouped) {
        if (grouped.isEmpty()) emptyList()
        else buildList {
            grouped.forEach { (_, groupItems) ->
                val label = fullDate(groupItems.first().dateAddedSeconds)
                add(label)
                repeat(groupItems.size) { add(label) }
            }
        }
    }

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

                            // Перемикач приховування відсортованих (тільки нові)
                            AppMenuItem(
                                text = stringResource(R.string.menu_only_unsorted),
                                icon = Icons.Filled.FilterAlt,
                                selected = onlyUnsorted,
                            ) {
                                onlyUnsorted = !onlyUnsorted
                                sortMenuOpen = false
                            }
                        }
                    }

                    // Кнопка ока (приховування рамок, затемнень та нових іконок)
                    IconButton(onClick = { viewModel.setShowIndicators(!showIndicators) }) {
                        Icon(
                            imageVector = if (indicatorsVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                            contentDescription = "Toggle markers visibility",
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
                    val thumb: @Composable (MediaItem, Modifier) -> Unit = { item, itemModifier ->
                        MediaThumb(
                            item = item,
                            marked = markedIds.contains(item.id),
                            kept = keptIds.contains(item.id),
                            favorited = favoritedIds.contains(item.id),
                            selected = selectedIds.contains(item.id),
                            selectionMode = isSelectionActive,
                            showSize = showSizes,
                            showIndicators = indicatorsVisible,
                            onClick = { onThumbClick(item) },
                            onSelect = { viewModel.toggleSelect(item) },
                            onClearStatus = { viewModel.clearStatus(item) },
                            onOpenWith = { openWith(context, item) },
                            onTrash = { viewModel.trashItem(item) },
                            onDelete = { viewModel.deleteItem(item) },
                            modifier = itemModifier,
                        )
                    }
                    if (grouped.isEmpty()) {
                        items(sorted, key = { it.id }) { item -> thumb(item, Modifier.animateItem()) }
                    } else {
                        grouped.forEach { (label, groupItems) ->
                            val allSelected = groupItems.all { selectedIds.contains(it.id) }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "header_$label") {
                                DateHeader(
                                    label = label,
                                    allSelected = allSelected,
                                    onToggle = {
                                        if (!isSelectionActive) viewModel.toggleManualSelection()
                                        viewModel.toggleSelectAll(groupItems)
                                    },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                            items(groupItems, key = { it.id }) { item -> thumb(item, Modifier.animateItem()) }
                        }
                    }
                }
                if (scrubberLabels.size >= 30) {
                    DateFastScroller(
                        state = gridState,
                        labels = scrubberLabels,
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
    labels: List<String>,
    topInset: Dp,
    bottomInset: Dp,
) {
    val haptics = rememberAppHaptics()
    val density = LocalDensity.current
    val total = labels.size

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

    val scrollFraction by remember {
        derivedStateOf {
            val count = state.layoutInfo.totalItemsCount
            if (count <= 1) 0f else state.firstVisibleItemIndex.toFloat() / (count - 1)
        }
    }
    val fraction = (if (dragging) thumbTopPx / maxTravel else scrollFraction).coerceIn(0f, 1f)
    val index = (fraction * (total - 1)).toInt().coerceIn(0, total - 1)
    val label = labels[index]

    val monthKey = label.substringAfter(' ')
    var lastMonth by remember { mutableStateOf(monthKey) }
    LaunchedEffect(monthKey, dragging) {
        if (dragging && monthKey != lastMonth) haptics.tick()
        lastMonth = monthKey
    }

    val active = dragging || state.isScrollInProgress
    val handleAlpha by animateFloatAsState(if (active) 1f else 0.5f, tween(220), label = "handleAlpha")

    Box(
        modifier = Modifier
            .matchParentSize()
            .onSizeChanged { rootHeightPx = it.height.toFloat().coerceAtLeast(1f) },
    ) {
        val thumbOffsetY = with(density) { (topPx + fraction * maxTravel).toDp() }

        // The date bubble springs in when the scrub starts and fades out on release.
        AnimatedVisibility(
            visible = dragging,
            enter = fadeIn(tween(Motion.Faster)) + scaleIn(Motion.expressive(), initialScale = 0.85f),
            exit = fadeOut(tween(Motion.Faster)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-64).dp, y = (thumbOffsetY + handleHeight / 2 - 22.dp).coerceAtLeast(0.dp)),
        ) {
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
                .offset(y = thumbOffsetY)
                .width(48.dp)
                .height(handleHeight)
                .pointerInput(total) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragging = true
                            lastRequestedIndex = -1
                            val mt = (rootHeightPx - topPx - bottomPx - handleHeightPx).coerceAtLeast(1f)
                            val count = state.layoutInfo.totalItemsCount
                            val f = if (count <= 1) 0f else state.firstVisibleItemIndex.toFloat() / (count - 1)
                            thumbTopPx = f.coerceIn(0f, 1f) * mt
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

    val selectionScale by animateFloatAsState(
        targetValue = if (selected) 0.85f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "selectionScale"
    )
    // The dim over sorted photos fades in/out (e.g. toggling the eye) instead of snapping.
    val dimAlpha by animateFloatAsState(
        targetValue = if (hasStatus && showIndicators) 0.38f else 1f,
        animationSpec = tween(Motion.Fast, easing = Motion.Standard),
        label = "thumbDim",
    )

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
                AsyncImage(
                    model = item.uri,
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
    SortOrder.NewestFirst -> items.sortedByDescending { it.dateAddedSeconds }
    SortOrder.OldestFirst -> items.sortedBy { it.dateAddedSeconds }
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
        val date = Instant.ofEpochSecond(item.dateAddedSeconds).atZone(zone).toLocalDate()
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

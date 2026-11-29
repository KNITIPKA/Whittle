package com.whittle.photos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.graphics.Bitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.bitmapConfig
import coil3.size.Size
import com.whittle.photos.R
import com.whittle.photos.WhittleViewModel
import com.whittle.photos.data.Album
import com.whittle.photos.data.MediaFilter
import com.whittle.photos.theme.DeleteRed
import com.whittle.photos.theme.KeepGreen
import com.whittle.photos.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: WhittleViewModel,
    onOpenAlbum: (Album) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var filterMenuOpen by remember { mutableStateOf(false) }
    val albumSelectionMode = ui.albumSelectionActive
    BackHandler(enabled = albumSelectionMode) { viewModel.clearAlbumSelection() }

    // How much of each album is still undecided. Reaching zero everywhere is the goal the whole
    // app is built around, so it gets shown per album as "12 of 284" plus a progress bar rather
    // than being something you have to infer.
    //
    // A single pass over the library, so it runs on a background dispatcher. Affordable because
    // this screen isn't composed while you're swiping — the nav host only keeps the current route
    // — so it recomputes when you come back here, not once per card.
    val remainingByAlbum by androidx.compose.runtime.produceState(
        initialValue = emptyMap<Long, Int>(),
        ui.albums, ui.allMedia, ui.marked, ui.kept, ui.favorited, settings.mediaFilter,
    ) {
        value = withContext(Dispatchers.Default) { viewModel.unsortedCountByAlbum() }
    }

    val markedByBucket = remember(ui.marked) { ui.marked.groupingBy { it.bucketId }.eachCount() }
    val totalMarked = ui.markedCount
    val isAllMarked: (Album) -> Boolean = { album ->
        album.count > 0 && if (album.isAll) {
            totalMarked >= album.count
        } else {
            (markedByBucket[album.id] ?: 0) >= album.count
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (albumSelectionMode) {
                        IconButton(onClick = { viewModel.clearAlbumSelection() }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_exit_selection))
                        }
                    }
                },
                title = {
                    Text(
                        text = if (albumSelectionMode) {
                            stringResource(R.string.album_selected, ui.selectedAlbumIds.size)
                        } else {
                            stringResource(R.string.app_name)
                        },
                        style = if (albumSelectionMode) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                    )
                },
                actions = {
                    if (!albumSelectionMode) {
                        Box {
                            IconButton(onClick = { filterMenuOpen = true }) {
                                Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.home_media_filter))
                            }
                            DropdownMenu(
                                expanded = filterMenuOpen,
                                onDismissRequest = { filterMenuOpen = false },
                                shape = RoundedCornerShape(20.dp),
                            ) {
                                FilterItem(stringResource(R.string.filter_photos_videos), MediaFilter.All, settings.mediaFilter) {
                                    viewModel.setMediaFilter(it); filterMenuOpen = false
                                }
                                FilterItem(stringResource(R.string.filter_photos_only), MediaFilter.PhotosOnly, settings.mediaFilter) {
                                    viewModel.setMediaFilter(it); filterMenuOpen = false
                                }
                                FilterItem(stringResource(R.string.filter_videos_only), MediaFilter.VideosOnly, settings.mediaFilter) {
                                    viewModel.setMediaFilter(it); filterMenuOpen = false
                                }
                            }
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.cd_settings))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        // Fade between loading / empty / content instead of snapping.
        val phase = when {
            ui.isLoading -> HomePhase.Loading
            ui.albums.isEmpty() -> HomePhase.Empty
            else -> HomePhase.Content
        }
        Crossfade(
            targetState = phase,
            animationSpec = tween(Motion.Fast, easing = Motion.Standard),
            label = "homePhase",
        ) { p ->
            when (p) {
            HomePhase.Loading -> Box(Modifier.fillMaxSize().padding(innerPadding), Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            HomePhase.Empty -> Box(Modifier.fillMaxSize().padding(innerPadding), Alignment.Center) {
                Text(
                    stringResource(R.string.home_empty_filter),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HomePhase.Content -> {
                val all = ui.albums.firstOrNull { it.isAll }
                val pinnedSet = ui.pinnedAlbumIds
                val pinned = ui.albums.filter { !it.isAll && pinnedSet.contains(it.id) }
                val others = ui.albums.filter { !it.isAll && !pinnedSet.contains(it.id) }
    // Pre-compose roughly two screenfuls beyond the viewport in each direction (the default is
    // about one item), so tiles start loading their thumbnails well before they scroll into view.
    val albumCacheWindow = remember { LazyLayoutCacheWindow(ahead = 220.dp, behind = 120.dp) }
                val albumGridState = rememberLazyGridState(cacheWindow = albumCacheWindow)
                // Album covers shouldn't run placement/fade animations mid-fling.
                val albumsScrolling by remember {
                    derivedStateOf { albumGridState.isScrollInProgress }
                }
                val albumFadeOutSpec = if (albumsScrolling) null else remember { spring<Float>() }
                val pullState = rememberPullToRefreshState()
                Box(Modifier.fillMaxSize()) {
                    PullToRefreshBox(
                        isRefreshing = ui.isRefreshing,
                        onRefresh = { viewModel.refreshLibrary() },
                        state = pullState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = innerPadding.calculateTopPadding()),
                    ) {
                        LazyVerticalGrid(
                            state = albumGridState,
                            modifier = Modifier.graphicsLayer {
                                // Let the whole gallery rubber-band down with the pull.
                                translationY = pullState.distanceFraction * 56.dp.toPx()
                            },
                            columns = GridCells.Adaptive(minSize = 168.dp),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 4.dp,
                                bottom = innerPadding.calculateBottomPadding() + DockContentHeight + 8.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (all != null) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "hero") {
                                    val heroOnClick = remember(all, albumSelectionMode) {
                                        { if (albumSelectionMode) viewModel.toggleAlbumSelect(all) else onOpenAlbum(all) }
                                    }
                                    val heroOnSelect = remember(all) { { viewModel.toggleAlbumSelect(all) } }
                                    AllMediaHero(
                                        album = all,
                                        remaining = remainingByAlbum[all.id],
                                        marked = isAllMarked(all),
                                        selected = ui.selectedAlbumIds.contains(all.id),
                                        selectionMode = albumSelectionMode,
                                        updated = ui.recentlyUpdated.contains(all.id),
                                        onClick = heroOnClick,
                                        onSelect = heroOnSelect,
                                    )
                                }
                            }
                            if (pinned.isNotEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "sec_pinned") {
                                    SectionHeader(stringResource(R.string.section_pinned))
                                }
                                // animateItem: pinning/unpinning and refresh reorders glide the
                                // cards to their new spot instead of teleporting them.
                                items(pinned, key = { it.id }) { album ->
                                    val onClick = remember(album, albumSelectionMode) {
                                        { if (albumSelectionMode) viewModel.toggleAlbumSelect(album) else onOpenAlbum(album) }
                                    }
                                    val onSelect = remember(album) { { viewModel.toggleAlbumSelect(album) } }
                                    val onTogglePin = remember(album) { { viewModel.togglePin(album) } }
                                    AlbumCard(
                                        album = album,
                                        remaining = remainingByAlbum[album.id],
                                        marked = isAllMarked(album),
                                        selected = ui.selectedAlbumIds.contains(album.id),
                                        selectionMode = albumSelectionMode,
                                        pinned = true,
                                        updated = ui.recentlyUpdated.contains(album.id),
                                        onClick = onClick,
                                        onSelect = onSelect,
                                        onTogglePin = onTogglePin,
                                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = albumFadeOutSpec),
                                    )
                                }
                            }
                            if (others.isNotEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "sec_albums") {
                                    SectionHeader(stringResource(R.string.section_albums))
                                }
                                items(others, key = { it.id }) { album ->
                                    val onClick = remember(album, albumSelectionMode) {
                                        { if (albumSelectionMode) viewModel.toggleAlbumSelect(album) else onOpenAlbum(album) }
                                    }
                                    val onSelect = remember(album) { { viewModel.toggleAlbumSelect(album) } }
                                    val onTogglePin = remember(album) { { viewModel.togglePin(album) } }
                                    AlbumCard(
                                        album = album,
                                        remaining = remainingByAlbum[album.id],
                                        marked = isAllMarked(album),
                                        selected = ui.selectedAlbumIds.contains(album.id),
                                        selectionMode = albumSelectionMode,
                                        pinned = false,
                                        updated = ui.recentlyUpdated.contains(album.id),
                                        onClick = onClick,
                                        onSelect = onSelect,
                                        onTogglePin = onTogglePin,
                                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = albumFadeOutSpec),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

private enum class HomePhase { Loading, Empty, Content }

@Composable
internal fun FilterItem(label: String, value: MediaFilter, current: MediaFilter, onPick: (MediaFilter) -> Unit) {
    AppMenuItem(
        text = label,
        icon = when (value) {
            MediaFilter.All -> Icons.Filled.PermMedia
            MediaFilter.PhotosOnly -> Icons.Filled.Image
            MediaFilter.VideosOnly -> Icons.Filled.Videocam
        },
        selected = value == current,
    ) { onPick(value) }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun rememberPulse(active: Boolean): Float {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(active) {
        if (active) {
            scale.snapTo(1f)
            scale.animateTo(1.05f, tween(180))
            scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
        }
    }
    return scale.value
}


/**
 * Sorting progress drawn ON the album cover: a count pill and a bar along the bottom edge.
 *
 * Deliberately an overlay rather than rows beneath the card's text. Album subtitles run to a
 * variable one-to-three lines, so anything added under them starts at a different height on every
 * card and the whole grid goes ragged — which is exactly what happened. The cover is a fixed 1:1
 * box, so hanging the progress off that costs no vertical space and cannot break alignment.
 */
@Composable
private fun BoxScope.AlbumProgressOverlay(album: Album, remaining: Int?) {
    val total = album.count
    if (total <= 0 || remaining == null) return
    val left = remaining.coerceIn(0, total)
    val done = left == 0

    val fraction by animateFloatAsState(
        targetValue = (total - left).toFloat() / total,
        animationSpec = tween(Motion.Fast, easing = Motion.Standard),
        label = "albumProgress",
    )

    // The count, in the same dark pill the photo thumbnails use for duration/size.
    Row(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = 6.dp, bottom = 10.dp)
            .background(
                if (done) KeepGreen.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.55f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (done) {
            Icon(
                Icons.Filled.Check,
                contentDescription = stringResource(R.string.album_all_sorted),
                tint = Color.White,
                modifier = Modifier.size(13.dp),
            )
        } else {
            Text(
                text = "$left / $total",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
            )
        }
    }

    LinearProgressIndicator(
        progress = { fraction },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(4.dp),
        color = if (done) KeepGreen else MaterialTheme.colorScheme.primary,
        trackColor = Color.Black.copy(alpha = 0.45f),
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AllMediaHero(
    album: Album,
    /** Photos across the whole library still awaiting a decision; null while being computed. */
    remaining: Int?,
    marked: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    updated: Boolean,
    onClick: () -> Unit,
    onSelect: () -> Unit,
) {
    val pulse = rememberPulse(updated)
    var menuOpen by remember { mutableStateOf(false) }
    val heroShape = RoundedCornerShape(28.dp)
    // Press feedback: the card dips slightly under the finger, matching the dock buttons.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) 0.97f else 1f, Motion.spatial(), label = "heroPress")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(178.dp)
            .graphicsLayer {
                val s = pulse * pressScale
                scaleX = s
                scaleY = s
            }
            .clip(heroShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = { menuOpen = true },
            )
            .then(
                when {
                    selected -> Modifier.border(3.dp, MaterialTheme.colorScheme.primary, heroShape)
                    marked -> Modifier.border(3.dp, DeleteRed, heroShape)
                    else -> Modifier
                },
            ),
    ) {
        if (album.coverIsJxl && !LocalJxlEnabled.current) {
            JxlDisabledStub(showHint = false, modifier = Modifier.fillMaxSize())
        } else {
            val context = LocalContext.current
            val density = LocalDensity.current.density
            val thumbPx = remember(density) { (180 * density).toInt().coerceIn(360, 1080) }
            val request = remember(album.coverUri, thumbPx) {
                ImageRequest.Builder(context)
                    .data(album.coverUri)
                    .size(Size(thumbPx, thumbPx))
                    .bitmapConfig(Bitmap.Config.RGB_565)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.70f)),
                    ),
                ),
        )
        if (marked) Box(Modifier.fillMaxSize().background(DeleteRed.copy(alpha = 0.22f)))
        if (selected) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)))
        AnimatedSelectionDot(visible = selectionMode, selected = selected, modifier = Modifier.align(Alignment.TopEnd))
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            shape = RoundedCornerShape(20.dp),
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_select), style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp)) },
                onClick = { onSelect(); menuOpen = false },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(20.dp),
        ) {
            Text(
                text = stringResource(R.string.album_all_media),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = albumSubtitle(album),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f),
            )
            // The library-wide score, on the line it belongs to rather than as another block.
            if (remaining != null && album.count > 0) {
                Text(
                    text = if (remaining == 0) {
                        stringResource(R.string.album_all_sorted)
                    } else {
                        stringResource(R.string.album_remaining_of, remaining, album.count)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (remaining == 0) KeepGreen else Color.White,
                )
            }
        }
        // Full-width along the very bottom edge of the hero, so it reads as this card's progress
        // without taking a row of its own.
        if (remaining != null && album.count > 0) {
            val heroFraction by animateFloatAsState(
                targetValue = (album.count - remaining.coerceIn(0, album.count)).toFloat() / album.count,
                animationSpec = tween(Motion.Fast, easing = Motion.Standard),
                label = "heroProgress",
            )
            LinearProgressIndicator(
                progress = { heroFraction },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp),
                color = if (remaining == 0) KeepGreen else MaterialTheme.colorScheme.primary,
                trackColor = Color.Black.copy(alpha = 0.45f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(
    album: Album,
    /** Photos in this album still awaiting a decision; null while the count is being computed. */
    remaining: Int?,
    marked: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    pinned: Boolean,
    updated: Boolean,
    onClick: () -> Unit,
    onSelect: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pulse = rememberPulse(updated)
    var menuOpen by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(20.dp)
    // Press feedback: the card dips slightly under the finger, matching the dock buttons.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) 0.97f else 1f, Motion.spatial(), label = "cardPress")
    Column(
        modifier = modifier
            .graphicsLayer {
                val s = pulse * pressScale
                scaleX = s
                scaleY = s
            }
            .clip(cardShape)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = { menuOpen = true },
            )
            .padding(bottom = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(cardShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .then(
                    when {
                        selected -> Modifier.border(3.dp, MaterialTheme.colorScheme.primary, cardShape)
                        marked -> Modifier.border(3.dp, DeleteRed, cardShape)
                        else -> Modifier
                    },
                ),
        ) {
            if (album.coverIsJxl && !LocalJxlEnabled.current) {
                JxlDisabledStub(showHint = false, modifier = Modifier.fillMaxSize())
            } else {
                val context = LocalContext.current
                val density = LocalDensity.current.density
                val thumbPx = remember(density) { (180 * density).toInt().coerceIn(360, 1080) }
                val request = remember(album.coverUri, thumbPx) {
                    ImageRequest.Builder(context)
                        .data(album.coverUri)
                        .size(Size(thumbPx, thumbPx))
                        .bitmapConfig(Bitmap.Config.RGB_565)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = album.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (marked) Box(Modifier.fillMaxSize().background(DeleteRed.copy(alpha = 0.28f)))
            if (selected) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)))
            // A pin badge marks albums kept at the top; hidden while selecting (the dot takes over).
            if (pinned && !selectionMode) CornerBadge(Alignment.TopStart, Color.Black.copy(alpha = 0.45f), Icons.Filled.PushPin)
            AlbumProgressOverlay(album = album, remaining = remaining)
            if (!selectionMode && marked) {
                CornerBadge(Alignment.TopEnd, DeleteRed, Icons.Filled.Delete)
            }
            AnimatedSelectionDot(visible = selectionMode, selected = selected, modifier = Modifier.align(Alignment.TopEnd))
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = RoundedCornerShape(20.dp),
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_select), style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon = { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    onClick = { onSelect(); menuOpen = false },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (pinned) R.string.menu_unpin else R.string.menu_pin), style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    onClick = { onTogglePin(); menuOpen = false },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = album.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(modifier = Modifier.padding(horizontal = 4.dp)) {
            albumSubtitleParts(album).forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun albumSubtitleParts(album: Album): List<String> {
    val photoCount = album.photoCount
    val videoCount = album.videoCount
    val sizeBytes = album.sizeBytes
    val count = album.count
    val photosText = pluralStringResource(R.plurals.photos, photoCount, photoCount)
    val videosText = pluralStringResource(R.plurals.videos, videoCount, videoCount)
    val itemsText = pluralStringResource(R.plurals.items, count, count)
    val sizeText = if (sizeBytes > 0) formatSize(sizeBytes) else null
    return remember(photoCount, videoCount, sizeText, count, photosText, videosText, itemsText) {
        buildList {
            if (photoCount > 0) add(photosText)
            if (videoCount > 0) add(videosText)
            sizeText?.let { add(it) }
        }.ifEmpty { listOf(itemsText) }
    }
}

@Composable
private fun albumSubtitle(album: Album): String =
    albumSubtitleParts(album).joinToString("  ·  ")

package com.sift.photos.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.sift.photos.R
import com.sift.photos.SiftViewModel
import com.sift.photos.data.MediaFilter
import com.sift.photos.data.MediaItem
import com.sift.photos.data.SortOrder
import com.sift.photos.theme.Motion
import com.sift.photos.theme.SiftShapeScale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BinScreen(
    viewModel: SiftViewModel,
    onBack: () -> Unit,
    onOpenItem: (MediaItem) -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    var binSort by remember { mutableStateOf(SortOrder.NewestFirst) }
    var binFilter by remember { mutableStateOf(MediaFilter.All) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    val displayed = remember(ui.marked, binSort, binFilter) {
        sortMedia(filterMedia(ui.marked, binFilter), binSort)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                title = { Text(stringResource(R.string.bin_title), style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (ui.markedCount > 0) {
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
                                        selected = order == binSort,
                                    ) { binSort = order; sortMenuOpen = false }
                                }
                            }
                        }
                        Box {
                            IconButton(onClick = { filterMenuOpen = true }) {
                                Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.action_filter))
                            }
                            DropdownMenu(
                                expanded = filterMenuOpen,
                                onDismissRequest = { filterMenuOpen = false },
                                shape = RoundedCornerShape(20.dp),
                            ) {
                                FilterItem(stringResource(R.string.filter_photos_videos), MediaFilter.All, binFilter) { binFilter = it; filterMenuOpen = false }
                                FilterItem(stringResource(R.string.filter_photos_only), MediaFilter.PhotosOnly, binFilter) { binFilter = it; filterMenuOpen = false }
                                FilterItem(stringResource(R.string.filter_videos_only), MediaFilter.VideosOnly, binFilter) { binFilter = it; filterMenuOpen = false }
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        // Emptying/filling the bin fades between the grid and the empty state instead of snapping.
        Crossfade(
            targetState = ui.markedCount == 0,
            animationSpec = tween(Motion.Fast, easing = Motion.Standard),
            label = "binPhase",
        ) { empty ->
        if (empty) {
            EmptyBin(modifier = Modifier.padding(innerPadding))
        } else {
            Column(Modifier.padding(innerPadding)) {
                BinSummary(
                    count = ui.markedCount,
                    photos = ui.markedPhotos,
                    videos = ui.markedVideos,
                    sizeLabel = formatSize(ui.markedBytes),
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 108.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 16.dp,
                        bottom = 16.dp + DockContentHeight,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(displayed, key = { it.id }) { item ->
                        BinThumb(
                            item = item,
                            onClick = { onOpenItem(item) },
                            onRestore = { viewModel.restoreFromBin(item) },
                            // Restoring one item glides the rest into the gap.
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun BinSummary(count: Int, photos: Int, videos: Int, sizeLabel: String) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                    Text(
                        text = breakdown,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = sizeLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.bin_to_free_up),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BinThumb(item: MediaItem, onClick: () -> Unit, onRestore: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        AsyncImage(
            model = item.uri,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .background(Color.Black.copy(alpha = 0.58f), RoundedCornerShape(50))
                .padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.isVideo) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.size(3.dp))
            }
            Text(
                text = formatSize(item.sizeBytes),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
            )
        }

        Surface(
            onClick = onRestore,
            shape = SiftShapeScale.Chip,
            color = Color.Black.copy(alpha = 0.5f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(28.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.dock_restore),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyBin(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(112.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(52.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.bin_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.bin_empty_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

package com.whittle.photos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.whittle.photos.R
import com.whittle.photos.WhittleViewModel
import com.whittle.photos.image.clearJxlCache
import com.whittle.photos.image.jxlCacheSizeBytes
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val GroupShape = RoundedCornerShape(24.dp)
private val ChipShape = RoundedCornerShape(16.dp)

/** The JPEG XL sub-screen: what the format is, the master switch, and the cache size slider. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JxlSettingsScreen(viewModel: WhittleViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                title = { Text(stringResource(R.string.settings_jxl), style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // What the format is + the honest performance warning.
            Text(
                text = stringResource(R.string.jxl_about),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp),
            )

            Surface(
                shape = GroupShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().clip(GroupShape),
            ) {
                Column {
                    // Master switch.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setJxlEnabled(!settings.jxlEnabled) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        JxlIconChip(Icons.Filled.Hd)
                        Spacer(Modifier.size(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.jxl_enable_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(R.string.jxl_enable_sub),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.size(12.dp))
                        Switch(checked = settings.jxlEnabled, onCheckedChange = { viewModel.setJxlEnabled(it) })
                    }

                    // Cache size slider (100 MB … 10 GB), active only while support is on.
                    // Local value while dragging; persisted on release, snapped to 100 MB steps.
                    var sliderMb by remember(settings.jxlCacheMb) {
                        mutableFloatStateOf(settings.jxlCacheMb.toFloat())
                    }
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            JxlIconChip(Icons.Filled.Storage)
                            Spacer(Modifier.size(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.jxl_cache_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    stringResource(R.string.jxl_cache_sub),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.size(12.dp))
                            Text(
                                text = formatCacheMb(sliderMb.roundToInt()),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (settings.jxlEnabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Slider(
                            value = sliderMb,
                            onValueChange = { sliderMb = snapCacheMb(it) },
                            onValueChangeFinished = { viewModel.setJxlCacheMb(sliderMb.roundToInt()) },
                            valueRange = 100f..10240f,
                            enabled = settings.jxlEnabled,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }

                    // How much space the cache actually occupies right now, and a way to reset it.
                    // These tiers are the app's ONLY persistent image cache, so this figure is the
                    // whole of the app's on-disk footprint beyond the APK itself.
                    val context = LocalContext.current
                    var cacheBytes by remember { mutableLongStateOf(-1L) }
                    var clearing by remember { mutableStateOf(false) }
                    LaunchedEffect(clearing) {
                        cacheBytes = withContext(Dispatchers.IO) { jxlCacheSizeBytes(context) }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = cacheBytes > 0L && !clearing) {
                                clearing = true
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        JxlIconChip(Icons.Filled.DeleteSweep)
                        Spacer(Modifier.size(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.jxl_cache_clear_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(R.string.jxl_cache_clear_sub),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.size(12.dp))
                        Text(
                            text = if (cacheBytes < 0L) "…" else formatSize(cacheBytes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (clearing) {
                        LaunchedEffect(Unit) {
                            withContext(Dispatchers.IO) { clearJxlCache(context) }
                            cacheBytes = 0L
                            clearing = false
                        }
                    }
                }
            }
        }
    }
}

/** Snap the slider to 100 MB steps below 1 GB and 512 MB steps above, so values read clean. */
private fun snapCacheMb(raw: Float): Float {
    val step = if (raw < 1024f) 100f else 512f
    return ((raw / step).roundToInt() * step).coerceIn(100f, 10240f)
}

private fun formatCacheMb(mb: Int): String =
    if (mb >= 1024) String.format(Locale.US, "%.1f GB", mb / 1024f) else "$mb MB"

@Composable
private fun JxlIconChip(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, ChipShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(21.dp),
        )
    }
}

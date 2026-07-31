package com.whittle.photos.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.graphics.graphicsLayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.ContextCompat
import com.whittle.photos.theme.Motion
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.whittle.photos.BuildConfig
import com.whittle.photos.MainActivity
import com.whittle.photos.ConfirmRequest
import com.whittle.photos.R
import com.whittle.photos.WhittleViewModel
import com.whittle.photos.data.Album
import com.whittle.photos.data.MediaItem

internal sealed interface Route {
    data object Home : Route
    data class AlbumDetail(val album: Album) : Route
    data object Deck : Route
    data object Bin : Route
    data class BinDetail(val startId: Long) : Route
    data class TrashDetail(val startId: Long) : Route
    data object Settings : Route
    data object ThemeSettings : Route
    data object JxlSettings : Route
}

private fun Route.level(): Int = when (this) {
    Route.Home -> 0
    is Route.AlbumDetail -> 1
    Route.Settings -> 1
    Route.Deck -> 2
    Route.Bin -> 2
    Route.ThemeSettings -> 2
    Route.JxlSettings -> 2
    is Route.BinDetail -> 3
    is Route.TrashDetail -> 3
}

private fun Route.saveKey(): String = when (this) {
    Route.Home -> "home"
    is Route.AlbumDetail -> "album:${album.id}"
    Route.Settings -> "settings"
    Route.ThemeSettings -> "themeSettings"
    Route.JxlSettings -> "jxlSettings"
    Route.Deck -> "deck"
    Route.Bin -> "bin"
    is Route.BinDetail -> "binDetail"
    is Route.TrashDetail -> "trashDetail"
}

@Composable
fun WhittleApp(viewModel: WhittleViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var hasMediaAccess by remember { mutableStateOf(context.hasMediaAccess()) }
    // Whether MANAGE_MEDIA is granted (gates the whole favourite feature). Re-checked on resume.
    val favoritesEnabled by viewModel.favoritesEnabled.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { hasMediaAccess = context.hasMediaAccess() }

    val opLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> viewModel.onOpCompleted(result.resultCode == Activity.RESULT_OK) }

    LaunchedEffect(Unit) {
        viewModel.mediaOps.collect { sender ->
            opLauncher.launch(
                IntentSenderRequest.Builder(sender)
                    // The request needs write access to the media it is about to trash/favourite.
                    .setFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION, 0)
                    .build(),
                // Launch MediaProvider's activity BEHIND ours. With MANAGE_MEDIA granted it needs
                // no input from the user, but it still starts a real activity — and in front, that
                // is the "moving item to trash" panel that used to cover the deck mid-sort. Behind
                // the task it does its work invisibly. (Same approach ReFra takes.)
                ActivityOptionsCompat.makeTaskLaunchBehind(),
            )
        }
    }

    LifecycleResumeEffect(Unit) {
        hasMediaAccess = context.hasMediaAccess()
        viewModel.refreshFavoritesEnabled()
        onPauseOrDispose {
            // Going to the background: send any batched trash/favourite requests now rather than
            // risking the process being killed with them still queued.
            viewModel.flushPendingMediaOps()
        }
    }

    // Show the first-run wizard until onboarding is done; also fall back to it if media access
    // is later revoked (the app can't function without it). Whittle Full additionally requires
    // MANAGE_MEDIA — its whole flow (silent system trash/favourites) depends on it.
    val needsOnboarding = !settings.onboardingComplete || !hasMediaAccess ||
        (BuildConfig.IS_FULL && !favoritesEnabled)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        AnimatedContent(
            targetState = needsOnboarding,
            transitionSpec = {
                fadeIn(tween(Motion.Enter, easing = Motion.Standard)) togetherWith
                        fadeOut(tween(Motion.Exit, easing = Motion.Standard))
            },
            label = "access",
        ) { onboarding ->
            if (onboarding) {
                if (BuildConfig.IS_FULL) {
                    FullOnboardingScreen(
                        hasMediaAccess = hasMediaAccess,
                        canManageMedia = favoritesEnabled,
                        onRequestMediaAccess = { permissionLauncher.launch(mediaPermissions()) },
                        onRequestManageMedia = { context.requestManageMedia() },
                        onFinish = { viewModel.completeOnboarding() },
                    )
                } else {
                    OnboardingScreen(
                        hasMediaAccess = hasMediaAccess,
                        canManageMedia = favoritesEnabled,
                        onRequestMediaAccess = { permissionLauncher.launch(mediaPermissions()) },
                        onRequestManageMedia = { context.requestManageMedia() },
                        onFinish = { viewModel.completeOnboarding() },
                    )
                }
            } else {
                LaunchedEffect(Unit) { viewModel.loadLibraryIfNeeded() }
                NavHost(viewModel, favoritesEnabled = favoritesEnabled)
            }
        }
    }
}

/** Deep-links to the system "Media management" special-access screen for this app, where the
 *  user can grant/revoke MANAGE_MEDIA (which lets favourites sync to the gallery silently). */
internal fun Context.requestManageMedia() {
    val direct = Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA).apply {
        data = Uri.fromParts("package", packageName, null)
    }
    runCatching { startActivity(direct) }
        .onFailure { runCatching { startActivity(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA)) } }
}

@Composable
private fun NavHost(viewModel: WhittleViewModel, favoritesEnabled: Boolean) {
    val backStack = viewModel.backStack
    val stateHolder = rememberSaveableStateHolder()
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val deckActions = remember { DeckActions() }
    val binActions = remember { BinItemActions() }
    val trashActions = remember { TrashActions() }
    // Full only: how many items are in the system trash (drives the trash dock's visibility and,
    // on the home/browse dock, the bin button's photo/video/size readout).
    val trashedItems by viewModel.trashedItems.collectAsStateWithLifecycle()
    val trashPhotos = remember(trashedItems) { trashedItems.count { !it.isVideo } }
    val trashVideos = remember(trashedItems) { trashedItems.count { it.isVideo } }
    val trashBytes = remember(trashedItems) { trashedItems.sumOf { it.sizeBytes } }

    fun navigate(route: Route) = backStack.add(route)
    fun pop() {
        if (backStack.size > 1) {
            val removed = backStack.removeAt(backStack.lastIndex)
            // Leaving the deck: in Full, fold this session's system-trashed items out of the library.
            if (removed == Route.Deck) viewModel.endDeckSession()
            // Leaving Full's trash viewer: refresh the library if anything was restored/deleted.
            if (removed == Route.Bin && BuildConfig.IS_FULL) viewModel.onLeaveTrash()
            stateHolder.removeState(removed.saveKey())
        }
    }

    // With the eye closed the user has said they only want to see what is still undecided, so a
    // sorting session started from the dock covers exactly that — the same set the grid shows and
    // the same set the album counters now report.
    fun sortableMedia(album: Album): List<MediaItem> =
        if (settings.showIndicators) viewModel.mediaForAlbum(album) else viewModel.unsortedMediaForAlbum(album)

    fun startSortingAll() {
        val all = viewModel.allAlbum() ?: return
        viewModel.startSession(all, sortableMedia(all))
        navigate(Route.Deck)
    }
    fun startSortingAlbum(album: Album) {
        viewModel.startSession(album, sortMedia(sortableMedia(album), settings.sortOrder))
        navigate(Route.Deck)
    }

    val backProgress = remember { androidx.compose.animation.core.Animatable(0f) }

    PredictiveBackHandler(enabled = backStack.size > 1) { backEvent ->
        try {
            backEvent.collect { event ->
                backProgress.snapTo(event.progress)
            }
            pop()
        } catch (e: CancellationException) {
            // gesture cancelled
        } finally {
            backProgress.animateTo(0f, tween(Motion.Fast))
        }
    }

    val current = backStack.last()
    val context = LocalContext.current

    LaunchedEffect(current) {
        val activity = context as? MainActivity
        activity?.setHdrModeEnabled(current == Route.Deck)
    }
    val isSelectionActive = when (current) {
        Route.Home -> ui.albumSelectionActive
        is Route.AlbumDetail -> ui.selectionActive || ui.manualSelectionActive
        else -> false
    }
    val dockMode = when (current) {
        Route.Home -> if (ui.albumSelectionActive) DockMode.Select else DockMode.Browse
        is Route.AlbumDetail -> if (ui.selectionActive) DockMode.Select else DockMode.Browse
        Route.Deck -> if (ui.isFinished) DockMode.Hidden else DockMode.Sort
        Route.Bin ->
            if (BuildConfig.IS_FULL) {
                if (trashedItems.isNotEmpty()) DockMode.Trash else DockMode.Hidden
            } else {
                if (ui.markedCount > 0) DockMode.Bin else DockMode.Hidden
            }
        is Route.BinDetail -> DockMode.BinItem
        is Route.TrashDetail -> DockMode.Trash
        else -> DockMode.Hidden
    }
    val startEnabled = when (val c = current) {
        Route.Home -> viewModel.allAlbum() != null
        // Scanning the whole library is O(n); cache it per album/library/filter so the check
        // doesn't rerun on every recomposition (e.g. each selection toggle).
        is Route.AlbumDetail -> remember(c.album.id, ui.allMedia, settings.mediaFilter) {
            viewModel.hasMediaForAlbum(c.album)
        }
        else -> false
    }
    val onStart: () -> Unit = when (val c = current) {
        Route.Home -> ({ startSortingAll() })
        is Route.AlbumDetail -> {
            if (ui.manualSelectionActive && !ui.selectionActive) {
                // Materialise the album's items only when the button is actually tapped —
                // doing it here ran a full filter+sort on every recomposition while selecting.
                ({ viewModel.toggleSelectAll(sortMedia(viewModel.mediaForAlbum(c.album), settings.sortOrder)) })
            } else {
                ({ startSortingAlbum(c.album) })
            }
        }
        else -> ({})
    }

    CompositionLocalProvider(LocalJxlEnabled provides settings.jxlEnabled) {
    Box(modifier = Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val translationXMax = remember(density) { with(density) { 32.dp.toPx() } }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val progress = backProgress.value
                    scaleX = 1f - (progress * 0.08f)
                    scaleY = 1f - (progress * 0.08f)
                    alpha = 1f - (progress * 0.15f)
                    translationX = progress * translationXMax
                }
        ) {
            AnimatedContent(
                targetState = current,
            transitionSpec = {
                // Material-style layered push: the screen on top travels the full width while
                // the one underneath only drifts a third of it, so navigation reads as depth
                // (a card sliding over a surface) rather than two flat pages scrolling by.
                // Deeper routes always render on top, which is what makes the back gesture
                // look like the top sheet sliding away to reveal the screen below.
                val forward = targetState.level() >= initialState.level()
                val slide = tween<IntOffset>(Motion.Enter, easing = Motion.EmphasizedDecelerate)
                (if (forward) {
                    slideInHorizontally(slide) { it } togetherWith slideOutHorizontally(slide) { -it / 3 }
                } else {
                    slideInHorizontally(slide) { -it / 3 } togetherWith slideOutHorizontally(slide) { it }
                }).apply { targetContentZIndex = targetState.level().toFloat() }
            },
            label = "nav",
        ) { route ->
            stateHolder.SaveableStateProvider(route.saveKey()) {
                when (route) {
                    Route.Home -> HomeScreen(
                        viewModel = viewModel,
                        onOpenAlbum = { navigate(Route.AlbumDetail(it)) },
                        onOpenSettings = { navigate(Route.Settings) },
                    )

                    is Route.AlbumDetail -> AlbumScreen(
                        viewModel = viewModel,
                        album = route.album,
                        onBack = { pop() },
                        onStartSorting = { navigate(Route.Deck) },
                    )

                    Route.Deck -> SwipeDeckScreen(
                        viewModel = viewModel,
                        deckActions = deckActions,
                        favoritesEnabled = favoritesEnabled,
                        onOpenBin = { navigate(Route.Bin) },
                        onBack = { pop() },
                    )

                    Route.Bin ->
                        if (BuildConfig.IS_FULL) {
                            // Full's bin button shows the system trash, not an app bin.
                            FullTrashScreen(
                                viewModel = viewModel,
                                trash = trashActions,
                                onBack = { pop() },
                                onOpenItem = { navigate(Route.TrashDetail(it.id)) },
                            )
                        } else {
                            BinScreen(
                                viewModel = viewModel,
                                onBack = { pop() },
                                onOpenItem = { navigate(Route.BinDetail(it.id)) },
                            )
                        }

                    is Route.BinDetail -> BinDetailScreen(
                        viewModel = viewModel,
                        startId = route.startId,
                        binActions = binActions,
                        onBack = { pop() },
                    )

                    is Route.TrashDetail -> TrashDetailScreen(
                        viewModel = viewModel,
                        startId = route.startId,
                        trash = trashActions,
                        onBack = { pop() },
                    )

                    Route.Settings -> SettingsScreen(
                        viewModel = viewModel,
                        onBack = { pop() },
                        onOpenTheme = { navigate(Route.ThemeSettings) },
                        onOpenJxl = { navigate(Route.JxlSettings) },
                    )

                    Route.ThemeSettings -> ThemeSettingsScreen(
                        viewModel = viewModel,
                        onBack = { pop() },
                    )

                    Route.JxlSettings -> JxlSettingsScreen(
                        viewModel = viewModel,
                        onBack = { pop() },
                    )
                }
            }
        }
        }

        FloatingActionDock(
            modifier = Modifier.align(Alignment.BottomCenter),
            mode = dockMode,
            manualSelection = ui.manualSelectionActive,
            markedCount = ui.markedCount,
            // In Full the home/browse bin button reports the SYSTEM trash, not an app bin.
            markedPhotos = if (BuildConfig.IS_FULL) trashPhotos else ui.markedPhotos,
            markedVideos = if (BuildConfig.IS_FULL) trashVideos else ui.markedVideos,
            markedBytes = if (BuildConfig.IS_FULL) trashBytes else ui.markedBytes,
            startEnabled = startEnabled,
            sortEnabled = deckActions.enabled,
            onOpenBin = { navigate(Route.Bin) },
            onStartSorting = onStart,
            onReject = { deckActions.onReject() },
            onAccept = { deckActions.onAccept() },
            onTrash = { viewModel.requestDeleteMarked() },
            onMoveToSystemTrash = { viewModel.requestTrashMarked() },
            onRestoreAll = { viewModel.restoreAll() },
            onMarkDelete = { viewModel.markSelectedDelete() },
            onMarkKeep = { viewModel.markSelectedKeep() },
            onMarkFavorite = { viewModel.markSelectedFavorite() },
            onClearSelectedStatus = { viewModel.clearSelectedStatus() },
            binItem = binActions,
            trash = trashActions,
            favoritesEnabled = favoritesEnabled,
        )

        // In-app confirmation for delete / move-to-trash, shown only when MANAGE_MEDIA is granted
        // (which makes the system request skip its own dialog). Without it, the system confirms.
        val confirm by viewModel.confirmRequest.collectAsStateWithLifecycle()
        confirm?.let { request ->
            RemovalConfirmDialog(
                request = request,
                onConfirm = { viewModel.confirmRemoval() },
                onDismiss = { viewModel.cancelRemoval() },
            )
        }
    }
    }
}

@Composable
private fun RemovalConfirmDialog(request: ConfirmRequest, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                if (request.permanent) Icons.Filled.DeleteForever else Icons.Filled.Delete,
                contentDescription = null,
            )
        },
        title = {
            Text(stringResource(if (request.permanent) R.string.confirm_delete_title else R.string.confirm_trash_title))
        },
        text = {
            Column {
                Text(
                    text = pluralStringResource(R.plurals.items, request.count, request.count) +
                        "  ·  " + formatSize(request.sizeBytes),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(if (request.permanent) R.string.confirm_delete_message else R.string.confirm_trash_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(if (request.permanent) R.string.confirm_delete_action else R.string.confirm_trash_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun mediaPermissions(): Array<String> = buildList {
    add(Manifest.permission.READ_MEDIA_IMAGES)
    add(Manifest.permission.READ_MEDIA_VIDEO)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    }
}.toTypedArray()

internal fun Context.hasMediaAccess(): Boolean {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    if (granted(Manifest.permission.READ_MEDIA_IMAGES) && granted(Manifest.permission.READ_MEDIA_VIDEO)) {
        return true
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    ) {
        return true
    }
    return false
}
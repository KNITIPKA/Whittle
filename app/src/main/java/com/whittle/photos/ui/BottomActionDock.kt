package com.whittle.photos.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whittle.photos.BuildConfig
import com.whittle.photos.R
import com.whittle.photos.theme.DeleteRed
import com.whittle.photos.theme.Motion
import com.whittle.photos.theme.deleteContainer
import com.whittle.photos.theme.deleteOnContainer
import com.whittle.photos.theme.favoriteContainer
import com.whittle.photos.theme.favoriteOnContainer
import com.whittle.photos.theme.keepContainer
import com.whittle.photos.theme.keepOnContainer

/** Height the dock occupies above the navigation-bar inset; screens reserve this much padding. */
private val DockButtonHeight = 62.dp
private val DockPadTop = 12.dp
private val DockPadBottom = 18.dp
private val DockHorizontalPad = 18.dp
private val DockGap = 10.dp

// The signature button shape: generously rounded on the outside, nearly square where the two
// halves meet, so the pair reads as one cohesive control split down the middle.
private val OuterCorner = 22.dp
private val InnerCorner = 7.dp
val DockContentHeight: Dp = DockButtonHeight + DockPadTop + DockPadBottom

/** Which face the persistent dock shows. */
enum class DockMode { Hidden, Browse, Sort, Bin, BinItem, Select, Trash }

/**
 * Feeds the persistent dock the system-trash actions (Whittle Full's bin). The trash screens
 * compute their own context-aware labels (e.g. "Restore all" vs "Restore 3") and set them here,
 * so the dock just renders a Restore | Delete pair and forwards the taps.
 */
@Stable
class TrashActions {
    var leftLabel by mutableStateOf("")
    var rightLabel by mutableStateOf("")
    var onLeft: () -> Unit = {}
    var onRight: () -> Unit = {}
}

/**
 * Lets the deck screen feed its swipe actions to the dock, which lives above the
 * navigation animation. The deck rewires these whenever its top card changes.
 */
@Stable
class DeckActions {
    var enabled by mutableStateOf(false)
    var onReject: () -> Unit = {}
    var onAccept: () -> Unit = {}
}

/**
 * Lets the bin's full-screen viewer feed the dock the Delete / Restore actions for whichever
 * photo is currently open, so the same persistent bar drives them (rewired as you page).
 */
@Stable
class BinItemActions {
    var onDelete: () -> Unit = {}
    var onRestore: () -> Unit = {}
}

/**
 * The single persistent pair of bottom buttons, shared across Home, Album, the swipe deck and
 * the bin. It floats above the screen-switching animation so it never moves with the content,
 * and morphs in place between its three faces — colours and labels cross-dissolving on one
 * clock while the split-button shape stays put:
 *  - Browse → Bin + Start sorting
 *  - Sort   → Delete + Keep
 *  - Bin    → Delete (the whole batch) + Move to trash + Restore all (3, morphed)
 *  - Select → Mark for deletion + Keep + Favourite (3, morphed) — applied to the selection
 */
@Composable
fun FloatingActionDock(
    mode: DockMode,
    manualSelection: Boolean = false,
    markedCount: Int,
    markedPhotos: Int,
    markedVideos: Int,
    markedBytes: Long,
    startEnabled: Boolean,
    sortEnabled: Boolean,
    onOpenBin: () -> Unit,
    onStartSorting: () -> Unit,
    onReject: () -> Unit,
    onAccept: () -> Unit,
    onTrash: () -> Unit,
    onMoveToSystemTrash: () -> Unit,
    onRestoreAll: () -> Unit,
    onMarkDelete: () -> Unit,
    onMarkKeep: () -> Unit,
    onMarkFavorite: () -> Unit,
    onClearSelectedStatus: () -> Unit,
    binItem: BinItemActions,
    trash: TrashActions,
    favoritesEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    // Keep showing the last real face while sliding out, so hiding never flashes a colour change.
    var lastShown by remember { mutableStateOf(if (mode == DockMode.Hidden) DockMode.Browse else mode) }
    LaunchedEffect(mode) { if (mode != DockMode.Hidden) lastShown = mode }
    val face = if (mode == DockMode.Hidden) lastShown else mode

    // Springs up from below with a hint of overshoot — a physical object catching the screen.
    val appear by animateFloatAsState(
        targetValue = if (mode == DockMode.Hidden) 0f else 1f,
        animationSpec = Motion.spatial(),
        label = "dockAppear",
    )

    val haptics = rememberAppHaptics()

    // Target colours per face; animateColorAsState blends them so a face change is one smooth
    // colour wash rather than a hard cut.
    // Left button is red whenever it's a delete action: bin delete, or bin-item delete.
    val redLeft = face == DockMode.Bin || face == DockMode.BinItem
    val leftContainerTarget = when (face) {
        DockMode.Bin, DockMode.BinItem -> DeleteRed
        DockMode.Select -> MaterialTheme.colorScheme.surfaceContainerHigh
        // Trash: left is Restore (a calm secondary tone, not a destructive red).
        DockMode.Trash -> MaterialTheme.colorScheme.secondaryContainer
        else -> deleteContainer()
    }
    val leftContentTarget = when (face) {
        DockMode.Bin, DockMode.BinItem -> Color.White
        DockMode.Select -> MaterialTheme.colorScheme.onSurfaceVariant
        DockMode.Trash -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> deleteOnContainer()
    }
    val rightContainerTarget = when (face) {
        DockMode.Sort -> keepContainer()
        DockMode.Bin, DockMode.BinItem -> MaterialTheme.colorScheme.secondaryContainer
        DockMode.Select -> keepContainer()
        // Trash: right is the destructive Empty/Delete-forever.
        DockMode.Trash -> DeleteRed
        else -> MaterialTheme.colorScheme.primary
    }
    val rightContentTarget = when (face) {
        DockMode.Sort -> keepOnContainer()
        DockMode.Bin, DockMode.BinItem -> MaterialTheme.colorScheme.onSecondaryContainer
        DockMode.Select -> keepOnContainer()
        DockMode.Trash -> Color.White
        else -> MaterialTheme.colorScheme.onPrimary
    }
    val colorSpec = tween<Color>(Motion.Fast, easing = Motion.Standard)
    val leftColor by animateColorAsState(leftContainerTarget, colorSpec, label = "leftColor")
    val leftContent by animateColorAsState(leftContentTarget, colorSpec, label = "leftContent")
    val rightColor by animateColorAsState(rightContainerTarget, colorSpec, label = "rightColor")
    val rightContent by animateColorAsState(rightContentTarget, colorSpec, label = "rightContent")

    // How "split" the dock is: 0 = the usual two-button pair, 1 = three or four buttons
    // (the bin's actions, or the selection's mark-as delete/keep/favourite/clear).
    val split by animateFloatAsState(
        targetValue = if (face == DockMode.Bin || face == DockMode.Select) 1f else 0f,
        animationSpec = tween(Motion.Enter, easing = Motion.EmphasizedDecelerate),
        label = "dockSplit",
    )

    val leftEnabled = if (mode == DockMode.Sort) sortEnabled else true
    val rightEnabled = when (mode) {
        DockMode.Browse -> startEnabled
        DockMode.Sort -> sortEnabled
        else -> true
    }
    val leftClick: () -> Unit = when (mode) {
        DockMode.Sort -> onReject
        DockMode.Bin -> ({ haptics.heavy(); onTrash() })
        DockMode.BinItem -> ({ haptics.heavy(); binItem.onDelete() })
        DockMode.Select -> ({ haptics.tick(); onClearSelectedStatus() })
        DockMode.Trash -> ({ haptics.tick(); trash.onLeft() })
        else -> onOpenBin
    }
    // Holding Delete while sorting is a shortcut into the bin (to review what you've marked).
    val leftLongClick: (() -> Unit)? = if (mode == DockMode.Sort) ({ haptics.tick(); onOpenBin() }) else null
    val rightClick: () -> Unit = when (mode) {
        DockMode.Sort -> onAccept
        DockMode.Bin -> onRestoreAll
        // Wrap in a lambda so it reads the LATEST action at click time. binItem.onRestore is
        // rewired as you page through the bin, but the dock doesn't recompose on a page swipe —
        // capturing it directly would restore a stale (already-shown) photo, or seem to do nothing.
        DockMode.BinItem -> ({ binItem.onRestore() })
        DockMode.Select -> ({ haptics.tick(); onMarkKeep() })
        // Wrapped so it reads the latest label/callback at click time (set per recomposition).
        DockMode.Trash -> ({ haptics.heavy(); trash.onRight() })
        else -> onStartSorting
    }

    // Fully hidden: emit nothing so the dock can't intercept touches on dock-less screens.
    // (All state hooks above run unconditionally; only the UI emission is skipped.)
    if (appear <= 0.001f) return

    val leftShape = RoundedCornerShape(topStart = OuterCorner, bottomStart = OuterCorner, topEnd = InnerCorner, bottomEnd = InnerCorner)
    val midShape = RoundedCornerShape(InnerCorner)
    val rightShape = RoundedCornerShape(topStart = InnerCorner, bottomStart = InnerCorner, topEnd = OuterCorner, bottomEnd = OuterCorner)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear.coerceIn(0f, 1f)
                translationY = (1f - appear) * (DockContentHeight + 40.dp).toPx()
            },
    ) {
        // Soft fade so list content dissolves under the floating buttons instead of being clipped
        // by a bar. Skipped over full-screen media (the bin viewer), where a fade to the app
        // background would just be an odd band across the photo.
        if (face != DockMode.BinItem) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.55f to MaterialTheme.colorScheme.background.copy(alpha = 0.85f),
                            1f to MaterialTheme.colorScheme.background,
                        ),
                    ),
            )
        }

        // Always Slot 1 and Slot 4; Slots 2 and 3 grow when splitFraction > 0.
        val splitFraction = split.coerceIn(0f, 1f)
        val isSelect = face == DockMode.Select
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = DockHorizontalPad, end = DockHorizontalPad, top = DockPadTop, bottom = DockPadBottom),
        ) {
            // LEFT (Slot 1)
            DockHalf(
                enabled = leftEnabled,
                onClick = leftClick,
                onLongClick = leftLongClick,
                color = withDisabled(leftColor, leftEnabled),
                contentColor = withDisabled(leftContent, leftEnabled),
                shape = leftShape,
                modifier = Modifier.weight(1f),
            ) {
                AnimatedContent(targetState = face, transitionSpec = labelSpec(), label = "leftLabel") { f ->
                    when (f) {
                        DockMode.Sort -> DockLabel(Icons.Filled.Delete, stringResource(if (BuildConfig.IS_FULL) R.string.full_dock_trash else R.string.dock_delete))
                        DockMode.BinItem -> DockLabel(Icons.Filled.DeleteForever, stringResource(R.string.dock_delete))
                        DockMode.Bin -> DockLabelStacked(Icons.Filled.DeleteForever, stringResource(R.string.dock_delete))
                        DockMode.Select -> DockLabelStacked(Icons.Filled.Restore, stringResource(R.string.action_clear))
                        DockMode.Trash -> DockLabel(Icons.Filled.Restore, trash.leftLabel)
                        else -> BinDockLabel(markedPhotos, markedVideos, markedBytes)
                    }
                }
            }

            // MIDDLE-LEFT (Slot 2) — "move to system trash" in bin; "favorite" in select.
            // The select-mode favourite button is hidden when the favourite feature is off.
            if (splitFraction > 0.001f && !(isSelect && !favoritesEnabled)) {
                Spacer(Modifier.width(DockGap * splitFraction))
                DockHalf(
                    enabled = true,
                    onClick = { if (isSelect) { haptics.tick(); onMarkFavorite() } else { haptics.heavy(); onMoveToSystemTrash() } },
                    onLongClick = null,
                    color = if (isSelect) favoriteContainer() else deleteContainer(),
                    contentColor = if (isSelect) favoriteOnContainer() else deleteOnContainer(),
                    shape = midShape,
                    modifier = Modifier.weight(splitFraction).graphicsLayer { alpha = splitFraction },
                ) {
                    if (isSelect) {
                        DockLabelStacked(Icons.Filled.Star, stringResource(R.string.dock_favorite))
                    } else {
                        DockLabelStacked(Icons.Filled.Delete, stringResource(R.string.dock_trash))
                    }
                }
            }

            // MIDDLE-RIGHT (Slot 3) — "delete" in select mode only.
            if (isSelect && splitFraction > 0.001f) {
                Spacer(Modifier.width(DockGap * splitFraction))
                DockHalf(
                    enabled = true,
                    onClick = { haptics.heavy(); onMarkDelete() },
                    onLongClick = null,
                    color = DeleteRed,
                    contentColor = Color.White,
                    shape = midShape,
                    modifier = Modifier.weight(splitFraction).graphicsLayer { alpha = splitFraction },
                ) {
                    // In Full the select-mode "delete" moves the selection to the system trash.
                    DockLabelStacked(Icons.Filled.Delete, stringResource(if (BuildConfig.IS_FULL) R.string.full_dock_trash else R.string.dock_delete))
                }
            }

            Spacer(Modifier.width(DockGap))

            // RIGHT (Slot 4)
            DockHalf(
                enabled = rightEnabled,
                onClick = rightClick,
                onLongClick = null,
                color = withDisabled(rightColor, rightEnabled),
                contentColor = withDisabled(rightContent, rightEnabled),
                shape = rightShape,
                modifier = Modifier.weight(1f),
            ) {
                AnimatedContent(targetState = face, transitionSpec = labelSpec(), label = "rightLabel") { f ->
                    when (f) {
                        DockMode.Sort -> DockLabel(Icons.Filled.Check, stringResource(R.string.dock_keep))
                        DockMode.BinItem -> DockLabel(Icons.Filled.Restore, stringResource(R.string.dock_restore))
                        DockMode.Bin -> DockLabelStacked(Icons.Filled.Restore, stringResource(R.string.dock_restore))
                        DockMode.Select -> DockLabelStacked(Icons.Filled.Check, stringResource(R.string.dock_keep))
                        DockMode.Trash -> DockLabel(Icons.Filled.DeleteForever, trash.rightLabel)
                        else -> {
                            if (manualSelection) {
                                DockLabel(Icons.Filled.DoneAll, stringResource(R.string.action_select_all))
                            } else {
                                DockLabel(Icons.Filled.Style, stringResource(R.string.dock_sort))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Icon stacked over a short label, for the narrow three-up bin actions where a side-by-side
 * icon + word would overflow in the longer-worded languages.
 */
@Composable
private fun DockLabelStacked(icon: ImageVector, text: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(
            // labelSmall (not Medium) so the longest words — e.g. German "Wiederherstellen" —
            // still fit a one-third-width segment without ellipsizing.
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Soft scale-fade for swapping a button's label, instead of a hard cut. */
private fun labelSpec(): androidx.compose.animation.AnimatedContentTransitionScope<DockMode>.() -> androidx.compose.animation.ContentTransform = {
    (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.86f)) togetherWith
        (fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.86f))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockHalf(
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    color: Color,
    contentColor: Color,
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Press feedback: the button dips slightly under the finger and springs back, so taps
    // feel physical and immediate instead of just flashing a ripple.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = Motion.spatial(),
        label = "dockPress",
    )
    Surface(
        shape = shape,
        color = color,
        contentColor = contentColor,
        modifier = modifier
            .height(DockButtonHeight)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .combinedClickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    enabled = enabled,
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

/** Icon + label as one tight, centred group. */
@Composable
private fun DockLabel(icon: ImageVector, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        DockText(text)
    }
}

/**
 * The browse-mode bin button: trash icon + how much is marked for deletion — photo and
 * video counts on top, total size beneath. Falls back to a plain "Bin" when nothing's marked.
 */
@Composable
private fun BinDockLabel(photos: Int, videos: Int, bytes: Long) {
    if (photos == 0 && videos == 0) {
        DockLabel(Icons.Filled.Delete, stringResource(R.string.dock_bin))
        return
    }
    val counts = buildList {
        if (photos > 0) add(pluralStringResource(R.plurals.photos, photos, photos))
        if (videos > 0) add(pluralStringResource(R.plurals.videos, videos, videos))
    }.joinToString(" · ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(24.dp))
        Column {
            // Auto-sizing so a big tally ("562 photos · 56 videos") shrinks to fit the
            // half-width button instead of getting chopped to "56 vid…".
            BasicText(
                text = counts,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    color = LocalContentColor.current,
                ),
            )
            Text(
                text = formatSize(bytes),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DockText(text: String) {
    // Uppercase reads as a deliberate, premium action label. Auto-sizing (16sp down to 10sp)
    // guarantees even the longest localised labels ("ПОВЕРНУТИ ВСІ", German compounds) fit a
    // half-button without ever ellipsizing.
    BasicText(
        text = text.uppercase(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 16.sp, stepSize = 0.5.sp),
        style = MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.3.sp,
            color = LocalContentColor.current,
        ),
    )
}

private fun withDisabled(color: Color, enabled: Boolean): Color =
    if (enabled) color else color.copy(alpha = color.alpha * 0.4f)

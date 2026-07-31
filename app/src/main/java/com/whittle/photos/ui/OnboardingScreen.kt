package com.whittle.photos.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoneyOff
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.whittle.photos.R
import com.whittle.photos.theme.deleteContainer
import com.whittle.photos.theme.deleteOnContainer
import com.whittle.photos.theme.favoriteContainer
import com.whittle.photos.theme.favoriteOnContainer
import com.whittle.photos.theme.keepContainer
import com.whittle.photos.theme.keepOnContainer

private data class Gesture(val icon: ImageVector, val container: Color, val onContainer: Color, val text: String)
private data class Promise(val icon: ImageVector, val label: String)

/**
 * First-run wizard, three steps:
 *  0 — how the app works (gestures + privacy promises),
 *  1 — the safe media permission (needed to show, delete, and trash photos),
 *  2 — the optional MANAGE_MEDIA grant that lets swipe-up favourite photos in the system gallery.
 * Step 2 can be skipped ("use without favourites"); [onFinish] ends onboarding either way.
 */
@Composable
fun OnboardingScreen(
    hasMediaAccess: Boolean,
    canManageMedia: Boolean,
    onRequestMediaAccess: () -> Unit,
    onRequestManageMedia: () -> Unit,
    onFinish: () -> Unit,
) {
    var step by rememberSaveable { mutableStateOf(0) }
    when (step) {
        0 -> IntroStep(onContinue = { step = 1 })
        1 -> SafePermissionStep(
            hasMediaAccess = hasMediaAccess,
            onGrant = onRequestMediaAccess,
            onContinue = { step = 2 },
        )
        else -> ManageMediaStep(
            canManageMedia = canManageMedia,
            onGrant = onRequestManageMedia,
            onContinueWithout = onFinish,
            onDone = onFinish,
        )
    }
}

/**
 * Whittle Full onboarding: a SINGLE screen — instructions for the direct-action gestures plus one
 * adaptive button that walks through the two grants (photo access, then Media management). Full
 * needs both, so the button keeps asking until both are granted, then becomes "Get started".
 */
@Composable
fun FullOnboardingScreen(
    hasMediaAccess: Boolean,
    canManageMedia: Boolean,
    onRequestMediaAccess: () -> Unit,
    onRequestManageMedia: () -> Unit,
    onFinish: () -> Unit,
) {
    val gestures = listOf(
        Gesture(Icons.Filled.Delete, deleteContainer(), deleteOnContainer(), stringResource(R.string.full_gesture_trash)),
        Gesture(Icons.Filled.Check, keepContainer(), keepOnContainer(), stringResource(R.string.full_gesture_skip)),
        Gesture(Icons.Filled.Star, favoriteContainer(), favoriteOnContainer(), stringResource(R.string.gesture_favorite)),
        Gesture(Icons.AutoMirrored.Filled.Undo, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, stringResource(R.string.gesture_undo)),
    )
    val appear by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "fullAppear",
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppHero(modifier = Modifier.scale(0.9f + 0.1f * appear))
        Spacer(Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.full_onboarding_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.full_onboarding_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        SectionLabel(stringResource(R.string.onboarding_how_it_works))
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            gestures.forEach { GestureRow(it) }
        }
        Spacer(Modifier.height(20.dp))
        // The grant explainer + checklist, until both permissions are in place.
        if (!hasMediaAccess || !canManageMedia) {
            Text(
                text = stringResource(R.string.full_onboarding_grant_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
        }
        when {
            !hasMediaAccess ->
                PrimaryButton(text = stringResource(R.string.action_allow_access), onClick = onRequestMediaAccess)
            !canManageMedia ->
                PrimaryButton(text = stringResource(R.string.onboarding_manage_grant), onClick = onRequestManageMedia)
            else -> {
                GrantedHint(stringResource(R.string.onboarding_manage_granted))
                Spacer(Modifier.height(12.dp))
                PrimaryButton(text = stringResource(R.string.full_get_started), onClick = onFinish)
            }
        }
    }
}

@Composable
private fun IntroStep(onContinue: () -> Unit) {
    val gestures = listOf(
        Gesture(Icons.Filled.Check, keepContainer(), keepOnContainer(), stringResource(R.string.gesture_keep)),
        Gesture(Icons.Filled.Delete, deleteContainer(), deleteOnContainer(), stringResource(R.string.gesture_bin)),
        Gesture(Icons.Filled.Star, favoriteContainer(), favoriteOnContainer(), stringResource(R.string.gesture_favorite)),
        Gesture(Icons.AutoMirrored.Filled.Undo, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, stringResource(R.string.gesture_undo)),
    )
    val promises = listOf(
        Promise(Icons.Filled.Code, stringResource(R.string.promise_open_source)),
        Promise(Icons.Filled.MoneyOff, stringResource(R.string.promise_no_fees)),
        Promise(Icons.Filled.Lock, stringResource(R.string.promise_offline)),
    )

    val appear by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "appear",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppHero(modifier = Modifier.scale(0.9f + 0.1f * appear))

        Spacer(Modifier.height(18.dp))

        Text(
            text = stringResource(R.string.onboarding_welcome),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.onboarding_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(24.dp))

        SectionLabel(stringResource(R.string.onboarding_how_it_works))
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            gestures.forEach { GestureRow(it) }
        }

        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            promises.forEach { PromiseBadge(modifier = Modifier.weight(1f), promise = it) }
        }

        Spacer(Modifier.height(26.dp))

        PrimaryButton(text = stringResource(R.string.onboarding_continue), onClick = onContinue)
    }
}

@Composable
private fun SafePermissionStep(hasMediaAccess: Boolean, onGrant: () -> Unit, onContinue: () -> Unit) {
    StepScaffold(
        icon = Icons.Filled.PhotoLibrary,
        iconTint = MaterialTheme.colorScheme.primary,
        title = stringResource(R.string.onboarding_perm_title),
        body = stringResource(R.string.onboarding_perm_body),
    ) {
        if (hasMediaAccess) {
            GrantedHint(stringResource(R.string.onboarding_perm_granted))
            Spacer(Modifier.height(12.dp))
            PrimaryButton(text = stringResource(R.string.onboarding_continue), onClick = onContinue)
        } else {
            PrimaryButton(text = stringResource(R.string.action_allow_access), onClick = onGrant)
        }
    }
}

@Composable
private fun ManageMediaStep(
    canManageMedia: Boolean,
    onGrant: () -> Unit,
    onContinueWithout: () -> Unit,
    onDone: () -> Unit,
) {
    StepScaffold(
        icon = Icons.Filled.Star,
        iconTint = com.whittle.photos.theme.FavoriteGold,
        title = stringResource(R.string.onboarding_manage_title),
        body = stringResource(R.string.onboarding_manage_body),
    ) {
        if (canManageMedia) {
            GrantedHint(stringResource(R.string.onboarding_manage_granted))
            Spacer(Modifier.height(12.dp))
            PrimaryButton(text = stringResource(R.string.onboarding_continue), onClick = onDone)
        } else {
            PrimaryButton(text = stringResource(R.string.onboarding_manage_grant), onClick = onGrant)
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onContinueWithout,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.onboarding_manage_skip), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Shared layout for the two permission steps: a big icon, a title, an explanatory paragraph,
 *  and a [buttons] block pinned visually beneath. */
@Composable
private fun StepScaffold(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    body: String,
    buttons: @Composable ColumnScope.() -> Unit,
) {
    val appear by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "stepAppear",
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .scale(0.9f + 0.1f * appear)
                .size(96.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        buttons()
    }
}

@Composable
private fun GrantedHint(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Filled.Check,
            contentDescription = null,
            tint = com.whittle.photos.theme.KeepGreen,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(vertical = 14.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun GestureRow(gesture: Gesture) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(gesture.container, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(gesture.icon, contentDescription = null, tint = gesture.onContainer, modifier = Modifier.size(23.dp))
        }
        Spacer(Modifier.size(16.dp))
        Text(
            text = gesture.text,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** One compact reassurance: an icon over a short label, three across in a row. */
@Composable
private fun PromiseBadge(modifier: Modifier, promise: Promise) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                promise.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = promise.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AppHero(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(96.dp)
            .background(
                // Match the launcher icon's dark background so the hero reads as the same logo.
                brush = Brush.linearGradient(listOf(Color(0xFF20202A), Color(0xFF101015))),
                shape = RoundedCornerShape(28.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(96.dp),
        )
    }
}

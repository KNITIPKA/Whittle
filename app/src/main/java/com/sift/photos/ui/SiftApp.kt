package com.sift.photos.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sift.photos.SiftViewModel

private enum class Screen { NeedReadPermission, NeedManageMedia, Deck }

@Composable
fun SiftApp(viewModel: SiftViewModel = viewModel()) {
    val context = LocalContext.current

    var hasReadPermission by remember { mutableStateOf(context.hasReadImagesPermission()) }
    var canManageMedia by remember { mutableStateOf(viewModel.canManageMedia()) }
    var manageMediaSkipped by rememberSaveable { mutableStateOf(false) }

    val readPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasReadPermission = granted }

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> viewModel.onTrashCompleted(result.resultCode == Activity.RESULT_OK) }

    // Trash requests are launched here; results flow back into the view model.
    LaunchedEffect(Unit) {
        viewModel.trashRequests.collect { sender ->
            trashLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    // Re-check permissions whenever the app resumes (the user may have toggled
    // a setting in the system Settings app and returned).
    LifecycleResumeEffect(Unit) {
        hasReadPermission = context.hasReadImagesPermission()
        canManageMedia = viewModel.canManageMedia()
        onPauseOrDispose { }
    }

    val screen = when {
        !hasReadPermission -> Screen.NeedReadPermission
        !canManageMedia && !manageMediaSkipped -> Screen.NeedManageMedia
        else -> Screen.Deck
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                fadeIn(tween(320)) togetherWith fadeOut(tween(220))
            },
            label = "screen",
        ) { target ->
            when (target) {
                Screen.NeedReadPermission -> OnboardingScreen(
                    step = OnboardingStep.ReadPermission,
                    onPrimaryAction = {
                        readPermissionLauncher.launch(Manifest.permission.READ_MEDIA_IMAGES)
                    },
                )

                Screen.NeedManageMedia -> OnboardingScreen(
                    step = OnboardingStep.ManageMedia,
                    onPrimaryAction = { context.openManageMediaSettings() },
                    onSecondaryAction = { manageMediaSkipped = true },
                )

                Screen.Deck -> {
                    LaunchedEffect(Unit) { viewModel.loadIfNeeded() }
                    SwipeDeckScreen(viewModel)
                }
            }
        }
    }
}

private fun Context.hasReadImagesPermission(): Boolean =
    ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.READ_MEDIA_IMAGES,
    ) == PackageManager.PERMISSION_GRANTED

private fun Context.openManageMediaSettings() {
    val intent = Intent(
        Settings.ACTION_REQUEST_MANAGE_MEDIA,
        Uri.fromParts("package", packageName, null),
    )
    runCatching { startActivity(intent) }
        .onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA)) }
        }
}

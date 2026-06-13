package com.sift.photos.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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

@Composable
fun SiftApp(viewModel: SiftViewModel = viewModel()) {
    val context = LocalContext.current

    var hasMediaAccess by remember { mutableStateOf(context.hasMediaAccess()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { hasMediaAccess = context.hasMediaAccess() }

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> viewModel.onTrashCompleted(result.resultCode == Activity.RESULT_OK) }

    LaunchedEffect(Unit) {
        viewModel.trashRequests.collect { sender ->
            trashLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    LifecycleResumeEffect(Unit) {
        hasMediaAccess = context.hasMediaAccess()
        onPauseOrDispose { }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        AnimatedContent(
            targetState = hasMediaAccess,
            transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(220)) },
            label = "access",
        ) { granted ->
            if (!granted) {
                OnboardingScreen(
                    onPrimaryAction = { permissionLauncher.launch(mediaPermissions()) },
                )
            } else {
                LaunchedEffect(Unit) { viewModel.loadIfNeeded() }
                MainContent(viewModel)
            }
        }
    }
}

@Composable
private fun MainContent(viewModel: SiftViewModel) {
    var showBin by rememberSaveable { mutableStateOf(false) }

    AnimatedContent(
        targetState = showBin,
        transitionSpec = {
            if (targetState) {
                (slideInHorizontally { it } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 4 } + fadeOut())
            } else {
                (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally { it } + fadeOut())
            }
        },
        label = "bin",
    ) { bin ->
        if (bin) {
            BinScreen(viewModel = viewModel, onBack = { showBin = false })
        } else {
            SwipeDeckScreen(viewModel = viewModel, onOpenBin = { showBin = true })
        }
    }
}

private fun mediaPermissions(): Array<String> = buildList {
    add(Manifest.permission.READ_MEDIA_IMAGES)
    add(Manifest.permission.READ_MEDIA_VIDEO)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    }
}.toTypedArray()

private fun Context.hasMediaAccess(): Boolean {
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

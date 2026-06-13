package com.sift.photos.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sift.photos.R

enum class OnboardingStep { ReadPermission, ManageMedia }

private data class Feature(val icon: ImageVector, val tint: Color, val text: String)

@Composable
fun OnboardingScreen(
    step: OnboardingStep,
    onPrimaryAction: () -> Unit,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val title: String
    val subtitle: String
    val features: List<Feature>
    val primaryLabel: String
    val secondaryLabel: String?

    when (step) {
        OnboardingStep.ReadPermission -> {
            title = "Welcome to Sift"
            subtitle = "Tidy up your camera roll like a deck of cards. " +
                "Swipe to keep the good ones and bin the rest."
            features = listOf(
                Feature(Icons.Filled.Check, MaterialTheme.colorScheme.primary, "Swipe right to keep a photo"),
                Feature(Icons.Filled.Delete, MaterialTheme.colorScheme.primary, "Swipe left to mark it for the bin"),
                Feature(Icons.Filled.Lock, MaterialTheme.colorScheme.primary, "Fully offline — your photos never leave the device"),
            )
            primaryLabel = "Get started"
            secondaryLabel = null
        }

        OnboardingStep.ManageMedia -> {
            title = "One quick switch"
            subtitle = "Allow Sift to manage your media so marked photos slide " +
                "straight into the bin — no confirmation pop-up for every batch."
            features = listOf(
                Feature(Icons.Filled.Delete, MaterialTheme.colorScheme.primary, "Delete in one tap, no interruptions"),
                Feature(Icons.Filled.CheckCircle, MaterialTheme.colorScheme.primary, "Stays recoverable in Google Photos for 30 days"),
                Feature(Icons.Filled.Settings, MaterialTheme.colorScheme.primary, "Turn on “Allow access to manage media” on the next screen"),
            )
            primaryLabel = "Open settings"
            secondaryLabel = "Not now"
        }
    }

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
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(24.dp))

        AppHero(
            modifier = Modifier.scale(0.9f + 0.1f * appear),
        )

        Spacer(Modifier.height(40.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(36.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            features.forEach { FeatureRow(it) }
        }

        Spacer(Modifier.height(44.dp))

        Button(
            onClick = onPrimaryAction,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            shape = RoundedCornerShape(18.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
        ) {
            Text(primaryLabel, style = MaterialTheme.typography.titleMedium)
        }

        if (secondaryLabel != null && onSecondaryAction != null) {
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = onSecondaryAction,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(secondaryLabel, style = MaterialTheme.typography.titleMedium)
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun AppHero(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(132.dp)
            .background(
                brush = Brush.linearGradient(
                    listOf(Color(0xFF7C6CFF), Color(0xFF3F2FB8)),
                ),
                shape = RoundedCornerShape(38.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(132.dp),
        )
    }
}

@Composable
private fun FeatureRow(feature: Feature) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = feature.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.size(16.dp))
        Text(
            text = feature.text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

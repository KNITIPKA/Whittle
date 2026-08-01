package com.whittle.photos.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.whittle.photos.R
import com.whittle.photos.WhittleViewModel
import com.whittle.photos.data.AppSettings
import com.whittle.photos.data.ThemeMode

private val GroupShape = RoundedCornerShape(24.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: WhittleViewModel, onBack: () -> Unit, onOpenTheme: () -> Unit, onOpenJxl: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val favoritesEnabled by viewModel.favoritesEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val version = remember {
        runCatching {
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
                .versionName
        }.getOrNull().orEmpty()
    }
    val currentLanguage = context.currentAppLanguage()
    var languageMenuOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                title = { Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge) },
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
            SettingsGroup(title = stringResource(R.string.settings_group_general)) {
                SettingsRow(
                    icon = Icons.Filled.Palette,
                    title = stringResource(R.string.settings_theme),
                    subtitle = themeSummary(settings),
                    onClick = onOpenTheme,
                )
                RowDivider()
                Box {
                    SettingsRow(
                        icon = Icons.Filled.Translate,
                        title = stringResource(R.string.settings_language),
                        subtitle = languageLabel(currentLanguage),
                        onClick = { languageMenuOpen = true },
                    )
                    DropdownMenu(expanded = languageMenuOpen, onDismissRequest = { languageMenuOpen = false }) {
                        AppLanguage.entries.forEach { language ->
                            LanguageItem(language, currentLanguage) {
                                context.setAppLanguage(it); languageMenuOpen = false
                            }
                        }
                    }
                }
                RowDivider()
                SettingsRow(
                    icon = Icons.Filled.Hd,
                    title = stringResource(R.string.settings_jxl),
                    subtitle = stringResource(
                        if (settings.jxlEnabled) R.string.settings_jxl_on else R.string.settings_jxl_off,
                    ),
                    onClick = onOpenJxl,
                )
                RowDivider()
                ToggleRow(
                    icon = Icons.Filled.Vibration,
                    title = stringResource(R.string.settings_vibration),
                    subtitle = stringResource(R.string.settings_vibration_sub),
                    checked = settings.hapticsEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.setHapticsEnabled(enabled)
                        // A confirming buzz the moment you switch it ON, so you feel what you
                        // just enabled. Switching OFF stays silent (fired directly, bypassing the
                        // setting which is mid-change).
                        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    },
                )
                // Whittle Full always holds MANAGE_MEDIA (required), so this toggle is Safe-only.
                if (!com.whittle.photos.BuildConfig.IS_FULL) {
                    RowDivider()
                    // Opens the system "Media management" screen to grant/revoke MANAGE_MEDIA, which
                    // turns the swipe-up favourite (synced to the gallery) on or off.
                    SettingsRow(
                        icon = Icons.Filled.Star,
                        title = stringResource(R.string.settings_favorites),
                        subtitle = stringResource(
                            if (favoritesEnabled) R.string.settings_favorites_on else R.string.settings_favorites_off,
                        ),
                        trailing = Icons.AutoMirrored.Filled.OpenInNew,
                        onClick = { context.requestManageMedia() },
                    )
                }
            }

            SettingsGroup(
                title = stringResource(R.string.settings_group_about),
                description = stringResource(R.string.settings_about_body),
            ) {
                SettingsRow(
                    icon = Icons.Filled.Code,
                    title = stringResource(R.string.settings_open_source),
                    subtitle = stringResource(R.string.settings_open_source_sub),
                    trailing = Icons.AutoMirrored.Filled.OpenInNew,
                    onClick = { openUrl(context, "https://www.gnu.org/licenses/gpl-3.0.html") },
                )
                if (version.isNotEmpty()) {
                    RowDivider()
                    InfoRow(
                        icon = Icons.Filled.Info,
                        title = stringResource(R.string.settings_version),
                        // Until 1.00 the build is a pre-release; say so next to the number rather
                        // than smuggling it into versionName, which Play and the package manager
                        // both read.
                        value = "$version · ${stringResource(R.string.settings_version_prerelease)}",
                    )
                }
            }

            SettingsGroup(title = stringResource(R.string.settings_author)) {
                SettingsRow(
                    icon = Icons.AutoMirrored.Filled.Send,
                    title = stringResource(R.string.settings_telegram),
                    subtitle = "@knitipka",
                    trailing = Icons.AutoMirrored.Filled.OpenInNew,
                    onClick = { openUrl(context, "https://t.me/knitipka") },
                )
                RowDivider()
                SettingsRow(
                    icon = Icons.Filled.Forum,
                    title = stringResource(R.string.settings_signal),
                    subtitle = stringResource(R.string.settings_signal_sub),
                    trailing = Icons.AutoMirrored.Filled.OpenInNew,
                    onClick = {
                        openUrl(
                            context,
                            "https://signal.me/#eu/gXfCfTAgdX8qNuAaZ-L3ozxFAJ0qb1ObkD9t2TNTVr6iPYYMhVVOSrXw-5pjdEjb",
                        )
                    },
                )
                RowDivider()
                SettingsRow(
                    icon = Icons.Filled.Email,
                    title = stringResource(R.string.settings_email),
                    subtitle = "knitipka@proton.me",
                    trailing = Icons.AutoMirrored.Filled.OpenInNew,
                    onClick = { openUrl(context, "mailto:knitipka@proton.me") },
                )
            }
        }
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure {
        Toast.makeText(context, context.getString(R.string.toast_no_app), Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun LanguageItem(
    language: AppLanguage,
    current: AppLanguage,
    onPick: (AppLanguage) -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(language.labelRes)) },
        onClick = { onPick(language) },
        trailingIcon = { if (language == current) Icon(Icons.Filled.Check, contentDescription = null) },
    )
}

@Composable
private fun languageLabel(language: AppLanguage): String =
    if (language == AppLanguage.System) {
        stringResource(R.string.language_summary_system)
    } else {
        stringResource(language.labelRes)
    }

@Composable
private fun themeSummary(settings: AppSettings): String {
    val mode = stringResource(
        when (settings.themeMode) {
            ThemeMode.System -> R.string.theme_system
            ThemeMode.Light -> R.string.theme_light
            ThemeMode.Dark -> R.string.theme_dark
        },
    )
    return if (settings.dynamicColor) stringResource(R.string.theme_summary_dynamic, mode) else mode
}

/**
 * A titled section: a small label, an optional explanatory paragraph, then a rounded card that
 * groups its rows together (Material 3 "settings list" style).
 */
@Composable
private fun SettingsGroup(
    title: String,
    description: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 14.dp, bottom = 10.dp),
        )
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            )
        }
        Surface(
            shape = GroupShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().clip(GroupShape),
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 72.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
}

@Composable
private fun IconChip(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, WhittleShapeChip),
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

private val WhittleShapeChip = RoundedCornerShape(16.dp)

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: ImageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconChip(icon)
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(12.dp))
        Icon(
            trailing,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconChip(icon)
        Spacer(Modifier.size(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconChip(icon)
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

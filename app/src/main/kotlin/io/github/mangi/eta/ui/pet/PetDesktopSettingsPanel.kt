package io.github.mangi.eta.ui.pet

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.pet.desktop.PetDesktopPrefs
import io.github.mangi.eta.ui.pet.desktop.PetDesktopService
import io.github.mangi.eta.ui.pet.desktop.PetDesktopSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun PetDesktopSettingsPanel() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { PetDesktopPrefs.init(context) }
    val settings by PetDesktopPrefs.settings.collectAsState()
    var hasPermission by remember { mutableStateOf(PetDesktopService.canDrawOverlays(context)) }
    var enableAfterPermission by remember { mutableStateOf(false) }
    var shortcutsExpanded by remember { mutableStateOf(false) }
    var applications by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    var search by remember { mutableStateOf("") }
    var appLimit by remember(search) { mutableStateOf(40) }
    var shortcutDraft by remember(settings.appShortcuts) { mutableStateOf(settings.appShortcuts) }

    fun update(transform: (PetDesktopSettings) -> PetDesktopSettings) {
        PetDesktopPrefs.update(context, transform)
        PetDesktopService.sync(context)
    }

    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = PetDesktopService.canDrawOverlays(context)
                if (enableAfterPermission) {
                    enableAfterPermission = false
                    update { it.copy(enabled = hasPermission) }
                } else if (settings.enabled && !hasPermission) {
                    update { it.copy(enabled = false) }
                }
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }

    GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        SwitchPreference(
            title = stringResource(R.string.pet_port_desktop),
            summary = stringResource(if (hasPermission) R.string.pet_port_desktop_hint else R.string.pet_port_desktop_permission_hint),
            checked = settings.enabled,
            onCheckedChange = { enabled ->
                if (enabled && !PetDesktopService.canDrawOverlays(context)) {
                    enableAfterPermission = true
                    PetDesktopService.openOverlayPermission(context)
                } else update { it.copy(enabled = enabled) }
            },
        )
        if (!hasPermission) {
            ArrowPreference(
                title = stringResource(R.string.pet_port_overlay_permission),
                summary = stringResource(R.string.pet_port_restricted_hint),
                onClick = { PetDesktopService.openOverlayPermission(context) },
            )
        }
        if (settings.hiddenUntil > System.currentTimeMillis() || PetPrefs.settings.hiddenUntil > System.currentTimeMillis()) {
            BasicComponent(title = stringResource(R.string.pet_port_restore), onClick = {
                update { it.copy(hiddenUntil = 0L) }
                PetPrefs.update(context) { it.copy(hiddenUntil = 0L) }
            })
        } else {
            BasicComponent(title = stringResource(R.string.pet_port_hide_hour), onClick = {
                val until = System.currentTimeMillis() + 60 * 60 * 1000
                update { it.copy(hiddenUntil = until) }
                PetPrefs.update(context) { it.copy(hiddenUntil = until) }
            })
        }
        if (settings.enabled) {
            SwitchPreference(
                title = stringResource(R.string.pet_port_always_show),
                summary = stringResource(R.string.pet_port_always_show_hint),
                checked = settings.alwaysShow,
                onCheckedChange = { value -> update { it.copy(alwaysShow = value) } },
            )
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                var opacity by remember(settings.opacity) { mutableStateOf(settings.opacity) }
                Text(stringResource(R.string.pet_port_opacity, (opacity * 100).toInt()), fontSize = 15.sp)
                Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.05f..1f,
                    onValueChangeFinished = { update { it.copy(opacity = opacity) } })
            }
            SwitchPreference(title = stringResource(R.string.pet_port_fade_idle), summary = stringResource(R.string.pet_port_fade_idle_hint),
                checked = settings.fadeIdle, onCheckedChange = { value -> update { it.copy(fadeIdle = value) } })
            SwitchPreference(title = stringResource(R.string.pet_port_dock_idle), summary = stringResource(R.string.pet_port_dock_idle_hint),
                checked = settings.dockIdle, onCheckedChange = { value -> update { it.copy(dockIdle = value) } })
            SwitchPreference(title = stringResource(R.string.pet_port_continuous_animation), summary = stringResource(R.string.pet_port_continuous_animation_hint),
                checked = settings.continuousIdleAnimation, onCheckedChange = { value -> update { it.copy(continuousIdleAnimation = value) } })
            SwitchPreference(title = stringResource(R.string.pet_port_single_tap_ask), summary = stringResource(R.string.pet_port_single_tap_ask_hint),
                checked = settings.singleTapAsk, onCheckedChange = { value -> update { it.copy(singleTapAsk = value) } })
            SwitchPreference(title = stringResource(R.string.pet_port_screenshot_current), summary = stringResource(R.string.pet_port_screenshot_current_hint),
                checked = settings.screenshotToCurrent, onCheckedChange = { value -> update { it.copy(screenshotToCurrent = value) } })
            ArrowPreference(title = stringResource(R.string.pet_port_shortcuts), summary = stringResource(R.string.pet_port_shortcuts_hint), onClick = {
                shortcutsExpanded = !shortcutsExpanded
                if (shortcutsExpanded) scope.launch {
                    applications = withContext(Dispatchers.IO) { launchableApplications(context) }
                }
            })
            if (shortcutsExpanded) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    PetInputField(search, { search = it }, stringResource(R.string.pet_port_search_apps))
                    BasicComponent(title = stringResource(R.string.pet_port_save_shortcuts, shortcutDraft.size), onClick = {
                        update { it.copy(appShortcuts = shortcutDraft.take(2)) }
                        shortcutsExpanded = false
                    })
                    // Selected applications stay at the top in their chosen order.
                    val filtered = applications.filter { it.second.contains(search, true) || it.first.contains(search, true) }
                    val ordered = shortcutDraft.mapNotNull { id -> applications.firstOrNull { it.first == id } } + filtered.filter { it.first !in shortcutDraft }
                    ordered.take(appLimit).forEach { (packageName, label) ->
                            SwitchPreference(title = label,
                                summary = shortcutDraft.indexOf(packageName).takeIf { it >= 0 }?.let { "${it + 1} · $packageName" } ?: packageName,
                                checked = packageName in shortcutDraft,
                                onCheckedChange = { checked ->
                                    shortcutDraft = if (!checked) shortcutDraft - packageName else if (shortcutDraft.size < 2) shortcutDraft + packageName else shortcutDraft
                                })
                        }
                    if (ordered.size > appLimit) BasicComponent(title = stringResource(R.string.pet_port_more_apps), onClick = { appLimit += 40 })
                }
            }
            BasicComponent(title = stringResource(R.string.pet_port_notification_settings), summary = stringResource(R.string.pet_port_notification_hint), onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            })
            BasicComponent(title = stringResource(R.string.pet_port_battery_settings), summary = stringResource(R.string.pet_port_battery_hint), onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            })
        }
    }
}

private fun launchableApplications(context: Context): List<Pair<String, String>> = runCatching {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val packageManager = context.packageManager
    val matches = if (Build.VERSION.SDK_INT >= 33) {
        packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.queryIntentActivities(intent, 0)
    }
    matches.map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
        .filter { it.first != context.packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
}.getOrDefault(emptyList())

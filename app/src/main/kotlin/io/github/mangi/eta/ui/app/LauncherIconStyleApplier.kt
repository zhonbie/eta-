package io.github.mangi.eta.ui.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import io.github.mangi.eta.data.model.AppearanceLauncherIconStyle

private const val TAG = "LauncherIconStyle"

// 与 AndroidManifest 里四个 activity-alias 的 android:name 展开后一致
//（manifest 相对名 .ui.LauncherXxx 按 namespace io.github.mangi.eta 展开，
// 与 applicationId com.nanan.eta 无关，包名不变）。
private fun AppearanceLauncherIconStyle.aliasClassName(): String = when (this) {
    AppearanceLauncherIconStyle.CHARACTER -> "io.github.mangi.eta.ui.LauncherCharacter"
    AppearanceLauncherIconStyle.NANAN -> "io.github.mangi.eta.ui.LauncherNanan"
    AppearanceLauncherIconStyle.NANAN_DARK -> "io.github.mangi.eta.ui.LauncherNananDark"
    AppearanceLauncherIconStyle.BAIZE_TEXT -> "io.github.mangi.eta.ui.LauncherBaizeText"
}

/**
 * 切换桌面图标样式：先启用目标 alias、再禁用其余的，避免中间态没有桌面入口；
 * DONT_KILL_APP 保证当前进程不被杀。切换后桌面图标可能短暂消失或位置变化，
 * 属启动器刷新行为，界面文案已提示用户。
 */
internal fun applyLauncherIconStyle(context: Context, style: AppearanceLauncherIconStyle) {
    val packageManager = context.packageManager
    val packageName = context.packageName
    runCatching {
        packageManager.setComponentEnabledSetting(
            ComponentName(packageName, style.aliasClassName()),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        AppearanceLauncherIconStyle.entries
            .filter { it != style }
            .forEach { other ->
                packageManager.setComponentEnabledSetting(
                    ComponentName(packageName, other.aliasClassName()),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
    }.onFailure { error ->
        Log.w(TAG, "applyLauncherIconStyle failed for $style", error)
    }
}

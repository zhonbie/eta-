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
    AppearanceLauncherIconStyle.BAIZE_CALLIGRAPHY -> "io.github.mangi.eta.ui.LauncherBaizeCalligraphy"
}

/** manifest 里只有人物图 alias 默认 enabled，其余默认 disabled。 */
private fun AppearanceLauncherIconStyle.isEnabledByDefault(): Boolean =
    this == AppearanceLauncherIconStyle.CHARACTER

private fun AppearanceLauncherIconStyle.isEffectivelyEnabled(state: Int): Boolean =
    state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
        (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && isEnabledByDefault())

/**
 * 切换桌面图标样式的核心顺序（可单测）：先启用目标 alias、再禁用其余的，
 * 避免中间态没有桌面入口；任一步失败或复查发现不止一个入口启用，
 * 就尽力回滚到 [previousStyle]（先启用旧的、再禁用其余），
 * 避免部分失败留下两个桌面图标。返回 true 才算切换成功。
 */
internal fun switchLauncherIconStyle(
    style: AppearanceLauncherIconStyle,
    previousStyle: AppearanceLauncherIconStyle?,
    getState: (AppearanceLauncherIconStyle) -> Int,
    setState: (AppearanceLauncherIconStyle, Int) -> Unit,
): Boolean {
    fun enableOnly(target: AppearanceLauncherIconStyle) {
        setState(target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        AppearanceLauncherIconStyle.entries
            .filter { it != target }
            .forEach { other ->
                setState(other, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            }
    }
    return try {
        enableOnly(style)
        // 复查：目标必须启用、其余必须禁用；读不到状态时不误判失败。
        val states = AppearanceLauncherIconStyle.entries.mapNotNull { entry ->
            runCatching { entry to getState(entry) }.getOrNull()
        }
        val wrong = states.filter { (entry, state) ->
            entry.isEffectivelyEnabled(state) != (entry == style)
        }
        check(wrong.isEmpty()) { "launcher icon states not settled: $wrong" }
        true
    } catch (_: Exception) {
        // 不知道旧样式时宁可把目标收拾成唯一入口，也不要乱切到别的图标。
        val rollback = previousStyle ?: style
        runCatching { enableOnly(rollback) }
        false
    }
}

/**
 * 切换桌面图标样式；DONT_KILL_APP 保证当前进程不被杀。切换后桌面图标
 * 可能短暂消失或位置变化，属启动器刷新行为，界面文案已提示用户。
 * 返回 false 表示失败且已尽力回滚到 [previousStyle]，调用方不要落盘新样式，
 * 应提示用户可重试。
 */
internal fun applyLauncherIconStyle(
    context: Context,
    style: AppearanceLauncherIconStyle,
    previousStyle: AppearanceLauncherIconStyle? = null,
): Boolean {
    val packageManager = context.packageManager
    val packageName = context.packageName
    fun component(entry: AppearanceLauncherIconStyle) =
        ComponentName(packageName, entry.aliasClassName())
    val applied = switchLauncherIconStyle(
        style = style,
        previousStyle = previousStyle,
        getState = { entry -> packageManager.getComponentEnabledSetting(component(entry)) },
        setState = { entry, state ->
            packageManager.setComponentEnabledSetting(
                component(entry),
                state,
                PackageManager.DONT_KILL_APP,
            )
        },
    )
    if (!applied) {
        Log.w(TAG, "applyLauncherIconStyle failed for $style, rolled back to $previousStyle")
    }
    return applied
}

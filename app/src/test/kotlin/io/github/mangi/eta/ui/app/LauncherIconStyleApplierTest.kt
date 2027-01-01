package io.github.mangi.eta.ui.app

import android.content.pm.PackageManager
import io.github.mangi.eta.data.model.AppearanceLauncherIconStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconStyleApplierTest {
    private fun initialStates(): MutableMap<AppearanceLauncherIconStyle, Int> =
        AppearanceLauncherIconStyle.entries.associateWith {
            if (it == AppearanceLauncherIconStyle.CHARACTER) {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
        }.toMutableMap()

    private fun enabledStyles(
        states: Map<AppearanceLauncherIconStyle, Int>,
    ): List<AppearanceLauncherIconStyle> = states.filter { (style, state) ->
        state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                style == AppearanceLauncherIconStyle.CHARACTER)
    }.keys.toList()

    @Test
    fun successfulSwitchLeavesExactlyOneEnabledAlias() {
        val states = initialStates()
        val order = mutableListOf<Pair<AppearanceLauncherIconStyle, Int>>()

        val applied = switchLauncherIconStyle(
            style = AppearanceLauncherIconStyle.NANAN,
            previousStyle = AppearanceLauncherIconStyle.CHARACTER,
            getState = { states.getValue(it) },
            setState = { style, state ->
                order += style to state
                states[style] = state
            },
        )

        assertTrue(applied)
        assertEquals(listOf(AppearanceLauncherIconStyle.NANAN), enabledStyles(states))
        // 先启用新图标，再禁用旧的，避免中间态没有桌面入口。
        assertEquals(
            AppearanceLauncherIconStyle.NANAN to
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            order.first(),
        )
    }

    @Test
    fun failureWhileDisablingRollsBackToPreviousSingleAlias() {
        val states = initialStates()
        var failOnce = true

        val applied = switchLauncherIconStyle(
            style = AppearanceLauncherIconStyle.NANAN_DARK,
            previousStyle = AppearanceLauncherIconStyle.CHARACTER,
            getState = { states.getValue(it) },
            setState = { style, state ->
                if (failOnce &&
                    style == AppearanceLauncherIconStyle.CHARACTER &&
                    state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                ) {
                    failOnce = false
                    error("simulated PackageManager failure")
                }
                states[style] = state
            },
        )

        assertFalse(applied)
        // 回滚后只剩旧图标启用，不留两个桌面图标。
        assertEquals(listOf(AppearanceLauncherIconStyle.CHARACTER), enabledStyles(states))
    }

    @Test
    fun unsettledStatesAfterSwitchRollBackAndReportFailure() {
        val states = initialStates()
        states[AppearanceLauncherIconStyle.CHARACTER] =
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        states[AppearanceLauncherIconStyle.NANAN] =
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        val applied = switchLauncherIconStyle(
            style = AppearanceLauncherIconStyle.BAIZE_TEXT,
            previousStyle = AppearanceLauncherIconStyle.NANAN,
            getState = { states.getValue(it) },
            setState = { style, state ->
                // 模拟禁用旧图标没生效：复查应发现两个入口并回滚。
                val ignoreDisableOld = style == AppearanceLauncherIconStyle.NANAN &&
                    state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
                    states[AppearanceLauncherIconStyle.BAIZE_TEXT] ==
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                if (!ignoreDisableOld) {
                    states[style] = state
                }
            },
        )

        assertFalse(applied)
        assertEquals(listOf(AppearanceLauncherIconStyle.NANAN), enabledStyles(states))
    }
}

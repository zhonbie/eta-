package io.github.mangi.eta.agent.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.repository.BalanceCredentialStore
import io.github.mangi.eta.data.repository.BalanceResult
import io.github.mangi.eta.data.repository.ProviderBalanceFetcher
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 余额悬浮窗的本地开关与位置偏好（与 TokenUsage 页一样用独立 SharedPreferences，
 * 不进 Prefs 的跨进程同步集合）。凭据不在这里，见 BalanceCredentialStore。
 */
internal object BalanceOverlayPrefs {
    private const val PREFS_NAME = "eta_balance_overlay"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_REFRESH_MINUTES = "refresh_minutes"
    private const val KEY_POS_X = "pos_x"
    private const val KEY_POS_Y = "pos_y"

    val REFRESH_OPTIONS_MINUTES = listOf(1, 5, 15)
    const val DEFAULT_REFRESH_MINUTES = 5

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun refreshMinutes(context: Context): Int =
        prefs(context).getInt(KEY_REFRESH_MINUTES, DEFAULT_REFRESH_MINUTES)
            .takeIf { it in REFRESH_OPTIONS_MINUTES } ?: DEFAULT_REFRESH_MINUTES

    fun setRefreshMinutes(context: Context, minutes: Int) {
        if (minutes in REFRESH_OPTIONS_MINUTES) {
            prefs(context).edit().putInt(KEY_REFRESH_MINUTES, minutes).apply()
        }
    }

    /** 悬浮窗左上角位置（px）；未保存过返回 null，服务用默认位置。 */
    fun position(context: Context): Pair<Int, Int>? {
        val prefs = prefs(context)
        if (!prefs.contains(KEY_POS_X) || !prefs.contains(KEY_POS_Y)) return null
        return prefs.getInt(KEY_POS_X, 0) to prefs.getInt(KEY_POS_Y, 0)
    }

    fun setPosition(context: Context, x: Int, y: Int) {
        prefs(context).edit().putInt(KEY_POS_X, x).putInt(KEY_POS_Y, y).apply()
    }
}

/**
 * 小型胶囊悬浮窗：半透明深色圆角胶囊，显示余额与今日/累计 token 消耗。
 *
 * 前台服务（specialUse）持有窗口；可拖拽、位置持久化，点击打开应用。
 * 余额按设置页保存的中转站凭据逐个供应商查询，取第一个成功的结果显示；
 * 全部查不到时明确显示「余额未知」，不编造。token 来自本地 DAO 聚合
 * （与 TokenUsage 页同一口径：input+output，按会话 updated_at 近似归日）。
 */
internal class BalanceOverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var capsuleView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var balanceTextView: TextView? = null
    private var tokenTextView: TextView? = null
    private var refreshJob: Job? = null
    private var foregroundActive = false

    @Volatile
    private var balanceLine: String = "余额查询中…"

    @Volatile
    private var tokenLine: String = "token 统计中…"

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "余额悬浮窗", NotificationManager.IMPORTANCE_LOW).apply {
                description = "显示中转站余额与 token 消耗的悬浮窗"
            },
        )
        if (!ensureForeground()) {
            stopSelf()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            // 权限被收回时如实关掉开关，避免设置页显示开启却没有窗口。
            AndroidAgentLogger.warn("Balance overlay permission missing, stopping")
            BalanceOverlayPrefs.setEnabled(this, false)
            stopSelf()
            return
        }
        showCapsule()
        restartRefreshLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                BalanceOverlayPrefs.setEnabled(this, false)
                removeCapsule()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_REFRESH -> {
                if (capsuleView == null && Settings.canDrawOverlays(this)) showCapsule()
                restartRefreshLoop()
            }
            else -> {
                if (!foregroundActive && !ensureForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (capsuleView == null && Settings.canDrawOverlays(this)) showCapsule()
                if (refreshJob?.isActive != true) restartRefreshLoop()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        refreshJob?.cancel()
        removeCapsule()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureForeground(): Boolean {
        if (foregroundActive) return true
        return try {
            startForeground(
                NOTIFICATION_ID,
                notification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
            foregroundActive = true
            true
        } catch (failure: RuntimeException) {
            AndroidAgentLogger.warn(
                "Balance overlay foreground failed: type=${failure.javaClass.simpleName}",
            )
            false
        }
    }

    // ---- 胶囊窗口 ----

    private fun showCapsule() {
        if (capsuleView != null) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm
        val density = resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).toInt()

        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24f).toFloat()
            setColor(0xCC1B1E26.toInt())
            setStroke(dp(1f).coerceAtLeast(1), 0x59FFFFFF)
        }
        val balanceView = TextView(this).apply {
            text = balanceLine
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
        }
        val tokenView = TextView(this).apply {
            text = tokenLine
            setTextColor(0xCCFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
        }
        val capsule = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.background = background
            minimumWidth = dp(128f)
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            elevation = dp(6f).toFloat()
            addView(balanceView)
            addView(tokenView)
            contentDescription = "余额悬浮窗，点击打开应用，可拖拽移动"
        }
        balanceTextView = balanceView
        tokenTextView = tokenView

        val saved = BalanceOverlayPrefs.position(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = saved?.first ?: dp(16f)
            y = saved?.second ?: dp(120f)
            windowAnimations = 0
        }
        layoutParams = params
        capsule.setOnTouchListener(CapsuleTouchListener(capsule, params))
        try {
            wm.addView(capsule, params)
            capsuleView = capsule
        } catch (failure: RuntimeException) {
            AndroidAgentLogger.warn(
                "Balance overlay addView failed: type=${failure.javaClass.simpleName}",
            )
            BalanceOverlayPrefs.setEnabled(this, false)
            stopSelf()
        }
    }

    private fun removeCapsule() {
        val view = capsuleView ?: return
        capsuleView = null
        balanceTextView = null
        tokenTextView = null
        runCatching { windowManager?.removeView(view) }
    }

    /** 拖拽移动（超阈值才算拖），松手未拖动视为点击打开应用。 */
    private inner class CapsuleTouchListener(
        private val view: View,
        private val params: WindowManager.LayoutParams,
    ) : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragged = false

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val slop = 8f * resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragged = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragged && (abs(dx) > slop || abs(dy) > slop)) dragged = true
                    if (dragged) {
                        val metrics = resources.displayMetrics
                        params.x = (startX + dx.toInt())
                            .coerceIn(0, (metrics.widthPixels - view.width).coerceAtLeast(0))
                        params.y = (startY + dy.toInt())
                            .coerceIn(0, (metrics.heightPixels - view.height).coerceAtLeast(0))
                        runCatching { windowManager?.updateViewLayout(view, params) }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragged) {
                        BalanceOverlayPrefs.setPosition(this@BalanceOverlayService, params.x, params.y)
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        openApp()
                    }
                    return true
                }
            }
            return false
        }
    }

    private fun openApp() {
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            )
        }
    }

    // ---- 定时刷新 ----

    private fun restartRefreshLoop() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            while (true) {
                refreshOnce()
                delay(BalanceOverlayPrefs.refreshMinutes(this@BalanceOverlayService) * 60_000L)
            }
        }
    }

    private suspend fun refreshOnce() {
        val (balance, tokens) = withContext(Dispatchers.IO) {
            queryBalanceLine() to queryTokenLine()
        }
        balanceLine = balance
        tokenLine = tokens
        balanceTextView?.text = balance
        tokenTextView?.text = tokens
        if (foregroundActive) {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, notification())
        }
    }

    /** 逐个已启用供应商查询（已配置凭据的优先），取第一个成功结果。 */
    private suspend fun queryBalanceLine(): String {
        return try {
            val providers = ProviderRepository.allProviders().filter { it.isEnabled }
            if (providers.isEmpty()) return "余额未知（无供应商）"
            val store = BalanceCredentialStore(this)
            val credentials = providers.associate { it.id to store.read(it.id) }
            val ordered = providers.sortedByDescending { credentials[it.id] != null }
            var anyConfigured = false
            for (provider in ordered) {
                val credential = credentials[provider.id]
                if (credential != null || provider.apiKey.isNotBlank()) anyConfigured = true
                if (credential == null && provider.apiKey.isBlank()) continue
                when (val result = ProviderBalanceFetcher.fetch(credential, provider.baseUrl, provider.apiKey)) {
                    is BalanceResult.Success ->
                        return "余额 ${result.displayText} · ${provider.name}"
                    is BalanceResult.Failure -> Unit
                }
            }
            if (anyConfigured) "余额未知（查询失败）" else "余额未知（未配置）"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "余额未知（查询失败）"
        }
    }

    private suspend fun queryTokenLine(): String {
        return try {
            val rows = EtaDatabase.get(applicationContext).conversationDao().tokenUsageRows()
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            var todayTotal = 0L
            var grandTotal = 0L
            for (row in rows) {
                val total = (row.inputTokens ?: 0).toLong() + (row.outputTokens ?: 0).toLong()
                grandTotal += total
                if (row.updatedAt > 0L &&
                    Instant.ofEpochMilli(row.updatedAt).atZone(zone).toLocalDate() == today
                ) {
                    todayTotal += total
                }
            }
            "今日 ${formatTokens(todayTotal)} · 累计 ${formatTokens(grandTotal)} tok"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "token 统计不可用"
        }
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, BalanceOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("余额悬浮窗")
            .setContentText("$balanceLine · $tokenLine")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "关闭悬浮窗", stop)
            .build()
    }

    companion object {
        private const val CHANNEL = "eta_balance_overlay"
        private const val NOTIFICATION_ID = 1108
        private const val ACTION_STOP = "io.github.mangi.eta.action.STOP_BALANCE_OVERLAY"
        private const val ACTION_REFRESH = "io.github.mangi.eta.action.REFRESH_BALANCE_OVERLAY"

        @Volatile
        var isRunning: Boolean = false
            private set

        /** 开启悬浮窗；调用方须先确认已授予悬浮窗权限。返回是否成功发出启动请求。 */
        fun start(context: Context): Boolean = try {
            context.applicationContext.startForegroundService(
                Intent(context, BalanceOverlayService::class.java),
            )
            true
        } catch (failure: RuntimeException) {
            AndroidAgentLogger.warn(
                "Balance overlay start rejected: type=${failure.javaClass.simpleName}",
            )
            false
        }

        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(
                    Intent(context, BalanceOverlayService::class.java),
                )
            }
        }

        /** 配置或刷新间隔变更后立即刷新一次（未运行时不启动）。 */
        fun requestRefresh(context: Context) {
            if (!isRunning) return
            runCatching {
                context.applicationContext.startService(
                    Intent(context, BalanceOverlayService::class.java).setAction(ACTION_REFRESH),
                )
            }
        }

        internal fun formatTokens(value: Long): String = when {
            value < 1_000L -> value.toString()
            value < 1_000_000L -> String.format(Locale.US, "%.1fk", value / 1_000.0)
            else -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        }
    }
}

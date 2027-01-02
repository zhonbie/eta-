package io.github.mangi.eta.ui.pet.desktop

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.Display
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.overlay.AgentOverlayClearance
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.ui.MainActivity
import io.github.mangi.eta.ui.pet.ImportedPet
import io.github.mangi.eta.ui.pet.PET_ID_BAIZE
import io.github.mangi.eta.ui.pet.PET_ID_NONE
import io.github.mangi.eta.ui.pet.PetMood
import io.github.mangi.eta.ui.pet.PetLaunchRequest
import io.github.mangi.eta.ui.pet.PetPackStore
import io.github.mangi.eta.ui.pet.PetPrefs
import io.github.mangi.eta.ui.pet.PetRuntimeSnapshot
import io.github.mangi.eta.ui.pet.PetRuntimeState
import io.github.mangi.eta.ui.pet.PetSettings
import io.github.mangi.eta.ui.pet.PetSizeMode
import java.util.Calendar
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** User-enabled desktop display, independent of the lifetime of an agent task. */
internal class PetDesktopService : Service(), LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private var view: ComposeView? = null
    private var params: WindowManager.LayoutParams? = null
    private var snapshot = PetRuntimeSnapshot()
    private var desktop = PetDesktopSettings()
    private var ui by mutableStateOf(PetDesktopUi())
    private var imported by mutableStateOf<ImportedPet?>(null)
    private var importedId: String? = null
    private var dismissedBubble: String? = null
    private var menuOpen = false
    private var askOpen = false
    private var askText = ""
    private var actionTarget: PetRuntimeSnapshot? = null
    private var dragging = false
    private var capturing = false
    private var docked = false
    private var yielded = false
    private var lastActivity = System.currentTimeMillis()
    private var lastTouch = SystemClock.elapsedRealtime()
    private var tapUntil = 0L
    private var tapAnimation: String? = null
    private var tapRevision = 0L
    private val sleepAfterMs: Long get() = imported?.sleepAfterMs ?: PetDesktopPolicy.SLEEP_IDLE_MS
    private var wakeUntil = 0L
    private var pendingTap: Runnable? = null
    private var pendingTapPosition = Offset.Unspecified
    private var pendingTapRight = false
    private var restoreRunnable: Runnable? = null
    private var screenReceiverRegistered = false

    private val clearanceHost = object : AgentOverlayClearance.Host {
        override fun capsuleTouchBounds(): Rect? {
            val current = view ?: return null
            if (!current.isAttachedToWindow || yielded) return null
            val location = IntArray(2)
            current.getLocationOnScreen(location)
            return Rect(location[0], location[1], location[0] + current.width, location[1] + current.height)
        }

        override fun yieldCapsule() {
            yielded = true
            removeWindow()
        }

        override fun scheduleCapsuleRestore(delayMs: Long) {
            cancelRestore()
            restoreRunnable = Runnable {
                restoreRunnable = null
                yielded = false
                refresh()
            }.also { handler.postDelayed(it, delayMs) }
        }

        override fun cancelRestore() {
            restoreRunnable?.let(handler::removeCallbacks)
            restoreRunnable = null
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_ON || intent?.action == Intent.ACTION_USER_PRESENT) touch()
            refresh()
        }
    }

    override fun onCreate() {
        super.onCreate()
        active = this
        PetPrefs.init(this)
        PetDesktopPrefs.init(this)
        desktop = PetDesktopPrefs.settings.value
        snapshot = PetRuntimeState.state.value
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        if (!beginForeground()) return
        AgentOverlayClearance.attach(clearanceHost)
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            RECEIVER_NOT_EXPORTED,
        )
        screenReceiverRegistered = true
        scope.launch {
            combine(PetRuntimeState.state, PetDesktopPrefs.settings) { runtime, settings -> runtime to settings }
                .collect { (runtime, settings) ->
                    if (runtime.running || runtime.bubble != snapshot.bubble || runtime.mood != snapshot.mood) {
                        lastActivity = System.currentTimeMillis()
                        if (runtime.bubble != snapshot.bubble) dismissedBubble = null
                        docked = false
                    }
                    snapshot = runtime
                    desktop = settings
                    refresh()
                }
        }
        scope.launch {
            while (true) {
                delay(1000)
                refresh()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            PetDesktopPrefs.update(this) { it.copy(enabled = false) }
            stopSelf()
            return START_NOT_STICKY
        }
        refresh()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        params?.let { positionFromPrefs(it, allowDock = false) }
        updateWindow()
    }

    override fun onDestroy() {
        if (active === this) active = null
        AgentOverlayClearance.detach(clearanceHost)
        clearanceHost.cancelRestore()
        handler.removeCallbacksAndMessages(null)
        if (screenReceiverRegistered) runCatching { unregisterReceiver(screenReceiver) }
        scope.cancel()
        removeWindow()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }

    private fun beginForeground(): Boolean = try {
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(
            CHANNEL_ID, getString(R.string.pet_desktop_channel), NotificationManager.IMPORTANCE_LOW,
        ).apply { setShowBadge(false) })
        val settingsIntent = actionIntent(this, "settings", snapshot)
        val content = PendingIntent.getActivity(
            this, 7101, settingsIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 7102, Intent(this, PetDesktopService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.pet_desktop_notification_title))
            .setContentText(getString(R.string.pet_desktop_notification_text))
            .setContentIntent(content).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.pet_desktop_stop), stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    } catch (_: RuntimeException) {
        PetDesktopPrefs.update(this) { it.copy(enabled = false) }
        stopSelf()
        false
    }

    private fun refresh() {
        desktop = PetDesktopPrefs.settings.value
        if (!desktop.enabled || !canDrawOverlays(this)) {
            removeWindow()
            if (desktop.enabled) PetDesktopPrefs.update(this) { it.copy(enabled = false) }
            stopSelf()
            return
        }
        val settings = PetPrefs.settings
        if (settings.selectedId == PET_ID_NONE) {
            removeWindow()
            return
        }
        if (settings.selectedId != importedId) {
            importedId = settings.selectedId
            imported = null
            tapUntil = 0L
            tapAnimation = null
            wakeUntil = 0L
            val selectedId = settings.selectedId
            if (selectedId == PET_ID_BAIZE || selectedId.startsWith(PetPackStore.IMPORTED_PREFIX)) scope.launch {
                val loaded = withContext(Dispatchers.IO) { PetPackStore(this@PetDesktopService).get(selectedId) }
                if (importedId == selectedId) {
                    imported = loaded
                    refresh()
                }
            }
        }
        val now = System.currentTimeMillis()
        val bubble = if (settings.quietMode || snapshot.bubble == dismissedBubble) null else snapshot.bubble
        val visible = PetDesktopPolicy.shouldShow(
            settings = desktop.copy(hiddenUntil = maxOf(desktop.hiddenUntil, settings.hiddenUntil)),
            now = now, allowed = canDrawOverlays(this),
            screenOn = power.isInteractive, locked = keyguard.isKeyguardLocked,
            appForeground = snapshot.appForeground, automationBusy = snapshot.automationBusy,
            running = snapshot.running, hasBubble = bubble != null || askOpen || menuOpen,
            lastActivity = lastActivity, captureHiddenUntil = captureHiddenUntil,
            temporarilyYielded = yielded,
        )
        if (!visible) {
            menuOpen = false
            askOpen = false
            removeWindow()
            return
        }
        val elapsed = SystemClock.elapsedRealtime()
        val idleFor = (elapsed - lastTouch).coerceAtLeast(0L)
        val busy = snapshot.running || bubble != null || askOpen || menuOpen
        if (!dragging && !busy && desktop.dockIdle && idleFor >= PetDesktopPolicy.DOCK_IDLE_MS) docked = true
        val mood = when {
            elapsed < tapUntil -> PetMood.Tap
            elapsed < wakeUntil -> PetMood.Waking
            busy -> snapshot.mood
            idleFor >= sleepAfterMs -> PetMood.Sleeping
            docked -> PetMood.Docked
            else -> snapshot.mood
        }
        ui = PetDesktopUi(
            mood = mood,
            animationName = when {
                dragging -> imported?.reactions?.get("drag")?.firstOrNull()
                mood == PetMood.Tap -> tapAnimation
                else -> null
            },
            tier = snapshot.subagentCount,
            playbackRevision = if (mood == PetMood.Tap) tapRevision else snapshot.updatedAt,
            opacity = PetDesktopPolicy.opacity(desktop, idleFor, busy),
            playing = dragging || busy || elapsed < tapUntil || elapsed < wakeUntil ||
                desktop.continuousIdleAnimation || idleFor < PetDesktopPolicy.DOCK_IDLE_MS,
            bubble = bubble,
            menuOpen = menuOpen,
            askOpen = askOpen,
            engine = if ((actionTarget ?: snapshot).engine.equals("codex", true)) "Codex" else getString(R.string.app_name),
            askText = askText,
            shortcuts = desktop.appShortcuts.mapNotNull { packageName ->
                runCatching {
                    val info = packageManager.getApplicationInfo(packageName, 0)
                    packageName to packageManager.getApplicationLabel(info).toString()
                }.getOrNull()
            },
        )
        if (view == null) addWindow()
        params?.let {
            val flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                (if (docked && !busy) WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS else 0) or
                if (askOpen) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            it.flags = flags
            if (!dragging) positionFromPrefs(it, allowDock = docked && !busy)
        }
        updateWindow()
    }

    private fun addWindow() {
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            setTitle("BaizePet")
        }
        val compose = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@PetDesktopService)
            setViewTreeSavedStateRegistryOwner(this@PetDesktopService)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                PetDesktopContent(
                    settings = displaySettings(), imported = imported, ui = ui,
                    onTap = ::scheduleTap, onWheelStart = ::openWheel, onWheelFinish = ::finishWheel,
                    onDrag = ::drag, onDragEnd = ::finishDrag, onAction = ::performAction,
                    onSubmit = { text -> openApp("ask", text) },
                    onPromptChange = { text -> askText = text; refresh() },
                    onDismissBubble = {
                        dismissedBubble = snapshot.bubble
                        PetRuntimeState.dismissBubble()
                        touch()
                        refresh()
                    },
                )
            }
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (!dragging && (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)) {
                    params?.let { positionFromPrefs(it, allowDock = docked && !menuOpen && !askOpen && ui.bubble == null) }
                    updateWindow()
                }
            }
        }
        positionFromPrefs(layout, allowDock = docked)
        try {
            windows.addView(compose, layout)
            params = layout
            view = compose
        } catch (_: RuntimeException) {
            compose.disposeComposition()
            PetDesktopPrefs.update(this) { it.copy(enabled = false) }
            stopSelf()
        }
    }

    private fun removeWindow() {
        cancelPendingTap()
        val current = view ?: return
        view = null
        params = null
        runCatching { windows.removeViewImmediate(current) }
        current.disposeComposition()
    }

    private fun updateWindow() {
        val current = view ?: return
        val layout = params ?: return
        if (!current.isAttachedToWindow) return
        try {
            windows.updateViewLayout(current, layout)
        } catch (_: RuntimeException) {
            removeWindow()
            PetDesktopPrefs.update(this) { it.copy(enabled = false) }
            stopSelf()
        }
    }

    private fun touch() {
        val elapsed = SystemClock.elapsedRealtime()
        if (elapsed - lastTouch >= sleepAfterMs) wakeUntil = elapsed + (imported?.wakeDuration() ?: 1200L)
        lastTouch = elapsed
        lastActivity = System.currentTimeMillis()
        docked = false
    }

    private fun tap(right: Boolean) {
        val wasDocked = docked
        touch()
        if (!wasDocked && desktop.singleTapAsk) {
            actionTarget = snapshot
            askOpen = true
            menuOpen = false
        } else if (SystemClock.elapsedRealtime() >= wakeUntil) {
            val action = imported?.reaction(if (right) "tapRight" else "tapLeft")
            tapAnimation = action?.name
            tapRevision++
            tapUntil = SystemClock.elapsedRealtime() + (action?.let { imported?.actionDuration(it) } ?: 1600L)
        }
        refresh()
    }

    private fun scheduleTap(position: Offset, right: Boolean) {
        val previous = pendingTapPosition
        val previousRight = pendingTapRight
        val hadPendingTap = pendingTap != null
        cancelPendingTap()
        if (hadPendingTap) {
            val slop = ViewConfiguration.get(this).scaledDoubleTapSlop
            if (previous != Offset.Unspecified && position != Offset.Unspecified &&
                (position - previous).getDistance() <= slop
            ) {
                performAction("open")
                return
            }
            tap(previousRight)
        }
        pendingTapPosition = position
        pendingTapRight = right
        pendingTap = Runnable {
            cancelPendingTap()
            tap(right)
        }.also { handler.postDelayed(it, ViewConfiguration.getDoubleTapTimeout().toLong()) }
    }

    private fun cancelPendingTap() {
        pendingTap?.let(handler::removeCallbacks)
        pendingTap = null
        pendingTapPosition = Offset.Unspecified
    }

    private fun openWheel() {
        cancelPendingTap()
        touch()
        if (!menuOpen && !askOpen) actionTarget = snapshot
        menuOpen = true
        askOpen = false
        refresh()
    }

    private fun finishWheel(result: PetWheelRelease) {
        if (view == null || !menuOpen) return
        when (result) {
            PetWheelRelease.KeepOpen -> Unit
            PetWheelRelease.Cancel -> {
                menuOpen = false
                actionTarget = null
                refresh()
            }
            is PetWheelRelease.Execute -> performAction(result.action)
        }
    }

    private fun drag(dx: Float, dy: Float) {
        cancelPendingTap()
        touch()
        if (!dragging) {
            dragging = true
            refresh()
        }
        val layout = params ?: return
        val (width, height) = viewport()
        val currentWidth = view?.width ?: dp(PetPrefs.settings.sizeDp)
        val currentHeight = view?.height ?: dp(PetPrefs.settings.sizeDp)
        layout.x = (layout.x + dx.toInt()).coerceIn(0, (width - currentWidth).coerceAtLeast(0))
        layout.y = (layout.y + dy.toInt()).coerceIn(dp(24), (height - currentHeight).coerceAtLeast(dp(24)))
        updateWindow()
    }

    private fun finishDrag() {
        val layout = params
        val current = view
        dragging = false
        if (layout != null && current != null) {
            val (width, height) = viewport()
            val rangeX = (width - current.width).coerceAtLeast(1)
            val rangeY = (height - current.height - dp(24)).coerceAtLeast(1)
            val fractionX = (layout.x.toFloat() / rangeX).coerceIn(0f, 1f)
            PetDesktopPrefs.update(this) {
                it.copy(positionX = fractionX, positionY = ((layout.y - dp(24)).toFloat() / rangeY).coerceIn(0f, 1f))
            }
            docked = fractionX < .035f || fractionX > .965f
        }
        refresh()
    }

    private fun positionFromPrefs(layout: WindowManager.LayoutParams, allowDock: Boolean) {
        val (width, height) = viewport()
        val currentWidth = view?.width?.takeIf { it > 0 } ?: dp(PetPrefs.settings.sizeDp)
        val currentHeight = view?.height?.takeIf { it > 0 } ?: dp(PetPrefs.settings.sizeDp)
        val rangeX = (width - currentWidth).coerceAtLeast(0)
        val rangeY = (height - currentHeight - dp(24)).coerceAtLeast(0)
        layout.x = if (allowDock) {
            if (desktop.positionX < .5f) -currentWidth / 2 else width - currentWidth / 2
        } else (desktop.positionX * rangeX).toInt()
        layout.y = dp(24) + (desktop.positionY * rangeY).toInt()
    }

    private fun viewport(): Pair<Int, Int> {
        val bounds = windows.currentWindowMetrics.bounds
        return bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
    }

    private fun performAction(action: String) {
        touch()
        when {
            action == "close" -> { askOpen = false; menuOpen = false; actionTarget = null }
            action == "ask" -> {
                if (!menuOpen && !askOpen) actionTarget = snapshot
                askOpen = true
                menuOpen = false
            }
            action == "hide" -> {
                val tomorrow = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                PetDesktopPrefs.update(this) { it.copy(hiddenUntil = tomorrow) }
                PetPrefs.update(this) { it.copy(hiddenUntil = tomorrow) }
            }
            action == "screenshot" -> { captureAndAsk(); return }
            action.startsWith("app:") -> {
                val packageName = action.removePrefix("app:")
                val intent = if (packageName in desktop.appShortcuts) packageManager.getLaunchIntentForPackage(packageName) else null
                if (intent != null) runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                menuOpen = false
            }
            else -> { openApp(action); return }
        }
        refresh()
    }

    private fun captureAndAsk() {
        if (capturing) return
        val accessibility = AgentAccessibilityService.current()
        if (accessibility == null) {
            Toast.makeText(this, R.string.pet_desktop_screenshot_permission, Toast.LENGTH_LONG).show()
            return
        }
        capturing = true
        askOpen = false
        menuOpen = false
        hideForCapture(this, 4000L)
        scope.launch {
            try {
                // Let SurfaceFlinger commit removal before taking the image of the other app.
                delay(160L)
                val uri = withContext(Dispatchers.IO) {
                    val result = accessibility.captureDisplayScreenshot(Display.DEFAULT_DISPLAY)
                    val bitmap = result.bitmap
                    if (!result.complete || bitmap == null) {
                        bitmap?.recycle()
                        return@withContext null
                    }
                    try {
                        val directory = File(cacheDir, "pet_captures").apply { mkdirs() }
                        directory.listFiles()?.filter { it.isFile }
                            ?.sortedByDescending(File::lastModified)?.drop(9)?.forEach { it.delete() }
                        val file = File(directory, "pet-${UUID.randomUUID()}.png")
                        val saved = file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        if (!saved) { file.delete(); return@withContext null }
                        FileProvider.getUriForFile(this@PetDesktopService, "$packageName.fileprovider", file)
                    } finally {
                        bitmap.recycle()
                    }
                }
                if (uri == null) {
                    Toast.makeText(this@PetDesktopService, R.string.pet_desktop_screenshot_failed, Toast.LENGTH_LONG).show()
                } else openApp("screenshot", image = uri)
            } catch (_: Exception) {
                Toast.makeText(this@PetDesktopService, R.string.pet_desktop_screenshot_failed, Toast.LENGTH_LONG).show()
            } finally {
                capturing = false
                captureHiddenUntil = System.currentTimeMillis() + 800L
                refresh()
            }
        }
    }

    private fun openApp(action: String, text: String? = null, image: Uri? = null) {
        val intent = actionIntent(this, action, actionTarget ?: snapshot).apply {
            if (text != null) putExtra("pet_text", text)
            if (image != null) {
                putExtra("pet_image_uri", image.toString())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            putExtra("pet_screenshot_current", desktop.screenshotToCurrent)
        }
        askOpen = false
        menuOpen = false
        removeWindow()
        val pending = PendingIntent.getActivity(
            this, 7103, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching { pending.send() }.onFailure {
            Toast.makeText(this, R.string.pet_desktop_open_failed, Toast.LENGTH_SHORT).show()
        }
        if (text != null) askText = ""
        actionTarget = null
        // Some Android builds silently reject background activity launches. Keep a user-tappable receipt.
        handler.postDelayed({
            if (!PetRuntimeState.state.value.appForeground) runCatching {
                getSystemService(NotificationManager::class.java).notify(
                    OPEN_NOTIFICATION_ID,
                    Notification.Builder(this, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                        .setContentTitle(getString(R.string.pet_desktop_open_notification))
                        .setContentText(getString(R.string.pet_desktop_open_notification_hint))
                        .setContentIntent(pending).setAutoCancel(true).build(),
                )
            }
        }, 1500L)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun displaySettings(): PetSettings {
        val (width, height) = viewport()
        val maximum = (minOf(width, height) / resources.displayMetrics.density * .35f).toInt().coerceAtLeast(42)
        val settings = PetPrefs.settings
        return settings.copy(sizeMode = PetSizeMode.Custom, customSizeDp = minOf(settings.sizeDp, maximum))
    }

    companion object {
        private const val CHANNEL_ID = "pet_desktop"
        private const val NOTIFICATION_ID = 7110
        private const val OPEN_NOTIFICATION_ID = 7111
        private const val ACTION_STOP = "io.github.mangi.eta.action.PET_STOP"
        @Volatile private var active: PetDesktopService? = null
        @Volatile private var captureHiddenUntil = 0L

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun openOverlayPermission(context: Context) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }

        fun sync(context: Context): Boolean {
            val app = context.applicationContext
            PetDesktopPrefs.init(app)
            if (!PetDesktopPrefs.settings.value.enabled) {
                app.stopService(Intent(app, PetDesktopService::class.java))
                return true
            }
            if (!canDrawOverlays(app)) {
                PetDesktopPrefs.update(app) { it.copy(enabled = false) }
                app.stopService(Intent(app, PetDesktopService::class.java))
                return false
            }
            return runCatching {
                app.startForegroundService(Intent(app, PetDesktopService::class.java))
                true
            }.getOrElse {
                PetDesktopPrefs.update(app) { it.copy(enabled = false) }
                false
            }
        }

        /** Call before taking a screenshot. Window removal is posted before the caller's capture work. */
        fun hideForCapture(context: Context, millis: Long = 1200L) {
            captureHiddenUntil = System.currentTimeMillis() + millis.coerceIn(300L, 10_000L)
            val service = active ?: return
            if (Looper.myLooper() == Looper.getMainLooper()) service.removeWindow()
            else Handler(Looper.getMainLooper()).post { service.removeWindow() }
        }

        private fun actionIntent(context: Context, action: String, runtime: PetRuntimeSnapshot): Intent =
            Intent(context, MainActivity::class.java).setAction("io.github.mangi.eta.action.PET")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("pet_action", action)
                .putExtra("pet_engine", runtime.engine)
                .putExtra("pet_conversation_id", runtime.conversationId)
                .let { PetLaunchRequest.authorize(context, it) }
    }
}

package com.example.captions

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.R
import com.example.VoxPadApp
import com.example.data.AudioCaptureSource
import com.example.data.UserPreferences
import com.example.recorder.RecordingSource
import com.example.ui.theme.VoxPadTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class CaptionOverlayService :
    Service(),
    LifecycleOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    private val app: VoxPadApp
        get() = application as VoxPadApp

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var audioManager: AudioManager? = null
    private var playbackCallback: AudioManager.AudioPlaybackCallback? = null
    private var debounceShowJob: Job? = null
    private var debounceHideJob: Job? = null
    private var dismissedUntilMillis = 0L

    private var overlayWidthDp by mutableFloatStateOf(DEFAULT_CARD_WIDTH_DP)
    private var overlayViewportHeightDp by mutableFloatStateOf(DEFAULT_VIEWPORT_HEIGHT_DP)

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        val screenWidthDp = resources.displayMetrics.widthPixels / resources.displayMetrics.density
        val maxCardWidth = (screenWidthDp - 16f).coerceAtLeast(MIN_CARD_WIDTH_DP)
        overlayWidthDp = DEFAULT_CARD_WIDTH_DP.coerceIn(MIN_CARD_WIDTH_DP, maxCardWidth)

        ensureNotificationChannel()
        startForegroundForMode(ForegroundMode.WATCHING)

        app.captionController.setWatcherRunning(true)
        app.captionController.setPlaybackCallbacks(
            isPlaybackActive = { isExternalMediaPlaying() },
            onSourceChanged = { source ->
                val mode = if (source == AudioCaptureSource.INTERNAL) {
                    ForegroundMode.INTERNAL_CAPTURE
                } else {
                    ForegroundMode.MIC_CAPTURE
                }
                startForegroundForMode(mode)
            }
        )

        app.recordingController.setInternalCallbacks(
            isPlaybackActive = { isExternalMediaPlaying() },
            onSourceChanged = { source ->
                val mode = if (source == RecordingSource.INTERNAL) {
                    ForegroundMode.INTERNAL_CAPTURE
                } else {
                    ForegroundMode.MIC_CAPTURE
                }
                startForegroundForMode(mode)
            }
        )

        registerPlaybackWatcher()
        observeOverlayMode()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_WATCHER -> {
                startForegroundForMode(ForegroundMode.WATCHING)
                app.captionController.setWatcherRunning(true)
            }
            ACTION_STOP_WATCHER -> {
                app.captionController.stopAndSave()
                app.captionController.setWatcherRunning(false)
                detachOverlayView()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_OPEN_CONSENT -> {
                startActivity(MediaProjectionConsentActivity.createIntent(this))
            }
            ACTION_START_INTERNAL_CAPTURE -> {
                val resultCode = intent.getIntExtra(EXTRA_PROJECTION_RESULT_CODE, 0)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_PROJECTION_DATA)
                if (data != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForegroundForMode(ForegroundMode.INTERNAL_CAPTURE)
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                    val projection = runCatching { mpm?.getMediaProjection(resultCode, data) }.getOrNull()
                    app.captionController.startSession(projection)
                } else {
                    startForegroundForMode(ForegroundMode.MIC_CAPTURE)
                    app.captionController.startSession(null)
                }
            }
            ACTION_START_MIC_FALLBACK -> {
                startForegroundForMode(ForegroundMode.MIC_CAPTURE)
                app.captionController.startSession(null)
            }
            ACTION_STOP_CAPTION -> {
                app.captionController.stopAndSave()
                startForegroundForMode(ForegroundMode.WATCHING)
            }
            ACTION_START_RECORDER_INTERNAL -> {
                val resultCode = intent.getIntExtra(EXTRA_PROJECTION_RESULT_CODE, 0)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_PROJECTION_DATA)
                if (data != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForegroundForMode(ForegroundMode.INTERNAL_CAPTURE)
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                    val projection = runCatching { mpm?.getMediaProjection(resultCode, data) }.getOrNull()
                    app.recordingController.startInternalRecording(projection)
                } else {
                    startForegroundForMode(ForegroundMode.MIC_CAPTURE)
                    app.recordingController.startInternalRecording(null)
                }
            }
            ACTION_START_RECORDER_MIC_FALLBACK -> {
                startForegroundForMode(ForegroundMode.MIC_CAPTURE)
                app.recordingController.startInternalRecording(null)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun observeOverlayMode() {
        serviceScope.launch {
            app.captionController.state.collect { state ->
                if (state.mode == OverlayMode.Hidden) {
                    detachOverlayView()
                } else {
                    attachOverlayViewIfPossible()
                }
            }
        }
    }

    private fun attachOverlayViewIfPossible() {
        if (overlayView != null) return
        if (!Settings.canDrawOverlays(this)) return
        val wm = windowManager ?: return

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = (72 * resources.displayMetrics.density).toInt()
        }
        layoutParams = params

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@CaptionOverlayService)
            setViewTreeSavedStateRegistryOwner(this@CaptionOverlayService)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val prefs by app.preferences.preferencesFlow.collectAsState(initial = UserPreferences())
                val captionState by app.captionController.state.collectAsState()
                VoxPadTheme(dynamicColor = prefs.dynamicColor) {
                    CaptionOverlayRoot(
                        state = captionState,
                        cardWidth = overlayWidthDp.dp,
                        viewportHeight = overlayViewportHeightDp.dp,
                        onStartFromPrompt = {
                            startActivity(MediaProjectionConsentActivity.createIntent(this@CaptionOverlayService))
                        },
                        onDismissPrompt = {
                            dismissedUntilMillis = System.currentTimeMillis() + DISMISS_COOLDOWN_MS
                            app.captionController.hidePromptIfIdle()
                        },
                        onSwitchDialect = {
                            app.captionController.switchDialectManually()
                        },
                        onClearSession = {
                            app.captionController.clearCurrentSessionText()
                        },
                        onCopy = {
                            app.captionController.copyTranscript()
                        },
                        onOpenHistory = {
                            val openIntent = Intent(this@CaptionOverlayService, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_HISTORY)
                            }
                            startActivity(openIntent)
                        },
                        onTogglePause = {
                            app.captionController.togglePaused()
                        },
                        onToggleMinimize = {
                            app.captionController.toggleMinimized()
                        },
                        onStopAndSave = {
                            app.captionController.stopAndSave()
                            startForegroundForMode(ForegroundMode.WATCHING)
                        },
                        onDragDelta = { dx, dy ->
                            updateOverlayPosition(dx, dy)
                        },
                        onResizeDelta = { dx, dy ->
                            updateOverlaySize(dx, dy)
                        }
                    )
                }
            }
        }

        runCatching {
            wm.addView(view, params)
            overlayView = view
        }
    }

    private fun updateOverlayPosition(dx: Float, dy: Float) {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val params = layoutParams ?: return
        val maxY = (resources.displayMetrics.heightPixels - 160).coerceAtLeast(100)
        val halfW = (resources.displayMetrics.widthPixels / 2)
        params.x = (params.x + dx.toInt()).coerceIn(-halfW + 80, halfW - 80)
        params.y = (params.y + dy.toInt()).coerceIn(24, maxY)
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun updateOverlaySize(dxPx: Float, dyPx: Float) {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val screenWidthDp = resources.displayMetrics.widthPixels / density
        val screenHeightDp = resources.displayMetrics.heightPixels / density
        val maxCardWidth = (screenWidthDp - 16f).coerceAtLeast(MIN_CARD_WIDTH_DP)
        val maxViewportHeight = (screenHeightDp * 0.62f).coerceAtLeast(220f)
        // Multiply horizontal drag by 2 because the window is horizontally centered
        overlayWidthDp = (overlayWidthDp + (dxPx * 2f) / density).coerceIn(MIN_CARD_WIDTH_DP, maxCardWidth)
        overlayViewportHeightDp = (overlayViewportHeightDp + dyPx / density).coerceIn(MIN_VIEWPORT_HEIGHT_DP, maxViewportHeight)
    }

    private fun detachOverlayView() {
        val view = overlayView ?: return
        runCatching { windowManager?.removeView(view) }
        overlayView = null
        layoutParams = null
    }

    private fun registerPlaybackWatcher() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val am = audioManager ?: return
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                val active = hasMediaUsage(configs)
                handlePlaybackStateChanged(active)
            }
        }
        playbackCallback = cb
        am.registerAudioPlaybackCallback(cb, mainHandler)
    }

    private fun isExternalMediaPlaying(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val am = audioManager ?: return true
        return hasMediaUsage(am.activePlaybackConfigurations)
    }

    private fun hasMediaUsage(configs: List<AudioPlaybackConfiguration>?): Boolean {
        if (configs.isNullOrEmpty()) return false
        return configs.any { cfg ->
            val attrs = cfg.audioAttributes
            val usage = attrs.usage
            usage == AudioAttributes.USAGE_MEDIA ||
                usage == AudioAttributes.USAGE_GAME ||
                usage == AudioAttributes.USAGE_VOICE_COMMUNICATION ||
                usage == AudioAttributes.USAGE_UNKNOWN
        }
    }

    private fun handlePlaybackStateChanged(isPlaying: Boolean) {
        if (isPlaying) {
            debounceHideJob?.cancel()
            debounceHideJob = null
            if (debounceShowJob?.isActive == true) return
            debounceShowJob = serviceScope.launch {
                delay(PLAYBACK_SHOW_DEBOUNCE_MS)
                val prefs = app.preferences.preferencesFlow.first()
                if (!prefs.autoPromptOnPlayback) return@launch
                if (System.currentTimeMillis() < dismissedUntilMillis) return@launch
                if (Settings.canDrawOverlays(this@CaptionOverlayService)) {
                    app.captionController.showPromptPill()
                }
            }
        } else {
            debounceShowJob?.cancel()
            debounceShowJob = null
            if (debounceHideJob?.isActive == true) return
            debounceHideJob = serviceScope.launch {
                delay(PLAYBACK_HIDE_DEBOUNCE_MS)
                app.captionController.hidePromptIfIdle()
            }
        }
    }

    private fun startForegroundForMode(mode: ForegroundMode) {
        val notification = buildNotification(mode)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (mode) {
                ForegroundMode.WATCHING -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
                ForegroundMode.INTERNAL_CAPTURE -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                ForegroundMode.MIC_CAPTURE -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    0
                }
            }
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        }.onFailure {
            // Fallback notification update without throwing if an OS version rejects a type transition
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(mode: ForegroundMode): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_HISTORY)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val transcribeIntent = PendingIntent.getActivity(
            this,
            11,
            MediaProjectionConsentActivity.createIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            12,
            Intent(this, CaptionOverlayService::class.java).apply {
                action = if (mode == ForegroundMode.WATCHING) ACTION_STOP_WATCHER else ACTION_STOP_CAPTION
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = when (mode) {
            ForegroundMode.WATCHING -> "VoxPad Audio Watcher Active"
            ForegroundMode.INTERNAL_CAPTURE -> "Transcribing Internal Audio"
            ForegroundMode.MIC_CAPTURE -> "Transcribing Audio (Mic Fallback)"
        }
        val text = when (mode) {
            ForegroundMode.WATCHING -> "Ready to prompt when videos or voice messages play."
            else -> "Live offline A/B captions running on-device."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .apply {
                if (mode == ForegroundMode.WATCHING) {
                    addAction(0, "Transcribe", transcribeIntent)
                    addAction(0, "Turn Off", stopIntent)
                } else {
                    addAction(0, "Stop & Save", stopIntent)
                }
            }
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.captions_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent controls for VoxPad live audio caption popup."
            }
            nm.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            playbackCallback?.let { cb ->
                runCatching { audioManager?.unregisterAudioPlaybackCallback(cb) }
            }
        }
        playbackCallback = null
        debounceShowJob?.cancel()
        debounceHideJob?.cancel()
        detachOverlayView()
        app.captionController.stopAndSave()
        app.captionController.setWatcherRunning(false)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        serviceScope.cancel()
        super.onDestroy()
    }

    private enum class ForegroundMode {
        WATCHING,
        INTERNAL_CAPTURE,
        MIC_CAPTURE
    }

    companion object {
        const val ACTION_START_WATCHER = "com.example.captions.START_WATCHER"
        const val ACTION_STOP_WATCHER = "com.example.captions.STOP_WATCHER"
        const val ACTION_OPEN_CONSENT = "com.example.captions.OPEN_CONSENT"
        const val ACTION_START_INTERNAL_CAPTURE = "com.example.captions.START_INTERNAL"
        const val ACTION_START_MIC_FALLBACK = "com.example.captions.START_MIC_FALLBACK"
        const val ACTION_STOP_CAPTION = "com.example.captions.STOP_CAPTION"
        const val ACTION_START_RECORDER_INTERNAL = "com.example.captions.START_RECORDER_INTERNAL"
        const val ACTION_START_RECORDER_MIC_FALLBACK = "com.example.captions.START_RECORDER_MIC_FALLBACK"

        const val EXTRA_PROJECTION_RESULT_CODE = "projection_result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"

        private const val CHANNEL_ID = "voxpad_live_captions"
        private const val NOTIFICATION_ID = 7042
        private const val PLAYBACK_SHOW_DEBOUNCE_MS = 700L
        private const val PLAYBACK_HIDE_DEBOUNCE_MS = 2_000L
        private const val DISMISS_COOLDOWN_MS = 15_000L
        private const val MIN_CARD_WIDTH_DP = 324f
        private const val DEFAULT_CARD_WIDTH_DP = 360f
        private const val MIN_VIEWPORT_HEIGHT_DP = 84f
        private const val DEFAULT_VIEWPORT_HEIGHT_DP = 156f

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun startWatcher(context: Context) {
            val intent = Intent(context, CaptionOverlayService::class.java).apply {
                action = ACTION_START_WATCHER
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopWatcher(context: Context) {
            val intent = Intent(context, CaptionOverlayService::class.java).apply {
                action = ACTION_STOP_WATCHER
            }
            context.startService(intent)
        }
    }
}

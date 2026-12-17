package io.nekohasekai.screensharing.sessionui

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Rational
import android.view.InputDevice
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import io.nekohasekai.screensharing.app.AppCommands
import io.nekohasekai.screensharing.app.AppTheme
import io.nekohasekai.screensharing.app.StorageNoticeHost
import io.nekohasekai.screensharing.discovery.LocalNetworkAccess
import io.nekohasekai.screensharing.home.LauncherShortcuts
import io.nekohasekai.screensharing.model.AppSettings
import io.nekohasekai.screensharing.model.KeyShortcuts
import io.nekohasekai.screensharing.privacy.LocalPictureInPicture
import io.nekohasekai.screensharing.privacy.PrivacyActivity
import io.nekohasekai.screensharing.privacy.PrivacyOptions
import io.nekohasekai.screensharing.session.MicrophoneSender
import io.nekohasekai.screensharing.session.ScreenPicture
import io.nekohasekai.screensharing.session.SessionActivityRegistry
import io.nekohasekai.screensharing.session.SessionController
import io.nekohasekai.screensharing.session.SessionPhase
import io.nekohasekai.screensharing.session.SessionRoute
import io.nekohasekai.screensharing.session.WindowCredentials
import kotlinx.coroutines.launch

class SessionActivity : PrivacyActivity() {
    private var inPip by mutableStateOf(false)
    private var starting = false

    class Holder : ViewModel() {
        var controller: SessionController? = null

        override fun onCleared() {
            val controller = controller ?: return
            controllers.remove(controller)
            if (!controller.isClosing) controller.abort()
        }
    }

    private lateinit var controller: SessionController
    private var handledKeyCode: Int? = null
    private var mouseBackReleasedAt: Long? = null
    private var suppressedHoverLocation: Offset? = null

    private val localNetworkAccess = LocalNetworkAccess.permission.requester(this)
    private val microphonePermission = MicrophoneSender.permission.requester(this)
    private val notificationsPermission = SessionActivityRegistry.notificationsPermission.requester(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        val holder = ViewModelProvider(this)[Holder::class.java]
        val controller =
            holder.controller ?: WindowCredentials.receive(IntentCompat.getParcelableExtra(intent, EXTRA_ROUTE, SessionRoute::class.java)!!).let { route ->
                SessionController(route, intent(this, route))
            }.also {
                holder.controller = it
                controllers.add(it)
            }
        this.controller = controller
        LauncherShortcuts.start()
        setTaskDescription(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ActivityManager.TaskDescription
                    .Builder()
                    .setLabel(controller.title)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                ActivityManager.TaskDescription(controller.title)
            },
        )
        volumeControlStream = AudioManager.STREAM_MUSIC
        onBackPressedDispatcher.addCallback(this) {
            val mouseBackAt = mouseBackReleasedAt
            mouseBackReleasedAt = null
            if (mouseBackAt != null && SystemClock.uptimeMillis() - mouseBackAt < SYNTHESIZED_BACK_TIMEOUT) return@addCallback
            if (controller.picture == ScreenPicture.None) {
                controller.close()
            } else if (!controller.isToolbarDocked && !controller.isToolbarVisible) {
                controller.toggleToolbar()
            } else {
                moveTaskToBack(true)
            }
        }
        controller.onClose = { finishAndRemoveTask() }
        controller.microphonePermission = microphonePermission
        controller.notificationsPermission = notificationsPermission

        updateFullScreen()
        observe(controller)
        setContent {
            AppTheme(darkTheme = controller.picture == ScreenPicture.None || isSystemInDarkTheme()) {
                if (!hasAccess || (inPip && (PrivacyOptions.lock || PrivacyOptions.privateScreen))) {
                    LockedScreen()
                    return@AppTheme
                }
                CompositionLocalProvider(LocalPictureInPicture provides inPip) {
                    SessionScreen(controller) { view ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            view.setOnCapturedPointerListener { _, event ->
                                noteMouseBack(event)
                                false
                            }
                        }
                    }
                }
                if (!inPip) StorageNoticeHost()
            }
        }
    }

    private fun observe(controller: SessionController) {
        lifecycleScope.launch {
            snapshotFlow { controller.phase.isActive }.collect { active ->
                if (active) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        lifecycleScope.launch {
            snapshotFlow { controller.isFullScreen }.collect { fullScreen ->
                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (fullScreen) {
                    insetsController.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lifecycleScope.launch {
                snapshotFlow { AppSettings.pictureFillsScreen }.collect { fills ->
                    window.attributes =
                        window.attributes.also {
                            it.layoutInDisplayCutoutMode =
                                when {
                                    !fills -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                                    else -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                                }
                        }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (hasAccess) onUnlocked()
    }

    override fun onUnlocked() {
        controller.hasWindowFocus = hasWindowFocus()
        controller.setScreenVisible(true)
        controller.sceneDidBecomeActive()
        if (!starting && controller.phase == SessionPhase.Idle) {
            starting = true
            lifecycleScope.launch {
                try {
                    LocalNetworkAccess.request(controller.route.host, localNetworkAccess)
                    if (hasAccess && controller.phase == SessionPhase.Idle) controller.start()
                } finally {
                    starting = false
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !PrivacyOptions.pip || PrivacyOptions.lock ||
            PrivacyOptions.privateScreen || isFinishing || isInPictureInPictureMode || isInMultiWindowMode ||
            controller.phase != SessionPhase.Connected || controller.picture != ScreenPicture.Current ||
            controller.credentialPrompt != null || controller.alert != null || controller.editingDraft || controller.sendsAudio ||
            controller.isEditingQuickInputs || controller.isCustomizingToolbar || controller.isShowingResolution ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) return
        controller.releaseAllKeys()
        controller.screen?.setKeyboardVisible(false)
        val ratio = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) Rational(16, 9) else Rational(9, 16)
        try {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).build())
        } catch (_: IllegalStateException) {
            // The activity may have left the foreground during the transition.
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        controller.setScreenVisible(false)
        controller.sceneDidEnterBackground()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        controller.hasWindowFocus = hasFocus && hasAccess
        if (hasFocus && hasAccess) controller.sceneDidBecomeActive()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!hasAccess || inPip) return super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            suppressedHoverLocation = Offset(event.x, event.y)
            controller.updateSystemPointerHover(null)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!hasAccess || inPip) return super.dispatchGenericMotionEvent(event)
        noteMouseBack(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                val tool = event.getToolType(0)
                val fromPointer = tool != MotionEvent.TOOL_TYPE_STYLUS && tool != MotionEvent.TOOL_TYPE_ERASER
                val location = Offset(event.x, event.y)
                val suppressed = suppressedHoverLocation
                if (!fromPointer) {
                    suppressedHoverLocation = null
                    controller.updateSystemPointerHover(null)
                } else if (suppressed == null || (location - suppressed).getDistance() >= resources.displayMetrics.density) {
                    suppressedHoverLocation = null
                    controller.updateSystemPointerHover(location)
                }
            }
            MotionEvent.ACTION_HOVER_EXIT -> controller.updateSystemPointerHover(null)
        }
        return super.dispatchGenericMotionEvent(event)
    }

    // InputReader (CursorInputMapper::sync → synthesizeButtonKeys) also delivers the back button as KEYCODE_BACK,
    // whose key up follows this BUTTON_RELEASE.
    private fun noteMouseBack(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE && event.actionButton == MotionEvent.BUTTON_BACK) {
            mouseBackReleasedAt = SystemClock.uptimeMillis()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateFullScreen()
    }

    override fun onMultiWindowModeChanged(
        isInMultiWindowMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        updateFullScreen()
    }

    private fun updateFullScreen() {
        controller.isFullScreen = !isInMultiWindowMode || windowFillsDisplay()
    }

    private fun windowFillsDisplay(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val current = windowManager.currentWindowMetrics.bounds
        val maximum = windowManager.maximumWindowMetrics.bounds
        return current.width() >= maximum.width() - 1 && current.height() >= maximum.height() - 1
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!hasAccess || inPip) return super.dispatchKeyEvent(event)
        if (event.keyCode == handledKeyCode) {
            if (event.action == KeyEvent.ACTION_UP) handledKeyCode = null
            return true
        }
        if (super.dispatchKeyEvent(event)) return true
        val action = KeyShortcuts.action(event) ?: return false
        if (!AppCommands.isAvailable(action, controller)) return false
        AppCommands.perform(action, controller)
        handledKeyCode = event.keyCode
        return true
    }

    override fun onProvideKeyboardShortcuts(
        data: MutableList<KeyboardShortcutGroup>?,
        menu: Menu?,
        deviceId: Int,
    ) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data?.addAll(KeyShortcuts.keyboardShortcutGroups({ AppCommands.isAvailable(it, controller) }, controller.mappingTarget))
    }

    companion object {
        private const val EXTRA_ROUTE = "route"
        private const val SYNTHESIZED_BACK_TIMEOUT = 500L
        private val controllers = ArrayList<SessionController>()

        fun intent(
            context: Context,
            route: SessionRoute,
        ): Intent = Intent(context, SessionActivity::class.java)
            .setData("screensharing-session://${route.id}".toUri())
            .putExtra(EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_NEW_TASK)

        fun start(
            context: Context,
            route: SessionRoute,
            newWindow: Boolean = false,
        ) {
            val shown =
                controllers.firstOrNull { controller ->
                    val id = route.computerID
                    val computerID = controller.computerID
                    !controller.isClosing &&
                        if (id != null && computerID != null) id == computerID else controller.route.address.matches(route.address)
                }
            if (shown != null) {
                if (shown.phase != SessionPhase.Disconnected && shown.phase !is SessionPhase.Failed) {
                    context.startActivity(intent(context, shown.route))
                    return
                }
                shown.close()
            }
            val intent = intent(context, WindowCredentials.send(route))
            if (newWindow) {
                intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            context.startActivity(intent)
        }
    }
}

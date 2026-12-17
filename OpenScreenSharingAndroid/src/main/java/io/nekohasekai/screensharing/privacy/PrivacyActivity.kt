package io.nekohasekai.screensharing.privacy

import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import io.nekohasekai.screensharing.R
import kotlinx.coroutines.launch

internal val LocalPictureInPicture = staticCompositionLocalOf { false }

/** Keep access across navigation and configuration changes, never persist an unlock. */
abstract class PrivacyActivity : ComponentActivity() {
    private var prompt: CancellationSignal? = null

    companion object {
        private var visibleWindows = 0
        private var verified by mutableStateOf(false)
        internal val locked get() = PrivacyOptions.lock && !verified
    }

    protected val hasAccess get() = !locked

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            snapshotFlow { PrivacyOptions.lock || PrivacyOptions.privateScreen }.collect { protect ->
                if (protect) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!protect)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        visibleWindows++
    }

    override fun onStop() {
        visibleWindows--
        if (!isChangingConfigurations && visibleWindows == 0) verified = false
        cancelAuthentication()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (!hasAccess) unlock()
    }

    private fun cancelAuthentication() {
        val old = prompt
        prompt = null
        old?.cancel()
    }

    private fun unlock() {
        authenticate {
            verified = true
            onUnlocked()
        }
    }

    protected open fun onUnlocked() = Unit

    internal fun changeAppLock(enabled: Boolean) {
        authenticate {
            verified = true
            if (!PrivacyOptions.changeLock(enabled)) {
                Toast.makeText(this, R.string.privacy_save_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun authenticate(onSuccess: () -> Unit) {
        if (prompt != null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            Toast.makeText(this, R.string.privacy_device_lock_needed, Toast.LENGTH_LONG).show()
            return
        }
        val signal = CancellationSignal()
        prompt = signal
        val biometrics = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (prompt !== signal) return
                prompt = null
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (prompt !== signal) return
                prompt = null
                Toast.makeText(this@PrivacyActivity, errString, Toast.LENGTH_SHORT).show()
            }
        }
        BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.privacy_auth))
            .setAllowedAuthenticators(biometrics)
            .build()
            .authenticate(signal, mainExecutor, callback)
    }

    @Composable
    protected fun LockedScreen() {
        BackHandler { moveTaskToBack(true) }
        Surface(Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) {
                Button(onClick = ::unlock) { Text(stringResource(R.string.privacy_auth)) }
            }
        }
    }
}

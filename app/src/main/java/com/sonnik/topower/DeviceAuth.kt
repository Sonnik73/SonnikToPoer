package com.sonnik.topower

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

internal enum class LockAction { OPEN, ENABLE, DISABLE }
internal val LocalDeviceAuth = staticCompositionLocalOf<DeviceAuth?> { null }

/** Единственный вход для разблокировки и изменения настройки. Сеанс не переживает Activity. */
internal class DeviceAuth(
    private val activity: ComponentActivity,
    private val success: (LockAction) -> Unit,
) {
    private var pending: LockAction? = null
    private var signal: CancellationSignal? = null
    private val credentials = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val action = pending ?: return@registerForActivityResult
        pending = null
        if (it.resultCode == Activity.RESULT_OK) success(action)
    }

    @Suppress("DEPRECATION")
    fun request(action: LockAction) {
        if (pending != null) return
        val keyguard = activity.getSystemService(KeyguardManager::class.java)
        if (keyguard?.isDeviceSecure != true) {
            Toast.makeText(activity, R.string.lock_setup, Toast.LENGTH_LONG).show()
            return
        }
        pending = action
        val title = activity.getString(when (action) {
            LockAction.ENABLE -> R.string.lock_enable
            LockAction.DISABLE -> R.string.lock_disable
            LockAction.OPEN -> R.string.lock_open
        })
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                prompt(title)
            } else {
                credentials.launch(checkNotNull(keyguard.createConfirmDeviceCredentialIntent(title, null)))
            }
        } catch (e: RuntimeException) {
            dispose()
            Toast.makeText(activity, R.string.lock_error, Toast.LENGTH_LONG).show()
        }
    }

    @RequiresApi(30)
    private fun prompt(title: String) {
        val cancellation = CancellationSignal()
        signal = cancellation
        BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
            .build().authenticate(cancellation, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (signal !== cancellation) return
                    val action = pending ?: return
                    pending = null
                    signal = null
                    success(action)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (signal !== cancellation) return
                    pending = null
                    signal = null
                    Toast.makeText(activity, errString, Toast.LENGTH_SHORT).show()
                }
            })
    }

    fun dispose() {
        pending = null
        val old = signal
        signal = null
        old?.cancel()
    }
}

@Composable
internal fun LockScreen(open: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text(stringResource(R.string.lock_closed), style = MaterialTheme.typography.headlineSmall)
            Button(onClick = open) { Text(stringResource(R.string.lock_open)) }
        }
    }
}

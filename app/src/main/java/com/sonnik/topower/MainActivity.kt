package com.sonnik.topower

import android.graphics.Color
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import com.sonnik.topower.ui.AppRoot
import com.sonnik.topower.ui.LocalAppSettings
import com.sonnik.topower.ui.LocalRestTimer
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.muscles.LocalFemaleBody
import com.sonnik.topower.ui.theme.SonnikTheme
import com.sonnik.topower.ui.theme.isDarkTheme

class MainActivity : ComponentActivity() {
    /** Сутки, которые просят показать снаружи — виджет «Данные с часов»; null — ничего не ждёт. */
    private val openHealthDay = MutableStateFlow<String?>(null)

    private val app get() = application as SonnikApp
    private var unlocked by mutableStateOf(false)
    private val deviceAuth = DeviceAuth(this) { action ->
        when (action) {
            LockAction.ENABLE -> app.settings.setLockEnabled(true)
            LockAction.DISABLE -> app.settings.setLockEnabled(false)
            LockAction.OPEN -> Unit
        }
        protectWindow(app.settings.lockEnabled.value)
        unlocked = true
        content.alpha = 1f
    }
    private val content get() = findViewById<View>(android.R.id.content)

    private fun protectWindow(secure: Boolean) {
        if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onStop() {
        if (app.settings.lockEnabled.value && unlocked) {
            // До первого кадра экрана блокировки скрываем предыдущий кадр дневника.
            content.alpha = 0f
            unlocked = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        deviceAuth.dispose()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Пересоздание окна (поворот, возврат из памяти) не должно открывать сутки ещё раз.
        if (savedInstanceState == null) openHealthDay.value = intent?.getStringExtra(EXTRA_HEALTH_DAY)
        enableEdgeToEdge()
        protectWindow(app.settings.lockEnabled.value)
        setContent {
            val locked by app.settings.lockEnabled.collectAsStateWithLifecycle()
            val mode by app.settings.themeMode.collectAsStateWithLifecycle()
            val palette by app.settings.themePalette.collectAsStateWithLifecycle()
            val pureBlack by app.settings.pureBlack.collectAsStateWithLifecycle()
            val femaleBody by app.settings.femaleBody.collectAsStateWithLifecycle()
            val dark = isDarkTheme(mode)
            // Значки строки состояния — под выбранную тему, а не под системную.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    // Полупрозрачная подложка под кнопками навигации — как по умолчанию в enableEdgeToEdge.
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose {}
            }
            SonnikTheme(mode, palette, pureBlack) {
                CompositionLocalProvider(
                    LocalDeviceAuth provides deviceAuth,
                    LocalRepository provides app.repository,
                    LocalAppSettings provides app.settings,
                    LocalRestTimer provides app.restTimer,
                    LocalFemaleBody provides femaleBody,
                ) {
                    val state = rememberSaveableStateHolder()
                    if (locked && !unlocked) {
                        LockScreen { deviceAuth.request(LockAction.OPEN) }
                        SideEffect { content.alpha = 1f }
                    } else {
                        state.SaveableStateProvider("diary") {
                            AppRoot(openHealthDay = openHealthDay)
                        }
                    }
                }
            }
        }
    }

    /** Приложение уже открыто, а виджет снова попросил показать сутки. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openHealthDay.value = intent.getStringExtra(EXTRA_HEALTH_DAY)
    }

    companion object {
        /** Сутки «YYYY-MM-DD» в намерении от виджета «Данные с часов». */
        const val EXTRA_HEALTH_DAY = "health_day"
    }
}

private val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

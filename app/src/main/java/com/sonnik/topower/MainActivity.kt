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
import androidx.compose.runtime.getValue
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Пересоздание окна (поворот, возврат из памяти) не должно открывать сутки ещё раз.
        if (savedInstanceState == null) openHealthDay.value = intent?.getStringExtra(EXTRA_HEALTH_DAY)
        enableEdgeToEdge()
        val app = application as SonnikApp
        setContent {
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
                    LocalRepository provides app.repository,
                    LocalAppSettings provides app.settings,
                    LocalRestTimer provides app.restTimer,
                    LocalFemaleBody provides femaleBody,
                ) {
                    AppRoot(openHealthDay = openHealthDay)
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

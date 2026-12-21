package com.sonnik.topower.ui

import android.view.WindowManager
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.data.AppSettings
import org.junit.Assert.assertTrue
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Запуск приложения намерением от виджета «Данные с часов» — когда приложение не было открыто. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w360dp-h780dp-xhdpi")
class WidgetColdStartTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test fun widgetAndRecreationStayBehindLock() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        app.settings.setLockEnabled(true)
        assertTrue(AppSettings(app).lockEnabled.value)
        val intent = Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_HEALTH_DAY, "2025-01-01")
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            fun checkLocked() {
                scenario.onActivity { assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
                compose.onNodeWithText("Дневник заблокирован").assertExists()
                compose.onNodeWithText("Данных с часов за этот день нет", substring = true).assertDoesNotExist()
            }
            checkLocked()
            // Эмулятор без системного PIN не должен открывать дневник.
            compose.onNodeWithText("Разблокировать дневник").performClick()
            checkLocked()
            scenario.recreate()
            checkLocked()
        }
    }

    /** Виджет нажали, когда приложение не было запущено: оно стартует сразу с показателей этих суток. */
    @Test fun opensTheDayOnLaunch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_HEALTH_DAY, LocalDate.now().toString())
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("Данных с часов за этот день нет", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }
}

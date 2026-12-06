package com.sonnik.topower.ui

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

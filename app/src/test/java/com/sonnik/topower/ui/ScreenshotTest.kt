package com.sonnik.topower.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.MainActivity
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.R
import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.BackupCodec
import com.sonnik.topower.data.BackupCounts
import com.sonnik.topower.data.BackupFile
import com.sonnik.topower.domain.ReleaseInfo
import com.sonnik.topower.data.EquipmentEntity
import com.sonnik.topower.data.EquipmentType
import com.sonnik.topower.data.ExerciseEntity
import com.sonnik.topower.data.EXERCISE_PACK_5
import com.sonnik.topower.data.GYM_ITEMS
import com.sonnik.topower.data.MeasurementPart
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.SetEntity
import com.sonnik.topower.data.WorkoutEntity
import com.sonnik.topower.data.WorkoutExerciseEntity
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.ui.theme.ThemeMode
import com.sonnik.topower.widget.WidgetLook
import com.sonnik.topower.ui.theme.ThemePalette
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.rules.TestName
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

/**
 * Снимает скриншоты основных экранов с тестовыми данными в app/build/screenshots —
 * чтобы видеть интерфейс без телефона. Проверяет сценарии и по запросу сохраняет картинки.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-w360dp-h780dp-xhdpi")
class ScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val testName = TestName()

    @Before
    fun seed() {
        // Тесты интерфейса идут вместе с остальными — регрессии экранов видны в каждом CI-прогоне.
        // SCREENSHOTS=1 — ещё и сохранять картинки; SCREENSHOTS=skip — отключить целиком (быстрая локальная сборка).
        assumeTrue(System.getenv("SCREENSHOTS") != "skip")
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        // Без запросов к GitHub: окна обновлений тесты показывают сами.
        app.updates.setEnabled(false)
        // Первый запуск проверяем на чистой базе с настоящим стандартным справочником.
        if (testName.methodName.startsWith("firstLaunch")) return
        // Вопрос о схеме мышц тесты показывают сами.
        app.settings.setBodyTypeAsked(true)
        // Приложение при старте само заполняет упражнения в главном потоке. Блокировать его
        // ожиданием нельзя (взаимная блокировка), поэтому готовим данные в фоне, прокручивая очередь.
        val russian = compose.activity.resources.configuration.locales[0].language == "ru"
        inBackground { seedDemoData(app.repository, app.settings, russian) }
    }

    /** Выполняет [block] в фоне, прокручивая очередь главного потока, пока он не закончится. */
    private fun <T> inBackground(block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.IO).async { block() }
        val looper = shadowOf(Looper.getMainLooper())
        while (!job.isCompleted) {
            looper.idle()
            Thread.sleep(5)
        }
        return runBlocking { job.await() }
    }

    @Test fun gymFilterAppearsWhenPackArrivesOnOpenScreen() {
        // При запуске Room может сначала показать старые упражнения, затем добавить набор для зала.
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        tab("Exercises")
        waitText("Планка")
        compose.onNodeWithText("Планка").assertIsDisplayed()
        inBackground { app.repository.dao.insertExercises(EXERCISE_PACK_5.map { it.toEntity(true) }) }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Гакк-приседания") or hasText("Жим ногами в тренажёре"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Тренажёры").assertIsDisplayed().performClick()
        waitText("Найдено: 30 из 65")
    }

    @Test fun firstLaunchGymMachines() {
        waitText("Позже")
        click("Позже")
        tab("Exercises")
        waitText("Тренажёры")
        click("Тренажёры")
        shoot("67-gym-machines") { waitText("Найдено: 30 из 177") }
        compose.onNode(hasSetTextAction()).performTextInput("leg press")
        waitText("Жим ногами в тренажёре")
        shoot("68-gym-search") { waitText("Жим одной ногой в тренажёре") }
    }

    @Test fun firstLaunchGymWorkout() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        waitText("Позже")
        click("Позже")
        click("Начать тренировку")
        waitText("Добавить упражнение")
        compose.onNode(hasSetTextAction() and hasText("Мой вес, кг")).performTextReplacement("80")
        click("Добавить упражнение")
        waitText("Тренажёры")
        val search = compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
        click("Тренажёры")
        search.performTextInput("leg press")
        val press = "Жим ногами в тренажёре"
        val pull = "Подтягивания в гравитроне"
        waitText(press)
        click(press)
        click("Тренажёры")
        search.performTextReplacement("гравитрон")
        shoot("69-gym-picker") { waitText(pull) }
        click(pull)
        compose.onNodeWithText("Добавить (2)").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        val dao = app.repository.dao
        compose.waitUntil(10_000) { inBackground { dao.allWorkoutExercises().size == 2 } }
        val added = inBackground {
            val names = dao.allExercises().associate { it.id to it.name }
            dao.allWorkoutExercises().sortedBy { it.position }.map { names.getValue(it.exerciseId) }
        }
        assertEquals(listOf(press, pull), added)
        waitText("Подход")
        listWith("Подход").performScrollToNode(hasText(pull))
        compose.onAllNodesWithText("Подход").onLast().performScrollTo().performClick()
        waitText("Противовес, кг")
        val fields = compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
        fields[0].performTextInput("8")
        fields[1].performTextInput("90")
        click("Сохранить")
        waitText("Противовес не может превышать вес тела.")
        fields[1].performTextReplacement("20")
        shoot("70-gym-assistance") {
            waitText("Рабочий вес: 60 кг")
            compose.onNodeWithText(compose.activity.getString(R.string.set_invalid_error)).assertDoesNotExist()
        }
        click("Сохранить")
        waitText("Отдых · $pull")
        val saved = inBackground { app.repository.dao.allSets().single() }
        assertEquals(-20.0, saved.weight!!, 1e-9)
        assertEquals(8, saved.reps)
        compose.onAllNodesWithText("Подход").onLast().performScrollTo().performClick()
        waitText("Рабочий вес: 60 кг")
        click("Отмена")
    }

    @Test fun firstLaunchGymInventory() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        waitText("Позже")
        click("Позже")
        tab("Inventory")
        waitText(compose.activity.getString(R.string.no_equipment))
        compose.onNodeWithText("Мой зал").assertIsEnabled().performClick()
        shoot("71-local-gym") { waitText("Добавить (16)") }
        click("Гиря · 16 кг")
        waitText("Добавить (15)")
        click("Гиря · 16 кг")
        compose.onNodeWithText("Добавить (16)").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { inBackground { app.repository.dao.allEquipment().size == 16 } }
        waitText("Мешки с ручками")
        shoot("72-gym-inventory") { waitText("16 кг") }
        tab("Exercises")
        val gym = hasText("Мой зал") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        compose.onNode(gym).assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("мешок")
        shoot("73-gym-bag") { waitText("Найдено: 6 из 177") }
        compose.onNode(gym).assertIsSelected()
        compose.onNode(hasSetTextAction()).performTextReplacement("скамья Скотта")
        shoot("77-preacher-exercises") { waitText("Найдено: 3 из 177") }
        waitText("Молотки на скамье Скотта")
        compose.onNodeWithText("Сгибание рук в тренажёре Скотта").assertDoesNotExist()
    }

    @Test fun firstLaunchGymPreacherBenchUpgrade() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        waitText("Позже")
        click("Позже")
        inBackground {
            app.repository.addGymEquipment(GYM_ITEMS.filterNot { it.type == EquipmentType.PREACHER_BENCH })
        }
        tab("Inventory")
        waitText("Мешки с ручками")
        compose.onNode(hasText("Мой зал") and SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected)).performClick()
        waitText("Скамья Скотта")
        shoot("76-preacher-bench") { waitText("Добавить (1)") }
        compose.onNodeWithText("Добавить (1)").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { inBackground { app.repository.dao.allEquipment().size == 16 } }
    }

    @Test fun firstLaunchGymManualAndFixedWeights() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        val dao = app.repository.dao
        waitText("Позже")
        click("Позже")
        tab("Inventory")
        waitText(compose.activity.getString(R.string.no_equipment))
        fun addItem() = compose.onAllNodesWithContentDescription("Новый предмет")[0].performClick()
        addItem()
        waitText("Гантель")
        shoot("75-gym-manual") { waitText(compose.activity.getString(R.string.manual_load_hint)) }
        click("Сохранить")
        waitText("Вес в подходе")
        assertEquals(null, inBackground { dao.allEquipment().single().weight })
        addItem()
        waitText("Гантель")
        click("Гантель")
        waitText("Мешок с ручками")
        compose.onNodeWithText("Мешок с ручками").performScrollTo().performClick()
        click("Сохранить")
        waitText(compose.activity.getString(R.string.weight_required))
        compose.onNode(hasSetTextAction() and hasText("Вес, кг")).performTextReplacement("10")
        click("Сохранить")
        waitText("Мешки с ручками")
        assertEquals(10.0, inBackground { dao.allEquipment().single { it.type == "SANDBAG" }.weight!! }, 1e-9)
    }

    @Test fun firstLaunchGymAttachmentAndWeight() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        waitText("Позже")
        click("Позже")
        inBackground { app.repository.addGymEquipment(GYM_ITEMS) }
        click("Начать тренировку")
        waitText("Добавить упражнение")
        click("Добавить упражнение")
        val pull = "Тяга верхнего блока к груди"
        val handle = "Изогнутая рукоять"
        waitText("Мой зал")
        compose.onNode(hasText("Мой зал") and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("кривой гриф")
        waitText(pull)
        click(pull)
        compose.onNodeWithText("Добавить (1)").performSemanticsAction(SemanticsActions.OnClick)
        waitText("Подход")
        click("Подход")
        waitText(handle)
        compose.onNodeWithText("Канат с упорами").assertDoesNotExist()
        click(handle)
        val fields = compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
        fields[0].performTextReplacement("10")
        fields[1].performTextReplacement("32,5")
        shoot("74-gym-handle") { compose.onNodeWithText(handle).assertIsSelected() }
        click("Сохранить")
        waitText("Отдых · $pull")
        val saved = inBackground { app.repository.dao.allSets().single() }
        assertEquals(32.5, saved.weight!!, 1e-9)
        assertEquals("CURVED_HANDLE", inBackground {
            app.repository.dao.allEquipment().single { it.id == saved.equipmentId }.type
        })
        waitText("· $handle", substring = true)
        click("Подход")
        waitText(handle)
        compose.onNodeWithText(handle).assertIsSelected()
    }

    @Test fun firstLaunchTemplateAndResume() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        shoot("51-first-launch") {
            waitText("Первая тренировка")
            listOf("Начать тренировку", "Готовый шаблон", "Восстановить из копии").forEach {
                compose.onAllNodesWithText(it)[0].assertIsDisplayed()
            }
        }
        click("Готовый шаблон")
        waitText("Без инвентаря")
        click("Отмена")
        assertTrue(inBackground { app.repository.dao.allTemplates().isEmpty() })
        assertTrue(inBackground { app.repository.dao.allWorkouts().isEmpty() })
        click("Готовый шаблон")
        shoot("52-starter") { waitText("Отжимания от пола") }
        click("Начать")
        waitText("Приседания без веса")
        assertFalse(app.settings.askedForTimerNotifications)
        click("Подход")
        shoot("55-first-set") { waitText("Новый подход") }
        compose.onAllNodesWithContentDescription("Увеличить")[0].performClick()
        click("Сохранить")
        waitText("Отдых · Приседания без веса")
        assertTrue(app.settings.askedForTimerNotifications)
        compose.onAllNodesWithContentDescription("Назад")[0].performClick()
        waitText("Подходов: 1", substring = true)
        shoot("53-resume") { waitText("Начать другую") }
        openActiveWorkout()
        waitText("Приседания без веса")
        assertEquals(1, inBackground { app.repository.dao.allWorkouts().size })
        assertEquals(1, inBackground { app.repository.dao.allSets().size })
    }

    @Test fun firstLaunchCancelEmptyWorkout() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        waitText("Начать тренировку")
        click("Позже")
        assertTrue(app.settings.bodyTypeAsked.value)
        click("Начать тренировку")
        waitText("Добавить упражнение")
        assertFalse(app.settings.askedForTimerNotifications)
        compose.onAllNodesWithContentDescription("Назад")[0].performClick()
        waitText("Продолжить")
        click("Отменить")
        waitText("Отменить тренировку?")
        click("Отмена")
        assertEquals(1, inBackground { app.repository.dao.allWorkouts().size })
        click("Отменить")
        waitText("Отменить тренировку?")
        compose.onAllNodesWithText("Отменить").onLast().performClick()
        waitText("Первая тренировка")
        assertTrue(inBackground { app.repository.dao.allWorkouts().isEmpty() })
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    fun firstLaunchEnglish() = shoot("54-first-launch-en") {
        waitText("Your first workout")
        compose.onAllNodesWithText("Use a template")[0].assertIsDisplayed()
        compose.onAllNodesWithText("Restore from a backup")[0].assertIsDisplayed()
    }

    @Test fun catalogRussian() = catalog("ru-RU", "Жим гантелей лёжа", "Подтягивания", "Планка", "Красная")

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h780dp-xhdpi")
    fun catalogEnglish() = catalog("en-US", "Dumbbell bench press", "Pull-ups", "Plank", "Red")

    /** Один и тот же маршрут с локализованным дневником для обеих карточек Fastlane. */
    private fun catalog(locale: String, press: String, pull: String, plank: String, band: String) {
        fun label(id: Int) = compose.activity.getString(id)
        fun back() {
            compose.onAllNodesWithContentDescription(label(R.string.back))[0].performClick()
            compose.mainClock.advanceTimeBy(1500)
            compose.waitForIdle()
        }
        val resume = label(R.string.continue_workout)
        shoot("catalog-$locale-03") {
            waitText(label(R.string.muscles_train_now).substringBefore("%"), substring = true)
            waitText(resume)
            // Убираем из кадра край предыдущей карточки, оставшийся в верхнем отступе списка.
            listWith(resume).performScrollToKey("muscles")
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 8f * compose.density.density) }
        }
        listWith(label(R.string.muscles_tap_hint)).performScrollToKey("workout-actions")
        click(resume)
        shoot("catalog-$locale-01") {
            waitText(press)
            waitText(label(R.string.record_line).substringBefore("%"), substring = true)
        }
        click(label(R.string.add_set))
        shoot("catalog-$locale-04") { waitText(label(R.string.new_set)) }
        click(label(R.string.cancel))
        back()
        waitText(resume)
        tab("History")
        shoot("catalog-$locale-05") { waitText(pull, substring = true) }
        tab("Stats")
        val overview = label(R.string.stats_overview)
        shoot("catalog-$locale-06") { waitText(overview) }
        click(label(R.string.by_exercise))
        waitText(label(R.string.stats_search))
        listWith(label(R.string.stats_search)).performScrollToNode(hasText(press))
        click(press, inList = true)
        shoot("catalog-$locale-02") { waitText(label(R.string.progress_title)) }
        back()
        tab("Exercises")
        shoot("catalog-$locale-07") { waitText(plank) }
        tab("Inventory")
        shoot("catalog-$locale-08") { waitText(band) }
    }

    @Test fun privacyAndWatchErasure() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        val repo = app.repository
        inBackground { seedGarminData(repo, app.settings) }
        val sets = inBackground { repo.dao.allSets() }
        val counts = inBackground { repo.dao.backupCounts() }
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        val action = "Удалить данные часов"
        listWith("Таймер отдыха").performScrollToNode(hasText(action))
        shoot("56-privacy") { waitText("Дней с данными", substring = true) }
        click("Где хранятся данные")
        waitText("JSON и CSV", substring = true)
        click("Закрыть")
        click(action)
        shoot("57-erase-watch") { waitText("Удалить данные часов с телефона?") }
        click("Отмена")
        assertTrue(inBackground { repo.dao.allHealthDays().isNotEmpty() })
        click(action)
        waitText("Удалить данные часов с телефона?")
        click("Удалить")
        waitText("Дней с данными: 0 · Активности: 0 · Графики: 0")
        assertEquals(sets, inBackground { repo.dao.allSets() })
        assertEquals(counts, inBackground { repo.dao.backupCounts() })
        assertTrue(inBackground { repo.dao.allDayCurves().isEmpty() && repo.dao.allHrCurves().isEmpty() })
    }

    @Test fun home() = shoot("01-home") { waitText("Можно тренировать", substring = true) }

    @Test fun workout() = shoot("02-workout") {
        openActiveWorkout()
        waitText("Рекорд", substring = true)
    }

    @Test fun workoutCollapsed() = shoot("37-workout-collapsed") {
        openActiveWorkout()
        waitText("Рекорд", substring = true)
        listWith("Рекорд").performScrollToNode(hasText("3 из 3"))
        waitText("Планка")
    }

    @Test fun workoutExpanded() = shoot("38-workout-expanded") {
        openActiveWorkout()
        waitText("Рекорд", substring = true)
        listWith("Рекорд").performScrollToNode(hasText("3 из 3"))
        click("Планка")
        listWith("Рекорд").performScrollToNode(hasText("Подходы: 3 из 3"))
        waitText("Подходы: 3 из 3")
    }

    @Test fun restTimer() = shoot("29-rest-timer") {
        openActiveWorkout()
        waitText("Рекорд", substring = true)
        ApplicationProvider.getApplicationContext<SonnikApp>().restTimer.start("press", "Жим гантелей лёжа", 90)
        waitText("Отдых · Жим гантелей лёжа")
    }

    @Test fun muscleMapFrontAndZoom() {
        waitText("Можно тренировать", substring = true)
        compose.onAllNodesWithContentDescription("Увеличить схему мышц")[0].performClick()
        waitText("2×")
        shoot("58-muscle-front") {
            compose.onAllNodesWithContentDescription("Спереди").onLast().performTouchInput {
                click(Offset(width * .43f, height * .21f))
            }
            compose.mainClock.advanceTimeBy(500)
            waitText("Грудь —", substring = true)
        }
        shoot("59-muscle-zoom") {
            compose.onAllNodesWithContentDescription("Увеличить вдвое").onLast().performClick()
            waitText("1×")
            // В тех же экранных координатах после увеличения находится другая мышца.
            compose.onAllNodesWithContentDescription("Спереди").onLast().performTouchInput {
                click(Offset(width * .44f, height * .60f))
            }
            compose.mainClock.advanceTimeBy(500)
            waitText("Пресс —", substring = true)
        }
        compose.onAllNodesWithContentDescription("Показать всё тело").onLast().performClick()
        waitText("2×")
        compose.onAllNodesWithContentDescription("Закрыть").onLast().performClick()
        waitText("Пресс —", substring = true)
    }

    @Test
    @Config(qualifiers = "ru-w780dp-h360dp-land-xhdpi")
    fun muscleMapLandscapeGestures() {
        waitText("Продолжить")
        listWith("Продолжить").performScrollToKey("muscles")
        compose.onAllNodesWithContentDescription("Увеличить схему мышц")[0].performClick()
        waitText("2×")
        compose.onAllNodesWithText("Сзади").onLast().performClick()
        val chart = compose.onAllNodesWithContentDescription("Сзади").onLast()
        chart.performTouchInput { doubleClick(center) }
        waitText("1×")
        chart.performTouchInput { swipeUp() }
        shoot("61-muscle-landscape") {
            // После сдвига до нижнего края икра (39, 164) на 22 единицы левее центра и на 128 ниже верха.
            chart.performTouchInput {
                click(Offset(centerX - height * .11f, height * .64f))
            }
            compose.mainClock.advanceTimeBy(500)
            waitText("Икры — тренировок пока нет")
        }
        compose.onAllNodesWithContentDescription("Показать всё тело").onLast().performClick()
        waitText("2×")
        chart.performTouchInput {
            val small = Offset(0f, height * .09f)
            val large = Offset(0f, height * .28f)
            pinch(center - small, center + small, center - large, center + large)
        }
        waitText("1×")
    }

    @Test fun muscleMapBackInDarkMode() = shoot("60-muscle-back") {
        theme(ThemePalette.STEEL, ThemeMode.DARK)
        ApplicationProvider.getApplicationContext<SonnikApp>().settings.setFemaleBody(true)
        waitText("Можно тренировать", substring = true)
        click("Объём за 7 дней")
        compose.onAllNodesWithContentDescription("Увеличить схему мышц")[0].performClick()
        waitText("2×")
        compose.onAllNodesWithText("Сзади").onLast().performClick()
        val chart = compose.onAllNodesWithContentDescription("Сзади").onLast()
        val actions = chart.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { assertTrue(actions.first { it.label == "Широчайшие" }.action()) }
        waitText("Широчайшие — 7 рабочих подходов за 7 дней")
    }

    @Test fun muscleGuide() = shoot("11-muscle-guide") {
        waitText("Можно тренировать", substring = true)
        compose.onAllNodesWithContentDescription("Названия мышц")[0].performClick()
        waitText("Нажмите на мышцу", substring = true)
        // Название может быть и на карточке под диалогом — нажимаем последнее, в диалоге.
        compose.onAllNodesWithText("Широчайшие").onLast().performScrollTo().performClick()
    }

    @Test fun muscleInfo() = shoot("30-muscle-info") {
        waitText("Можно тренировать", substring = true)
        compose.onAllNodesWithContentDescription("Названия мышц")[0].performClick()
        waitText("Нажмите на мышцу", substring = true)
        compose.onAllNodesWithText("Широчайшие").onLast().performScrollTo().performClick()
        compose.onAllNodesWithText("Что делает эта мышца").onLast().performScrollTo().performClick()
        waitText("Самая большая мышца спины", substring = true)
        compose.onAllNodesWithText("Упражнения (2)").onLast().performClick()
        waitText("Тяга резины к поясу")
    }

    @Test fun allMuscles() = shoot("31-all-muscles") {
        waitText("Можно тренировать", substring = true)
        listWith("Можно тренировать").performScrollToNode(hasText("Можно тренировать", substring = true))
        compose.onAllNodesWithText("Как работают мышцы")[0].performClick()
        waitText("Сводит руки перед собой", substring = true)
    }

    @Test fun muscleVolume() = shoot("12-muscle-volume") {
        waitText("Можно тренировать", substring = true)
        click("Объём за 7 дней")
        waitText("Рабочие подходы за последние", substring = true)
    }

    @Test fun reminders() = shoot("13-reminders") {
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        listWith("Таймер отдыха").performScrollToNode(hasText("О восстановлении мышц"))
        click("О восстановлении мышц")
        waitText("Когда восстановились все мышцы")
        listWith("Таймер отдыха").performScrollToNode(hasText("Тихие часы"))
    }

    @Test fun templates() = shoot("15-templates") {
        waitText("Можно тренировать", substring = true)
        listWith("Состояние мышц").performScrollToNode(hasText("Верх тела"))
        waitText("Готовность", substring = true)
    }

    @Test fun templateCards() = shoot("65-template-edit") {
        waitText("Можно тренировать", substring = true)
        listWith("Состояние мышц").performScrollToNode(hasText("Верх тела"))
        click("Верх тела", inList = true)
        waitText("Подходов:", substring = true)
        compose.onAllNodesWithContentDescription("Увеличить")[0].performClick()
        waitText("Подходов: 4")
    }

    @Test fun technique() = shoot("18-technique") {
        openActiveWorkout()
        waitText("Рекорд", substring = true)
        compose.onAllNodesWithContentDescription("Техника выполнения")[0].performClick()
        waitText("Лёжа на скамье", substring = true)
    }

    @Test fun swipeToHistory() = shoot("19-swipe-history") {
        waitText("Можно тренировать", substring = true)
        compose.onRoot().performTouchInput { swipeLeft() }
        // Соседние страницы пейджера уже собраны, поэтому ждём, когда заголовок «История»
        // окажется на экране (вторым видимым текстом рядом с подписью вкладки).
        val width = compose.onRoot().fetchSemanticsNode().size.width
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("История").fetchSemanticsNodes()
                .count { it.boundsInRoot.left >= 0f && it.boundsInRoot.left < width } >= 2
        }
    }

    @Test fun historyDoesNotRequestNotifications() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        tab("History")
        waitText("Упражнений: 1 · Подходов: 3", substring = true)
        compose.onAllNodesWithText("Упражнений: 1 · Подходов: 3", substring = true)[0].performClick()
        waitText("Завершена", substring = true)
        assertFalse(app.settings.askedForTimerNotifications)
        assertTrue(app.restTimer.state.value == null)
    }

    @Test fun trainingCalendar() = shoot("56-training-calendar") {
        tab("History")
        waitText("Подтягивания", substring = true)
        compose.onAllNodesWithContentDescription("Календарь тренировок")[0].performClick()
        waitText("активных дней", substring = true)
        compose.onAllNodesWithContentDescription("Предыдущий месяц")[0].performClick()
        waitText("К текущему месяцу")
        compose.onNodeWithText("К текущему месяцу").performClick()
        val button = "Задать цель · Тренировки в месяц"
        waitText(button)
        compose.onNodeWithText(button).performScrollTo().performClick()
        waitText("Сейчас ·", substring = true)
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("12")
        compose.onNodeWithText("Сохранить").performClick()
        waitText("Изменить цель · Тренировки в месяц")
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        assertEquals(12.0, inBackground { app.repository.dao.allGoals().single().target }, 0.0)
    }

    @Test fun ninetyDayStats() = shoot("57-ninety-days") {
        tab("Stats")
        waitText("Общая статистика")
        listWith("Общая статистика")
        click("90 дней", inList = true)
        waitText("Тренировок в неделю")
    }

    @Test fun history() = shoot("03-history") {
        tab("History")
        waitText("Подтягивания", substring = true)
    }

    @Test fun stats() = shoot("04-stats") {
        tab("Stats")
        waitText("Общая статистика")
    }

    @Test fun statsPeriod() = shoot("21-stats-period") {
        tab("Stats")
        waitText("Общая статистика")
        listWith("Общая статистика")
        click("Неделя", inList = true)
        waitText("Тренировок по дням")
    }

    @Test fun statsWithoutWatch() {
        val dao = ApplicationProvider.getApplicationContext<SonnikApp>().repository.dao
        inBackground { dao.clearWatchSummaries(System.currentTimeMillis()) }
        tab("Stats")
        waitText("Общая статистика")
        compose.onNodeWithText("Здоровье").assertDoesNotExist()
        click("По упражнениям")
        waitText("Поиск по упражнениям")
    }

    @Test fun firstLaunchStatsWithWatchOnly() {
        val dao = ApplicationProvider.getApplicationContext<SonnikApp>().repository.dao
        inBackground {
            dao.upsertHealthDays(listOf(HealthDayEntity(LocalDate.now().toString(), restingHr = 58)))
        }
        tab("Stats")
        waitText("Сон и восстановление")
        waitText("Пульс покоя")
        compose.onNodeWithText("Пульс покоя, уд/мин").assertDoesNotExist()
    }

    @Test fun statsExerciseFilterAndPeriod() {
        tab("Stats")
        waitText("Общая статистика")
        listWith("Общая статистика")
        click("90 дней", inList = true)
        click("По упражнениям")
        waitText("Поиск по упражнениям")
        listWith("Поиск по упражнениям")
        compose.onNode(hasText("90 дней") and hasAnyAncestor(lastList!!)).assertIsSelected()
        shoot("62-stats-exercises") { waitText("Жим гантелей лёжа") }
        compose.onNode(hasSetTextAction() and hasAnyAncestor(lastList!!)).performTextInput("жим")
        compose.onNode(hasText("Подтягивания") and hasAnyAncestor(lastList!!)).assertDoesNotExist()
        click("Жим гантелей лёжа", inList = true)
        shoot("66-stats-press") {
            waitText("Динамика")
            listWith("Динамика")
            compose.onNode(hasText("90 дней") and hasAnyAncestor(lastList!!)).assertIsSelected()
        }
        compose.onAllNodesWithContentDescription(compose.activity.getString(R.string.back))[0].performClick()
        compose.mainClock.advanceTimeBy(1500)
        waitText("жим")
        listWith("жим")
        compose.onNode(hasText("90 дней") and hasAnyAncestor(lastList!!)).assertIsSelected()
    }

    @Test
    @Config(qualifiers = "ru-w320dp-h690dp-night-xhdpi")
    fun statsNarrow() = shoot("63-stats-narrow") {
        tab("Stats")
        waitText("Общая статистика")
        listWith("Общая статистика")
        click("Неделя", inList = true)
        waitText("Тренировок по дням")
        val selected = compose.onNode(hasText("Неделя") and hasAnyAncestor(lastList!!)).assertIsSelected()
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        selected.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
    }

    @Test fun statsLargeFont() {
        val scale = RuntimeEnvironment.getFontScale()
        try {
            RuntimeEnvironment.setFontScale(1.4f)
            shoot("64-stats-large") {
                tab("Stats")
                waitText("Общая статистика")
                listWith("Общая статистика")
                click("90 дней", inList = true)
                compose.onNode(hasText("90 дней") and hasAnyAncestor(lastList!!)).assertIsSelected()
            }
        } finally {
            RuntimeEnvironment.setFontScale(scale)
        }
    }

    @Test fun exerciseStats() = shoot("05-exercise-stats") {
        tab("Stats")
        waitText("Общая статистика")
        click("По упражнениям")
        waitText("Поиск по упражнениям")
        listWith("Поиск по упражнениям").performScrollToNode(hasText("Жим гантелей лёжа"))
        click("Жим гантелей лёжа", inList = true)
        waitText("Динамика")
        val chart = compose.onAllNodesWithContentDescription("График данных")[0]
        val before = chart.fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        val actions = chart.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { assertTrue(actions.first { it.label == "Предыдущее значение" }.action()) }
        compose.waitForIdle()
        assertTrue(before != chart.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @Test fun changelog() = shoot("10-changelog") {
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        listWith("Таймер отдыха").performScrollToNode(hasText("Что нового"))
        click("Что нового")
        // Версию берём из gradle.properties — жёсткий номер в тесте забывали обновлять вместе с релизом.
        val version = File("../gradle.properties").readLines()
            .first { it.startsWith("appVersion=") }.substringAfter("=").trim()
        waitText("Версия $version")
    }

    @Test fun exercises() = shoot("06-exercises") {
        tab("Exercises")
        waitText("Планка")
    }

    @Test fun exerciseFilters() = shoot("20-exercise-filters") {
        tab("Exercises")
        waitText("Планка")
        click("Спина")
        waitText("Найдено: 2 из 5")
    }

    @Test fun inventory() = shoot("07-inventory") {
        tab("Inventory")
        waitText("Красная")
    }

    private fun theme(palette: ThemePalette, mode: ThemeMode, pureBlack: Boolean = false) {
        val settings = ApplicationProvider.getApplicationContext<SonnikApp>().settings
        settings.setThemePalette(palette)
        settings.setThemeMode(mode)
        settings.setPureBlack(pureBlack)
        compose.waitForIdle()
    }

    @Test fun themeForgeDark() = shoot("22-theme-forge-dark") {
        theme(ThemePalette.FORGE, ThemeMode.DARK)
        waitText("Можно тренировать", substring = true)
    }

    @Test fun themeGarrisonLight() = shoot("23-theme-garrison-light") {
        theme(ThemePalette.GARRISON, ThemeMode.LIGHT)
        tab("Stats")
        waitText("Общая статистика")
    }

    @Test fun themeAmethystBlack() = shoot("24-theme-amethyst-black") {
        theme(ThemePalette.AMETHYST, ThemeMode.DARK, pureBlack = true)
        tab("History")
        waitText("Подтягивания", substring = true)
    }

    @Test fun themeCyberpunkDark() = shoot("40-theme-cyberpunk-dark") {
        theme(ThemePalette.CYBERPUNK, ThemeMode.DARK)
        waitText("Можно тренировать", substring = true)
    }

    @Test fun appearanceSettings() = shoot("25-appearance") {
        theme(ThemePalette.FOREST, ThemeMode.SYSTEM)
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Оформление")
    }

    @Test fun widgetOpacity() = shoot("26-widget-opacity") {
        WidgetLook.setOpacity(ApplicationProvider.getApplicationContext(), 40)
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        listWith("Таймер отдыха").performScrollToNode(hasText("Прозрачность фона"))
        waitText("фон виден на 40%")
    }

    @Test fun protectedBackupPassword() = shoot("54-password") {
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        val button = "Сохранить с паролем (.stp)"
        listWith("Таймер отдыха").performScrollToNode(hasText(button))
        compose.onNodeWithText(button).performClick()
        waitText("Пароль копии")
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("пароль 1234")
        fields[1].performTextInput("пароль 123")
        compose.onNodeWithText("Сохранить").assertIsNotEnabled()
        compose.onNodeWithText("Пароли не совпадают").assertExists()
        fields[1].performTextInput("4")
        compose.onNodeWithText("Сохранить").assertIsEnabled()
    }

    @Test fun diagnostics() = shoot("55-diagnostics") {
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        listWith("Таймер отдыха").performScrollToNode(hasText("Диагностика"))
        compose.onNodeWithText("Диагностика").performClick()
        waitText("Скопировать отчёт")
        waitText("Android API", substring = true)
    }

    @Test fun driveBackup() = shoot("27-drive-backup") {
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        listWith("Таймер отдыха").performScrollToNode(hasText("Создать файл на Диске"))
        waitText("Создать файл на Диске")
    }

    @Test fun updateOffer() = shoot("28-update-offer") {
        val updates = ApplicationProvider.getApplicationContext<SonnikApp>().updates
        updates.offer.value = ReleaseInfo(
            version = "v1.29",
            pageUrl = "",
            apkUrl = "",
            notes = "- Новые темы оформления\n- Резервные копии на Google Диске",
            publishedAt = System.currentTimeMillis(),
            apkBytes = 7_586_445,
        )
        waitText("Новая версия SonnikToPower")
    }

    @Test fun aboutGithub() = shoot("32-about-github") {
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        listWith("Таймер отдыха").performScrollToNode(hasText("Отзыв, идея или ошибка"))
        waitText("★ Проект на GitHub")
    }

    @Test fun femaleBody() = shoot("33-female-body") {
        ApplicationProvider.getApplicationContext<SonnikApp>().settings.setFemaleBody(true)
        waitText("Можно тренировать", substring = true)
    }

    @Test fun bodyQuestion() = shoot("34-body-question") {
        ApplicationProvider.getApplicationContext<SonnikApp>().settings.setBodyTypeAsked(false)
        waitText("Силуэт на схеме мышц")
    }

    @Test fun measurements() = shoot("36-measurements") {
        waitText("Можно тренировать", substring = true)
        listWith("Можно тренировать").performScrollToNode(hasText("Провести замеры"))
        waitText("Замеры тела")
    }

    @Test fun measurementsBefore() = shoot("39-measurements-before") {
        waitText("Можно тренировать", substring = true)
        listWith("Можно тренировать").performScrollToNode(hasText("Провести замеры"))
        compose.onAllNodesWithText("Было", substring = true)[0].performClick()
        waitText("Было", substring = true)
    }

    @Test fun restorePreviewAndUndo() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        val repo = app.repository
        val before = inBackground { repo.dao.backupCounts() }
        inBackground { repo.importBackup(BackupCodec.encode(BackupFile())) }
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
        val undo = "Отменить последнее восстановление"
        listWith("Таймер отдыха").performScrollToNode(hasText(undo))
        click(undo)
        waitText("Тренировок — ${before.workouts}, замеров — ${before.measurements}", substring = true)
        click("Отмена")
        org.junit.Assert.assertEquals(BackupCounts(0, 0), inBackground { repo.dao.backupCounts() })
        click(undo)
        waitText("Восстановить")
        click("Восстановить")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Восстановить данные?").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Восстанавливаем данные…").fetchSemanticsNodes().isEmpty()
        }
        org.junit.Assert.assertEquals(before, inBackground { repo.dao.backupCounts() })
    }

    @Test fun settings() = shoot("08-settings") {
        compose.onAllNodesWithContentDescription("Настройки")[0].performClick()
        waitText("Таймер отдыха")
    }

    // Данные Garmin сидируются внутри этих четырёх тестов — остальные кадры остаются прежними.

    @Test fun readiness() = shoot("41-readiness") {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        // Карточка стоит ниже схемы мышц и собирается, только когда её прокрутили в кадр.
        listWith("Состояние мышц").performScrollToNode(hasText("Обновлено ", substring = true))
        waitText("Пульс покоя 53", substring = true)
    }

    @Test fun workoutHeartRate() = shoot("42-workout-hr") {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        openActiveWorkout()
        waitText("Пульс на тренировке")
        listWith("Пульс на тренировке").performScrollToNode(hasText("Время в зонах, мин"))
        waitText("Время в зонах, мин")
    }

    @Test fun statsSleep() = shoot("43-stats-sleep") {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        tab("Stats")
        waitText("Общая статистика")
        click("Здоровье")
        waitText("Сон и восстановление")
        waitText("Сон по ночам, часы")
        click("Пульс покоя")
        waitText("Пульс покоя, уд/мин")
    }

    @Test fun statsHrLoad() = shoot("44-stats-hr-load") {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        tab("Stats")
        waitText("Общая статистика")
        click("Здоровье")
        waitText("Сон и восстановление")
        // Узел остаётся в дереве даже при перекрытии графиком. Проверяем и сам рисунок вкладки.
        fun tabImage(): Bitmap {
            compose.waitForIdle()
            val bounds = compose.onNodeWithText("Здоровье").fetchSemanticsNode().boundsInWindow
            return compose.runOnUiThread {
                val bitmap = Bitmap.createBitmap(bounds.width.toInt(), bounds.height.toInt(), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.translate(-bounds.left, -bounds.top)
                compose.activity.window.decorView.draw(canvas)
                bitmap
            }
        }
        val tab = tabImage()
        listWith("Сон и восстановление").performScrollToNode(hasText("Нагрузка по пульсу за неделю"))
        waitText("Нагрузка по пульсу за неделю")
        assertTrue("При прокрутке график закрыл вкладку", tab.sameAs(tabImage()))
    }

    @Test fun healthDay() = shoot("45-health-day") {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        listWith("Состояние мышц").performScrollToNode(hasText("Обновлено ", substring = true))
        waitText("Шаги", substring = true)
        click("Готовность")
        waitText("Активность за день")
    }

    @Test fun healthSleep() = shoot("46-health-sleep") {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        listWith("Состояние мышц").performScrollToNode(hasText("Обновлено ", substring = true))
        waitText("Шаги", substring = true)
        click("Готовность")
        waitText("Активность за день")
        listWith("Активность за день").performScrollToNode(hasText("Оценки по составляющим"))
        waitText("Оценки по составляющим")
    }

    @Test fun healthPulse() = shoot("48-health-pulse") {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        listWith("Состояние мышц").performScrollToNode(hasText("Обновлено ", substring = true))
        waitText("Шаги", substring = true)
        click("Готовность")
        waitText("Активность за день")
        listWith("Активность за день").performScrollToNode(hasText("Заряжено", substring = true))
        waitText("Заряжено", substring = true)
    }

    /** Виджет «Данные с часов» просит открыть показатели суток — приложение открывает их, даже если уже запущено. */
    @Test fun widgetOpensTheDay() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        tab("Stats")
        waitText("Общая статистика")
        // onNewIntent защищён — вызываем как его вызывает система, когда приложение уже открыто.
        val onNewIntent = MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }
        compose.runOnUiThread {
            val intent = Intent(compose.activity, MainActivity::class.java).putExtra(MainActivity.EXTRA_HEALTH_DAY, LocalDate.now().toString())
            onNewIntent(compose.activity, intent)
        }
        waitText("Активность за день")
    }

    @Test fun statsWellness() = shoot("47-stats-wellness") {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        inBackground { seedGarminData(app.repository, app.settings) }
        tab("Stats")
        waitText("Общая статистика")
        click("Здоровье")
        waitText("Сон и восстановление")
        click("Шаги в среднем")
        waitText("Шаги за день")
    }

    @Test
    @Config(qualifiers = "+night")
    fun workoutDark() = shoot("09-workout-dark") {
        openActiveWorkout()
        waitText("Рекорд", substring = true)
    }

    private fun openActiveWorkout() {
        waitText("Продолжить")
        compose.onAllNodesWithText("Продолжить")[0].assertIsDisplayed().performClick()
    }

    /**
     * Вертикальный список экрана, в котором есть текст [marker]. Соседние вкладки пейджера тоже
     * собраны (и их координаты вне экрана ненадёжны), поэтому список узнаём по содержимому.
     */
    private fun listWith(marker: String): SemanticsNodeInteraction {
        compose.waitForIdle()
        val vertical = hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val id = compose.onAllNodes(vertical and hasAnyDescendant(hasText(marker, substring = true)))[0]
            .fetchSemanticsNode().id
        lastList = SemanticsMatcher("list #$id") { it.id == id }
        return compose.onNode(lastList!!)
    }

    /** Последний найденный [listWith] список — в нём ищет [click] с inList = true. */
    private var lastList: SemanticsMatcher? = null

    /** Нажатие на вкладку в нижней панели. */
    private fun tab(name: String) {
        val title = compose.activity.getString(mapOf(
            "History" to R.string.nav_history, "Stats" to R.string.nav_stats,
            "Exercises" to R.string.nav_exercises, "Inventory" to R.string.nav_inventory,
        ).getValue(name))
        compose.waitForIdle()
        compose.onNodeWithTag("tab_$name").performClick()
        // Перелистывание анимируется: даём анимации гарантированно закончиться, затем проверяем,
        // что заголовок вкладки стоит на месте вверху экрана.
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(title).fetchSemanticsNodes().any {
                it.boundsInRoot.top < 300f && it.boundsInRoot.left in 0f..200f
            }
        }
        compose.waitForIdle()
    }

    /** Нажатие на текст; inList — только внутри последнего списка [listWith] (соседние вкладки собраны тоже). */
    private fun click(text: String, inList: Boolean = false) {
        compose.waitForIdle()
        val matcher = if (inList) hasText(text) and hasAnyAncestor(lastList!!) else hasText(text)
        compose.onAllNodes(matcher)[0].performClick()
    }




    private fun waitText(text: String, substring: Boolean = false) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun shoot(name: String, steps: () -> Unit) {
        steps()
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            view.draw(canvas)
            // Диалог — отдельное окно: дорисовываем его по центру поверх затемнения.
            ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.let { dialog ->
                canvas.drawColor(0x99000000.toInt())
                canvas.save()
                canvas.translate((view.width - dialog.width) / 2f, (view.height - dialog.height) / 2f)
                dialog.draw(canvas)
                canvas.restore()
            }
            val dir = File("build/screenshots").apply { mkdirs() }
            if (System.getenv("SCREENSHOTS") == "1") {
                FileOutputStream(File(dir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}

/** Демо-данные: инвентарь, упражнения, шаблон, восемь прошлых тренировок и одна текущая. */
suspend fun seedDemoData(repo: Repository, settings: AppSettings, russian: Boolean = true) {
    fun local(ru: String, en: String) = if (russian) ru else en
    val dao = repo.dao
    // Упражнения по умолчанию заменяем демо-набором.
    repo.seedDefaultsIfNeeded(settings, russian = russian)
    dao.clearExercises()
    val day = 86_400_000L
    val now = System.currentTimeMillis()

    val d10 = EquipmentEntity(type = "DUMBBELL", weight = 10.0)
    val d12 = EquipmentEntity(type = "DUMBBELL", weight = 12.0)
    val d14 = EquipmentEntity(type = "DUMBBELL", weight = 14.0)
    val red = EquipmentEntity(name = local("Красная", "Red"), type = "BAND", minResistance = 7.0, maxResistance = 16.0, color = 0xFFE53935)
    val blue = EquipmentEntity(name = local("Синяя", "Blue"), type = "BAND", minResistance = 11.0, maxResistance = 23.0, color = 0xFF1E88E5)
    dao.insertEquipment(listOf(d10, d12, d14, red, blue))

    val press = ExerciseEntity(name = local("Жим гантелей лёжа", "Dumbbell bench press"), trackWeight = true, equipmentType = "DUMBBELL", muscles = "CHEST,FRONT_DELTS,TRICEPS", repMin = 8, repMax = 12,
        technique = com.sonnik.topower.data.TECHNIQUE.getValue("Жим гантелей лёжа").let { if (russian) it.first else it.second })
    val pull = ExerciseEntity(name = local("Подтягивания", "Pull-ups"), trackWeight = true, useBodyWeight = true, muscles = "LATS,BICEPS", repMin = 5, repMax = 8)
    val row = ExerciseEntity(name = local("Тяга резины к поясу", "Band row"), trackWeight = true, equipmentType = "BAND", muscles = "LATS,REAR_DELTS")
    val plank = ExerciseEntity(name = local("Планка", "Plank"), trackReps = false, trackTime = true, muscles = "ABS")
    val squat = ExerciseEntity(name = local("Приседания", "Squats"), trackWeight = true, useBodyWeight = true, muscles = "QUADS,GLUTES")
    dao.insertExercises(listOf(press, pull, row, plank, squat))

    val templateId = repo.createTemplate(local("Верх тела", "Upper body"))
    repo.addExercisesToTemplate(templateId, listOf(press.id, pull.id, row.id, plank.id))
    repo.addExercisesToTemplate(repo.createTemplate(local("Ноги", "Legs")), listOf(squat.id))
    repo.addExercisesToTemplate(repo.createTemplate(local("Кор", "Core")), listOf(plank.id))

    suspend fun workout(start: Long, finished: Boolean, bodyWeight: Double, sets: List<Pair<ExerciseEntity, List<SetEntity>>>, watch: Boolean) {
        val w = WorkoutEntity(
            startedAt = start,
            finishedAt = if (finished) start + 70 * 60_000 else null,
            bodyWeight = bodyWeight,
            maxHeartRate = if (watch) 158 else null,
            avgHeartRate = if (watch) 121 else null,
            watchDurationSec = if (watch) 4200 else null,
            calories = if (watch) 520 else null,
        )
        dao.upsertWorkout(w)
        sets.forEachIndexed { i, (exercise, list) ->
            val we = WorkoutExerciseEntity(workoutId = w.id, exerciseId = exercise.id, position = i, plannedSets = 3, recoveryHours = 72)
            dao.upsertWorkoutExercise(we)
            list.forEachIndexed { j, s -> dao.upsertSet(s.copy(workoutExerciseId = we.id, position = j)) }
        }
    }

    fun s(reps: Int? = null, weight: Double? = null, sec: Int? = null, pair: Boolean = false, eq: String? = null,
          eq2: String? = null, bandMin: Double? = null, warmup: Boolean = false) =
        SetEntity(workoutExerciseId = "", position = 0, reps = reps, weight = weight, durationSec = sec, pair = pair,
            equipmentId = eq, equipment2Id = eq2, bandMin = bandMin, isWarmup = warmup)

    for (i in 0 until 8) {
        val dumbbell = if (i < 4) d10 else d12
        workout(
            start = now - (9 - i) * 3 * day,
            finished = true,
            bodyWeight = 82.0 - i * 0.4,
            watch = i % 2 == 0,
            sets = listOf(
                press to List(3) { s(reps = 10 + i % 3, weight = dumbbell.weight, pair = true, eq = dumbbell.id) },
                pull to List(3) { s(reps = 8) },
                row to List(3) { s(reps = 15, weight = if (i < 5) 16.0 else 39.0, bandMin = if (i < 5) 7.0 else 18.0, eq = red.id, eq2 = if (i < 5) null else blue.id) },
                plank to listOf(s(sec = 60 + i * 5)),
            ) + if (i == 5) listOf(squat to List(3) { s(reps = 20) }) else emptyList(),
        )
    }
    // Замеры тела: месяц назад и два дня назад.
    repo.saveMeasurements(
        mapOf(MeasurementPart.BICEPS to 36.0, MeasurementPart.FOREARM to 29.5, MeasurementPart.CHEST to 101.0, MeasurementPart.WAIST to 84.0,
            MeasurementPart.HIPS to 98.0, MeasurementPart.THIGH to 58.0, MeasurementPart.CALF to 38.0),
        takenAt = now - 30 * day,
    )
    repo.saveMeasurements(
        mapOf(MeasurementPart.BICEPS to 37.2, MeasurementPart.FOREARM to 30.0, MeasurementPart.CHEST to 103.5, MeasurementPart.WAIST to 82.5,
            MeasurementPart.HIPS to 99.5, MeasurementPart.THIGH to 59.5, MeasurementPart.CALF to 38.5),
        takenAt = now - 2 * day,
    )
    // Ноги — полтора дня назад: на схеме промежуточный цвет между красным и зелёным.
    workout(
        start = now - 36 * 3_600_000L,
        finished = true,
        bodyWeight = 79.0,
        watch = false,
        sets = listOf(squat to List(3) { s(reps = 25) }),
    )
    workout(
        start = now - 20 * 60_000,
        finished = false,
        bodyWeight = 78.8,
        watch = false,
        sets = listOf(
            press to listOf(s(reps = 12, weight = 10.0, pair = true, eq = d10.id, warmup = true), s(reps = 12, weight = 14.0, pair = true, eq = d14.id)),
            pull to listOf(s(reps = 8)),
            row to emptyList(),
            // План выполнен — упражнение свёрнуто в строку «3 из 3».
            plank to List(3) { s(sec = 90) },
        ),
    )
}

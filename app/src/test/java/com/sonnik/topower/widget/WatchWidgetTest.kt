package com.sonnik.topower.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.R
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.domain.formatBig
import com.sonnik.topower.ui.common.formatClock
import com.sonnik.topower.ui.common.formatDate
import com.sonnik.topower.ui.health.dayMillis
import com.sonnik.topower.ui.health.distanceText
import com.sonnik.topower.ui.workout.formatHoursMinutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/**
 * Виджет «Данные с часов»: какие ряды из каких показателей получаются и как они ложатся
 * на разметку. Разметку разворачивают настоящие RemoteViews — как на рабочем столе.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-rRU-w360dp-xhdpi")
class WatchWidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val today = LocalDate.now()
    private val zone = ZoneId.systemDefault()

    /** 14:35 сегодня — время последней синхронизации в тестах. */
    private val syncedAt = today.atTime(14, 35).atZone(zone).toInstant().toEpochMilli()

    @Test fun yesterdayAndHiddenAdviceShowDateInsteadOfVerdict() {
        val yesterday = today.minusDays(1)
        val older = watchWidgetModel(context, baseline(yesterday) + fullDay(yesterday))
        assertEquals(formatDate(dayMillis(yesterday.toString(), zone)!!), older.subtitle)
        val sleep = watchWidgetModel(context, listOf(day(today) { copy(sleepSec = 8 * 3600) }))
        assertEquals(context.getString(R.string.health_only_sleep), sleep.subtitle)
        val app = context.applicationContext as com.sonnik.topower.SonnikApp
        app.settings.setReadinessAdvice(false)
        val hidden = watchWidgetModel(context, baseline(today) + fullDay(today))
        assertEquals(formatDate(dayMillis(today.toString(), zone)!!), hidden.subtitle)
    }

    private fun day(date: LocalDate, fill: HealthDayEntity.() -> HealthDayEntity = { this }) =
        HealthDayEntity(date = date.toString()).fill()

    /** Полные сутки — есть всё, что показывает виджет. */
    private fun fullDay(date: LocalDate) = day(date) {
        copy(
            sleepSec = 7 * 3600 + 15 * 60, restingHr = 53, steps = 8123, avgStress = 27,
            bodyBatteryLatest = 31, hrv = 45, distanceM = 6123, activeKcal = 420, spo2Avg = 97, respirationAvg = 15,
        )
    }

    /** Две недели до [end] — по ним обычный уровень для оценки готовности. */
    private fun baseline(end: LocalDate) = (1..14).map { day(end.minusDays(it.toLong())) { copy(restingHr = 55, hrv = 40) } }

    private fun rows(vararg pairs: Pair<Int, String>) =
        pairs.map { (label, value) -> WatchWidgetRow(context.getString(label), value) }

    /** Полные сутки: заголовок «Готовность» с баллом, ряды по порядку, время синхронизации. */
    @Test fun fullDayGivesScoreAndAllRows() {
        val model = watchWidgetModel(context, baseline(today) + fullDay(today), syncedAt)

        assertEquals(today.toString(), model.day)
        assertTrue("оценка готовности: ${model.score}", model.score != null && model.score in 80..100)
        assertEquals(context.getString(R.string.health_verdict_good), model.subtitle)
        assertEquals(context.getString(R.string.widget_watch_synced, "14:35"), model.synced)
        assertEquals(
            rows(
                R.string.health_sleep to formatHoursMinutes(7 * 3600 + 15 * 60),
                R.string.health_rhr to "53",
                R.string.health_steps to formatBig(8123.0),
                R.string.health_stress to "27",
                R.string.health_body_battery to "31",
                R.string.health_hrv to context.getString(R.string.health_ms, 45),
                R.string.health_distance to distanceText(context, 6123),
                R.string.health_active_kcal to formatBig(420.0),
                R.string.health_spo2 to "97",
                R.string.health_respiration to "15",
            ),
            model.rows,
        )
    }

    /** Чего часы не записали, того нет в ряду; без сна и пульса покоя оценки не будет — под заголовком дата. */
    @Test fun missingMetricsAreSkipped() {
        val model = watchWidgetModel(
            context,
            // Вчера сон был, но показываются последние сутки — сегодня.
            listOf(day(today) { copy(steps = 3500, bodyBatteryEnd = 12) }, day(today.minusDays(1)) { copy(sleepSec = 3600) }),
        )

        assertEquals(today.toString(), model.day)
        assertNull(model.score)
        assertEquals(formatDate(dayMillis(today.toString(), zone)!!), model.subtitle)
        assertEquals(rows(R.string.health_steps to formatBig(3500.0), R.string.health_body_battery to "12"), model.rows)
        assertEquals("", model.synced)
    }

    /** Часы давно не синхронизировались: показываются последние сутки, какие бы старые они ни были. */
    @Test fun latestDayIsShownHoweverOld() {
        val old = today.minusDays(40)
        assertEquals(old.toString(), watchWidgetModel(context, listOf(day(old) { copy(steps = 100) })).day)
    }

    @Test fun noDataAtAll() {
        val model = watchWidgetModel(context, emptyList())

        assertNull(model.day)
        assertNull(model.score)
        assertEquals(context.getString(R.string.widget_watch_no_data), model.subtitle)
        assertTrue(model.rows.isEmpty())
    }

    /** Разметка как на рабочем столе: заголовок, балл, пять рядов показателей. */
    @Test fun viewsLayOutTheModel() {
        val model = watchWidgetModel(context, baseline(today) + fullDay(today), syncedAt)
        val view = views(context, model).apply(context, FrameLayout(context))

        assertEquals(context.getString(R.string.health_readiness), view.text(R.id.watch_title))
        assertEquals(model.score.toString(), view.text(R.id.watch_score))
        assertEquals(context.getString(R.string.health_verdict_good), view.text(R.id.watch_verdict))
        assertEquals("· " + context.getString(R.string.widget_watch_synced, "14:35"), view.text(R.id.watch_synced))
        assertEquals(context.getString(R.string.health_sleep), view.text(R.id.watch_label_1))
        assertEquals("7:15", view.text(R.id.watch_value_1))
        assertEquals(context.getString(R.string.health_hrv), view.text(R.id.watch_label_6))
        assertEquals(context.getString(R.string.health_ms, 45), view.text(R.id.watch_value_6))
        assertEquals("15", view.text(R.id.watch_value_10))
        ROWS.forEach { assertEquals(View.VISIBLE, view.findViewById<View>(it).visibility) }
    }

    /**
     * Три показателя — два ряда, во втором одна ячейка. Ни сна, ни пульса покоя — оценки готовности
     * нет: заголовок «Показатели за день», под ним дата, балла нет.
     */
    @Test fun emptyCellsAndRowsAreHidden() {
        val model = watchWidgetModel(context, listOf(day(today) { copy(steps = 100, avgStress = 30, hrv = 50) }))
        val view = views(context, model).apply(context, FrameLayout(context))

        assertNull(model.score)
        assertEquals(context.getString(R.string.health_day_title), view.text(R.id.watch_title))
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_score).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_synced).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.watch_row_2).visibility)
        assertEquals(context.getString(R.string.health_hrv), view.text(R.id.watch_label_3))
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_label_4).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_value_4).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_row_3).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_row_5).visibility)
    }

    @Test fun reusingWidgetAfterErasureClearsOldHealthText() {
        val old = watchWidgetModel(context, baseline(today) + fullDay(today), syncedAt)
        val view = views(context, old).apply(context, FrameLayout(context))
        assertEquals("7:15", view.text(R.id.watch_value_1))
        views(context, watchWidgetModel(context, emptyList())).reapply(context, view)
        listOf(R.id.watch_score, R.id.watch_synced, R.id.watch_value_1, R.id.watch_value_10).forEach {
            assertEquals("", view.text(it))
        }
        assertEquals(context.getString(R.string.widget_watch_no_data), view.text(R.id.watch_verdict))
    }

    @Test fun noDataViews() {
        val view = views(context, watchWidgetModel(context, emptyList())).apply(context, FrameLayout(context))

        assertEquals(context.getString(R.string.widget_watch_label), view.text(R.id.watch_title))
        assertEquals(context.getString(R.string.widget_watch_no_data), view.text(R.id.watch_verdict))
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_score).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_row_1).visibility)
    }

    /** Виджет появляется в списке виджетов лаунчера с первыми данными и больше не трогается. */
    @Test fun listedInLauncherOnce() {
        val component = ComponentName(context, WatchWidget::class.java)
        val manager = context.packageManager
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, manager.getComponentEnabledSetting(component))

        WatchWidget.listInLauncher(context)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, manager.getComponentEnabledSetting(component))

        WatchWidget.listInLauncher(context)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, manager.getComponentEnabledSetting(component))
    }

    /** Высота виджета → число рядов: в минимальные 4×2 (110 dp) — три ряда, повыше — больше; крупный шрифт их уменьшает. */
    @Test fun rowsDependOnHeight() {
        assertEquals(2, WatchWidget.rowsForHeight(64))
        assertEquals(3, WatchWidget.rowsForHeight(110))
        assertEquals(4, WatchWidget.rowsForHeight(122))
        assertEquals(5, WatchWidget.rowsForHeight(139))
        assertEquals(5, WatchWidget.rowsForHeight(200))
        assertEquals(3, WatchWidget.rowsForHeight(130, fontScale = 1.3f))
        assertEquals(2, WatchWidget.rowsForHeight(110, fontScale = 1.3f))
    }

    /**
     * Показанные ряды целиком внутри карточки при любой высоте: расчёт по высоте не обещает ряда,
     * который не влезет, а следующий скрыт целиком.
     */
    @Test fun rowsFitTheirHeight() {
        val model = watchWidgetModel(context, baseline(today) + fullDay(today), syncedAt)
        listOf(110, 122, 139, 150).forEach { heightDp ->
            val rows = WatchWidget.rowsForHeight(heightDp)
            val root = layOut(views(context, model, rows), widthDp = 328, heightDp = heightDp)
            val last = root.findViewById<View>(ROWS[rows - 1])
            val bottom = root.height - px(10) // нижний отступ карточки
            assertTrue("$heightDp dp, рядов $rows: низ ряда ${last.bottom} ниже $bottom", last.bottom <= bottom)
            if (rows < ROWS.size) assertEquals(View.GONE, root.findViewById<View>(ROWS[rows]).visibility)
        }
    }

    /** Размеры из сведений лаунчера: с Android 12 — список размеров; раньше — пара «минимум — максимум». */
    @Test fun sizesReadFromLauncherOptions() {
        val sized = Bundle().apply {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(328f, 110f), SizeF(584f, 110f)))
        }
        assertEquals(listOf(SizeF(328f, 110f), SizeF(584f, 110f)), WatchWidget.sizesOf(sized))

        val legacy = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 400)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 160)
        }
        assertEquals(listOf(SizeF(180f, 110f), SizeF(400f, 160f)), WatchWidget.sizesOf(legacy))
        assertTrue(WatchWidget.sizesOf(Bundle()).isEmpty())
    }

    /** Виджеты на столе получают разметку под свой размер: в низкий — три ряда, в высокий — все пять. */
    @Test fun updateFollowsWidgetSize() {
        val manager = AppWidgetManager.getInstance(context)
        val shadow = shadowOf(manager)
        val provider = ComponentName(context, WatchWidget::class.java)
        val low = 41
        val tall = 42
        AppWidgetProviderInfo().apply { this.provider = provider }.let { info ->
            shadow.addBoundWidget(low, info)
            shadow.addBoundWidget(tall, info)
        }
        fun sized(id: Int, heightDp: Int) = manager.updateAppWidgetOptions(
            id,
            Bundle().apply { putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(328f, heightDp.toFloat()))) },
        )
        sized(low, 110)
        sized(tall, 150)

        WatchWidget.update(context, baseline(today) + fullDay(today), syncedAt)

        val lowView = shadow.getViewFor(low)
        assertEquals(context.getString(R.string.health_readiness), lowView.findViewById<TextView>(R.id.watch_title).text.toString())
        assertEquals("· " + context.getString(R.string.widget_watch_synced, "14:35"), lowView.findViewById<TextView>(R.id.watch_synced).text.toString())
        assertEquals(View.VISIBLE, lowView.findViewById<View>(R.id.watch_row_3).visibility)
        assertEquals(View.GONE, lowView.findViewById<View>(R.id.watch_row_4).visibility)

        val tallView = shadow.getViewFor(tall)
        assertEquals(View.VISIBLE, tallView.findViewById<View>(R.id.watch_row_5).visibility)
        assertEquals("15", tallView.findViewById<TextView>(R.id.watch_value_10).text.toString())
    }

    /** refresh читает последние сутки из базы приложения — так виджет обновляется при размещении, смене размера и прозрачности. */
    @Test fun refreshReadsTheDatabase() {
        val app = context.applicationContext as SonnikApp
        val shadow = shadowOf(AppWidgetManager.getInstance(context))
        AppWidgetProviderInfo().apply { provider = ComponentName(context, WatchWidget::class.java) }.let { shadow.addBoundWidget(77, it) }

        inBackground {
            app.repository.saveHealthDays(baseline(today) + fullDay(today))
            WatchWidget.refresh(context)
        }

        val view = shadow.getViewFor(77)
        assertEquals("7:15", view.findViewById<TextView>(R.id.watch_value_1).text.toString())
        // Синхронизации ещё не было — время данных не показывается.
        assertEquals(View.GONE, view.findViewById<View>(R.id.watch_synced).visibility)
    }

    /** Синхронизация или импорт копии записали показатели: виджет перерисовывается сам и включается в списке виджетов. */
    @Test fun dataChangeRedrawsTheWidget() {
        val app = context.applicationContext as SonnikApp
        val shadow = shadowOf(AppWidgetManager.getInstance(context))
        AppWidgetProviderInfo().apply { provider = ComponentName(context, WatchWidget::class.java) }.let { shadow.addBoundWidget(78, it) }

        inBackground { app.repository.saveHealthDays(baseline(today) + fullDay(today)) }
        // База сообщает об изменении не сразу, а приложение пережидает залп записей — прокручиваем
        // главный поток шагами, пока виджет не перерисуется.
        val looper = shadowOf(Looper.getMainLooper())
        awaitUntil {
            looper.idleFor(Duration.ofMillis(400))
            shadow.getViewFor(78)?.findViewById<TextView>(R.id.watch_value_1)?.text?.toString() == "7:15"
        }

        assertEquals(context.getString(R.string.health_readiness), shadow.getViewFor(78).findViewById<TextView>(R.id.watch_title).text.toString())
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, context.packageManager.getComponentEnabledSetting(ComponentName(context, WatchWidget::class.java)))
    }

    /** Картинки виджета 4×2 для документации: светлая и тёмная. */
    @Test fun lightPicture() = picture("49-widget-watch")

    @Test
    @Config(qualifiers = "+night")
    fun darkPicture() = picture("50-widget-watch-dark")

    private fun picture(name: String) {
        val model = watchWidgetModel(context, baseline(today) + fullDay(today), syncedAt)
        val view = layOut(views(context, model, WatchWidget.rowsForHeight(150)), widthDp = 328, heightDp = 150)
        val width = view.width
        val height = view.height
        val margin = px(16)
        val bitmap = Bitmap.createBitmap(width + 2 * margin, height + 2 * margin, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF3A5A8C.toInt()) // условные обои
        canvas.translate(margin.toFloat(), margin.toFloat())
        view.draw(canvas)
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** Виджет размером [widthDp] × [heightDp], разложенный настоящими View (xhdpi: 2 px в dp). */
    private fun layOut(remoteViews: RemoteViews, widthDp: Int, heightDp: Int): View {
        val width = px(widthDp)
        val height = px(heightDp)
        val view = remoteViews.apply(context, FrameLayout(context))
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        return view
    }

    private fun px(dp: Int): Int = (dp * context.resources.displayMetrics.density).toInt()

    /** Выполняет [block] в фоне, прокручивая очередь главного потока, пока он не закончится (иначе взаимная блокировка с базой). */
    private fun <T> inBackground(block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.IO).async { block() }
        val looper = shadowOf(Looper.getMainLooper())
        while (!job.isCompleted) {
            looper.idle()
            Thread.sleep(5)
        }
        return runBlocking { job.await() }
    }

    /** Ждёт работу другого потока — не дольше нескольких секунд. */
    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue("виджет не перерисовался", condition())
    }

    private fun View.text(id: Int): String = findViewById<TextView>(id).text.toString()

    private companion object {
        val ROWS = listOf(R.id.watch_row_1, R.id.watch_row_2, R.id.watch_row_3, R.id.watch_row_4, R.id.watch_row_5)
    }
}

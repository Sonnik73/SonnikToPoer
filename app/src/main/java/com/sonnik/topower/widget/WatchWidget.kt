package com.sonnik.topower.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.sonnik.topower.Flavor
import com.sonnik.topower.MainActivity
import com.sonnik.topower.R
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.domain.formatBig
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.domain.readiness
import com.sonnik.topower.ui.common.formatClock
import com.sonnik.topower.ui.common.formatDate
import com.sonnik.topower.ui.health.dayMillis
import com.sonnik.topower.ui.health.distanceText
import com.sonnik.topower.ui.health.readinessLabel
import com.sonnik.topower.ui.muscles.recoveryColor
import com.sonnik.topower.ui.workout.formatHoursMinutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Виджет «Данные с часов»: готовность за последние сутки и дневные показатели — сон, пульс покоя,
 * шаги, стресс, Body Battery, HRV — не открывая приложения. Оформление и прозрачность фона —
 * как у виджета мышц. Перерисовывается, когда синхронизация с Garmin или импорт копии меняют
 * показатели (см. SonnikApp), и раз в полчаса; сам синхронизацию не запускает. Показывает столько
 * рядов, сколько помещается в высоту виджета ([rowsForHeight]).
 *
 * Пока в приложении нет ни одних суток с показателями, виджет не показывается в списке виджетов
 * лаунчера — пользователям без часов он не нужен. Приёмник по умолчанию выключен в манифесте,
 * [listInLauncher] включает его с первыми данными.
 */
class WatchWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = updateSoon(context)

    /** Виджет растянули или повернули телефон: в новую высоту помещается другое число рядов. */
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        updateSoon(context)

    /** Читает данные и перерисовывает виджет в фоне, пока приёмнику разрешено работать (goAsync). */
    private fun updateSoon(context: Context) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refresh(context)
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        /** Сколько суток читаются: обычный уровень для оценки готовности — две недели до показанных суток. */
        const val DAYS = 16

        /** Рядов показателей в разметке — столько влезает в виджет 4×3. */
        const val MAX_ROWS = 5

        /**
         * Высота в dp отступов карточки и заголовка (без масштаба шрифта) и одного ряда показателей:
         * 34 sp + 20 dp и 15 sp + 2 dp. По ним [rowsForHeight] решает, сколько рядов показывать.
         */
        internal const val HEADER_SP = 34f
        internal const val HEADER_DP = 20f
        internal const val ROW_SP = 15f
        internal const val ROW_DP = 2f

        /** Перерисовывает виджет по текущим данным (при размещении, раз в полчаса и после смены прозрачности). */
        suspend fun refresh(context: Context) {
            val app = context.applicationContext as SonnikApp
            // В сборке без сети объекта синхронизации нет — обращение к нему бросает исключение.
            val syncedAt = if (Flavor.GARMIN) app.garmin.state.value.lastSyncAt else 0L
            update(context, app.repository.lastHealthDays(DAYS), syncedAt)
        }

        /**
         * Перерисовывает все виджеты «Данные с часов» по последним суткам [days] (в любом порядке).
         * [lastSyncAt] — когда показатели получены с сервера; 0 — неизвестно (сборка без сети).
         */
        fun update(context: Context, days: List<HealthDayEntity>, lastSyncAt: Long = 0L) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, WatchWidget::class.java))
            if (ids.isEmpty()) return
            val model = watchWidgetModel(context, days, lastSyncAt)
            ids.forEach { id -> manager.updateAppWidget(id, sizedViews(context, model, manager.getAppWidgetOptions(id))) }
        }

        /**
         * Разметка под размер виджета: сколько рядов влезает по высоте, решает [rowsForHeight], —
         * лишние ряды скрываются целиком, а не обрезаются. С Android 12 лаунчер получает вариант
         * на каждый свой размер (портрет и альбом) и выбирает подходящий; раньше ориентаций нет —
         * берём наименьшую высоту. Размеров лаунчер не назвал — показываем всё.
         */
        private fun sizedViews(context: Context, model: WatchWidgetModel, options: Bundle): RemoteViews {
            val sizes = sizesOf(options).distinct()
            if (sizes.isEmpty()) return views(context, model, MAX_ROWS)
            val scale = context.resources.configuration.fontScale
            fun rows(height: Float) = rowsForHeight(height.toInt(), scale)
            // Ключи — настоящие размеры «ширина × высота»: лаунчер выбирает наименьший вариант, вмещающий виджет,
            // и с выдуманной шириной всегда выбирался бы самый большой.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sizes.size > 1) {
                return RemoteViews(sizes.associateWith { size -> views(context, model, rows(size.height)) })
            }
            return views(context, model, rows(sizes.minOf { it.height }))
        }

        /** Размеры виджета в dp, как их видит лаунчер: с Android 12 — список размеров, раньше — минимум и максимум. */
        internal fun sizesOf(options: Bundle): List<SizeF> = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)?.forEach { size ->
                    if (size.height > 0f) add(size)
                }
            }
            val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            listOf(
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0),
            ).forEachIndexed { index, height ->
                if (height > 0) add(SizeF((if (index == 0) minWidth else maxWidth).toFloat(), height.toFloat()))
            }
        }

        /**
         * Сколько рядов показателей помещается в высоту [heightDp] при масштабе шрифта [fontScale].
         * Меньше двух не бывает: важные показатели показываются даже тесно.
         */
        internal fun rowsForHeight(heightDp: Int, fontScale: Float = 1f): Int =
            ((heightDp - HEADER_DP - HEADER_SP * fontScale) / (ROW_DP + ROW_SP * fontScale)).toInt().coerceIn(2, MAX_ROWS)

        /**
         * Показывает виджет в списке виджетов лаунчера — когда в приложении появляются первые
         * данные с часов. Повторно ничего не делает. Обратного нет: выключенный приёмник лишил бы
         * рабочего стола виджеты, которые уже добавлены.
         */
        fun listInLauncher(context: Context) {
            val component = ComponentName(context, WatchWidget::class.java)
            val manager = context.packageManager
            if (manager.getComponentEnabledSetting(component) != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) return
            manager.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        }
    }
}

/** Что показывает виджет: показанные сутки, балл готовности, строка под заголовком и ряды показателей. */
internal data class WatchWidgetModel(
    /** Сутки «YYYY-MM-DD»; null — данных с часов нет. */
    val day: String?,
    /** Балл готовности 0–100; null — оценки для этих суток нет. */
    val score: Int?,
    /** Вердикт готовности, а без неё — дата суток; без данных — «Пока нет данных с часов». */
    val subtitle: String,
    /** Когда показатели получены с сервера, например «данные на 14:35»; пусто — неизвестно. */
    val synced: String,
    val rows: List<WatchWidgetRow>,
)

/** Одна ячейка ряда виджета: «подпись — значение». */
internal data class WatchWidgetRow(val label: String, val value: String)

/**
 * Показатели последних суток для виджета. Сутки берутся последние по дате — как у карточки
 * «Готовность» на главной; ряды идут по важности, чего часы не записали — того нет.
 */
internal fun watchWidgetModel(
    context: Context,
    days: List<HealthDayEntity>,
    lastSyncAt: Long = 0L,
): WatchWidgetModel {
    val synced = lastSyncAt.takeIf { it > 0L }?.let { context.getString(R.string.widget_watch_synced, formatClock(it)) }.orEmpty()
    val day = days.maxByOrNull { it.date }
        ?: return WatchWidgetModel(null, null, context.getString(R.string.widget_watch_no_data), "", emptyList())
    val readiness = readiness(day, days.filter { it.date < day.date })
    val today = day.date == java.time.LocalDate.now().toString()
    val advice = (context.applicationContext as SonnikApp).settings.readinessAdvice.value
    val subtitle = readiness?.takeIf { today }?.let { readinessLabel(it, today, advice) }?.let { context.getString(it) }
        ?: dayMillis(day.date, ZoneId.systemDefault())?.let { formatDate(it) } ?: day.date
    val rows = buildList {
        day.sleepSec?.takeIf { it > 0 }?.let { add(WatchWidgetRow(context.getString(R.string.health_sleep), formatHoursMinutes(it))) }
        day.restingHr?.takeIf { it > 0 }?.let { add(WatchWidgetRow(context.getString(R.string.health_rhr), it.toString())) }
        day.steps?.takeIf { it > 0 }?.let { add(WatchWidgetRow(context.getString(R.string.health_steps), formatBig(it.toDouble()))) }
        day.avgStress?.let { add(WatchWidgetRow(context.getString(R.string.health_stress), it.toString())) }
        // Текущий уровень — как «Уровень сейчас» на экране суток; за прошедший день — уровень на его конец.
        (day.bodyBatteryLatest ?: day.bodyBatteryEnd)?.let { add(WatchWidgetRow(context.getString(R.string.health_body_battery), it.toString())) }
        day.hrv?.takeIf { it > 0 }?.let { add(WatchWidgetRow(context.getString(R.string.health_hrv), context.getString(R.string.health_ms, it))) }
        day.distanceM?.takeIf { it > 0 }?.let { add(WatchWidgetRow(context.getString(R.string.health_distance), distanceText(context, it))) }
        day.activeKcal?.takeIf { it > 0 }?.let { add(WatchWidgetRow(context.getString(R.string.health_active_kcal), formatBig(it.toDouble()))) }
        day.spo2Avg?.takeIf { it > 0 }?.let { add(WatchWidgetRow(context.getString(R.string.health_spo2), it.toString())) }
        day.respirationAvg?.takeIf { it > 0 }?.let { add(WatchWidgetRow(context.getString(R.string.health_respiration), formatNumber(it.toDouble(), 1))) }
    }
    return WatchWidgetModel(day.date, readiness?.score, subtitle, synced, rows)
}

/** Разметка виджета по модели: заголовок, балл и не больше [maxRows] рядов; пустые ячейки и ряды скрыты. */
internal fun views(
    context: Context,
    model: WatchWidgetModel,
    maxRows: Int = WatchWidget.MAX_ROWS,
): RemoteViews = RemoteViews(context.packageName, R.layout.widget_watch).apply {
    setInt(R.id.widget_bg, "setImageAlpha", WidgetLook.alpha(context))
    setTextViewText(
        R.id.watch_title,
        context.getString(
            when {
                model.day == null -> R.string.widget_watch_label
                model.score != null -> R.string.health_readiness
                else -> R.string.health_day_title
            },
        ),
    )
    text(R.id.watch_verdict, model.subtitle)
    text(R.id.watch_synced, model.synced.takeIf { it.isNotEmpty() }?.let { "· $it" }.orEmpty())
    val score = model.score
    if (score != null) {
        setTextViewText(R.id.watch_score, score.toString())
        setViewVisibility(R.id.watch_score, View.VISIBLE)
        // Балл и вердикт — цветом восстановления, как на карточке главной.
        setTextColor(R.id.watch_score, recoveryColor(score / 100f).toArgb())
        setTextColor(R.id.watch_verdict, recoveryColor(score / 100f).toArgb())
    } else {
        setViewVisibility(R.id.watch_score, View.GONE)
        setTextColor(R.id.watch_verdict, context.getColor(R.color.widget_text_secondary))
    }
    val shown = model.rows.take(maxRows * 2)
    CELLS.forEachIndexed { index, cell ->
        val row = shown.getOrNull(index)
        if (row != null) {
            setTextViewText(cell.label, row.label)
            setTextViewText(cell.value, row.value)
        }
        setViewVisibility(cell.label, if (row != null) View.VISIBLE else View.GONE)
        setViewVisibility(cell.value, if (row != null) View.VISIBLE else View.GONE)
    }
    ROWS.forEachIndexed { index, id -> setViewVisibility(id, if (index * 2 < shown.size) View.VISIBLE else View.GONE) }
    // Нажатие открывает показатели показанных суток.
    model.day?.let { setOnClickPendingIntent(R.id.widget_root, openDayIntent(context, it)) }
}

private fun RemoteViews.text(id: Int, text: String) {
    setTextViewText(id, text)
    setViewVisibility(id, if (text.isEmpty()) View.GONE else View.VISIBLE)
}

/** Ячейка ряда виджета: подпись и значение. */
private class Cell(val label: Int, val value: Int)

/** Ячейки по порядку показа: ряд за рядом, слева направо. */
private val CELLS = listOf(
    Cell(R.id.watch_label_1, R.id.watch_value_1),
    Cell(R.id.watch_label_2, R.id.watch_value_2),
    Cell(R.id.watch_label_3, R.id.watch_value_3),
    Cell(R.id.watch_label_4, R.id.watch_value_4),
    Cell(R.id.watch_label_5, R.id.watch_value_5),
    Cell(R.id.watch_label_6, R.id.watch_value_6),
    Cell(R.id.watch_label_7, R.id.watch_value_7),
    Cell(R.id.watch_label_8, R.id.watch_value_8),
    Cell(R.id.watch_label_9, R.id.watch_value_9),
    Cell(R.id.watch_label_10, R.id.watch_value_10),
)

private val ROWS = listOf(R.id.watch_row_1, R.id.watch_row_2, R.id.watch_row_3, R.id.watch_row_4, R.id.watch_row_5)

/**
 * Открывает показатели суток [day]; уже открытое приложение получает намерение, не создавая
 * второго окна. Код запроса отличается от виджета мышц: с тем же кодом оба намерения слились бы
 * в одно, и нажатие на схему мышц открывало бы показатели суток.
 */
private fun openDayIntent(context: Context, day: String): PendingIntent = PendingIntent.getActivity(
    context,
    1,
    Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_HEALTH_DAY, day)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

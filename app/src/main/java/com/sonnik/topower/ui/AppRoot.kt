package com.sonnik.topower.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sonnik.topower.R
import com.sonnik.topower.Flavor
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.ui.updates.UpdateDialogs
import androidx.compose.runtime.LaunchedEffect
import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.Repository
import com.sonnik.topower.timer.RestTimer
import com.sonnik.topower.ui.changelog.ChangelogEntry
import com.sonnik.topower.ui.changelog.ChangelogScreen
import com.sonnik.topower.ui.changelog.WhatsNewDialog
import com.sonnik.topower.ui.changelog.loadChangelog
import com.sonnik.topower.ui.common.LocalOpenSettings
import com.sonnik.topower.ui.exercises.ExercisesScreen
import com.sonnik.topower.ui.health.HealthScreen
import com.sonnik.topower.ui.inventory.InventoryScreen
import com.sonnik.topower.ui.history.HistoryScreen
import com.sonnik.topower.ui.settings.SettingsScreen
import com.sonnik.topower.ui.stats.ExerciseStatsScreen
import com.sonnik.topower.ui.stats.StatsScreen
import com.sonnik.topower.ui.templates.TemplateEditScreen
import com.sonnik.topower.ui.workout.WorkoutHomeScreen
import com.sonnik.topower.ui.workout.WorkoutScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import com.sonnik.topower.domain.StatsPeriod

val LocalRepository = staticCompositionLocalOf<Repository> { error("Repository is not provided") }
val LocalAppSettings = staticCompositionLocalOf<AppSettings> { error("Settings are not provided") }
val LocalRestTimer = staticCompositionLocalOf<RestTimer> { error("Rest timer is not provided") }

object Routes {
    /** Пять основных вкладок — страницы одного пейджера (переключаются свайпом). */
    const val WORKOUT_HOME = "tabs"
    const val SETTINGS = "settings"
    const val CHANGELOG = "changelog"
    const val WORKOUT = "workout/{id}"
    const val TEMPLATE = "template/{id}"
    const val EXERCISE_STATS = "exercise_stats/{id}/{period}"
    const val HEALTH = "health/{date}"

    fun workout(id: String) = "workout/$id"
    fun health(date: String) = "health/$date"
    fun template(id: String) = "template/$id"
    fun exerciseStats(id: String, period: StatsPeriod = StatsPeriod.ALL) = "exercise_stats/$id/${period.name}"
}

private enum class Tab(@param:StringRes val label: Int, val icon: ImageVector) {
    Workout(R.string.nav_workout, Icons.Filled.PlayArrow),
    History(R.string.nav_history, Icons.Filled.DateRange),
    Stats(R.string.nav_stats, Icons.Filled.Star),
    Exercises(R.string.nav_exercises, Icons.AutoMirrored.Filled.List),
    Inventory(R.string.nav_inventory, Icons.Filled.Build),
}

/** Вкладка, к которой относится экран вне пейджера (для подсветки в нижней панели). */
private fun tabFor(route: String?): Tab? = when {
    route == null -> null
    route.startsWith("workout") || route.startsWith("template") || route.startsWith("health") -> Tab.Workout
    route.startsWith("exercise_stats") -> Tab.Stats
    else -> null
}

/**
 * Корень интерфейса. [openHealthDay] — сутки, которые просит показать виджет «Данные с часов»:
 * при запуске приложения и пока оно открыто; открыв их, приложение сбрасывает запрос.
 */
@Composable
fun AppRoot(openHealthDay: MutableStateFlow<String?>? = null) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val pager = rememberPagerState(pageCount = { Tab.entries.size })
    val scope = rememberCoroutineScope()
    val route = backStack?.destination?.route
    val currentTab = if (route == Routes.WORKOUT_HOME) Tab.entries[pager.currentPage] else tabFor(route)

    // Нажатие на вкладку: с другого экрана — назад к вкладкам, затем пролистать к нужной.
    val openTab: (Tab) -> Unit = { tab ->
        if (route != Routes.WORKOUT_HOME) nav.popBackStack(Routes.WORKOUT_HOME, inclusive = false)
        scope.launch { pager.animateScrollToPage(tab.ordinal) }
    }

    // Двойное нажатие не должно открывать один и тот же экран дважды.
    fun open(route: String) = nav.navigate(route) { launchSingleTop = true }
    // Виджет «Данные с часов» просит открыть показатели суток — при запуске приложения и пока оно открыто.
    val pendingDay = openHealthDay?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(pendingDay) {
        val day = pendingDay ?: return@LaunchedEffect
        // При запуске навигация готова не сразу: ждём первого экрана, иначе переход бросает исключение.
        nav.currentBackStackEntryFlow.first()
        open(Routes.health(day))
        openHealthDay?.let { it.value = null }
    }
    val openSettings: () -> Unit = { open(Routes.SETTINGS) }
    WhatsNewOnUpdate(openChangelog = { open(Routes.CHANGELOG) })
    // Новая версия на GitHub: проверка при входе (не чаще раза в 6 часов) и окна ручной проверки.
    val app = LocalContext.current.applicationContext as SonnikApp
    val updates = app.updates
    LaunchedEffect(Unit) {
        if (Flavor.UPDATE_CHECKS) {
            // Скачанное в прошлый раз обновление сначала доводим до установщика, потом проверяем новый выпуск.
            updates.offerPendingInstall()
            updates.checkIfDue()
        }
    }
    // Данные с часов Garmin — при входе в приложение, если прошло больше часа с прошлой синхронизации.
    LaunchedEffect(Unit) {
        if (Flavor.GARMIN) app.garmin.launchSyncIfDue()
    }
    UpdateDialogs(updates, openChangelog = { open(Routes.CHANGELOG) })

    CompositionLocalProvider(LocalOpenSettings provides openSettings) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = { BottomBar(currentTab, onSelect = openTab) },
        ) { padding ->
            NavHost(
                navController = nav,
                startDestination = Routes.WORKOUT_HOME,
                modifier = Modifier.padding(padding),
            ) {
                composable(Routes.WORKOUT_HOME) {
                    // «Назад» на любой вкладке, кроме первой, возвращает на «Тренировку».
                    BackHandler(enabled = pager.currentPage != 0) {
                        scope.launch { pager.animateScrollToPage(0) }
                    }
                    HorizontalPager(state = pager, beyondViewportPageCount = 1) { page ->
                        when (Tab.entries[page]) {
                            Tab.Workout -> WorkoutHomeScreen(
                                openWorkout = { open(Routes.workout(it)) },
                                openTemplate = { open(Routes.template(it)) },
                                openHealth = { open(Routes.health(it)) },
                            )
                            Tab.History -> HistoryScreen(openWorkout = { open(Routes.workout(it)) })
                            Tab.Stats -> StatsScreen(openExercise = { id, period -> open(Routes.exerciseStats(id, period)) })
                            Tab.Exercises -> ExercisesScreen(openStats = { open(Routes.exerciseStats(it)) })
                            Tab.Inventory -> InventoryScreen()
                        }
                    }
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                    onBack = { nav.popBackStack() },
                    openChangelog = { open(Routes.CHANGELOG) },
                )
                }
                composable(Routes.CHANGELOG) {
                ChangelogScreen(onBack = { nav.popBackStack() })
            }
            composable(Routes.WORKOUT) { entry ->
                    WorkoutScreen(
                        workoutId = entry.arguments?.getString("id").orEmpty(),
                        onBack = { nav.popBackStack() },
                        openStats = { open(Routes.exerciseStats(it)) },
                    )
                }
                composable(Routes.TEMPLATE) { entry ->
                    TemplateEditScreen(
                        templateId = entry.arguments?.getString("id").orEmpty(),
                        onBack = { nav.popBackStack() },
                        openWorkout = { id ->
                            nav.navigate(Routes.workout(id)) {
                                popUpTo(Routes.WORKOUT_HOME)
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable(Routes.HEALTH) { entry ->
                    HealthScreen(
                        date = entry.arguments?.getString("date").orEmpty(),
                        onBack = { nav.popBackStack() },
                        openWorkout = { open(Routes.workout(it)) },
                    )
                }
                composable(Routes.EXERCISE_STATS) { entry ->
                    ExerciseStatsScreen(
                        initialPeriod = StatsPeriod.entries.find { it.name == entry.arguments?.getString("period") } ?: StatsPeriod.ALL,
                        exerciseId = entry.arguments?.getString("id").orEmpty(),
                        onBack = { nav.popBackStack() },
                    )
                }
            }
        }
    }
}

/**
 * После обновления один раз показывает новинки текущей версии.
 * При первой установке окно не показывается — сразу запоминается текущая версия.
 */
@Composable
private fun WhatsNewOnUpdate(openChangelog: () -> Unit) {
    val context = LocalContext.current
    val settings = LocalAppSettings.current
    var entry by remember {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val current = info.versionName.orEmpty()
        val freshInstall = info.firstInstallTime == info.lastUpdateTime
        val show = settings.lastSeenVersion != current && !freshInstall
        settings.lastSeenVersion = current
        mutableStateOf<ChangelogEntry?>(
            if (show) loadChangelog(context).firstOrNull { it.version == current } else null
        )
    }
    entry?.let {
        WhatsNewDialog(it, onShowAll = openChangelog, onDismiss = { entry = null })
    }
}

/** При нехватке места оставляем видимой только подпись выбранной вкладки. */
@Composable
private fun BottomBar(current: Tab?, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)
    val labels = Tab.entries.map { stringResource(it.label) }
    val measurer = rememberTextMeasurer()
    val widths = with(LocalDensity.current) {
        labels.map { label ->
            val text = measurer.measure(label, style.copy(fontWeight = FontWeight.SemiBold))
            maxOf(48.dp.roundToPx(), text.size.width + 4.dp.roundToPx())
        }
    }
    Surface(color = colors.surfaceContainer) {
        Column {
            HorizontalDivider(color = colors.outlineVariant)
            BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding()) {
                val available = constraints.maxWidth
                val compact = widths.sum() > available
                val equal = widths.max() * labels.size <= available
                Row(Modifier.fillMaxWidth().height(64.dp).selectableGroup()) {
                    Tab.entries.forEach { tab ->
                        val selected = tab == current
                        val label = labels[tab.ordinal]
                        val weight = when {
                            compact -> if (selected) 1.8f else 1f
                            equal -> 1f
                            else -> widths[tab.ordinal].toFloat()
                        }
                        val color = if (selected) colors.primary else colors.onSurfaceVariant
                        val showLabel = selected || !compact
                        Column(
                            Modifier.weight(weight).fillMaxHeight().testTag("tab_" + tab.name)
                                .selectable(selected, role = Role.Tab) { onSelect(tab) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                Modifier.size(width = 52.dp, height = 28.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(tab.icon, if (showLabel) null else label, tint = color, modifier = Modifier.size(22.dp))
                            }
                            if (showLabel) Text(
                                label,
                                style = style,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = color,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

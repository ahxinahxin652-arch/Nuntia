package com.ahxin.nuntia

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ahxin.nuntia.core.datastore.UserPreferences
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.core.scheduler.ReminderForegroundService
import com.ahxin.nuntia.feature.cron.editor.TaskEditorScreen
import com.ahxin.nuntia.feature.cron.list.HomeScreen
import com.ahxin.nuntia.feature.logs.LogsScreen
import com.ahxin.nuntia.feature.onboarding.PrivacyOnboardingScreen
import com.ahxin.nuntia.feature.settings.AlarmSlotPreviewScreen
import com.ahxin.nuntia.feature.settings.PermissionHealthScreen
import com.ahxin.nuntia.feature.settings.SettingsScreen
import com.ahxin.nuntia.feature.todo.editor.TodoEditorScreen
import com.ahxin.nuntia.feature.todo.list.TodoScreen
import com.ahxin.nuntia.ui.components.LocalNuntiaInputController
import com.ahxin.nuntia.ui.components.LocalNuntiaSnackbarHostState
import com.ahxin.nuntia.ui.components.NuntiaAddFab
import com.ahxin.nuntia.ui.components.nuntiaDismissKeyboardOnOutsideTap
import com.ahxin.nuntia.ui.components.rememberNuntiaInputController
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import com.ahxin.nuntia.ui.theme.NuntiaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

private object Routes {
    const val TASKS = "tasks"
    const val TODO = "todo"
    const val SETTINGS = "settings"
    const val EDITOR = "editor/{taskId}"
    const val TODO_EDITOR = "todo_editor/{todoId}"
    const val ALARM_SLOTS = "alarm_slots"
    const val LOGS = "logs"
    const val PERMISSIONS = "permissions"

    fun editor(taskId: Long = 0L) = "editor/$taskId"
    fun todoEditor(todoId: Long = 0L) = "todo_editor/$todoId"
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

/**
 * Nuntia 主界面单 Activity 宿主。
 *
 * @description 承载 Edge-to-Edge Compose 界面、首次隐私合规门控、主题外观与全局动效实时切换、后台常驻守护服务自检拉起以及「任务 / 待办 / 设置」三栏无重影流畅导航路由。
 * @author Ahxin
 * @date 2026-11-24
 */
class MainActivity : ComponentActivity() {

    private val prefsRepo: UserPreferencesRepository by inject()
    private val alarmRescheduler: AlarmRescheduler by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(initialValue = null)
            val scope = rememberCoroutineScope()

            val currentPrefs = prefs ?: UserPreferences()
            NuntiaTheme(
                themeMode = currentPrefs.themeMode,
                dynamicColor = currentPrefs.dynamicColor,
                animationLevel = currentPrefs.animationLevel
            ) {
                if (prefs == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    )
                } else if (!currentPrefs.privacyAccepted) {
                    PrivacyOnboardingScreen(
                        onAccept = {
                            scope.launch { prefsRepo.setPrivacyAccepted(true) }
                        },
                        onDecline = { finish() }
                    )
                } else {
                    LaunchedEffect(currentPrefs.keepAliveServiceEnabled) {
                        if (currentPrefs.keepAliveServiceEnabled) {
                            ReminderForegroundService.syncDaemon(this@MainActivity)
                        }
                    }
                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                        scope.launch(Dispatchers.IO) {
                            runCatching { alarmRescheduler.rescheduleIfStaleOrUnregistered() }
                        }
                    }
                    NuntiaMainApp()
                }
            }
        }
    }
}

@Composable
private fun NuntiaMainApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val motion = LocalNuntiaMotion.current

    val bottomTabs = listOf(
        BottomNavTab(Routes.TASKS, "任务", Icons.Rounded.Alarm),
        BottomNavTab(Routes.TODO, "待办", Icons.Rounded.CheckCircleOutline),
        BottomNavTab(Routes.SETTINGS, "设置", Icons.Rounded.Settings)
    )
    val tabRouteSet = setOf(Routes.TASKS, Routes.TODO, Routes.SETTINGS)
    val showBottomBar = currentRoute in tabRouteSet
    var isTodoSelectionMode by remember { mutableStateOf(false) }
    val showAddFab = currentRoute == Routes.TASKS || (currentRoute == Routes.TODO && !isTodoSelectionMode)
    val sharedSnackbarHostState = remember { SnackbarHostState() }
    val inputController = rememberNuntiaInputController()

    // 任意路由切换（含底部 Tab 切换、跳转编辑页或返回）自动清除焦点并收起软键盘，离开待办 Tab 时重置多选 FAB 门控
    LaunchedEffect(currentRoute) {
        inputController.dismissKeyboard()
        if (currentRoute != Routes.TODO) {
            isTodoSelectionMode = false
        }
    }

    CompositionLocalProvider(
        LocalNuntiaSnackbarHostState provides sharedSnackbarHostState,
        LocalNuntiaInputController provides inputController
    ) {
        Scaffold(
            modifier = Modifier.nuntiaDismissKeyboardOnOutsideTap(inputController),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(sharedSnackbarHostState) },
            floatingActionButton = {
                NuntiaAddFab(
                    visible = showAddFab,
                    contentDescription = if (currentRoute == Routes.TODO) "新建待办" else "新建任务",
                    onClick = {
                        when (currentRoute) {
                            Routes.TASKS -> navController.navigate(Routes.editor(0L))
                            Routes.TODO -> navController.navigate(Routes.todoEditor(0L))
                        }
                    }
                )
            },
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        bottomTabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    if (currentRoute != tab.route) {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = Routes.TASKS,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                // 统一全局动效：一级 Tab 快退后显零重影，二级页平滑侧滑
                enterTransition = {
                    if (targetState.destination.route in tabRouteSet && initialState.destination.route in tabRouteSet) {
                        motion.tabEnterTransition()
                    } else {
                        motion.subScreenEnterTransition()
                    }
                },
                exitTransition = {
                    if (targetState.destination.route in tabRouteSet && initialState.destination.route in tabRouteSet) {
                        motion.tabExitTransition()
                    } else {
                        motion.subScreenExitTransition()
                    }
                },
                popEnterTransition = {
                    if (targetState.destination.route in tabRouteSet && initialState.destination.route in tabRouteSet) {
                        motion.tabEnterTransition()
                    } else {
                        motion.subScreenPopEnterTransition()
                    }
                },
                popExitTransition = {
                    if (targetState.destination.route in tabRouteSet && initialState.destination.route in tabRouteSet) {
                        motion.tabExitTransition()
                    } else {
                        motion.subScreenPopExitTransition()
                    }
                }
            ) {
                composable(Routes.TASKS) {
                    HomeScreen(
                        onEditTask = { id -> navController.navigate(Routes.editor(id)) },
                        onOpenPermissions = { navController.navigate(Routes.PERMISSIONS) }
                    )
                }
                composable(Routes.TODO) {
                    TodoScreen(
                        onCreateTodo = { navController.navigate(Routes.todoEditor(0L)) },
                        onEditTodo = { id -> navController.navigate(Routes.todoEditor(id)) },
                        onSelectionModeChange = { active -> isTodoSelectionMode = active }
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        onOpenAlarmSlots = { navController.navigate(Routes.ALARM_SLOTS) },
                        onOpenLogs = { navController.navigate(Routes.LOGS) },
                        onOpenPermissions = { navController.navigate(Routes.PERMISSIONS) }
                    )
                }
                composable(
                    route = Routes.EDITOR,
                    arguments = listOf(navArgument("taskId") { type = NavType.LongType })
                ) { entry ->
                    val taskId = entry.arguments?.getLong("taskId") ?: 0L
                    TaskEditorScreen(
                        taskId = taskId,
                        onBack = { navController.popBackStack() }
                    )
                }
                composable(
                    route = Routes.TODO_EDITOR,
                    arguments = listOf(navArgument("todoId") { type = NavType.LongType })
                ) { entry ->
                    val todoId = entry.arguments?.getLong("todoId") ?: 0L
                    TodoEditorScreen(
                        todoId = todoId,
                        onBack = { navController.popBackStack() }
                    )
                }
                composable(Routes.ALARM_SLOTS) {
                    AlarmSlotPreviewScreen(onBack = { navController.popBackStack() })
                }
                composable(Routes.LOGS) {
                    LogsScreen(onBack = { navController.popBackStack() })
                }
                composable(Routes.PERMISSIONS) {
                    PermissionHealthScreen(onBack = { navController.popBackStack() })
                }
            }
        }
    }
}

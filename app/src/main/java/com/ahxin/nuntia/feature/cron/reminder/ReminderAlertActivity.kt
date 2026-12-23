package com.ahxin.nuntia.feature.cron.reminder

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.ahxin.nuntia.core.database.ReminderSourceType
import com.ahxin.nuntia.core.database.VolumeKeyAction
import com.ahxin.nuntia.core.scheduler.ReminderAlertStateHolder
import com.ahxin.nuntia.core.scheduler.ReminderForegroundService
import com.ahxin.nuntia.ui.theme.NuntiaTheme
import com.ahxin.nuntia.ui.theme.ThemeMode
import org.koin.android.ext.android.inject

/**
 * 模式 C 锁屏强提醒全屏页面 Activity。
 *
 * @description 配置锁屏点亮（setShowWhenLocked / setTurnScreenOn）与屏幕常亮，拦截系统返回手势并接管实体音量键（静音或稍后提醒），承载防误触右滑/长按关闭界面。
 * @author Ahxin
 * @date 2026-11-24
 */
class ReminderAlertActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TASK_ID = "extra_alert_task_id"
    }

    private val alertStateHolder: ReminderAlertStateHolder by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindow()
        enableEdgeToEdge()

        setContent {
            val activeAlert by alertStateHolder.activeAlert.collectAsState()

            // Intercept Back gesture / button to prevent accidental dismissal
            BackHandler(enabled = true) { /* intentionally blocked */ }

            LaunchedEffect(activeAlert) {
                if (activeAlert == null) {
                    finish()
                }
            }

            NuntiaTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                activeAlert?.let { alert ->
                    FullscreenAlertScreen(
                        alert = alert,
                        onDismiss = { sendServiceAction(ReminderForegroundService.ACTION_DISMISS) },
                        onSnooze = { sendServiceAction(ReminderForegroundService.ACTION_SNOOZE) },
                        onCompleteTodo = { sendServiceAction(ReminderForegroundService.ACTION_COMPLETE_TODO) }
                    )
                }
            }
        }
    }

    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val alert = alertStateHolder.activeAlert.value
            if (alert != null) {
                // 待办强闹钟无稍后提醒动作，实体音量键统一作为快速静音使用
                if (alert.sourceType == ReminderSourceType.TODO_ITEM) {
                    sendServiceAction(ReminderForegroundService.ACTION_MUTE_AUDIO)
                } else {
                    when (alert.volumeKeyAction) {
                        VolumeKeyAction.MUTE_ONLY -> sendServiceAction(ReminderForegroundService.ACTION_MUTE_AUDIO)
                        VolumeKeyAction.SNOOZE -> sendServiceAction(ReminderForegroundService.ACTION_SNOOZE)
                    }
                }
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun sendServiceAction(action: String) {
        val handledInProcess = when (action) {
            ReminderForegroundService.ACTION_DISMISS -> ReminderForegroundService.dispatchDismissIfAlive()
            ReminderForegroundService.ACTION_SNOOZE -> ReminderForegroundService.dispatchSnoozeIfAlive()
            ReminderForegroundService.ACTION_MUTE_AUDIO -> ReminderForegroundService.dispatchMuteIfAlive()
            ReminderForegroundService.ACTION_COMPLETE_TODO -> ReminderForegroundService.dispatchCompleteActiveTodoIfAlive()
            else -> false
        }
        if (handledInProcess) return

        val intent = Intent(this, ReminderForegroundService::class.java).apply {
            this.action = action
        }
        runCatching { startService(intent) }
    }
}

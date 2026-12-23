package com.ahxin.nuntia.core.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import com.ahxin.nuntia.MainActivity
import com.ahxin.nuntia.R
import com.ahxin.nuntia.core.database.ReminderSourceType
import com.ahxin.nuntia.core.rom.RomCompatStrategy
import com.ahxin.nuntia.core.scheduler.ReminderActionReceiver
import com.ahxin.nuntia.core.scheduler.ReminderForegroundService
import com.ahxin.nuntia.feature.cron.reminder.ReminderAlertActivity
import kotlinx.coroutines.delay

/**
 * 全机型兼容底层通知管理器（版本化渠道 + 分组隔离 + 清旧发新防折叠）。
 *
 * @description 彻底隔离常驻守护通知（「Nuntia 后台运行中」，沉底静默）与业务提醒横幅通知；采用「先清除同任务旧通知 + ROM 适配缓冲延迟 + 全新递增唯一 ID」发布顶部横幅，确保 Android 8–17 与国产定制 ROM 每次触发都能准确弹出且仅留最新 1 条。
 * @author Ahxin
 * @date 2026-11-24
 */
class NotificationHelper(
    private val context: Context,
    private val romStrategy: RomCompatStrategy,
    private val idRegistry: NotificationIdRegistry
) {

    companion object {
        // 新版版本化渠道 ID（覆盖安装时自动替代旧渠道，确保优先级升级生效）
        const val CHANNEL_DAEMON = "nuntia_daemon_v2"
        const val CHANNEL_REMINDER_POPUP = "nuntia_reminder_popup_v2"
        const val CHANNEL_FULLSCREEN = "nuntia_fullscreen_v2"
        const val CHANNEL_FALLBACK_ALERT = "nuntia_fallback_alert_v2"

        // 历史旧渠道 ID（启动初始化时自动清理，避免设置页出现重复渠道）
        private val LEGACY_CHANNEL_IDS = listOf(
            "nuntia_service_channel",
            "nuntia_silent_channel",
            "nuntia_degraded_channel",
            "nuntia_fullscreen_channel"
        )

        // 守护通知与业务提醒通知彻底拆组，避免被系统自动折叠吞掉弹窗
        private const val GROUP_DAEMON = "group_nuntia_daemon"
        private const val GROUP_REMINDERS = "group_nuntia_reminders"

        const val NOTIF_ID_FOREGROUND = 1001
        const val NOTIF_ID_FULLSCREEN_ALERT = 1002

        const val DAEMON_STANDING_TITLE = "Nuntia 后台运行中"
    }

    private val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Volatile
    private var channelsInitialized = false

    fun ensureChannels() {
        if (channelsInitialized) return
        synchronized(this) {
            if (channelsInitialized) return

            LEGACY_CHANNEL_IDS.forEach { oldId ->
                runCatching { nm.deleteNotificationChannel(oldId) }
            }

            // 1. 常驻后台守护渠道：低优先级、完全静默、不显示角标
            val daemonChannel = NotificationChannel(
                CHANNEL_DAEMON,
                context.getString(R.string.channel_service_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_service_desc)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }

            // 2. 顶部横幅提醒渠道：IMPORTANCE_HIGH + 0ms 空震动波形使 AOSP/国产 SystemUI 稳定触发 Heads-up，同时不与 Nuntia 自研音频引擎产生双重杂音
            val popupChannel = NotificationChannel(
                CHANNEL_REMINDER_POPUP,
                context.getString(R.string.channel_popup_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_popup_desc)
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            // 3. 模式 C 强提醒全屏渠道
            val fullscreenChannel = NotificationChannel(
                CHANNEL_FULLSCREEN,
                context.getString(R.string.channel_fullscreen_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_fullscreen_desc)
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            }

            // 4. 后台 FGS 被系统拦截时的有声+震动保底提醒渠道（无法运行自研音频引擎时依赖系统渠道发声震动叫醒用户）
            val fallbackChannel = NotificationChannel(
                CHANNEL_FALLBACK_ALERT,
                context.getString(R.string.channel_fallback_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_fallback_desc)
                val defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setSound(defaultUri, audioAttrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 220L, 120L, 220L)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            nm.createNotificationChannels(
                listOf(daemonChannel, popupChannel, fullscreenChannel, fallbackChannel)
            )
            channelsInitialized = true
        }
    }

    /**
     * 构建常驻后台守护通知（独立分组 + sortKey 沉底 + 完全静默）。
     */
    fun buildDaemonNotification(
        subtitle: String,
        title: String = DAEMON_STANDING_TITLE
    ): Notification {
        ensureChannels()
        val openAppIntent = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_DAEMON)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setGroup(GROUP_DAEMON)
            .setSortKey("z_daemon")
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun updateForegroundNotification(notification: Notification) {
        runCatching { nm.notify(NOTIF_ID_FOREGROUND, notification) }
    }

    /**
     * 发送顶部横幅提醒通知（模式 A 开启通知时 / 模式 B 降级兜底时）。
     * 采用「先清除同任务上一次残留通知 + ROM 适配缓冲 + 分配全新递增 ID」策略，确保每一次都能重新弹出顶部横幅且仅保留最新 1 条。
     */
    suspend fun postReminderBanner(
        taskId: Long,
        title: String,
        content: String,
        timeoutAfterMs: Long? = null,
        sourceType: ReminderSourceType = ReminderSourceType.CRON_TASK
    ) {
        postBannerInternal(
            channelId = CHANNEL_REMINDER_POPUP,
            itemId = taskId,
            title = title,
            content = content,
            timeoutAfterMs = timeoutAfterMs,
            defaultVibratingAlert = false,
            sourceType = sourceType
        )
    }

    /**
     * 发送后台服务被系统拦截时的保底有声+震动高优横幅提醒（独立 `CHANNEL_FALLBACK_ALERT` 渠道，防止静音零震动漏感知）。
     */
    suspend fun postFallbackAlertBanner(
        taskId: Long,
        title: String,
        content: String,
        sourceType: ReminderSourceType = ReminderSourceType.CRON_TASK
    ) {
        postBannerInternal(
            channelId = CHANNEL_FALLBACK_ALERT,
            itemId = taskId,
            title = title,
            content = content,
            timeoutAfterMs = null,
            defaultVibratingAlert = true,
            sourceType = sourceType
        )
    }

    private suspend fun postBannerInternal(
        channelId: String,
        itemId: Long,
        title: String,
        content: String,
        timeoutAfterMs: Long?,
        defaultVibratingAlert: Boolean,
        sourceType: ReminderSourceType
    ) {
        ensureChannels()
        val taskTag = NotificationIdRegistry.notificationTag(sourceType, itemId)
        val (previousId, freshId) = idRegistry.allocateNext(sourceType, itemId)

        var cancelledAny = false
        // 跨进程重启实测清旧：直接扫描系统 NotificationManager 当前活跃通知，精准清除同任务残留旧条
        runCatching {
            for (sbn in nm.activeNotifications) {
                if (sbn.id == NOTIF_ID_FOREGROUND || sbn.id == NOTIF_ID_FULLSCREEN_ALERT) continue
                if (sbn.tag == taskTag || (previousId != null && sbn.id == previousId)) {
                    nm.cancel(sbn.tag, sbn.id)
                    cancelledAny = true
                }
            }
        }
        if (previousId != null) {
            runCatching {
                nm.cancel(taskTag, previousId)
                nm.cancel(previousId)
            }
            cancelledAny = true
        }
        if (cancelledAny) {
            val repostDelay = romStrategy.cancelBeforeRepostDelayMs
            if (repostDelay > 0L) {
                delay(repostDelay)
            }
        }

        val openApp = PendingIntent.getActivity(
            context,
            freshId,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val defaultSummary = if (sourceType == ReminderSourceType.TODO_ITEM) "重要待办已到点" else "定时提醒已触发"
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content.ifBlank { defaultSummary })
            .setContentIntent(openApp)
            .setGroup(GROUP_REMINDERS)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
            .setSortKey("a_reminder")
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        // 待办提醒在通知栏仅提供单一「已完成」按钮，点击后一键级联完成该待办及其所有子任务
        if (sourceType == ReminderSourceType.TODO_ITEM) {
            val completeTodoIntent = PendingIntent.getBroadcast(
                context,
                (freshId xor 0x1000_0000),
                Intent(context, ReminderActionReceiver::class.java).apply {
                    action = ReminderActionReceiver.ACTION_TODO_COMPLETE
                    putExtra(ReminderForegroundService.EXTRA_TODO_ID, itemId)
                    putExtra(ReminderActionReceiver.EXTRA_NOTIF_TAG, taskTag)
                    putExtra(ReminderActionReceiver.EXTRA_NOTIF_ID, freshId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "✓ 已完成", completeTodoIntent)
        }

        if (defaultVibratingAlert) {
            builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
        }

        if (timeoutAfterMs != null && timeoutAfterMs > 0L) {
            builder.setTimeoutAfter(timeoutAfterMs)
        }

        runCatching { nm.notify(taskTag, freshId, builder.build()) }
    }

    fun buildFullscreenAlertNotification(
        taskId: Long,
        title: String,
        content: String,
        canSnooze: Boolean,
        sourceType: ReminderSourceType = ReminderSourceType.CRON_TASK
    ): Notification {
        ensureChannels()
        val alertIntent = Intent(context, ReminderAlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtra(ReminderAlertActivity.EXTRA_TASK_ID, taskId)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            20,
            alertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val fallbackText = if (sourceType == ReminderSourceType.TODO_ITEM) {
            "重要待办正在响铃，点击进入全屏或直接标记已完成"
        } else {
            "强提醒正在响铃，点击进入全屏界面或直接关闭"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_FULLSCREEN)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content.ifBlank { fallbackText })
            .setGroup(GROUP_REMINDERS)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)

        if (sourceType == ReminderSourceType.TODO_ITEM) {
            // 待办强闹钟在通知栏仅提供唯一「已完成」按钮，一键完成该待办与全部子任务
            val completeTodoIntent = PendingIntent.getBroadcast(
                context,
                23,
                Intent(context, ReminderActionReceiver::class.java).apply {
                    action = ReminderActionReceiver.ACTION_TODO_COMPLETE
                    putExtra(ReminderForegroundService.EXTRA_TODO_ID, taskId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "✓ 已完成", completeTodoIntent)
        } else {
            val dismissIntent = PendingIntent.getBroadcast(
                context,
                21,
                Intent(context, ReminderActionReceiver::class.java).apply {
                    action = ReminderActionReceiver.ACTION_NOTIFICATION_DISMISS
                    putExtra(ReminderForegroundService.EXTRA_TASK_ID, taskId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "关闭提醒", dismissIntent)

            if (canSnooze) {
                val snoozeIntent = PendingIntent.getBroadcast(
                    context,
                    22,
                    Intent(context, ReminderActionReceiver::class.java).apply {
                        action = ReminderActionReceiver.ACTION_NOTIFICATION_SNOOZE
                        putExtra(ReminderForegroundService.EXTRA_TASK_ID, taskId)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "稍后提醒", snoozeIntent)
            }
        }

        return builder.build()
    }

    fun postFullscreenAlertNotification(
        taskId: Long,
        title: String,
        content: String,
        canSnooze: Boolean,
        sourceType: ReminderSourceType = ReminderSourceType.CRON_TASK
    ) {
        val notif = buildFullscreenAlertNotification(taskId, title, content, canSnooze, sourceType)
        runCatching { nm.notify(NOTIF_ID_FULLSCREEN_ALERT, notif) }
    }

    fun cancelFullscreenAlertNotification() {
        runCatching { nm.cancel(NOTIF_ID_FULLSCREEN_ALERT) }
    }

    fun cancelTodoNotifications(todoId: Long) {
        val todoTag = NotificationIdRegistry.notificationTag(ReminderSourceType.TODO_ITEM, todoId)
        runCatching {
            for (sbn in nm.activeNotifications) {
                if (sbn.tag == todoTag) {
                    nm.cancel(sbn.tag, sbn.id)
                }
            }
        }
    }
}

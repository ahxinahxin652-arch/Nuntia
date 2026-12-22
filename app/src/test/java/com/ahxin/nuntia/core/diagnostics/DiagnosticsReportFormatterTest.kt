package com.ahxin.nuntia.core.diagnostics

import com.ahxin.nuntia.core.database.ReminderLogEntity
import com.ahxin.nuntia.core.database.ReminderLogResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DiagnosticsReportFormatterTest {

    private fun sampleSnapshot(
        dispatchPath: String = TriggerEnvSnapshot.DISPATCH_HOT,
        actualAlarmApi: String? = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
        taskExpectedApi: String? = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
        wakingAlarmAt: Long? = null,
        deliveryApi: String? = TriggerEnvSnapshot.DELIVERY_WINDOW_MANAGER_OVERLAY
    ): TriggerEnvSnapshot =
        TriggerEnvSnapshot(
            notifGranted = true,
            popupChannelImportance = 4,
            exactAlarm = true,
            batteryUnrestricted = true,
            backgroundRestricted = false,
            standbyBucket = "ACTIVE",
            overlay = true,
            fullScreenIntent = true,
            keepAliveEnabled = true,
            preferAlarmClock = true,
            dndEnabled = true,
            effectiveScheduleMode = TriggerEnvSnapshot.scheduleModeFromApi(actualAlarmApi)
                ?: TriggerEnvSnapshot.SCHEDULE_ALARM_CLOCK,
            dispatchPath = dispatchPath,
            screenState = TriggerEnvSnapshot.SCREEN_UNLOCKED,
            powerSaveMode = false,
            deviceIdleDoze = false,
            lastProcessExitReason = if (dispatchPath == TriggerEnvSnapshot.DISPATCH_COLD) "FREEZER(系统冻结查杀)@11-27 08:00:00" else null,
            actualAlarmApi = actualAlarmApi,
            taskExpectedApi = taskExpectedApi,
            wakingAlarmAt = wakingAlarmAt,
            deliveryApi = deliveryApi
        )

    @Test
    fun `snapshot json round trip preserves all api fields`() {
        val original = sampleSnapshot(
            dispatchPath = TriggerEnvSnapshot.DISPATCH_COLD,
            actualAlarmApi = TriggerEnvSnapshot.API_SET_EXACT_AND_ALLOW_WHILE_IDLE,
            taskExpectedApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            wakingAlarmAt = 1_764_200_000_000L,
            deliveryApi = TriggerEnvSnapshot.DELIVERY_SKIPPED_EXPIRED
        )
        val restored = TriggerEnvSnapshot.fromJson(original.toJson())
        assertNotNull(restored)
        assertEquals(original, restored)
    }

    @Test
    fun `legacy snapshot json without api fields deserializes safely`() {
        val legacyJson = """
            {
              "notifGranted": true,
              "popupChannelImportance": 4,
              "exactAlarm": true,
              "batteryUnrestricted": false,
              "backgroundRestricted": false,
              "standbyBucket": "ACTIVE",
              "overlay": true,
              "fullScreenIntent": true,
              "keepAliveEnabled": true,
              "preferAlarmClock": true,
              "dndEnabled": true,
              "effectiveScheduleMode": "ALARM_CLOCK",
              "dispatchPath": "HOT",
              "screenState": "UNLOCKED",
              "powerSaveMode": false,
              "deviceIdleDoze": false
            }
        """.trimIndent()
        val restored = TriggerEnvSnapshot.fromJson(legacyJson)
        assertNotNull(restored)
        assertNull(restored!!.actualAlarmApi)
        assertNull(restored.deliveryApi)
        assertTrue(restored.toCompactSummary().contains("唤醒API=AlarmManager.setAlarmClock(旧版推算)"))
    }

    @Test
    fun `formatter includes invoked api stats, delivery api, head-of-line mismatch and does not truncate over 100 rows`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val baseTime = ZonedDateTime.of(2026, 11, 27, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        val logs = (1..115).map { idx ->
            val sched = baseTime + idx * 60_000L
            val isLegacy = idx == 115
            val isMissed = idx == 2
            val snap = when {
                isLegacy -> null
                isMissed -> sampleSnapshot(
                    dispatchPath = TriggerEnvSnapshot.DISPATCH_COLD,
                    actualAlarmApi = TriggerEnvSnapshot.API_SET_EXACT_AND_ALLOW_WHILE_IDLE,
                    taskExpectedApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
                    wakingAlarmAt = sched - 600_000L,
                    deliveryApi = TriggerEnvSnapshot.DELIVERY_SKIPPED_EXPIRED
                ).toJson()
                else -> sampleSnapshot(
                    dispatchPath = TriggerEnvSnapshot.DISPATCH_HOT,
                    actualAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
                    taskExpectedApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
                    wakingAlarmAt = sched,
                    deliveryApi = TriggerEnvSnapshot.DELIVERY_WINDOW_MANAGER_OVERLAY
                ).toJson()
            }
            ReminderLogEntity(
                id = idx.toLong(),
                taskId = 1L,
                taskTitleSnapshot = "任务 #$idx",
                scheduledAt = sched,
                triggeredAt = sched + if (isMissed) 360_000L else 25L,
                result = if (isMissed) ReminderLogResult.MISSED else ReminderLogResult.AUTO_COMPLETED,
                detailNote = if (isMissed) "延迟超过 5 分钟，按不超发策略跳过补发" else "模式 B 原生轻弹窗自动淡出",
                envSnapshot = snap
            )
        }

        val header = DiagnosticsDeviceHeader(
            appVersionName = "1.3.2",
            appVersionCode = 6,
            deviceManufacturer = "Xiaomi",
            deviceModel = "23116PN5BC",
            androidRelease = "15",
            sdkInt = 35,
            romStrategyName = "小米 HyperOS / MIUI 适配模式",
            currentSnapshot = sampleSnapshot()
        )

        val report = DiagnosticsReportFormatter.format(
            logs = logs,
            header = header,
            exportedAtMillis = baseTime + 200 * 60_000L,
            zoneId = zone
        )

        assertTrue(report.contains("v1.3.2 (versionCode=6)"))
        assertTrue(report.contains("记录总数：115 条"))
        assertTrue(report.contains("API 统计：setAlarmClock 113 次 | setExactAndAllowWhileIdle 1 次(历史) | setAndAllowWhileIdle 0 次"))
        assertTrue(report.contains("#001 | 计划 2026-11-27 10:01:00.000 -> 实际 2026-11-27 10:01:00.025 (+25ms)"))
        assertTrue(report.contains("唤醒API=AlarmManager.setAlarmClock | 呈递API=WindowManager.addView(NativeOverlay)"))
        assertTrue(report.contains("唤醒API=AlarmManager.setExactAndAllowWhileIdle(批次闹钟=09:52:00,期望=setAlarmClock) | 呈递API=Skipped(Expired>5m)"))
        assertTrue(report.contains("#115 |"))
        assertTrue(report.contains("上次退出=FREEZER(系统冻结查杀)@11-27 08:00:00"))
        assertTrue(report.contains("历史版本记录（无触发时权限快照）"))
        assertTrue(report.contains("热分发 113 次 | 冷启动/受限 1 次"))
    }

    @Test
    fun `formats watchdog recovery dispatch and multi-slot rescue index cleanly`() {
        val watchdogSnap = sampleSnapshot(
            dispatchPath = TriggerEnvSnapshot.DISPATCH_WATCHDOG_RECOVERY,
            actualAlarmApi = TriggerEnvSnapshot.API_NONE,
            deliveryApi = TriggerEnvSnapshot.DELIVERY_WATCHDOG_AUDIT
        )
        val watchdogSummary = watchdogSnap.toCompactSummary()
        assertTrue(watchdogSummary.contains("路径=看门狗巡检(JobScheduler)"))
        assertTrue(watchdogSummary.contains("呈递API=JobScheduler(Watchdog)"))

        val backupSlotSnap = sampleSnapshot(
            dispatchPath = TriggerEnvSnapshot.DISPATCH_COLD,
            actualAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            deliveryApi = TriggerEnvSnapshot.DELIVERY_NOTIFICATION_BANNER
        ).copy(alarmSlotIndex = 2)
        val restored = TriggerEnvSnapshot.fromJson(backupSlotSnap.toJson())
        assertEquals(2, restored?.alarmSlotIndex)
        assertTrue(backupSlotSnap.toCompactSummary().contains("槽位=#2(兜底)"))
        assertTrue(backupSlotSnap.toDisplayRows().any { it.second.contains("槽位 #2") })
    }

    @Test
    fun `formats system audio stream volumes and overlay window exception class accurately`() {
        val overlayErrApi = TriggerEnvSnapshot.deliveryApiForOverlayError("BadTokenException")
        assertEquals("NotificationManager.notify(OverlayError:BadTokenException)", overlayErrApi)

        val audioSnap = sampleSnapshot(
            deliveryApi = overlayErrApi
        ).copy(
            ringerMode = TriggerEnvSnapshot.RINGER_SILENT,
            alarmVolumePercent = 0,
            notifVolumePercent = 0,
            mediaVolumePercent = 40
        )
        val restored = TriggerEnvSnapshot.fromJson(audioSnap.toJson())
        assertEquals(audioSnap, restored)

        val summary = audioSnap.toCompactSummary()
        assertTrue(summary.contains("呈递API=NotificationManager.notify(OverlayError:BadTokenException)"))
        assertTrue(summary.contains("音频=响铃:静音,闹钟:0%,通知:0%,媒体:40%"))
        assertTrue(audioSnap.toDisplayRows().any { it.first == "系统音量" && it.second.contains("闹钟:0%") })
    }
}

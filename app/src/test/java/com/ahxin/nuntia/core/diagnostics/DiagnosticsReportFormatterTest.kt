package com.ahxin.nuntia.core.diagnostics

import com.ahxin.nuntia.core.database.ReminderLogEntity
import com.ahxin.nuntia.core.database.ReminderLogResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DiagnosticsReportFormatterTest {

    private fun sampleSnapshot(dispatchPath: String = TriggerEnvSnapshot.DISPATCH_HOT): TriggerEnvSnapshot =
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
            effectiveScheduleMode = TriggerEnvSnapshot.SCHEDULE_ALARM_CLOCK,
            dispatchPath = dispatchPath,
            screenState = TriggerEnvSnapshot.SCREEN_UNLOCKED,
            powerSaveMode = false,
            deviceIdleDoze = false,
            lastProcessExitReason = if (dispatchPath == TriggerEnvSnapshot.DISPATCH_COLD) "FREEZER(系统冻结查杀)@11-27 08:00:00" else null
        )

    @Test
    fun `snapshot json round trip preserves all fields`() {
        val original = sampleSnapshot(TriggerEnvSnapshot.DISPATCH_COLD)
        val restored = TriggerEnvSnapshot.fromJson(original.toJson())
        assertNotNull(restored)
        assertEquals(original, restored)
    }

    @Test
    fun `formatter includes timestamps, snapshots, legacy marker and does not truncate over 100 rows`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val baseTime = ZonedDateTime.of(2026, 11, 27, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        val logs = (1..115).map { idx ->
            val sched = baseTime + idx * 60_000L
            val isLegacy = idx == 115
            val isMissed = idx == 2
            ReminderLogEntity(
                id = idx.toLong(),
                taskId = 1L,
                taskTitleSnapshot = "任务 #$idx",
                scheduledAt = sched,
                triggeredAt = sched + if (isMissed) 360_000L else 25L,
                result = if (isMissed) ReminderLogResult.MISSED else ReminderLogResult.AUTO_COMPLETED,
                detailNote = if (isMissed) "延迟超过 5 分钟，按不超发策略跳过补发" else "模式 B 原生轻弹窗自动淡出",
                envSnapshot = if (isLegacy) null else sampleSnapshot(
                    if (isMissed) TriggerEnvSnapshot.DISPATCH_COLD else TriggerEnvSnapshot.DISPATCH_HOT
                ).toJson()
            )
        }

        val header = DiagnosticsDeviceHeader(
            appVersionName = "1.3.0",
            appVersionCode = 4,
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

        assertTrue(report.contains("v1.3.0 (versionCode=4)"))
        assertTrue(report.contains("记录总数：115 条"))
        assertTrue(report.contains("#001 | 计划 2026-11-27 10:01:00.000 -> 实际 2026-11-27 10:01:00.025 (+25ms)"))
        assertTrue(report.contains("#115 |"))
        assertTrue(report.contains("上次退出=FREEZER(系统冻结查杀)@11-27 08:00:00"))
        assertTrue(report.contains("历史版本记录（无触发时权限快照）"))
        assertTrue(report.contains("热分发 113 次 | 冷启动/受限 1 次"))
    }
}

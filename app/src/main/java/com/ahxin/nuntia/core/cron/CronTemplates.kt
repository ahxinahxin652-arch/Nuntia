package com.ahxin.nuntia.core.cron

/**
 * 常用场景 5 位 Cron 预设模板数据模型。
 *
 * @description 定义首页空状态与新建任务页一键填充的标准预设模板结构。
 * @author Ahxin
 * @date 2026-11-24
 */
data class CronPresetTemplate(
    val id: String,
    val chipLabel: String,
    val title: String,
    val content: String,
    val cronExpr: String,
    val isInfinite: Boolean = false,
    val useOverlay: Boolean = true,
    val bypassDnd: Boolean = false
)

/**
 * 内置 5 位 Cron 快捷模板与可视化快捷构建工厂。
 *
 * @description 提供护眼、补水、久坐拉伸、早间服药等常用 5 位标准 Cron 模板，以及快捷生成每 N 分钟与每日固定时刻表达式的辅助方法。
 * @author Ahxin
 * @date 2026-11-24
 */
object CronTemplates {
    val presets: List<CronPresetTemplate> = listOf(
        CronPresetTemplate(
            id = "eye_care",
            chipLabel = "护眼 20m",
            title = "20-20-20 护眼提醒",
            content = "远眺 6 米外远处 20 秒，刻意眨眼放松眼部肌肉",
            cronExpr = "*/20 9-22 * * *",
            isInfinite = false,
            useOverlay = true
        ),
        CronPresetTemplate(
            id = "drink_water",
            chipLabel = "整点补水",
            title = "整点补水提醒",
            content = "喝 200ml 温水，保持身体水分充足",
            cronExpr = "0 9-21 * * *",
            isInfinite = false,
            useOverlay = false
        ),
        CronPresetTemplate(
            id = "stretch_workday",
            chipLabel = "久坐拉伸",
            title = "工作日久坐起身拉伸",
            content = "站起来活动肩颈与腰背 2 分钟，放松脊柱",
            cronExpr = "30 9-18 * * 1-5",
            isInfinite = true,
            useOverlay = false
        ),
        CronPresetTemplate(
            id = "morning_med",
            chipLabel = "早间强提醒",
            title = "早间按时服药",
            content = "温水按时服用，勿忘打卡",
            cronExpr = "0 8 * * *",
            isInfinite = true,
            useOverlay = false,
            bypassDnd = true
        )
    )

    fun buildIntervalMinutes(minutes: Int, startHour: Int = 9, endHour: Int = 22, workdaysOnly: Boolean = false): String {
        val safeMin = minutes.coerceIn(1, 59)
        val minPart = if (safeMin == 1) "*" else "*/$safeMin"
        val dow = if (workdaysOnly) "1-5" else "*"
        return "$minPart $startHour-$endHour * * $dow"
    }

    fun buildDailyFixed(hour: Int, minute: Int, workdaysOnly: Boolean = false): String {
        val dow = if (workdaysOnly) "1-5" else "*"
        return "${minute.coerceIn(0, 59)} ${hour.coerceIn(0, 23)} * * $dow"
    }
}

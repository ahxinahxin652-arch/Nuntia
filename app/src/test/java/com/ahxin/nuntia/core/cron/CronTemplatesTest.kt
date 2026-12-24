package com.ahxin.nuntia.core.cron

import com.ahxin.nuntia.core.common.NuntiaClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 定时规则快捷构建模板单元测试。
 *
 * @description 校验四类面向 Cron 初学者的常见定时规则（每 20 分钟、工作日 09:00、每周五 10:00、每月 15 日）生成的 5 位表达式合法、语义准确且可稳定推演未来 5 次触发。
 * @author Ahxin
 * @date 2026-12-24
 */
class CronTemplatesTest {

    private val fixedClock = object : NuntiaClock {
        private val zone = ZoneId.of("Asia/Shanghai")
        private val now = ZonedDateTime.of(2026, 12, 24, 10, 50, 0, 0, zone).toInstant().toEpochMilli()
        override fun nowMillis(): Long = now
        override fun currentZoneId(): ZoneId = zone
    }

    private val validator = CronValidator(fixedClock)

    @Test
    fun quickBuildTemplatesMatchAgreedFourCommonRules() {
        val templates = CronTemplates.quickBuildTemplates
        assertEquals(4, templates.size)
        assertEquals("每 20 分钟", templates[0].label)
        assertEquals("*/20 8-10 * * 1-5", templates[0].cronExpr)

        assertEquals("工作日 09:00", templates[1].label)
        assertEquals("0 9 * * 1-5", templates[1].cronExpr)

        assertEquals("每周五 10:00", templates[2].label)
        assertEquals("0 10 * * 5", templates[2].cronExpr)

        assertEquals("每月 15 日", templates[3].label)
        assertEquals("0 9 15 * *", templates[3].cronExpr)
    }

    @Test
    fun allQuickBuildTemplatesValidateAndProduceFiveUpcomingExecutions() {
        CronTemplates.quickBuildTemplates.forEach { tpl ->
            val result = validator.validate(tpl.cronExpr)
            assertTrue("模板 ${tpl.label} (${tpl.cronExpr}) 应通过校验", result is CronValidationResult.Valid)
            val valid = result as CronValidationResult.Valid
            assertEquals(5, valid.nextExecutions.size)
            assertTrue(valid.description.isNotBlank())
        }
    }

    @Test
    fun weeklyAndMonthlyBuildersClampOutOfRangeInputsSafely() {
        assertEquals("0 10 * * 5", CronTemplates.buildWeeklyFixed(dayOfWeek = 5, hour = 10, minute = 0))
        assertEquals("0 9 15 * *", CronTemplates.buildMonthlyFixed(dayOfMonth = 15, hour = 9, minute = 0))
        assertEquals("59 23 31 * *", CronTemplates.buildMonthlyFixed(dayOfMonth = 99, hour = 99, minute = 99))
    }
}

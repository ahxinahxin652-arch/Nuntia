package com.ahxin.nuntia.core.cron

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class CronParserTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `parses 5-field expression with weekday aliases and Sunday 0 or 7 equivalence`() {
        val expr0 = CronParser.parse("0 9 * * 0").getOrThrow()
        val expr7 = CronParser.parse("0 9 * * 7").getOrThrow()
        val exprSun = CronParser.parse("0 9 * * SUN").getOrThrow()

        assertEquals(setOf(0), expr0.daysOfWeek)
        assertEquals(setOf(0), expr7.daysOfWeek)
        assertEquals(setOf(0), exprSun.daysOfWeek)
    }

    @Test
    fun `parses month aliases and quartz question mark leniently`() {
        val expr = CronParser.parse("15 8 ? JAN,DEC MON-FRI").getOrThrow()
        assertEquals(setOf(15), expr.minutes)
        assertEquals(setOf(8), expr.hours)
        assertEquals(setOf(1, 12), expr.months)
        assertEquals(setOf(1, 2, 3, 4, 5), expr.daysOfWeek)
    }

    @Test
    fun `normalizes legacy 6-field expression smoothly to 5-field`() {
        assertEquals("*/20 9-22 * * *", CronParser.normalizeToFiveField("0 */20 9-22 * * *"))
        val parsed = CronParser.parseLenient("30 0 8 * * *").getOrThrow()
        assertEquals(setOf(0), parsed.minutes)
        assertEquals(setOf(8), parsed.hours)
    }

    @Test
    fun `computes leap year Feb 29 correctly`() {
        val expr = CronParser.parse("0 9 29 2 *").getOrThrow()
        val start = ZonedDateTime.of(2026, 3, 1, 0, 0, 0, 0, zone)
        val next = expr.nextExecutionAfter(start)
        assertEquals(ZonedDateTime.of(2028, 2, 29, 9, 0, 0, 0, zone), next)
    }

    @Test
    fun `handles eye-care 20-minute window accurately including 22_40 end`() {
        val expr = CronParser.parse("*/20 9-22 * * *").getOrThrow()
        val beforeLast = ZonedDateTime.of(2026, 11, 23, 22, 30, 0, 0, zone)
        val lastToday = expr.nextExecutionAfter(beforeLast)
        assertEquals(ZonedDateTime.of(2026, 11, 23, 22, 40, 0, 0, zone), lastToday)

        val firstTomorrow = expr.nextExecutionAfter(lastToday!!)
        assertEquals(ZonedDateTime.of(2026, 11, 24, 9, 0, 0, 0, zone), firstTomorrow)

        val desc = CronDescriber.describe(expr)
        assertTrue("Expected 22:40 in description, got: $desc", desc.contains("22:40"))
    }

    @Test
    fun `strict parse rejects 6-field or out-of-range expressions`() {
        assertTrue(CronParser.parse("0 */20 9-22 * * *").isFailure)
        assertTrue(CronParser.parse("60 9 * * *").isFailure)
        assertTrue(CronParser.parse("0 25 * * *").isFailure)
        assertTrue(CronParser.parse("0 9 * * 8").isFailure)
    }
}

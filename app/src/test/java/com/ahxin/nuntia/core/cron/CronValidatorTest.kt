package com.ahxin.nuntia.core.cron

import com.ahxin.nuntia.core.common.NuntiaClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class CronValidatorTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val fixedNow = ZonedDateTime.of(2026, 11, 24, 9, 0, 0, 0, zone)
    private val fakeClock = object : NuntiaClock {
        override fun nowMillis(): Long = fixedNow.toInstant().toEpochMilli()
        override fun currentZoneId(): ZoneId = zone
    }
    private val validator = CronValidator(fakeClock)

    @Test
    fun `validates standard 5-field minute schedules and produces 5 previews`() {
        val everyMin = validator.validate("* * * * *")
        assertTrue(everyMin is CronValidationResult.Valid)
        val valid = everyMin as CronValidationResult.Valid
        assertEquals(5, valid.nextExecutions.size)
        assertEquals(ZonedDateTime.of(2026, 11, 24, 9, 1, 0, 0, zone), valid.nextExecutions.first())
    }

    @Test
    fun `rejects invalid 5-field expressions with clear syntax error`() {
        val r6 = validator.validate("0 */20 9-22 * * *")
        assertTrue(r6 is CronValidationResult.SyntaxError)

        val rBad = validator.validate("*/0 * * * *")
        assertTrue(rBad is CronValidationResult.SyntaxError)
    }
}

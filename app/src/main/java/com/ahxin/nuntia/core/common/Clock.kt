package com.ahxin.nuntia.core.common

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 系统时间与时区抽象接口。
 *
 * @description 解耦业务调度算法与 System.currentTimeMillis()，便于纯 JVM 单元测试注入固定时间验证 Cron、免打扰与防重发逻辑。
 * @author Ahxin
 * @date 2026-11-24
 */
interface NuntiaClock {
    fun nowMillis(): Long
    fun currentZoneId(): ZoneId

    fun nowZonedDateTime(): ZonedDateTime =
        Instant.ofEpochMilli(nowMillis()).atZone(currentZoneId())
}

class SystemNuntiaClock : NuntiaClock {
    override fun nowMillis(): Long = System.currentTimeMillis()
    override fun currentZoneId(): ZoneId = ZoneId.systemDefault()
}

package com.ahxin.nuntia.core.cron

import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.common.SystemNuntiaClock
import java.time.ZonedDateTime

/**
 * 5 位 Cron 实时校验结果密封类。
 *
 * @description 统一封装语法校验通过后的表达式、中文语义与未来 5 次触发时间预览，或具体的中文语法错误说明。
 * @author Ahxin
 * @date 2026-11-24
 */
sealed class CronValidationResult {
    data class Valid(
        val expression: CronExpression,
        val description: String,
        val nextExecutions: List<ZonedDateTime>
    ) : CronValidationResult()

    data class SyntaxError(
        val message: String
    ) : CronValidationResult()
}

/**
 * 5 位 Cron 表达式实时校验器。
 *
 * @description 负责校验任务编辑页输入或导入的 5 位 Cron 合法性，并推演未来 5 次具体触发时间供用户核对。
 * @author Ahxin
 * @date 2026-11-24
 */
class CronValidator(
    private val clock: NuntiaClock = SystemNuntiaClock()
) {
    companion object {
        const val PREVIEW_COUNT = 5
    }

    fun validate(rawExpr: String, referenceTime: ZonedDateTime = clock.nowZonedDateTime()): CronValidationResult {
        val expression = CronParser.parse(rawExpr).getOrElse { error ->
            return CronValidationResult.SyntaxError(error.message ?: "Cron 表达式格式错误")
        }

        val previews = expression.nextExecutions(referenceTime, PREVIEW_COUNT)
        if (previews.isEmpty()) {
            return CronValidationResult.SyntaxError("未来 4 年内无任何可匹配的触发时间，请检查日期组合")
        }

        return CronValidationResult.Valid(
            expression = expression,
            description = CronDescriber.describe(expression),
            nextExecutions = previews
        )
    }
}

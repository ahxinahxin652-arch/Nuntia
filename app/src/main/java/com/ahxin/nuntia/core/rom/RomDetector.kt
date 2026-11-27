package com.ahxin.nuntia.core.rom

import android.os.Build

/**
 * 设备 ROM 厂商探测器。
 *
 * @description 基于设备 MANUFACTURER 与 BRAND 识别当前系统所属 ROM 家族；核心探测函数保持纯 Kotlin 无 Android 依赖，便于单元测试验证全品牌映射准确性。
 * @author Ahxin
 * @date 2026-11-24
 */
object RomDetector {

    fun detectCurrent(): RomType = detect(
        manufacturer = Build.MANUFACTURER.orEmpty(),
        brand = Build.BRAND.orEmpty()
    )

    fun detect(manufacturer: String, brand: String): RomType {
        val m = manufacturer.trim().lowercase()
        val b = brand.trim().lowercase()
        val combined = "$m $b"

        return when {
            "xiaomi" in combined || "redmi" in combined || "poco" in combined || "blackshark" in combined ->
                RomType.XIAOMI
            "huawei" in combined || "honor" in combined ->
                RomType.HUAWEI_HONOR
            "oppo" in combined || "oneplus" in combined || "realme" in combined ->
                RomType.OPPO_FAMILY
            "vivo" in combined || "iqoo" in combined ->
                RomType.VIVO_FAMILY
            else -> RomType.AOSP_STANDARD
        }
    }
}

package com.ahxin.nuntia.core.rom

/**
 * 安卓设备系统 ROM 类型枚举。
 *
 * @description 区分标准原生系 Android（如 Pixel、三星等）与国产深度定制 ROM（小米、华为/荣耀、OPPO 系、vivo 系），供策略工厂按机型路由对应的通知、弹窗与保活适配逻辑。
 * @author Ahxin
 * @date 2026-11-24
 */
enum class RomType {
    /** 原生 Android / Google Pixel / Samsung One UI 等标准兼容系统 */
    AOSP_STANDARD,
    /** 小米 / Redmi / POCO（HyperOS / MIUI） */
    XIAOMI,
    /** 华为 / 荣耀（HarmonyOS / EMUI / MagicOS） */
    HUAWEI_HONOR,
    /** OPPO / OnePlus / realme（ColorOS） */
    OPPO_FAMILY,
    /** vivo / iQOO（OriginOS / FuntouchOS） */
    VIVO_FAMILY
}

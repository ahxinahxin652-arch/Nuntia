package com.ahxin.nuntia.core.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.ahxin.nuntia.core.database.VibrationPattern

/**
 * 多版本 Android 震动兼容封装器（API 26–37）。
 *
 * @description 针对 Android 12+ 使用 VibratorManager，针对 API 26–30 自动回退至 Vibrator + VibrationEffect，支持短震、长震、节奏脉冲及无限循环震动。
 * @author Ahxin
 * @date 2026-11-24
 */
class VibratorCompat(private val context: Context) {

    @Suppress("DEPRECATION")
    private fun vibrator(): Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vm?.defaultVibrator
    } else {
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun vibrateOnce(pattern: VibrationPattern) {
        val v = vibrator() ?: return
        if (!v.hasVibrator()) return
        val effect = when (pattern) {
            VibrationPattern.SHORT -> VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE)
            VibrationPattern.LONG -> VibrationEffect.createOneShot(550L, VibrationEffect.DEFAULT_AMPLITUDE)
            VibrationPattern.RHYTHM -> VibrationEffect.createWaveform(longArrayOf(0L, 140L, 110L, 140L, 110L, 260L), -1)
        }
        runCatching { v.vibrate(effect) }
    }

    fun vibrateLoop(pattern: VibrationPattern) {
        val v = vibrator() ?: return
        if (!v.hasVibrator()) return
        val timings = when (pattern) {
            VibrationPattern.SHORT -> longArrayOf(0L, 250L, 950L)
            VibrationPattern.LONG -> longArrayOf(0L, 700L, 800L)
            VibrationPattern.RHYTHM -> longArrayOf(0L, 200L, 140L, 200L, 140L, 450L, 900L)
        }
        runCatching { v.vibrate(VibrationEffect.createWaveform(timings, 0)) }
    }

    fun cancel() {
        runCatching { vibrator()?.cancel() }
    }
}

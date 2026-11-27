package com.ahxin.nuntia.core.audio

import android.content.Context
import android.media.AudioManager

/**
 * 系统通话与响铃静音环境探测器。
 *
 * @description 实时检测设备是否处于电话通话/VoIP 语音会议状态以及系统响铃静音状态，供提醒引擎执行通话避让与通知通道静音跟随。
 * @author Ahxin
 * @date 2026-11-24
 */
class CallStateDetector(private val context: Context) {

    fun isInCallOrCommunication(): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val mode = am.mode
        return mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    fun isRingerSilentOrVibrate(): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.ringerMode != AudioManager.RINGER_MODE_NORMAL
    }
}

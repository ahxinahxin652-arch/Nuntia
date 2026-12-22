package com.ahxin.nuntia.core.scheduler

import android.content.Context
import android.os.PowerManager

/**
 * 广播唤醒至前台服务的跨组件零空窗 WakeLock 交接桥。
 *
 * @description 解决 AlarmReceiver.onReceive() 调用异步 startForegroundService() 返回后系统释放广播锁、而 ReminderForegroundService.onStartCommand() 尚未接管前的 CPU 休眠真空期问题；内置 15 秒硬超时防泄漏保护。
 * @author Ahxin
 * @date 2026-12-22
 */
object AlarmWakeLockBridge {

    private const val BRIDGE_LOCK_TAG = "nuntia:ColdStartBridgeWakeLock"
    private const val BRIDGE_TIMEOUT_MS = 15_000L

    private val lock = Any()
    private var bridgeWakeLock: PowerManager.WakeLock? = null

    /**
     * 在冷启动拉起前台服务或执行广播级保底续链前申请短时过渡唤醒锁。
     */
    fun acquireForColdStart(context: Context) {
        synchronized(lock) {
            if (bridgeWakeLock?.isHeld == true) return
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            bridgeWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, BRIDGE_LOCK_TAG).apply {
                setReferenceCounted(false)
                runCatching { acquire(BRIDGE_TIMEOUT_MS) }
            }
        }
    }

    /**
     * 当前台服务已成功接管自身 WakeLock 或广播级保底分支执行完毕后立即释放过渡锁。
     */
    fun release() {
        synchronized(lock) {
            runCatching {
                if (bridgeWakeLock?.isHeld == true) {
                    bridgeWakeLock?.release()
                }
            }
            bridgeWakeLock = null
        }
    }
}

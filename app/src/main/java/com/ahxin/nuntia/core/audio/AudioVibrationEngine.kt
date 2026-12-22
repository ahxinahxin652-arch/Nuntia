package com.ahxin.nuntia.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import androidx.annotation.RawRes
import com.ahxin.nuntia.R
import com.ahxin.nuntia.core.common.AudioFileManager
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.AudioType
import com.ahxin.nuntia.core.database.BuiltInSound
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.RepeatMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 提醒音频与震动播报引擎。
 *
 * @description 统一管理内置短音效（SoundPool 异步加载就绪等待）、自定义/循环音频（MediaPlayer 渐强与截断保护）、音频通道（ALARM/NOTIFICATION/MEDIA）、AudioFocus 申请释放及震动联动；全链路采用 try/finally 与硬性总超时兜底，保证完成回调 100% 触发、永不挂死队列。
 * @author Ahxin
 * @date 2026-11-24
 */
class AudioVibrationEngine(
    private val context: Context,
    private val audioFileManager: AudioFileManager,
    private val vibratorCompat: VibratorCompat,
    private val callStateDetector: CallStateDetector
) {
    companion object {
        private const val MAX_CUSTOM_FINITE_CLIP_MS = 10_000L
        private const val MAX_FINITE_SESSION_MS = 35_000L
        private const val SOUND_POOL_LOAD_TIMEOUT_MS = 1_500L
        private const val SHORT_SOUND_TAIL_PAD_MS = 150L
        private const val SHORT_SOUND_INTER_GAP_PAD_MS = 80L
        private const val MIN_FINAL_TAIL_WAIT_MS = 500L
        private const val MIN_INTER_STEP_WAIT_MS = 350L

        /**
         * 计算 SoundPool 短音效单步播报后的安全等待时长：
         * - 末次播报必须等待完整音频时长 + 尾音缓冲（如 750ms 风铃等待 900ms），彻底修复原固定 450ms 硬截断尾音问题；
         * - 多次连播间隔取配置间隔与音频真实时长+缓冲的较大值，防止后一次冲掉前一次尾音。
         */
        internal fun computeShortSoundStepDelayMs(
            clipDurationMs: Long,
            isLastStep: Boolean,
            configuredIntervalMs: Long
        ): Long {
            val safeDuration = clipDurationMs.coerceAtLeast(100L)
            return if (isLastStep) {
                (safeDuration + SHORT_SOUND_TAIL_PAD_MS).coerceAtLeast(MIN_FINAL_TAIL_WAIT_MS)
            } else {
                maxOf(
                    configuredIntervalMs,
                    safeDuration + SHORT_SOUND_INTER_GAP_PAD_MS,
                    MIN_INTER_STEP_WAIT_MS
                )
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    @Volatile
    private var activeMediaPlayer: MediaPlayer? = null

    @Volatile
    private var activeSoundPool: SoundPool? = null

    @Volatile
    private var activeFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var playbackJob: Job? = null

    @Volatile
    private var fadeJob: Job? = null

    fun resolveBuiltInRawRes(key: String?): Int = when (BuiltInSound.fromKey(key)) {
        BuiltInSound.WATER_DROP -> R.raw.sound_water_drop
        BuiltInSound.WOODEN_FISH -> R.raw.sound_wooden_fish
        BuiltInSound.WIND_CHIME -> R.raw.sound_wind_chime
        BuiltInSound.SOFT_DING -> R.raw.sound_soft_ding
        BuiltInSound.ALARM_BELL -> R.raw.sound_alarm_bell
    }

    /**
     * 任务编辑页即时试听单次提示音。
     */
    fun previewSound(audioType: AudioType, audioUri: String?, channel: AudioChannel, volumeRatio: Float) {
        stopAll()
        if (audioType == AudioType.NONE) return
        val dummyTask = CronTaskEntity(
            title = "preview",
            cronExpr = "0 9 * * *",
            repeatMode = RepeatMode.FINITE,
            repeatCount = 1,
            repeatIntervalMs = 500L,
            audioType = audioType,
            audioUri = audioUri,
            audioChannel = channel,
            volumeRatio = volumeRatio,
            vibrateEnabled = false
        )
        playbackJob = scope.launch {
            try {
                withTimeoutOrNull(MAX_CUSTOM_FINITE_CLIP_MS) {
                    playFiniteInternal(dummyTask) {}
                }
            } finally {
                releaseMediaAndSoundPool()
                abandonFocus()
            }
        }
    }

    /**
     * 执行有限次音频与震动播报。
     * 无论正常结束、超时、抛出异常还是被外部 stopAll() 取消，均保证 [onFinished] 恰好回调一次，杜绝前台服务挂死。
     */
    fun startFinite(task: CronTaskEntity, onFinished: (failedReason: String?) -> Unit) {
        stopAll()
        val notified = AtomicBoolean(false)
        fun notifyOnce(reason: String?) {
            if (notified.compareAndSet(false, true)) {
                onFinished(reason)
            }
        }

        playbackJob = scope.launch {
            var error: String? = null
            try {
                val finishedInTime = withTimeoutOrNull(MAX_FINITE_SESSION_MS) {
                    error = playFiniteInternal(task) {}
                    true
                }
                if (finishedInTime == null) {
                    error = "音频播报超过安全上限已自动中止"
                }
            } catch (t: Throwable) {
                if (t !is CancellationException) {
                    error = "音频播报异常：${t.message ?: t.javaClass.simpleName}"
                }
            } finally {
                releaseMediaAndSoundPool()
                abandonFocus()
                notifyOnce(error)
            }
        }
    }

    /**
     * 执行无限循环音频与震动，直至 [stopAll] 或 [muteAudioOnly] 被调用。
     */
    fun startInfinite(task: CronTaskEntity, onError: (String) -> Unit) {
        stopAll()
        if (task.vibrateEnabled) {
            vibratorCompat.vibrateLoop(task.vibrationPattern)
        }
        if (task.audioType == AudioType.NONE) return
        if (task.audioChannel == AudioChannel.NOTIFICATION && callStateDetector.isRingerSilentOrVibrate()) {
            return
        }

        playbackJob = scope.launch {
            try {
                requestFocus(task.audioChannel, isInfinite = true)
                val attrs = buildAudioAttributes(task.audioChannel)
                val mp = createPreparedMediaPlayer(task, attrs, looping = true)
                if (mp == null) {
                    onError("音频资源加载失败，已仅保持震动与界面提示")
                    return@launch
                }
                activeMediaPlayer = mp
                val targetVol = task.volumeRatio.coerceIn(0.2f, 1.0f)
                if (task.fadeInMs > 0L) {
                    mp.setVolume(0.05f, 0.05f)
                    mp.start()
                    fadeJob = scope.launch {
                        val steps = 20
                        val stepDelay = (task.fadeInMs / steps).coerceAtLeast(30L)
                        for (i in 1..steps) {
                            if (!isActive) break
                            val v = 0.05f + (targetVol - 0.05f) * (i / steps.toFloat())
                            runCatching { mp.setVolume(v, v) }
                            delay(stepDelay)
                        }
                    }
                } else {
                    mp.setVolume(targetVol, targetVol)
                    mp.start()
                }
            } catch (t: Throwable) {
                if (t !is CancellationException) {
                    onError("循环响铃启动异常：${t.message ?: t.javaClass.simpleName}")
                }
            }
        }
    }

    fun muteAudioOnly() {
        fadeJob?.cancel()
        fadeJob = null
        releaseMediaAndSoundPool()
        vibratorCompat.cancel()
        abandonFocus()
    }

    fun stopAll() {
        playbackJob?.cancel()
        playbackJob = null
        fadeJob?.cancel()
        fadeJob = null
        releaseMediaAndSoundPool()
        vibratorCompat.cancel()
        abandonFocus()
    }

    private suspend fun playFiniteInternal(
        task: CronTaskEntity,
        onEachStep: () -> Unit
    ): String? {
        val suppressAudioForSilentMode =
            task.audioChannel == AudioChannel.NOTIFICATION && callStateDetector.isRingerSilentOrVibrate()

        val shouldPlayAudio = task.audioType != AudioType.NONE && !suppressAudioForSilentMode
        val attrs = buildAudioAttributes(task.audioChannel)
        var failureNote: String? = null

        if (shouldPlayAudio) {
            requestFocus(task.audioChannel, isInfinite = false)
        }

        val count = task.repeatCount.coerceIn(1, 10)
        val builtInSound = if (task.audioType == AudioType.BUILT_IN) BuiltInSound.fromKey(task.audioUri) else null

        var startIndex = 0
        if (shouldPlayAudio && builtInSound != null && builtInSound.isShortSound) {
            val loaded = loadShortSoundPool(resolveBuiltInRawRes(task.audioUri), attrs)
            if (loaded != null) {
                val (pool, soundId) = loaded
                activeSoundPool = pool
                val vol = task.volumeRatio.coerceIn(0.2f, 1.0f)
                var fallbackToMediaPlayer = false
                for (i in 0 until count) {
                    if (!scope.isActive) break
                    val streamId = runCatching { pool.play(soundId, vol, vol, 1, 0, 1.0f) }.getOrDefault(0)
                    if (streamId == 0) {
                        // AudioFlinger 分配 SoundPool 流失败时，从当前剩余次数无缝回退至 MediaPlayer 防止无声漏播
                        startIndex = i
                        fallbackToMediaPlayer = true
                        break
                    }
                    if (task.vibrateEnabled) vibratorCompat.vibrateOnce(task.vibrationPattern)
                    onEachStep()
                    val stepDelay = computeShortSoundStepDelayMs(
                        clipDurationMs = builtInSound.clipDurationMs,
                        isLastStep = (i == count - 1),
                        configuredIntervalMs = task.repeatIntervalMs
                    )
                    delay(stepDelay)
                }
                releaseMediaAndSoundPool()
                if (!fallbackToMediaPlayer) {
                    return null
                }
            }
        }

        for (i in startIndex until count) {
            if (!scope.isActive) break
            if (task.vibrateEnabled) {
                vibratorCompat.vibrateOnce(task.vibrationPattern)
            }
            if (shouldPlayAudio) {
                val ok = playSingleMediaClip(task, attrs)
                if (!ok) failureNote = "自定义音频文件缺失或不可解码"
            }
            onEachStep()
            if (i < count - 1) {
                delay(task.repeatIntervalMs.coerceAtLeast(300L))
            }
        }
        return failureNote
    }

    private suspend fun loadShortSoundPool(@RawRes rawRes: Int, attrs: AudioAttributes): Pair<SoundPool, Int>? {
        val pool = runCatching {
            SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(attrs)
                .build()
        }.getOrNull() ?: return null
        val deferred = CompletableDeferred<Boolean>()
        pool.setOnLoadCompleteListener { _, _, status ->
            deferred.complete(status == 0)
        }
        val soundId = runCatching { pool.load(context, rawRes, 1) }.getOrNull() ?: run {
            runCatching { pool.release() }
            return null
        }
        val ok = withTimeoutOrNull(SOUND_POOL_LOAD_TIMEOUT_MS) { deferred.await() } ?: false
        return if (ok) pool to soundId else {
            runCatching { pool.release() }
            null
        }
    }

    private suspend fun playSingleMediaClip(task: CronTaskEntity, attrs: AudioAttributes): Boolean {
        val mp = createPreparedMediaPlayer(task, attrs, looping = false) ?: return false
        activeMediaPlayer = mp
        val done = CompletableDeferred<Unit>()
        mp.setOnCompletionListener { done.complete(Unit) }
        mp.setOnErrorListener { _, _, _ ->
            done.complete(Unit)
            true
        }
        val vol = task.volumeRatio.coerceIn(0.2f, 1.0f)
        runCatching {
            mp.setVolume(vol, vol)
            mp.start()
        }.onFailure {
            releaseMediaAndSoundPool()
            return false
        }
        withTimeoutOrNull(MAX_CUSTOM_FINITE_CLIP_MS) { done.await() }
        releaseMediaAndSoundPool()
        return true
    }

    private fun createPreparedMediaPlayer(
        task: CronTaskEntity,
        attrs: AudioAttributes,
        looping: Boolean
    ): MediaPlayer? {
        return runCatching {
            val mp = MediaPlayer()
            mp.setAudioAttributes(attrs)
            when (task.audioType) {
                AudioType.BUILT_IN -> {
                    val afd = context.resources.openRawResourceFd(resolveBuiltInRawRes(task.audioUri))
                        ?: return null
                    afd.use {
                        mp.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                    }
                }
                AudioType.CUSTOM_FILE -> {
                    val file: File = audioFileManager.resolveFile(task.audioUri) ?: return null
                    mp.setDataSource(file.absolutePath)
                }
                AudioType.NONE -> return null
            }
            mp.isLooping = looping
            mp.prepare()
            mp
        }.getOrNull()
    }

    private fun buildAudioAttributes(channel: AudioChannel): AudioAttributes {
        val usage = when (channel) {
            AudioChannel.ALARM -> AudioAttributes.USAGE_ALARM
            AudioChannel.NOTIFICATION -> AudioAttributes.USAGE_NOTIFICATION
            AudioChannel.MEDIA -> AudioAttributes.USAGE_MEDIA
        }
        val contentType = when (channel) {
            AudioChannel.ALARM -> AudioAttributes.CONTENT_TYPE_SONIFICATION
            AudioChannel.NOTIFICATION -> AudioAttributes.CONTENT_TYPE_SONIFICATION
            AudioChannel.MEDIA -> AudioAttributes.CONTENT_TYPE_MUSIC
        }
        return AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(contentType)
            .build()
    }

    private fun requestFocus(channel: AudioChannel, isInfinite: Boolean) {
        val am = audioManager ?: return
        val focusGain = if (isInfinite) {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        } else {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        }
        val req = AudioFocusRequest.Builder(focusGain)
            .setAudioAttributes(buildAudioAttributes(channel))
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener {}
            .build()
        activeFocusRequest = req
        runCatching { am.requestAudioFocus(req) }
    }

    private fun abandonFocus() {
        val req = activeFocusRequest ?: return
        activeFocusRequest = null
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
    }

    private fun releaseMediaAndSoundPool() {
        activeMediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        activeMediaPlayer = null

        activeSoundPool?.let { sp ->
            runCatching { sp.release() }
        }
        activeSoundPool = null
    }
}

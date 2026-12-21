package com.ahxin.nuntia.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ahxin.nuntia.core.database.CallConflictPolicy
import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.database.VolumeKeyAction
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.nuntiaDataStore: DataStore<Preferences> by preferencesDataStore(name = "user_preferences")

/**
 * 基于 Jetpack DataStore 的全局配置仓库。
 *
 * @description 负责响应式读写全局主题、后台常驻守护开关、免打扰起止时段、全局暂停及各类提醒交互策略。
 * @author Ahxin
 * @date 2026-11-24
 */
class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val PRIVACY_ACCEPTED = booleanPreferencesKey("privacy_accepted")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val ANIMATION_LEVEL = stringPreferencesKey("animation_level")
        val KEEP_ALIVE_SERVICE_ENABLED = booleanPreferencesKey("keep_alive_service_enabled")
        val GLOBAL_PAUSE_UNTIL = longPreferencesKey("global_pause_until")
        val DND_ENABLED = booleanPreferencesKey("dnd_enabled")
        val DND_START_MINUTE = intPreferencesKey("dnd_start_minute")
        val DND_END_MINUTE = intPreferencesKey("dnd_end_minute")
        val DISMISS_GESTURE_TYPE = stringPreferencesKey("dismiss_gesture_type")
        val REDUCE_FLASH_MOTION = booleanPreferencesKey("reduce_flash_motion")
        val VOLUME_KEY_ACTION = stringPreferencesKey("volume_key_action")
        val CALL_CONFLICT_POLICY = stringPreferencesKey("call_conflict_policy")
        val ALLOW_FULLSCREEN_WHEN_UNLOCKED = booleanPreferencesKey("allow_fullscreen_when_unlocked")
        val AUTO_START_VERIFIED = booleanPreferencesKey("auto_start_verified")
        val BACKGROUND_POPUP_VERIFIED = booleanPreferencesKey("background_popup_verified")
    }

    val preferencesFlow: Flow<UserPreferences> = context.nuntiaDataStore.data.map { prefs ->
        UserPreferences(
            privacyAccepted = prefs[Keys.PRIVACY_ACCEPTED] ?: false,
            themeMode = prefs[Keys.THEME_MODE]?.let {
                runCatching { ThemeMode.valueOf(it) }.getOrNull()
            } ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            animationLevel = prefs[Keys.ANIMATION_LEVEL]?.let {
                runCatching { AnimationLevel.valueOf(it) }.getOrNull()
            } ?: AnimationLevel.STANDARD,
            keepAliveServiceEnabled = prefs[Keys.KEEP_ALIVE_SERVICE_ENABLED] ?: true,
            globalPauseUntil = prefs[Keys.GLOBAL_PAUSE_UNTIL],
            dndEnabled = prefs[Keys.DND_ENABLED] ?: true,
            dndStartMinute = prefs[Keys.DND_START_MINUTE] ?: (23 * 60 + 30),
            dndEndMinute = prefs[Keys.DND_END_MINUTE] ?: (8 * 60 + 30),
            dismissGestureType = prefs[Keys.DISMISS_GESTURE_TYPE]?.let {
                runCatching { DismissGestureType.valueOf(it) }.getOrNull()
            } ?: DismissGestureType.SWIPE_RIGHT,
            reduceFlashMotion = prefs[Keys.REDUCE_FLASH_MOTION] ?: false,
            volumeKeyAction = prefs[Keys.VOLUME_KEY_ACTION]?.let {
                runCatching { VolumeKeyAction.valueOf(it) }.getOrNull()
            } ?: VolumeKeyAction.MUTE_ONLY,
            callConflictPolicy = prefs[Keys.CALL_CONFLICT_POLICY]?.let {
                runCatching { CallConflictPolicy.valueOf(it) }.getOrNull()
            } ?: CallConflictPolicy.VIBRATE_ONLY,
            allowFullscreenWhenUnlocked = prefs[Keys.ALLOW_FULLSCREEN_WHEN_UNLOCKED] ?: false,
            autoStartVerified = prefs[Keys.AUTO_START_VERIFIED] ?: false,
            backgroundPopupVerified = prefs[Keys.BACKGROUND_POPUP_VERIFIED] ?: false
        )
    }

    suspend fun getSnapshot(): UserPreferences = preferencesFlow.first()

    suspend fun setPrivacyAccepted(accepted: Boolean) {
        context.nuntiaDataStore.edit { it[Keys.PRIVACY_ACCEPTED] = accepted }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.nuntiaDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.nuntiaDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAnimationLevel(level: AnimationLevel) {
        context.nuntiaDataStore.edit { it[Keys.ANIMATION_LEVEL] = level.name }
    }

    suspend fun setKeepAliveServiceEnabled(enabled: Boolean) {
        context.nuntiaDataStore.edit { it[Keys.KEEP_ALIVE_SERVICE_ENABLED] = enabled }
    }

    suspend fun setGlobalPauseUntil(untilMillis: Long?) {
        context.nuntiaDataStore.edit { prefs ->
            if (untilMillis == null) {
                prefs.remove(Keys.GLOBAL_PAUSE_UNTIL)
            } else {
                prefs[Keys.GLOBAL_PAUSE_UNTIL] = untilMillis
            }
        }
    }

    suspend fun setDndConfig(enabled: Boolean, startMinute: Int, endMinute: Int) {
        context.nuntiaDataStore.edit { prefs ->
            prefs[Keys.DND_ENABLED] = enabled
            prefs[Keys.DND_START_MINUTE] = startMinute.coerceIn(0, 23 * 60 + 59)
            prefs[Keys.DND_END_MINUTE] = endMinute.coerceIn(0, 23 * 60 + 59)
        }
    }

    suspend fun setDismissGestureType(type: DismissGestureType) {
        context.nuntiaDataStore.edit { it[Keys.DISMISS_GESTURE_TYPE] = type.name }
    }

    suspend fun setReduceFlashMotion(reduce: Boolean) {
        context.nuntiaDataStore.edit { it[Keys.REDUCE_FLASH_MOTION] = reduce }
    }

    suspend fun setVolumeKeyAction(action: VolumeKeyAction) {
        context.nuntiaDataStore.edit { it[Keys.VOLUME_KEY_ACTION] = action.name }
    }

    suspend fun setCallConflictPolicy(policy: CallConflictPolicy) {
        context.nuntiaDataStore.edit { it[Keys.CALL_CONFLICT_POLICY] = policy.name }
    }

    suspend fun setAllowFullscreenWhenUnlocked(allow: Boolean) {
        context.nuntiaDataStore.edit { it[Keys.ALLOW_FULLSCREEN_WHEN_UNLOCKED] = allow }
    }

    suspend fun setAutoStartVerified(verified: Boolean) {
        context.nuntiaDataStore.edit { it[Keys.AUTO_START_VERIFIED] = verified }
    }

    suspend fun setBackgroundPopupVerified(verified: Boolean) {
        context.nuntiaDataStore.edit { it[Keys.BACKGROUND_POPUP_VERIFIED] = verified }
    }

    suspend fun applyRestoredPreferences(prefs: UserPreferences) {
        context.nuntiaDataStore.edit { out ->
            out[Keys.THEME_MODE] = prefs.themeMode.name
            out[Keys.DYNAMIC_COLOR] = prefs.dynamicColor
            out[Keys.ANIMATION_LEVEL] = prefs.animationLevel.name
            out[Keys.KEEP_ALIVE_SERVICE_ENABLED] = prefs.keepAliveServiceEnabled
            out[Keys.DND_ENABLED] = prefs.dndEnabled
            out[Keys.DND_START_MINUTE] = prefs.dndStartMinute
            out[Keys.DND_END_MINUTE] = prefs.dndEndMinute
            out[Keys.DISMISS_GESTURE_TYPE] = prefs.dismissGestureType.name
            out[Keys.REDUCE_FLASH_MOTION] = prefs.reduceFlashMotion
            out[Keys.VOLUME_KEY_ACTION] = prefs.volumeKeyAction.name
            out[Keys.CALL_CONFLICT_POLICY] = prefs.callConflictPolicy.name
            out[Keys.ALLOW_FULLSCREEN_WHEN_UNLOCKED] = prefs.allowFullscreenWhenUnlocked
        }
    }
}

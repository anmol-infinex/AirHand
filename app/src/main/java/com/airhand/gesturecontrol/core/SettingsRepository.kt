package com.airhand.gesturecontrol.core

import android.content.Context
import android.content.SharedPreferences
import com.airhand.gesturecontrol.model.AppSettings
import com.airhand.gesturecontrol.model.GestureAction
import com.airhand.gesturecontrol.model.GesturePose

/**
 * Persists AirHand sensitivity, smoothing, overlay preferences, and custom gesture mappings.
 */
class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val defaults = AppSettings()
        val mappings = AppSettings.defaultMappings().toMutableMap()
        AppSettings.MAPPABLE_POSES.forEach { pose ->
            val saved = prefs.getString("map_${pose.name}", null)
            if (saved != null) {
                runCatching { GestureAction.valueOf(saved) }.getOrNull()?.let { action ->
                    mappings[pose] = action
                }
            }
        }
        return AppSettings(
            cursorSensitivity = prefs.getFloat(KEY_SENSITIVITY, defaults.cursorSensitivity),
            smoothingStrength = prefs.getFloat(KEY_SMOOTHING, defaults.smoothingStrength),
            mirrorCamera = prefs.getBoolean(KEY_MIRROR, defaults.mirrorCamera),
            showCursorOverlay = prefs.getBoolean(KEY_SHOW_CURSOR, defaults.showCursorOverlay),
            showMiniPreview = prefs.getBoolean(KEY_SHOW_PREVIEW, defaults.showMiniPreview),
            hapticFeedback = prefs.getBoolean(KEY_HAPTICS, defaults.hapticFeedback),
            pinchThreshold = prefs.getFloat(KEY_PINCH_THRESHOLD, defaults.pinchThreshold),
            swipeVelocityThreshold = prefs.getFloat(KEY_SWIPE_VELOCITY, defaults.swipeVelocityThreshold),
            holdDurationMs = prefs.getLong(KEY_HOLD_MS, defaults.holdDurationMs),
            dragHoldMs = prefs.getLong(KEY_DRAG_HOLD_MS, defaults.dragHoldMs),
            mappings = mappings
        )
    }

    fun save(settings: AppSettings) {
        prefs.edit().apply {
            putFloat(KEY_SENSITIVITY, settings.cursorSensitivity)
            putFloat(KEY_SMOOTHING, settings.smoothingStrength)
            putBoolean(KEY_MIRROR, settings.mirrorCamera)
            putBoolean(KEY_SHOW_CURSOR, settings.showCursorOverlay)
            putBoolean(KEY_SHOW_PREVIEW, settings.showMiniPreview)
            putBoolean(KEY_HAPTICS, settings.hapticFeedback)
            putFloat(KEY_PINCH_THRESHOLD, settings.pinchThreshold)
            putFloat(KEY_SWIPE_VELOCITY, settings.swipeVelocityThreshold)
            putLong(KEY_HOLD_MS, settings.holdDurationMs)
            putLong(KEY_DRAG_HOLD_MS, settings.dragHoldMs)
            settings.mappings.forEach { (pose, action) ->
                putString("map_${pose.name}", action.name)
            }
        }.apply()
    }

    fun saveMapping(pose: GesturePose, action: GestureAction) {
        prefs.edit().putString("map_${pose.name}", action.name).apply()
    }

    fun resetDefaults(): AppSettings {
        prefs.edit().clear().apply()
        return AppSettings()
    }

    companion object {
        private const val PREFS_NAME = "airhand_settings"
        private const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_SMOOTHING = "smoothing"
        private const val KEY_MIRROR = "mirror_camera"
        private const val KEY_SHOW_CURSOR = "show_cursor"
        private const val KEY_SHOW_PREVIEW = "show_mini_preview"
        private const val KEY_HAPTICS = "haptic_feedback"
        private const val KEY_PINCH_THRESHOLD = "pinch_threshold"
        private const val KEY_SWIPE_VELOCITY = "swipe_velocity"
        private const val KEY_HOLD_MS = "hold_ms"
        private const val KEY_DRAG_HOLD_MS = "drag_hold_ms"
    }
}

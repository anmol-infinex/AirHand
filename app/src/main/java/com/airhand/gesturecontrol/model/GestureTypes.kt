package com.airhand.gesturecontrol.model

/**
 * Normalized 2D point in screen or camera space (0f..1f).
 */
data class Point2D(
    val x: Float,
    val y: Float
)

/**
 * 3D normalized hand landmark point matching MediaPipe's 21-keypoint hand layout.
 */
data class HandLandmarkPoint(
    val x: Float,
    val y: Float,
    val z: Float = 0f
)

/**
 * Recognized static hand poses and dynamic motion gestures.
 */
enum class GesturePose(val displayName: String, val hint: String) {
    NONE("No hand", "Show your hand to the camera"),
    POINT("Point", "Move cursor across the screen"),
    PINCH_TAP("Pinch Tap", "Quick thumb + index pinch"),
    PINCH_DRAG("Pinch & Drag", "Hold pinch and move to drag apps"),
    SWIPE_LEFT("Swipe Left", "Fast hand wave left"),
    SWIPE_RIGHT("Swipe Right", "Fast hand wave right"),
    SWIPE_UP("Swipe Up", "Fast hand wave up"),
    SWIPE_DOWN("Swipe Down", "Fast hand wave down"),
    VICTORY("Peace ✌️", "Index + middle extended (hold)"),
    THREE_FINGERS("Three Fingers", "Index + middle + ring (hold)"),
    FIST("Fist ✊", "All fingers curled (hold)"),
    OPEN_PALM("Open Palm ✋", "All 5 fingers spread (hold)"),
    THUMB_UP("Thumb Up", "Only thumb pointing up (hold)"),
    THUMB_DOWN("Thumb Down", "Only thumb pointing down (hold)")
}

/**
 * Actions AirHand can execute across the entire phone via AccessibilityService / AudioManager.
 */
enum class GestureAction(val label: String) {
    NONE("Do nothing"),
    SWIPE_LEFT("Swipe Left (Next page)"),
    SWIPE_RIGHT("Swipe Right (Prev page)"),
    SCROLL_UP("Scroll Down / Next Video"),
    SCROLL_DOWN("Scroll Up / Prev Video"),
    HOME("Go Home"),
    BACK("Go Back"),
    RECENTS("Open Recents"),
    NOTIFICATIONS("Open Notifications"),
    QUICK_SETTINGS("Quick Settings"),
    VOLUME_UP("Volume Up"),
    VOLUME_DOWN("Volume Down"),
    PLAY_PAUSE("Play / Pause Media"),
    LOCK_SCREEN("Lock Screen"),
    SCREENSHOT("Take Screenshot"),
    TOGGLE_PAUSE("Pause / Resume Control")
}

/**
 * Emitted events from [com.airhand.gesturecontrol.core.GestureEngine] to services and UI.
 */
sealed class GestureEvent {
    data class CursorMove(
        val point: Point2D,
        val pose: GesturePose,
        val isPinching: Boolean,
        val holdProgress: Float
    ) : GestureEvent()

    data class Tap(val point: Point2D) : GestureEvent()

    data class DragStart(val point: Point2D) : GestureEvent()

    data class DragMove(val point: Point2D) : GestureEvent()

    data class DragEnd(val point: Point2D) : GestureEvent()

    data class TriggerGesture(
        val pose: GesturePose,
        val action: GestureAction,
        val origin: Point2D
    ) : GestureEvent()

    data object HandLost : GestureEvent()
}

/**
 * User-tunable gesture control settings.
 */
data class AppSettings(
    val cursorSensitivity: Float = 1.45f,
    val smoothingStrength: Float = 0.55f,
    val mirrorCamera: Boolean = true,
    val showCursorOverlay: Boolean = true,
    val showMiniPreview: Boolean = true,
    val hapticFeedback: Boolean = true,
    val pinchThreshold: Float = 0.055f,
    val swipeVelocityThreshold: Float = 1.35f,
    val holdDurationMs: Long = 520L,
    val dragHoldMs: Long = 260L,
    val mappings: Map<GesturePose, GestureAction> = defaultMappings()
) {
    companion object {
        val MAPPABLE_POSES = listOf(
            GesturePose.SWIPE_LEFT,
            GesturePose.SWIPE_RIGHT,
            GesturePose.SWIPE_UP,
            GesturePose.SWIPE_DOWN,
            GesturePose.VICTORY,
            GesturePose.THREE_FINGERS,
            GesturePose.FIST,
            GesturePose.OPEN_PALM,
            GesturePose.THUMB_UP,
            GesturePose.THUMB_DOWN
        )

        fun defaultMappings(): Map<GesturePose, GestureAction> = mapOf(
            GesturePose.SWIPE_LEFT to GestureAction.SWIPE_LEFT,
            GesturePose.SWIPE_RIGHT to GestureAction.SWIPE_RIGHT,
            GesturePose.SWIPE_UP to GestureAction.SCROLL_UP,
            GesturePose.SWIPE_DOWN to GestureAction.SCROLL_DOWN,
            GesturePose.VICTORY to GestureAction.HOME,
            GesturePose.THREE_FINGERS to GestureAction.NOTIFICATIONS,
            GesturePose.FIST to GestureAction.RECENTS,
            GesturePose.OPEN_PALM to GestureAction.TOGGLE_PAUSE,
            GesturePose.THUMB_UP to GestureAction.VOLUME_UP,
            GesturePose.THUMB_DOWN to GestureAction.VOLUME_DOWN
        )
    }
}

/**
 * Standard MediaPipe 21-keypoint bone connections for rendering hand skeletons.
 */
object HandConnections {
    val BONES: List<Pair<Int, Int>> = listOf(
        // Thumb
        0 to 1, 1 to 2, 2 to 3, 3 to 4,
        // Index
        0 to 5, 5 to 6, 6 to 7, 7 to 8,
        // Middle
        0 to 9, 9 to 10, 10 to 11, 11 to 12,
        // Ring
        0 to 13, 13 to 14, 14 to 15, 15 to 16,
        // Pinky
        0 to 17, 17 to 18, 18 to 19, 19 to 20,
        // Palm bridge
        5 to 9, 9 to 13, 13 to 17
    )
}

package com.airhand.gesturecontrol.core

import com.airhand.gesturecontrol.model.AppSettings
import com.airhand.gesturecontrol.model.GestureAction
import com.airhand.gesturecontrol.model.GestureEvent
import com.airhand.gesturecontrol.model.GesturePose
import com.airhand.gesturecontrol.model.HandLandmarkPoint
import com.airhand.gesturecontrol.model.Point2D
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure-Kotlin gesture recognition engine turning 21 MediaPipe hand landmarks into:
 * - Smoothed screen cursor positions
 * - Quick Pinch → Tap / Open App
 * - Pinch Hold + Move → Long-press & Drag (move app icons on home screen!)
 * - Fast wave motions → Swipe Left/Right/Up/Down
 * - Held poses → Home (Peace), Notifications (3 fingers), Recents (Fist),
 *                Pause/Resume (Open Palm), Volume Up/Down (Thumb Up/Down)
 */
class GestureEngine(
    private var settings: AppSettings = AppSettings()
) {
    private val filterX = OneEuroFilter()
    private val filterY = OneEuroFilter()

    private var isPaused = false
    private var isPinching = false
    private var isDragging = false
    private var pinchStartMs = 0L
    private var pinchStartPoint = Point2D(0.5f, 0.5f)
    private var lastCursorPoint = Point2D(0.5f, 0.5f)

    // Hold-pose tracking
    private var candidatePose = GesturePose.NONE
    private var candidatePoseStartMs = 0L
    private var poseTriggeredForCurrentHold = false

    // Swipe velocity history (timestampMs, palmCenterPoint)
    private data class MotionSample(val timeMs: Long, val point: Point2D)
    private val motionHistory = ArrayDeque<MotionSample>()
    private var lastSwipeMs = -10_000L
    private var lastPoseActionMs = -10_000L

    init {
        applySmoothing()
    }

    fun updateSettings(newSettings: AppSettings) {
        this.settings = newSettings
        applySmoothing()
    }

    fun setPaused(paused: Boolean) {
        if (this.isPaused != paused) {
            this.isPaused = paused
            resetPinchAndDrag()
            motionHistory.clear()
        }
    }

    fun isPaused(): Boolean = isPaused

    fun reset() {
        filterX.reset()
        filterY.reset()
        motionHistory.clear()
        candidatePose = GesturePose.NONE
        poseTriggeredForCurrentHold = false
        resetPinchAndDrag()
    }

    private fun applySmoothing() {
        val strength = settings.smoothingStrength.coerceIn(0f, 1f)
        val minCutoff = 3.2f - strength * 2.5f // higher smoothing = lower cutoff
        val beta = 0.65f - strength * 0.45f // responsive snap on fast hand moves
        filterX.configure(minCutoff, beta)
        filterY.configure(minCutoff, beta)
    }

    private fun resetPinchAndDrag() {
        isPinching = false
        isDragging = false
        pinchStartMs = 0L
    }

    /**
     * Process one frame of 21 hand landmarks. Returns ordered events to execute.
     */
    fun processFrame(
        landmarks: List<HandLandmarkPoint>?,
        timestampMs: Long
    ): List<GestureEvent> {
        if (landmarks == null || landmarks.size < 21) {
            val events = mutableListOf<GestureEvent>()
            if (isDragging) {
                events += GestureEvent.DragEnd(lastCursorPoint)
            }
            resetPinchAndDrag()
            candidatePose = GesturePose.NONE
            poseTriggeredForCurrentHold = false
            motionHistory.clear()
            events += GestureEvent.HandLost
            return events
        }

        val events = mutableListOf<GestureEvent>()
        val pts = if (settings.mirrorCamera) {
            landmarks.map { HandLandmarkPoint(1f - it.x, it.y, it.z) }
        } else {
            landmarks
        }

        // Compute normalized hand scale (wrist 0 to middle MCP 9) so pinch works at any distance
        val palmScale = dist(pts[0], pts[9]).coerceAtLeast(0.08f)

        // Finger extension detection
        val thumbUp = isThumbPointingUp(pts, palmScale)
        val thumbDown = isThumbPointingDown(pts, palmScale)
        val indexExtended = isFingerExtended(pts, tip = 8, pip = 6, mcp = 5, palmScale = palmScale)
        val middleExtended = isFingerExtended(pts, tip = 12, pip = 10, mcp = 9, palmScale = palmScale)
        val ringExtended = isFingerExtended(pts, tip = 16, pip = 14, mcp = 13, palmScale = palmScale)
        val pinkyExtended = isFingerExtended(pts, tip = 20, pip = 18, mcp = 17, palmScale = palmScale)
        val thumbExtendedOut = dist(pts[4], pts[17]) > dist(pts[3], pts[17]) * 1.12f

        val rawPose = classifyPose(
            indexExtended = indexExtended,
            middleExtended = middleExtended,
            ringExtended = ringExtended,
            pinkyExtended = pinkyExtended,
            thumbExtendedOut = thumbExtendedOut,
            thumbUp = thumbUp,
            thumbDown = thumbDown
        )

        // When paused, ONLY allow Open Palm hold to resume control.
        if (isPaused) {
            if (rawPose == GesturePose.OPEN_PALM) {
                val (progress, triggered) = updateHoldPose(rawPose, timestampMs)
                events += GestureEvent.CursorMove(lastCursorPoint, rawPose, false, progress)
                if (triggered) {
                    val action = settings.mappings[rawPose] ?: GestureAction.TOGGLE_PAUSE
                    if (action == GestureAction.TOGGLE_PAUSE) {
                        events += GestureEvent.TriggerGesture(rawPose, action, lastCursorPoint)
                    }
                }
            } else {
                candidatePose = GesturePose.NONE
                poseTriggeredForCurrentHold = false
                events += GestureEvent.CursorMove(lastCursorPoint, GesturePose.OPEN_PALM, false, 0f)
            }
            return events
        }

        // Map index fingertip (landmark 8) into expanded screen coordinates
        val rawIndex = pts[8]
        val mappedX = mapToScreen(rawIndex.x, settings.cursorSensitivity)
        val mappedY = mapToScreen(rawIndex.y, settings.cursorSensitivity)
        val smoothedPoint = Point2D(
            x = filterX.filter(mappedX, timestampMs).coerceIn(0f, 1f),
            y = filterY.filter(mappedY, timestampMs).coerceIn(0f, 1f)
        )
        lastCursorPoint = smoothedPoint

        // Pinch ratio normalized by palm scale (so far vs close hand feels consistent)
        val pinchDist = dist(pts[4], pts[8]) / palmScale
        val enterPinchThreshold = (settings.pinchThreshold / 0.16f).coerceIn(0.20f, 0.55f)
        val exitPinchThreshold = enterPinchThreshold * 1.32f // hysteresis avoids flicker

        val currentlyPinched = if (isPinching) {
            pinchDist < exitPinchThreshold
        } else {
            pinchDist < enterPinchThreshold && !middleExtended && !ringExtended
        }

        // Handle Pinch -> Tap or Pinch Hold -> Drag (for moving app icons)
        if (currentlyPinched) {
            if (!isPinching) {
                isPinching = true
                pinchStartMs = timestampMs
                pinchStartPoint = smoothedPoint
            } else {
                val heldMs = timestampMs - pinchStartMs
                val movedDist = hypot(
                    (smoothedPoint.x - pinchStartPoint.x).toDouble(),
                    (smoothedPoint.y - pinchStartPoint.y).toDouble()
                ).toFloat()

                if (!isDragging && (heldMs >= settings.dragHoldMs || movedDist >= 0.045f)) {
                    isDragging = true
                    events += GestureEvent.DragStart(pinchStartPoint)
                }
                if (isDragging) {
                    events += GestureEvent.DragMove(smoothedPoint)
                }
            }

            // Clear swipe history while pinching/dragging so dragging an app never fires a swipe
            motionHistory.clear()
            val progress = if (isDragging) 1f else {
                ((timestampMs - pinchStartMs).toFloat() / settings.dragHoldMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            }
            events += GestureEvent.CursorMove(
                point = smoothedPoint,
                pose = if (isDragging) GesturePose.PINCH_DRAG else GesturePose.PINCH_TAP,
                isPinching = true,
                holdProgress = progress
            )
            return events
        } else if (isPinching) {
            val heldMs = timestampMs - pinchStartMs
            if (isDragging) {
                events += GestureEvent.DragEnd(smoothedPoint)
            } else if (heldMs < settings.dragHoldMs + 160L) {
                events += GestureEvent.Tap(pinchStartPoint)
            }
            resetPinchAndDrag()
        }

        // Track palm center for wave/swipe gestures (mean of wrist + MCPs)
        val palmCenter = Point2D(
            x = (pts[0].x + pts[5].x + pts[9].x + pts[17].x) / 4f,
            y = (pts[0].y + pts[5].y + pts[9].y + pts[17].y) / 4f
        )
        val swipePose = detectSwipe(palmCenter, timestampMs)
        if (swipePose != null && rawPose != GesturePose.FIST) {
            val action = settings.mappings[swipePose] ?: GestureAction.NONE
            if (action != GestureAction.NONE) {
                events += GestureEvent.TriggerGesture(swipePose, action, smoothedPoint)
            }
            events += GestureEvent.CursorMove(smoothedPoint, swipePose, false, 1f)
            return events
        }

        // Static held poses (Home, Recents, Notifications, Pause, Volume)
        val isHoldable = rawPose in setOf(
            GesturePose.VICTORY,
            GesturePose.THREE_FINGERS,
            GesturePose.FIST,
            GesturePose.OPEN_PALM,
            GesturePose.THUMB_UP,
            GesturePose.THUMB_DOWN
        )

        var holdProgress = 0f
        if (isHoldable) {
            val (progress, triggered) = updateHoldPose(rawPose, timestampMs)
            holdProgress = progress
            if (triggered && timestampMs - lastPoseActionMs >= 650L) {
                lastPoseActionMs = timestampMs
                val action = settings.mappings[rawPose] ?: GestureAction.NONE
                if (action != GestureAction.NONE) {
                    events += GestureEvent.TriggerGesture(rawPose, action, smoothedPoint)
                }
            }
        } else {
            candidatePose = GesturePose.NONE
            poseTriggeredForCurrentHold = false
        }

        events += GestureEvent.CursorMove(
            point = smoothedPoint,
            pose = rawPose,
            isPinching = false,
            holdProgress = holdProgress
        )
        return events
    }

    private fun updateHoldPose(pose: GesturePose, timestampMs: Long): Pair<Float, Boolean> {
        if (pose != candidatePose) {
            candidatePose = pose
            candidatePoseStartMs = timestampMs
            poseTriggeredForCurrentHold = false
            return 0f to false
        }
        val elapsed = timestampMs - candidatePoseStartMs
        val duration = settings.holdDurationMs.coerceAtLeast(150L)
        val progress = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
        if (!poseTriggeredForCurrentHold && elapsed >= duration) {
            poseTriggeredForCurrentHold = true
            return 1f to true
        }
        return progress to false
    }

    private fun detectSwipe(palmCenter: Point2D, timestampMs: Long): GesturePose? {
        motionHistory.addLast(MotionSample(timestampMs, palmCenter))
        // Keep last ~240ms window
        while (motionHistory.isNotEmpty() && timestampMs - motionHistory.first().timeMs > 240L) {
            motionHistory.removeFirst()
        }

        if (timestampMs - lastSwipeMs < 560L || motionHistory.size < 3) {
            return null
        }

        val oldest = motionHistory.first()
        val dtSec = ((timestampMs - oldest.timeMs) / 1000f).coerceAtLeast(0.05f)
        val dx = palmCenter.x - oldest.point.x
        val dy = palmCenter.y - oldest.point.y
        val vx = dx / dtSec
        val vy = dy / dtSec

        val minDisplacement = 0.16f
        val threshold = settings.swipeVelocityThreshold

        val swipePose = when {
            abs(dx) > abs(dy) * 1.35f && abs(dx) >= minDisplacement && abs(vx) >= threshold -> {
                if (dx < 0) GesturePose.SWIPE_LEFT else GesturePose.SWIPE_RIGHT
            }
            abs(dy) > abs(dx) * 1.35f && abs(dy) >= minDisplacement && abs(vy) >= threshold -> {
                if (dy < 0) GesturePose.SWIPE_UP else GesturePose.SWIPE_DOWN
            }
            else -> null
        }

        if (swipePose != null) {
            lastSwipeMs = timestampMs
            motionHistory.clear()
        }
        return swipePose
    }

    private fun classifyPose(
        indexExtended: Boolean,
        middleExtended: Boolean,
        ringExtended: Boolean,
        pinkyExtended: Boolean,
        thumbExtendedOut: Boolean,
        thumbUp: Boolean,
        thumbDown: Boolean
    ): GesturePose {
        val fingerCount = listOf(indexExtended, middleExtended, ringExtended, pinkyExtended).count { it }
        return when {
            fingerCount == 0 && thumbUp -> GesturePose.THUMB_UP
            fingerCount == 0 && thumbDown -> GesturePose.THUMB_DOWN
            fingerCount == 0 -> GesturePose.FIST
            indexExtended && !middleExtended && !ringExtended && !pinkyExtended -> GesturePose.POINT
            indexExtended && middleExtended && !ringExtended && !pinkyExtended -> GesturePose.VICTORY
            indexExtended && middleExtended && ringExtended && !pinkyExtended -> GesturePose.THREE_FINGERS
            fingerCount >= 4 && thumbExtendedOut -> GesturePose.OPEN_PALM
            fingerCount >= 4 -> GesturePose.OPEN_PALM
            else -> GesturePose.POINT
        }
    }

    private fun isFingerExtended(
        pts: List<HandLandmarkPoint>,
        tip: Int,
        pip: Int,
        mcp: Int,
        palmScale: Float
    ): Boolean {
        val wrist = pts[0]
        val tipDist = dist(wrist, pts[tip])
        val pipDist = dist(wrist, pts[pip])
        val mcpDist = dist(wrist, pts[mcp])
        return tipDist > pipDist + palmScale * 0.08f && tipDist > mcpDist * 1.15f
    }

    private fun isThumbPointingUp(pts: List<HandLandmarkPoint>, palmScale: Float): Boolean {
        val tip = pts[4]
        val mcp = pts[2]
        val wrist = pts[0]
        val dy = mcp.y - tip.y // positive when pointing upward in image coords
        return dy > palmScale * 0.35f && tip.y < wrist.y - palmScale * 0.3f &&
            abs(tip.x - mcp.x) < dy * 0.9f
    }

    private fun isThumbPointingDown(pts: List<HandLandmarkPoint>, palmScale: Float): Boolean {
        val tip = pts[4]
        val mcp = pts[2]
        val dy = tip.y - mcp.y // positive when pointing downward
        return dy > palmScale * 0.35f && abs(tip.x - mcp.x) < dy * 0.9f
    }

    private fun mapToScreen(normalized: Float, sensitivity: Float): Float {
        return ((normalized - 0.5f) * sensitivity + 0.5f).coerceIn(0f, 1f)
    }

    private fun dist(a: HandLandmarkPoint, b: HandLandmarkPoint): Float {
        return hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()
    }
}

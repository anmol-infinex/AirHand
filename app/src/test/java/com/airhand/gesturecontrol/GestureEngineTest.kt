package com.airhand.gesturecontrol

import com.airhand.gesturecontrol.core.GestureEngine
import com.airhand.gesturecontrol.core.OneEuroFilter
import com.airhand.gesturecontrol.model.AppSettings
import com.airhand.gesturecontrol.model.GestureAction
import com.airhand.gesturecontrol.model.GestureEvent
import com.airhand.gesturecontrol.model.GesturePose
import com.airhand.gesturecontrol.model.HandLandmarkPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureEngineTest {

    /**
     * Helper generating a synthetic 21-keypoint hand positioned at (cx, cy) with configurable
     * finger extensions and pinch state. Coordinates are normalized [0, 1].
     */
    private fun makeHand(
        cx: Float = 0.5f,
        cy: Float = 0.55f,
        indexUp: Boolean = true,
        middleUp: Boolean = false,
        ringUp: Boolean = false,
        pinkyUp: Boolean = false,
        thumbUp: Boolean = false,
        thumbDown: Boolean = false,
        thumbOut: Boolean = false,
        pinch: Boolean = false
    ): List<HandLandmarkPoint> {
        val wrist = HandLandmarkPoint(cx, cy + 0.16f)
        val pts = MutableList(21) { wrist }

        // Thumb (1..4)
        pts[1] = HandLandmarkPoint(cx - 0.04f, cy + 0.11f)
        pts[2] = HandLandmarkPoint(cx - 0.07f, cy + 0.05f)
        when {
            thumbUp -> {
                pts[3] = HandLandmarkPoint(cx - 0.07f, cy - 0.04f)
                pts[4] = HandLandmarkPoint(cx - 0.07f, cy - 0.12f)
            }
            thumbDown -> {
                pts[3] = HandLandmarkPoint(cx - 0.07f, cy + 0.14f)
                pts[4] = HandLandmarkPoint(cx - 0.07f, cy + 0.22f)
            }
            pinch -> {
                pts[3] = HandLandmarkPoint(cx - 0.04f, cy - 0.02f)
                pts[4] = HandLandmarkPoint(cx - 0.03f, cy - 0.10f)
            }
            thumbOut -> {
                pts[3] = HandLandmarkPoint(cx - 0.11f, cy + 0.02f)
                pts[4] = HandLandmarkPoint(cx - 0.16f, cy - 0.02f)
            }
            else -> {
                pts[3] = HandLandmarkPoint(cx - 0.02f, cy + 0.02f)
                pts[4] = HandLandmarkPoint(cx + 0.01f, cy + 0.03f)
            }
        }

        fun setFinger(mcpIdx: Int, x: Float, extended: Boolean) {
            pts[mcpIdx] = HandLandmarkPoint(x, cy)
            if (extended) {
                pts[mcpIdx + 1] = HandLandmarkPoint(x, cy - 0.06f)
                pts[mcpIdx + 2] = HandLandmarkPoint(x, cy - 0.11f)
                pts[mcpIdx + 3] = HandLandmarkPoint(x, cy - 0.16f)
            } else {
                // Curled back toward palm
                pts[mcpIdx + 1] = HandLandmarkPoint(x, cy + 0.03f)
                pts[mcpIdx + 2] = HandLandmarkPoint(x, cy + 0.06f)
                pts[mcpIdx + 3] = HandLandmarkPoint(x, cy + 0.08f)
            }
        }

        setFinger(5, cx - 0.035f, extended = indexUp || pinch)
        if (pinch) {
            // Pull index tip right onto thumb tip
            pts[8] = HandLandmarkPoint(pts[4].x + 0.005f, pts[4].y + 0.005f)
        }
        setFinger(9, cx, extended = middleUp)
        setFinger(13, cx + 0.035f, extended = ringUp)
        setFinger(17, cx + 0.07f, extended = pinkyUp)

        return pts
    }

    @Test
    fun oneEuroFilterSmoothsNoiseAndTracksFastJump() {
        val adaptive = OneEuroFilter(minCutoff = 1.0f)
        val staticLowPass = OneEuroFilter(minCutoff = 1.0f, beta = 0f)

        val first = adaptive.filter(0.50f, 0L)
        val jitter = adaptive.filter(0.52f, 33L)
        staticLowPass.filter(0.50f, 0L)
        staticLowPass.filter(0.52f, 33L)

        // Small jitter should be dampened well below the raw +0.02 step
        assertEquals(0.50f, first, 0.0001f)
        assertTrue("Expected dampened jitter, got $jitter", jitter > 0.50f && jitter < 0.510f)

        val jump1 = adaptive.filter(0.90f, 66L)
        val jump2 = adaptive.filter(0.90f, 99L)
        val static1 = staticLowPass.filter(0.90f, 66L)
        val static2 = staticLowPass.filter(0.90f, 99L)

        // Rapid movement should track significantly faster than a non-adaptive low-pass filter
        assertTrue("Expected jump1 ($jump1) > static1 ($static1)", jump1 > static1 + 0.03f)
        assertTrue("Expected jump2 ($jump2) > static2 ($static2)", jump2 > static2 + 0.06f)
    }

    @Test
    fun quickPinchEmitsTapEvent() {
        val engine = GestureEngine(AppSettings(mirrorCamera = false, dragHoldMs = 260L))
        engine.processFrame(makeHand(indexUp = true, pinch = false), 0L)
        engine.processFrame(makeHand(pinch = true), 50L)
        engine.processFrame(makeHand(pinch = true), 150L)
        val releaseEvents = engine.processFrame(makeHand(indexUp = true, pinch = false), 190L)

        assertTrue(releaseEvents.any { it is GestureEvent.Tap })
        assertFalse(releaseEvents.any { it is GestureEvent.DragEnd })
    }

    @Test
    fun heldPinchAndMoveDragsAndDropsApp() {
        val engine = GestureEngine(AppSettings(mirrorCamera = false, dragHoldMs = 220L))
        engine.processFrame(makeHand(cx = 0.3f, cy = 0.5f, pinch = true), 0L)
        val startEvents = engine.processFrame(makeHand(cx = 0.3f, cy = 0.5f, pinch = true), 260L)
        assertTrue(startEvents.any { it is GestureEvent.DragStart })

        val moveEvents = engine.processFrame(makeHand(cx = 0.7f, cy = 0.4f, pinch = true), 340L)
        assertTrue(moveEvents.any { it is GestureEvent.DragMove })

        val dropEvents = engine.processFrame(makeHand(cx = 0.7f, cy = 0.4f, indexUp = true, pinch = false), 420L)
        assertTrue(dropEvents.any { it is GestureEvent.DragEnd })
    }

    @Test
    fun fastWaveLeftTriggersSwipeLeftAction() {
        val engine = GestureEngine(AppSettings(mirrorCamera = false, swipeVelocityThreshold = 1.0f))
        engine.processFrame(makeHand(cx = 0.75f, cy = 0.5f, indexUp = true), 0L)
        engine.processFrame(makeHand(cx = 0.62f, cy = 0.5f, indexUp = true), 60L)
        val events = engine.processFrame(makeHand(cx = 0.42f, cy = 0.5f, indexUp = true), 120L)

        val triggered = events.filterIsInstance<GestureEvent.TriggerGesture>()
        assertTrue(triggered.any { it.pose == GesturePose.SWIPE_LEFT && it.action == GestureAction.SWIPE_LEFT })
    }

    @Test
    fun fastWaveUpTriggersScrollUpAction() {
        val engine = GestureEngine(AppSettings(mirrorCamera = false, swipeVelocityThreshold = 1.0f))
        engine.processFrame(makeHand(cx = 0.5f, cy = 0.75f, indexUp = true), 0L)
        engine.processFrame(makeHand(cx = 0.5f, cy = 0.62f, indexUp = true), 60L)
        val events = engine.processFrame(makeHand(cx = 0.5f, cy = 0.42f, indexUp = true), 120L)

        val triggered = events.filterIsInstance<GestureEvent.TriggerGesture>()
        assertTrue(triggered.any { it.pose == GesturePose.SWIPE_UP && it.action == GestureAction.SCROLL_UP })
    }

    @Test
    fun victoryHoldTriggersHomeAction() {
        val engine = GestureEngine(AppSettings(mirrorCamera = false, holdDurationMs = 400L))
        val victoryHand = makeHand(indexUp = true, middleUp = true)
        engine.processFrame(victoryHand, 0L)
        val midEvents = engine.processFrame(victoryHand, 200L)
        assertTrue(midEvents.none { it is GestureEvent.TriggerGesture })

        val triggerEvents = engine.processFrame(victoryHand, 450L)
        val triggered = triggerEvents.filterIsInstance<GestureEvent.TriggerGesture>()
        assertTrue(triggered.any { it.pose == GesturePose.VICTORY && it.action == GestureAction.HOME })

        // Same continuous hold must not re-fire
        val repeatEvents = engine.processFrame(victoryHand, 900L)
        assertTrue(repeatEvents.none { it is GestureEvent.TriggerGesture })
    }

    @Test
    fun fistHoldTriggersRecentsAction() {
        val engine = GestureEngine(AppSettings(mirrorCamera = false, holdDurationMs = 400L))
        val fist = makeHand(indexUp = false, middleUp = false, ringUp = false, pinkyUp = false)
        engine.processFrame(fist, 0L)
        val events = engine.processFrame(fist, 450L)

        val triggered = events.filterIsInstance<GestureEvent.TriggerGesture>()
        assertTrue(triggered.any { it.pose == GesturePose.FIST && it.action == GestureAction.RECENTS })
    }

    @Test
    fun handLostDuringDragClosesDragStroke() {
        val engine = GestureEngine(AppSettings(mirrorCamera = false, dragHoldMs = 150L))
        engine.processFrame(makeHand(pinch = true), 0L)
        engine.processFrame(makeHand(pinch = true), 200L)
        val lostEvents = engine.processFrame(null, 260L)

        assertTrue(lostEvents.any { it is GestureEvent.DragEnd })
        assertTrue(lostEvents.any { it is GestureEvent.HandLost })
    }

    @Test
    fun pausedModeBlocksNormalGesturesUntilOpenPalmHold() {
        val engine = GestureEngine(AppSettings(mirrorCamera = false, holdDurationMs = 400L))
        engine.setPaused(true)

        // Pinch while paused must NOT tap
        engine.processFrame(makeHand(pinch = true), 0L)
        val tapAttempt = engine.processFrame(makeHand(indexUp = true, pinch = false), 80L)
        assertTrue(tapAttempt.none { it is GestureEvent.Tap || it is GestureEvent.TriggerGesture })

        // Open palm hold resumes
        val palm = makeHand(indexUp = true, middleUp = true, ringUp = true, pinkyUp = true, thumbOut = true)
        engine.processFrame(palm, 200L)
        val resumeEvents = engine.processFrame(palm, 650L)
        assertTrue(resumeEvents.any {
            it is GestureEvent.TriggerGesture && it.action == GestureAction.TOGGLE_PAUSE
        })
    }
}

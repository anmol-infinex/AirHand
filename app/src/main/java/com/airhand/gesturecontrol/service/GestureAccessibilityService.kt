package com.airhand.gesturecontrol.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.DisplayMetrics
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.airhand.gesturecontrol.model.GestureAction
import com.airhand.gesturecontrol.model.GestureEvent
import com.airhand.gesturecontrol.model.HandLandmarkPoint
import com.airhand.gesturecontrol.model.Point2D

/**
 * System-wide AccessibilityService that translates AirHand gesture events into real
 * phone touches, swipes, continuous long-press app drags, and global navigation actions.
 */
class GestureAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: CursorOverlayView? = null
    private var audioManager: AudioManager? = null

    // Continuous drag stroke chaining (for picking up and moving app icons!)
    private var activeStroke: GestureDescription.StrokeDescription? = null
    private var isStrokeInFlight = false
    private var isDragRequested = false
    private var dragEnding = false
    private var lastDispatchedDragPx = Point2D(0f, 0f)
    private var pendingDragTargetPx: Point2D? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        attachOverlayIfNeeded()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen content is intentionally ignored for privacy.
    }

    override fun onInterrupt() {
        detachOverlay()
    }

    override fun onDestroy() {
        detachOverlay()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun configureOverlay(showCursor: Boolean, showMiniPreview: Boolean) {
        mainHandler.post {
            attachOverlayIfNeeded()
            overlayView?.configure(showCursor, showMiniPreview)
        }
    }

    fun updateLandmarks(landmarks: List<HandLandmarkPoint>?, mirror: Boolean) {
        mainHandler.post {
            overlayView?.updateLandmarks(landmarks, mirror)
        }
    }

    fun handleEvent(
        event: GestureEvent,
        isPaused: Boolean,
        hapticsEnabled: Boolean,
        onTogglePause: () -> Unit
    ) {
        mainHandler.post {
            val (w, h) = getScreenSize()
            when (event) {
                is GestureEvent.CursorMove -> {
                    overlayView?.updateCursor(
                        point = event.point,
                        pose = event.pose,
                        pinching = event.isPinching,
                        progress = event.holdProgress,
                        paused = isPaused
                    )
                }

                is GestureEvent.HandLost -> {
                    overlayView?.clearHand()
                    if (isDragRequested) {
                        finishDragStroke(lastDispatchedDragPx)
                    }
                }

                is GestureEvent.Tap -> {
                    val px = event.point.x * w
                    val py = event.point.y * h
                    dispatchTap(px, py)
                    overlayView?.showToast("Tap")
                    if (hapticsEnabled) vibrate(25L)
                }

                is GestureEvent.DragStart -> {
                    val px = event.point.x * w
                    val py = event.point.y * h
                    beginDragStroke(px, py)
                    overlayView?.showToast("Grab / Drag App")
                    if (hapticsEnabled) vibrate(45L)
                }

                is GestureEvent.DragMove -> {
                    val target = Point2D(event.point.x * w, event.point.y * h)
                    pendingDragTargetPx = target
                    if (!isStrokeInFlight && activeStroke != null && isDragRequested) {
                        dispatchNextDragSegment()
                    }
                }

                is GestureEvent.DragEnd -> {
                    val target = Point2D(event.point.x * w, event.point.y * h)
                    finishDragStroke(target)
                    overlayView?.showToast("Drop")
                    if (hapticsEnabled) vibrate(25L)
                }

                is GestureEvent.TriggerGesture -> {
                    executeAction(event.action, w, h, onTogglePause)
                    overlayView?.showToast(event.action.label)
                    if (hapticsEnabled) vibrate(35L)
                }
            }
        }
    }

    private fun executeAction(
        action: GestureAction,
        screenW: Float,
        screenH: Float,
        onTogglePause: () -> Unit
    ) {
        when (action) {
            GestureAction.NONE -> Unit
            GestureAction.SWIPE_LEFT -> dispatchSwipe(
                screenW * 0.82f, screenH * 0.52f,
                screenW * 0.16f, screenH * 0.52f,
                durationMs = 260L
            )
            GestureAction.SWIPE_RIGHT -> dispatchSwipe(
                screenW * 0.18f, screenH * 0.52f,
                screenW * 0.84f, screenH * 0.52f,
                durationMs = 260L
            )
            GestureAction.SCROLL_UP -> dispatchSwipe(
                screenW * 0.5f, screenH * 0.76f,
                screenW * 0.5f, screenH * 0.22f,
                durationMs = 280L
            )
            GestureAction.SCROLL_DOWN -> dispatchSwipe(
                screenW * 0.5f, screenH * 0.24f,
                screenW * 0.5f, screenH * 0.78f,
                durationMs = 280L
            )
            GestureAction.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            GestureAction.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            GestureAction.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            GestureAction.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            GestureAction.QUICK_SETTINGS -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            GestureAction.LOCK_SCREEN -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }
            GestureAction.SCREENSHOT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            }
            GestureAction.VOLUME_UP -> {
                audioManager?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI
                )
            }
            GestureAction.VOLUME_DOWN -> {
                audioManager?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI
                )
            }
            GestureAction.PLAY_PAUSE -> {
                val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                audioManager?.dispatchMediaKeyEvent(down)
                audioManager?.dispatchMediaKeyEvent(up)
            }
            GestureAction.TOGGLE_PAUSE -> onTogglePause()
        }
    }

    private fun dispatchTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun dispatchSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    /**
     * Begins a real long-press stroke (420ms stationary hold with willContinue = true)
     * so Android launchers pick up an app icon, ready to be dragged continuously.
     */
    private fun beginDragStroke(x: Float, y: Float) {
        isDragRequested = true
        dragEnding = false
        lastDispatchedDragPx = Point2D(x, y)
        pendingDragTargetPx = Point2D(x, y)

        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.5f, y + 0.5f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 420L, true)
        activeStroke = stroke
        isStrokeInFlight = true
        dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            dragCallback,
            mainHandler
        )
    }

    private fun dispatchNextDragSegment() {
        val current = activeStroke ?: return
        val target = pendingDragTargetPx ?: lastDispatchedDragPx
        val path = Path().apply {
            moveTo(lastDispatchedDragPx.x, lastDispatchedDragPx.y)
            lineTo(target.x, target.y)
        }
        val shouldContinue = isDragRequested && !dragEnding
        val next = current.continueStroke(path, 0L, if (shouldContinue) 55L else 60L, shouldContinue)
        lastDispatchedDragPx = target
        activeStroke = if (shouldContinue) next else null
        isStrokeInFlight = true

        dispatchGesture(
            GestureDescription.Builder().addStroke(next).build(),
            dragCallback,
            mainHandler
        )

        if (!shouldContinue) {
            isDragRequested = false
            dragEnding = false
        }
    }

    private fun finishDragStroke(endTarget: Point2D) {
        pendingDragTargetPx = endTarget
        dragEnding = true
        if (!isStrokeInFlight && activeStroke != null) {
            dispatchNextDragSegment()
        } else if (activeStroke == null) {
            isDragRequested = false
            dragEnding = false
        }
    }

    private val dragCallback = object : GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
            isStrokeInFlight = false
            if (activeStroke != null && (isDragRequested || dragEnding)) {
                dispatchNextDragSegment()
            }
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
            isStrokeInFlight = false
            activeStroke = null
            isDragRequested = false
            dragEnding = false
        }
    }

    private fun attachOverlayIfNeeded() {
        if (overlayView != null) return
        val wm = windowManager ?: return
        val view = CursorOverlayView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        runCatching {
            wm.addView(view, params)
            overlayView = view
        }
    }

    private fun detachOverlay() {
        val view = overlayView ?: return
        runCatching { windowManager?.removeView(view) }
        overlayView = null
    }

    private fun getScreenSize(): Pair<Float, Float> {
        val wm = windowManager ?: return 1080f to 2400f
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width().toFloat() to bounds.height().toFloat()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels.toFloat() to dm.heightPixels.toFloat()
        }
    }

    private fun vibrate(durationMs: Long) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    companion object {
        @Volatile
        var instance: GestureAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }
}

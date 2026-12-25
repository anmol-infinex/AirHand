package com.airhand.gesturecontrol.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.airhand.gesturecontrol.model.GesturePose
import com.airhand.gesturecontrol.model.HandConnections
import com.airhand.gesturecontrol.model.HandLandmarkPoint
import com.airhand.gesturecontrol.model.Point2D

/**
 * Full-screen transparent non-touchable overlay that renders:
 * - The floating air-hand cursor ring
 * - Hold/pinch progress arc
 * - Dragging motion trail when moving apps
 * - Compact gesture feedback HUD badge
 * - Optional mini live hand skeleton preview bubble in the corner
 */
class CursorOverlayView(context: Context) : View(context) {

    private var cursorPoint: Point2D? = null
    private var currentPose: GesturePose = GesturePose.NONE
    private var isPinching = false
    private var isPaused = false
    private var holdProgress = 0f
    private var showCursor = true
    private var showMiniPreview = true
    private var latestLandmarks: List<HandLandmarkPoint>? = null
    private var toastText: String? = null
    private var toastExpireMs = 0L

    private val trail = ArrayDeque<Point2D>()

    private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val cursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#8806B6D4")
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#D90E1318")
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#55283440")
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 36f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC10B981")
        strokeWidth = 3.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#06B6D4")
        style = Paint.Style.FILL
    }

    private val trailPath = Path()
    private val arcBounds = RectF()
    private val previewRect = RectF()
    private val badgeRect = RectF()

    fun configure(showCursor: Boolean, showMiniPreview: Boolean) {
        this.showCursor = showCursor
        this.showMiniPreview = showMiniPreview
        invalidate()
    }

    fun updateCursor(
        point: Point2D,
        pose: GesturePose,
        pinching: Boolean,
        progress: Float,
        paused: Boolean
    ) {
        cursorPoint = point
        currentPose = pose
        isPinching = pinching
        holdProgress = progress
        isPaused = paused

        if (pinching && !paused) {
            trail.addLast(point)
            while (trail.size > 16) trail.removeFirst()
        } else if (trail.isNotEmpty()) {
            trail.removeFirst()
        }
        invalidate()
    }

    fun updateLandmarks(landmarks: List<HandLandmarkPoint>?, mirror: Boolean) {
        latestLandmarks = landmarks?.map {
            if (mirror) HandLandmarkPoint(1f - it.x, it.y, it.z) else it
        }
        invalidate()
    }

    fun clearHand() {
        cursorPoint = null
        latestLandmarks = null
        currentPose = GesturePose.NONE
        isPinching = false
        holdProgress = 0f
        trail.clear()
        invalidate()
    }

    fun showToast(message: String) {
        toastText = message
        toastExpireMs = System.currentTimeMillis() + 1400L
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Draw drag motion trail
        if (showCursor && trail.size >= 2) {
            trailPath.reset()
            trail.forEachIndexed { idx, pt ->
                val x = pt.x * w
                val y = pt.y * h
                if (idx == 0) trailPath.moveTo(x, y) else trailPath.lineTo(x, y)
            }
            canvas.drawPath(trailPath, trailPaint)
        }

        // Draw floating cursor
        val cursor = cursorPoint
        if (showCursor && cursor != null) {
            val cx = cursor.x * w
            val cy = cursor.y * h
            val accent = when {
                isPaused -> Color.parseColor("#F59E0B")
                currentPose == GesturePose.PINCH_DRAG -> Color.parseColor("#06B6D4")
                isPinching -> Color.parseColor("#3B82F6")
                else -> Color.parseColor("#10B981")
            }
            val radius = if (isPinching) 24f else 30f

            cursorFillPaint.color = Color.argb(if (isPinching) 120 else 56, Color.red(accent), Color.green(accent), Color.blue(accent))
            cursorStrokePaint.color = accent
            canvas.drawCircle(cx, cy, radius, cursorFillPaint)
            canvas.drawCircle(cx, cy, radius, cursorStrokePaint)

            // Center dot
            cursorFillPaint.color = Color.WHITE
            canvas.drawCircle(cx, cy, 6f, cursorFillPaint)

            // Hold/drag progress ring
            if (holdProgress > 0.02f) {
                val r = radius + 12f
                arcBounds.set(cx - r, cy - r, cx + r, cy + r)
                arcPaint.color = accent
                canvas.drawArc(arcBounds, -90f, holdProgress * 360f, false, arcPaint)
            }
        }

        // Draw mini hand skeleton preview card (top-right corner)
        if (showMiniPreview && latestLandmarks != null) {
            val boxW = 190f
            val boxH = 220f
            val pad = 28f
            previewRect.set(w - boxW - pad, pad + 88f, w - pad, pad + 88f + boxH)
            canvas.drawRoundRect(previewRect, 24f, 24f, badgeBgPaint)
            canvas.drawRoundRect(previewRect, 24f, 24f, badgeStrokePaint)

            val pts = latestLandmarks!!
            val innerPad = 18f
            val iw = boxW - innerPad * 2
            val ih = boxH - innerPad * 2
            HandConnections.BONES.forEach { (a, b) ->
                val p1 = pts[a]
                val p2 = pts[b]
                canvas.drawLine(
                    previewRect.left + innerPad + p1.x * iw,
                    previewRect.top + innerPad + p1.y * ih,
                    previewRect.left + innerPad + p2.x * iw,
                    previewRect.top + innerPad + p2.y * ih,
                    bonePaint
                )
            }
            pts.forEach { p ->
                canvas.drawCircle(
                    previewRect.left + innerPad + p.x * iw,
                    previewRect.top + innerPad + p.y * ih,
                    4.5f,
                    jointPaint
                )
            }
        }

        // Draw action toast badge at top center
        val text = toastText
        if (text != null && System.currentTimeMillis() < toastExpireMs) {
            val textWidth = badgeTextPaint.measureText(text)
            val halfW = (textWidth / 2f) + 42f
            val top = 116f
            badgeRect.set(w / 2f - halfW, top, w / 2f + halfW, top + 76f)
            canvas.drawRoundRect(badgeRect, 38f, 38f, badgeBgPaint)
            canvas.drawRoundRect(badgeRect, 38f, 38f, badgeStrokePaint)
            val baseline = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(text, w / 2f, baseline, badgeTextPaint)
        } else if (text != null) {
            toastText = null
        }
    }
}

package com.airhand.gesturecontrol.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.airhand.gesturecontrol.model.GesturePose
import com.airhand.gesturecontrol.model.HandConnections
import com.airhand.gesturecontrol.model.HandLandmarkPoint
import com.airhand.gesturecontrol.model.Point2D

/**
 * Live hand skeleton preview rendered on Canvas inside MainActivity for calibration.
 */
class HandPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var landmarks: List<HandLandmarkPoint>? = null
    private var cursorPoint: Point2D? = null
    private var currentPose: GesturePose = GesturePose.NONE
    private var holdProgress: Float = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B1015")
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#24303C")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2210B981")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        style = Paint.Style.FILL
    }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#06B6D4")
        style = Paint.Style.FILL
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 34f
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    fun updateFrame(
        rawLandmarks: List<HandLandmarkPoint>?,
        mirror: Boolean,
        cursor: Point2D?,
        pose: GesturePose,
        progress: Float
    ) {
        landmarks = rawLandmarks?.map {
            if (mirror) HandLandmarkPoint(1f - it.x, it.y, it.z) else it
        }
        cursorPoint = cursor
        currentPose = pose
        holdProgress = progress
        invalidate()
    }

    fun clear() {
        landmarks = null
        cursorPoint = null
        currentPose = GesturePose.NONE
        holdProgress = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        rect.set(2f, 2f, w - 2f, h - 2f)
        canvas.drawRoundRect(rect, 32f, 32f, bgPaint)
        canvas.drawRoundRect(rect, 32f, 32f, borderPaint)

        // Comfortable active hand zone guide
        val gx = w * 0.16f
        val gy = h * 0.14f
        rect.set(gx, gy, w - gx, h - gy)
        canvas.drawRoundRect(rect, 22f, 22f, guidePaint)

        val pts = landmarks
        if (pts == null || pts.size < 21) {
            val cy = h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText("Raise your hand in front of camera", w / 2f, cy, textPaint)
            return
        }

        // Draw skeleton bones
        HandConnections.BONES.forEach { (a, b) ->
            canvas.drawLine(
                pts[a].x * w, pts[a].y * h,
                pts[b].x * w, pts[b].y * h,
                bonePaint
            )
        }

        // Draw 21 landmark joints
        val tips = setOf(4, 8, 12, 16, 20)
        pts.forEachIndexed { idx, p ->
            val r = if (idx in tips) 9f else 6f
            canvas.drawCircle(p.x * w, p.y * h, r, if (idx in tips) tipPaint else jointPaint)
        }

        // Draw cursor indicator & hold arc
        cursorPoint?.let { c ->
            val cx = c.x * w
            val cy = c.y * h
            canvas.drawCircle(cx, cy, 18f, cursorPaint)
            if (holdProgress > 0.02f) {
                rect.set(cx - 26f, cy - 26f, cx + 26f, cy + 26f)
                canvas.drawArc(rect, -90f, holdProgress * 360f, false, cursorPaint)
            }
        }
    }
}

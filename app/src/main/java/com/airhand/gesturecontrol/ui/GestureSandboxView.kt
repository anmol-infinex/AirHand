package com.airhand.gesturecontrol.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Interactive practice home-screen grid right inside AirHand so users can test
 * dragging app icons (via touch or AirHand pinch-drag) and swiping pages.
 */
class GestureSandboxView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class AppTile(
        val id: Int,
        val name: String,
        val color: Int,
        val glyph: String,
        var slot: Int
    )

    private val tiles = mutableListOf(
        AppTile(0, "Camera", Color.parseColor("#0EA5E9"), "CAM", 0),
        AppTile(1, "Music", Color.parseColor("#10B981"), "MUS", 1),
        AppTile(2, "Photos", Color.parseColor("#F59E0B"), "PIC", 2),
        AppTile(3, "Notes", Color.parseColor("#14B8A6"), "TXT", 3),
        AppTile(4, "Maps", Color.parseColor("#3B82F6"), "MAP", 4),
        AppTile(5, "Video", Color.parseColor("#F43F5E"), "VID", 5),
        AppTile(6, "Files", Color.parseColor("#6366F1"), "DIR", 6),
        AppTile(7, "Mail", Color.parseColor("#EC4899"), "MSG", 7)
    )

    private var activePage = 0
    private var draggingTile: AppTile? = null
    private var dragX = 0f
    private var dragY = 0f
    private var downX = 0f
    private var downY = 0f
    private var movedBeyondTap = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B1015")
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#24303C")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#151E26")
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 28f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textSize = 26f
        textAlign = Paint.Align.CENTER
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        rect.set(2f, 2f, w - 2f, h - 2f)
        canvas.drawRoundRect(rect, 32f, 32f, bgPaint)
        canvas.drawRoundRect(rect, 32f, 32f, borderPaint)

        // Draw empty slot outlines
        for (slot in 0 until 8) {
            val bounds = slotRect(slot, w, h)
            canvas.drawRoundRect(bounds, 26f, 26f, slotPaint)
        }

        // Draw non-dragged tiles
        tiles.forEach { tile ->
            if (tile !== draggingTile) {
                drawTile(canvas, tile, slotRect(tile.slot, w, h), elevated = false)
            }
        }

        // Draw dragged tile on top
        draggingTile?.let { tile ->
            val iconSize = cellIconSize(w, h)
            val bounds = RectF(
                dragX - iconSize / 2f,
                dragY - iconSize / 2f,
                dragX + iconSize / 2f,
                dragY + iconSize / 2f
            )
            drawTile(canvas, tile, bounds, elevated = true)
        }

        // Page indicator dots
        val dotY = h - 24f
        for (p in 0 until 3) {
            val cx = w / 2f + (p - 1) * 28f
            dotPaint.color = if (p == activePage) Color.parseColor("#10B981") else Color.parseColor("#334155")
            canvas.drawCircle(cx, dotY, if (p == activePage) 8f else 6f, dotPaint)
        }
    }

    private fun drawTile(canvas: Canvas, tile: AppTile, bounds: RectF, elevated: Boolean) {
        iconPaint.color = tile.color
        if (elevated) {
            bounds.inset(-6f, -6f)
        }
        canvas.drawRoundRect(bounds, 26f, 26f, iconPaint)
        val glyphY = bounds.centerY() - (glyphPaint.descent() + glyphPaint.ascent()) / 2f
        canvas.drawText(tile.glyph, bounds.centerX(), glyphY, glyphPaint)
        canvas.drawText(tile.name, bounds.centerX(), bounds.bottom + 30f, labelPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragX = event.x
                dragY = event.y
                movedBeyondTap = false
                draggingTile = tiles.firstOrNull { tile ->
                    slotRect(tile.slot, w, h).contains(event.x, event.y)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                dragX = event.x
                dragY = event.y
                if (abs(event.x - downX) > 16f || abs(event.y - downY) > 16f) {
                    movedBeyondTap = true
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val tile = draggingTile
                if (tile != null) {
                    val targetSlot = nearestSlot(event.x, event.y, w, h)
                    val occupant = tiles.firstOrNull { it.slot == targetSlot && it !== tile }
                    if (occupant != null) {
                        occupant.slot = tile.slot
                    }
                    tile.slot = targetSlot
                } else if (movedBeyondTap) {
                    val dx = event.x - downX
                    if (abs(dx) > w * 0.16f) {
                        activePage = if (dx < 0) (activePage + 1).coerceAtMost(2) else (activePage - 1).coerceAtLeast(0)
                    }
                }
                draggingTile = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun cellIconSize(w: Float, h: Float): Float {
        val colW = (w - 48f) / 4f
        val rowH = (h - 90f) / 2f
        return minOf(colW * 0.68f, rowH * 0.58f)
    }

    private fun slotRect(slot: Int, w: Float, h: Float): RectF {
        val col = slot % 4
        val row = slot / 4
        val padX = 24f
        val padTop = 26f
        val colW = (w - padX * 2f) / 4f
        val rowH = (h - 76f) / 2f
        val size = cellIconSize(w, h)
        val cx = padX + col * colW + colW / 2f
        val cy = padTop + row * rowH + size / 2f + 4f
        return RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
    }

    private fun nearestSlot(x: Float, y: Float, w: Float, h: Float): Int {
        var best = 0
        var bestDist = Float.MAX_VALUE
        for (slot in 0 until 8) {
            val r = slotRect(slot, w, h)
            val dx = x - r.centerX()
            val dy = y - r.centerY()
            val d = dx * dx + dy * dy
            if (d < bestDist) {
                bestDist = d
                best = slot
            }
        }
        return best
    }
}

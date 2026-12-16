package com.realstrike.ar.ui

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View

data class DetectedTarget(
    val headBox: RectF,
    val bodyBox: RectF
)

class HudOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var targets: List<DetectedTarget> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var isScoped: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var hitmarkerUntil: Long = 0L
    private var isHeadshotHit: Boolean = false
    private var recoilSpread: Float = 0f

    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN
        strokeWidth = 5f
        style = Paint.Style.STROKE
    }

    private val hitmarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        strokeWidth = 6f
        style = Paint.Style.STROKE
    }

    private val targetHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 82, 82)
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }

    private val targetBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 255, 193, 7)
        strokeWidth = 2.5f
        style = Paint.Style.STROKE
    }

    private val scopePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }

    fun triggerShootAnimation(headshot: Boolean? = null) {
        recoilSpread = 22f
        if (headshot != null) {
            hitmarkerUntil = System.currentTimeMillis() + 260L
            isHeadshotHit = headshot
        }
        invalidate()
        postDelayed({
            recoilSpread = 0f
            invalidate()
        }, 120)
    }

    fun checkCrosshairHit(): Pair<Boolean, Boolean> {
        val cx = width / 2f
        val cy = height / 2f
        for (t in targets) {
            if (t.headBox.contains(cx, cy)) return true to true
            if (t.bodyBox.contains(cx, cy)) return true to false
        }
        return false to false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f

        for (t in targets) {
            canvas.drawRect(t.headBox, targetHeadPaint)
            canvas.drawRect(t.bodyBox, targetBodyPaint)
        }

        if (isScoped) {
            val radius = (height * 0.42f)
            val path = Path().apply {
                addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                addCircle(cx, cy, radius, Path.Direction.CCW)
            }
            canvas.drawPath(path, scopePaint)
            canvas.drawLine(cx - radius, cy, cx + radius, cy, crosshairPaint)
            canvas.drawLine(cx, cy - radius, cx, cy + radius, crosshairPaint)
            return
        }

        val gap = 14f + recoilSpread
        val len = 22f
        canvas.drawLine(cx - gap - len, cy, cx - gap, cy, crosshairPaint)
        canvas.drawLine(cx + gap, cy, cx + gap + len, cy, crosshairPaint)
        canvas.drawLine(cx, cy - gap - len, cx, cy - gap, crosshairPaint)
        canvas.drawLine(cx, cy + gap, cx, cy + gap + len, crosshairPaint)

        if (System.currentTimeMillis() < hitmarkerUntil) {
            hitmarkerPaint.color = if (isHeadshotHit) Color.RED else Color.WHITE
            val d = 18f
            val inner = 7f
            canvas.drawLine(cx - d, cy - d, cx - inner, cy - inner, hitmarkerPaint)
            canvas.drawLine(cx + d, cy - d, cx + inner, cy - inner, hitmarkerPaint)
            canvas.drawLine(cx - d, cy + d, cx - inner, cy + inner, hitmarkerPaint)
            canvas.drawLine(cx + d, cy + d, cx + inner, cy + inner, hitmarkerPaint)
        }
    }
}

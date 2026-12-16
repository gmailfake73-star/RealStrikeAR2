package com.realstrike.ar.ui

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.sin

data class DetectedTarget(
    val headBox: RectF,
    val bodyBox: RectF,
    val recognizedLabel: String? = null
)

data class ShellCasing(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var rot: Float,
    var life: Float = 1f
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

    var crosshairStyle: Int = 0 // 0=Cyan Thick, 1=Yellow Thin, 2=Green Circle+Cross
    var weaponBitmap: Bitmap? = null

    var aimX: Float = -1f
    var aimY: Float = -1f

    private var hitmarkerUntil: Long = 0L
    private var isHeadshotHit: Boolean = false
    private var recoilAmount: Float = 0f
    private var muzzleUntil: Long = 0L

    private var reloadStartMs: Long = 0L
    private var reloadDurationMs: Long = 0L
    private val shells = mutableListOf<ShellCasing>()

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val hitmarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        strokeWidth = 6f
        style = Paint.Style.STROKE
    }

    private val targetHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 68, 68)
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }

    private val targetBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 0, 229, 255)
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }

    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 0, 0, 0)
        style = Paint.Style.FILL
    }

    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN
        textSize = 30f
        typeface = Typeface.DEFAULT_BOLD
    }

    private val scopePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }

    private val shellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 200, 40)
        style = Paint.Style.FILL
    }

    private val muzzlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 255, 190, 40)
        style = Paint.Style.FILL
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
            aimX = event.x.coerceIn(40f, width - 40f)
            aimY = event.y.coerceIn(40f, height - 40f)
            invalidate()
            return true
        }
        return super.onTouchEvent(event)
    }

    fun resetAimToCenter() {
        aimX = width / 2f
        aimY = height / 2f
        invalidate()
    }

    fun triggerShootAnimation(headshot: Boolean? = null) {
        recoilAmount = 26f
        muzzleUntil = System.currentTimeMillis() + 80L
        if (headshot != null) {
            hitmarkerUntil = System.currentTimeMillis() + 260L
            isHeadshotHit = headshot
        }
        // Spawn ejecting brass shell casing
        shells.add(ShellCasing(x = width * 0.68f, y = height * 0.72f, vx = 14f, vy = -16f, rot = 0f))
        invalidate()
    }

    fun startReloadAnimation(durationMs: Long) {
        reloadStartMs = System.currentTimeMillis()
        reloadDurationMs = durationMs
        invalidate()
    }

    fun checkCrosshairHit(): Triple<Boolean, Boolean, String?> {
        val cx = if (aimX < 0) width / 2f else aimX
        val cy = if (aimY < 0) height / 2f else aimY
        for (t in targets) {
            if (t.headBox.contains(cx, cy)) return Triple(true, true, t.recognizedLabel)
            if (t.bodyBox.contains(cx, cy)) return Triple(true, false, t.recognizedLabel)
        }
        return Triple(false, false, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.currentTimeMillis()
        if (aimX < 0) aimX = width / 2f
        if (aimY < 0) aimY = height / 2f
        val cx = aimX
        val cy = aimY

        // 1. Draw Pose Detection Full-Body Hitboxes & Recognized Names
        for (t in targets) {
            canvas.drawRect(t.headBox, targetHeadPaint)
            canvas.drawRect(t.bodyBox, targetBodyPaint)
            t.recognizedLabel?.let { lbl ->
                val tw = labelTextPaint.measureText(lbl)
                val bx = t.bodyBox.centerX() - tw / 2f - 10f
                val by = t.headBox.top - 42f
                canvas.drawRect(bx, by, bx + tw + 20f, by + 36f, labelBgPaint)
                canvas.drawText(lbl, bx + 10f, by + 27f, labelTextPaint)
            }
        }

        // 2. Sniper Scope
        if (isScoped) {
            val radius = (height * 0.42f)
            val path = Path().apply {
                addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                addCircle(cx, cy, radius, Path.Direction.CCW)
            }
            canvas.drawPath(path, scopePaint)
            crossPaint.color = Color.GREEN
            crossPaint.strokeWidth = 3f
            canvas.drawLine(cx - radius, cy, cx + radius, cy, crossPaint)
            canvas.drawLine(cx, cy - radius, cx, cy + radius, crossPaint)
            return
        }

        // 3. First-Person Weapon Viewmodel with Idle Sway, Recoil Kick & Reload Dip
        weaponBitmap?.let { bmp ->
            val swayY = (sin(now * 0.003) * 6f).toFloat()
            val kick = recoilAmount
            var reloadOffsetY = 0f
            var reloadRot = 0f
            if (reloadDurationMs > 0 && now - reloadStartMs < reloadDurationMs) {
                val p = (now - reloadStartMs).toFloat() / reloadDurationMs.toFloat()
                val dip = sin(p * Math.PI).toFloat()
                reloadOffsetY = dip * (height * 0.28f)
                reloadRot = -dip * 28f
            }

            val targetW = width * 0.38f
            val scale = targetW / bmp.width.toFloat()
            val targetH = bmp.height * scale

            val drawX = width - targetW * 0.92f + kick * 0.4f
            val drawY = height - targetH * 0.92f + swayY + kick + reloadOffsetY

            // Muzzle flash behind barrel tip
            if (now < muzzleUntil) {
                canvas.drawCircle(drawX + targetW * 0.15f, drawY + targetH * 0.22f, 34f, muzzlePaint)
            }

            canvas.save()
            canvas.rotate(reloadRot - recoilAmount * 0.25f, drawX + targetW * 0.6f, drawY + targetH * 0.8f)
            val dest = RectF(drawX, drawY, drawX + targetW, drawY + targetH)
            canvas.drawBitmap(bmp, null, dest, null)
            canvas.restore()
        }

        // 4. Flying Brass Shell Casings
        val iter = shells.iterator()
        while (iter.hasNext()) {
            val s = iter.next()
            s.x += s.vx
            s.y += s.vy
            s.vy += 1.6f
            s.rot += 18f
            s.life -= 0.04f
            if (s.life <= 0f || s.y > height) {
                iter.remove()
            } else {
                canvas.save()
                canvas.rotate(s.rot, s.x, s.y)
                canvas.drawRect(s.x - 10f, s.y - 4f, s.x + 10f, s.y + 4f, shellPaint)
                canvas.restore()
            }
        }

        // 5. Outlined Crosshair (3 Selectable Styles from User Reference)
        val gap = 14f + recoilAmount * 0.6f
        val len = 24f
        when (crosshairStyle) {
            1 -> { // Yellow Thin
                drawOutlinedCross(canvas, cx, cy, gap, len + 6f, 5f, Color.YELLOW, false)
            }
            2 -> { // Green Circle + Cross
                drawOutlinedCross(canvas, cx, cy, gap, len, 7f, Color.rgb(0, 230, 118), true)
            }
            else -> { // Cyan Thick
                drawOutlinedCross(canvas, cx, cy, gap, len, 10f, Color.rgb(0, 229, 255), false)
            }
        }

        // 6. Hitmarker
        if (now < hitmarkerUntil) {
            hitmarkerPaint.color = if (isHeadshotHit) Color.RED else Color.WHITE
            val d = 20f
            val inner = 8f
            canvas.drawLine(cx - d, cy - d, cx - inner, cy - inner, hitmarkerPaint)
            canvas.drawLine(cx + d, cy - d, cx + inner, cy - inner, hitmarkerPaint)
            canvas.drawLine(cx - d, cy + d, cx - inner, cy + inner, hitmarkerPaint)
            canvas.drawLine(cx + d, cy + d, cx + inner, cy + inner, hitmarkerPaint)
        }

        if (recoilAmount > 0f) recoilAmount = (recoilAmount - 2.2f).coerceAtLeast(0f)
        postInvalidateOnAnimation()
    }

    private fun drawOutlinedCross(
        canvas: Canvas, cx: Float, cy: Float,
        gap: Float, len: Float, strokeW: Float, color: Int, withCircle: Boolean
    ) {
        outlinePaint.strokeWidth = strokeW + 4f
        crossPaint.strokeWidth = strokeW
        crossPaint.color = color

        if (withCircle) {
            val r = gap + len * 0.55f
            canvas.drawCircle(cx, cy, r, outlinePaint)
            canvas.drawCircle(cx, cy, r, crossPaint)
        }

        val lines = arrayOf(
            floatArrayOf(cx - gap - len, cy, cx - gap, cy),
            floatArrayOf(cx + gap, cy, cx + gap + len, cy),
            floatArrayOf(cx, cy - gap - len, cx, cy - gap),
            floatArrayOf(cx, cy + gap, cx, cy + gap + len)
        )
        for (l in lines) {
            canvas.drawLine(l[0], l[1], l[2], l[3], outlinePaint)
            canvas.drawLine(l[0], l[1], l[2], l[3], crossPaint)
        }
    }
}

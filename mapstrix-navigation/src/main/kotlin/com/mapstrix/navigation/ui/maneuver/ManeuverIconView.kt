package com.mapstrix.navigation.ui.maneuver

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.mapstrix.api.directions.v5.models.BannerText
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the turn arrow for a banner (Mapstrix's own vector drawing): straight, slight/normal/sharp turns,
 * U-turns, roundabouts with the exit angle, merges and forks, and arrival. Mirrored for left-hand roads where it matters.
 */
class ManeuverIconView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private var type: String? = null
    private var modifier: String? = null
    private var degrees: Double? = null
    private var drivingSide: String = "left"

    var color: Int = Color.WHITE
        set(value) { field = value; stroke.color = value; fill.color = value; invalidate() }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }

    fun setManeuver(text: BannerText?) =
        setManeuver(text?.type(), text?.modifier(), text?.degrees(), text?.drivingSide() ?: "left")

    /** Set the maneuver directly: [type] and [modifier] as in Directions banners. */
    @JvmOverloads
    fun setManeuver(type: String?, modifier: String?, degrees: Double? = null, drivingSide: String = "left") {
        this.type = type
        this.modifier = modifier
        this.degrees = degrees
        this.drivingSide = drivingSide
        contentDescription = listOfNotNull(type, modifier).joinToString(" ")
        invalidate()
    }

    /** The arrow as an image of [size] pixels, for places that can't show a view, such as car screens and notifications. */
    fun toBitmap(size: Int): android.graphics.Bitmap {
        val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        measure(spec, spec)
        layout(0, 0, size, size)
        return android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
    }

    /** Direction of travel after the maneuver, in degrees: 0 ahead, positive to the right. */
    private fun angleFor(modifier: String?): Double = when (modifier) {
        "uturn" -> 180.0
        "sharp right" -> 135.0
        "right" -> 90.0
        "slight right" -> 40.0
        "sharp left" -> -135.0
        "left" -> -90.0
        "slight left" -> -40.0
        else -> 0.0
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0) return
        canvas.save()
        canvas.translate((width - s) / 2, (height - s) / 2)
        stroke.strokeWidth = s * 0.1f
        when {
            type == "arrive" -> drawArrive(canvas, s)
            type in setOf("roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary") -> drawRoundabout(canvas, s)
            modifier == "uturn" -> drawUturn(canvas, s)
            else -> drawTurn(canvas, s, angleFor(modifier))
        }
        canvas.restore()
    }

    private fun drawTurn(c: Canvas, s: Float, angle: Double) {
        val jx = s * 0.5f
        val jy = s * 0.55f
        val rad = Math.toRadians(angle)
        val len = s * 0.32f
        val ex = jx + (sin(rad) * len).toFloat()
        val ey = jy - (cos(rad) * len).toFloat()
        val path = Path().apply { moveTo(jx, s * 0.92f); lineTo(jx, jy); lineTo(ex, ey) }
        c.drawPath(path, stroke)
        arrowHead(c, ex, ey, angle, s)
    }

    private fun drawUturn(c: Canvas, s: Float) {
        // Turn towards the centre of the road: right in the UK (left-hand traffic), left elsewhere.
        val dir = if (drivingSide == "left") 1f else -1f
        val x1 = s * (0.5f - 0.14f * dir)
        val x2 = s * (0.5f + 0.14f * dir)
        val top = s * 0.25f
        val r = s * 0.14f
        val path = Path().apply {
            moveTo(x1, s * 0.9f)
            lineTo(x1, top + r)
            arcTo(RectF(minOf(x1, x2), top, maxOf(x1, x2), top + 2 * r), 180f, 180f * dir, false)
            lineTo(x2, s * 0.62f)
        }
        c.drawPath(path, stroke)
        arrowHead(c, x2, s * 0.66f, 180.0, s)
    }

    private fun drawRoundabout(c: Canvas, s: Float) {
        val cx = s * 0.5f
        val cy = s * 0.5f
        val r = s * 0.17f
        // The whole island faintly, then the path driven around it in full strength.
        val faint = Paint(stroke).apply { alpha = 90 }
        c.drawCircle(cx, cy, r, faint)
        // UK roundabouts run clockwise (seen from above); `degrees` is how far round the exit is.
        val clockwise = drivingSide == "left"
        val turned = (degrees ?: (180 + angleFor(modifier))).toFloat().coerceIn(10f, 350f)
        // Canvas angles: 0 = east, 90 = south, and positive sweeps run clockwise on screen.
        // Entry is at the bottom; clockwise traffic goes bottom -> left -> top -> right.
        val sweep = if (clockwise) turned else -turned
        val path = Path().apply {
            moveTo(cx, s * 0.94f)
            lineTo(cx, cy + r)
            arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 90f, sweep, false)
        }
        // Exit: from the circle outwards, along the radius at the exit angle.
        val exitCanvas = Math.toRadians((90f + sweep).toDouble())
        val bx = cx + (cos(exitCanvas) * r).toFloat()
        val by = cy + (sin(exitCanvas) * r).toFloat()
        val ex = cx + (cos(exitCanvas) * r * 1.75f).toFloat()
        val ey = cy + (sin(exitCanvas) * r * 1.75f).toFloat()
        path.lineTo(ex, ey)
        c.drawPath(path, stroke)
        // Arrow heading: canvas angle -> compass-style angle used by arrowHead (0 = up, clockwise).
        val heading = Math.toDegrees(kotlin.math.atan2((ex - bx).toDouble(), -(ey - by).toDouble()))
        arrowHead(c, ex, ey, heading, s)
    }

    private fun drawArrive(c: Canvas, s: Float) {
        val cx = s * 0.5f
        val cy = s * 0.4f
        val r = s * 0.2f
        val point = Path().apply {
            moveTo(cx - r * 0.85f, cy + r * 0.5f)
            lineTo(cx, s * 0.9f)
            lineTo(cx + r * 0.85f, cy + r * 0.5f)
            close()
        }
        // Punch a dot in the head so it reads as a pin, not a cone.
        val hole = Paint(fill).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
        val layer = c.saveLayer(0f, 0f, s, s, null)
        c.drawCircle(cx, cy, r, fill)
        c.drawPath(point, fill)
        c.drawCircle(cx, cy, r * 0.38f, hole)
        c.restoreToCount(layer)
    }

    private fun arrowHead(c: Canvas, x: Float, y: Float, angle: Double, s: Float) {
        val size = s * 0.2f
        val rad = Math.toRadians(angle)
        val dx = sin(rad).toFloat()
        val dy = -cos(rad).toFloat()
        // Tip sits ahead of the line end so the round cap doesn't poke out.
        val tipX = x + dx * size * 0.6f
        val tipY = y + dy * size * 0.6f
        val path = Path().apply {
            moveTo(tipX, tipY)
            lineTo(tipX - dx * size - dy * size * 0.7f, tipY - dy * size + dx * size * 0.7f)
            lineTo(tipX - dx * size + dy * size * 0.7f, tipY - dy * size - dx * size * 0.7f)
            close()
        }
        c.drawPath(path, fill)
    }
}

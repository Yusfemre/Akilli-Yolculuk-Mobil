package com.bluetech.smartcharge.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class NeonCircularGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var progressPercent: Float = 96f
    private var centerValueText: String = "%96"
    private var labelText: String = "DİKKAT SKORU"
    private var subCaptionText: String = ""
    private var compactMode: Boolean = false

    private val arcRect = RectF()
    private val density = resources.displayMetrics.density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#1D2E52")
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#3800A8E8")
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.parseColor("#336981AB")
    }

    private val tipDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val valueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#F4F8FF")
        isFakeBoldText = true
    }

    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#00A8E8")
        isFakeBoldText = true
    }

    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#9BB0D3")
    }

    fun setGaugeData(
        percent: Int,
        valueText: String = "%$percent",
        label: String,
        subCaption: String = "",
        isCompact: Boolean = false
    ) {
        progressPercent = percent.coerceIn(0, 100).toFloat()
        centerValueText = valueText
        labelText = label
        subCaptionText = subCaption
        compactMode = isCompact
        invalidate()
    }

    private fun applyFittedTextSize(
        paint: Paint,
        text: String,
        preferredPx: Float,
        minPx: Float,
        maxWidthPx: Float
    ) {
        paint.textSize = preferredPx
        if (text.isBlank() || maxWidthPx <= 0f) return
        val measured = paint.measureText(text)
        if (measured > maxWidthPx) {
            val scaled = preferredPx * (maxWidthPx / measured)
            paint.textSize = max(minPx, scaled)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            progressPaint.shader = LinearGradient(
                0f,
                h.toFloat(),
                w.toFloat(),
                0f,
                intArrayOf(
                    Color.parseColor("#00A8E8"),
                    Color.parseColor("#00D4B2"),
                    Color.parseColor("#00E676")
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return

        val cx = width / 2f
        val cy = height / 2f
        val strokeW = if (compactMode) 7.5f * density else 11.5f * density
        val padding = strokeW * 1.35f
        val radius = (size / 2f) - padding

        trackPaint.strokeWidth = strokeW
        progressPaint.strokeWidth = strokeW
        glowPaint.strokeWidth = strokeW * 1.8f

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        val startAngle = 140f
        val maxSweep = 260f
        val activeSweep = (progressPercent / 100f) * maxSweep

        if (!compactMode) {
            val outerR = radius + strokeW * 0.95f
            val innerR = radius + strokeW * 0.62f
            for (i in 0..20) {
                val deg = startAngle + (maxSweep / 20f) * i
                val rad = Math.toRadians(deg.toDouble())
                val x1 = cx + (innerR * cos(rad)).toFloat()
                val y1 = cy + (innerR * sin(rad)).toFloat()
                val x2 = cx + (outerR * cos(rad)).toFloat()
                val y2 = cy + (outerR * sin(rad)).toFloat()
                canvas.drawLine(x1, y1, x2, y2, tickPaint)
            }
        }

        canvas.drawArc(arcRect, startAngle, maxSweep, false, trackPaint)
        if (activeSweep > 1f) {
            canvas.drawArc(arcRect, startAngle, activeSweep, false, glowPaint)
            canvas.drawArc(arcRect, startAngle, activeSweep, false, progressPaint)

            val tipRad = Math.toRadians((startAngle + activeSweep).toDouble())
            val tipX = cx + (radius * cos(tipRad)).toFloat()
            val tipY = cy + (radius * sin(tipRad)).toFloat()
            canvas.drawCircle(tipX, tipY, strokeW * 0.34f, tipDotPaint)
        }

        val safeInnerR = (radius - strokeW * 1.05f).coerceAtLeast(20f)

        if (compactMode) {
            applyFittedTextSize(valueTextPaint, centerValueText, 17f * density, 11f * density, safeInnerR * 1.6f)
            applyFittedTextSize(labelTextPaint, labelText, 8.5f * density, 6.5f * density, safeInnerR * 1.5f)
            canvas.drawText(centerValueText, cx, cy + 3.5f * density, valueTextPaint)
            canvas.drawText(labelText, cx, cy + 16.5f * density, labelTextPaint)
        } else {
            val labelOffsetY = 21f * density
            val subOffsetY = 27f * density

            val labelChordHalf = sqrt((safeInnerR * safeInnerR - labelOffsetY * labelOffsetY).coerceAtLeast(100f))
            val subChordHalf = sqrt((safeInnerR * safeInnerR - subOffsetY * subOffsetY).coerceAtLeast(100f))
            val margin = 10f * density

            applyFittedTextSize(
                paint = labelTextPaint,
                text = labelText,
                preferredPx = 10f * density,
                minPx = 7.5f * density,
                maxWidthPx = (labelChordHalf * 2f) - margin
            )
            applyFittedTextSize(
                paint = valueTextPaint,
                text = centerValueText,
                preferredPx = 31f * density,
                minPx = 22f * density,
                maxWidthPx = (safeInnerR * 2f) - margin
            )
            canvas.drawText(labelText, cx, cy - labelOffsetY, labelTextPaint)
            canvas.drawText(centerValueText, cx, cy + 9f * density, valueTextPaint)

            if (subCaptionText.isNotBlank()) {
                applyFittedTextSize(
                    paint = subTextPaint,
                    text = subCaptionText,
                    preferredPx = 10f * density,
                    minPx = 7.5f * density,
                    maxWidthPx = (subChordHalf * 2f) - margin
                )
                canvas.drawText(subCaptionText, cx, cy + subOffsetY, subTextPaint)
            }
        }
    }
}

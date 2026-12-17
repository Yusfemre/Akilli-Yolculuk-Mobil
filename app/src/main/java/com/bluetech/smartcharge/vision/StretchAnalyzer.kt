package com.bluetech.smartcharge.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.bluetech.smartcharge.network.AnalyzeResponse
import com.bluetech.smartcharge.network.VisionMetrics
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class StretchAnalyzer {

    private var landmarker: PoseLandmarker? = null
    private var repCount: Int = 0
    private var armState: String = "DOWN"

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(215, 8, 16, 30)
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 20f
        isFakeBoldText = true
    }

    private val targetTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 16f
        isFakeBoldText = true
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }

    private val guideLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val jointOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }

    private val jointInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private fun getOrCreateLandmarker(context: Context): PoseLandmarker? {
        landmarker?.let { return it }
        val buffer = ModelAssetManager.loadPoseModelBuffer(context) ?: return null
        val baseOptions = BaseOptions.builder()
            .setModelAssetBuffer(buffer)
            .build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(1)
            .build()
        return PoseLandmarker.createFromOptions(context, options).also {
            landmarker = it
        }
    }

    fun analyze(context: Context, frame: Bitmap, resetCounter: Boolean): LocalVisionResult {
        if (resetCounter) {
            repCount = 0
            armState = "DOWN"
        }

        val detector = getOrCreateLandmarker(context)
        val canvas = Canvas(frame)
        if (detector == null) {
            drawBadge(canvas, "Poz Modeli Indiriliyor...", 18f, 44f, Color.rgb(0, 168, 232))
            return LocalVisionResult(
                response = AnalyzeResponse(
                    mode = "STRETCH",
                    status = "IN_PROGRESS",
                    metrics = VisionMetrics(angle = 0.0, repCount = repCount),
                    message = "Esneme koçu modeli hazırlanıyor..."
                ),
                annotatedBitmap = frame
            )
        }

        val mpImage = BitmapImageBuilder(frame).build()
        val result = detector.detect(mpImage)
        val poses = result.landmarks()

        if (poses.isEmpty()) {
            drawBadge(canvas, "Ust Govdeniz Gorunecek Sekilde Geri Cekilin", 18f, 44f, Color.rgb(255, 179, 0))
            return LocalVisionResult(
                response = AnalyzeResponse(
                    mode = "STRETCH",
                    status = "IN_PROGRESS",
                    metrics = VisionMetrics(angle = 0.0, repCount = repCount),
                    message = "Üst gövdeniz görünecek şekilde konumlanın"
                ),
                annotatedBitmap = frame
            )
        }

        val lm = poses[0]
        val visible = REQUIRED_LANDMARKS.all { idx ->
            lm[idx].visibility().orElse(0f) > 0.45f
        }

        if (!visible) {
            drawBadge(canvas, "Iki Kolunuz Kadraja Girecek Sekilde Durun", 18f, 44f, Color.rgb(255, 179, 0))
            return LocalVisionResult(
                response = AnalyzeResponse(
                    mode = "STRETCH",
                    status = "IN_PROGRESS",
                    metrics = VisionMetrics(angle = 0.0, repCount = repCount),
                    message = "İki kolunuz da ekranda görünecek şekilde durun"
                ),
                annotatedBitmap = frame
            )
        }

        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val pts = lm.map { Pair(it.x() * w, it.y() * h) }

        val leftRef = Pair(pts[11].first, pts[11].second + 100f)
        val rightRef = Pair(pts[12].first, pts[12].second + 100f)
        val leftAngle = computeThreePointAngle(leftRef, pts[11], pts[15])
        val rightAngle = computeThreePointAngle(rightRef, pts[12], pts[16])
        val avgAngle = (((leftAngle + rightAngle) / 2.0) * 10.0).roundToInt() / 10.0

        val shoulderY = (pts[11].second + pts[12].second) / 2f
        val targetY = max(25f, shoulderY - (h * 0.10f))

        val armsUp = avgAngle >= UP_THRESHOLD_DEG && pts[15].second < targetY && pts[16].second < targetY
        val armsDown = avgAngle < DOWN_THRESHOLD_DEG ||
            (pts[15].second > shoulderY + 20f && pts[16].second > shoulderY + 20f)

        if (armsDown) {
            armState = "DOWN"
        } else if (armsUp && armState == "DOWN") {
            armState = "UP"
            repCount = min(TARGET_REPS, repCount + 1)
        }

        val completed = repCount >= TARGET_REPS
        val status = if (completed) "COMPLETED" else "IN_PROGRESS"

        val message: String
        val instruction: String
        val color: Int

        if (completed) {
            message = "Tebrikler! 5/5 Egzersiz Tamamlandı"
            instruction = "TAMAMLANDI! +2.0 kWh KAZANDINIZ"
            color = Color.rgb(0, 230, 118)
        } else if (armState == "DOWN") {
            message = String.format(Locale.US, "↑ İki kolunuzu çizginin üstüne kaldırın (%.0f° / 140°)", avgAngle)
            instruction = String.format(Locale.US, "YUKARI KALDIRIN (%.0f/140 deg)", avgAngle)
            color = Color.rgb(0, 168, 232)
        } else {
            message = "✓ Harika! Şimdi kollarınızı tekrar aşağı indirin ↓"
            instruction = "HARIKA! SIMDI KOLLARI INDIRIN"
            color = Color.rgb(0, 230, 118)
        }

        val guideColor = if (armState == "UP") Color.rgb(0, 230, 118) else Color.rgb(0, 168, 232)
        guideLinePaint.color = guideColor
        targetTextPaint.color = guideColor
        canvas.drawLine(24f, targetY, w - 24f, targetY, guideLinePaint)
        canvas.drawText("HEDEF YUKSEKLIK CIZGISI", 28f, max(20f, targetY - 8f), targetTextPaint)

        linePaint.color = color
        for ((a, b, c) in ARM_CHAINS) {
            canvas.drawLine(pts[a].first, pts[a].second, pts[b].first, pts[b].second, linePaint)
            canvas.drawLine(pts[b].first, pts[b].second, pts[c].first, pts[c].second, linePaint)
            for (idx in intArrayOf(a, b, c)) {
                canvas.drawCircle(pts[idx].first, pts[idx].second, 6.5f, jointOuterPaint)
                canvas.drawCircle(pts[idx].first, pts[idx].second, 4.2f, jointInnerPaint)
            }
        }

        drawBadge(canvas, instruction, 18f, 44f, color)

        return LocalVisionResult(
            response = AnalyzeResponse(
                mode = "STRETCH",
                status = status,
                metrics = VisionMetrics(angle = avgAngle, repCount = repCount),
                message = message
            ),
            annotatedBitmap = frame
        )
    }

    private fun computeThreePointAngle(
        a: Pair<Float, Float>,
        b: Pair<Float, Float>,
        c: Pair<Float, Float>
    ): Double {
        val rad = atan2((c.second - b.second).toDouble(), (c.first - b.first).toDouble()) -
            atan2((a.second - b.second).toDouble(), (a.first - b.first).toDouble())
        var deg = abs(Math.toDegrees(rad))
        if (deg > 180.0) {
            deg = 360.0 - deg
        }
        return deg
    }

    private fun drawBadge(canvas: Canvas, text: String, x: Float, y: Float, color: Int) {
        val textWidth = textPaint.measureText(text)
        val rect = RectF(x - 10f, y - 24f, x + textWidth + 12f, y + 10f)
        canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
        borderPaint.color = color
        canvas.drawRoundRect(rect, 8f, 8f, borderPaint)
        textPaint.color = color
        canvas.drawText(text, x, y, textPaint)
    }

    companion object {
        private const val TARGET_REPS = 5
        private const val DOWN_THRESHOLD_DEG = 65.0
        private const val UP_THRESHOLD_DEG = 140.0
        private val REQUIRED_LANDMARKS = intArrayOf(11, 12, 13, 14, 15, 16)
        private val ARM_CHAINS = listOf(
            Triple(11, 13, 15),
            Triple(12, 14, 16)
        )
    }
}

package com.bluetech.smartcharge.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import com.bluetech.smartcharge.network.AnalyzeResponse
import com.bluetech.smartcharge.network.VisionMetrics
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

class FatigueAnalyzer {

    private var landmarker: FaceLandmarker? = null
    private var eyeClosedStartMs: Long? = null
    private var mouthOpenStartMs: Long? = null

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

    private val pointOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }

    private val pointInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private fun getOrCreateLandmarker(context: Context): FaceLandmarker? {
        landmarker?.let { return it }
        val buffer = ModelAssetManager.loadFaceModelBuffer(context) ?: return null
        val baseOptions = BaseOptions.builder()
            .setModelAssetBuffer(buffer)
            .build()
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(1)
            .build()
        return FaceLandmarker.createFromOptions(context, options).also {
            landmarker = it
        }
    }

    fun analyze(context: Context, frame: Bitmap, resetCounter: Boolean): LocalVisionResult {
        if (resetCounter) {
            eyeClosedStartMs = null
            mouthOpenStartMs = null
        }

        val detector = getOrCreateLandmarker(context)
        val canvas = Canvas(frame)
        if (detector == null) {
            drawBadge(canvas, "AI Yuz Modeli Indiriliyor...", 18f, 44f, Color.rgb(0, 180, 255))
            return LocalVisionResult(
                response = AnalyzeResponse(
                    mode = "DRIVING",
                    status = "SAFE",
                    metrics = VisionMetrics(),
                    message = "AI yüz modeli hazırlanıyor..."
                ),
                annotatedBitmap = frame
            )
        }

        val mpImage = BitmapImageBuilder(frame).build()
        val result = detector.detect(mpImage)
        val faces = result.faceLandmarks()

        if (faces.isEmpty()) {
            eyeClosedStartMs = null
            mouthOpenStartMs = null
            drawBadge(canvas, "Yuz Algilanamadi - Kameraya Bakin", 18f, 44f, Color.rgb(0, 180, 255))
            return LocalVisionResult(
                response = AnalyzeResponse(
                    mode = "DRIVING",
                    status = "SAFE",
                    metrics = VisionMetrics(),
                    message = "Yüz algılanamadı, kameraya bakın"
                ),
                annotatedBitmap = frame
            )
        }

        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val pts = faces[0].map { Pair(it.x() * w, it.y() * h) }

        val leftEar = computeAspectRatio(pts, LEFT_EYE)
        val rightEar = computeAspectRatio(pts, RIGHT_EYE)
        val ear = (((leftEar + rightEar) / 2.0) * 100.0).roundToInt() / 100.0
        val mar = (computeAspectRatio(pts, MOUTH) * 100.0).roundToInt() / 100.0

        val now = SystemClock.elapsedRealtime()

        val eyeDurationSec = if (ear < EAR_THRESHOLD) {
            val start = eyeClosedStartMs ?: now.also { eyeClosedStartMs = it }
            (now - start) / 1000.0
        } else {
            eyeClosedStartMs = null
            0.0
        }

        val mouthDurationSec = if (mar > MAR_THRESHOLD) {
            val start = mouthOpenStartMs ?: now.also { mouthOpenStartMs = it }
            (now - start) / 1000.0
        } else {
            mouthOpenStartMs = null
            0.0
        }

        val isFatigued = eyeDurationSec >= EYE_CLOSED_SECONDS || mouthDurationSec >= YAWN_SECONDS
        if (isFatigued) {
            eyeClosedStartMs = null
            mouthOpenStartMs = null
        }

        val status = if (isFatigued) "FATIGUE" else "SAFE"
        val message = if (isFatigued) "Yorgunluk Algılandı!" else "Sürüş Güvenli"
        val color = if (isFatigued) Color.rgb(255, 61, 87) else Color.rgb(0, 230, 118)
        pointInnerPaint.color = color

        for (idx in ALL_LANDMARK_INDICES) {
            val (px, py) = pts[idx]
            canvas.drawCircle(px, py, 4.5f, pointOuterPaint)
            canvas.drawCircle(px, py, 3.2f, pointInnerPaint)
        }

        val statusTag = if (isFatigued) "YORGUNLUK UYARISI" else "SURUS GUVENLI"
        val header = String.format(Locale.US, "%s | EAR: %.2f  MAR: %.2f", statusTag, ear, mar)
        drawBadge(canvas, header, 18f, 44f, color)

        if (eyeDurationSec > 0.15) {
            val text = String.format(Locale.US, "Goz Kapali: %.1f / %.1f sn", eyeDurationSec, EYE_CLOSED_SECONDS)
            drawBadge(canvas, text, 18f, 84f, Color.rgb(255, 179, 0))
        } else if (mouthDurationSec > 0.15) {
            val text = String.format(Locale.US, "Esneme: %.1f / %.1f sn", mouthDurationSec, YAWN_SECONDS)
            drawBadge(canvas, text, 18f, 84f, Color.rgb(255, 179, 0))
        }

        return LocalVisionResult(
            response = AnalyzeResponse(
                mode = "DRIVING",
                status = status,
                metrics = VisionMetrics(ear = ear, mar = mar),
                message = message
            ),
            annotatedBitmap = frame
        )
    }

    private fun computeAspectRatio(pts: List<Pair<Float, Float>>, indices: IntArray): Double {
        val p1 = pts[indices[0]]
        val p2 = pts[indices[1]]
        val p3 = pts[indices[2]]
        val p4 = pts[indices[3]]
        val p5 = pts[indices[4]]
        val p6 = pts[indices[5]]

        val vertical1 = hypot((p2.first - p6.first).toDouble(), (p2.second - p6.second).toDouble())
        val vertical2 = hypot((p3.first - p5.first).toDouble(), (p3.second - p5.second).toDouble())
        val horizontal = hypot((p1.first - p4.first).toDouble(), (p1.second - p4.second).toDouble())
        return (vertical1 + vertical2) / (2.0 * horizontal + 1e-6)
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
        private val LEFT_EYE = intArrayOf(33, 160, 158, 133, 153, 144)
        private val RIGHT_EYE = intArrayOf(362, 385, 387, 263, 373, 380)
        private val MOUTH = intArrayOf(78, 81, 311, 308, 402, 178)
        private val ALL_LANDMARK_INDICES = LEFT_EYE + RIGHT_EYE + MOUTH

        private const val EAR_THRESHOLD = 0.20
        private const val MAR_THRESHOLD = 0.60
        private const val EYE_CLOSED_SECONDS = 1.5
        private const val YAWN_SECONDS = 2.0
    }
}

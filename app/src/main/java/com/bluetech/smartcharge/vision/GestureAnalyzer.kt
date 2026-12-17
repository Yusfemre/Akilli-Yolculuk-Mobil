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
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import kotlin.math.hypot

class GestureAnalyzer {

    private var landmarker: HandLandmarker? = null
    private var lastCandidate: String = "NONE"
    private var candidateCount: Int = 0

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

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }

    private val jointOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }

    private val jointInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private fun getOrCreateLandmarker(context: Context): HandLandmarker? {
        landmarker?.let { return it }
        val buffer = ModelAssetManager.loadHandModelBuffer(context) ?: return null
        val baseOptions = BaseOptions.builder()
            .setModelAssetBuffer(buffer)
            .build()
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setNumHands(1)
            .build()
        return HandLandmarker.createFromOptions(context, options).also {
            landmarker = it
        }
    }

    fun analyze(context: Context, frame: Bitmap, resetCounter: Boolean): LocalVisionResult {
        if (resetCounter) {
            lastCandidate = "NONE"
            candidateCount = 0
        }

        val detector = getOrCreateLandmarker(context)
        val canvas = Canvas(frame)
        if (detector == null) {
            drawBadge(canvas, "El Modeli Indiriliyor...", 18f, 44f, Color.rgb(0, 168, 232))
            return LocalVisionResult(
                response = AnalyzeResponse(
                    mode = "GESTURE",
                    status = "WAITING",
                    metrics = VisionMetrics(gesture = "NONE"),
                    message = "El hareketi modeli hazırlanıyor..."
                ),
                annotatedBitmap = frame
            )
        }

        val mpImage = BitmapImageBuilder(frame).build()
        val result = detector.detect(mpImage)
        val hands = result.landmarks()

        if (hands.isEmpty()) {
            lastCandidate = "NONE"
            candidateCount = 0
            drawBadge(canvas, "El Hareketi Bekleniyor", 18f, 44f, Color.rgb(255, 179, 0))
            return LocalVisionResult(
                response = AnalyzeResponse(
                    mode = "GESTURE",
                    status = "WAITING",
                    metrics = VisionMetrics(gesture = "NONE"),
                    message = "El hareketi bekleniyor..."
                ),
                annotatedBitmap = frame
            )
        }

        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val pts = hands[0].map { Pair(it.x() * w, it.y() * h) }
        val wrist = pts[0]

        val openFingerCount = FINGER_PAIRS.count { (tip, pip) ->
            distance(pts[tip], wrist) > distance(pts[pip], wrist) * 1.18
        }

        val thumbUp = pts[4].second < pts[3].second &&
            pts[3].second < pts[2].second &&
            pts[4].second < pts[5].second

        val thumbOpen = distance(pts[4], pts[17]) > distance(pts[3], pts[17]) ||
            distance(pts[4], wrist) > distance(pts[2], wrist) * 1.12

        val candidate = when {
            thumbUp && openFingerCount == 0 -> "THUMBS_UP"
            openFingerCount == 4 && thumbOpen -> "OPEN_PALM"
            else -> "NONE"
        }

        if (candidate != "NONE" && candidate == lastCandidate) {
            candidateCount += 1
        } else {
            lastCandidate = candidate
            candidateCount = if (candidate != "NONE") 1 else 0
        }

        val status: String
        val gesture: String
        val message: String
        val color: Int

        if (candidate == "THUMBS_UP" && candidateCount >= 2) {
            status = "APPROVED"
            gesture = "THUMBS_UP"
            message = "Rezervasyon Onaylandı"
            color = Color.rgb(0, 230, 118)
        } else if (candidate == "OPEN_PALM" && candidateCount >= 2) {
            status = "DISMISSED"
            gesture = "OPEN_PALM"
            message = "Uyarı Ertelendi"
            color = Color.rgb(255, 179, 0)
        } else {
            status = "WAITING"
            gesture = candidate
            message = "El hareketi doğrulanıyor..."
            color = Color.rgb(0, 168, 232)
        }

        linePaint.color = color
        for ((a, b) in HAND_CONNECTIONS) {
            canvas.drawLine(pts[a].first, pts[a].second, pts[b].first, pts[b].second, linePaint)
        }
        for ((px, py) in pts) {
            canvas.drawCircle(px, py, 5.5f, jointOuterPaint)
            canvas.drawCircle(px, py, 3.5f, jointInnerPaint)
        }

        val label = when (gesture) {
            "THUMBS_UP" -> "Basparmak Yukari: Rezerve Ediliyor"
            "OPEN_PALM" -> "Acik El: Uyari Erteleniyor"
            else -> "El Komutu Bekleniyor"
        }
        drawBadge(canvas, label, 18f, 44f, color)

        return LocalVisionResult(
            response = AnalyzeResponse(
                mode = "GESTURE",
                status = status,
                metrics = VisionMetrics(gesture = gesture),
                message = message
            ),
            annotatedBitmap = frame
        )
    }

    private fun distance(a: Pair<Float, Float>, b: Pair<Float, Float>): Double {
        return hypot((a.first - b.first).toDouble(), (a.second - b.second).toDouble())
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
        private val FINGER_PAIRS = listOf(
            8 to 6,
            12 to 10,
            16 to 14,
            20 to 18
        )

        private val HAND_CONNECTIONS = listOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 4,
            0 to 5, 5 to 6, 6 to 7, 7 to 8,
            5 to 9, 9 to 10, 10 to 11, 11 to 12,
            9 to 13, 13 to 14, 14 to 15, 15 to 16,
            13 to 17, 17 to 18, 18 to 19, 19 to 20,
            0 to 17
        )
    }
}

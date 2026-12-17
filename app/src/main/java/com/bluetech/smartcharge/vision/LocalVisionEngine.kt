package com.bluetech.smartcharge.vision

import android.content.Context
import android.graphics.Bitmap
import com.bluetech.smartcharge.network.AnalyzeResponse
import com.bluetech.smartcharge.network.VisionMetrics

object LocalVisionEngine {

    private val lock = Any()
    private val fatigueAnalyzer = FatigueAnalyzer()
    private val gestureAnalyzer = GestureAnalyzer()
    private val stretchAnalyzer = StretchAnalyzer()

    fun analyzeFrame(
        context: Context,
        frame: Bitmap,
        mode: String,
        resetCounter: Boolean
    ): LocalVisionResult {
        synchronized(lock) {
            return when (mode.uppercase()) {
                "DRIVING" -> fatigueAnalyzer.analyze(context.applicationContext, frame, resetCounter)
                "GESTURE" -> gestureAnalyzer.analyze(context.applicationContext, frame, resetCounter)
                "STRETCH" -> stretchAnalyzer.analyze(context.applicationContext, frame, resetCounter)
                else -> LocalVisionResult(
                    response = AnalyzeResponse(
                        mode = mode,
                        status = "SAFE",
                        metrics = VisionMetrics(),
                        message = "Geçersiz mod"
                    ),
                    annotatedBitmap = frame
                )
            }
        }
    }
}

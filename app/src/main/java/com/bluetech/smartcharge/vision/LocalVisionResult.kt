package com.bluetech.smartcharge.vision

import android.graphics.Bitmap
import com.bluetech.smartcharge.network.AnalyzeResponse

data class LocalVisionResult(
    val response: AnalyzeResponse,
    val annotatedBitmap: Bitmap
)

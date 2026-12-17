package com.bluetech.smartcharge.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.bluetech.smartcharge.data.BluetechCatalog
import com.bluetech.smartcharge.data.EvVehicleProfile
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

object VehiclePhotoLoader {

    private const val USER_AGENT =
        "BluetechSmartChargeApp/1.0 (Android; University Final Project)"
    private const val MAX_SOURCE_WIDTH = 900

    private val memoryCache = ConcurrentHashMap<String, Bitmap>()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val segmenter by lazy {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        SubjectSegmentation.getClient(options)
    }

    fun getCachedCutout(context: Context, vehicleId: String): Bitmap? {
        memoryCache[vehicleId]?.let { return it }
        val file = cutoutCacheFile(context, vehicleId)
        if (file.exists() && file.length() > 2048L) {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts)
            if (decoded != null && decoded.width > 100) {
                memoryCache[vehicleId] = decoded
                return decoded
            }
        }
        return null
    }

    suspend fun loadVehicleCutout(context: Context, vehicle: EvVehicleProfile): Bitmap? {
        getCachedCutout(context, vehicle.id)?.let { return it }

        return withContext(Dispatchers.IO) {
            getCachedCutout(context, vehicle.id)?.let { return@withContext it }

            val urls = mutableListOf<String>()
            urls.addAll(vehicle.photoUrls)
            resolveWikiImageUrls(vehicle.wikiSummaryUrl, urls)

            var rawBitmap: Bitmap? = null
            for (url in urls.distinct()) {
                val bytes = downloadBytes(url) ?: continue
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (decoded != null && decoded.width > 160) {
                    rawBitmap = scaleDownIfNeeded(decoded)
                    break
                }
            }
            val source = rawBitmap ?: return@withContext null

            var cutout: Bitmap? = null
            for (attempt in 1..4) {
                cutout = runSubjectSegmentation(source)
                if (cutout != null) break
                if (attempt < 4) delay(2200L)
            }

            if (cutout != null) {
                val cleaned = cleanAndTrimCutout(cutout)
                savePngToDisk(cutoutCacheFile(context, vehicle.id), cleaned)
                memoryCache[vehicle.id] = cleaned
                return@withContext cleaned
            }

            memoryCache[vehicle.id] = source
            source
        }
    }

    suspend fun preloadAll(context: Context) {
        for (vehicle in BluetechCatalog.vehicles) {
            loadVehicleCutout(context, vehicle)
        }
    }

    private suspend fun runSubjectSegmentation(source: Bitmap): Bitmap? =
        suspendCancellableCoroutine { cont ->
            try {
                val input = InputImage.fromBitmap(source, 0)
                segmenter.process(input)
                    .addOnSuccessListener { result ->
                        if (cont.isActive) cont.resume(result.foregroundBitmap)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }

    private fun cleanAndTrimCutout(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 60 || h < 60) return bitmap

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = 0
        var maxY = 0

        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                val px = pixels[rowOffset + x]
                val alpha = px ushr 24
                if (alpha < 110) {
                    pixels[rowOffset + x] = 0
                } else {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        val cropW = maxX - minX
        val cropH = maxY - minY
        if (cropW < w * 0.22f || cropH < h * 0.16f) {
            return bitmap
        }

        val cleanFull = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        cleanFull.setPixels(pixels, 0, w, 0, 0, w, h)

        val padX = (cropW * 0.02f).toInt()
        val padY = (cropH * 0.02f).toInt()
        val left = max(0, minX - padX)
        val top = max(0, minY - padY)
        val right = min(w, maxX + padX)
        val bottom = min(h, maxY + padY)

        return Bitmap.createBitmap(cleanFull, left, top, right - left, bottom - top)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap): Bitmap {
        if (bitmap.width <= MAX_SOURCE_WIDTH) return bitmap
        val ratio = MAX_SOURCE_WIDTH.toFloat() / bitmap.width.toFloat()
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(100)
        return Bitmap.createScaledBitmap(bitmap, MAX_SOURCE_WIDTH, targetH, true)
    }

    private fun savePngToDisk(file: File, bitmap: Bitmap) {
        try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } catch (_: Exception) {
        }
    }

    private fun resolveWikiImageUrls(summaryApiUrl: String, target: MutableList<String>) {
        val rawJson = downloadBytes(summaryApiUrl)?.toString(Charsets.UTF_8) ?: return
        try {
            val json = JSONObject(rawJson)
            val thumbUrl = json.optJSONObject("thumbnail")?.optString("source").orEmpty()
            if (thumbUrl.isNotBlank()) {
                target.add(thumbUrl.replace(Regex("/\\d+px-"), "/960px-"))
                target.add(thumbUrl)
            }
        } catch (_: Exception) {
        }
    }

    private fun downloadBytes(url: String): ByteArray? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun cutoutCacheFile(context: Context, vehicleId: String): File {
        return File(context.filesDir, "transparent_car_v5_$vehicleId.png")
    }
}

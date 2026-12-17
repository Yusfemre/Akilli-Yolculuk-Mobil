package com.bluetech.smartcharge.vision

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.TimeUnit

object ModelAssetManager {

    const val FACE_MODEL_FILE = "face_landmarker.task"
    const val HAND_MODEL_FILE = "hand_landmarker.task"
    const val POSE_MODEL_FILE = "pose_landmarker_lite.task"

    private const val FACE_MODEL_URL =
        "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task"
    private const val HAND_MODEL_URL =
        "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
    private const val POSE_MODEL_URL =
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task"

    private val downloadLock = Any()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun areAllModelsReady(context: Context): Boolean {
        return modelFile(context, FACE_MODEL_FILE).length() > 100_000L &&
            modelFile(context, HAND_MODEL_FILE).length() > 100_000L &&
            modelFile(context, POSE_MODEL_FILE).length() > 100_000L
    }

    fun preloadAllModels(context: Context): Boolean {
        val faceOk = ensureModelFile(context, FACE_MODEL_FILE, FACE_MODEL_URL) != null
        val handOk = ensureModelFile(context, HAND_MODEL_FILE, HAND_MODEL_URL) != null
        val poseOk = ensureModelFile(context, POSE_MODEL_FILE, POSE_MODEL_URL) != null
        return faceOk && handOk && poseOk
    }

    fun loadFaceModelBuffer(context: Context): MappedByteBuffer? {
        val file = ensureModelFile(context, FACE_MODEL_FILE, FACE_MODEL_URL) ?: return null
        return mapReadOnly(file)
    }

    fun loadHandModelBuffer(context: Context): MappedByteBuffer? {
        val file = ensureModelFile(context, HAND_MODEL_FILE, HAND_MODEL_URL) ?: return null
        return mapReadOnly(file)
    }

    fun loadPoseModelBuffer(context: Context): MappedByteBuffer? {
        val file = ensureModelFile(context, POSE_MODEL_FILE, POSE_MODEL_URL) ?: return null
        return mapReadOnly(file)
    }

    private fun ensureModelFile(context: Context, fileName: String, url: String): File? {
        val target = modelFile(context, fileName)
        if (target.exists() && target.length() > 100_000L) {
            return target
        }

        synchronized(downloadLock) {
            if (target.exists() && target.length() > 100_000L) {
                return target
            }

            target.parentFile?.mkdirs()
            val tempFile = File(target.parentFile, "$fileName.tmp")
            return try {
                val request = Request.Builder().url(url).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return null
                    val body = response.body ?: return null
                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
                if (tempFile.length() > 100_000L) {
                    if (target.exists()) target.delete()
                    if (tempFile.renameTo(target)) target else null
                } else {
                    tempFile.delete()
                    null
                }
            } catch (_: Exception) {
                tempFile.delete()
                null
            }
        }
    }

    private fun mapReadOnly(file: File): MappedByteBuffer? {
        return try {
            FileInputStream(file).use { input ->
                val channel = input.channel
                channel.map(FileChannel.MapMode.READ_ONLY, 0L, channel.size())
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun modelFile(context: Context, fileName: String): File {
        return File(File(context.filesDir, "mediapipe_models"), fileName)
    }
}

package com.bluetech.smartcharge.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.bluetech.smartcharge.data.BluetechCatalog
import com.bluetech.smartcharge.data.EvVehicleProfile
import com.bluetech.smartcharge.network.VehiclePhotoLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

class EvVehicleSimulationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var currentVehicle: EvVehicleProfile = BluetechCatalog.vehicles.first()
    private var carBitmap: Bitmap? = null
    private var compactPreview: Boolean = false
    private var isPreparingCutout: Boolean = false

    private var tiltDeg: Float = 0f
    private var facingRight: Boolean = false
    private var springAnimator: ValueAnimator? = null
    private var loadJob: Job? = null

    private var downX = 0f
    private var downY = 0f
    private var flipAnchorX = 0f
    private var isDraggingHorizontally = false

    private val camera3D = Camera()
    private val cameraMatrix = Matrix()
    private val drawMatrix = Matrix()
    private val shadowRect = RectF()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#88030712")
    }

    private val loadingTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
        color = Color.parseColor("#8AB4E8")
    }

    fun setVehicle(
        newVehicle: EvVehicleProfile,
        isCompactPreview: Boolean = false,
        animateEntrance: Boolean = false
    ) {
        val modelChanged = currentVehicle.id != newVehicle.id
        currentVehicle = newVehicle
        compactPreview = isCompactPreview
        loadJob?.cancel()

        val cached = VehiclePhotoLoader.getCachedCutout(context, newVehicle.id)
        if (cached != null) {
            carBitmap = cached
            isPreparingCutout = false
            if (!compactPreview && (animateEntrance || modelChanged)) {
                playGentleEntrance()
            } else {
                invalidate()
            }
        } else {
            carBitmap = null
            isPreparingCutout = true
            invalidate()

            val targetId = newVehicle.id
            loadJob = scope.launch {
                val loaded = VehiclePhotoLoader.loadVehicleCutout(context, newVehicle)
                if (currentVehicle.id == targetId) {
                    carBitmap = loaded
                    isPreparingCutout = false
                    if (!compactPreview && loaded != null) {
                        playGentleEntrance()
                    } else {
                        invalidate()
                    }
                }
            }
        }
    }

    private fun playGentleEntrance() {
        springAnimator?.cancel()
        facingRight = false
        alpha = 0.35f
        animate().alpha(1f).setDuration(380L).start()
        springAnimator = ValueAnimator.ofFloat(-14f, 0f).apply {
            duration = 380L
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { anim ->
                tiltDeg = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun springBackToZero() {
        springAnimator?.cancel()
        val startTilt = tiltDeg
        if (abs(startTilt) < 0.2f) {
            tiltDeg = 0f
            invalidate()
            return
        }
        springAnimator = ValueAnimator.ofFloat(startTilt, 0f).apply {
            duration = 320L
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { anim ->
                tiltDeg = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val centerX = w * 0.5f
        val bmp = carBitmap

        if (compactPreview) {
            if (bmp == null) return
            val fitScale = min((w * 0.94f) / bmp.width, (h * 0.90f) / bmp.height)
            drawMatrix.reset()
            drawMatrix.postTranslate(-bmp.width * 0.5f, -bmp.height * 0.5f)
            drawMatrix.postScale(fitScale, fitScale)
            drawMatrix.postTranslate(centerX, h * 0.5f)
            canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)
            return
        }

        if (bmp == null) {
            if (isPreparingCutout) {
                canvas.drawText("Yükleniyor...", centerX, h * 0.52f, loadingTextPaint)
            }
            return
        }

        val maxCarW = w * 0.88f
        val maxCarH = h * 0.82f
        val fitScale = min(maxCarW / bmp.width.toFloat(), maxCarH / bmp.height.toFloat())
        val renderedW = bmp.width * fitScale
        val renderedH = bmp.height * fitScale
        val centerY = h * 0.49f

        val shadowRx = renderedW * 0.42f
        val shadowCy = centerY + (renderedH * 0.46f)
        shadowRect.set(
            centerX - shadowRx,
            shadowCy - 6f * density,
            centerX + shadowRx,
            shadowCy + 6f * density
        )
        canvas.drawOval(shadowRect, shadowPaint)

        drawMatrix.reset()
        drawMatrix.postTranslate(-bmp.width * 0.5f, -bmp.height * 0.5f)
        drawMatrix.postScale(if (facingRight) -fitScale else fitScale, fitScale)

        camera3D.save()
        camera3D.setLocation(0f, 0f, -16f)
        camera3D.rotateY(-tiltDeg)
        camera3D.getMatrix(cameraMatrix)
        camera3D.restore()

        drawMatrix.postConcat(cameraMatrix)
        drawMatrix.postTranslate(centerX, centerY)

        canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (compactPreview) return super.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                springAnimator?.cancel()
                downX = event.x
                downY = event.y
                flipAnchorX = event.x
                isDraggingHorizontally = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val totalDx = abs(event.x - downX)
                val totalDy = abs(event.y - downY)
                if (!isDraggingHorizontally && totalDx > 5f * density && totalDx > totalDy) {
                    isDraggingHorizontally = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (isDraggingHorizontally) {
                    val deltaFromAnchor = event.x - flipAnchorX
                    val flipThresholdPx = 75f * density
                    if (abs(deltaFromAnchor) > flipThresholdPx) {
                        facingRight = !facingRight
                        flipAnchorX = event.x
                    }
                    val adjustedDelta = event.x - flipAnchorX
                    tiltDeg = ((adjustedDelta / density) * 0.30f).coerceIn(-22f, 22f)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (isDraggingHorizontally) {
                    springBackToZero()
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    performClick()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onDetachedFromWindow() {
        loadJob?.cancel()
        springAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}

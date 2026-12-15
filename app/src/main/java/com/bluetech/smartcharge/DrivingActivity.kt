package com.bluetech.smartcharge

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.CountDownTimer
import android.util.Rational
import android.util.Size
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bluetech.smartcharge.data.AppPreferences
import com.bluetech.smartcharge.databinding.ActivityDrivingBinding
import com.bluetech.smartcharge.network.AnalyzeResponse
import com.bluetech.smartcharge.network.ImageProxyUtils
import com.bluetech.smartcharge.network.VisionApiClient
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class DrivingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDrivingBinding
    private lateinit var appPreferences: AppPreferences
    private lateinit var cameraExecutor: ExecutorService

    private var cameraProvider: ProcessCameraProvider? = null
    private var toneGenerator: ToneGenerator? = null
    private var overlayTimer: CountDownTimer? = null
    private var edgeGlowAnimator: ObjectAnimator? = null

    private var isUsingFrontCamera = true
    private var isCameraReady = false
    private var pendingReservationScreenAfterPip = false
    private val isFrameInFlight = AtomicBoolean(false)
    private var lastFrameSentAtMs = 0L

    private var driveStartedAtMs = 0L
    private var totalAnalyzedFrames = 0
    private var attentiveSafeFrames = 0
    private var fatigueWarningsCount = 0
    private var activeVehicleShortName: String = "Togg T10X"

    @Volatile
    private var currentMode = MODE_DRIVING

    @Volatile
    private var shouldResetNextCounter = true

    @Volatile
    private var isOverlayActive = false

    @Volatile
    private var isReservationCompleted = false

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            binding.cardPermissionRequest.visibility = View.GONE
            startFrontCameraWithAnalysis()
        } else {
            binding.cardPermissionRequest.visibility = View.VISIBLE
            Toast.makeText(
                this,
                "Yorgunluk tespiti için ön kamera izni gereklidir.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding = ActivityDrivingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        appPreferences = AppPreferences(this)
        activeVehicleShortName = appPreferences.getSelectedVehicle().shortName
        binding.tvActiveMode.text = "$activeVehicleShortName • Dikkat Asistanı Başlatılıyor..."
        cameraExecutor = Executors.newSingleThreadExecutor()
        driveStartedAtMs = System.currentTimeMillis()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    showDrivingScorecardOrExit()
                }
            }
        )

        initToneGenerator()
        setupListeners()
        checkCameraPermissionAndStart()
    }

    private fun initToneGenerator() {
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 95)
        } catch (_: Exception) {
        }
    }

    private fun setupListeners() {
        binding.btnBackFromDriving.setOnClickListener {
            showDrivingScorecardOrExit()
        }

        binding.btnGrantCameraPermission.setOnClickListener {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        binding.btnMapPipMode.setOnClickListener {
            openMapWithPipWindow()
        }

        binding.btnTestFatigue.visibility =
            if (appPreferences.isPresentationDemoEnabled()) View.VISIBLE else View.GONE

        binding.btnTestFatigue.setOnClickListener {
            if (!isOverlayActive && !isReservationCompleted) {
                openFatigueGestureOverlay()
            }
        }

        binding.btnApproveReservation.setOnClickListener {
            handleReservationApproved()
        }

        binding.btnDismissWarning.setOnClickListener {
            dismissFatigueOverlayAndResumeDriving("Uyarı ertelendi, sürüş moduna dönüldü.")
        }
    }

    private fun openMapWithPipWindow() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            Toast.makeText(this, "Cihazınız küçük pencere (PiP) modunu desteklemiyor.", Toast.LENGTH_SHORT).show()
            return
        }

        val mapPackages = listOf(
            "com.google.android.apps.maps",
            "ru.yandex.yandexnavi",
            "ru.yandex.yandexmaps"
        )
        val launchMapIntent = mapPackages.firstNotNullOfOrNull { pkg ->
            packageManager.getLaunchIntentForPackage(pkg)
        }?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (launchMapIntent != null) {
            startActivity(launchMapIntent)
            enterPipWindow()
        } else if (enterPipWindow()) {
            Toast.makeText(
                this,
                "Küçük pencere aktif! Şimdi harita uygulamasını açabilirsiniz.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun enterPipWindow(): Boolean {
        if (isInPictureInPictureMode || isReservationCompleted || !isCameraReady) return false
        return try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(3, 4))
                .build()
            enterPictureInPictureMode(params)
        } catch (_: Exception) {
            false
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isCameraReady && !isReservationCompleted && !isInPictureInPictureMode) {
            enterPipWindow()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            binding.cardTopStatus.visibility = View.GONE
            binding.btnMapPipMode.visibility = View.GONE
            binding.cardMetricsBar.visibility = View.GONE
            binding.cardFatigueOverlay.visibility = View.GONE
            binding.cardPipOverlay.visibility = View.VISIBLE
            syncPipBannerState()
        } else {
            binding.cardPipOverlay.visibility = View.GONE
            binding.cardTopStatus.visibility = View.VISIBLE
            binding.btnMapPipMode.visibility = View.VISIBLE
            binding.cardMetricsBar.visibility = View.VISIBLE
            binding.cardFatigueOverlay.visibility = if (isOverlayActive) View.VISIBLE else View.GONE

            if (pendingReservationScreenAfterPip) {
                pendingReservationScreenAfterPip = false
                navigateToReservationScreen()
            }
        }
    }

    private fun syncPipBannerState(secondsLeft: Long? = null) {
        if (isReservationCompleted) {
            val safeColor = ContextCompat.getColor(this, R.color.status_safe_green)
            binding.cardPipOverlay.strokeColor = safeColor
            binding.tvPipTitle.text = "✓ BT232 REZERVE"
            binding.tvPipTitle.setTextColor(safeColor)
            binding.tvPipSubtitle.visibility = View.VISIBLE
            binding.tvPipSubtitle.text = "12 km • 15 dk (Büyütmek için dokun)"
        } else if (isOverlayActive) {
            val dangerColor = ContextCompat.getColor(this, R.color.status_danger_red)
            binding.cardPipOverlay.strokeColor = dangerColor
            val secText = secondsLeft?.let { " (${it} sn)" } ?: ""
            binding.tvPipTitle.text = "YORGUNLUK!$secText"
            binding.tvPipTitle.setTextColor(dangerColor)
            binding.tvPipSubtitle.visibility = View.VISIBLE
            binding.tvPipSubtitle.text = "👍 Rezerve  |  ✋ Ertele"
        } else {
            val safeColor = ContextCompat.getColor(this, R.color.status_safe_green)
            binding.cardPipOverlay.strokeColor = safeColor
            binding.tvPipTitle.text = "SÜRÜŞ GÜVENLİ"
            binding.tvPipTitle.setTextColor(safeColor)
            binding.tvPipSubtitle.visibility = View.GONE
        }
    }

    private fun checkCameraPermissionAndStart() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            binding.cardPermissionRequest.visibility = View.GONE
            startFrontCameraWithAnalysis()
        } else {
            binding.cardPermissionRequest.visibility = View.VISIBLE
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startFrontCameraWithAnalysis() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            cameraProvider = provider

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = binding.previewView.surfaceProvider
            }

            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(480, 640),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val imageAnalysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { analysis ->
                    analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                        processCameraFrame(imageProxy)
                    }
                }

            val selector = when {
                provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> {
                    isUsingFrontCamera = true
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> {
                    isUsingFrontCamera = false
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                else -> null
            }

            if (selector == null) {
                Toast.makeText(this, "Kullanılabilir kamera bulunamadı.", Toast.LENGTH_LONG).show()
                return@addListener
            }

            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, imageAnalysis)
                isCameraReady = true
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "Kamera başlatılamadı: ${e.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun processCameraFrame(imageProxy: ImageProxy) {
        val now = System.currentTimeMillis()
        if (isReservationCompleted ||
            now - lastFrameSentAtMs < FRAME_INTERVAL_MS ||
            !isFrameInFlight.compareAndSet(false, true)
        ) {
            imageProxy.close()
            return
        }

        lastFrameSentAtMs = now
        val requestMode = currentMode
        val resetFlag = if (shouldResetNextCounter) {
            shouldResetNextCounter = false
            true
        } else {
            false
        }

        val jpegBytes = try {
            ImageProxyUtils.imageProxyToJpegBytes(
                imageProxy = imageProxy,
                mirrorFrontCamera = isUsingFrontCamera
            )
        } catch (_: Exception) {
            null
        } finally {
            imageProxy.close()
        }

        if (jpegBytes == null) {
            isFrameInFlight.set(false)
            return
        }

        val serverUrl = appPreferences.getServerUrl()
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = VisionApiClient.sendFrame(
                    baseUrl = serverUrl,
                    jpegBytes = jpegBytes,
                    mode = requestMode,
                    resetCounter = resetFlag
                )

                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null) {
                        val decodedBitmap = withContext(Dispatchers.Default) {
                            ImageProxyUtils.decodeBase64ToBitmap(body.annotatedImage)
                        }
                        withContext(Dispatchers.Main) {
                            if (!isFinishing && !isDestroyed && !isReservationCompleted) {
                                if (decodedBitmap != null) {
                                    binding.ivAnnotatedFrame.visibility = View.VISIBLE
                                    binding.ivAnnotatedFrame.setImageBitmap(decodedBitmap)
                                }
                                handleAnalyzeResponse(requestMode, body)
                            }
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        binding.tvActiveMode.text = "AI Servisi yanıt vermiyor (${response.code()})"
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    if (!isFinishing && !isDestroyed) {
                        binding.ivAnnotatedFrame.visibility = View.GONE
                        binding.tvActiveMode.text = "AI Görüntü Servisine Bağlanılıyor..."
                    }
                }
            } finally {
                isFrameInFlight.set(false)
            }
        }
    }

    private fun handleAnalyzeResponse(requestMode: String, body: AnalyzeResponse) {
        if (requestMode != currentMode) return

        if (currentMode == MODE_DRIVING) {
            totalAnalyzedFrames += 1
            if (body.status == "SAFE" && body.metrics.ear >= 0.19 && body.metrics.mar <= 0.60) {
                attentiveSafeFrames += 1
            }

            val currentScore = calculateAttentionScorePercent()
            binding.tvActiveMode.text = "$activeVehicleShortName • Göz & Dikkat Asistanı Aktif"
            val gozDurum = if (body.metrics.ear >= 0.20) "Açık" else "Kapalı"
            val esnemeDurum = if (body.metrics.mar <= 0.60) "Normal" else "Esneme"
            binding.tvEarMetric.text = String.format(Locale.US, "Göz: %s (%.2f)", gozDurum, body.metrics.ear)
            binding.tvMarMetric.text = String.format(Locale.US, "Ağız: %s (%.2f)", esnemeDurum, body.metrics.mar)
            binding.tvScoreMetric.text = "Odak: %$currentScore"
            val scoreColorRes = when {
                currentScore >= 85 -> R.color.status_safe_green
                currentScore >= 70 -> R.color.status_warning_amber
                else -> R.color.status_danger_red
            }
            binding.tvScoreMetric.setTextColor(ContextCompat.getColor(this, scoreColorRes))

            if (body.status == "FATIGUE" && !isOverlayActive) {
                openFatigueGestureOverlay()
            }
        } else if (currentMode == MODE_GESTURE) {
            binding.tvActiveMode.text = "Temassız El Komutu Bekleniyor"
            val hareketMetni = when (body.metrics.gesture) {
                "THUMBS_UP" -> "Başparmak"
                "OPEN_PALM" -> "Açık El"
                else -> "El Gösterin"
            }
            binding.tvEarMetric.text = "El: $hareketMetni"
            binding.tvMarMetric.text = "👍 Onay | ✋ Ertele"
            binding.tvScoreMetric.text = "UYARI!"
            binding.tvScoreMetric.setTextColor(ContextCompat.getColor(this, R.color.status_danger_red))

            when (body.status) {
                "APPROVED" -> handleReservationApproved()
                "DISMISSED" -> dismissFatigueOverlayAndResumeDriving(
                    "Açık el algılandı: Uyarı ertelendi."
                )
            }
        }
    }

    private fun openFatigueGestureOverlay() {
        fatigueWarningsCount += 1
        isOverlayActive = true
        shouldResetNextCounter = true
        currentMode = MODE_GESTURE

        playTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 350)
        startPeripheralEdgeAlert()

        val dangerColor = ContextCompat.getColor(this, R.color.status_danger_red)
        binding.cardTopStatus.strokeColor = dangerColor
        binding.tvDrivingStatus.text = "Yorgunluk Algılandı!"
        binding.tvDrivingStatus.setTextColor(dangerColor)
        binding.tvActiveMode.text = "Temassız El Hareketi ile Yanıtlayın"

        if (!isInPictureInPictureMode) {
            binding.cardFatigueOverlay.visibility = View.VISIBLE
        }
        binding.progressOverlayCountdown.max = OVERLAY_TIMEOUT_MS.toInt()
        binding.progressOverlayCountdown.progress = OVERLAY_TIMEOUT_MS.toInt()
        binding.tvOverlayCountdown.text = "10 sn"
        syncPipBannerState(10L)

        overlayTimer?.cancel()
        overlayTimer = object : CountDownTimer(OVERLAY_TIMEOUT_MS, 100L) {
            override fun onTick(millisUntilFinished: Long) {
                binding.progressOverlayCountdown.progress = millisUntilFinished.toInt()
                val secondsLeft = ((millisUntilFinished + 999L) / 1000L).coerceAtLeast(1L)
                binding.tvOverlayCountdown.text = "${secondsLeft} sn"
                if (isInPictureInPictureMode) {
                    syncPipBannerState(secondsLeft)
                }
            }

            override fun onFinish() {
                if (isOverlayActive && !isReservationCompleted) {
                    dismissFatigueOverlayAndResumeDriving("Süre doldu, sürüş moduna dönüldü.")
                }
            }
        }.start()
    }

    private fun dismissFatigueOverlayAndResumeDriving(toastMessage: String) {
        if (!isOverlayActive) return
        overlayTimer?.cancel()
        isOverlayActive = false
        shouldResetNextCounter = true
        currentMode = MODE_DRIVING

        binding.cardFatigueOverlay.visibility = View.GONE
        stopPeripheralEdgeAlert()

        val safeColor = ContextCompat.getColor(this, R.color.status_safe_green)
        binding.cardTopStatus.strokeColor = safeColor
        binding.tvDrivingStatus.text = getString(R.string.driving_safe_banner)
        binding.tvDrivingStatus.setTextColor(safeColor)
        binding.tvActiveMode.text = "$activeVehicleShortName • Göz & Dikkat Asistanı Aktif"
        val currentScore = calculateAttentionScorePercent()
        binding.tvScoreMetric.text = "Odak: %$currentScore"
        binding.tvScoreMetric.setTextColor(safeColor)
        syncPipBannerState()

        Toast.makeText(this, toastMessage, Toast.LENGTH_SHORT).show()
    }

    private fun handleReservationApproved() {
        if (isReservationCompleted) return
        isReservationCompleted = true
        isCameraReady = false
        overlayTimer?.cancel()
        isOverlayActive = false

        cameraProvider?.unbindAll()
        playTone(ToneGenerator.TONE_PROP_ACK, 300)
        binding.cardFatigueOverlay.visibility = View.GONE
        stopPeripheralEdgeAlert()
        syncPipBannerState()

        if (isInPictureInPictureMode) {
            pendingReservationScreenAfterPip = true
            Toast.makeText(
                this,
                "Bluetech BT232 (120 kW DC) 15 dk rezerve edildi! İstasyon ekranı için pencereye dokunun.",
                Toast.LENGTH_LONG
            ).show()
        } else {
            navigateToReservationScreen()
        }
    }

    private fun navigateToReservationScreen() {
        val score = calculateAttentionScorePercent()
        if (totalAnalyzedFrames >= 4) {
            appPreferences.saveLastAttentionScore(score)
        }
        val durationSec = ((System.currentTimeMillis() - driveStartedAtMs) / 1000L).coerceAtLeast(1L)
        val intent = Intent(this, ReservationActivity::class.java).apply {
            putExtra(ReservationActivity.EXTRA_FROM_DRIVING, true)
            putExtra(ReservationActivity.EXTRA_ATTENTION_SCORE, score)
            putExtra(ReservationActivity.EXTRA_DRIVE_DURATION_SEC, durationSec)
            putExtra(ReservationActivity.EXTRA_FATIGUE_COUNT, fatigueWarningsCount)
        }
        startActivity(intent)
        finish()
    }

    private fun startPeripheralEdgeAlert() {
        edgeGlowAnimator?.cancel()
        binding.viewEdgeAlertGlow.alpha = 1f
        binding.viewEdgeAlertGlow.visibility = View.VISIBLE
        edgeGlowAnimator = ObjectAnimator.ofFloat(binding.viewEdgeAlertGlow, View.ALPHA, 0.30f, 1.0f).apply {
            duration = 520L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    private fun stopPeripheralEdgeAlert() {
        edgeGlowAnimator?.cancel()
        edgeGlowAnimator = null
        binding.viewEdgeAlertGlow.alpha = 1f
        binding.viewEdgeAlertGlow.visibility = View.GONE
    }

    private fun calculateAttentionScorePercent(): Int {
        if (totalAnalyzedFrames <= 0) return 100
        val rawRatio = (attentiveSafeFrames * 100) / totalAnalyzedFrames
        val penalty = fatigueWarningsCount * 6
        return (rawRatio - penalty).coerceIn(45, 100)
    }

    private fun showDrivingScorecardOrExit() {
        isCameraReady = false
        isReservationCompleted = true
        overlayTimer?.cancel()
        stopPeripheralEdgeAlert()
        cameraProvider?.unbindAll()

        if (totalAnalyzedFrames < 4) {
            finish()
            return
        }

        val score = calculateAttentionScorePercent()
        appPreferences.saveLastAttentionScore(score)
        val durationSec = ((System.currentTimeMillis() - driveStartedAtMs) / 1000L).coerceAtLeast(1L)
        val mins = durationSec / 60L
        val secs = durationSec % 60L
        val durationText = if (mins > 0) "${mins} dk ${secs} sn" else "${secs} sn"

        MaterialAlertDialogBuilder(this)
            .setTitle("Yolculuk Sürüş Özeti")
            .setMessage(
                "İzlenen Sürüş Süresi: $durationText\n" +
                    "Ortalama Dikkat Skoru: %$score\n" +
                    "Yorgunluk / Mola Uyarısı: $fatigueWarningsCount Kez"
            )
            .setCancelable(false)
            .setPositiveButton("Ana Ekrana Dön") { _, _ ->
                finish()
            }
            .show()
    }

    private fun playTone(toneType: Int, durationMs: Int) {
        try {
            toneGenerator?.startTone(toneType, durationMs)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        overlayTimer?.cancel()
        stopPeripheralEdgeAlert()
        cameraProvider?.unbindAll()
        cameraExecutor.shutdown()
        try {
            toneGenerator?.release()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        private const val MODE_DRIVING = "DRIVING"
        private const val MODE_GESTURE = "GESTURE"
        private const val FRAME_INTERVAL_MS = 150L
        private const val OVERLAY_TIMEOUT_MS = 10_000L
    }
}

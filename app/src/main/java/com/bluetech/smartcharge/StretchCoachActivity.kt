package com.bluetech.smartcharge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.util.Size
import android.view.View
import android.view.WindowManager
import android.widget.Toast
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
import com.bluetech.smartcharge.databinding.ActivityStretchCoachBinding
import com.bluetech.smartcharge.network.AnalyzeResponse
import com.bluetech.smartcharge.network.ImageProxyUtils
import com.bluetech.smartcharge.network.VisionApiClient
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ekran 4: 120 kW DC Şarj Konsolu (%35 -> %80) ve Rehberli Canlı AI Esneme Koçu.
 * 4 saatlik mola bekleme kilidi veya günlük 2/2 limit aktifse ödüllü egzersiz başlatılamaz ve
 * kamera açılmaz; yalnızca DC hızlı şarj simülasyonu çalışır.
 */
class StretchCoachActivity : AppCompatActivity() {

    private lateinit var binding: ActivityStretchCoachBinding
    private lateinit var appPreferences: AppPreferences
    private lateinit var cameraExecutor: ExecutorService

    private var cameraProvider: ProcessCameraProvider? = null
    private var toneGenerator: ToneGenerator? = null
    private var chargingSimulationJob: Job? = null

    private var isUsingFrontCamera = true
    private var lastFrameSentAtMs = 0L
    private var lastRepCount = 0
    private var verifiedSessionCode = ""

    @Volatile
    private var isGuideDismissed = false

    private val isFrameInFlight = AtomicBoolean(false)
    private val needsInitialCounterReset = AtomicBoolean(true)
    private val isExerciseCompleted = AtomicBoolean(false)

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startCameraForStretchCoach()
        } else {
            Toast.makeText(
                this,
                "AI Esneme Koçu doğrulaması için kamera izni gereklidir.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding = ActivityStretchCoachBinding.inflate(layoutInflater)
        setContentView(binding.root)

        appPreferences = AppPreferences(this)

        // Doğrulanmış fiziksel istasyon OCPP eşleştirmesi olmadan ekranın açılmasını engelle
        val isStationVerified = intent.getBooleanExtra(EXTRA_STATION_VERIFIED, false)
        verifiedSessionCode = intent.getStringExtra(EXTRA_VERIFIED_SESSION_CODE).orEmpty()
        if (!isStationVerified || verifiedSessionCode.isBlank()) {
            Toast.makeText(
                this,
                "Güvenlik uyarısı: Önce BT232 istasyon ünite eşleştirmesini tamamlayın.",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }

        cameraExecutor = Executors.newSingleThreadExecutor()
        initToneGenerator()
        setupListeners()
        startDcChargingSimulation()

        val eligibility = appPreferences.checkBonusEligibility()
        if (!eligibility.isEligible) {
            // Suistimal koruması aktif: Egzersiz Başlat butonunu ve kamerayı tamamen kilitle
            showProtectionLockedState(eligibility.statusBadgeText, eligibility.detailMessage)
        } else {
            checkPermissionAndStartCamera()
        }
    }

    private fun showProtectionLockedState(statusBadge: String, detailMessage: String) {
        binding.previewViewStretch.visibility = View.GONE
        binding.ivAnnotatedStretch.visibility = View.GONE
        binding.btnShowExerciseGuide.visibility = View.GONE
        binding.cardLiveCoachBanner.visibility = View.GONE
        binding.cardStretchCoachPanel.visibility = View.GONE
        binding.cardExerciseGuideOverlay.visibility = View.GONE

        binding.cardProtectionLockOverlay.visibility = View.VISIBLE
        binding.tvLockBadgeStatus.text = statusBadge
        binding.tvLockReasonMessage.text =
            "$detailMessage\n\nAracınızın 120 kW DC yüksek hızlı şarj işlemi üst panelde güvenle devam etmektedir."
    }

    private fun initToneGenerator() {
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 95)
        } catch (_: Exception) {
        }
    }

    private fun setupListeners() {
        binding.btnBackFromStretch.setOnClickListener {
            navigateBackToHome()
        }

        binding.btnReturnHomeFromLock.setOnClickListener {
            navigateBackToHome()
        }

        binding.btnStartGuidedExercise.setOnClickListener {
            isGuideDismissed = true
            needsInitialCounterReset.set(true)
            binding.cardExerciseGuideOverlay.visibility = View.GONE
        }

        binding.btnShowExerciseGuide.setOnClickListener {
            isGuideDismissed = false
            binding.cardExerciseGuideOverlay.visibility = View.VISIBLE
        }

        binding.btnCompleteExerciseFallback.visibility =
            if (appPreferences.isPresentationDemoEnabled()) View.VISIBLE else View.GONE

        binding.btnCompleteExerciseFallback.setOnClickListener {
            if (appPreferences.isPresentationDemoEnabled()) {
                completeStretchExerciseAndAwardBonus()
            }
        }
    }

    private fun navigateBackToHome() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }

    private fun startDcChargingSimulation() {
        var batterySoc = START_BATTERY_SOC
        var deliveredKwh = 0.0
        binding.progressBatterySoc.progress = batterySoc
        binding.tvBatteryPercent.text = "%$batterySoc"

        chargingSimulationJob = lifecycleScope.launch {
            while (isActive && batterySoc < TARGET_BATTERY_SOC) {
                delay(1200L)
                batterySoc = (batterySoc + 1).coerceAtMost(TARGET_BATTERY_SOC)
                deliveredKwh += 0.75
                binding.progressBatterySoc.progress = batterySoc
                binding.tvBatteryPercent.text = "%$batterySoc"
                binding.tvChargePowerDetail.text = String.format(
                    Locale.US,
                    "120 kW DC • +%.1f kWh (Hedef %%80)",
                    deliveredKwh
                )
            }
        }
    }

    private fun checkPermissionAndStartCamera() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            startCameraForStretchCoach()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCameraForStretchCoach() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            cameraProvider = provider

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = binding.previewViewStretch.surfaceProvider
            }

            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(720, 960),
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
                        processStretchFrame(imageProxy)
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
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "Kamera başlatılamadı: ${e.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun processStretchFrame(imageProxy: ImageProxy) {
        val now = System.currentTimeMillis()
        if (!isGuideDismissed ||
            isExerciseCompleted.get() ||
            now - lastFrameSentAtMs < FRAME_INTERVAL_MS ||
            !isFrameInFlight.compareAndSet(false, true)
        ) {
            imageProxy.close()
            return
        }

        lastFrameSentAtMs = now
        val shouldReset = needsInitialCounterReset.get()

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
                    mode = MODE_STRETCH,
                    resetCounter = shouldReset
                )

                if (response.isSuccessful) {
                    if (shouldReset) {
                        needsInitialCounterReset.set(false)
                    }
                    val body = response.body()
                    if (body != null) {
                        val decodedBitmap = withContext(Dispatchers.Default) {
                            ImageProxyUtils.decodeBase64ToBitmap(body.annotatedImage)
                        }
                        withContext(Dispatchers.Main) {
                            if (!isFinishing && !isDestroyed && !isExerciseCompleted.get()) {
                                if (decodedBitmap != null) {
                                    binding.ivAnnotatedStretch.visibility = View.VISIBLE
                                    binding.ivAnnotatedStretch.setImageBitmap(decodedBitmap)
                                }
                                handleStretchResponse(body)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    if (!isFinishing && !isDestroyed && !isExerciseCompleted.get()) {
                        binding.ivAnnotatedStretch.visibility = View.GONE
                        binding.tvLiveCoachInstruction.text =
                            "AI Görüntü Servisine bağlanılıyor..."
                    }
                }
            } finally {
                isFrameInFlight.set(false)
            }
        }
    }

    private fun handleStretchResponse(body: AnalyzeResponse) {
        val repCount = body.metrics.repCount.coerceIn(0, TARGET_REPS)
        val angle = body.metrics.angle

        binding.tvStretchTitleCounter.text =
            "Mola Egzersizi: İki Kolunu Yukarı Kaldır ($repCount / $TARGET_REPS)"
        binding.progressStretchReps.progress = repCount

        val clampedProgress = angle.toInt().coerceIn(0, TARGET_ANGLE_DEG)
        binding.progressArmAngle.progress = clampedProgress
        binding.tvStretchAngleStatus.text = String.format(
            Locale.US,
            "Kol Kalkış Açısı: %.0f° / Hedef: %d°",
            angle,
            TARGET_ANGLE_DEG
        )

        binding.tvLiveCoachInstruction.text = body.message
        val bannerColorRes = when {
            body.message.startsWith("✓") || body.status == "COMPLETED" -> R.color.status_safe_green
            body.message.startsWith("↑") -> R.color.bluetech_electric_blue
            else -> R.color.status_warning_amber
        }
        val bannerColor = ContextCompat.getColor(this, bannerColorRes)
        binding.cardLiveCoachBanner.strokeColor = bannerColor
        binding.tvLiveCoachInstruction.setTextColor(bannerColor)

        if (repCount > lastRepCount) {
            lastRepCount = repCount
            if (repCount < TARGET_REPS) {
                playTone(ToneGenerator.TONE_PROP_BEEP, 180)
            }
        }

        if (body.status == "COMPLETED" || repCount >= TARGET_REPS) {
            completeStretchExerciseAndAwardBonus()
        }
    }

    private fun completeStretchExerciseAndAwardBonus() {
        if (!isExerciseCompleted.compareAndSet(false, true)) return

        cameraProvider?.unbindAll()
        binding.tvStretchTitleCounter.text =
            "Mola Egzersizi: İki Kolunu Yukarı Kaldır ($TARGET_REPS / $TARGET_REPS)"
        binding.progressStretchReps.progress = TARGET_REPS
        binding.progressArmAngle.progress = TARGET_ANGLE_DEG

        playTone(ToneGenerator.TONE_PROP_ACK, 380)

        val timestamp = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())
        val updatedBalance = appPreferences.addBonusSession(
            stationName = STATION_DISPLAY_NAME,
            dateTimeText = timestamp,
            bonusKwh = BONUS_REWARD_KWH,
            sessionCode = verifiedSessionCode
        )

        MaterialAlertDialogBuilder(this)
            .setTitle("Tebrikler! Mola Egzersizi Tamamlandı")
            .setMessage(
                "+2.0 kWh Bluetech Bonusu cüzdanınıza eklendi\n\n" +
                    "İstasyon: $STATION_DISPLAY_NAME\n" +
                    "Doğrulanan Oturum: #$verifiedSessionCode\n" +
                    String.format(Locale.US, "Güncel Cüzdan Bakiyesi: %.1f kWh\n", updatedBalance) +
                    "(Sonraki ≥20 kWh ücretli şarjınızda otomatik indirim olarak uygulanır.)"
            )
            .setCancelable(false)
            .setPositiveButton("Ana Ekrana Dön") { _, _ ->
                navigateBackToHome()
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
        chargingSimulationJob?.cancel()
        cameraProvider?.unbindAll()
        cameraExecutor.shutdown()
        try {
            toneGenerator?.release()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        private const val MODE_STRETCH = "STRETCH"
        private const val TARGET_REPS = 5
        private const val TARGET_ANGLE_DEG = 140
        private const val BONUS_REWARD_KWH = 2.0
        private const val START_BATTERY_SOC = 35
        private const val TARGET_BATTERY_SOC = 80
        private const val FRAME_INTERVAL_MS = 280L
        private const val STATION_DISPLAY_NAME = "Bluetech BT232 - 120 kW DC (Soket 1)"
        const val EXTRA_STATION_VERIFIED = "extra_station_verified"
        const val EXTRA_VERIFIED_SESSION_CODE = "extra_verified_session_code"
    }
}

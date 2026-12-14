package com.bluetech.smartcharge

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.bluetech.smartcharge.data.AppPreferences
import com.bluetech.smartcharge.databinding.ActivityReservationBinding
import com.bluetech.smartcharge.databinding.DialogStationHandshakeBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

/**
 * Ekran 3: Rezervasyon, İstasyon Varış ve Fiziksel BT232 OCPP Ünite Doğrulama Ekranı.
 * Kullanıcının evden/uzaktan sahte şarj başlatıp şirketi zarara uğratmasını engellemek için
 * fiziksel ünite ekranındaki tek kullanımlık OCPP eşleştirme kodu ve CCS2 kablo el sıkışması zorunludur.
 */
class ReservationActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReservationBinding
    private lateinit var appPreferences: AppPreferences
    private var reservationTimer: CountDownTimer? = null
    private var activeStationCode: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReservationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        appPreferences = AppPreferences(this)
        activeStationCode = appPreferences.generateSingleUseStationCode()
        binding.tvStationOtpPreview.text = activeStationCode

        populateDrivingScorecardIfAvailable()
        refreshEligibilityBanner()
        setupListeners()
        startFifteenMinuteCountdown()
    }

    private fun populateDrivingScorecardIfAvailable() {
        val fromDriving = intent.getBooleanExtra(EXTRA_FROM_DRIVING, false)
        if (!fromDriving) return

        val score = intent.getIntExtra(EXTRA_ATTENTION_SCORE, 92)
        val durationSec = intent.getLongExtra(EXTRA_DRIVE_DURATION_SEC, 0L)
        val fatigueCount = intent.getIntExtra(EXTRA_FATIGUE_COUNT, 1)
        val durationText = if (durationSec >= 60L) {
            "${durationSec / 60L} dk ${durationSec % 60L} sn"
        } else {
            "${durationSec} sn"
        }
        binding.tvDrivingScoreSummary.text =
            "● Sürüş Karnesi: Dikkat Skoru %$score • Süre: $durationText • Uyarı: $fatigueCount\n" +
                "(Pil tasarrufu için sürüş kamerası kapatıldı)"
    }

    private fun refreshEligibilityBanner() {
        val eligibility = appPreferences.checkBonusEligibility()
        val colorRes = if (eligibility.isEligible) {
            R.color.status_safe_green
        } else {
            R.color.status_warning_amber
        }
        val color = ContextCompat.getColor(this, colorRes)
        binding.tvEligibilityTitle.text = eligibility.statusBadgeText
        binding.tvEligibilityTitle.setTextColor(color)
        binding.tvEligibilityDetail.text = eligibility.detailMessage
        binding.cardBonusEligibilityInfo.strokeColor = color
    }

    private fun setupListeners() {
        binding.btnBackFromReservation.setOnClickListener {
            finish()
        }

        binding.btnOpenDirections.setOnClickListener {
            openStationInMaps()
        }

        // Doğrudan egzersize atlamak yerine fiziksel BT232 ünite & CCS2 kablo doğrulama adımını açar
        binding.btnArrivedStartCharge.setOnClickListener {
            showStationHandshakeDialog()
        }
    }

    private fun showStationHandshakeDialog() {
        val dialogBinding = DialogStationHandshakeBinding.inflate(layoutInflater)
        dialogBinding.tvSimulatedLcdHint.text =
            "Ünite LCD Ekran Simülasyonu: Kodu Aktar ($activeStationCode)"

        dialogBinding.tvSimulatedLcdHint.setOnClickListener {
            dialogBinding.etStationOtpInput.setText(activeStationCode)
            dialogBinding.tvHandshakeError.visibility = View.GONE
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnConfirmHandshakeStart.setOnClickListener {
            val isPlugConnected = dialogBinding.switchCcsCableConnected.isChecked
            val enteredOtp = dialogBinding.etStationOtpInput.text?.toString().orEmpty().trim()

            if (!isPlugConnected) {
                dialogBinding.tvHandshakeError.visibility = View.VISIBLE
                dialogBinding.tvHandshakeError.text =
                    "Şarj başlatılamadı: Önce CCS2 şarj kablosunu araca bağlayın."
                return@setOnClickListener
            }

            if (!appPreferences.verifyAndConsumeStationCode(enteredOtp)) {
                dialogBinding.tvHandshakeError.visibility = View.VISIBLE
                dialogBinding.tvHandshakeError.text =
                    "Hatalı ünite kodu! Fiziksel BT232 istasyonu başında olduğunuz doğrulanamadı."
                return@setOnClickListener
            }

            dialog.dismiss()
            reservationTimer?.cancel()

            val intent = Intent(this, StretchCoachActivity::class.java).apply {
                putExtra(StretchCoachActivity.EXTRA_STATION_VERIFIED, true)
                putExtra(StretchCoachActivity.EXTRA_VERIFIED_SESSION_CODE, "BT232-$enteredOtp")
            }
            startActivity(intent)
            finish()
        }

        dialog.show()
    }

    private fun startFifteenMinuteCountdown() {
        val fifteenMinutesMs = 15L * 60L * 1000L
        reservationTimer = object : CountDownTimer(fifteenMinutesMs, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val totalSeconds = millisUntilFinished / 1000L
                val minutes = totalSeconds / 60L
                val seconds = totalSeconds % 60L
                binding.tvReservationCountdown.text =
                    String.format(Locale.US, "%02d:%02d dk Kaldı", minutes, seconds)
            }

            override fun onFinish() {
                binding.tvReservationCountdown.text = "Süre Doldu"
            }
        }.start()
    }

    private fun openStationInMaps() {
        try {
            val geoUri = Uri.parse("geo:0,0?q=Bluetech+DC+Sarj+Istasyonu")
            startActivity(Intent(Intent.ACTION_VIEW, geoUri))
        } catch (_: Exception) {
            Toast.makeText(
                this,
                "Cihazda harita uygulaması bulunamadı.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onDestroy() {
        reservationTimer?.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_FROM_DRIVING = "extra_from_driving"
        const val EXTRA_ATTENTION_SCORE = "extra_attention_score"
        const val EXTRA_DRIVE_DURATION_SEC = "extra_drive_duration_sec"
        const val EXTRA_FATIGUE_COUNT = "extra_fatigue_count"
    }
}

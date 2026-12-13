package com.bluetech.smartcharge

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bluetech.smartcharge.data.AppPreferences
import com.bluetech.smartcharge.databinding.ActivityMainBinding
import com.bluetech.smartcharge.databinding.DialogRedeemBonusBinding
import com.bluetech.smartcharge.databinding.DialogServerSettingsBinding
import com.bluetech.smartcharge.databinding.ItemChargeHistoryBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var appPreferences: AppPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        appPreferences = AppPreferences(this)

        setupClickListeners()
        refreshWalletAndHistory()
        verifyServerSilently()
    }

    override fun onResume() {
        super.onResume()
        refreshWalletAndHistory()
    }

    private fun setupClickListeners() {
        // Sağ üstteki Ayarlar ikonu veya durum rozetine dokunulduğunda Ayarlar penceresini aç
        binding.btnOpenSettings.setOnClickListener {
            showSystemSettingsDialog()
        }
        binding.layoutConnectionBadge.setOnClickListener {
            showSystemSettingsDialog()
        }

        // Akıllı Sürüş Asistanını Başlat -> Ekran 2
        binding.btnStartDriving.setOnClickListener {
            startActivity(Intent(this, DrivingActivity::class.java))
        }

        // En yakın Bluetech BT232 istasyonunu haritada görüntüle
        binding.btnViewStationOnMap.setOnClickListener {
            try {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("geo:0,0?q=Bluetech+DC+Sarj+Istasyonu")
                    )
                )
            } catch (_: Exception) {
                Toast.makeText(this, "Cihazda harita uygulaması bulunamadı.", Toast.LENGTH_SHORT).show()
            }
        }

        // Doğrudan en yakın Bluetech BT232 ünitesini 15 dk rezerve et -> Ekran 3
        binding.btnQuickReserveStation.setOnClickListener {
            startActivity(Intent(this, ReservationActivity::class.java))
        }

        // Cüzdanda biriken kWh kredisini şarj faturasından mahsup et
        binding.btnRedeemWalletCredit.setOnClickListener {
            showRedeemBonusDialog()
        }
    }

    private fun refreshWalletAndHistory() {
        val balance = appPreferences.getBonusBalance()
        val history = appPreferences.getChargeHistory()
        val eligibility = appPreferences.checkBonusEligibility()
        val estimatedKm = (balance * 6.5).roundToInt()
        val completedStretchCount = history.count { it.bonusKwh > 0.0 }

        binding.tvBonusBalance.text = String.format(Locale.US, "%.1f kWh", balance)
        binding.tvEstimatedRange.text = "+$estimatedKm km"
        binding.tvTotalSessions.text = "$completedStretchCount Egzersiz"

        val badgeColorRes = if (eligibility.isEligible) {
            R.color.status_safe_green
        } else {
            R.color.status_warning_amber
        }
        binding.tvWalletEligibilityBadge.text = eligibility.statusBadgeText
        binding.tvWalletEligibilityBadge.setTextColor(ContextCompat.getColor(this, badgeColorRes))

        binding.containerHistoryList.removeAllViews()
        if (history.isEmpty()) {
            binding.cardEmptyHistory.visibility = View.VISIBLE
        } else {
            binding.cardEmptyHistory.visibility = View.GONE
            val inflater = LayoutInflater.from(this)
            for (record in history) {
                val itemBinding = ItemChargeHistoryBinding.inflate(
                    inflater,
                    binding.containerHistoryList,
                    false
                )
                itemBinding.tvHistoryStation.text = record.stationName
                val sessionTag = if (record.sessionCode.isNotBlank()) " • #${record.sessionCode}" else ""

                if (record.bonusKwh >= 0.0) {
                    itemBinding.tvHistoryDate.text =
                        "${record.dateTimeText}$sessionTag • Doğrulanmış 5/5"
                    itemBinding.tvHistoryReward.text =
                        String.format(Locale.US, "+%.1f kWh", record.bonusKwh)
                    itemBinding.tvHistoryReward.setTextColor(
                        ContextCompat.getColor(this, R.color.status_safe_green)
                    )
                } else {
                    itemBinding.tvHistoryDate.text =
                        "${record.dateTimeText}$sessionTag • Fatura İndirimi"
                    itemBinding.tvHistoryReward.text =
                        String.format(Locale.US, "-%.1f kWh", abs(record.bonusKwh))
                    itemBinding.tvHistoryReward.setTextColor(
                        ContextCompat.getColor(this, R.color.bluetech_electric_blue)
                    )
                }
                binding.containerHistoryList.addView(itemBinding.root)
            }
        }
    }

    private fun showSystemSettingsDialog() {
        val dialogBinding = DialogServerSettingsBinding.inflate(layoutInflater)
        dialogBinding.etDialogServerUrl.setText(appPreferences.getServerUrl())
        dialogBinding.switchDemoMode.isChecked = appPreferences.isPresentationDemoEnabled()

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnDialogTestConnection.setOnClickListener {
            val savedUrl = appPreferences.saveServerUrl(
                dialogBinding.etDialogServerUrl.text?.toString().orEmpty()
            )
            dialogBinding.etDialogServerUrl.setText(savedUrl)
            dialogBinding.btnDialogTestConnection.isEnabled = false
            dialogBinding.tvDialogHealthStatus.setTextColor(
                ContextCompat.getColor(this, R.color.status_warning_amber)
            )
            dialogBinding.tvDialogHealthStatus.text = "Sunucu kontrol ediliyor..."

            lifecycleScope.launch {
                val startTime = System.currentTimeMillis()
                val result = withContext(Dispatchers.IO) {
                    checkHealthEndpoint("$savedUrl/health")
                }
                val elapsedMs = System.currentTimeMillis() - startTime
                dialogBinding.btnDialogTestConnection.isEnabled = true

                if (result.first) {
                    updateConnectionBadge("Asistan Hazır", R.color.status_safe_green)
                    dialogBinding.tvDialogHealthStatus.setTextColor(
                        ContextCompat.getColor(this@MainActivity, R.color.status_safe_green)
                    )
                    dialogBinding.tvDialogHealthStatus.text =
                        "Bağlantı aktif ($elapsedMs ms) • Bluetech AI Servisi hazır."
                } else {
                    updateConnectionBadge("Çevrimdışı", R.color.status_danger_red)
                    dialogBinding.tvDialogHealthStatus.setTextColor(
                        ContextCompat.getColor(this@MainActivity, R.color.status_danger_red)
                    )
                    dialogBinding.tvDialogHealthStatus.text =
                        "Bağlantı kurulamadı: ${result.second}"
                }
            }
        }

        dialogBinding.btnResetCooldownDemo.setOnClickListener {
            appPreferences.resetCooldownAndDailyLimitForDemo()
            refreshWalletAndHistory()
            Toast.makeText(
                this,
                "4 saat bekleme kilidi ve günlük limit sunum için sıfırlandı.",
                Toast.LENGTH_SHORT
            ).show()
        }

        dialogBinding.btnResetWalletDemo.setOnClickListener {
            appPreferences.resetWalletAndHistoryForDemo()
            refreshWalletAndHistory()
            Toast.makeText(
                this,
                "Cüzdan bakiyesi (0.0 kWh) ve geçmiş kayıtlar sıfırlandı.",
                Toast.LENGTH_SHORT
            ).show()
        }

        dialogBinding.btnDialogSaveClose.setOnClickListener {
            val savedUrl = appPreferences.saveServerUrl(
                dialogBinding.etDialogServerUrl.text?.toString().orEmpty()
            )
            appPreferences.setPresentationDemoEnabled(dialogBinding.switchDemoMode.isChecked)
            dialog.dismiss()
            refreshWalletAndHistory()
            verifyServerSilently()
            Toast.makeText(this, "Ayarlar güncellendi ($savedUrl)", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun showRedeemBonusDialog() {
        val availableBalance = appPreferences.getBonusBalance()
        if (availableBalance <= 0.0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Kullanılabilir Kredi Bulunmuyor")
                .setMessage(
                    "Cüzdanınızda henüz hediye kWh kredisi yok.\n\n" +
                        "Bluetech BT232 DC şarj molasında 5 tekrarlı AI Esneme Koçu egzersizini tamamlayarak +2.0 kWh hediye enerji kazanabilirsiniz."
                )
                .setPositiveButton("Tamam", null)
                .show()
            return
        }

        val redeemBinding = DialogRedeemBonusBinding.inflate(layoutInflater)
        val unitPriceTl = 9.90
        var selectedChargeKwh = 25.0
        val usableCredit = minOf(availableBalance, 4.0)

        fun updateInvoicePreview(chargeKwh: Double) {
            selectedChargeKwh = chargeKwh
            val grossTl = chargeKwh * unitPriceTl
            val discountTl = usableCredit * unitPriceTl
            val netTl = (grossTl - discountTl).coerceAtLeast(0.0)

            redeemBinding.tvInvoiceGross.text =
                String.format(Locale.US, "%.1f kWh (₺%.2f)", chargeKwh, grossTl)
            redeemBinding.tvInvoiceDiscount.text =
                String.format(Locale.US, "-%.1f kWh (-₺%.2f)", usableCredit, discountTl)
            redeemBinding.tvInvoiceNetPayable.text =
                String.format(Locale.US, "₺%.2f", netTl)

            val activeColor = ContextCompat.getColor(this, R.color.bluetech_electric_blue)
            val textColor = ContextCompat.getColor(this, R.color.text_primary)

            listOf(
                redeemBinding.btnPkg25 to 25.0,
                redeemBinding.btnPkg40 to 40.0,
                redeemBinding.btnPkg60 to 60.0
            ).forEach { (btn, kwh) ->
                val isSelected = kwh == chargeKwh
                btn.setStrokeColorResource(
                    if (isSelected) R.color.bluetech_electric_blue else R.color.bluetech_border
                )
                btn.setTextColor(if (isSelected) activeColor else textColor)
            }
        }

        updateInvoicePreview(25.0)
        redeemBinding.btnPkg25.setOnClickListener { updateInvoicePreview(25.0) }
        redeemBinding.btnPkg40.setOnClickListener { updateInvoicePreview(40.0) }
        redeemBinding.btnPkg60.setOnClickListener { updateInvoicePreview(60.0) }

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(redeemBinding.root)
            .create()

        redeemBinding.btnConfirmRedeemPay.setOnClickListener {
            val nowText = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())
            val (usedKwh, newBalance) = appPreferences.redeemBonusOnPaidCharge(
                totalChargeKwh = selectedChargeKwh,
                dateTimeText = nowText
            )
            dialog.dismiss()
            refreshWalletAndHistory()

            val savedTl = usedKwh * unitPriceTl
            MaterialAlertDialogBuilder(this)
                .setTitle("Şarj Ödemesi Tamamlandı")
                .setMessage(
                    String.format(
                        Locale.US,
                        "%.0f kWh Bluetech DC şarj ödemenizden %.1f kWh hediye enerjiniz düşüldü.\n\n" +
                            "Sağlanan Tasarruf: ₺%.2f\n" +
                            "Kalan Cüzdan Bakiyesi: %.1f kWh",
                        selectedChargeKwh,
                        usedKwh,
                        savedTl,
                        newBalance
                    )
                )
                .setPositiveButton("Tamam", null)
                .show()
        }

        dialog.show()
    }

    private fun verifyServerSilently() {
        val baseUrl = appPreferences.getServerUrl()
        updateConnectionBadge("Kontrol Ediliyor", R.color.status_warning_amber)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                checkHealthEndpoint("$baseUrl/health")
            }
            if (result.first) {
                updateConnectionBadge("Asistan Hazır", R.color.status_safe_green)
            } else {
                updateConnectionBadge("Ağ Ayarı", R.color.status_danger_red)
            }
        }
    }

    private fun checkHealthEndpoint(healthUrl: String): Pair<Boolean, String> {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(healthUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("Accept", "application/json")
            }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                if (json.optString("status") == "ok") Pair(true, "ok")
                else Pair(false, "Geçersiz yanıt")
            } else {
                Pair(false, "HTTP $code")
            }
        } catch (e: Exception) {
            Pair(false, e.localizedMessage ?: "Zaman aşımı")
        } finally {
            connection?.disconnect()
        }
    }

    private fun updateConnectionBadge(text: String, colorRes: Int) {
        val color = ContextCompat.getColor(this, colorRes)
        binding.tvConnectionBadge.text = text
        binding.tvConnectionBadge.setTextColor(color)
        val dotDrawable = binding.viewConnectionDot.background.mutate()
        if (dotDrawable is GradientDrawable) {
            dotDrawable.setColor(color)
        }
    }
}

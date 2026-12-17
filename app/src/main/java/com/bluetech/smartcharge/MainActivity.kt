package com.bluetech.smartcharge

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bluetech.smartcharge.data.AppPreferences
import com.bluetech.smartcharge.data.BluetechCatalog
import com.bluetech.smartcharge.data.ChargerFinder
import com.bluetech.smartcharge.databinding.ActivityMainBinding
import com.bluetech.smartcharge.databinding.BottomSheetVehiclePickerBinding
import com.bluetech.smartcharge.databinding.DialogServerSettingsBinding
import com.bluetech.smartcharge.databinding.ItemChargeHistoryBinding
import com.bluetech.smartcharge.databinding.ItemVehiclePickerCardBinding
import com.bluetech.smartcharge.network.VehiclePhotoLoader
import com.bluetech.smartcharge.network.VisionApiClient
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var appPreferences: AppPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        appPreferences = AppPreferences(this)

        setupBottomNavigation()
        setupClickListeners()
        refreshAllTabs(animateVehicleStage = true)
        verifyServerSilently()
        lifecycleScope.launch {
            VehiclePhotoLoader.preloadAll(applicationContext)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAllTabs(animateVehicleStage = false)
    }

    private fun setupBottomNavigation() {
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            binding.scrollTabCockpit.visibility =
                if (item.itemId == R.id.nav_cockpit) View.VISIBLE else View.GONE
            binding.scrollTabStations.visibility =
                if (item.itemId == R.id.nav_stations) View.VISIBLE else View.GONE
            binding.scrollTabWallet.visibility =
                if (item.itemId == R.id.nav_wallet) View.VISIBLE else View.GONE

            binding.tvHeaderSubtitle.text = when (item.itemId) {
                R.id.nav_cockpit -> "Akıllı Sürüş & Araç Kokpiti"
                R.id.nav_stations -> "Yakındaki Gerçek Şarj Noktaları"
                R.id.nav_wallet -> "Bluetech Enerji Cüzdanı & Geçmiş"
                else -> "Akıllı Sürüş & Şarj Molası Asistanı"
            }
            true
        }
    }

    private fun setupClickListeners() {
        binding.btnOpenSettings.setOnClickListener {
            showSystemSettingsDialog()
        }
        binding.layoutConnectionBadge.setOnClickListener {
            showSystemSettingsDialog()
        }

        binding.btnChangeVehicle.setOnClickListener {
            showVehiclePickerDialog()
        }
        binding.tvSelectedVehicleName.setOnClickListener {
            showVehiclePickerDialog()
        }

        binding.btnStartDriving.setOnClickListener {
            startActivity(Intent(this, DrivingActivity::class.java))
        }

        binding.btnQuickFindChargers.setOnClickListener {
            ChargerFinder.openNearbyChargers(this)
        }
        binding.cardQuickNearestStation.setOnClickListener {
            ChargerFinder.openNearbyChargers(this)
        }
        binding.btnFindNearbyChargers.setOnClickListener {
            ChargerFinder.openNearbyChargers(this)
        }

        binding.btnClearHistory.setOnClickListener {
            showClearHistoryDialog()
        }
    }

    private fun showVehiclePickerDialog() {
        val sheetDialog = BottomSheetDialog(this)
        val pickerBinding = BottomSheetVehiclePickerBinding.inflate(layoutInflater)
        sheetDialog.setContentView(pickerBinding.root)

        val vehicles = BluetechCatalog.vehicles
        val current = appPreferences.getSelectedVehicle()
        val inflater = LayoutInflater.from(this)

        for (item in vehicles) {
            val cardBinding = ItemVehiclePickerCardBinding.inflate(
                inflater,
                pickerBinding.containerVehicleOptions,
                false
            )
            val isSelected = item.id == current.id

            cardBinding.viewVehiclePreviewThumb.setVehicle(
                newVehicle = item,
                isCompactPreview = true
            )
            cardBinding.tvOptionVehicleName.text = item.brandAndModel
            cardBinding.tvOptionColorAndDrive.text = item.exteriorColorName
            cardBinding.tvOptionSpecsLine.text = String.format(
                Locale.US,
                "%.1f kWh Batarya • Maks. %d kW DC",
                item.batteryCapacityKwh,
                item.maxDcPowerKw
            )

            cardBinding.tvOptionActiveBadge.visibility = if (isSelected) View.VISIBLE else View.GONE
            cardBinding.cardVehicleOptionRoot.strokeColor = ContextCompat.getColor(
                this,
                if (isSelected) R.color.bluetech_electric_blue else R.color.bluetech_border
            )

            cardBinding.cardVehicleOptionRoot.setOnClickListener {
                appPreferences.saveSelectedVehicle(item.id)
                sheetDialog.dismiss()
                refreshAllTabs(animateVehicleStage = true)
            }
            pickerBinding.containerVehicleOptions.addView(cardBinding.root)
        }

        sheetDialog.show()
    }

    private fun refreshAllTabs(animateVehicleStage: Boolean = false) {
        val vehicle = appPreferences.getSelectedVehicle()
        val balance = appPreferences.getBonusBalance()
        val history = appPreferences.getChargeHistory()
        val eligibility = appPreferences.checkBonusEligibility()
        val lastScore = appPreferences.getLastAttentionScore()
        val estimatedKm = (balance * vehicle.kmPerKwh).roundToInt()

        binding.tvSelectedVehicleName.text = vehicle.brandAndModel
        binding.tvSelectedVehicleSpecs.text = String.format(
            Locale.US,
            "%.1f kWh • Maks. %d kW DC",
            vehicle.batteryCapacityKwh,
            vehicle.maxDcPowerKw
        )
        binding.vehicleSimulationStage.setVehicle(
            newVehicle = vehicle,
            isCompactPreview = false,
            animateEntrance = animateVehicleStage
        )

        binding.gaugeCockpitMain.setGaugeData(
            percent = lastScore,
            valueText = "%$lastScore",
            label = "SON SÜRÜŞ DİKKAT SKORU",
            subCaption = "${vehicle.shortName} (${vehicle.batteryCapacityKwh} kWh)"
        )
        binding.tvCockpitKwhStat.text = String.format(Locale.US, "%.1f kWh", balance)
        binding.tvCockpitRangeStat.text = "+$estimatedKm km"

        binding.tvBonusBalance.text = String.format(Locale.US, "%.1f kWh", balance)
        binding.tvEstimatedRange.text = "+$estimatedKm km"
        binding.tvTotalSessions.text = "${history.size} Egzersiz"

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
            binding.btnClearHistory.visibility = View.GONE
        } else {
            binding.cardEmptyHistory.visibility = View.GONE
            binding.btnClearHistory.visibility = View.VISIBLE
            val inflater = LayoutInflater.from(this)
            for (record in history) {
                val itemBinding = ItemChargeHistoryBinding.inflate(
                    inflater,
                    binding.containerHistoryList,
                    false
                )
                itemBinding.tvHistoryStation.text = record.stationName
                val sessionTag = if (record.sessionCode.isNotBlank()) " • #${record.sessionCode}" else ""
                itemBinding.tvHistoryDate.text = "${record.dateTimeText}$sessionTag • 5/5 Egzersiz"
                itemBinding.tvHistoryReward.text =
                    String.format(Locale.US, "+%.1f kWh", record.bonusKwh)
                itemBinding.tvHistoryReward.setTextColor(
                    ContextCompat.getColor(this, R.color.status_safe_green)
                )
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
                    checkHealthWithRetrofit(savedUrl)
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
            refreshAllTabs()
            Toast.makeText(
                this,
                "4 saat bekleme kilidi ve günlük limit sunum için sıfırlandı.",
                Toast.LENGTH_SHORT
            ).show()
        }

        dialogBinding.btnResetWalletDemo.setOnClickListener {
            appPreferences.resetWalletAndHistoryForDemo()
            refreshAllTabs()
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
            refreshAllTabs()
            verifyServerSilently()
            Toast.makeText(this, "Ayarlar güncellendi ($savedUrl)", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun showClearHistoryDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Geçmiş Kayıtları Sıfırla")
            .setMessage("Geçmiş şarj ve mola egzersizi kayıtlarını nasıl temizlemek istersiniz?")
            .setPositiveButton("Yalnızca Geçmişi Temizle") { _, _ ->
                appPreferences.clearHistoryOnly()
                refreshAllTabs()
                Toast.makeText(this, "Geçmiş kayıt listesi temizlendi.", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Bakiye Dahil Tümünü Sıfırla") { _, _ ->
                appPreferences.resetWalletAndHistoryForDemo()
                refreshAllTabs()
                Toast.makeText(
                    this,
                    "Geçmiş kayıtlar ve cüzdan bakiyesi sıfırlandı.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun verifyServerSilently() {
        val baseUrl = appPreferences.getServerUrl()
        updateConnectionBadge("Kontrol...", R.color.status_warning_amber)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                checkHealthWithRetrofit(baseUrl)
            }
            if (result.first) {
                updateConnectionBadge("Asistan Hazır", R.color.status_safe_green)
            } else {
                updateConnectionBadge("Çevrimdışı", R.color.status_danger_red)
            }
        }
    }

    private suspend fun checkHealthWithRetrofit(baseUrl: String): Pair<Boolean, String> {
        return try {
            val response = VisionApiClient.getService(baseUrl).checkHealth()
            if (response.isSuccessful && response.body()?.status == "ok") {
                Pair(true, "ok")
            } else {
                Pair(false, "HTTP ${response.code()}")
            }
        } catch (e: Exception) {
            Pair(false, e.localizedMessage ?: "Zaman aşımı")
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

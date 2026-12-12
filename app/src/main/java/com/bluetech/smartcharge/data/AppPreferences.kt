package com.bluetech.smartcharge.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

data class ChargeHistoryRecord(
    val stationName: String,
    val dateTimeText: String,
    val bonusKwh: Double,
    val sessionCode: String = ""
)

data class BonusEligibility(
    val isEligible: Boolean,
    val statusBadgeText: String,
    val detailMessage: String,
    val todayUsedCount: Int
)

/**
 * Bluetech cüzdan bakiyesi, geçmiş şarj kayıtları ve suistimal önleme (Anti-Fraud)
 * ticari güvenlik kurallarını kalıcı olarak yöneten sınıf:
 * 1) Tek kullanımlık BT232 OCPP istasyon eşleştirme kodu (evden sahte şarjı engeller),
 * 2) Mola ödülleri arası 4 saat bekleme süresi (Cooldown),
 * 3) Günlük maksimum 2 ödüllü mola sınırı (maks. 4.0 kWh / gün),
 * 4) Sonraki >=20 kWh ücretli Bluetech şarjında indirim kredisi modeli.
 */
class AppPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getServerUrl(): String {
        return prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
    }

    fun saveServerUrl(rawUrl: String): String {
        val cleaned = normalizeUrl(rawUrl)
        prefs.edit().putString(KEY_SERVER_URL, cleaned).apply()
        return cleaned
    }

    fun getBonusBalance(): Double {
        return prefs.getFloat(KEY_BONUS_KWH, 0.0f).toDouble()
    }

    fun isPresentationDemoEnabled(): Boolean {
        return prefs.getBoolean(KEY_DEMO_MODE, false)
    }

    fun setPresentationDemoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEMO_MODE, enabled).apply()
    }

    /**
     * Fiziksel Bluetech BT232 ünite ekranında beliren tek kullanımlık 4 haneli OCPP eşleştirme kodunu üretir.
     */
    fun generateSingleUseStationCode(): String {
        val code = Random.nextInt(1000, 9999).toString()
        prefs.edit()
            .putString(KEY_ACTIVE_OTP_CODE, code)
            .putBoolean(KEY_OTP_CONSUMED, false)
            .apply()
        return code
    }

    /**
     * Girilen istasyon kodunu doğrular ve tek kullanımlık olarak tüketir (aynı kod tekrar kullanılamaz).
     */
    fun verifyAndConsumeStationCode(inputCode: String): Boolean {
        val expected = prefs.getString(KEY_ACTIVE_OTP_CODE, null) ?: return false
        val alreadyConsumed = prefs.getBoolean(KEY_OTP_CONSUMED, true)
        if (alreadyConsumed || inputCode.trim() != expected) {
            return false
        }
        prefs.edit().putBoolean(KEY_OTP_CONSUMED, true).apply()
        return true
    }

    /**
     * Kullanıcının şu an yeni bir +2.0 kWh mola bonusu kazanmaya uygun olup olmadığını kontrol eder.
     */
    fun checkBonusEligibility(): BonusEligibility {
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val storedDay = prefs.getString(KEY_DAILY_DATE, "") ?: ""
        val todayCount = if (storedDay == todayKey) prefs.getInt(KEY_DAILY_COUNT, 0) else 0

        if (isPresentationDemoEnabled()) {
            return BonusEligibility(
                isEligible = true,
                statusBadgeText = "Sunum Modu Aktif (Bugün: $todayCount/$MAX_DAILY_SESSIONS)",
                detailMessage = "Sunum/Jüri modu açık olduğu için bekleme süresi kısıtı devre dışı.",
                todayUsedCount = todayCount
            )
        }

        if (todayCount >= MAX_DAILY_SESSIONS) {
            return BonusEligibility(
                isEligible = false,
                statusBadgeText = "Günlük Limit Doldu ($MAX_DAILY_SESSIONS/$MAX_DAILY_SESSIONS)",
                detailMessage = "Suistimal koruması gereği bir günde en fazla $MAX_DAILY_SESSIONS şarj molası bonusu (+4.0 kWh) kazanılabilir.",
                todayUsedCount = todayCount
            )
        }

        val lastBonusAt = prefs.getLong(KEY_LAST_BONUS_EPOCH_MS, 0L)
        val elapsedMs = System.currentTimeMillis() - lastBonusAt
        if (lastBonusAt > 0L && elapsedMs < COOLDOWN_DURATION_MS) {
            val remainingMin = ((COOLDOWN_DURATION_MS - elapsedMs) / 60_000L).coerceAtLeast(1L)
            val hours = remainingMin / 60L
            val mins = remainingMin % 60L
            val timeText = if (hours > 0) "${hours} sa ${mins} dk" else "${mins} dk"
            return BonusEligibility(
                isEligible = false,
                statusBadgeText = "Koruma Aktif • $timeText Kaldı",
                detailMessage = "Arka arkaya sahte bonus kazanımını önlemek için iki ödüllü şarj molası arasında 4 saat bekleme kuralı uygulanır (Kalan: $timeText).",
                todayUsedCount = todayCount
            )
        }

        return BonusEligibility(
            isEligible = true,
            statusBadgeText = "Mola Ödülü Hakkı Açık ($todayCount/$MAX_DAILY_SESSIONS)",
            detailMessage = "Doğrulanmış BT232 DC şarj oturumunda 5/5 egzersiz ile +2.0 kWh kazanabilirsiniz.",
            todayUsedCount = todayCount
        )
    }

    fun getChargeHistory(): List<ChargeHistoryRecord> {
        val rawJson = prefs.getString(KEY_HISTORY_JSON, "[]") ?: "[]"
        val records = mutableListOf<ChargeHistoryRecord>()
        try {
            val array = JSONArray(rawJson)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                records.add(
                    ChargeHistoryRecord(
                        stationName = obj.optString("station", "Bluetech BT232 (120 kW DC)"),
                        dateTimeText = obj.optString("date", ""),
                        bonusKwh = obj.optDouble("bonus", 2.0),
                        sessionCode = obj.optString("session_code", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return records
    }

    fun addBonusSession(
        stationName: String,
        dateTimeText: String,
        bonusKwh: Double = 2.0,
        sessionCode: String = ""
    ): Double {
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val storedDay = prefs.getString(KEY_DAILY_DATE, "") ?: ""
        val currentDailyCount = if (storedDay == todayKey) prefs.getInt(KEY_DAILY_COUNT, 0) else 0

        val newBalance = getBonusBalance() + bonusKwh
        val currentList = getChargeHistory().toMutableList()
        currentList.add(0, ChargeHistoryRecord(stationName, dateTimeText, bonusKwh, sessionCode))

        val array = JSONArray()
        for (item in currentList) {
            val obj = JSONObject()
            obj.put("station", item.stationName)
            obj.put("date", item.dateTimeText)
            obj.put("bonus", item.bonusKwh)
            obj.put("session_code", item.sessionCode)
            array.put(obj)
        }

        prefs.edit()
            .putFloat(KEY_BONUS_KWH, newBalance.toFloat())
            .putString(KEY_HISTORY_JSON, array.toString())
            .putLong(KEY_LAST_BONUS_EPOCH_MS, System.currentTimeMillis())
            .putString(KEY_DAILY_DATE, todayKey)
            .putInt(KEY_DAILY_COUNT, currentDailyCount + 1)
            .apply()

        return newBalance
    }

    /**
     * En az 20 kWh ücretli şarj işleminde cüzdandaki birikmiş hediye kWh kredisini faturadan mahsup eder.
     * Döndürülen Pair: (kullanılanKrediKwh, kalanYeniBakiyeKwh)
     */
    fun redeemBonusOnPaidCharge(totalChargeKwh: Double, dateTimeText: String): Pair<Double, Double> {
        val currentBalance = getBonusBalance()
        if (totalChargeKwh < 20.0 || currentBalance <= 0.0) {
            return Pair(0.0, currentBalance)
        }

        // Tek faturada en fazla 4.0 kWh veya mevcut bakiye kadar indirim uygulanır
        val usedCredit = minOf(currentBalance, 4.0)
        val newBalance = (currentBalance - usedCredit).coerceAtLeast(0.0)
        val invoiceCode = "INV-${Random.nextInt(1000, 9999)}"

        val currentList = getChargeHistory().toMutableList()
        currentList.add(
            0,
            ChargeHistoryRecord(
                stationName = String.format(Locale.US, "BT232 Şarj Ödemesi (%.0f kWh)", totalChargeKwh),
                dateTimeText = dateTimeText,
                bonusKwh = -usedCredit,
                sessionCode = invoiceCode
            )
        )

        val array = JSONArray()
        for (item in currentList) {
            val obj = JSONObject()
            obj.put("station", item.stationName)
            obj.put("date", item.dateTimeText)
            obj.put("bonus", item.bonusKwh)
            obj.put("session_code", item.sessionCode)
            array.put(obj)
        }

        prefs.edit()
            .putFloat(KEY_BONUS_KWH, newBalance.toFloat())
            .putString(KEY_HISTORY_JSON, array.toString())
            .apply()

        return Pair(usedCredit, newBalance)
    }

    /**
     * Hocaya sunum sırasında bekleme süresini ve günlük sayacı sıfırlayarak yeni yolculuk simüle eder.
     */
    fun resetCooldownAndDailyLimitForDemo() {
        prefs.edit()
            .remove(KEY_LAST_BONUS_EPOCH_MS)
            .remove(KEY_DAILY_DATE)
            .remove(KEY_DAILY_COUNT)
            .apply()
    }

    /**
     * Sunum öncesi cüzdanı ve geçmişi sıfırdan (0.0 kWh) başlatmak için yardımcı metod.
     */
    fun resetWalletAndHistoryForDemo() {
        prefs.edit()
            .putFloat(KEY_BONUS_KWH, 0.0f)
            .putString(KEY_HISTORY_JSON, "[]")
            .remove(KEY_LAST_BONUS_EPOCH_MS)
            .remove(KEY_DAILY_DATE)
            .remove(KEY_DAILY_COUNT)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "bluetech_smart_charge_prefs"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_BONUS_KWH = "bonus_kwh"
        private const val KEY_HISTORY_JSON = "history_json"
        private const val KEY_DEMO_MODE = "presentation_demo_mode"
        private const val KEY_ACTIVE_OTP_CODE = "active_station_otp_code"
        private const val KEY_OTP_CONSUMED = "active_station_otp_consumed"
        private const val KEY_LAST_BONUS_EPOCH_MS = "last_bonus_epoch_ms"
        private const val KEY_DAILY_DATE = "daily_bonus_date"
        private const val KEY_DAILY_COUNT = "daily_bonus_count"

        const val MAX_DAILY_SESSIONS = 2
        const val COOLDOWN_DURATION_MS = 4L * 60L * 60L * 1000L // 4 Saat
        const val DEFAULT_SERVER_URL = "http://192.168.1.35:8000"

        fun normalizeUrl(rawUrl: String): String {
            var trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) {
                return DEFAULT_SERVER_URL
            }
            if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                trimmed = "http://$trimmed"
            }
            return trimmed
        }
    }
}

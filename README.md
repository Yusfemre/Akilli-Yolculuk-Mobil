# Bluetech Charge — Akıllı Yolculuk ve Şarj Molası Asistanı (`mobile-app`)

Elektrikli araç şarj istasyonu üreticisi **Bluetech Charge** (**BT232 120 kW DC** yüksek hızlı şarj ekosistemi) için geliştirilen ortak final projesinin **Kotlin Android Mobil Uygulamasıdır**.

> **Not:** Uygulama, görüntü işleme analizleri için aynı yerel ağ (Wi-Fi / Telefon Hotspot) üzerinde çalışan **Python FastAPI Görüntü İşleme Servisi (`bluetech-vision-service`)** ile `Retrofit2` üzerinden haberleşir.

---

## 1. Kullanılan Teknolojiler ve Mimari

- **Dil & Arayüz:** Kotlin, Material 3 (Bluetech Kurumsal Koyu Lacivert `#080E1E` & Elektrik Mavisi `#00A8E8` Tasarım Dili), ViewBinding
- **Kamera & Çoklu Görev:** AndroidX CameraX (`Preview` + `ImageAnalysis`), Android **Picture-in-Picture (PiP)** Harita Üstü Yüzen Pencere Modu
- **Ağ & Asenkron İşleme:** Retrofit2, OkHttp3, Gson, Kotlin Coroutines (`Dispatchers.IO` & `Dispatchers.Default`)
- **Kalıcı Veri & Güvenlik:** `SharedPreferences` tabanlı Enerji Cüzdanı, Fatura Mahsup Motoru ve 4 Katmanlı OCPP Suistimal Koruması

```text
mobile-app/
  ├── app/src/main/java/com/bluetech/smartcharge/
  │     ├── SplashActivity.kt         # Kurumsal Bluetech Charge açılış ekranı
  │     ├── MainActivity.kt           # Ekran 1: Enerji Cüzdanı, Fatura Mahsubu, En Yakın İstasyon ve Ayarlar
  │     ├── DrivingActivity.kt        # Ekran 2: Canlı Sürüş, PiP Harita Modu, Sürüş Karnesi ve Temassız Onay
  │     ├── ReservationActivity.kt    # Ekran 3: 15 dk BT232 Rezervasyon, Soket Yoğunluğu ve OCPP Ünite Doğrulama
  │     ├── StretchCoachActivity.kt   # Ekran 4: 120 kW DC Şarj Simülasyonu ve Rehberli Canlı AI Esneme Koçu
  │     ├── data/AppPreferences.kt    # Kalıcı bakiye, 4 saat bekleme kilidi, günlük limit ve OCPP kod motoru
  │     └── network/                  # VisionApiService, VisionApiClient ve tek geçişli HD ImageProxyUtils
  └── build.gradle.kts
```

---

## 2. Ekran Akışı ve Temel Özellikler

1. **Kurumsal Açılış (`SplashActivity`) & Ana Kontrol Panosu (`MainActivity`):**
   - Kalıcı **Bluetech Enerji Cüzdanı** (`kWh` bakiyesi, kazanılan tahmini menzil `+km`, tamamlanan mola sayısı).
   - **Şarj Ödemesinde Hediye Krediyi Kullan:** `25 / 40 / 60 kWh` DC şarj paketlerinde biriken hediye enerjinin faturadan canlı düşülmesi ve ekstre kaydı.
   - Sağ üst **⚙ Ayarlar** penceresinden Python sunucu IP/Port yapılandırması ve canlı `/health` doğrulaması.
2. **Canlı Sürüş Kokpiti, Harita Üstü PiP ve Temassız Onay (`DrivingActivity`):**
   - Saniyede ~3.5 kare `640px` HD JPEG akışı ile canlı göz/esneme takibi ve **Sürüş Dikkat Skoru (%)** hesabı.
   - **Harita ile Kullan (Picture-in-Picture):** Google Haritalar veya Yandex Navigasyon tam ekran açıkken köşede sürüklenebilir küçük pencere olarak kesintisiz kamera ve el hareketi takibi.
   - Yorgunluk algılandığında sesli uyarı ile ekran değişmeden **10 sn geri sayımlı Temassız Onay Kartı** açılır ve mod otomatik `DRIVING → GESTURE` olur (**👍 Başparmak Yukarı = Rezerve Et**, **✋ Açık El = Ertele**).
   - Sürüş sonunda sürücüye **Yolculuk Sürüş Güvenlik Karnesi** sunulur.
3. **İstasyon Rezervasyonu ve Fiziksel OCPP Ünite Eşleştirme (`ReservationActivity`):**
   - Pil ve işlemci tasarrufu için sürüş kamerası bu ekranda tamamen kapatılır.
   - `Bluetech BT232 - 120 kW DC - Soket 1 - 15 dk Rezerve` kartı, anlık soket durumu, tahmini varış/şarj süresi ve harita yol tarifi sunulur.
   - Şarj başlatılırken **CCS2 kablo el sıkışması** ve **4 haneli tek kullanımlık BT232 ünite OCPP kodu** doğrulanır.
4. **120 kW DC Şarj Konsolu ve Rehberli AI Esneme Koçu (`StretchCoachActivity`):**
   - Üst panelde `%35 → %80` canlı batarya dolum simülasyonu çalışırken görsel **Egzersiz Rehberi**, **Canlı Kol Kalkış Açısı Barı (`0°–140°`)** ve adım adım koç yönergeleriyle 5 tekrar sayılır.
   - `5 / 5` tekrar tamamlandığında kamera kapanır, `+2.0 kWh` cüzdana kalıcı olarak eklenir ve Ana Panoya dönülür.

---

## 3. Suistimal Önleme (4 Katmanlı Anti-Fraud Koruması)

1. **Tek Kullanımlık Fiziksel BT232 OCPP Kodu + CCS2 Kablo Doğrulaması:** Evden/uzaktan sahte şarj başlatılmasını engeller.
2. **4 Saatlik Mola Bekleme Kilidi & Günlük Maksimum 2 Mola Limiti:** Mola ödülü alındıktan sonra 4 saat boyunca veya günlük limit (`2/2`) dolduğunda ödüllü egzersiz ekranı kilitlenir (`Ödüllü Mola Egzersizi Kilitli`).
3. **`≥ 20 kWh` Ücretli Şarj İndirim Modeli:** Hediye enerji nakde çevrilemez; sonraki ücretli şarj faturasından mahsup edilir.
4. **Jüri / Sunum Araçları:** Ders sunumunda tüm akışı beklemeksizin gösterebilmek için **⚙ Ayarlar** penceresinde **"Kilidi Sıfırla"**, **"Cüzdanı Sıfırla"** ve **"Sunum Test Kontrolleri"** araçları yer alır.

---

## 4. Kurulum ve Çalıştırma

1. Python görüntü işleme servisini (`bluetech-vision-service`) aynı Wi-Fi veya Telefon Hotspot ağındaki bilgisayarda başlatın (`http://0.0.0.0:8000`).
2. **Android Studio** ile `mobile-app` klasörünü açın, Gradle senkronizasyonunu tamamlayın ve gerçek Android cihaza veya emülatöre **Run (▶)** ile yükleyin.
3. Ana Ekran sağ üstteki **⚙ Ayarlar** ikonuna dokunup bilgisayarın IPv4 adresini (`http://192.168.x.x:8000`) girin ve **"Sunucu Bağlantısını Doğrula (/health)"** butonuna basın.

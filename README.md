# Bluetech Charge — Akıllı Yolculuk ve Şarj Molası Asistanı (`mobile-app`)

Elektrikli araç şarj istasyonu üreticisi **Bluetech Charge** (**BT232 120 kW DC** hızlı şarj ekosistemi) için geliştirilen **Kotlin Android Mobil Uygulamasıdır**.

Uygulama, **cihaz içi yapay zeka (`MediaPipe Tasks Vision`)** sayesinde tüm sürücü yorgunluğu, temassız el hareketi ve esneme koçu analizlerini doğrudan telefon üzerinde gerçekleştirerek bağımsız bir APK olarak çalışır.

---

## 1. Kullanılan Teknolojiler ve Mimari

- **Dil & Arayüz:** Kotlin, Material 3 (`Ana Sayfa • İstasyonlar • Cüzdan` 3 sekmeli yapı, Koyu Lacivert `#080E1E` & Elektrik Mavisi `#00A8E8` tema), ViewBinding
- **Cihaz İçi Görüntü İşleme (`vision/`):** Google MediaPipe Tasks Vision (`FaceLandmarker`, `HandLandmarker`, `PoseLandmarker`) ve Google ML Kit Subject Segmentation (gerçek araç fotoğraflarının arka planını şeffaflaştırma)
- **Kamera & Çoklu Görev:** AndroidX CameraX (`Preview` + `ImageAnalysis`), Android **Picture-in-Picture (PiP)** Harita Üstü Küçük Pencere Modu
- **Ağ & Veri Yönetimi:** Retrofit2, OkHttp3, Kotlin Coroutines, `SharedPreferences` kalıcı veri katmanı

```text
mobile-app/
  ├── app/src/main/java/com/bluetech/smartcharge/
  │     ├── SplashActivity.kt              # Bluetech Charge açılış ekranı
  │     ├── MainActivity.kt                # 3 Sekmeli Ana Ekran (Ana Sayfa • İstasyonlar • Cüzdan)
  │     ├── DrivingActivity.kt             # Canlı Sürüş, Kırmızı Kenar Uyarısı, PiP Harita Modu ve Temassız Onay
  │     ├── ReservationActivity.kt         # BT232 (120 kW DC) 15 dk Rezervasyon ve Ünite Kodu Simülasyonu
  │     ├── StretchCoachActivity.kt        # 120 kW DC Şarj Simülasyonu ve 5 Tekrarlı AI Esneme Koçu
  │     ├── vision/
  │     │     ├── LocalVisionEngine.kt     # Aktif moda göre yalnızca ilgili MediaPipe modelini çalıştıran motor
  │     │     ├── ModelAssetManager.kt     # MediaPipe .task modellerini indirip cihaz hafızasına önbellekleyen yönetici
  │     │     ├── FatigueAnalyzer.kt       # DRIVING modu: Öklid EAR (1.5 sn) ve MAR (2.0 sn) yorgunluk analizi
  │     │     ├── GestureAnalyzer.kt       # GESTURE modu: 21 el eklem noktasıyla Başparmak / Açık El analizi
  │     │     └── StretchAnalyzer.kt       # STRETCH modu: atan2 kol kalkış açısı, hedef çizgisi ve 5 tekrar sayacı
  │     ├── ui/
  │     │     ├── EvVehicleSimulationView.kt     # Arka planı şeffaf gerçek araç görseli ve parmakla sağa-sola çevirme
  │     │     └── NeonCircularGaugeView.kt       # Dairesel dikkat skoru ve batarya dolum kadranı
  │     ├── data/
  │     │     ├── BluetechCatalog.kt       # Elektrikli araç profilleri (Togg T10X, Tesla Model Y, Megane E-Tech)
  │     │     ├── ChargerFinder.kt         # Google Haritalar üzerinden gerçek şarj istasyonu ve ağ filtreleme
  │     │     └── AppPreferences.kt        # Kalıcı cüzdan bakiyesi, bonus kullanımı, geçmiş ve suistimal koruması
  │     └── network/                       # VehiclePhotoLoader, VisionApiService, VisionApiClient, ImageProxyUtils
  └── app/build.gradle.kts
```

---

## 2. Ekran Akışı ve Temel Özellikler

1. **3 Sekmeli Ana Ekran (`MainActivity`):**
   - **Ana Sayfa:** Seçilebilir elektrikli araç modelleri (*Togg T10X V2 Uzun Menzil*, *Tesla Model Y Long Range*, *Renault Megane E-Tech*), arka planı ML Kit ile otomatik şeffaflaştırılan ve parmakla sağa-sola çevrilebilen **gerçek araç görseli**, **Son Sürüş Dikkat Skoru Kadranı**, cüzdan bakiyesi (`kWh`), menzil katkısı (`+km`) ve **Sürüş Modunu Başlat** butonu.
   - **İstasyonlar Sekmesi:**
     - **DC Şarj Planlayıcı:** Mevcut batarya yüzdesine (`%10 – %75 → %80`) ve seçili aracın batarya kapasitesine göre `BT232 120 kW DC` üzerinde tahmini şarj süresini (`~dk`), dolacak enerjiyi (`+kWh`) ve ek menzili (`+km`) canlı hesaplar.
     - **Gerçek Şarj Noktaları & Ağ Filtresi:** Telefonun harita uygulamasında en yakın **DC Hızlı Şarj** noktalarını veya doğrudan **`Trugo`**, **`ZES`**, **`Eşarj`** ve **`Aksa Şarj`** istasyonlarını açar.
     - **Doğrudan BT232 Şarj Molası:** Sürüş modunu beklemeden doğrudan rezervasyon ve mola egzersizi akışını başlatır.
   - **Cüzdan Sekmesi:** Kalıcı **Bluetech Enerji Cüzdanı (`kWh`)**, kazanılan bakiyeyi şarjdan düşmeyi sağlayan **"Bonusu Şarjda Kullan"** penceresi, geçmiş işlem kayıtları ve **"Geçmişi Sıfırla"** özelliği.
2. **Canlı Sürüş ve Temassız El Onayı (`DrivingActivity`):**
   - Ön kameradan canlı göz kapalılığı (`EAR < 0.20`, `1.5 sn`) ve esneme (`MAR > 0.60`, `2.0 sn`) analizi ile anlık **Odak Skoru (%)** takibi.
   - **Harita ile Kullan (Picture-in-Picture):** Google Haritalar veya Yandex Navigasyon açıkken köşede küçük pencere olarak kesintisiz çalışma.
   - Yorgunluk algılandığında sesli uyarı ve kırmızı kenar uyarısı devreye girer; ekran değişmeden **10 sn geri sayımlı Temassız Onay Kartı** açılır ve mod otomatik `DRIVING → GESTURE` olur (**👍 Başparmak Yukarı = Rezerve Et**, **✋ Açık El = Ertele**).
3. **BT232 Rezervasyon ve Ünite Doğrulama (`ReservationActivity`):**
   - Pil tasarrufu için sürüş kamerası kapatılır; `Bluetech BT232 - 120 kW DC - Soket 1 - 15 dk Rezerve` kartı ve geri sayım gösterilir.
   - **İstasyona Vardım - Şarjı Başlat** adımında CCS2 kablo bağlantısı ve 4 haneli tek kullanımlık ünite ekranı kod simülasyonu doğrulanır.
4. **120 kW DC Şarj ve Canlı AI Esneme Koçu (`StretchCoachActivity`):**
   - Üst konsolda `%35 → %80` canlı batarya dolum simülasyonu çalışırken, kamerada hedef yükseklik çizgisi ve kol kalkış açısı (`0°–140°`) gösterilir.
   - `5 / 5` tekrar tamamlandığında `+2.0 kWh` Bluetech bonusu cüzdana kalıcı olarak eklenir (arka arkaya sahte kazanımı önlemek için 4 saat mola bekleme kuralı ve günlük 2 ödül sınırı bulunur; sunum testi için Ayarlar menüsünden sıfırlanabilir).

---

## 3. Kurulum ve APK Oluşturma

1. **Android Studio** ile `mobile-app` klasörünü açın ve **Sync Project with Gradle Files** işleminin tamamlanmasını bekleyin.
2. Doğrudan bağlı telefonda çalıştırmak için **Run `app` (▶)** tuşuna basın veya bağımsız kurulum dosyası üretmek için **Build → Generate App Bundles or APKs → Generate APKs** menüsünü kullanın (`app/build/outputs/apk/debug/app-debug.apk`).
3. Uygulamanın ilk açılışında telefonun internet bağlantısı açıkken üstteki durum rozeti birkaç saniye içinde yeşil **"Asistan Hazır"** konumuna geçer; MediaPipe modelleri ve şeffaf araç görselleri telefon hafızasına kaydedildikten sonra uygulama bilgisayar veya kablo bağlantısı olmadan bağımsız çalışır.

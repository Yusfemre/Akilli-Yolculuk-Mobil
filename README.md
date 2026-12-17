# Bluetech Charge — Akıllı Yolculuk ve Şarj Molası Asistanı (`mobile-app`)

Elektrikli araç şarj istasyonu üreticisi **Bluetech Charge** (**BT232 120 kW DC** yüksek hızlı şarj ekosistemi) için geliştirilen ortak final projesinin **Kotlin Android Mobil Uygulamasıdır**.

> **Not:** Uygulama, görüntü işleme analizleri için aynı yerel ağ (Wi-Fi / Telefon Hotspot) veya USB (`adb reverse tcp:8000 tcp:8000`) üzerinde çalışan **Python FastAPI Görüntü İşleme Servisi (`Akilli-Yolculuk-Goruntu`)** ile `Retrofit2` üzerinden haberleşir.

---

## 1. Kullanılan Teknolojiler ve Mimari

- **Dil & Arayüz:** Kotlin, Material 3 (3 Sekmeli `BottomNavigationView`: `Kokpit • İstasyonlar • Cüzdan`, Koyu Lacivert `#080E1E` & Elektrik Mavisi `#00A8E8` Tasarım Dili), XML Vektör Araç Görselleri, ViewBinding
- **Kamera & Çoklu Görev:** AndroidX CameraX (`Preview` + `ImageAnalysis`), Android **Picture-in-Picture (PiP)** Harita Üstü Küçük Pencere Modu
- **Ağ & Asenkron İşleme:** Retrofit2, OkHttp3, Gson, Kotlin Coroutines (`Dispatchers.IO` & `Dispatchers.Default`)
- **Kalıcı Veri & Güvenlik:** `SharedPreferences` tabanlı Araç Profili, Bluetech Enerji Cüzdanı, Tek Kullanımlık Ünite Kodu Simülasyonu ve Mola Bekleme Koruması

```text
mobile-app/
  ├── app/src/main/java/com/bluetech/smartcharge/
  │     ├── SplashActivity.kt              # Kurumsal Bluetech Charge açılış ekranı
  │     ├── MainActivity.kt                # 3 Sekmeli Ana Ekran (Kokpit • İstasyonlar • Cüzdan)
  │     ├── DrivingActivity.kt             # Canlı Sürüş, Kırmızı Kenar Uyarısı, PiP Harita Modu ve Temassız Onay
  │     ├── ReservationActivity.kt         # BT232 (120 kW DC) 15 dk Rezervasyon ve Ünite Ekranı Simülasyonu
  │     ├── StretchCoachActivity.kt        # 120 kW DC Şarj Simülasyonu ve 5 Tekrarlı AI Esneme Koçu
  │     ├── ui/
  │     │     ├── EvVehicleSimulationView.kt     # Seçili araca göre XML vektör araç görseli ve sürüş girişi animasyonu
  │     │     └── NeonCircularGaugeView.kt       # Parlayan neon dairesel batarya & dikkat kadranı
  │     ├── data/
  │     │     ├── BluetechCatalog.kt       # Elektrikli araç profilleri (batarya kapasitesi ve tüketim katsayıları)
  │     │     ├── ChargerFinder.kt         # Gerçek Google Haritalar üzerinden yakındaki şarj istasyonu arama
  │     │     └── AppPreferences.kt        # Kalıcı cüzdan bakiyesi, geçmiş kayıtlar ve ünite kod kontrolü
  │     └── network/                       # VisionApiService, VisionApiClient ve ImageProxyUtils
  └── build.gradle.kts
```

---

## 2. Ekran Akışı ve Temel Özellikler

1. **3 Sekmeli Ana Ekran (`MainActivity`):**
   - **Kokpit Sekmesi:** Seçilebilir elektrikli araç modelleri (*Togg T10X V2 Uzun Menzil*, *Tesla Model Y Long Range*, *Renault Megane E-Tech*), modele göre sahneye gelen **vektör araç görseli**, **Neon Dairesel Son Sürüş Dikkat Kadranı**, cüzdan bonus bakiyesi (`kWh`), seçili araca göre kazanılan menzil (`+km`) ve **Sürüş Modunu Başlat** butonu.
   - **İstasyonlar Sekmesi:** API anahtarı veya sahte istasyon listesi kullanmadan doğrudan telefonun harita uygulamasında (`geo:0,0?q=...`) sürücünün bulunduğu konuma en yakın **gerçek elektrikli araç şarj istasyonlarını** açan tek dokunuşlu arama ekranı.
   - **Cüzdan Sekmesi:** Kalıcı **Bluetech Enerji Cüzdanı (`kWh`)**, tamamlanan mola egzersizleri listesi ve **"Geçmişi Sıfırla"** özelliği.
2. **Canlı Sürüş Kokpiti ve Temassız Onay (`DrivingActivity`):**
   - Saniyede ~3.5 kare JPEG akışı ile canlı EAR/MAR takibi ve anlık **Odak Skoru (%)** göstergesi.
   - **Harita ile Kullan (Picture-in-Picture):** Harita uygulaması açıkken köşede küçük pencere olarak kesintisiz kamera takibi.
   - Yorgunluk algılandığında sesli uyarı ve **kırmızı ekran kenarı uyarısı (`Edge Glow`)** devreye girer; ekran değişmeden **10 sn geri sayımlı Temassız Onay Kartı** açılır ve mod otomatik `DRIVING → GESTURE` olur (**👍 Başparmak Yukarı = Rezerve Et**, **✋ Açık El = Ertele**).
3. **BT232 Rezervasyon Simülasyonu ve Ünite Doğrulama (`ReservationActivity`):**
   - Pil tasarrufu için sürüş kamerası kapatılır; `Bluetech BT232 - 120 kW DC - Soket 1 - 15 dk Rezerve` kartı ve geri sayım gösterilir.
   - **Yakındaki Şarj İstasyonlarını Haritada Aç** butonu gerçek harita üzerinden en yakın DC hızlı şarj noktalarını açar; **İstasyona Vardım - Şarjı Başlat** butonu CCS2 kablo ve 4 haneli ünite ekranı kod simülasyonunu doğrular.
4. **120 kW DC Şarj Simülasyonu ve AI Esneme Koçu (`StretchCoachActivity`):**
   - Üst konsolda kompakt **Neon Dairesel Batarya Kadranı (`%35 → %80`)**, seçili aracın batarya kapasitesine göre dinamik şarj gücü (`kW`) ve kalan dakika simüle edilir.
   - Görsel **Egzersiz Rehberi** ve **Canlı Kol Kalkış Açısı Barı (`0°–140°`)** ile `5 / 5` tekrar tamamlandığında `+2.0 kWh` cüzdana kalıcı olarak eklenir.

---

## 3. Kurulum ve Çalıştırma

1. Python görüntü işleme servisini (`Akilli-Yolculuk-Goruntu`) aynı Wi-Fi/Hotspot ağındaki bilgisayarda başlatın (`python main.py`).
2. **Android Studio** ile `mobile-app` klasörünü açın, Gradle senkronizasyonunu tamamlayın ve gerçek Android cihaza veya emülatöre **Run (▶)** ile yükleyin.
3. Ana Ekran sağ üstteki **⚙ Ayarlar** ikonuna dokunup Python sunucu ekranında yazan güncel IPv4 adresini (`http://192.168.x.x:8000`) girin ve **"Sunucu Bağlantısını Doğrula (/health)"** butonuna basın.

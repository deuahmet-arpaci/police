# Dolandırıcılık Koruma (iskelet)

Polis/jandarma/savcı adıyla yapılan telefon dolandırıcılığına karşı Android uygulaması iskeleti.
**Bu kod henüz derlenip bir telefonda denenmedi.** Android Studio'da açıp derleme hatalarını
(sürüm uyumsuzlukları, küçük söz dizimi hataları) gidermeniz gerekebilir.

## Akış
Arama başlar (OFFHOOK) → mikrofon açılır → iki analiz paralel çalışır:
1. Vosk (çevrimdışı Türkçe): kelime/kalıp eşleştirme (`TextTools.kt`)
2. Ses olayı: YAMNet (siren) + kullanıcının eklediği referans sesler (`SoundDetector.kt`)

→ `RiskEngine` son 60 sn'yi puanlar → seviye (yalnızca yükselir):
- 30: kayıt başlar (son 15 sn bellekten diske yazılır)
- 60: sürekli titreşim + tam ekran uyarı
- 85: güvendiğiniz kişiye SMS (+ isteğe bağlı Telegram) ve konum; isteğe bağlı otomatik kapatma

Eşikler ve ağırlıklar örnektir. Gerçek verilerle ayarlayın.

## Kurulum
1. Android Studio ile bu klasörü açın (Gradle wrapper'ı kendisi oluşturur).
2. Vosk Türkçe model: https://alphacephei.com/vosk/models adresinden `vosk-model-small-tr-0.3`
   indirip içeriğini `app/src/main/assets/model-tr/` içine açın (am, conf, graph, ivector...).
3. (İsteğe bağlı) YAMNet sınıflandırma modelini `app/src/main/assets/yamnet.tflite` olarak koyun
   (TensorFlow Hub / Kaggle: "yamnet classification tflite"). Yoksa siren algılama kapalı kalır.
4. Çalıştırın, uygulamayı açıp "Korumayı aç" ile izinleri verin.

## Dağıtım notu (APK)
- Android 13+ ve bazı Android 16 cihazlarda sideload uygulamalar için "Kısıtlı ayarlara izin ver"
  gerekebilir: Ayarlar > Uygulamalar > uygulama > ⋮ > Kısıtlı ayarlara izin ver. SMS izni de buna takılabilir.
- Kurulumu yakınınızın yapması en doğrusu. İzin adımları için kurulum sihirbazı eklenmeli (TODO).

## Önce test edin (en büyük risk)
1. **Arama sırasında mikrofon.** Birçok telefonda üçüncü taraf uygulamanın mikrofonu arama
   sırasında sessize alınır. `AudioPipeline` bunu algılar ve bildirimde uyarır.
   Hoparlör açıkken ve farklı ses kaynaklarıyla (`VOICE_RECOGNITION`, `MIC`,
   `VOICE_COMMUNICATION`) en az 3 farklı marka/Android sürümünde deneyin.
2. Mikrofon/konum ön plan servisi yalnızca uygulama AÇIKKEN başlatılabilir (Android kuralı).
   Telefon yeniden başlayınca uygulama elle açılmalı (TODO: hatırlatma bildirimi).
3. Tam ekran uyarı: Android 14+ `USE_FULL_SCREEN_INTENT` iznini kısıtlayabilir; bildirim yedek yoldur.
4. Yanlış alarm: gerçek polis konuşması, haber, film sesi ile deneyin. Ağırlıkları ayarlayın.

## Gizlilik ve hukuk
- Ses ve metin cihazdan çıkmaz. Yakına yalnızca özet (tespit edilen kelimeler, saat, konum) gider.
- Kayıtlar yalnızca eşik aşılınca yazılır, uygulama klasöründe tutulur, `retentionDays` sonra silinir.
- Karşı tarafın bilgisi olmadan kayıt TCK 132–134 ve KVKK kapsamında risklidir. Yayından önce hukukçuya danışın.
- Yakınınız uygulamadan haberdar olmalı ve onay vermeli. Uygulama çalışırken kalıcı bildirim gösterir.

## Yapılacaklar
- Kayıt dosyalarını şifrele (EncryptedFile)
- Kurulum sihirbazı (izinler, kısıtlı ayarlar, test araması)
- Referans sesler için YAMNet gömme vektörleri (şimdiki spektral parmak izi kaba)
- MP3/OGG referans ses desteği (şimdi yalnızca 16 bit PCM WAV)
- Uygulama içi güncelleme kontrolü + imza doğrulama
- Birim testleri: `KeywordMatcher`, `RiskEngine` (Android gerektirmez)

## GitHub Actions (CI)
`.github/workflows/android.yml` her push/PR'da debug APK derler (Vosk modelini kendisi indirir).
`v0.1.0` gibi bir etiket atınca imzalı APK ve SHA-256 dosyasını GitHub Release'e koyar.
Gerekli depo gizlileri (Settings > Secrets and variables > Actions):
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Anahtar üretme: `keytool -genkeypair -v -keystore release.jks -alias koruma -keyalg RSA -keysize 4096 -validity 10000`
Base64: `base64 -w0 release.jks` (çıktıyı KEYSTORE_BASE64 olarak kaydedin; release.jks dosyasını depoya EKLEMEYİN).

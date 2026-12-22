# Saliha AI

Gemini Live ile sesli görüşme yapabilen yerel Android sohbet uygulaması. Metin sohbeti, yapılandırılabilir yerel veya kendi barındırdığınız sunucularla (Ollama, LM Studio ya da uyumlu API) çalışmaya devam eder.

## Gemini Live sesli görüşme

Ses oturumu Google'ın `BidiGenerateContent` WebSocket API'si üzerinden `gemini-4-live` modelini kullanır. Mikrofondan mono, 16-bit little-endian PCM ses 16 kHz hızında gönderilir; yanıt parçaları sıralı olarak mono, 16-bit little-endian PCM 24 kHz hızında çalınır. Android'de yankı engelleme cihaz destekliyorsa etkinleştirilir; desteklenmiyorsa kulaklık kullanmanız önerilir.

Varsayılan ses **Leda**'dır. Google belgeleri Leda'yı önceden tanımlı seslerden biri, Gemini 4 Live'ı da genişletilmiş ses kitaplığını destekleyen model olarak listeler. **Ayarlar → Gemini Live Sesli Sohbet** bölümünden ses seçip **Sesi dinle** düğmesiyle önizleyebilirsiniz. Ayrıntılar: [Gemini 4 Live modeli](https://ai.google.dev/gemini-api/docs/models/gemini-4-live), [ses ve dil ayarları](https://ai.google.dev/gemini-api/docs/live-api/capabilities#change-voice-and-language), [ephemeral token belgeleri](https://ai.google.dev/gemini-api/docs/ephemeral-tokens).

### Token sunucusunu yerelde çalıştırma

Android uygulamasında uzun ömürlü Gemini API anahtarı bulunmaz. Küçük Node.js servisi, Google'ın resmi `@google/genai` SDK'sı ile yalnızca seçilen sese, `gemini-4-live` modeline, sesli yanıta ve Türkçe sistem talimatına bağlı tek kullanımlık ephemeral token üretir.

1. Google AI Studio'dan bir Gemini API anahtarı oluşturun.
2. Depo kökünden servisi kurup başlatın:

   ```bash
   cd backend
   npm ci
   export GEMINI_API_KEY='anahtariniz'
   npm start
   ```

   Servis varsayılan olarak `8787` portunda çalışır. `GET /health` hazır olup olmadığını kontrol eder.
3. Android uygulamasında **Ayarlar → Gemini Live Sesli Sohbet** bölümüne servisin temel adresini girin. Android emülatörü için örnek: `http://10.0.2.2:8787`. Bir ses seçip ayarları kaydedin.
4. Mikrofon düğmesiyle sesli görüşmeyi başlatın ve istendiğinde mikrofon izni verin.

Fiziksel Android cihazda bilgisayarın yerel ağ IP adresini kullanın (ör. `http://192.168.1.20:8787`) ve iki cihazın da aynı ağa bağlı olduğundan emin olun.

`GEMINI_API_KEY` değerini Android ayarlarına, kaynak koda, APK'ya veya GitHub Actions değişkenlerine koymayın. Yalnızca sunucuda ortam değişkeni ya da yönetilen secret olarak tanımlayın.

### Servisi dağıtma

`backend/` dizini Google Cloud Run'a dağıtılabilir. Önce Secret Manager'da `gemini-api-key` adlı bir secret oluşturun ve Cloud Run servis hesabına bu secret'ı okuma izni verin. Sonra:

```bash
gcloud run deploy saliha-live-token \
  --source backend \
  --region us-central1 \
  --allow-unauthenticated \
  --set-secrets GEMINI_API_KEY=gemini-api-key:latest
```

Oluşan HTTPS adresini uygulamadaki ses sunucusu adresi olarak kullanın. Cloud Run ücretsiz aylık kotaya sığabilir; ancak faturalandırma hesabı gerekir ve kota aşılırsa ücret doğabilir. Projeniz ve bölgeniz için geçerli Gemini API ve barındırma fiyatlarını kontrol edin.

Uygulama kısa ömürlü oturum token'ı isteyebilsin diye token uç noktası herkese açıktır. İstekler IP başına sınırlandırılır; token tek oturuma ve sabitlenmiş Live yapılandırmasına bağlıdır. Bu önlemler her türlü kötüye kullanımı engellemez. Genel kullanıma açık üretim dağıtımında uygun kimlik doğrulama ve kötüye kullanım koruması ekleyin.

## Derleme

GitHub Actions; push, pull request ve manuel çalıştırmada backend testlerini, Android birim testlerini ve debug APK derlemesini çalıştırır. Tamamlanan workflow çalışmasının `Saliha-AI-debug-apk` artifact'inden APK'yı indirebilirsiniz.

Android SDK platform 37 ve JDK 21 kuruluysa yerelde:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Debug APK yolu: `app/build/outputs/apk/debug/app-debug.apk`.

<p align="center">
  <img src="docs/branding/iz-logo.png" width="140" alt="İz logosu: koyu zeminde metin satırlarından oluşan bir İ ve lime yeşili nokta">
</p>

<h1 align="center">İz</h1>

<p align="center"><b>Yerelde ve offline çalışan AI metin triyajı — Türkçe ve İngilizce.</b></p>

<p align="center">
  <img src="https://img.shields.io/badge/Rust-Axum-DEA584?logo=rust&logoColor=white" alt="Rust">
  <img src="https://img.shields.io/badge/Python-FastAPI-3776AB?logo=python&logoColor=white" alt="Python">
  <img src="https://img.shields.io/badge/Android-Jetpack_Compose-3DDC84?logo=android&logoColor=black" alt="Android">
  <img src="https://img.shields.io/badge/durum-demo%20prototip-blue" alt="durum: demo prototip">
</p>

İz, yapıştırdığınız metnin doküman genelinde AI/insan bandını, cümle bazlı ısı haritasını (paragraf kırılımıyla birlikte) ve birkaç yazım sinyalini tek ekranda gösterir. Web sürümü Rust + Python ile yerelde, Android sürümü ise **tamamen telefonun içinde** çalışır: login yok, veritabanı yok, bulut yok; metin dışarı çıkmaz.

> Bu bir demo/prototiptir. Sonuç bir **kanıt değil, triyajdır**; nihai kararı insan verir.

## Ekran görüntüleri

| Web (masaüstü) | Android |
| :---: | :---: |
| ![Web arayüzü: karışık bir metin için doküman bandı, paragraf kırılımlı cümle ısı haritası ve sinyaller](docs/screenshots/web.png) | ![Android (cihaz içi): karışık metin için belirsiz bandı, 0.44 skor ve paragraf kırılımlı cümle ısı haritası](docs/screenshots/android.png) |

## Ne yapar?

- **Bant:** doküman için `insan olası` / `belirsiz` / `AI olası`
- **Isı haritası:** cümle cümle skorlar, paragraf kırılımı korunur — karışık metinlerde insan/AI geçişini gösterir
- **Sinyaller:** cümle uzunluğu çeşitliliği (burstiness), kalıp bitişleri (`-dır/-dir/...`), geçiş kalıpları
- 40–1.500 kelime; web'de tipik CPU süresi 150–250 ms (170 kelime), Android'de cihaz içi çıkarım ~0.3–0.7 sn (emülatör ölçümü; cihaza göre değişir)

## Mimari

```
tarayıcı ──► Rust / Axum :3000 ──► Python / FastAPI :8000
             statik UI + proxy       BERTurk / RoBERTa inference
```

Rust katmanı statik UI'ı servis eder ve `/api/analyze` isteğini Python servisine proxy'ler. Model ekosistemi Python'da olduğu için web inference'ı Python'da; Rust API/statik katman olarak kalır. Android uygulaması ise aynı iki modelin INT8 kuantize ONNX sürümlerini **ONNX Runtime Mobile** ile doğrudan cihazda çalıştırır; tokenizer'lar ve skorlama Kotlin'e taşınmıştır, hiçbir sunucuya veya internete ihtiyaç duymaz.

```
Android (İz) ──► ONNX Runtime Mobile (cihaz içi, INT8) ──► BERTurk / RoBERTa
                 tokenizer + skorlama Kotlin'de; sunucu yok
```

İki model kullanılır:

- `ads2009/turkish-ai-text-detector-berturk-v11-gemini` (Türkçe)
- `fakespot-ai/roberta-base-ai-text-detection-v1` (İngilizce)

Web sürümünde ilk çalıştırmada modeller Hugging Face'ten indirilir ve `~/.cache/huggingface` altında önbelleğe alınır; sonrasında tamamen **offline** çalışır. Android APK'sı modelleri içinde taşır.

## Hızlı başlangıç

### Gereksinimler

- Linux veya macOS, en az ~8 GB RAM (CPU yeterli)
- Python 3.12 + [uv](https://docs.astral.sh/uv/) (veya standart `venv`)
- Rust stable (`rustup` ile kurulabilir)
- İlk model indirmesi için internet; sonrasında offline

### Kurulum

```bash
git clone https://github.com/omerustundag58/iz-ai-detector.git
cd iz-ai-detector

# Python ortamı
uv venv --python 3.12 .venv
uv pip install --python .venv/bin/python -r ml/requirements.txt

# Rust sunucusu
cargo build --release --manifest-path server/Cargo.toml
```

`uv` yerine standart venv: `python3.12 -m venv .venv && .venv/bin/pip install -r ml/requirements.txt`.

### Çalıştırma

```bash
./run.sh
```

Tarayıcıda **http://127.0.0.1:3000** açın. Durdurmak için `Ctrl+C`.

Modeller daha önce indirildiyse internetsiz demo yapabilirsiniz (Hugging Face ağ kontrolü kapalı):

```bash
HF_HUB_OFFLINE=1 ./run.sh
```

Elle çalıştırma — her iki komutu da **repo kökünden** verin:

```bash
# terminal 1 — ML servisi
PYTHONPATH=. .venv/bin/uvicorn ml.app:app --host 127.0.0.1 --port 8000

# terminal 2 — web sunucusu
BIND=127.0.0.1:3000 ML_URL=http://127.0.0.1:8000 server/target/release/server
```

Portlar doluysa `ML_PORT` / `BIND` değiştirin; `run.sh` ikisini birlikte ayarlar.

## Android

Aynı triyaj deneyiminin native Compose sürümü `android/` altında: uygulama adı **İz**, paket `com.omer.izdetector`. **Tamamen cihaz içinde çalışır:** Türkçe BERTurk ve İngilizce RoBERTa'nın INT8 ONNX sürümleri APK'ya gömülüdür; çıkarım ONNX Runtime Mobile ile telefonun CPU'sunda yapılır. İnternet izni yoktur, metin cihazdan çıkmaz; uçak modunda çalışır.

### Hazır APK

En son sürümü [Releases](https://github.com/omerustundag58/iz-ai-detector/releases/latest) sayfasından indirin (`iz-v0.2.0-debug.apk`, ~360 MB, debug imzalı):

```bash
adb install -r iz-v0.2.0-debug.apk
adb shell am start -n com.omer.izdetector/.MainActivity
```

- Gereksinim: Android 8.0+ (API 26), `arm64-v8a` cihaz veya `x86_64` emülatör.
- İlk açılışta Türkçe model (112 MB) APK'dan uygulama deposuna kopyalanır; ilk İngilizce analizinde RoBERTa (126 MB) kopyalanır ve oturum açılır. Sonraki analizler hazırdır; emülatörde çıkarım ~0.3–0.7 sn, iki model yüklüyken toplam bellek ~390 MB (PSS).
- APK büyüktür çünkü iki model ve ONNX Runtime'ın iki ABI için yerel kütüphaneleri paket içindedir.

### Kaynaktan derleme

Gereksinimler: Android SDK 36, JDK 17+ ve emülatör/cihaz. ONNX modelleri GitHub'ın 100 MB dosya sınırı nedeniyle repoda tutulmaz; aşağıdaki script bunları release asset'lerinden indirir. Tokenizer dosyaları ve örnekler repodadır.

```bash
git clone https://github.com/omerustundag58/iz-ai-detector.git
cd iz-ai-detector/android

./scripts/fetch-models.sh          # berturk.onnx + roberta.onnx → app/src/main/assets/models/

ANDROID_HOME=$HOME/Android/Sdk ./gradlew :app:assembleDebug   # SDK yolunuzu ayarlayın
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.omer.izdetector/.MainActivity
```

Testler:

```bash
# Tokenizer parity (JVM): 78 TR + 83 EN genel vaka, örnek cümleler ve paragraf parçaları
ANDROID_HOME=$HOME/Android/Sdk ./gradlew :app:testDebugUnitTest

# Cihaz davranış testi (bağlı emülatör/cihaz): 6 örnekte bant, dil, model, sinyal ve skor aralığı
ANDROID_HOME=$HOME/Android/Sdk ./gradlew :app:connectedDebugAndroidTest
```

Not: INT8 kuantize modellerde skorlar Android'in ORT çekirdeklerine ve CPU'ya göre Python referansından birkaç puan sapabilir (emülatörde en büyük doküman farkı ~0.11; tüm örneklerde bantlar korunur). Bu yüzden cihaz testi kesin sayısal eşitlik yerine davranışı doğrular; tokenizer'lar ise Python/Hugging Face ile birebir eşleşir. Android build çıktıları, ONNX dosyaları ve APK'lar `.gitignore` ile hariç tutulur.

Eski `v0.1.0` sürümü bilgisayardaki Rust/Python servisine bağlanan istemciydi; `v0.2.0`'dan itibaren Android uygulaması tek başına çalışır.

## API

```bash
curl -s http://127.0.0.1:8000/health

curl -s -X POST http://127.0.0.1:8000/analyze \
  -H 'Content-Type: application/json' \
  -d '{"text":"Buraya en az 40 kelimelik bir metin..."}'
```

Örnek yanıt (kısaltılmış):

```json
{
  "band": "uncertain",
  "score": 0.4815,
  "language": "tr",
  "word_count": 170,
  "elapsed_ms": 226,
  "sentences": [
    { "text": "Dün gece...", "score": 0.0, "words": 24, "paragraph": 0 },
    { "text": "Bu bağlamda...", "score": 0.5264, "words": 21, "paragraph": 1 }
  ],
  "signals": { "burstiness": 0.57, "suffix_monotony": 0.50, "transition_density": 0.59 },
  "model": "BERTurk v11",
  "model_id": "ads2009/turkish-ai-text-detector-berturk-v11-gemini",
  "disclaimer": "Bu sonuç kanıt değil, triyajdır..."
}
```

Bantlar: `< 0.40` insan olası, `0.40–0.65` belirsiz, `> 0.65` AI olası.

### Skorlama notu

Metin paragraflara ayrılır; her paragraf (gerekirse ~350 kelimelik parçalara bölünerek) modele verilir. Cümle skorları paragraf skoruna doğru çekilir, belge skoru paragrafların kelime ağırlıklı ortalamasıdır. Bu, tek tek kısa cümlelerin gürültüsünü azaltır ve karışık metinlerde geçişi görünür tutar.

## Sınırlar (dürüstçe)

- **Kısa metin güvenilmez:** 40 kelime altı analiz edilmez; 75 kelime altında sonuç zayıftır.
- **Akademik/resmî insan yazısı yanlış pozitif verebilir.** `samples/akademik-tr.txt` bunu göstermek için var; model bu metni yüksek skorla AI tarafına çekiyor.
- **Paraphrase/humanizer** araçları dedektörleri atlatabilir.
- Skor bir olasılık değil, kalibre edilmiş bir bant göstergesidir. Özellikle Türkçe tespit deneyseldir.
- **Android'de skorlar biraz sapabilir:** INT8 kuantize modeller ve cihaz CPU'suna bağlı ONNX Runtime çekirdekleri Python referansından birkaç puan farklı sonuç verebilir; emülatörde tüm örneklerin bantları korunmuştur.
- Sonuç tek başına disiplin/akademik suç kanıtı olarak kullanılmamalıdır.

## Demo akışı

1. **İnsan metni** → yeşil, düşük skor.
2. **AI metni** → kırmızı, yüksek skor; düşük çeşitlilik ve kalıp bitişleri.
3. **Karışık metin** → ilk paragraf yeşil, ikinci paragraf kırmızı; "vay" anı.
4. **Akademik metin** → yüksek skorlu yanlış pozitif; sınırları anlatmak için.
5. Kısa metin deneyin → 40 kelime uyarısı.

## Proje yapısı

```
iz-ai-detector/
├── ml/
│   ├── app.py              # FastAPI, model yükleme, paragraf/cümle skorlama
│   └── requirements.txt
├── server/
│   ├── src/main.rs         # Axum: statik UI + /api/analyze proxy
│   ├── static/             # index.html, style.css, app.js
│   └── Cargo.toml
├── samples/                # demo metinleri + manifest.json
├── docs/                   # logo ve ekran görüntüleri
├── android/                # native Android (Jetpack Compose, cihaz içi ONNX)
│   ├── app/src/main/kotlin/com/omer/izdetector/
│   │   ├── MainActivity.kt
│   │   ├── data/           # OnDeviceAnalyzer + tokenizer'lar (BERTurk, RoBERTa)
│   │   └── ui/             # IzScreen.kt + ui/theme/
│   ├── app/src/main/assets/   # samples/ + models/ (tokenizer dosyaları; ONNX'ler script ile indirilir)
│   ├── app/src/test/       # tokenizer parity testleri
│   ├── app/src/androidTest/   # cihaz davranış testi
│   └── scripts/fetch-models.sh
├── run.sh
└── README.md
```

## Sorun giderme

- **`cargo: command not found`** → `source "$HOME/.cargo/env"` veya yeni terminal.
- **Model indirme hatası (web)** → interneti açıp tekrar deneyin; kısmi indirme varsa `~/.cache/huggingface/hub` içindeki ilgili klasörü silin.
- **Port dolu** → `ss -ltnp | grep -E '3000|8000'`; eski süreci durdurun veya `ML_PORT=8010 BIND=127.0.0.1:3010 ./run.sh`.
- **Yavaş inference (web)** → metni 1.500 kelimenin altında tutun; ilk istek model yüklemesi nedeniyle daha yavaştır.
- **Android derlemesi `models/berturk.onnx` bulamıyor** → `android/scripts/fetch-models.sh` çalıştırın; ONNX dosyaları repoda değildir.
- **Android'de skor web'den farklı** → INT8/CPU çekirdeği farkıdır; bantları karşılaştırın, kesin sayısal eşitlik beklemeyin.
- **Android'de ilk İngilizce analiz yavaş** → RoBERTa ilk kez kopyalanıp oturum açılır; sonraki analizler hızlıdır.

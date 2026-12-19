# İz — yerel AI metin triyajı

Tek sayfalık bir demo: yapıştırdığınız metnin doküman genelinde AI/insan bandını, cümle bazlı ısı haritasını ve birkaç yazım sinyalini gösterir. Sonuç bir **kanıt** değil, **triyajdır**; nihai kararı insan verir.

- **Türkçe + İngilizce** metin
- **Cümle ısı haritası** ve paragraf kırılımı (karışık metinlerde insan/AI geçişini gösterir)
- **Sinyaller:** cümle uzunluğu çeşitliliği (burstiness), kalıp bitişleri (`-dır/-dir/...`), geçiş kalıpları
- 40–1.500 kelime; tipik CPU süresi 150–250 ms (170 kelime)
- Login, veritabanı, ödeme, bulut yok. Metin dışarı çıkmaz.

## Mimari

```
tarayıcı ──► Rust / Axum :3000 ──► Python / FastAPI :8000
             statik UI + proxy       BERTurk / RoBERTa inference
```

Rust katmanı UI'ı servis eder ve `/api/analyze` isteğini Python servisine proxy'ler. Model ekosistemi Python'da olduğu için inference Python'da; Rust API/statik katmanı olarak kalıyor.

## Gereksinimler

- Linux veya macOS, en az ~8 GB RAM (CPU yeterli)
- Python 3.12 + [uv](https://docs.astral.sh/uv/) (veya standart `venv`)
- Rust stable (`rustup` ile kurulabilir)
- İlk çalıştırmada model indirmesi için internet; sonrasında önbellekten **offline** çalışır

## Kurulum

Bu makinede `.venv` ve release binary zaten hazır. Sıfırdan kurulum:

```bash
cd /home/omer/ai-detector

# Python ortamı
uv venv --python 3.12 .venv
uv pip install --python .venv/bin/python -r ml/requirements.txt

# Rust sunucusu
cd server
cargo build --release
cd ..
```

İlk çalıştırmada iki model Hugging Face'ten indirilir ve `~/.cache/huggingface` altında kalır:

- `ads2009/turkish-ai-text-detector-berturk-v11-gemini` (Türkçe)
- `fakespot-ai/roberta-base-ai-text-detection-v1` (İngilizce)

Demo internetsiz yapılacaksa önce bir kez çevrimiçi çalıştırıp modelleri indirin; sonra ağ kapalıyken de açılır.

## Çalıştırma

```bash
cd /home/omer/ai-detector
./run.sh
```

Tarayıcıda **http://127.0.0.1:3000** açın. Durdurmak için `Ctrl+C`.

İnternet olmadan demo yapacaksanız (modeller daha önce indirildiyse) Hugging Face'in ağ kontrolünü kapatın:

```bash
HF_HUB_OFFLINE=1 ./run.sh
```

Elle çalıştırma:

```bash
# terminal 1 — ML servisi
cd /home/omer/ai-detector
PYTHONPATH=. .venv/bin/uvicorn ml.app:app --host 127.0.0.1 --port 8000

# terminal 2 — web sunucusu
cd /home/omer/ai-detector
BIND=127.0.0.1:3000 ML_URL=http://127.0.0.1:8000 server/target/release/server
```

Portlar doluysa `ML_PORT` / `BIND` değiştirin; `run.sh` ikisini birlikte ayarlar.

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
  "signals": {
    "burstiness": 0.57,
    "suffix_monotony": 0.50,
    "transition_density": 0.59
  },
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
- Sonuç tek başına disiplin/akademik suç kanıtı olarak kullanılmamalıdır.

## Proje yapısı

```
ai-detector/
├── ml/
│   ├── app.py              # FastAPI, model yükleme, paragraf/cümle skorlama
│   └── requirements.txt
├── server/
│   ├── src/main.rs         # Axum: statik UI + /api/analyze proxy
│   ├── static/             # index.html, style.css, app.js
│   └── Cargo.toml
├── samples/                # demo metinleri + manifest.json
├── android/                # native Android (Jetpack Compose)
│   ├── app/src/main/kotlin/com/omer/izdetector/
│   │   ├── MainActivity.kt
│   │   ├── data/DetectorApi.kt
│   │   └── ui/IzScreen.kt + ui/theme/
│   └── app/src/main/assets/samples/
├── run.sh
└── README.md
```

## Android

Aynı triyaj deneyiminin native Compose sürümü `android/` altında. Uygulama adı **İz**, paket `com.omer.izdetector`.

Gereksinimler: Android SDK 36, JDK 17+ ve bir emülatör/cihaz. Bu makinede AVD `iz_test` (Android 16, x86_64) hazır.

```bash
cd /home/omer/ai-detector/android
ANDROID_HOME=$HOME/Android/Sdk ./gradlew :app:assembleDebug

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.omer.izdetector/.MainActivity
```

Uygulama varsayılan olarak emülatörden host makinedeki Rust proxy'ye `http://10.0.2.2:3000` adresinden bağlanır. Fiziksel cihazda host'un LAN IP'sini kullanın; Rust'ı LAN'a açmak için:

```bash
BIND=0.0.0.0:3000 ./run.sh
```

Adres, uygulamanın sağ üstündeki **API** düğmesinden değiştirilebilir ve cihazda saklanır. Demo amaçlı düz HTTP kullanılır (`usesCleartextTraffic`); üretimde HTTPS gerekir. Android build çıktıları `.gitignore` ile hariç tutulur.

## Demo akışı

1. **İnsan metni** → yeşil, düşük skor.
2. **AI metni** → kırmızı, yüksek skor; düşük çeşitlilik ve kalıp bitişleri.
3. **Karışık metin** → ilk paragraf yeşil, ikinci paragraf kırmızı; "vay" anı.
4. **Akademik metin** → yüksek skorlu yanlış pozitif; sınırları anlatmak için.
5. Kısa metin deneyin → 40 kelime uyarısı.

## Sorun giderme

- **`cargo: command not found`** → `source "$HOME/.cargo/env"` veya yeni terminal.
- **Model indirme hatası** → interneti açıp tekrar deneyin; kısmi indirme varsa `~/.cache/huggingface/hub` içindeki ilgili klasörü silin.
- **Port dolu** → `ss -ltnp | grep -E '3000|8000'`; eski süreci durdurun veya `ML_PORT=8010 BIND=127.0.0.1:3010 ./run.sh`.
- **Yavaş inference** → metni 1.500 kelimenin altında tutun; ilk istek model yüklemesi nedeniyle daha yavaştır.

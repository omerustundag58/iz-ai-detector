#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

ML_HOST="${ML_HOST:-127.0.0.1}"
ML_PORT="${ML_PORT:-8000}"
BIND="${BIND:-127.0.0.1:3000}"
ML_URL="${ML_URL:-http://${ML_HOST}:${ML_PORT}}"

if [[ ! -x .venv/bin/python ]]; then
  echo "[hata] .venv bulunamadı. README'deki kurulum adımlarına bakın." >&2
  exit 1
fi

if [[ ! -x server/target/release/server ]]; then
  echo "[build] Rust sunucusu derleniyor (ilk seferde birkaç dakika sürebilir)..."
  (cd server && cargo build --release)
fi

if curl -fsS "${ML_URL}/health" >/dev/null 2>&1; then
  echo "[hata] ${ML_URL} üzerinde zaten bir ML servisi çalışıyor." >&2
  echo "       Önce onu durdurun ya da ML_PORT değiştirin." >&2
  exit 1
fi

echo "[run] Python ML servisi başlatılıyor: ${ML_URL}"
PYTHONPATH="$ROOT" .venv/bin/uvicorn ml.app:app \
  --host "$ML_HOST" --port "$ML_PORT" &
ML_PID=$!
WEB_PID=""

cleanup() {
  if [[ -n "$WEB_PID" ]]; then
    kill "$WEB_PID" 2>/dev/null || true
  fi
  kill "$ML_PID" 2>/dev/null || true
  wait "$ML_PID" 2>/dev/null || true
}
trap cleanup EXIT INT TERM

ready=0
for _ in $(seq 1 120); do
  if curl -fsS "${ML_URL}/health" >/dev/null 2>&1; then
    ready=1
    break
  fi
  if ! kill -0 "$ML_PID" 2>/dev/null; then
    echo "[hata] ML servisi beklenmedik şekilde kapandı." >&2
    exit 1
  fi
  sleep 1
done

if [[ "$ready" -ne 1 ]]; then
  echo "[hata] ML servisi 120 saniye içinde hazır olmadı." >&2
  echo "       Model indirmesi yarıda kalmış olabilir; uvicorn çıktısını kontrol edin." >&2
  exit 1
fi

echo "[run] Web arayüzü: http://${BIND}"
echo "[run] Durdurmak için Ctrl+C"
BIND="$BIND" ML_URL="$ML_URL" server/target/release/server &
WEB_PID=$!

wait "$WEB_PID"

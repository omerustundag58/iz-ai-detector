#!/usr/bin/env bash
# İz Android: ONNX modellerini GitHub release asset'lerinden indirir.
# ONNX dosyaları GitHub'ın 100 MB dosya sınırı nedeniyle repoda tutulmaz.
set -euo pipefail

TAG="${IZ_RELEASE_TAG:-v0.2.0}"
REPO="${IZ_REPO:-omerustundag58/iz-ai-detector}"
BASE_URL="https://github.com/${REPO}/releases/download/${TAG}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEST="${SCRIPT_DIR}/../app/src/main/assets/models"
mkdir -p "${DEST}"

fetch() {
  local name="$1" sha="$2" size="$3"
  local path="${DEST}/${name}"

  if [[ -f "${path}" ]] && [[ "$(stat -c %s "${path}")" == "${size}" ]] && \
     printf '%s  %s\n' "${sha}" "${path}" | sha256sum -c --status -; then
    echo "✓ ${name} zaten hazır"
    return 0
  fi

  echo "↓ ${name} indiriliyor (${TAG})…"
  curl -fL --retry 3 --retry-delay 2 -o "${path}.part" "${BASE_URL}/${name}"
  printf '%s  %s\n' "${sha}" "${path}.part" | sha256sum -c --status - || {
    echo "✗ ${name}: sha256 eşleşmedi" >&2
    rm -f "${path}.part"
    exit 1
  }
  mv "${path}.part" "${path}"
  echo "✓ ${name} hazır ($(du -h "${path}" | cut -f1))"
}

fetch "berturk.onnx" "9ebeffc8fb65eac1af0eb57d72c08a161fad8c8f71123d2ec7bcaccabc75b832" 111864835
fetch "roberta.onnx" "61a379ced47b9ef99f9123810ed99ccdd579d7299a07ee161e165dce1d3b30eb" 125500040

echo "Modeller hazır: ${DEST}"

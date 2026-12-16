#!/usr/bin/env bash
# Pruebas + APK de release firmado + verificación de firma + SHA-256.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

VERSION="1.0.0"
APK="dist/Faro-v${VERSION}-release.apk"

./gradlew :app:testDebugUnitTest :app:assembleRelease --console=plain

mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk "$APK"

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_DIR" && -f local.properties ]]; then
    SDK_DIR="$(sed -n 's/^sdk\.dir=//p' local.properties | head -n1)"
    SDK_DIR="${SDK_DIR//\\:/:}"
fi

if [[ -n "$SDK_DIR" ]]; then
    APKSIGNER="$(find "$SDK_DIR/build-tools" -maxdepth 2 -name apksigner -type f 2>/dev/null \
        | sort -V | tail -n1)"
    if [[ -n "$APKSIGNER" ]]; then
        "$APKSIGNER" verify --verbose --print-certs "$APK"
    else
        echo "Aviso: no se encontró apksigner en $SDK_DIR/build-tools" >&2
    fi
else
    echo "Aviso: SDK de Android no localizado; no se verificó la firma." >&2
fi

(cd dist && sha256sum "$(basename "$APK")" > SHA256SUMS)

echo
echo "APK listo: $APK"
echo "Suma SHA-256: dist/SHA256SUMS"

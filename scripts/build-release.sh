#!/usr/bin/env bash
# Pruebas + APK de release firmado + verificación de firma + SHA-256.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

# La versión se deriva de app/build.gradle.kts (versionName de defaultConfig).
VERSION="$(sed -n 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*["'\'']\([^"'\'']*\)["'\''].*$/\1/p' \
    app/build.gradle.kts | head -n1)"
if [[ -z "$VERSION" ]]; then
    echo "Error: no se pudo extraer versionName desde app/build.gradle.kts." >&2
    exit 1
fi
if [[ ! "$VERSION" =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "Error: versionName no válido extraído de app/build.gradle.kts: '$VERSION'." >&2
    exit 1
fi

APK="dist/Faro-v${VERSION}-release.apk"

if [[ ! -f keystore/keystore.properties ]]; then
    echo "Error: falta keystore/keystore.properties; no se puede firmar el APK de release." >&2
    exit 1
fi

./gradlew :app:testDebugUnitTest :app:assembleRelease --console=plain

if [[ ! -f app/build/outputs/apk/release/app-release.apk ]]; then
    echo "Error: no se generó app/build/outputs/apk/release/app-release.apk." >&2
    exit 1
fi

mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk "$APK"

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_DIR" && -f local.properties ]]; then
    SDK_DIR="$(sed -n 's/^sdk\.dir=//p' local.properties | head -n1)"
    SDK_DIR="${SDK_DIR//\\:/:}"
fi
if [[ -z "$SDK_DIR" ]]; then
    echo "Error: SDK de Android no localizado (ANDROID_HOME, ANDROID_SDK_ROOT o sdk.dir en local.properties)." >&2
    exit 1
fi
if [[ ! -d "$SDK_DIR/build-tools" ]]; then
    echo "Error: no existe $SDK_DIR/build-tools; no se puede verificar la firma." >&2
    exit 1
fi

APKSIGNER="$(find "$SDK_DIR/build-tools" -maxdepth 2 -name apksigner -type f 2>/dev/null \
    | sort -V | tail -n1 || true)"
if [[ -z "$APKSIGNER" ]]; then
    echo "Error: no se encontró apksigner en $SDK_DIR/build-tools." >&2
    exit 1
fi

if ! "$APKSIGNER" verify --verbose --print-certs "$APK"; then
    echo "Error: la verificación de firma del APK falló." >&2
    exit 1
fi

(cd dist && sha256sum "$(basename "$APK")" > SHA256SUMS)
if ! (cd dist && sha256sum -c SHA256SUMS); then
    echo "Error: dist/SHA256SUMS no coincide con el APK generado." >&2
    exit 1
fi

echo
echo "APK listo: $APK"
echo "Suma SHA-256: dist/SHA256SUMS"

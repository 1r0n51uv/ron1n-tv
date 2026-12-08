#!/usr/bin/env bash
# Lancia Gradle nel container di build (JDK 17 + Android SDK): niente toolchain sull'host.
# Uso: tools/gradle.sh :core:test :app:assembleDebug
set -euo pipefail
cd "$(dirname "$0")/.."
IMAGE=ron1n/android-builder:36
docker image inspect "$IMAGE" >/dev/null 2>&1 || docker build -t "$IMAGE" tools/builder
docker volume create ron1n-gradle >/dev/null
KEYSTORE="${RON1N_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
KEY_ARGS=()
if [ -f "$KEYSTORE" ]; then
  KEY_ARGS=(-v "$KEYSTORE":/keys/debug.keystore:ro -e RON1N_DEBUG_KEYSTORE=/keys/debug.keystore)
fi
exec docker run --rm -u "$(id -u):$(id -g)" -e HOME=/tmp "${KEY_ARGS[@]}" \
  -v "$PWD":/work -v ron1n-gradle:/gradle -w /work "$IMAGE" ./gradlew --no-daemon "$@"

#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-android}
source scripts/cloud-env.sh
bash scripts/preflight.sh "$mode"
case "$mode" in
  jvm) bash gradlew --no-daemon :core-circuit:test :core-digital:test ;;
  android) bash gradlew --no-daemon :app:assembleDebug ;;
  native)
    bash core-spice/scripts/build-ngspice.sh host
    export LOGICLABS_HOST_JNI="${SPICE_BUILD_DIR:-$PWD/core-spice/.native-build}/host-jni"
    bash core-spice/scripts/build-ngspice.sh android
    bash gradlew --no-daemon :core-spice:testDebugUnitTest :app:assembleDebug ;;
esac
echo "Smoke commands completed; inspect JUnit XML where applicable. Device validation NOT RUN."

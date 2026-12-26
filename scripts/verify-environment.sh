#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-android}
source scripts/cloud-env.sh
if [[ $mode != jvm ]]; then bash scripts/preflight.sh "$mode"; fi
case "$mode" in
  jvm) bash scripts/test-jvm.sh ;;
  android) bash gradlew --no-daemon :app:assembleDebug ;;
  native)
    bash core-spice/scripts/build-ngspice.sh host
    export LOGICLABS_HOST_JNI="${SPICE_BUILD_DIR:-$PWD/core-spice/.native-build}/host-jni"
    bash core-spice/scripts/build-ngspice.sh android
    bash gradlew --no-daemon :core-spice:testDebugUnitTest :app:assembleDebug ;;
esac
echo "Smoke commands completed; inspect JUnit XML where applicable. Device validation NOT RUN."

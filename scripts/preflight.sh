#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-android}
case "$mode" in jvm|android|native) ;; *) echo "Usage: $0 [jvm|android|native]" >&2; exit 2;; esac
source scripts/cloud-env.sh
bad=0
need() { if ! command -v "$1" >/dev/null; then echo "MISSING: $1" >&2; bad=1; fi; }
check() { if ! test "$@"; then echo "MISSING: $*" >&2; bad=1; fi; }
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
need java; need javac
if ! logiclabs_jdk17 "${JAVA_HOME:-/nonexistent}"; then echo "Complete JDK 17 required" >&2; bad=1; fi
check -f gradlew
check -f gradle/wrapper/gradle-wrapper.jar
if [[ -z ${JAVA_HOME:-} ]]; then
  echo "MISSING: JAVA_HOME; provision JDK 17 using setup-cloud.sh jvm" >&2
  bad=1
else
  check -x "$JAVA_HOME/bin/javac"
fi
if [[ $(df -Pk . | awk 'END {print $4}') -lt 1048576 ]]; then echo "WARNING: less than 1 GiB free in checkout" >&2; fi
cache=${GRADLE_USER_HOME:-$HOME/.gradle}
mkdir -p "$cache" || bad=1
check -w "$cache"
# Root Gradle configuration may require Android even for JVM tasks.
if [[ $mode != jvm ]]; then
  sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
  if [[ -z $sdk ]]; then echo "MISSING: ANDROID_HOME" >&2; bad=1
  else
    check -f "$sdk/platforms/android-35/android.jar"
    check -x "$sdk/build-tools/34.0.0/aapt2"
    check -x "$sdk/build-tools/35.0.0/zipalign"
    if [[ $mode == native ]]; then
      check -x "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
      check -f "$ANDROID_NDK_HOME/source.properties"
    fi
  fi
fi
if [[ $mode == native ]]; then
  for tool in gcc g++ make patch curl tar sha256sum flock; do need "$tool"; done
fi
if (( bad )); then echo "BLOCKED: $mode preflight" >&2; exit 1; fi
echo "PASS: $mode capability preflight (not build or runtime validation)"

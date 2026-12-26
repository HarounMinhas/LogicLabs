#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-android}
case "$mode" in jvm|android|native) ;; *) echo "Usage: $0 [jvm|android|native]" >&2; exit 2;; esac
bad=0
need() { if ! command -v "$1" >/dev/null; then echo "MISSING: $1" >&2; bad=1; fi; }
check() { if ! test "$@"; then echo "MISSING: $*" >&2; bad=1; fi; }
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
need java; need javac
if ! java -version 2>&1 | grep -Eq 'version "17([."]|$)'; then echo "JDK 17 required" >&2; bad=1; fi
check -f gradlew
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
      check -x "$sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
    fi
  fi
fi
if [[ $mode == native ]]; then
  for tool in gcc g++ make patch curl tar sha256sum; do need "$tool"; done
fi
if (( bad )); then echo "BLOCKED: $mode preflight" >&2; exit 1; fi
echo "PASS: $mode capability preflight (not build or runtime validation)"

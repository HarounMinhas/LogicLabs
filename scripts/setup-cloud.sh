#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-android}
case "$mode" in jvm|android|native) ;; *) echo "Usage: $0 [jvm|android|native]" >&2; exit 2;; esac
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || { echo "Linux x86_64 required" >&2; exit 1; }
# Use the platform's trusted package manager; no implicit privilege escalation.
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
packages=()
if ! java -version 2>&1 | grep -Eq 'version "17([."]|$)' || ! command -v javac >/dev/null; then packages+=(openjdk-17-jdk-headless); fi
if [[ $mode == native ]]; then
  for pair in gcc:gcc g++:g++ make:make patch:patch curl:curl tar:tar sha256sum:coreutils; do
    command -v "${pair%%:*}" >/dev/null || packages+=("${pair#*:}")
  done
fi
if (( ${#packages[@]} )); then
  [[ $(id -u) == 0 ]] && command -v apt-get >/dev/null || { echo "Install required packages via authorized setup: ${packages[*]}" >&2; exit 1; }
  apt-get update
  apt-get install -y --no-install-recommends "${packages[@]}"
  if [[ -x /usr/lib/jvm/java-17-openjdk-amd64/bin/java ]]; then
    export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
    export PATH="$JAVA_HOME/bin:$PATH"
  fi
fi
if [[ $mode != jvm ]]; then
  export ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}
  export ANDROID_SDK_ROOT="$ANDROID_HOME"
  manager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
  if [[ ! -x $manager ]]; then manager=$(command -v sdkmanager || true); fi
  [[ -n $manager && -x $manager ]] || { echo "BLOCKED: provision trusted Android command-line tools in cloud image first" >&2; exit 1; }
  missing=()
  [[ -f $ANDROID_HOME/platforms/android-35/android.jar ]] || missing+=("platforms;android-35")
  [[ -x $ANDROID_HOME/build-tools/34.0.0/aapt2 ]] || missing+=("build-tools;34.0.0")
  [[ -x $ANDROID_HOME/build-tools/35.0.0/zipalign ]] || missing+=("build-tools;35.0.0")
  if [[ $mode == native && ! -x $ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/clang ]]; then missing+=("ndk;27.2.12479018"); fi
  if (( ${#missing[@]} )); then
    # Licenses must already be accepted by an authorized environment owner.
    "$manager" --sdk_root="$ANDROID_HOME" --install "${missing[@]}" </dev/null
  fi
fi
bash scripts/preflight.sh "$mode"
printf 'Persist JAVA_HOME and ANDROID_HOME in cloud environment settings if needed.\n'

#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-android}
case "$mode" in jvm|android|native) ;; *) echo "Usage: $0 [jvm|android|native]" >&2; exit 2;; esac
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || { echo "Linux x86_64 required" >&2; exit 1; }
source scripts/cloud-env.sh
# Bootstrap a pinned official JDK in an agent-writable directory, without privilege.
if [[ -z ${JAVA_HOME:-} ]]; then
  default_tools=/workspace/.logiclabs-tools
  if [[ ! -d /workspace || ! -w /workspace ]]; then default_tools=$HOME/.logiclabs-tools; fi
  tools_dir=${LOGICLABS_TOOLS_DIR:-$default_tools}
  mkdir -p "$tools_dir"
  [[ -w $tools_dir ]] || { echo "Tools directory is not writable: $tools_dir" >&2; exit 1; }
  for tool in curl tar sha256sum flock; do command -v "$tool" >/dev/null || { echo "Missing required tool: $tool" >&2; exit 1; }; done
  (
    flock -x 9
    target="$tools_dir/temurin-17.0.12"
    if ! logiclabs_jdk17 "$target"; then
      [[ ! -e $target ]] || { echo "Invalid existing JDK at $target; move it aside before recovery" >&2; exit 1; }
      tmp=$(mktemp -d "$tools_dir/.jdk-bootstrap.XXXXXX")
      trap 'rm -rf "$tmp"' EXIT
      # SHA-256 cross-checked against the Adoptium API and the release checksum file.
      url='https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.12%2B7/OpenJDK17U-jdk_x64_linux_hotspot_17.0.12_7.tar.gz'
      sha=9d4dd339bf7e6a9dcba8347661603b74c61ab2a5083ae67bf76da6285da8a778
      curl --silent --show-error --fail --location --proto '=https' --proto-redir '=https' --connect-timeout 20 --max-time 600 "$url" -o "$tmp/jdk.tar.gz"
      printf '%s  %s\n' "$sha" "$tmp/jdk.tar.gz" | sha256sum -c -
      mkdir "$tmp/jdk"
      tar -xzf "$tmp/jdk.tar.gz" --strip-components=1 -C "$tmp/jdk"
      logiclabs_jdk17 "$tmp/jdk" || { echo "Downloaded archive is not JDK 17" >&2; exit 1; }
      mv "$tmp/jdk" "$target"
    fi
  ) 9>"$tools_dir/.jdk-bootstrap.lock"
  export JAVA_HOME="$tools_dir/temurin-17.0.12"
  source scripts/cloud-env.sh
fi
if [[ $mode == native ]]; then
  for tool in gcc g++ make patch curl tar sha256sum flock; do
    command -v "$tool" >/dev/null || { echo "Missing required tool: $tool" >&2; exit 1; }
  done
fi
if [[ $mode != jvm ]]; then
  export ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}
  export ANDROID_SDK_ROOT="$ANDROID_HOME"
  manager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
  if [[ ! -x $manager ]]; then manager=$(command -v sdkmanager || true); fi
  if [[ -z $manager || ! -x $manager ]]; then
    # Explicit trusted archive and independently obtained SHA-256 are required.
    : "${ANDROID_TOOLS_URL:?Set official pinned Android command-line tools URL}"
    : "${ANDROID_TOOLS_SHA256:?Set verified SHA-256 for that archive}"
    [[ $ANDROID_TOOLS_URL == https://dl.google.com/android/repository/commandlinetools-linux-* ]] || { echo "Untrusted tools URL" >&2; exit 1; }
    [[ $ANDROID_TOOLS_SHA256 =~ ^[0-9a-fA-F]{64}$ ]] || exit 1
    mkdir -p "$ANDROID_HOME/cmdline-tools"
    (
      flock -x 9
      if [[ ! -x $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager ]]; then
        tmp=$(mktemp -d "$ANDROID_HOME/cmdline-tools/.bootstrap.XXXXXX")
        trap 'rm -rf "$tmp"' EXIT
        curl --fail --location --proto '=https' --proto-redir '=https' --connect-timeout 20 --max-time 600 "$ANDROID_TOOLS_URL" -o "$tmp/tools.zip"
        printf '%s  %s\n' "$ANDROID_TOOLS_SHA256" "$tmp/tools.zip" | sha256sum -c -
        unzip -q "$tmp/tools.zip" -d "$tmp"
        test -x "$tmp/cmdline-tools/bin/sdkmanager"
        test ! -e "$ANDROID_HOME/cmdline-tools/latest"
        mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
      fi
    ) 9>"$ANDROID_HOME/cmdline-tools/.bootstrap.lock"
    manager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
  fi
  missing=()
  [[ -f $ANDROID_HOME/platforms/android-35/android.jar ]] || missing+=("platforms;android-35")
  [[ -x $ANDROID_HOME/build-tools/34.0.0/aapt2 ]] || missing+=("build-tools;34.0.0")
  [[ -x $ANDROID_HOME/build-tools/35.0.0/zipalign ]] || missing+=("build-tools;35.0.0")
  if [[ $mode == native && ! -x $ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/clang ]]; then missing+=("ndk;27.2.12479018"); fi
  if (( ${#missing[@]} )); then
    # Licenses must already be accepted by an authorized environment owner.
    flock -x "$ANDROID_HOME/.logiclabs-sdk.lock" "$manager" --sdk_root="$ANDROID_HOME" --install "${missing[@]}" </dev/null
  fi
fi
source scripts/cloud-env.sh
bash scripts/preflight.sh "$mode"
printf 'Source scripts/cloud-env.sh to use resolved toolchain in the current shell.\n'

#!/usr/bin/env bash
# Source this file in every shell that invokes the toolchain.
# Resolve a complete JDK 17, even when inherited JAVA_HOME is stale.
logiclabs_jdk17() {
  [[ -x $1/bin/java && -x $1/bin/javac ]] &&
    "$1/bin/java" -version 2>&1 | grep -Eq 'version "17([."]|$)' &&
    "$1/bin/javac" -version 2>&1 | grep -Eq '^javac 17([.]|$)'
}
logiclabs_path_jdk=$(command -v javac || true)
if [[ -n $logiclabs_path_jdk ]]; then
  logiclabs_path_jdk=$(dirname "$(dirname "$(readlink -f "$logiclabs_path_jdk")")")
fi
logiclabs_default_tools=/workspace/.logiclabs-tools
if [[ ! -d /workspace || ! -w /workspace ]]; then logiclabs_default_tools=$HOME/.logiclabs-tools; fi
for logiclabs_candidate in "${JAVA_HOME:-}" "${LOGICLABS_TOOLS_DIR:-$logiclabs_default_tools}/temurin-17.0.12" /usr/lib/jvm/* "$logiclabs_path_jdk"; do
  if [[ -n $logiclabs_candidate ]] && logiclabs_jdk17 "$logiclabs_candidate"; then
    export JAVA_HOME="$logiclabs_candidate"
    break
  fi
done
if ! logiclabs_jdk17 "${JAVA_HOME:-/nonexistent}"; then unset JAVA_HOME; fi
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
# Preserve a usable explicit cache; repair stale or unwritable settings.
logiclabs_cache=${GRADLE_USER_HOME:-}
# Prefer a pre-existing writable cache to creating a new stale configured path.
if [[ ! -d $logiclabs_cache || ! -w $logiclabs_cache ]]; then
  if [[ -d /workspace/.gradle && -w /workspace/.gradle ]]; then logiclabs_cache=/workspace/.gradle
  elif [[ -d $HOME/.gradle && -w $HOME/.gradle ]]; then logiclabs_cache=$HOME/.gradle
  elif [[ -n $logiclabs_cache ]] && mkdir -p "$logiclabs_cache" 2>/dev/null && [[ -w $logiclabs_cache ]]; then :
  elif [[ -d /workspace && -w /workspace ]]; then logiclabs_cache=/workspace/.gradle
  else logiclabs_cache=$HOME/.gradle; fi
fi
export GRADLE_USER_HOME="$logiclabs_cache"
unset logiclabs_path_jdk logiclabs_candidate logiclabs_cache logiclabs_default_tools
export ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
# Conservative defaults; explicit user overrides remain authoritative.
if [[ -z ${JOBS:-} ]]; then
  jobs=$(nproc 2>/dev/null || echo 1)
  [[ $jobs =~ ^[1-9][0-9]*$ ]] || jobs=1
  (( jobs <= 4 )) || jobs=4
  if [[ -r /sys/fs/cgroup/memory.max ]]; then
    read -r memory < /sys/fs/cgroup/memory.max
    if [[ $memory =~ ^[0-9]+$ ]]; then
      limit=$((memory / 1073741824))
      (( limit >= 1 )) || limit=1
      (( jobs <= limit )) || jobs=$limit
    fi
  fi
  export JOBS=$jobs
fi

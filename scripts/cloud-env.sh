#!/usr/bin/env bash
# Source this file in every shell that invokes the toolchain.
if [[ -x /usr/lib/jvm/java-17-openjdk-amd64/bin/javac ]]; then
  if [[ ! -x ${JAVA_HOME:-/nonexistent}/bin/javac ]] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -Eq 'version "17([."]|$)'; then
    export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
  fi
fi
if [[ -z ${JAVA_HOME:-} ]] && command -v javac >/dev/null; then
  JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
  export JAVA_HOME
fi
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
export ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
export GRADLE_USER_HOME=${GRADLE_USER_HOME:-$HOME/.gradle}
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

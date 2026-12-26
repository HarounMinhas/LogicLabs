#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
(( $# > 0 )) || { echo "Usage: $0 [gradle arguments]" >&2; exit 2; }
source scripts/cloud-env.sh
dir=.gradle/logiclabs-logs
mkdir -p "$dir"
# Only remove old, completed logs; never touch active logs.
find "$dir" -maxdepth 1 -type f -name 'build.*.log' -mtime +14 -delete
active=$(mktemp "$dir/active.XXXXXX")
log="$dir/build.${active##*.}.log"
trap 'mv -- "$active" "$log"' EXIT
workers=${GRADLE_WORKERS:-$JOBS}
[[ $workers =~ ^[1-9][0-9]*$ ]] || { echo "Invalid worker count" >&2; exit 2; }
if bash gradlew --console=plain --max-workers="$workers" "$@" >"$active" 2>&1; then
  echo "Gradle succeeded; full log: $log"
  tail -n 8 "$active" | cut -c1-500
else
  rc=$?
  echo "Gradle failed ($rc); full log: $log" >&2
  { grep -E '^e:|^FAILURE:|^\* What went wrong:|^> Task .*FAILED|^Caused by:|^.*error:' "$active" | head -n 25 || true; tail -n 25 "$active"; } | cut -c1-500 | awk '!seen[$0]++' >&2
  exit "$rc"
fi

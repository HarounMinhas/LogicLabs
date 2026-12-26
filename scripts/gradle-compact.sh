#!/usr/bin/env bash
# Keep full evidence locally; emit bounded output without masking exit status.
set -euo pipefail
cd "$(dirname "$0")/.."
(( $# > 0 )) || { echo "Usage: $0 [gradle arguments]" >&2; exit 2; }
source scripts/cloud-env.sh
mkdir -p .gradle/logiclabs-logs
log=$(mktemp .gradle/logiclabs-logs/build.XXXXXX.log)
if bash gradlew --console=plain "$@" >"$log" 2>&1; then
  echo "Gradle succeeded; full log: $log"
  tail -n 8 "$log"
else
  rc=$?
  echo "Gradle failed ($rc); full log: $log" >&2
  grep -nE '^e:|^FAILURE:|^\* What went wrong:|^> Task .*FAILED|^Caused by:|^.*error:' "$log" | head -n 30 >&2 || true
  tail -n 35 "$log" >&2
  exit "$rc"
fi

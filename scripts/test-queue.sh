#!/usr/bin/env bash
set -euo pipefail
(( $# )) || { echo "Usage: $0 command [args...]" >&2; exit 2; }
# Shared across both clones for the same Linux user.
lockdir="$HOME/.cache/logiclabs"
mkdir -p "$lockdir"
exec 9>"$lockdir/test.lock"
flock -w "${LOGICLABS_TEST_WAIT:-900}" 9 || { echo "BLOCKED: test queue timeout" >&2; exit 75; }
export GRADLE_WORKERS="${GRADLE_WORKERS:-1}"
"$@"

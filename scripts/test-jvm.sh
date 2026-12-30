#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
bash scripts/preflight.sh jvm
if (( $# == 0 )); then set -- :core-circuit:test :core-digital:test; fi
exec bash scripts/gradle-compact.sh -p jvm-build "$@"

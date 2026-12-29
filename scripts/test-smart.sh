#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
exec bash scripts/test-queue.sh python3 scripts/test-smart.py "$@"

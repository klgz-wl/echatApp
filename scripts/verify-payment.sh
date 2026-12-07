#!/usr/bin/env bash
# Local/CI entry point. Never connects to a device or submits a purchase.
set -euo pipefail
cd "$(dirname "$0")/.."
export BUILD_TIMESTAMP_UTC="${BUILD_TIMESTAMP_UTC:-$(date -u +%Y-%m-%dT%H:%M:%SZ)}"
./gradlew --no-configuration-cache :core:testDebugUnitTest :app:testDevDebugUnitTest :app:assembleDevDebug :app:lintDevDebug --console=plain
python3 scripts/verify-payment-results.py
python3 scripts/build-evidence.py

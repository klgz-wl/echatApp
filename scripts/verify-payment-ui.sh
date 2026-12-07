#!/usr/bin/env bash
# This entry point refuses physical devices. Mock UI tests only, no live checkout tests.
set -euo pipefail
cd "$(dirname "$0")/.."
devices=()
while IFS= read -r serial; do devices+=("$serial"); done < <(adb devices | awk 'NR>1 && $2=="device" {print $1}')
[[ ${#devices[@]} == 1 ]] || { echo 'Require exactly one emulator'; exit 1; }
[[ $(adb -s "${devices[0]}" shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]] || { echo 'Physical device rejected'; exit 1; }
export ANDROID_SERIAL="${devices[0]}"
classes='yumo.achat.app.ui.imagevideo.PaymentRecoveryUiTest,yumo.achat.app.ui.imagevideo.PaymentConfirmationScreenTest,yumo.achat.app.ui.imagevideo.SubscriptionScreenTest,yumo.achat.app.ui.live.PaymentBusyUiTest,yumo.achat.app.ui.live.PaymentPreparationUiTest,yumo.achat.app.ui.live.LiveRechargeSheetTest'
./gradlew --no-configuration-cache :app:connectedDevDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=$classes" --console=plain
PAYMENT_UI_CLASSES="$classes" python3 - <<'PY'
import os
from pathlib import Path
import xml.etree.ElementTree as E
files=list(Path('app/build/outputs/androidTest-results/connected').rglob('TEST-*.xml'))
assert files, 'No emulator test results'
suites=[E.parse(f).getroot() for f in files]
executed={t.get('classname') for s in suites for t in s.iter('testcase')}
assert set(os.environ['PAYMENT_UI_CLASSES'].split(',')) <= executed, f'Missing UI suites: {executed}'
assert sum(int(s.get('tests',0)) for s in suites)>0
assert all(int(s.get(k,0))==0 for s in suites for k in ['failures','errors','skipped'])
PY

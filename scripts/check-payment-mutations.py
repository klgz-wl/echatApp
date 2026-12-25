#!/usr/bin/env python3
"""Run deliberate regressions in a disposable clone; never edit the working checkout."""
from pathlib import Path
import os, shutil, subprocess, tempfile, xml.etree.ElementTree as ET

root = Path(__file__).resolve().parent.parent
mutations = [
    ('subscription_entry_generation', 'core/src/main/java/yumo/achat/core/billing/SubscriptionRecovery.kt',
     'visible && captured == current', 'visible', ':core:testDebugUnitTest', '*SubscriptionThirdPartyPolicyTest',
     'core/build/test-results/testDebugUnitTest'),
    ('subscription_exit_suppression', 'core/src/main/java/yumo/achat/core/billing/SubscriptionRecovery.kt',
     'channelType == "third_party" && exitReason == null && !paid &&',
     'channelType == "third_party" && true && !paid &&',
     ':core:testDebugUnitTest', '*SubscriptionThirdPartyPolicyTest', 'core/build/test-results/testDebugUnitTest'),
    ('preparation', 'core/src/main/java/yumo/achat/core/payment/PaymentStorage.kt',
     'PaymentStage.OFFICIAL_READY -> initialized?.channelType == "official" &&',
     'PaymentStage.OFFICIAL_READY -> false && initialized?.channelType == "official" &&',
     ':core:testDebugUnitTest', '*OfficialPreparationEvidenceTest',
     'core/build/test-results/testDebugUnitTest'),
    ('replacement', 'core/src/main/java/yumo/achat/core/payment/PaymentStorage.kt',
     '!state.busy && !state.storageFailed && state.record?.canReleaseUnconfirmedSelection(state.checkoutVisible) == true',
     'false', ':core:testDebugUnitTest', '*PaymentUnconfirmedReplacementTest',
     'core/build/test-results/testDebugUnitTest'),
    ('diagnostic', 'app/src/main/java/yumo/achat/app/ui/imagevideo/CorePaymentUi.kt',
     'R.string.top_up_payment_channel_unavailable, R.string.top_up_google_play_unavailable -> "E-601"',
     'R.string.top_up_payment_channel_unavailable, R.string.top_up_google_play_unavailable -> "E-602"',
     ':app:testDevDebugUnitTest', '*TopUpFailureDiagnosticTest',
     'app/build/test-results/testDevDebugUnitTest'),
]
with tempfile.TemporaryDirectory(prefix='zorv-payment-mutations-') as directory:
    target = Path(directory)
    subprocess.run(['git', 'clone', '--quiet', '--shared', str(root), str(target)], check=True)
    # Include the proposed changes as well as committed files, but never ignored credentials/build output.
    patch = subprocess.check_output(['git', 'diff', 'HEAD', '--binary'], cwd=root)
    if patch:
        subprocess.run(['git', 'apply', '-'], input=patch, cwd=target, check=True)
    for name in subprocess.check_output(['git', 'ls-files', '--others', '--exclude-standard', '-z'], cwd=root).decode().split('\0'):
        if name:
            dest = target / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(root / name, dest)
    if (root / 'local.properties').exists():
        shutil.copy2(root / 'local.properties', target / 'local.properties')
    for name, path, before, after, task, suite, reports in mutations:
        source = target / path
        original = source.read_text()
        assert original.count(before) == 1, f'Mutation anchor changed: {name}'
        source.write_text(original.replace(before, after, 1))
        try:
            report_dir = target / reports
            shutil.rmtree(report_dir, ignore_errors=True)
            log = target / f'{name}.log'
            with log.open('w') as out:
                result = subprocess.run(['bash', './gradlew', '--no-configuration-cache', task, '--tests', suite,
                                         '--console=plain'], cwd=target, stdout=out, stderr=subprocess.STDOUT)
            suites = [ET.parse(f).getroot() for f in report_dir.glob('TEST-*.xml')]
            failures = sum(int(s.get('failures', 0)) for s in suites)
            if not (result.returncode != 0 and failures > 0):
                print(log.read_text()[-6000:])
                raise AssertionError(f'{name}: expected an assertion failure, not a build error or passing run')
            print(f'{name}: caught by {failures} regression assertion(s)', flush=True)
        finally:
            source.write_text(original)
print('Mutation checks passed; original checkout was never modified.')

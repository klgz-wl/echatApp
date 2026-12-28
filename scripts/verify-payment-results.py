#!/usr/bin/env python3
"""A missing/renamed suite must not silently weaken the required gate."""
from pathlib import Path
import xml.etree.ElementTree as ET

required = {
    'core/build/test-results/testDebugUnitTest': [
        'PaymentUnconfirmedReplacementTest', 'PaymentLegacyUpgradeRegressionTest',
        'PaymentOfficialReceiptTest', 'PaymentOfficialCancellationTest', 'SubscriptionCheckoutActionTest',
        'ExplicitCheckoutPolicyTest', 'SubscriptionThirdPartyPolicyTest', 'OfficialPreparationEvidenceTest', 'PaymentSelectionRecoveryRegressionTest', 'PurchaseFlowTest',
    ],
    'app/build/test-results/testDevDebugUnitTest': [
        'TopUpOptionsFreshnessTest', 'CorePaymentPresentationTest', 'TopUpOperationBusyTest', 'TopUpFailureDiagnosticTest',
        'TopUpReleasedOrderPresentationTest', 'PlayPreparationPresentationTest',
    ],
}
for directory, classes in required.items():
    for name in classes:
        files = list(Path(directory).glob(f'TEST-*.{name}.xml'))
        assert len(files) == 1, f'Missing/ambiguous regression suite: {name}'
        suite = ET.parse(files[0]).getroot()
        assert int(suite.get('tests', 0)) > 0, f'Empty suite: {name}'
        assert all(int(suite.get(k, 0)) == 0 for k in ('failures', 'errors', 'skipped')), f'Failed/skipped suite: {name}'
print('Required payment regression suites passed (none empty or skipped).')

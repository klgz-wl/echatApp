package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Test
import yumo.achat.app.R
import yumo.achat.app.ui.error.withDiagnosticCode

class TopUpFailureDiagnosticTest {
    @Test fun cardRejectionKeepsSinglePaymentFailureCode() {
        val body = "Your card was declined. Re-enter its details or use another card. (E-601)"
        assertEquals(body, withDiagnosticCode(body, topUpFailureDiagnosticCode(R.string.top_up_card_declined), "%s (%s)"))
    }
    @Test fun pageLoadAndReconciliationHaveDifferentDiagnostics() {
        assertEquals("E-303", topUpFailureDiagnosticCode(R.string.top_up_checkout_page_error))
        assertEquals("E-602", topUpFailureDiagnosticCode(R.string.top_up_payment_network_error))
        assertEquals("E-602", topUpFailureDiagnosticCode(null))
    }
    @Test fun confirmedCardFailuresKeepPaymentFailureCode() {
        listOf(R.string.top_up_card_expired, R.string.top_up_card_invalid,
            R.string.top_up_card_insufficient_funds, R.string.top_up_payment_failed).forEach {
            assertEquals("E-601", topUpFailureDiagnosticCode(it))
        }
    }
}

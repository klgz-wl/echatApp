package yumo.achat.core.payment
import org.junit.Assert.*
import org.junit.Test
class PaymentEventQueueTest {
 @Test fun protocolTypesNeverBecomeCustomAnalytics(){listOf("link_ok","link_error","page_opened","page_loaded","page_load_error","paid_while_open","paid_on_close","user_cancel","timeout_cancel","poll_timeout").forEach{assertNull(thirdPartyPaymentAnalyticsName(it))}}
 @Test fun protocolDiagnosticValuesRemainStable(){assertEquals("unknown",thirdPartyPaymentDiagnosticValue(null));assertEquals("unknown",thirdPartyPaymentDiagnosticValue(" "));assertEquals("payu_web",thirdPartyPaymentDiagnosticValue(" payu_web "))}
}

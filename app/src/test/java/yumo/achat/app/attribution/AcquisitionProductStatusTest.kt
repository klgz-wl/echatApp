package yumo.achat.app.attribution

import org.junit.Assert.*
import org.junit.Test

class AcquisitionProductStatusTest {
    @Test fun knownNaturalAndPaidRequireActualOutcome() {
        assertEquals("skip",acquisitionProductStatus("Organic"))
        assertEquals("success",acquisitionProductStatus("Non-organic"))
        assertNull(acquisitionProductStatus(null))
        assertNull(acquisitionProductStatus("pending"))
        assertNull(acquisitionProductStatus("unknown"))
        assertNull(acquisitionProductStatus(""))
    }
}

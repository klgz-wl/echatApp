package yumo.achat.core.payment

import org.junit.Assert.*
import org.junit.Test

class PaymentPresentationSuccessorTest {
    @Test fun replacementRevokesOldOrderButKeepsVisibleEntryUsable() {
        var visible = true
        val old = PaymentPresentationLease("entry") { visible }
        val next = requireNotNull(old.successor())
        old.revoke()
        assertFalse(old.allowed())
        assertTrue(next.allowed())
        assertEquals(old.sheetId, next.sheetId)
        visible = false
        assertFalse(next.allowed())
        assertNull(next.successor())
        assertNull(old.successor())
    }
}

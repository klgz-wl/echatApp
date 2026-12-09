package yumo.achat.core.payment

/** One visible purchase entry. Revocation is permanent even when the same sheet is reopened. */
class PaymentPresentationLease(val sheetId: String, private val valid: () -> Boolean) {
    @Volatile private var revoked = false
    fun allowed(): Boolean = !revoked && valid()
    fun successor(): PaymentPresentationLease? =
        if (allowed()) PaymentPresentationLease(sheetId, valid) else null
    fun revoke() { revoked = true }
}

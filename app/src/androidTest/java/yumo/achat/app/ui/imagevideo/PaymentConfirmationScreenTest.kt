package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import yumo.achat.app.R
import yumo.achat.app.ui.theme.AchatTheme
import yumo.achat.core.backend.StoreCatalog
import yumo.achat.core.backend.StoreProduct
import yumo.achat.core.billing.CoinPurchaseState
import yumo.achat.core.billing.CoinPurchaseStatus
import yumo.achat.core.payment.*
import java.math.BigDecimal

class PaymentConfirmationScreenTest {
    @get:Rule val compose=createComposeRule()
    @Test fun purchasedOriginalOrderWaitsForServerWithoutFlashingHistoricalWarning() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val waiting=context.getString(R.string.top_up_payment_waiting)
        val oldWarning=context.getString(R.string.top_up_previous_payment_unconfirmed)
        val success=context.getString(R.string.top_up_payment_success)
        val product=StoreProduct("pack","100","","diamond",100,0,0,"USD",BigDecimal.ONE,BigDecimal.ONE,BigDecimal.ONE,
            BigDecimal.ZERO,BigDecimal.ZERO,"",false,false,false,"",0,"","","pack_100",0)
        val record=PaymentRecord("key","user","pack","main",orderId="order",stage=PaymentStage.AWAITING_FULFILLMENT,
            initialized=InitializedPayment("order","official","google_play","sdk"))
        val payment=mutableStateOf(PaymentViewState(epoch="epoch",record=record))
        compose.setContent { AchatTheme {
            TopUpScreen(2,"pack",state=TopUpUiState(catalog=StoreCatalog(listOf(product),emptyList(),null)),
                purchaseState=TopUpPurchaseState.Idle,
                checkoutState=payment.value.toTopUpCheckoutState(CoinPurchaseState("epoch",CoinPurchaseStatus.AWAITING_FULFILLMENT)),
                onProductSelect={},onPreparePayment={},onRetry={},onNavigationSelect={})
        } }
        compose.onNodeWithText(waiting).assertIsDisplayed()
        compose.onNodeWithText(oldWarning).assertDoesNotExist()
        compose.onNodeWithText(success).assertDoesNotExist()
        compose.runOnIdle {payment.value=payment.value.copy(record=record.copy(stage=PaymentStage.SUCCESS))}
        compose.onNodeWithText(success).assertIsDisplayed()
        compose.onNodeWithText(waiting).assertDoesNotExist()
        compose.onNodeWithText(oldWarning).assertDoesNotExist()
    }
}

package yumo.achat.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.math.BigDecimal
import yumo.achat.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import yumo.achat.app.ui.imagevideo.*
import yumo.achat.app.ui.theme.AchatTheme
import yumo.achat.core.auth.Session
import yumo.achat.core.backend.AchatBackendParsers
import yumo.achat.core.billing.CoinPurchaseState
import yumo.achat.core.payment.*

/** Fake payment evidence, real amount-selection predicates and real Compose payment surfaces. */
class PaymentPreparationUiTest {
    @get:Rule val compose = createComposeRule()
    private val session = Session("token", "refresh", "user", "epoch")
    private val purchase = CoinPurchaseState()
    private val payment = PaymentViewState("epoch", PaymentRecord(
        key = "request", userId = "user", productId = "pack100", source = "main", orderId = "order",
        productType = "diamond", stage = PaymentStage.OFFICIAL_READY,
        initialized = InitializedPayment("order", "official", "google_play", "sdk", PaymentSdkParams("sku100")),
        error = "official_preparation_failed", officialLaunchRequiresUserAction = true,
        officialPreparationStage = "BILLING_INITIALIZATION", officialPreparationCode = 3,
        officialSdkLaunchAccepted = false,
    ))
    private val catalog = AchatBackendParsers.parseStoreCatalog("""{"data":{"products":[
        {"id":"pack100","type":"diamond","value":100,"price":9.99,"original_price":9.99,"currency":"USD","sort_order":1},
        {"id":"pack200","type":"diamond","value":200,"price":19.99,"original_price":19.99,"currency":"USD","sort_order":2}
    ]}}""")

    private fun locked() = locksTopUpProductSelection(payment, purchase, session.userId)
    private fun busy() = topUpOperationBusy(false, false, payment, purchase, session, true)
    private fun secondPack() = compose.onNode(
        isSelectable() and (hasText("200") or hasAnyDescendant(hasText("200"))),
    )

 @Test fun missingFirstPriceUsesOriginalAndPreparationErrorShowsActualCode() {
  val catalog=AchatBackendParsers.parseStoreCatalog("""{"data":{"products":[{"id":"pack","type":"diamond","name":"100","value":100,"currency":"USD","price":3.99,"original_price":3.99,"is_first_buy_promotion":true,"first_buy_bonus_value":10}],"user_info":{"current_diamond":0,"has_made_first_purchase":false,"is_vip":false}}}""")
  val context=InstrumentationRegistry.getInstrumentation().targetContext
  val failed=TopUpCheckoutState.Failed("",messageRes=R.string.top_up_play_connection_failed_code,
   actionRes=R.string.top_up_try_again,messageArgs=listOf(3))
  var retries=0
  compose.setContent { AchatTheme { TopUpScreen(2,"pack",state=TopUpUiState(catalog=catalog),purchaseState=TopUpPurchaseState.Idle,
   checkoutState=failed,onProductSelect={},onPreparePayment={retries++},onRetry={},onNavigationSelect={}) } }
  compose.onNodeWithText(formatStoreMoney(BigDecimal("3.99"),"USD",java.util.Locale.getDefault())).assertIsDisplayed()
  compose.onNodeWithText(formatStoreMoney(BigDecimal.ZERO,"USD",java.util.Locale.getDefault())).assertDoesNotExist()
  compose.onNodeWithText(context.getString(R.string.top_up_play_connection_failed_code,3),substring=true).assertIsDisplayed()
  compose.onNodeWithText(context.getString(R.string.top_up_previous_payment_unconfirmed)).assertDoesNotExist()
  compose.onNodeWithText(context.getString(R.string.top_up_try_again)).assertIsEnabled().performClick()
  compose.runOnIdle{assertEquals(1,retries)}
 }

    @Test fun topUpCanSelectAnotherAmountAfterGooglePlayConnectionCode3() {
        val selected = mutableStateOf("pack100")
        org.junit.Assert.assertEquals(2, catalog.products.count { it.canDisplayForPurchase(catalog.userInfo) })
        assertFalse(locked()); assertFalse(busy())
        compose.setContent {
            AchatTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF070812))) {
                    TopUpScreen(
                        selectedNavigation = 2, selectedProductId = selected.value,
                        productSelectionEnabled = !locked() && !busy(), purchaseOperationBusy = busy(),
                        state = TopUpUiState(catalog = catalog),
                        purchaseState = TopUpPurchaseState.OfficialReady(payment.record!!),
                        checkoutState = payment.toTopUpCheckoutState(purchase),
                        onProductSelect = { selected.value = it }, onPreparePayment = {},
                        onRetry = {}, onNavigationSelect = {},
                    )
                }
            }
        }
        compose.onNodeWithText("(code 3)", substring = true).assertIsDisplayed()
        secondPack().performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("pack200", selected.value) }
        secondPack().assertIsSelected()
    }

    @Test fun liveSheetCanSelectAnotherAmountAfterGooglePlayConnectionCode3() {
        val selected = mutableStateOf("pack100")
        val failure = payment.toTopUpCheckoutState(purchase) as TopUpCheckoutState.Failed
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val message = context.getString(requireNotNull(failure.messageRes), *failure.messageArgs.toTypedArray())
        assertFalse(locked()); assertFalse(busy())
        compose.setContent {
            AchatTheme {
                LiveRechargeSheet(
                    products = listOf(LiveRechargeProductUi("pack100", 100, priceText = "$9.99"),
                        LiveRechargeProductUi("pack200", 200, priceText = "$19.99")),
                    selectedId = selected.value, loading = false, busy = busy(), selectionLocked = locked(),
                    error = null, status = message, onSelect = { selected.value = it },
                    onBuy = {}, onClose = {}, onRetry = {},
                )
            }
        }
        compose.onNodeWithText("(code 3)", substring = true).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("200")).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("pack200", selected.value) }
        compose.onNode(hasClickAction() and hasText("200")).assertIsSelected()
    }
}

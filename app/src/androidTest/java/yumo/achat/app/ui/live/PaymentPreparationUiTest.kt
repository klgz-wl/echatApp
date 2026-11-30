package yumo.achat.app.ui.live

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.math.BigDecimal
import yumo.achat.app.R
import yumo.achat.app.ui.imagevideo.*
import yumo.achat.app.ui.theme.AchatTheme
import yumo.achat.core.backend.*

class PaymentPreparationUiTest {
 @get:Rule val compose=createComposeRule()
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
}

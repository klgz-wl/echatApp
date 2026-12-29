package yumo.achat.app.ui.live

import androidx.compose.runtime.mutableStateOf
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
import yumo.achat.core.backend.StoreCatalog
import yumo.achat.core.backend.StoreProduct

class PaymentBusyUiTest {
 @get:Rule val compose=createComposeRule()
 @Test fun livePurchaseBusyDisablesBuyButNeverBlocksClose() {
  var buys=0;var closes=0
  compose.setContent { AchatTheme { LiveRechargeSheet(listOf(LiveRechargeProductUi("pack",100,0,"$1.00")),"pack",false,true,null,null,{}, {buys++},{closes++},{}) } }
  compose.onNodeWithText("CONTINUE").assertIsNotEnabled()
  compose.onNodeWithContentDescription("Close").performClick()
  compose.runOnIdle{assertEquals(0,buys);assertEquals(1,closes)}
 }
 @Test fun pendingOriginalOrderCanBeCheckedWithoutLoadingANewProduct() {
  var checks=0
  compose.setContent { AchatTheme { LiveRechargeSheet(emptyList(),null,false,false,null,null,{}, {checks++},{},{},selectionLocked=true,checkStatus=true) } }
  compose.onNodeWithText("CHECK PAYMENT STATUS").assertIsEnabled().performClick()
  compose.runOnIdle{assertEquals(1,checks)}
 }
 @Test fun fullPageBuyWaitsForWholeOperationEvenAfterPaymentUiAppearsIdle() {
  val busy=mutableStateOf(true);var buys=0
  val product=StoreProduct("pack","100","","diamond",100,0,0,"USD",BigDecimal.ONE,BigDecimal.ONE,BigDecimal.ONE,
   BigDecimal.ZERO,BigDecimal.ZERO,"",false,false,false,"",0,"","","pack_100",0)
  val context=InstrumentationRegistry.getInstrumentation().targetContext
  val preparing=context.getString(R.string.top_up_preparing);val buy=context.getString(R.string.top_up_continue)
  compose.setContent { AchatTheme { TopUpScreen(2,"pack",purchaseOperationBusy=busy.value,
   state=TopUpUiState(catalog=StoreCatalog(listOf(product),emptyList(),null)),purchaseState=TopUpPurchaseState.Idle,
   onProductSelect={},onPreparePayment={buys++},onRetry={},onNavigationSelect={}) } }
  compose.onNodeWithText(preparing).assertIsDisplayed()
  compose.onNodeWithText(buy).assertIsNotEnabled()
  compose.runOnIdle{busy.value=false}
  compose.onNodeWithText(buy).assertIsEnabled().performClick()
  compose.runOnIdle{assertEquals(1,buys)}
 }
}

package yumo.achat.app.ui.live

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LiveRechargeSheetTest {
 @get:Rule val compose=createComposeRule()
 @Test fun checkoutHidesModalAndRestoresExpandedPackagesWithoutDismissal() {
  val checkout=mutableStateOf(false);var closes=0;var buys=0
  val products=(1..5).map{LiveRechargeProductUi("p$it",it*100L,0,"USD $it.99")}
  compose.setContent { MaterialTheme {
   LiveRechargeSheet(products,"p1",false,false,null,null,{}, {buys++},{closes++},{},checkoutVisible=checkout.value)
  } }
  compose.onNodeWithText("Show more packages").performClick()
  compose.onNodeWithText("USD 4.99").performScrollTo().assertIsDisplayed()
  compose.runOnIdle {checkout.value=true}
  compose.onNodeWithText("Not Enough Tokens!").assertDoesNotExist()
  compose.onNodeWithText("CHECK PAYMENT STATUS").assertDoesNotExist()
  compose.runOnIdle {assertEquals(0,closes);assertEquals(0,buys);checkout.value=false}
  compose.onNodeWithText("Not Enough Tokens!").assertIsDisplayed()
  compose.onNodeWithText("Show fewer packages").assertExists()
  compose.onNodeWithText("USD 4.99").assertExists()
 }
 @Test fun realPackagesExpandAndSelectedProductRemainsVisibleWhenCollapsed() {
  val products=(1..5).map{LiveRechargeProductUi("p$it",it*100L,if(it==5)50 else 0,"USD $it.99")}
  val selected=mutableStateOf("p5");var purchases=0
  compose.setContent { MaterialTheme { LiveRechargeSheet(products,selected.value,false,false,null,null,{selected.value=it},{purchases++},{},{}) } }
  compose.onNodeWithText("Not Enough Tokens!").assertIsDisplayed()
  compose.onNodeWithText("USD 5.99").assertIsDisplayed()
  compose.onNodeWithText("+50 bonus").assertIsDisplayed()
  compose.onNodeWithText("USD 4.99").assertDoesNotExist()
  compose.waitForIdle()
  Thread.sleep(300)
  val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
  java.io.File(instrumentation.targetContext.cacheDir,"live-recharge-preview.png").outputStream().use {
   instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
  }
  compose.onNodeWithText("Show more packages").performClick()
  compose.onNodeWithText("USD 4.99").performScrollTo().performClick()
  compose.runOnIdle {assertEquals("p4",selected.value);assertEquals(0,purchases)}
  compose.onNodeWithText("Show fewer packages").performClick()
  compose.onNodeWithText("USD 4.99").assertIsDisplayed()
  compose.onNodeWithText("CONTINUE").performClick()
  compose.runOnIdle {assertEquals(1,purchases)}
 }
 @Test fun lockedPendingOrderRetainsCheckActionAndClose() {
  var checks=0;var closes=0
  compose.setContent { MaterialTheme { LiveRechargeSheet(emptyList(),null,true,false,null,"Pending",{}, {checks++},{closes++},{},selectionLocked=true,checkStatus=true) } }
  compose.onNodeWithText("CHECK PAYMENT STATUS").assertIsEnabled().performClick()
  compose.onNodeWithContentDescription("Close").performClick()
  compose.runOnIdle {assertEquals(1,checks);assertEquals(1,closes)}
 }
}

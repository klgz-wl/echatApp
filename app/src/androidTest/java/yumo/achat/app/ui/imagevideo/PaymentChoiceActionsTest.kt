package yumo.achat.app.ui.imagevideo

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import yumo.achat.core.payment.*

class PaymentChoiceActionsTest {
    @get:Rule val compose = createComposeRule()
    private val options = PaymentOptions(true,policyVersion=1,quoteId="quote",expiresAt="2099-01-01T00:00:00Z",
        bonusBps=2000,products=listOf(PaymentRewardQuote("coins",150,170,20,100,50)))
    @Test fun prototypeLabelsStayFixedWhileStatusHintsRemainAboveButtons() {
        val hint = mutableStateOf<String?>(null)
        compose.setContent { MaterialTheme { PaymentChoiceActions(options,"coins",false,{}, {},primaryLabel=hint.value) } }
        for (message in listOf("PREPARING...", "READY", "TRY AGAIN", "USE ANOTHER CARD", "CHECK PAYMENT STATUS", "PROCESSING…")) {
            compose.runOnIdle { hint.value=message }
            compose.onNodeWithTag("payment-primary").assertTextContains("CONTINUE").assertIsNotEnabled()
            compose.onNodeWithTag("payment-official").assertTextContains("CONTINUE WITH IAP").assertIsNotEnabled()
            compose.onNodeWithTag("payment-status-hint").assertTextEquals(message)
            val statusBounds=compose.onNodeWithTag("payment-status-hint").fetchSemanticsNode().boundsInRoot
            val buttonBounds=compose.onNodeWithTag("payment-primary").fetchSemanticsNode().boundsInRoot
            org.junit.Assert.assertTrue(statusBounds.bottom <= buttonBounds.top)
        }
    }
    @Test fun quoteRewardsAndIndependentActionsAreVisible() {
        var third=0;var official=0
        compose.setContent { MaterialTheme { PaymentChoiceActions(options,"coins",true,{third++},{official++}) } }
        compose.onNodeWithText("You receive 170 diamonds").assertIsDisplayed()
        compose.onNodeWithText("Google Play: 150 diamonds").assertIsDisplayed()
        compose.onNodeWithTag("payment-bonus-badge").assertTextEquals("+20% Coins").assertIsDisplayed()
        compose.onNodeWithText("CONTINUE · +20%").assertDoesNotExist()
        compose.onNodeWithText("CONTINUE").performClick()
        compose.onNodeWithText("CONTINUE WITH IAP").performClick()
        compose.runOnIdle { assertEquals(1,third);assertEquals(1,official) }
    }
    @Test fun officialContinuationShowsOnlyOfficialRewardsAndBusyDisablesBoth() {
        compose.setContent { MaterialTheme { PaymentChoiceActions(options,"coins",false,{}, {},allowThirdParty=false) } }
        compose.onNodeWithText("Google Play: 150 diamonds").assertIsDisplayed()
        compose.onNodeWithText("You receive 170 diamonds").assertDoesNotExist()
        compose.onNodeWithText("CONTINUE WITH IAP").assertDoesNotExist()
        compose.onNodeWithTag("payment-bonus-badge").assertDoesNotExist()
        compose.onNodeWithText("CONTINUE").assertIsNotEnabled()
    }
    @Test fun dualButtonsCannotLaunchWhileBusy() {
        compose.setContent { MaterialTheme { PaymentChoiceActions(options,"coins",false,{}, {}) } }
        compose.onNodeWithText("CONTINUE").assertIsNotEnabled()
        compose.onNodeWithText("CONTINUE WITH IAP").assertIsNotEnabled()
    }

    @Test fun fullTopupUsesTheSharedQuoteAndOfficialAction() {
        var primary=0;var official=0
        val product=yumo.achat.core.backend.StoreProduct("coins","100","","diamond",100,0,0,"USD",java.math.BigDecimal.ONE,
            java.math.BigDecimal.ONE,java.math.BigDecimal.ONE,java.math.BigDecimal.ZERO,java.math.BigDecimal.ZERO,
            "",false,false,false,"",0,"","","pack_100",0)
        compose.setContent { yumo.achat.app.ui.theme.AchatTheme {
            TopUpScreen(2,"coins",state=TopUpUiState(catalog=yumo.achat.core.backend.StoreCatalog(listOf(product),emptyList(),null)),
                purchaseState=TopUpPurchaseState.Idle,onProductSelect={},onPreparePayment={primary++},
                onRetry={},onNavigationSelect={},paymentOptions=options,onPrepareOfficial={official++})
        } }
        compose.onNodeWithText("You receive 170 diamonds").assertIsDisplayed()
        compose.onNodeWithText("CONTINUE").performClick()
        compose.onNodeWithText("CONTINUE WITH IAP").performClick()
        compose.runOnIdle { assertEquals(1,primary);assertEquals(1,official) }
    }
    @Test fun liveRechargeUsesTheSameQuoteAndOfficialAction() {
        var primary=0;var official=0
        compose.setContent { yumo.achat.app.ui.theme.AchatTheme {
            yumo.achat.app.ui.live.LiveRechargeSheet(
                listOf(yumo.achat.app.ui.live.LiveRechargeProductUi("coins",100,50,"USD 1.00")),"coins",false,false,null,null,
                {},{primary++},{},{},paymentOptions=options,onOfficial={official++})
        } }
        compose.onNodeWithText("You receive 170 diamonds").assertIsDisplayed()
        compose.onNodeWithText("Google Play: 150 diamonds").assertIsDisplayed()
        compose.onNodeWithText("CONTINUE").performClick()
        compose.onNodeWithText("CONTINUE WITH IAP").performClick()
        compose.runOnIdle { assertEquals(1,primary);assertEquals(1,official) }
    }

    @Test fun bonusBadgeHidesForZeroUnavailableExpiredAndStatusActions() {
        val current=mutableStateOf<PaymentOptions?>(options)
        val label=mutableStateOf<String?>(null)
        compose.setContent { MaterialTheme { PaymentChoiceActions(current.value,"coins",true,{}, {},primaryLabel=label.value) } }
        compose.onNodeWithTag("payment-bonus-badge").assertTextEquals("+20% Coins")
        compose.runOnIdle { current.value=options.copy(bonusBps=0) }
        compose.onNodeWithTag("payment-bonus-badge").assertDoesNotExist()
        compose.onNodeWithTag("payment-official").assertIsEnabled()
        compose.runOnIdle { current.value=options.copy(thirdPartyAvailable=false) }
        compose.onNodeWithTag("payment-bonus-badge").assertDoesNotExist()
        compose.onNodeWithTag("payment-official").assertDoesNotExist()
        compose.runOnIdle { current.value=options.copy(expiresAt="2000-01-01T00:00:00Z") }
        compose.onNodeWithTag("payment-bonus-badge").assertDoesNotExist()
        compose.runOnIdle { current.value=options;label.value="CHECK PAYMENT STATUS" }
        compose.onNodeWithTag("payment-bonus-badge").assertDoesNotExist()
    }

    @Test fun narrowLargeFontStylesRetainIndependentHandlersAndResetForAnotherProduct() {
        var primary=0;var official=0
        val selected=mutableStateOf("coins")
        val quote=options.copy(products=options.products+options.products.single().copy(productId="other"))
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.35f)) {
                yumo.achat.app.ui.theme.AchatTheme {
                    Box(Modifier.fillMaxSize().background(Color(0xFF070813)),contentAlignment=Alignment.Center) {
                        Column(Modifier.width(320.dp).padding(16.dp)) {
                            PaymentChoiceActions(quote,selected.value,true,{primary++},{official++})
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("payment-primary").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("payment-official").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("payment-highlight-arrow",useUnmergedTree=true).assertIsDisplayed().assertWidthIsEqualTo(16.dp)
        savePreview("payment-actions-primary-large-font.png")
        compose.onNodeWithTag("payment-official").performClick()
        compose.runOnIdle { assertEquals(0,primary);assertEquals(1,official) }
        compose.onNodeWithTag("payment-highlight-arrow",useUnmergedTree=true).assertIsDisplayed().assertWidthIsEqualTo(16.dp)
        savePreview("payment-actions-official-large-font.png")
        compose.runOnIdle { selected.value="other" }
        compose.onNodeWithTag("payment-bonus-badge").assertTextEquals("+20% Coins")
        savePreview("payment-actions-product-reset-large-font.png")
        compose.onNodeWithTag("payment-primary").performClick()
        compose.runOnIdle { assertEquals(1,primary);assertEquals(1,official) }
    }

    private fun savePreview(name:String) {
        compose.waitForIdle()
        val bitmap=compose.onRoot().captureToImage().asAndroidBitmap()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val file=File(instrumentation.targetContext.cacheDir,name)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        // Preserve mock previews after Gradle removes the test application.
        instrumentation.uiAutomation.executeShellCommand(
            "screencap -p /data/local/tmp/$name"
        ).use { descriptor -> android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() } }
    }
}

package yumo.achat.app.ui.imagevideo

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import yumo.achat.core.payment.*

class PaymentChoiceActionsTest {
    @get:Rule val compose = createComposeRule()
    private val options = PaymentOptions(true,policyVersion=1,quoteId="quote",expiresAt="2099-01-01T00:00:00Z",
        bonusBps=2000,products=listOf(PaymentRewardQuote("coins",150,170,20,100,50)))
    @Test fun quoteRewardsAndIndependentActionsAreVisible() {
        var third=0;var official=0
        compose.setContent { MaterialTheme { PaymentChoiceActions(options,"coins",true,{third++},{official++}) } }
        compose.onNodeWithText("You receive 170 diamonds").assertIsDisplayed()
        compose.onNodeWithText("Google Play: 150 diamonds").assertIsDisplayed()
        compose.onNodeWithText("Continue · +20%").performClick()
        compose.onNodeWithText("Continue with IAP").performClick()
        compose.runOnIdle { assertEquals(1,third);assertEquals(1,official) }
    }
    @Test fun officialContinuationShowsOnlyOfficialRewardsAndBusyDisablesBoth() {
        compose.setContent { MaterialTheme { PaymentChoiceActions(options,"coins",false,{}, {},allowThirdParty=false) } }
        compose.onNodeWithText("Google Play: 150 diamonds").assertIsDisplayed()
        compose.onNodeWithText("You receive 170 diamonds").assertDoesNotExist()
        compose.onNodeWithText("Continue with IAP").assertDoesNotExist()
        compose.onNodeWithText("CONTINUE").assertIsNotEnabled()
    }
    @Test fun dualButtonsCannotLaunchWhileBusy() {
        compose.setContent { MaterialTheme { PaymentChoiceActions(options,"coins",false,{}, {}) } }
        compose.onNodeWithText("Continue · +20%").assertIsNotEnabled()
        compose.onNodeWithText("Continue with IAP").assertIsNotEnabled()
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
        compose.onNodeWithText("Continue · +20%").performClick()
        compose.onNodeWithText("Continue with IAP").performClick()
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
        compose.onNodeWithText("Continue · +20%").performClick()
        compose.onNodeWithText("Continue with IAP").performClick()
        compose.runOnIdle { assertEquals(1,primary);assertEquals(1,official) }
    }
}

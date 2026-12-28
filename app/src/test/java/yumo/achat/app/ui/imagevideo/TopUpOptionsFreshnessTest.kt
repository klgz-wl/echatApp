package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.payment.*

class TopUpOptionsFreshnessTest {
    private val now=1_000_000L
    private fun options(available:Boolean,expires:String="2099-01-01T00:00:00Z") = PaymentOptions(available,
        policyVersion=1,quoteId="old",expiresAt=expires,bonusBps=2000,
        products=listOf(PaymentRewardQuote("coins",150,170,20,100,50)))
    @Test fun unavailableBecomingEligibleRequiresReviewBeforeAnyPurchase() {
        assertTrue(topUpOptionsRequireReview(options(false),options(true),"coins",false,now))
        assertTrue(topUpOptionsRequireReview(null,options(true),"coins",false,now))
        assertTrue(topUpOptionsRequireReview(options(false,"1970-01-01T00:00:01Z"),options(true),"coins",false,now))
    }
    @Test fun unchangedValidTermsUseFreshQuoteWithoutAnotherReviewLoop() {
        assertFalse(topUpOptionsRequireReview(options(true),options(true).copy(quoteId="fresh"),"coins",false,now))
        assertFalse(topUpOptionsRequireReview(null,null,"coins",false,now))
        assertTrue(topUpOptionsRequireReview(options(true),null,"coins",false,now))
    }
    @Test fun expiredOrChangedRewardsRequireReviewButOfficialChoiceStaysOfficial() {
        assertTrue(topUpOptionsRequireReview(options(false,"1970-01-01T00:00:01Z"),options(false),"coins",false,now))
        val changed=options(true).copy(products=listOf(PaymentRewardQuote("coins",150,180,30,100,50)))
        assertTrue(topUpOptionsRequireReview(options(true),changed,"coins",false,now))
        assertFalse(topUpOptionsRequireReview(options(false),options(true),"coins",true,now))
    }
}

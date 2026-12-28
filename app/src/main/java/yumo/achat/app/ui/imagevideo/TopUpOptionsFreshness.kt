package yumo.achat.app.ui.imagevideo

import yumo.achat.core.payment.PaymentOptions
import yumo.achat.core.payment.paymentPreferenceForOptions

/** Compare what the click promised, independently of rotating server quote identity. */
internal fun topUpOptionsRequireReview(displayed: PaymentOptions?, fresh: PaymentOptions?, productId: String,
    official: Boolean, now: Long): Boolean {
    val newChoice=paymentPreferenceForOptions(fresh,productId,official,now)
    val oldChoice=paymentPreferenceForOptions(displayed,productId,official,now)
    if (oldChoice != newChoice) return true
    if (newChoice == null) return displayed?.thirdPartyAvailable == true && !official
    val oldReward=displayed?.products?.singleOrNull { it.productId==productId }
    val newReward=fresh?.products?.singleOrNull { it.productId==productId }
    if (newChoice=="official") return oldReward?.officialTotal != newReward?.officialTotal
    return oldReward != newReward || displayed?.bonusBps != fresh?.bonusBps
}

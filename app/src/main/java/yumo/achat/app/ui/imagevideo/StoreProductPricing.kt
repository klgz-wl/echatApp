package yumo.achat.app.ui.imagevideo

import java.math.BigDecimal
import yumo.achat.core.backend.StoreProduct
import yumo.achat.core.backend.StoreUserInfo
import yumo.achat.core.wallet.CoinProduct

internal fun StoreProduct.isFirstBuyEligible(userInfo: StoreUserInfo?): Boolean =
    userInfo?.hasMadeFirstPurchase == false && isFirstBuyPromotion

/** Presence is significant: a genuine promotional zero is valid; absent price is never zero. */
internal fun StoreProduct.effectiveCatalogPrice(userInfo: StoreUserInfo?): BigDecimal? =
    if (isFirstBuyEligible(userInfo)) firstBuyPrice ?: originalPrice else originalPrice

internal fun StoreProduct.canDisplayForPurchase(userInfo: StoreUserInfo?): Boolean {
    val effective = effectiveCatalogPrice(userInfo) ?: return false
    return type == "diamond" && !isSubscription && value > 0 &&
        effective.signum() >= 0 && effective.toDouble().isFinite()
}

/** Shared by full-page and room checkout; freezes the same live catalog quote as displayed. */
internal fun StoreProduct.toCoinProductForPurchase(userInfo: StoreUserInfo?): CoinProduct {
    val eligible = isFirstBuyEligible(userInfo)
    return CoinProduct(
        id = id,
        type = type,
        name = name,
        price = price.toDouble(),
        currency = currency,
        coins = value.toLong(),
        bonus = bonusValue.toLong(),
        googleProductId = googleProductId.takeIf(String::isNotBlank),
        subscription = isSubscription,
        thirdPartyProductId = thirdPartyProductId.takeIf(String::isNotBlank),
        firstBuyPrice = firstBuyPrice?.takeIf { eligible }?.toDouble(),
        firstBuyBonus = firstBuyBonusValue.takeIf { eligible }?.toLong(),
        firstBuyPromotion = eligible,
        originalPrice = originalPrice?.toDouble(),
    )
}
